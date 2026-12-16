package com.lifeverse.core.database

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.execSQL

/**
 * Opens a [SQLiteConnection] via [SQLiteDriver.open], applies standard connection PRAGMAs,
 * executes [block], and guarantees connection closure in a `try/finally` guard.
 */
internal inline fun <T> SQLiteDriver.openAndUse(
  path: String,
  enableWal: Boolean = true,
  block: (SQLiteConnection) -> T,
): T {
  val conn = open(path)
  var primaryError: Throwable? = null
  try {
    conn.configureConnection(enableWal = enableWal)
    return block(conn)
  } catch (t: Throwable) {
    primaryError = t
    throw t
  } finally {
    if (primaryError != null) {
      try {
        conn.close()
      } catch (closeError: Throwable) {
        primaryError.addSuppressed(closeError)
      }
    } else {
      conn.close()
    }
  }
}

/**
 * Configures SQLite pragmas for durability, foreign-key enforcement, and WAL concurrency.
 */
internal fun SQLiteConnection.configureConnection(enableWal: Boolean = true) {
  execSQL("PRAGMA busy_timeout = 5000")
  execSQL("PRAGMA foreign_keys = ON")
  if (enableWal) {
    prepare("PRAGMA journal_mode = WAL").use { stmt ->
      stmt.step()
    }
    execSQL("PRAGMA synchronous = NORMAL")
  }
}

/**
 * Executes [block] inside an immediate write transaction (`BEGIN IMMEDIATE`),
 * committing on success or rolling back safely on any error.
 */
internal inline fun <T> SQLiteConnection.inTransaction(block: SQLiteConnection.() -> T): T {
  execSQL("BEGIN IMMEDIATE")
  var committed = false
  return try {
    val result = block()
    execSQL("COMMIT")
    committed = true
    result
  } finally {
    if (!committed) {
      runCatching { execSQL("ROLLBACK") }
    }
  }
}

/**
 * Flushes all WAL frames back into the primary database file and truncates the WAL file.
 */
internal fun SQLiteConnection.checkpointWalTruncate() {
  prepare("PRAGMA wal_checkpoint(TRUNCATE)").use { stmt ->
    stmt.step()
  }
}

/**
 * Runs `PRAGMA integrity_check` and returns `(isOk, diagnosticMessage)`.
 */
internal fun SQLiteConnection.runIntegrityCheck(): Pair<Boolean, String> {
  val messages = ArrayList<String>()
  prepare("PRAGMA integrity_check").use { stmt ->
    while (stmt.step()) {
      messages.add(stmt.getText(0))
    }
  }
  val ok = messages.size == 1 && messages.first().equals("ok", ignoreCase = true)
  val summary = if (messages.isEmpty()) "No result from PRAGMA integrity_check" else messages.joinToString("; ")
  return ok to summary
}

/** Reads `PRAGMA user_version`. */
internal fun SQLiteConnection.userVersion(): Int =
  prepare("PRAGMA user_version").use { stmt ->
    if (stmt.step()) stmt.getInt(0) else 0
  }

/** Updates `PRAGMA user_version`. */
internal fun SQLiteConnection.setUserVersion(version: Int) {
  execSQL("PRAGMA user_version = $version")
}

/** Returns true if [tableName] exists in `sqlite_master`. */
internal fun SQLiteConnection.tableExists(tableName: String): Boolean =
  prepare("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ? LIMIT 1").use { stmt ->
    stmt.bindText(1, tableName)
    stmt.step()
  }

/** Returns true if [columnName] exists on [tableName] via `PRAGMA table_info`. */
internal fun SQLiteConnection.columnExists(tableName: String, columnName: String): Boolean {
  val escaped = tableName.replace("\"", "\"\"")
  return prepare("PRAGMA table_info(\"$escaped\")").use { stmt ->
    var found = false
    while (stmt.step()) {
      if (stmt.getText(1).equals(columnName, ignoreCase = true)) {
        found = true
        break
      }
    }
    found
  }
}

internal inline fun <T> SQLiteConnection.queryList(
  sql: String,
  bind: SQLiteStatement.() -> Unit = {},
  mapRow: (SQLiteStatement) -> T,
): List<T> = prepare(sql).use { stmt ->
  stmt.bind()
  val results = ArrayList<T>()
  while (stmt.step()) {
    results.add(mapRow(stmt))
  }
  results
}

internal inline fun <T> SQLiteConnection.queryFirstOrNull(
  sql: String,
  bind: SQLiteStatement.() -> Unit = {},
  mapRow: (SQLiteStatement) -> T,
): T? = prepare(sql).use { stmt ->
  stmt.bind()
  if (stmt.step()) mapRow(stmt) else null
}

internal fun SQLiteConnection.queryInt(
  sql: String,
  bind: SQLiteStatement.() -> Unit = {},
): Int = prepare(sql).use { stmt ->
  stmt.bind()
  if (stmt.step()) stmt.getInt(0) else 0
}

internal inline fun SQLiteConnection.executeSingle(
  sql: String,
  bind: SQLiteStatement.() -> Unit,
) {
  prepare(sql).use { stmt ->
    stmt.bind()
    stmt.step()
  }
}

internal inline fun <T> SQLiteConnection.executeBatch(
  sql: String,
  items: Iterable<T>,
  bind: SQLiteStatement.(T) -> Unit,
) {
  val iterator = items.iterator()
  if (!iterator.hasNext()) return
  prepare(sql).use { stmt ->
    while (iterator.hasNext()) {
      stmt.reset()
      stmt.clearBindings()
      stmt.bind(iterator.next())
      stmt.step()
    }
  }
}

internal fun SQLiteStatement.bindNullableText(index: Int, value: String?) {
  if (value == null) bindNull(index) else bindText(index, value)
}

internal fun SQLiteStatement.bindNullableInt(index: Int, value: Int?) {
  if (value == null) bindNull(index) else bindInt(index, value)
}

internal fun SQLiteStatement.bindNullableLong(index: Int, value: Long?) {
  if (value == null) bindNull(index) else bindLong(index, value)
}

internal fun SQLiteStatement.bindNullableDouble(index: Int, value: Double?) {
  if (value == null) bindNull(index) else bindDouble(index, value)
}

internal fun SQLiteStatement.bindBooleanInt(index: Int, value: Boolean) {
  bindInt(index, if (value) 1 else 0)
}

internal fun SQLiteStatement.getNullableText(index: Int): String? =
  if (isNull(index)) null else getText(index)

internal fun SQLiteStatement.getNullableInt(index: Int): Int? =
  if (isNull(index)) null else getInt(index)

internal fun SQLiteStatement.getNullableLong(index: Int): Long? =
  if (isNull(index)) null else getLong(index)

internal fun SQLiteStatement.getNullableDouble(index: Int): Double? =
  if (isNull(index)) null else getDouble(index)

internal fun SQLiteStatement.getBooleanInt(index: Int): Boolean =
  getInt(index) != 0

internal inline fun <reified E : Enum<E>> SQLiteStatement.getEnum(index: Int, fallback: E): E {
  val raw = getText(index)
  return enumValues<E>().firstOrNull { it.name == raw } ?: fallback
}
