package org.geko.gekoremote.model

/**
 * Preferencias de la aplicación y rutas de clientes externos persistidas en SQLite.
 */
data class AppSettings(
    val darkTheme: Boolean = true,
    val pingBeforeConnect: Boolean = false,
    val sshCommand: String = "ssh.exe",
    val puttyPath: String = "putty.exe",
    val vncPath: String = "vncviewer.exe",
    val ssmsPath: String = "ssms.exe"
)
