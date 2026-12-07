package org.geko.gekoremote.model

import java.time.LocalDateTime

/**
 * Modelo de dominio que representa una fila de la tabla `conexiones`.
 */
data class Connection(
    val id: Long = 0L,
    val nombre: String,
    val cliente: String = "",
    val grupo: String = "",
    val ip: String = "",
    val puerto: Int = 3389,
    val tipo: ConnectionType = ConnectionType.RDP,
    val usuario: String = "",
    val password: String = "",
    val rutaRdp: String = "",
    val descripcion: String = "",
    val favorito: Boolean = false,
    val ultimaConexion: LocalDateTime? = null,
    val cantidadConexiones: Int = 0,
    val color: String = DEFAULT_COLOR,
    val icono: String = DEFAULT_ICON,
    val tags: String = ""
) {
    /**
     * Etiqueta legible del destino (`ip:puerto` o nombre del archivo `.rdp`).
     */
    fun endpointLabel(): String {
        if (ip.isNotBlank()) {
            return if (puerto > 0) "$ip:$puerto" else ip
        }
        return rutaRdp.substringAfterLast('\\').substringAfterLast('/').ifBlank { "Sin destino" }
    }

    companion object {
        const val DEFAULT_COLOR = "#2F81F7"
        const val DEFAULT_ICON = "desktop"
    }
}
