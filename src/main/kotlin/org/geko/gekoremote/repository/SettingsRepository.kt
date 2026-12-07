package org.geko.gekoremote.repository

import org.geko.gekoremote.model.AppSettings

/**
 * Persiste preferencias de la aplicación en la tabla `configuracion` de SQLite.
 */
class SettingsRepository(
    private val databaseManager: DatabaseManager
) {
    fun load(): AppSettings {
        val values = mutableMapOf<String, String>()
        databaseManager.getConnection().use { conn ->
            conn.prepareStatement("SELECT clave, valor FROM configuracion").use { stmt ->
                stmt.executeQuery().use { rs ->
                    while (rs.next()) {
                        values[rs.getString("clave")] = rs.getString("valor").orEmpty()
                    }
                }
            }
        }

        val defaults = AppSettings()
        return AppSettings(
            darkTheme = values[KEY_DARK_THEME]?.toBooleanStrictOrNull() ?: defaults.darkTheme,
            pingBeforeConnect = values[KEY_PING_BEFORE_CONNECT]?.toBooleanStrictOrNull() ?: defaults.pingBeforeConnect,
            sshCommand = values[KEY_SSH_COMMAND]?.ifBlank { defaults.sshCommand } ?: defaults.sshCommand,
            puttyPath = values[KEY_PUTTY_PATH]?.ifBlank { defaults.puttyPath } ?: defaults.puttyPath,
            vncPath = values[KEY_VNC_PATH]?.ifBlank { defaults.vncPath } ?: defaults.vncPath,
            ssmsPath = values[KEY_SSMS_PATH]?.ifBlank { defaults.ssmsPath } ?: defaults.ssmsPath
        )
    }

    fun save(settings: AppSettings) {
        val pairs = mapOf(
            KEY_DARK_THEME to settings.darkTheme.toString(),
            KEY_PING_BEFORE_CONNECT to settings.pingBeforeConnect.toString(),
            KEY_SSH_COMMAND to settings.sshCommand.trim().ifBlank { "ssh.exe" },
            KEY_PUTTY_PATH to settings.puttyPath.trim().ifBlank { "putty.exe" },
            KEY_VNC_PATH to settings.vncPath.trim().ifBlank { "vncviewer.exe" },
            KEY_SSMS_PATH to settings.ssmsPath.trim().ifBlank { "ssms.exe" }
        )

        val sql = """
            INSERT INTO configuracion (clave, valor) VALUES (?, ?)
            ON CONFLICT(clave) DO UPDATE SET valor = excluded.valor
        """.trimIndent()

        databaseManager.getConnection().use { conn ->
            conn.prepareStatement(sql).use { stmt ->
                pairs.forEach { (key, value) ->
                    stmt.setString(1, key)
                    stmt.setString(2, value)
                    stmt.addBatch()
                }
                stmt.executeBatch()
            }
        }
    }

    companion object {
        private const val KEY_DARK_THEME = "dark_theme"
        private const val KEY_PING_BEFORE_CONNECT = "ping_before_connect"
        private const val KEY_SSH_COMMAND = "ssh_command"
        private const val KEY_PUTTY_PATH = "putty_path"
        private const val KEY_VNC_PATH = "vnc_path"
        private const val KEY_SSMS_PATH = "ssms_path"
    }
}
