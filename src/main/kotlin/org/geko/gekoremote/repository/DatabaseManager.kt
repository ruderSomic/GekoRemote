package org.geko.gekoremote.repository

import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection as SqlConnection
import java.sql.DriverManager

/**
 * Administra la conexión JDBC a SQLite y garantiza la creación del esquema inicial.
 */
class DatabaseManager(
    private val jdbcUrl: String = "jdbc:sqlite:${defaultDatabasePath()}"
) {
    init {
        ensureParentDirectoryExists(jdbcUrl)
        initializeSchema()
    }

    fun getConnection(): SqlConnection = DriverManager.getConnection(jdbcUrl)

    private fun initializeSchema() {
        getConnection().use { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS conexiones (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        nombre TEXT NOT NULL,
                        cliente TEXT DEFAULT '',
                        grupo TEXT DEFAULT '',
                        ip TEXT DEFAULT '',
                        puerto INTEGER DEFAULT 3389,
                        tipo TEXT NOT NULL DEFAULT 'RDP',
                        usuario TEXT DEFAULT '',
                        password TEXT DEFAULT '',
                        ruta_rdp TEXT DEFAULT '',
                        descripcion TEXT DEFAULT '',
                        favorito INTEGER NOT NULL DEFAULT 0,
                        ultima_conexion TEXT,
                        cantidad_conexiones INTEGER NOT NULL DEFAULT 0,
                        color TEXT DEFAULT '#2F81F7',
                        icono TEXT DEFAULT 'desktop',
                        tags TEXT DEFAULT ''
                    );
                    """.trimIndent()
                )
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_conexiones_nombre ON conexiones(nombre);")
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_conexiones_cliente ON conexiones(cliente);")
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS configuracion (
                        clave TEXT PRIMARY KEY,
                        valor TEXT NOT NULL DEFAULT ''
                    );
                    """.trimIndent()
                )
            }
        }
    }

    /**
     * Genera una copia consistente de la base de datos SQLite en [targetPath] usando VACUUM INTO.
     */
    fun backupTo(targetPath: Path) {
        val parent = targetPath.toAbsolutePath().parent
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent)
        }
        Files.deleteIfExists(targetPath)
        getConnection().use { conn ->
            conn.prepareStatement("VACUUM INTO ?").use { stmt ->
                stmt.setString(1, targetPath.toAbsolutePath().toString())
                stmt.execute()
            }
        }
    }

    private fun ensureParentDirectoryExists(url: String) {
        if (!url.startsWith("jdbc:sqlite:")) return
        val rawPath = url.removePrefix("jdbc:sqlite:")
        if (rawPath == ":memory:" || rawPath.startsWith("file::memory:")) return
        val parent = Path.of(rawPath).parent
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent)
        }
    }

    companion object {
        fun defaultDatabasePath(): Path =
            Path.of(System.getProperty("user.home"), ".gekoremote", "gekoremote.db")
    }
}
