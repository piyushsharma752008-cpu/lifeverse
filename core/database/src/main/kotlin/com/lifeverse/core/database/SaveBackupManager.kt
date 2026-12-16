package com.lifeverse.core.database

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import com.lifeverse.core.model.DatabaseHealthReport
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Manages SQLite file paths, WAL checkpoints, atomic `.db.bak` backups, integrity verification,
 * and automatic backup recovery for Lifeverse save slots inside [databaseDirectory].
 */
class SaveBackupManager(
  private val databaseDirectory: String,
  private val driverFactory: () -> SQLiteDriver,
) {
  private val rootDir: File = File(databaseDirectory)

  private data class IntegrityDetails(
    val ok: Boolean,
    val schemaVersion: Int,
    val message: String,
  )

  fun ensureDirectoryExists() {
    if (!rootDir.exists()) {
      rootDir.mkdirs()
    }
  }

  fun masterDatabaseFile(): File {
    ensureDirectoryExists()
    return File(rootDir, "lifeverse_master.db")
  }

  fun slotDatabaseFile(slotId: String): File {
    ensureDirectoryExists()
    return File(rootDir, "${safeSlotPrefix(slotId)}.db")
  }

  fun slotBackupFile(slotId: String): File {
    ensureDirectoryExists()
    return File(rootDir, "${safeSlotPrefix(slotId)}.db.bak")
  }

  fun slotTempBackupFile(slotId: String): File {
    ensureDirectoryExists()
    return File(rootDir, "${safeSlotPrefix(slotId)}.db.tmp")
  }

  fun hasBackup(slotId: String): Boolean {
    val bak = slotBackupFile(slotId)
    return bak.exists() && bak.length() > 0L
  }

  fun hasPrimaryOrBackup(slotId: String): Boolean {
    val primary = slotDatabaseFile(slotId)
    return (primary.exists() && primary.length() > 0L) || hasBackup(slotId)
  }

  fun isPrimaryHealthy(slotId: String): Boolean =
    inspectSlotFile(slotDatabaseFile(slotId)).ok

  /**
   * Flushes WAL frames into the primary database file via `PRAGMA wal_checkpoint(TRUNCATE)`,
   * verifies primary integrity, copies `slot.db` to `slot.db.tmp`, verifies the copy, and
   * atomically promotes `slot.db.tmp` to `slot.db.bak`.
   */
  fun createAtomicBackup(slotId: String): Result<Unit> = runCatching {
    ensureDirectoryExists()
    val primary = slotDatabaseFile(slotId)
    check(primary.exists() && primary.length() > 0L) {
      "Primary database does not exist for slot '$slotId'"
    }

    val (healthyPrimary, diag) = driverFactory().openAndUse(primary.absolutePath, enableWal = true) { conn ->
      conn.checkpointWalTruncate()
      val (integrityOk, message) = conn.runIntegrityCheck()
      val hasSchema = integrityOk && hasRequiredTables(conn, conn.userVersion())
      hasSchema to message
    }
    check(healthyPrimary) {
      "Primary database failed integrity check before backup: $diag"
    }

    val tmp = slotTempBackupFile(slotId)
    val bak = slotBackupFile(slotId)
    if (tmp.exists()) {
      tmp.delete()
    }
    copyFileWithSync(primary, tmp)

    val tmpInspect = inspectSlotFile(tmp)
    if (!tmpInspect.ok) {
      tmp.delete()
      error("Staged backup file failed integrity check: ${tmpInspect.message}")
    }

    atomicReplace(source = tmp, destination = bak)
    deleteSidecars(bak)
  }

  /**
   * Verifies primary DB integrity and automatically restores from `.db.bak` if the primary file
   * is missing, unreadable, or fails `PRAGMA integrity_check`.
   */
  fun verifyAndRecoverIfNeeded(slotId: String): DatabaseHealthReport {
    ensureDirectoryExists()
    val primary = slotDatabaseFile(slotId)
    val bak = slotBackupFile(slotId)
    val backupExists = bak.exists() && bak.length() > 0L

    val primaryCheck = inspectSlotFile(primary)
    if (primaryCheck.ok) {
      return DatabaseHealthReport(
        slotId = slotId,
        integrityOk = true,
        schemaVersion = primaryCheck.schemaVersion,
        backupExists = backupExists,
        recoveredFromBackup = false,
        message = "Database integrity verified.",
      )
    }

    if (!backupExists) {
      return DatabaseHealthReport(
        slotId = slotId,
        integrityOk = false,
        schemaVersion = 0,
        backupExists = false,
        recoveredFromBackup = false,
        message = "Primary database failed integrity (${primaryCheck.message}) and no backup exists.",
      )
    }

    val backupCheck = inspectSlotFile(bak)
    if (!backupCheck.ok) {
      return DatabaseHealthReport(
        slotId = slotId,
        integrityOk = false,
        schemaVersion = 0,
        backupExists = true,
        recoveredFromBackup = false,
        message = "Primary (${primaryCheck.message}) and backup (${backupCheck.message}) both failed integrity checks.",
      )
    }

    return try {
      replacePrimaryWithBackup(slotId, bak, primary)
      val restoredCheck = inspectSlotFile(primary)
      DatabaseHealthReport(
        slotId = slotId,
        integrityOk = restoredCheck.ok,
        schemaVersion = restoredCheck.schemaVersion,
        backupExists = true,
        recoveredFromBackup = restoredCheck.ok,
        message = if (restoredCheck.ok) {
          "Corrupted primary database automatically recovered from backup."
        } else {
          "Backup copy restored but verification failed: ${restoredCheck.message}"
        },
      )
    } catch (e: Exception) {
      DatabaseHealthReport(
        slotId = slotId,
        integrityOk = false,
        schemaVersion = 0,
        backupExists = true,
        recoveredFromBackup = false,
        message = "Failed to recover primary database from backup: ${e.message}",
      )
    }
  }

  /**
   * Explicitly restores the `.db.bak` snapshot over the primary `.db` file after verifying backup health.
   */
  fun restoreFromBackupFile(slotId: String): Result<Unit> = runCatching {
    ensureDirectoryExists()
    val bak = slotBackupFile(slotId)
    check(bak.exists() && bak.length() > 0L) {
      "Backup file does not exist for slot '$slotId'"
    }
    val backupCheck = inspectSlotFile(bak)
    check(backupCheck.ok) {
      "Backup file for slot '$slotId' failed integrity check: ${backupCheck.message}"
    }
    val primary = slotDatabaseFile(slotId)
    replacePrimaryWithBackup(slotId, bak, primary)
    val restoredCheck = inspectSlotFile(primary)
    check(restoredCheck.ok) {
      "Restored primary file failed verification: ${restoredCheck.message}"
    }
  }

  /**
   * Deletes the primary DB, backup DB, temp files, and SQLite WAL/SHM/journal sidecar files.
   */
  fun deleteSlotFiles(slotId: String) {
    val primary = slotDatabaseFile(slotId)
    val bak = slotBackupFile(slotId)
    val tmp = slotTempBackupFile(slotId)
    deleteSidecars(primary)
    deleteSidecars(bak)
    deleteSidecars(tmp)
    primary.delete()
    bak.delete()
    tmp.delete()
  }

  private fun replacePrimaryWithBackup(slotId: String, bak: File, primary: File) {
    val tmp = slotTempBackupFile(slotId)
    if (tmp.exists()) {
      tmp.delete()
    }
    copyFileWithSync(bak, tmp)
    deleteSidecars(primary)
    if (primary.exists()) {
      primary.delete()
    }
    atomicReplace(source = tmp, destination = primary)
    deleteSidecars(primary)
  }

  private fun inspectSlotFile(file: File): IntegrityDetails {
    if (!file.exists() || file.length() == 0L) {
      return IntegrityDetails(ok = false, schemaVersion = 0, message = "File missing or empty")
    }
    return try {
      driverFactory().openAndUse(file.absolutePath, enableWal = false) { conn ->
        val (ok, diag) = conn.runIntegrityCheck()
        if (!ok) {
          return@openAndUse IntegrityDetails(ok = false, schemaVersion = 0, message = diag)
        }
        val version = conn.userVersion()
        if (!hasRequiredTables(conn, version)) {
          return@openAndUse IntegrityDetails(
            ok = false,
            schemaVersion = 0,
            message = "Required Lifeverse schema tables are missing",
          )
        }
        IntegrityDetails(ok = true, schemaVersion = version, message = "OK")
      }
    } catch (e: Exception) {
      IntegrityDetails(
        ok = false,
        schemaVersion = 0,
        message = e.message ?: e::class.simpleName ?: "SQLite open/check failed",
      )
    }
  }

  private fun copyFileWithSync(source: File, destination: File) {
    FileInputStream(source).use { input ->
      FileOutputStream(destination).use { output ->
        input.copyTo(output)
        output.flush()
        output.fd.sync()
      }
    }
  }

  private fun atomicReplace(source: File, destination: File) {
    try {
      Files.move(
        source.toPath(),
        destination.toPath(),
        StandardCopyOption.REPLACE_EXISTING,
        StandardCopyOption.ATOMIC_MOVE,
      )
    } catch (_: AtomicMoveNotSupportedException) {
      Files.move(
        source.toPath(),
        destination.toPath(),
        StandardCopyOption.REPLACE_EXISTING,
      )
    }
  }

  private fun deleteSidecars(dbFile: File) {
    File("${dbFile.absolutePath}-wal").delete()
    File("${dbFile.absolutePath}-shm").delete()
    File("${dbFile.absolutePath}-journal").delete()
  }

  private fun hasRequiredTables(conn: SQLiteConnection, schemaVersion: Int): Boolean {
    if (!CORE_TABLES.all { conn.tableExists(it) }) {
      return false
    }
    if (schemaVersion >= 2) {
      val hasV2Tables = V2_TABLES.all { conn.tableExists(it) }
      val hasV2Columns = V2_COUNTRIES_COLUMNS.all { conn.columnExists("countries", it) }
      if (!hasV2Tables || !hasV2Columns) {
        return false
      }
    }
    if (schemaVersion >= SLOT_SCHEMA_VERSION) {
      val hasV3Tables = V3_TABLES.all { conn.tableExists(it) }
      val hasV3Columns = V3_BUSINESSES_COLUMNS.all { conn.columnExists("businesses", it) }
      if (!hasV3Tables || !hasV3Columns) {
        return false
      }
    }
    return true
  }

  private fun safeSlotPrefix(slotId: String): String {
    require(slotId.isNotBlank()) { "slotId must not be blank" }
    val isSafe = !slotId.contains("..") &&
      slotId.all { it.isLetterOrDigit() || it == '.' || it == '_' || it == '-' }
    return if (isSafe) {
      "slot_$slotId"
    } else {
      val sanitized = slotId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
      val hash = slotId.hashCode().toUInt().toString(16)
      "slot_${sanitized}_$hash"
    }
  }

  private companion object {
    val CORE_TABLES = listOf("world_state", "countries", "characters", "life_events")
    val V2_TABLES = listOf("exam_records", "npc_details", "diplomacy_relations", "buyout_offers")
    val V2_COUNTRIES_COLUMNS = listOf(
      "macro_cycle",
      "population_millions",
      "healthcare_index",
      "education_index",
    )
    val V3_TABLES = listOf(
      "governance_rules",
      "salary_structures",
      "employee_compensation",
      "public_pay_commissions",
      "pension_policies",
      "minimum_wage_policies",
      "government_budgets",
      "budget_allocations",
      "government_revenue",
      "government_debt",
      "public_enterprises",
      "enterprise_ownership",
      "enterprise_financial_records",
      "enterprise_employees",
      "industrial_programs",
      "industrial_sectors",
      "industrial_zones",
      "subsidy_programs",
      "subsidy_payments",
      "privatization_records",
      "nationalization_records",
      "public_private_partnerships",
      "economic_policy_history",
      "economic_indicators",
    )
    val V3_BUSINESSES_COLUMNS = listOf(
      "wage_per_employee_annual",
      "is_publicly_owned",
      "public_ownership_pct",
      "subsidy_received_total",
    )
  }
}
