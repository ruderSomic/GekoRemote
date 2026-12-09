package org.geko.gekoremote.service

import com.sun.jna.Platform
import org.geko.gekoremote.model.Connection
import org.geko.gekoremote.model.ConnectionType
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

data class EmbeddedRdpTarget(
    val server: String,
    val port: Int,
    val username: String,
    val password: String
)

/**
 * Administra la extracción del binario `GekoRdpHost.exe` y la resolución de credenciales
 * para sesiones RDP embebidas dentro de pestañas.
 */
class RdpHostManager(
    private val binDirectory: Path = defaultBinDirectory(),
    private val rdpFileService: RdpFileService = RdpFileService()
) {
    fun isEmbeddedSupported(): Boolean {
        if (!Platform.isWindows()) return false
        return runCatching { ensureHostExecutable() }.map { Files.isRegularFile(it) }.getOrDefault(false)
    }

    fun ensureHostExecutable(): Path {
        Files.createDirectories(binDirectory)
        val target = binDirectory.resolve(HOST_EXE_NAME)
        val resourceBytes = RdpHostManager::class.java
            .getResourceAsStream(HOST_RESOURCE_PATH)
            ?.use { it.readAllBytes() }
            ?: error("No se encontró el recurso $HOST_RESOURCE_PATH")

        val needsWrite = !Files.exists(target) || Files.size(target) != resourceBytes.size.toLong()
        if (needsWrite) {
            val temp = binDirectory.resolve("$HOST_EXE_NAME.tmp")
            Files.write(temp, resourceBytes)
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING)
        }
        return target
    }

    fun resolveTarget(connection: Connection): Result<EmbeddedRdpTarget> {
        if (connection.tipo != ConnectionType.RDP) {
            return Result.failure(IllegalArgumentException("Solo las conexiones RDP pueden embeberse en pestañas RDP."))
        }

        var server = connection.ip.trim()
        var port = if (connection.puerto > 0) connection.puerto else ConnectionType.RDP.defaultPort
        var user = connection.usuario.trim()
        var password = connection.password

        if ((server.isBlank() || user.isBlank() || password.isBlank()) && connection.rutaRdp.isNotBlank()) {
            val rdpPath = Path.of(connection.rutaRdp)
            if (Files.exists(rdpPath)) {
                runCatching { rdpFileService.parseRdpFile(rdpPath) }.getOrNull()?.let { parsed ->
                    if (server.isBlank()) server = parsed.ip
                    if (connection.puerto <= 0 && parsed.puerto > 0) port = parsed.puerto
                    if (user.isBlank()) user = parsed.usuario
                    if (password.isBlank()) password = parsed.password
                }
            }
        }

        if (server.isBlank()) {
            return Result.failure(IllegalArgumentException("La conexión '${connection.nombre}' no tiene IP/Host configurado."))
        }

        return Result.success(
            EmbeddedRdpTarget(
                server = server,
                port = port,
                username = user,
                password = password
            )
        )
    }

    companion object {
        const val HOST_EXE_NAME = "GekoRdpHost.exe"
        const val HOST_RESOURCE_PATH = "/org/geko/gekoremote/native/$HOST_EXE_NAME"

        fun defaultBinDirectory(): Path =
            Path.of(System.getProperty("user.home"), ".gekoremote", "bin")
    }
}
