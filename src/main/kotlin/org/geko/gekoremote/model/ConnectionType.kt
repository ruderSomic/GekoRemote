package org.geko.gekoremote.model

/**
 * Tipos de conexión remota e integraciones soportadas por GekoRemote.
 */
enum class ConnectionType(
    val displayName: String,
    val defaultPort: Int
) {
    RDP("RDP", 3389),
    SSH("SSH", 22),
    PUTTY("PuTTY", 22),
    VNC("VNC", 5900),
    SQL_SERVER("SQL Server", 1433),
    SHARED_FOLDER("Carpeta compartida", 445),
    ADMIN_URL("URL Admin", 443),
    OTHER("Otro", 0);

    override fun toString(): String = displayName

    companion object {
        fun fromString(value: String?): ConnectionType {
            if (value.isNullOrBlank()) return RDP
            val normalized = value.trim()
            return entries.firstOrNull {
                it.name.equals(normalized, ignoreCase = true) ||
                    it.displayName.equals(normalized, ignoreCase = true)
            } ?: RDP
        }
    }
}
