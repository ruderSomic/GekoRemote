package org.geko.gekoremote.service

import org.geko.gekoremote.model.Connection
import org.geko.gekoremote.model.ConnectionType
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path

data class PingResult(
    val host: String,
    val port: Int,
    val icmpReachable: Boolean,
    val portOpen: Boolean,
    val latencyMs: Long?,
    val errorMessage: String? = null
) {
    val isHealthy: Boolean
        get() = if (port > 0) portOpen else icmpReachable

    fun statusLabel(): String {
        if (host.isBlank()) return errorMessage ?: "Sin host configurado"
        val rtt = latencyMs?.let { " ($it ms)" } ?: ""
        return when {
            port > 0 && portOpen -> "En línea · Puerto $port OK$rtt"
            port > 0 && icmpReachable -> "Host OK · Puerto $port cerrado"
            port > 0 -> "Sin respuesta (puerto $port)"
            icmpReachable -> "Host responde$rtt"
            else -> "Sin respuesta"
        }
    }
}

/**
 * Abstracción de sondeo de red para facilitar pruebas determinísticas.
 */
fun interface NetworkProbe {
    fun probe(host: String, port: Int, timeoutMs: Int): PingResult
}

class SystemNetworkProbe : NetworkProbe {
    override fun probe(host: String, port: Int, timeoutMs: Int): PingResult {
        var portOpen = false
        var latencyMs: Long? = null
        var errorMsg: String? = null

        if (port > 0) {
            val start = System.nanoTime()
            runCatching {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), timeoutMs)
                }
                portOpen = true
                latencyMs = ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L)
            }.onFailure { err ->
                errorMsg = err.message
            }
        }

        val icmpReachable = if (portOpen) {
            true
        } else {
            val start = System.nanoTime()
            runCatching {
                val reachable = InetAddress.getByName(host).isReachable(timeoutMs)
                if (reachable && latencyMs == null) {
                    latencyMs = ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L)
                }
                reachable
            }.getOrDefault(false)
        }

        return PingResult(
            host = host,
            port = port,
            icmpReachable = icmpReachable,
            portOpen = portOpen,
            latencyMs = latencyMs,
            errorMessage = if (portOpen || icmpReachable) null else errorMsg
        )
    }
}

/**
 * Realiza comprobación previa de ping y puerto TCP (por ejemplo 3389 para RDP).
 */
class PingService(
    private val rdpFileService: RdpFileService = RdpFileService(),
    private val networkProbe: NetworkProbe = SystemNetworkProbe()
) {
    fun check(connection: Connection, timeoutMs: Int = 2000): PingResult {
        val (host, port) = resolveTarget(connection)
        if (host.isBlank()) {
            return PingResult(
                host = "",
                port = port,
                icmpReachable = false,
                portOpen = false,
                latencyMs = null,
                errorMessage = "No hay IP o host para verificar."
            )
        }
        return networkProbe.probe(host, port, timeoutMs)
    }

    fun resolveTarget(connection: Connection): Pair<String, Int> {
        var host = extractHost(connection.ip, connection.tipo)
        var port = when {
            connection.tipo == ConnectionType.SHARED_FOLDER ->
                if (connection.puerto > 0 && connection.puerto != ConnectionType.RDP.defaultPort) {
                    connection.puerto
                } else {
                    ConnectionType.SHARED_FOLDER.defaultPort
                }
            connection.puerto > 0 -> connection.puerto
            else -> connection.tipo.defaultPort
        }

        if (host.isBlank() && connection.rutaRdp.isNotBlank()) {
            val rdpPath = Path.of(connection.rutaRdp)
            if (Files.exists(rdpPath)) {
                runCatching { rdpFileService.parseRdpFile(rdpPath) }.getOrNull()?.let { parsed ->
                    host = parsed.ip
                    if (parsed.puerto > 0) port = parsed.puerto
                }
            }
        }

        if (connection.tipo == ConnectionType.ADMIN_URL && connection.ip.isNotBlank()) {
            val uri = runCatching {
                val raw = connection.ip.trim()
                val normalized = if (raw.contains("://")) raw else "https://$raw"
                URI(normalized)
            }.getOrNull()
            if (uri != null && !uri.host.isNullOrBlank()) {
                host = uri.host
                if (uri.port > 0) {
                    port = uri.port
                } else if (port <= 0) {
                    port = if (uri.scheme.equals("http", ignoreCase = true)) 80 else 443
                }
            }
        }

        return host to port
    }

    private fun extractHost(rawIp: String, type: ConnectionType): String {
        val trimmed = rawIp.trim()
        if (trimmed.isEmpty()) return ""
        if (type == ConnectionType.SHARED_FOLDER || trimmed.startsWith("\\\\")) {
            return trimmed.trimStart('\\').substringBefore('\\').trim()
        }
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return runCatching { URI(trimmed).host.orEmpty() }.getOrDefault(trimmed)
        }
        return trimmed
    }
}
