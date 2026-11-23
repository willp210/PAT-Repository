package pat.storage

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.nio.file.Path

/** Transport exception only: native cause retained, not a learning/storage decision. */
internal class SQLException(message: String?, val sqlState: String?, val errorCode: Int,
                            cause: Throwable? = null) : RuntimeException(message, cause)

/** Pinned AndroidX 2.7.1 has no structured native error-code accessor on Android.
 * Only its exact numeric prefix is interpreted; unknown messages remain operational errors.
 */
internal fun nativeFailure(e: android.database.SQLException): SQLException {
    val code = Regex("^Error code: ([0-9]+)(?:,|$)").find(e.message.orEmpty())
        ?.groupValues?.get(1)?.toIntOrNull() ?: 0
    return SQLException(e.message, null, code, e)
}
private inline fun <T> native(block: () -> T): T = try { block() }
catch (e: android.database.SQLException) { throw nativeFailure(e) }

/** Small, owned, non-pooled connection facade keeps the reviewed SQL flow recognizable.
 * No JDBC driver or framework-managed transaction is used. Bind indexes are 1-based;
 * native result indexes are translated from the desktop's 1-based/named convention.
 */
internal class Connection private constructor(private val db: SQLiteConnection) : AutoCloseable {
    companion object {
        fun open(path: Path): Connection = native {
            Connection(BundledSQLiteDriver().open(path.toString(), 2)) // SQLITE_OPEN_READWRITE; no CREATE.
        }
    }
    override fun close() = native { db.close() }
    fun createStatement() = Statements(db)
    fun prepareStatement(sql: String) = native { Prepared(db, db.prepare(sql)) }
}

internal class Statements(private val db: SQLiteConnection) : AutoCloseable {
    fun execute(sql: String) = native { db.prepare(sql).use { while (it.step()) { /* Drain PRAGMA rows. */ } } }
    fun executeQuery(sql: String) = native { Rows(db.prepare(sql)) }
    override fun close() {} // Every native statement is scoped by execute or its returned Rows.
}
internal class Prepared(private val db: SQLiteConnection, private val statement: SQLiteStatement) : AutoCloseable {
    fun setString(index: Int, value: String) = native { statement.bindText(index, value) }
    fun setLong(index: Int, value: Long) = native { statement.bindLong(index, value) }
    fun setInt(index: Int, value: Int) = setLong(index, value.toLong())
    fun setBytes(index: Int, value: ByteArray) = native { statement.bindBlob(index, value) }
    fun executeUpdate(): Int = native {
        check(!statement.step()) { "Unexpected rows from update" }
        db.prepare("SELECT changes()").use { check(it.step()); it.getLong(0).toInt() }
    }
    override fun close() = native { statement.close() }
}
internal class Rows(private val statement: SQLiteStatement) : AutoCloseable {
    fun next(): Boolean = native { statement.step() }
    private fun index(name: String): Int = native {
        (0 until statement.getColumnCount()).single { statement.getColumnName(it) == name } + 1
    }
    fun getString(index: Int): String = native { statement.getText(index - 1) }
    fun getString(name: String) = getString(index(name))
    fun getLong(index: Int): Long = native { statement.getLong(index - 1) }
    fun getLong(name: String) = getLong(index(name))
    fun getInt(index: Int) = getLong(index).toInt()
    fun getInt(name: String) = getInt(index(name))
    fun getBytes(index: Int): ByteArray = native { statement.getBlob(index - 1) }
    fun getBytes(name: String) = getBytes(index(name))
    override fun close() = native { statement.close() }
}
