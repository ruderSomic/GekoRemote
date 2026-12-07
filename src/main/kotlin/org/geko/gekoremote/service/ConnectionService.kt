package org.geko.gekoremote.service

import org.geko.gekoremote.model.Connection
import org.geko.gekoremote.model.ConnectionType
import org.geko.gekoremote.repository.ConnectionRepository
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime

/**
 * Servicio de aplicación para CRUD, validación y búsqueda en tiempo real de conexiones.
 */
class ConnectionService(
    private val repository: ConnectionRepository,
    private val rdpFileService: RdpFileService? = null
) {
    fun getAll(): List<Connection> = repository.findAll()

    fun findById(id: Long): Connection? = repository.findById(id)

    fun save(connection: Connection): Connection {
        val normalizedPort = if (connection.puerto <= 0 && connection.tipo.defaultPort > 0) {
            connection.tipo.defaultPort
        } else {
            connection.puerto
        }

        val normalized = connection.copy(
            nombre = connection.nombre.trim(),
            cliente = connection.cliente.trim(),
            grupo = connection.grupo.trim(),
            ip = connection.ip.trim(),
            puerto = normalizedPort,
            usuario = connection.usuario.trim(),
            rutaRdp = connection.rutaRdp.trim(),
            descripcion = connection.descripcion.trim(),
            tags = connection.tags.trim()
        )

        validate(normalized)
        val saved = repository.save(normalized)
        // Solo actualiza si ya existe un archivo .rdp administrado en disco; si está vacío, se creará al conectarse.
        if (rdpFileService != null &&
            saved.tipo == ConnectionType.RDP &&
            saved.ip.isNotBlank() &&
            rdpFileService.isManagedPath(saved.rutaRdp) &&
            Files.exists(Path.of(saved.rutaRdp))
        ) {
            return syncManagedRdpFile(saved, forceWrite = true)
        }
        return saved
    }

    fun parseRdpFile(path: Path): ParsedRdpData {
        val service = rdpFileService ?: RdpFileService()
        return service.parseRdpFile(path)
    }

    fun ensureManagedRdpFile(connection: Connection): Connection {
        val service = rdpFileService ?: return connection
        if (connection.tipo != ConnectionType.RDP || connection.ip.isBlank()) return connection
        val missingManaged = service.isManagedPath(connection.rutaRdp) &&
            !Files.exists(Path.of(connection.rutaRdp))
        if (connection.rutaRdp.isNotBlank() && !missingManaged) return connection
        return syncManagedRdpFile(connection, forceWrite = true)
    }

    private fun syncManagedRdpFile(connection: Connection, forceWrite: Boolean): Connection {
        val service = rdpFileService ?: return connection
        if (connection.tipo != ConnectionType.RDP || connection.ip.isBlank()) return connection

        val shouldManage = connection.rutaRdp.isBlank() || service.isManagedPath(connection.rutaRdp)
        if (!shouldManage || !forceWrite) return connection

        val generatedPath = service.generateOrUpdate(connection).toString()
        if (generatedPath == connection.rutaRdp) return connection

        val withRdpPath = connection.copy(rutaRdp = generatedPath)
        return if (withRdpPath.id > 0L) {
            repository.save(withRdpPath)
        } else {
            withRdpPath
        }
    }

    fun delete(id: Long): Boolean {
        val existing = repository.findById(id)
        val deleted = repository.deleteById(id)
        if (deleted && existing != null) {
            rdpFileService?.deleteIfManaged(existing.rutaRdp)
        }
        return deleted
    }

    fun toggleFavorite(id: Long): Connection? {
        val current = repository.findById(id) ?: return null
        return repository.setFavorite(id, !current.favorito)
    }

    fun recordLaunch(id: Long, connectedAt: LocalDateTime = LocalDateTime.now()): Connection? =
        repository.recordUsage(id, connectedAt)

    /**
     * Filtra conexiones en tiempo real por texto libre, cliente y favoritos.
     */
    fun filter(
        connections: List<Connection>,
        query: String,
        clientFilter: String? = null,
        favoritesOnly: Boolean = false
    ): List<Connection> {
        val tokens = query.trim()
            .lowercase()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }

        return connections.filter { conn ->
            if (favoritesOnly && !conn.favorito) return@filter false

            if (!clientFilter.isNullOrBlank()) {
                val matchesClient = when (clientFilter) {
                    NO_CLIENT_FILTER -> conn.cliente.isBlank()
                    else -> conn.cliente.equals(clientFilter, ignoreCase = true)
                }
                if (!matchesClient) return@filter false
            }

            if (tokens.isEmpty()) return@filter true

            val searchableFields = listOf(
                conn.nombre,
                conn.cliente,
                conn.grupo,
                conn.ip,
                conn.puerto.toString(),
                conn.tipo.displayName,
                conn.usuario,
                conn.tags,
                conn.descripcion,
                conn.rutaRdp
            ).joinToString(" ").lowercase()

            tokens.all { token -> searchableFields.contains(token) }
        }
    }

    private fun validate(connection: Connection) {
        require(connection.nombre.isNotBlank()) {
            "El nombre de la conexión es obligatorio."
        }
        require(connection.ip.isNotBlank() || connection.rutaRdp.isNotBlank()) {
            "Debes indicar una dirección IP/Host o seleccionar un archivo .rdp."
        }
        if (connection.ip.isNotBlank()) {
            require(connection.puerto in 1..65535) {
                "El puerto debe estar entre 1 y 65535."
            }
        }
    }

    companion object {
        const val NO_CLIENT_FILTER = "__NO_CLIENT__"
    }
}
