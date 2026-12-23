package app.illuc.backend.db

import app.illuc.backend.config.AppConfig
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.flywaydb.core.Flyway
import org.slf4j.LoggerFactory
import java.io.Closeable
import java.sql.Connection
import javax.sql.DataSource

class Database(
    private val dataSource: HikariDataSource,
) : Closeable {
    private val logger = LoggerFactory.getLogger(Database::class.java)

    val rawDataSource: DataSource
        get() = dataSource

    fun migrate() {
        val result = Flyway.configure()
            .dataSource(dataSource)
            .locations("classpath:db/migration")
            .validateOnMigrate(true)
            .load()
            .migrate()
        logger.info("Flyway migration finished: {} migrations applied, schema version={}", result.migrationsExecuted, result.targetSchemaVersion)
    }

    fun isReady(): Boolean =
        try {
            dataSource.connection.use { conn ->
                conn.prepareStatement("SELECT 1").use { stmt ->
                    stmt.queryTimeout = 3
                    stmt.executeQuery().use { rs ->
                        rs.next() && rs.getInt(1) == 1
                    }
                }
            }
        } catch (ex: Exception) {
            logger.warn("Database readiness check failed: {}", ex.message)
            false
        }

    fun <T> inTransaction(
        isolation: Int = Connection.TRANSACTION_READ_COMMITTED,
        readOnly: Boolean = false,
        block: (Connection) -> T,
    ): T {
        dataSource.connection.use { conn ->
            val previousAutoCommit = conn.autoCommit
            val previousIsolation = conn.transactionIsolation
            val previousReadOnly = conn.isReadOnly
            conn.autoCommit = false
            conn.transactionIsolation = isolation
            conn.isReadOnly = readOnly
            try {
                val result = block(conn)
                conn.commit()
                return result
            } catch (ex: Throwable) {
                runCatching { conn.rollback() }
                throw ex
            } finally {
                runCatching { conn.isReadOnly = previousReadOnly }
                runCatching { conn.transactionIsolation = previousIsolation }
                runCatching { conn.autoCommit = previousAutoCommit }
            }
        }
    }

    fun <T> withConnection(block: (Connection) -> T): T =
        dataSource.connection.use(block)

    override fun close() {
        dataSource.close()
    }

    companion object {
        fun connect(config: AppConfig): Database {
            val hikari = HikariConfig().apply {
                jdbcUrl = config.jdbcDatabaseUrl
                username = config.dbUser
                password = config.dbPassword
                maximumPoolSize = config.dbMaxPoolSize
                poolName = "illuc-hikari"
                connectionTimeout = 10_000
                idleTimeout = 300_000
                maxLifetime = 1_800_000
                isAutoCommit = true
            }
            return Database(HikariDataSource(hikari))
        }
    }
}
