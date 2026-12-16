package com.lifeverse.core.database

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import com.lifeverse.core.model.CountryRepository
import com.lifeverse.core.model.DatabaseHealthReport
import com.lifeverse.core.model.EventPage
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.NewsItem
import com.lifeverse.core.model.SaveRepository
import com.lifeverse.core.model.SaveSlotSummary
import com.lifeverse.core.model.SimDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Production SQLite-backed implementation of [SaveRepository] using a master index database
 * (`lifeverse_master.db`) and one normalized 26-table relational SQLite database per save slot,
 * with WAL journaling, atomic `.db.bak` backups, and automatic corruption recovery.
 */
class SqliteSaveRepository(
  private val databaseDirectory: String,
  private val driverFactory: () -> SQLiteDriver,
) : SaveRepository {
  private val mutex = Mutex()
  private val backupManager = SaveBackupManager(databaseDirectory, driverFactory)

  /** Exposes the primary SQLite database file path for [slotId]. */
  fun slotDatabaseFile(slotId: String): File = backupManager.slotDatabaseFile(slotId)

  /** Exposes the atomic `.db.bak` backup file path for [slotId]. */
  fun slotBackupFile(slotId: String): File = backupManager.slotBackupFile(slotId)

  override suspend fun listSaveSlots(): List<SaveSlotSummary> =
    withContext(Dispatchers.IO) {
      mutex.withLock {
        val rawRows = withMasterConnection { conn ->
          conn.queryList(SELECT_SAVE_SLOTS_SQL) { stmt ->
            RawSlotRow(
              slotId = stmt.getText(0),
              slotName = stmt.getText(1),
              playerName = stmt.getText(2),
              age = stmt.getInt(3),
              countryId = stmt.getText(4),
              countryName = stmt.getText(5),
              occupationTitle = stmt.getText(6),
              wealth = stmt.getLong(7),
              currencySymbol = stmt.getText(8),
              currentYear = stmt.getInt(9),
              isAlive = stmt.getBooleanInt(10),
              updatedAtEpochMs = stmt.getLong(11),
              schemaVersion = stmt.getInt(12),
            )
          }
        }
        rawRows.map { row ->
          SaveSlotSummary(
            slotId = row.slotId,
            slotName = row.slotName,
            playerName = row.playerName,
            age = row.age,
            countryId = row.countryId,
            countryName = row.countryName,
            occupationTitle = row.occupationTitle,
            wealth = row.wealth,
            currencySymbol = row.currencySymbol,
            currentYear = row.currentYear,
            isAlive = row.isAlive,
            updatedAtEpochMs = row.updatedAtEpochMs,
            schemaVersion = row.schemaVersion,
            hasBackup = backupManager.hasBackup(row.slotId),
            isHealthy = backupManager.isPrimaryHealthy(row.slotId),
          )
        }
      }
    }

  override suspend fun createNewSave(
    slotId: String,
    slotName: String,
    snapshot: GameSnapshot,
  ): Result<Unit> =
    withContext(Dispatchers.IO) {
      mutex.withLock {
        runCatching {
          require(slotId.isNotBlank()) { "slotId must not be blank" }
          require(slotName.isNotBlank()) { "slotName must not be blank" }

          val effectiveSnapshot = normalizeSnapshotSlotId(snapshot, slotId)
          val nowMs = System.currentTimeMillis()
          backupManager.deleteSlotFiles(slotId)

          val slotDbPath = backupManager.slotDatabaseFile(slotId).absolutePath
          val totalEventCount = driverFactory().openAndUse(slotDbPath, enableWal = true) { conn ->
            LifeverseSchema.ensureSlotSchema(conn)
            conn.inTransaction {
              SlotTablePersistence.writeFullSnapshot(
                conn = this,
                snapshot = effectiveSnapshot,
                slotName = slotName,
                updatedAtEpochMs = nowMs,
              )
            }
            val count = SlotTablePersistence.readTotalEventCount(conn)
            conn.checkpointWalTruncate()
            count
          }

          backupManager.createAtomicBackup(slotId).getOrThrow()
          upsertMasterSlotSummary(
            slotId = slotId,
            slotName = slotName,
            snapshot = effectiveSnapshot,
            totalEventCount = maxOf(totalEventCount, effectiveSnapshot.totalEventCount),
            updatedAtEpochMs = nowMs,
          )
        }
      }
    }

  override suspend fun saveSnapshot(
    snapshot: GameSnapshot,
    createBackup: Boolean,
  ): Result<Unit> =
    withContext(Dispatchers.IO) {
      mutex.withLock {
        runCatching {
          val slotId = snapshot.world.saveSlotId
          require(slotId.isNotBlank()) { "snapshot.world.saveSlotId must not be blank" }

          if (backupManager.hasPrimaryOrBackup(slotId)) {
            val health = backupManager.verifyAndRecoverIfNeeded(slotId)
            check(health.integrityOk) {
              "Cannot save into corrupted slot '$slotId': ${health.message}"
            }
          }

          val nowMs = System.currentTimeMillis()
          val existingSlotName = lookupMasterSlotName(slotId)
          val slotDbPath = backupManager.slotDatabaseFile(slotId).absolutePath

          val (totalEventCount, resolvedSlotName) = driverFactory().openAndUse(slotDbPath, enableWal = true) { conn ->
            LifeverseSchema.ensureSlotSchema(conn)
            val metaSlotName = existingSlotName
              ?: SlotTablePersistence.readMetaValue(conn, LifeverseSchema.META_KEY_SLOT_NAME)
              ?: "${snapshot.player.fullName} Save"

            conn.inTransaction {
              SlotTablePersistence.writeFullSnapshot(
                conn = this,
                snapshot = snapshot,
                slotName = metaSlotName,
                updatedAtEpochMs = nowMs,
              )
            }
            val count = SlotTablePersistence.readTotalEventCount(conn)
            conn.checkpointWalTruncate()
            count to metaSlotName
          }

          if (createBackup) {
            backupManager.createAtomicBackup(slotId).getOrThrow()
          }

          upsertMasterSlotSummary(
            slotId = slotId,
            slotName = resolvedSlotName,
            snapshot = snapshot,
            totalEventCount = maxOf(totalEventCount, snapshot.totalEventCount),
            updatedAtEpochMs = nowMs,
          )
        }
      }
    }

  override suspend fun loadSnapshot(
    slotId: String,
    countryRepository: CountryRepository,
    eventPageSize: Int,
  ): Result<GameSnapshot> =
    withContext(Dispatchers.IO) {
      mutex.withLock {
        runCatching {
          require(slotId.isNotBlank()) { "slotId must not be blank" }
          if (!backupManager.hasPrimaryOrBackup(slotId)) {
            throw NoSuchElementException("Save slot '$slotId' does not exist")
          }

          val health = backupManager.verifyAndRecoverIfNeeded(slotId)
          check(health.integrityOk) {
            "Save slot '$slotId' is corrupted and could not be recovered: ${health.message}"
          }

          val slotDbPath = backupManager.slotDatabaseFile(slotId).absolutePath
          val (snapshot, migrated) = driverFactory().openAndUse(slotDbPath, enableWal = true) { conn ->
            val needsMigration = conn.userVersion() < SLOT_SCHEMA_VERSION
            LifeverseSchema.ensureSlotSchema(conn)
            if (needsMigration) {
              conn.checkpointWalTruncate()
            }
            val read = SlotTablePersistence.readFullSnapshot(
              conn = conn,
              countryRepository = countryRepository,
              eventPageSize = eventPageSize,
            )
            read to needsMigration
          }

          if (health.recoveredFromBackup) {
            syncMasterSummaryFromSnapshot(slotId, snapshot)
          } else if (migrated && backupManager.masterDatabaseFile().exists()) {
            updateMasterSchemaVersionIfPresent(slotId)
          }
          snapshot
        }
      }
    }

  override suspend fun loadEventsPage(
    slotId: String,
    page: Int,
    pageSize: Int,
  ): Result<EventPage> =
    withContext(Dispatchers.IO) {
      mutex.withLock {
        runCatching {
          require(slotId.isNotBlank()) { "slotId must not be blank" }
          require(page >= 0) { "page must be >= 0, got $page" }
          require(pageSize > 0) { "pageSize must be > 0, got $pageSize" }

          ensureReadableSlot(slotId)
          val slotDbPath = backupManager.slotDatabaseFile(slotId).absolutePath
          driverFactory().openAndUse(slotDbPath, enableWal = false) { conn ->
            SlotTablePersistence.readEventsPage(conn, page = page, pageSize = pageSize)
          }
        }
      }
    }

  override suspend fun loadNewsPage(
    slotId: String,
    page: Int,
    pageSize: Int,
  ): Result<List<NewsItem>> =
    withContext(Dispatchers.IO) {
      mutex.withLock {
        runCatching {
          require(slotId.isNotBlank()) { "slotId must not be blank" }
          require(page >= 0) { "page must be >= 0, got $page" }
          require(pageSize > 0) { "pageSize must be > 0, got $pageSize" }

          ensureReadableSlot(slotId)
          val slotDbPath = backupManager.slotDatabaseFile(slotId).absolutePath
          driverFactory().openAndUse(slotDbPath, enableWal = false) { conn ->
            SlotTablePersistence.readNewsPage(conn, page = page, pageSize = pageSize)
          }
        }
      }
    }

  override suspend fun deleteSaveSlot(slotId: String): Result<Unit> =
    withContext(Dispatchers.IO) {
      mutex.withLock {
        runCatching {
          require(slotId.isNotBlank()) { "slotId must not be blank" }
          backupManager.deleteSlotFiles(slotId)
          withMasterConnection { conn ->
            conn.inTransaction {
              executeSingle("DELETE FROM save_slots WHERE slot_id = ?") {
                bindText(1, slotId)
              }
            }
            conn.checkpointWalTruncate()
          }
        }
      }
    }

  override suspend fun verifyAndRecoverIfNeeded(slotId: String): DatabaseHealthReport =
    withContext(Dispatchers.IO) {
      mutex.withLock {
        val report = backupManager.verifyAndRecoverIfNeeded(slotId)
        if (report.recoveredFromBackup) {
          runCatching { syncMasterSummaryMetadataOnly(slotId) }
        }
        report
      }
    }

  override suspend fun restoreFromBackup(
    slotId: String,
    countryRepository: CountryRepository,
  ): Result<GameSnapshot> =
    withContext(Dispatchers.IO) {
      mutex.withLock {
        runCatching {
          require(slotId.isNotBlank()) { "slotId must not be blank" }
          backupManager.restoreFromBackupFile(slotId).getOrThrow()
          val slotDbPath = backupManager.slotDatabaseFile(slotId).absolutePath
          val snapshot = driverFactory().openAndUse(slotDbPath, enableWal = true) { conn ->
            val needsMigration = conn.userVersion() < SLOT_SCHEMA_VERSION
            LifeverseSchema.ensureSlotSchema(conn)
            if (needsMigration) {
              conn.checkpointWalTruncate()
            }
            SlotTablePersistence.readFullSnapshot(
              conn = conn,
              countryRepository = countryRepository,
              eventPageSize = 30,
            )
          }
          syncMasterSummaryFromSnapshot(slotId, snapshot)
          snapshot
        }
      }
    }

  override suspend fun appendTickResults(
    slotId: String,
    snapshot: GameSnapshot,
    newEvents: List<LifeEventRecord>,
    newNews: List<NewsItem>,
    createBackup: Boolean,
  ): Result<Unit> =
    withContext(Dispatchers.IO) {
      mutex.withLock {
        runCatching {
          require(slotId.isNotBlank()) { "slotId must not be blank" }
          if (!backupManager.hasPrimaryOrBackup(slotId)) {
            throw NoSuchElementException("Save slot '$slotId' does not exist")
          }
          val health = backupManager.verifyAndRecoverIfNeeded(slotId)
          check(health.integrityOk) {
            "Save slot '$slotId' failed integrity check before tick append: ${health.message}"
          }

          val effectiveSnapshot = normalizeSnapshotSlotId(snapshot, slotId)
          val nowMs = System.currentTimeMillis()
          val existingSlotName = lookupMasterSlotName(slotId)
          val slotDbPath = backupManager.slotDatabaseFile(slotId).absolutePath

          val (totalEventCount, resolvedSlotName) = driverFactory().openAndUse(slotDbPath, enableWal = true) { conn ->
            LifeverseSchema.ensureSlotSchema(conn)
            val slotName = existingSlotName
              ?: SlotTablePersistence.readMetaValue(conn, LifeverseSchema.META_KEY_SLOT_NAME)
              ?: "${effectiveSnapshot.player.fullName} Save"

            conn.inTransaction {
              SlotTablePersistence.writeTickDelta(
                conn = this,
                snapshot = effectiveSnapshot,
                newEvents = newEvents,
                newNews = newNews,
                updatedAtEpochMs = nowMs,
              )
            }
            val count = SlotTablePersistence.readTotalEventCount(conn)
            conn.checkpointWalTruncate()
            count to slotName
          }

          if (createBackup) {
            backupManager.createAtomicBackup(slotId).getOrThrow()
          }

          upsertMasterSlotSummary(
            slotId = slotId,
            slotName = resolvedSlotName,
            snapshot = effectiveSnapshot,
            totalEventCount = maxOf(totalEventCount, effectiveSnapshot.totalEventCount),
            updatedAtEpochMs = nowMs,
          )
        }
      }
    }

  private fun ensureReadableSlot(slotId: String) {
    if (!backupManager.hasPrimaryOrBackup(slotId)) {
      throw NoSuchElementException("Save slot '$slotId' does not exist")
    }
    val health = backupManager.verifyAndRecoverIfNeeded(slotId)
    check(health.integrityOk) {
      "Save slot '$slotId' failed integrity check: ${health.message}"
    }
  }

  private fun normalizeSnapshotSlotId(snapshot: GameSnapshot, slotId: String): GameSnapshot =
    if (snapshot.world.saveSlotId == slotId) snapshot
    else snapshot.copy(world = snapshot.world.copy(saveSlotId = slotId))

  private fun <T> withMasterConnection(block: (SQLiteConnection) -> T): T {
    val masterPath = backupManager.masterDatabaseFile().absolutePath
    return driverFactory().openAndUse(masterPath, enableWal = true) { conn ->
      LifeverseSchema.ensureMasterSchema(conn)
      block(conn)
    }
  }

  private fun lookupMasterSlotName(slotId: String): String? =
    withMasterConnection { conn ->
      conn.queryFirstOrNull(
        sql = "SELECT slot_name FROM save_slots WHERE slot_id = ? LIMIT 1",
        bind = { bindText(1, slotId) },
      ) { stmt -> stmt.getText(0) }
    }

  private fun upsertMasterSlotSummary(
    slotId: String,
    slotName: String,
    snapshot: GameSnapshot,
    totalEventCount: Int,
    updatedAtEpochMs: Long,
  ) {
    val player = snapshot.player
    val world = snapshot.world
    val checksumNote = "events=$totalEventCount;seq=${world.nextSequenceNo};year=${world.currentDate.year}"

    withMasterConnection { conn ->
      conn.inTransaction {
        executeSingle(UPSERT_MASTER_SLOT_SQL) {
          bindText(1, slotId)
          bindText(2, slotName)
          bindText(3, player.fullName)
          bindInt(4, player.ageAt(world.currentDate))
          bindText(5, snapshot.countryConfig.id)
          bindText(6, snapshot.countryConfig.name)
          bindText(7, player.occupationTitle)
          bindLong(8, player.netWorth())
          bindText(9, snapshot.countryConfig.currency.symbol)
          bindInt(10, world.currentDate.year)
          bindBooleanInt(11, player.isAlive)
          bindLong(12, updatedAtEpochMs)
          bindInt(13, SLOT_SCHEMA_VERSION)
          bindText(14, checksumNote)
        }
      }
      conn.checkpointWalTruncate()
    }
  }

  private fun syncMasterSummaryFromSnapshot(slotId: String, snapshot: GameSnapshot) {
    val slotName = lookupMasterSlotName(slotId) ?: "${snapshot.player.fullName} Save"
    val nowMs = System.currentTimeMillis()
    upsertMasterSlotSummary(
      slotId = slotId,
      slotName = slotName,
      snapshot = snapshot,
      totalEventCount = snapshot.totalEventCount,
      updatedAtEpochMs = nowMs,
    )
  }

  private fun updateMasterSchemaVersionIfPresent(slotId: String) {
    withMasterConnection { conn ->
      conn.inTransaction {
        executeSingle("UPDATE save_slots SET schema_version = ? WHERE slot_id = ?") {
          bindInt(1, SLOT_SCHEMA_VERSION)
          bindText(2, slotId)
        }
      }
      conn.checkpointWalTruncate()
    }
  }

  private fun syncMasterSummaryMetadataOnly(slotId: String) {
    val slotDbPath = backupManager.slotDatabaseFile(slotId).absolutePath
    val recoveredInfo = driverFactory().openAndUse(slotDbPath, enableWal = false) { conn ->
      val schemaVersion = conn.userVersion().takeIf { it > 0 } ?: SLOT_SCHEMA_VERSION
      val worldRow = conn.queryFirstOrNull(
        sql = "SELECT current_year, current_month, current_day, player_character_id, active_country_id, next_sequence_no FROM world_state WHERE id = 1",
      ) { stmt ->
        RecoveredWorldMeta(
          year = stmt.getInt(0),
          month = stmt.getInt(1),
          day = stmt.getInt(2),
          playerId = stmt.getLong(3),
          countryId = stmt.getText(4),
          nextSeq = stmt.getLong(5),
        )
      } ?: return@openAndUse null

      val playerRow = conn.queryFirstOrNull(
        sql = """
          SELECT full_name, birth_year, birth_month, birth_day, occupation_title,
                 cash, savings, retirement_savings, debt, is_alive
          FROM characters WHERE id = ? LIMIT 1
        """.trimIndent(),
        bind = { bindLong(1, worldRow.playerId) },
      ) { stmt ->
        val birth = SimDate(stmt.getInt(1), stmt.getInt(2), stmt.getInt(3))
        val current = SimDate(worldRow.year, worldRow.month, worldRow.day)
        RecoveredPlayerMeta(
          fullName = stmt.getText(0),
          age = birth.ageAt(current),
          occupation = stmt.getText(4),
          wealth = stmt.getLong(5) + stmt.getLong(6) + stmt.getLong(7) - stmt.getLong(8),
          isAlive = stmt.getBooleanInt(9),
        )
      } ?: return@openAndUse null

      val countryRow = conn.queryFirstOrNull(
        sql = "SELECT name, currency_symbol FROM countries WHERE country_id = ? LIMIT 1",
        bind = { bindText(1, worldRow.countryId) },
      ) { stmt ->
        stmt.getText(0) to stmt.getText(1)
      }
      val totalEvents = SlotTablePersistence.readTotalEventCount(conn)
      val metaSlotName = SlotTablePersistence.readMetaValue(conn, LifeverseSchema.META_KEY_SLOT_NAME)
      RecoveredSlotInfo(
        world = worldRow,
        player = playerRow,
        countryPair = countryRow,
        totalEvents = totalEvents,
        metaSlotName = metaSlotName,
        schemaVersion = schemaVersion,
      )
    } ?: return

    val slotName = lookupMasterSlotName(slotId) ?: recoveredInfo.metaSlotName ?: "${recoveredInfo.player.fullName} Save"
    val nowMs = System.currentTimeMillis()
    val checksumNote = "events=${recoveredInfo.totalEvents};seq=${recoveredInfo.world.nextSeq};year=${recoveredInfo.world.year}"

    withMasterConnection { conn ->
      conn.inTransaction {
        executeSingle(UPSERT_MASTER_SLOT_SQL) {
          bindText(1, slotId)
          bindText(2, slotName)
          bindText(3, recoveredInfo.player.fullName)
          bindInt(4, recoveredInfo.player.age)
          bindText(5, recoveredInfo.world.countryId)
          bindText(6, recoveredInfo.countryPair?.first?.ifBlank { recoveredInfo.world.countryId } ?: recoveredInfo.world.countryId)
          bindText(7, recoveredInfo.player.occupation)
          bindLong(8, recoveredInfo.player.wealth)
          bindText(9, recoveredInfo.countryPair?.second?.ifBlank { "$" } ?: "$")
          bindInt(10, recoveredInfo.world.year)
          bindBooleanInt(11, recoveredInfo.player.isAlive)
          bindLong(12, nowMs)
          bindInt(13, recoveredInfo.schemaVersion)
          bindText(14, checksumNote)
        }
      }
      conn.checkpointWalTruncate()
    }
  }

  private data class RecoveredSlotInfo(
    val world: RecoveredWorldMeta,
    val player: RecoveredPlayerMeta,
    val countryPair: Pair<String, String>?,
    val totalEvents: Int,
    val metaSlotName: String?,
    val schemaVersion: Int,
  )

  private data class RawSlotRow(
    val slotId: String,
    val slotName: String,
    val playerName: String,
    val age: Int,
    val countryId: String,
    val countryName: String,
    val occupationTitle: String,
    val wealth: Long,
    val currencySymbol: String,
    val currentYear: Int,
    val isAlive: Boolean,
    val updatedAtEpochMs: Long,
    val schemaVersion: Int,
  )

  private data class RecoveredWorldMeta(
    val year: Int,
    val month: Int,
    val day: Int,
    val playerId: Long,
    val countryId: String,
    val nextSeq: Long,
  )

  private data class RecoveredPlayerMeta(
    val fullName: String,
    val age: Int,
    val occupation: String,
    val wealth: Long,
    val isAlive: Boolean,
  )

  private companion object {
    val UPSERT_MASTER_SLOT_SQL = """
      INSERT INTO save_slots (
        slot_id, slot_name, player_name, age, country_id, country_name, occupation_title,
        wealth, currency_symbol, current_year, is_alive, updated_at_epoch_ms, schema_version, checksum_note
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
      ON CONFLICT(slot_id) DO UPDATE SET
        slot_name = excluded.slot_name,
        player_name = excluded.player_name,
        age = excluded.age,
        country_id = excluded.country_id,
        country_name = excluded.country_name,
        occupation_title = excluded.occupation_title,
        wealth = excluded.wealth,
        currency_symbol = excluded.currency_symbol,
        current_year = excluded.current_year,
        is_alive = excluded.is_alive,
        updated_at_epoch_ms = excluded.updated_at_epoch_ms,
        schema_version = excluded.schema_version,
        checksum_note = excluded.checksum_note
    """.trimIndent()

    val SELECT_SAVE_SLOTS_SQL = """
      SELECT slot_id, slot_name, player_name, age, country_id, country_name, occupation_title,
             wealth, currency_symbol, current_year, is_alive, updated_at_epoch_ms, schema_version
      FROM save_slots
      ORDER BY updated_at_epoch_ms DESC
    """.trimIndent()
  }
}
