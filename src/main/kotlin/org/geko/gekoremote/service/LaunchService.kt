package org.geko.gekoremote.service

import org.geko.gekoremote.model.AppSettings
import org.geko.gekoremote.model.Connection
import org.geko.gekoremote.model.ConnectionType
import java.nio.file.Files
import java.nio.file.Path

/**
 * Abstracción para lanzar procesos externos, permitiendo pruebas unitarias sin abrir aplicaciones reales.
 */
fun interface ProcessLauncher {
    fun start(command: List<String>)
}

class SystemProcessLauncher : ProcessLauncher {
    override fun start(command: List<String>) {
        ProcessBuilder(command).start()
    }
}

sealed interface LaunchResult {
    data class Success(
        val command: List<String>,
        val updatedConnection: Connection?
    ) : LaunchResult

    data class Failure(val message: String) : LaunchResult
}

/**
 * Servicio responsable de abrir conexiones remotas (RDP, SSH, PuTTY, VNC, SQL Server,
 * carpetas compartidas y URLs de administración) y registrar fecha y contador de uso.
 */
class LaunchService(
    private val connectionService: ConnectionService,
    private val processLauncher: ProcessLauncher = SystemProcessLauncher(),
    private val fileExists: (Path) -> Boolean = { Files.exists(it) },
    private val settingsProvider: () -> AppSettings = { AppSettings() }
) {
    fun launch(connection: Connection): LaunchResult {
        val prepared = connectionService.ensureManagedRdpFile(connection)
        val settings = settingsProvider()
        val commandResult = buildCommand(prepared, settings)
        val command = commandResult.getOrElse { error ->
            return LaunchResult.Failure(error.message ?: "No se pudo construir el comando de conexión.")
        }

        return try {
            processLauncher.start(command)
            val updated = if (prepared.id > 0L) {
                connectionService.recordLaunch(prepared.id)
            } else {
                prepared
            }
            LaunchResult.Success(command, updated)
        } catch (ex: Exception) {
            LaunchResult.Failure("Error al iniciar la conexión: ${ex.message ?: ex::class.simpleName}")
        }
    }

    fun buildCommand(
        connection: Connection,
        settings: AppSettings = settingsProvider()
    ): Result<List<String>> = when (connection.tipo) {
        ConnectionType.RDP -> buildRdpCommand(connection)
        ConnectionType.SSH -> buildSshCommand(connection, settings)
        ConnectionType.PUTTY -> buildPuttyCommand(connection, settings)
        ConnectionType.VNC -> buildVncCommand(connection, settings)
        ConnectionType.SQL_SERVER -> buildSqlServerCommand(connection, settings)
        ConnectionType.SHARED_FOLDER -> buildSharedFolderCommand(connection)
        ConnectionType.ADMIN_URL -> buildAdminUrlCommand(connection)
        ConnectionType.OTHER -> Result.failure(
            UnsupportedOperationException(
                "El tipo 'Otro' es solo informativo. Cambia el tipo a RDP, SSH, PuTTY, VNC, SQL Server, Carpeta compartida o URL Admin."
            )
        )
    }

    private fun buildRdpCommand(connection: Connection): Result<List<String>> {
        if (connection.rutaRdp.isNotBlank()) {
            val rdpPath = Path.of(connection.rutaRdp)
            if (!fileExists(rdpPath)) {
                return Result.failure(
                    IllegalStateException("El archivo .rdp no existe en la ruta indicada: ${connection.rutaRdp}")
                )
            }
            return Result.success(listOf("mstsc.exe", connection.rutaRdp))
        }

        if (connection.ip.isBlank()) {
            return Result.failure(
                IllegalArgumentException("La conexión RDP no tiene IP/Host ni archivo .rdp configurado.")
            )
        }

        val target = if (connection.puerto > 0 && connection.puerto != ConnectionType.RDP.defaultPort) {
            "${connection.ip}:${connection.puerto}"
        } else {
            connection.ip
        }

        return Result.success(listOf("mstsc.exe", "/v:$target"))
    }

    private fun buildSshCommand(connection: Connection, settings: AppSettings): Result<List<String>> {
        if (connection.ip.isBlank()) {
            return Result.failure(IllegalArgumentException("La conexión SSH requiere una IP o Host."))
        }
        val sshBin = settings.sshCommand.ifBlank { "ssh.exe" }
        val target = if (connection.usuario.isNotBlank()) {
            "${connection.usuario}@${connection.ip}"
        } else {
            connection.ip
        }
        val port = if (connection.puerto > 0) connection.puerto else ConnectionType.SSH.defaultPort
        val title = "SSH - ${connection.nombre}"

        val cmd = mutableListOf("cmd.exe", "/c", "start", title, sshBin)
        if (port != ConnectionType.SSH.defaultPort) {
            cmd.addAll(listOf("-p", port.toString()))
        }
        cmd.add(target)
        return Result.success(cmd)
    }

    private fun buildPuttyCommand(connection: Connection, settings: AppSettings): Result<List<String>> {
        if (connection.ip.isBlank()) {
            return Result.failure(IllegalArgumentException("La conexión PuTTY requiere una IP o Host."))
        }
        val puttyBin = resolveExecutable(
            configured = settings.puttyPath,
            defaultName = "putty.exe",
            commonPaths = listOf(
                "C:\\Program Files\\PuTTY\\putty.exe",
                "C:\\Program Files (x86)\\PuTTY\\putty.exe"
            )
        )
        val port = if (connection.puerto > 0) connection.puerto else ConnectionType.PUTTY.defaultPort
        val cmd = mutableListOf(puttyBin, "-ssh", connection.ip, "-P", port.toString())
        if (connection.usuario.isNotBlank()) {
            cmd.addAll(listOf("-l", connection.usuario))
        }
        if (connection.password.isNotBlank()) {
            cmd.addAll(listOf("-pw", connection.password))
        }
        return Result.success(cmd)
    }

    private fun buildVncCommand(connection: Connection, settings: AppSettings): Result<List<String>> {
        if (connection.ip.isBlank()) {
            return Result.failure(IllegalArgumentException("La conexión VNC requiere una IP o Host."))
        }
        val vncBin = resolveExecutable(
            configured = settings.vncPath,
            defaultName = "vncviewer.exe",
            commonPaths = listOf(
                "C:\\Program Files\\RealVNC\\VNC Viewer\\vncviewer.exe",
                "C:\\Program Files\\TightVNC\\tvnviewer.exe",
                "C:\\Program Files\\uvnc bvba\\UltraVNC\\vncviewer.exe"
            )
        )
        val port = if (connection.puerto > 0) connection.puerto else ConnectionType.VNC.defaultPort
        val target = "${connection.ip}::$port"
        return Result.success(listOf(vncBin, target))
    }

    private fun buildSqlServerCommand(connection: Connection, settings: AppSettings): Result<List<String>> {
        if (connection.ip.isBlank()) {
            return Result.failure(IllegalArgumentException("La conexión SQL Server requiere un servidor o IP."))
        }
        val ssmsBin = resolveExecutable(
            configured = settings.ssmsPath,
            defaultName = "ssms.exe",
            commonPaths = listOf(
                "C:\\Program Files (x86)\\Microsoft SQL Server Management Studio 20\\Common7\\IDE\\Ssms.exe",
                "C:\\Program Files (x86)\\Microsoft SQL Server Management Studio 19\\Common7\\IDE\\Ssms.exe",
                "C:\\Program Files (x86)\\Microsoft SQL Server Management Studio 18\\Common7\\IDE\\Ssms.exe"
            )
        )
        val server = if (connection.puerto > 0 && connection.puerto != ConnectionType.SQL_SERVER.defaultPort) {
            "${connection.ip},${connection.puerto}"
        } else {
            connection.ip
        }
        val cmd = mutableListOf(ssmsBin, "-S", server)
        if (connection.usuario.isNotBlank()) {
            cmd.addAll(listOf("-U", connection.usuario))
        }
        return Result.success(cmd)
    }

    private fun buildSharedFolderCommand(connection: Connection): Result<List<String>> {
        val raw = connection.ip.trim()
        if (raw.isBlank()) {
            return Result.failure(IllegalArgumentException("Indica la ruta UNC o IP de la carpeta compartida."))
        }
        val unc = if (raw.startsWith("\\\\")) raw else "\\\\$raw"
        return Result.success(listOf("explorer.exe", unc))
    }

    private fun buildAdminUrlCommand(connection: Connection): Result<List<String>> {
        val raw = connection.ip.trim()
        if (raw.isBlank()) {
            return Result.failure(IllegalArgumentException("Indica la URL o host de administración."))
        }
        val url = when {
            raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true) -> raw
            connection.puerto == 80 -> "http://$raw"
            connection.puerto > 0 && connection.puerto != 443 -> "https://$raw:${connection.puerto}"
            else -> "https://$raw"
        }
        return Result.success(listOf("rundll32.exe", "url.dll,FileProtocolHandler", url))
    }

    private fun resolveExecutable(
        configured: String,
        defaultName: String,
        commonPaths: List<String>
    ): String {
        val trimmed = configured.trim()
        if (trimmed.isNotBlank() && trimmed != defaultName) {
            return trimmed
        }
        for (candidate in commonPaths) {
            if (fileExists(Path.of(candidate))) {
                return candidate
            }
        }
        return trimmed.ifBlank { defaultName }
    }
}
