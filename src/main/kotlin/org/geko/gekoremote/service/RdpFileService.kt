package org.geko.gekoremote.service

import com.sun.jna.Platform
import com.sun.jna.platform.win32.Crypt32Util
import org.geko.gekoremote.model.Connection
import org.geko.gekoremote.model.ConnectionType
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * Datos relevantes extraídos al importar/seleccionar un archivo `.rdp`.
 */
data class ParsedRdpData(
    val nombre: String,
    val ip: String,
    val puerto: Int,
    val usuario: String,
    val password: String
)

/**
 * Genera, lee y mantiene archivos `.rdp` dentro de una carpeta administrada
 * (por defecto `C:\Users\<usuario>\Documents\ConexionRemota`).
 */
class RdpFileService(
    val managedDirectory: Path = defaultManagedDirectory()
) {
    /**
     * Extrae nombre, IP/host, puerto, usuario y contraseña (si fue cifrada por el usuario actual con DPAPI)
     * desde un archivo `.rdp` en UTF-8 o UTF-16LE.
     */
    fun parseRdpFile(path: Path): ParsedRdpData {
        val content = readRdpText(path)
        val properties = mutableMapOf<String, String>()

        content.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            val firstColon = line.indexOf(':')
            if (firstColon <= 0) return@forEach
            val secondColon = line.indexOf(':', firstColon + 1)
            if (secondColon <= firstColon) return@forEach

            val key = line.substring(0, firstColon).trim().lowercase()
            val value = line.substring(secondColon + 1).trim()
            properties[key] = value
        }

        val rawAddress = properties["full address"]
            ?.takeIf { it.isNotBlank() }
            ?: properties["alternate full address"].orEmpty()
        val (ip, port) = parseAddressAndPort(rawAddress)

        val rawUser = properties["username"].orEmpty()
        val domain = properties["domain"].orEmpty()
        val fullUser = when {
            rawUser.isBlank() -> ""
            domain.isNotBlank() && !rawUser.contains('\\') && !rawUser.contains('@') -> "$domain\\$rawUser"
            else -> rawUser
        }

        val password = properties["password 51"]
            ?.let(::decodeRdpPasswordHex)
            .orEmpty()

        val fileName = path.fileName?.toString().orEmpty()
        val baseName = if (fileName.endsWith(".rdp", ignoreCase = true)) {
            fileName.dropLast(4)
        } else {
            fileName
        }

        return ParsedRdpData(
            nombre = baseName,
            ip = ip,
            puerto = port,
            usuario = fullUser,
            password = password
        )
    }

    private fun readRdpText(path: Path): String {
        val bytes = Files.readAllBytes(path)
        if (bytes.isEmpty()) return ""

        return when {
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
                String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
            bytes.size >= 4 && bytes[1] == 0.toByte() && bytes[3] == 0.toByte() ->
                String(bytes, StandardCharsets.UTF_16LE)
            else -> String(bytes, StandardCharsets.UTF_8)
        }
    }

    private fun parseAddressAndPort(rawAddress: String): Pair<String, Int> {
        val trimmed = rawAddress.trim()
        if (trimmed.isEmpty()) return "" to ConnectionType.RDP.defaultPort

        if (trimmed.startsWith("[")) {
            val closeBracket = trimmed.indexOf(']')
            if (closeBracket > 0) {
                val host = trimmed.substring(1, closeBracket)
                val remainder = trimmed.substring(closeBracket + 1)
                val port = if (remainder.startsWith(":")) {
                    remainder.drop(1).toIntOrNull()?.takeIf { it in 1..65535 }
                } else {
                    null
                }
                return host to (port ?: ConnectionType.RDP.defaultPort)
            }
        }

        val firstColon = trimmed.indexOf(':')
        val lastColon = trimmed.lastIndexOf(':')
        if (firstColon > 0 && firstColon == lastColon) {
            val host = trimmed.substring(0, lastColon).trim()
            val port = trimmed.substring(lastColon + 1).trim().toIntOrNull()?.takeIf { it in 1..65535 }
            if (port != null) {
                return host to port
            }
        }

        return trimmed to ConnectionType.RDP.defaultPort
    }

    private fun decodeRdpPasswordHex(hex: String): String? {
        if (hex.isBlank() || !Platform.isWindows()) return null
        val cleaned = hex.trim()
        if (cleaned.length % 2 != 0) return null

        return runCatching {
            val encryptedBytes = ByteArray(cleaned.length / 2) { idx ->
                cleaned.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
            val plainBytes = Crypt32Util.cryptUnprotectData(encryptedBytes)
            String(plainBytes, StandardCharsets.UTF_16LE).trimEnd('\u0000')
        }.getOrNull()
    }
    fun isManagedPath(rawPath: String): Boolean {
        if (rawPath.isBlank()) return false
        return runCatching {
            val normalizedTarget = Path.of(rawPath).toAbsolutePath().normalize()
            val normalizedBase = managedDirectory.toAbsolutePath().normalize()
            normalizedTarget.startsWith(normalizedBase)
        }.getOrDefault(false)
    }

    /**
     * Crea o actualiza el archivo `.rdp` para la conexión RDP dada y devuelve su ruta.
     */
    fun generateOrUpdate(connection: Connection): Path {
        require(connection.tipo == ConnectionType.RDP) {
            "Solo se pueden generar archivos .rdp para conexiones RDP."
        }
        require(connection.ip.isNotBlank()) {
            "Se requiere una IP o Host para generar el archivo .rdp."
        }

        Files.createDirectories(managedDirectory)
        val targetPath = resolveTargetPath(connection)
        Files.writeString(targetPath, buildRdpContent(connection), StandardCharsets.UTF_8)
        return targetPath
    }

    /**
     * Elimina el archivo `.rdp` solo si pertenece a la carpeta administrada.
     */
    fun deleteIfManaged(rawPath: String) {
        if (!isManagedPath(rawPath)) return
        runCatching {
            Files.deleteIfExists(Path.of(rawPath))
        }
    }

    fun buildRdpContent(connection: Connection): String {
        val fullAddress = if (connection.puerto > 0 && connection.puerto != ConnectionType.RDP.defaultPort) {
            "${connection.ip}:${connection.puerto}"
        } else {
            connection.ip
        }

        val lines = mutableListOf(
            "screen mode id:i:2",
            "desktopwidth:i:1920",
            "desktopheight:i:1080",
            "session bpp:i:32",
            "compression:i:1",
            "keyboardhook:i:2",
            "audiocapturemode:i:0",
            "videoplaybackmode:i:1",
            "connection type:i:7",
            "networkautodetect:i:1",
            "bandwidthautodetect:i:1",
            "displayconnectionbar:i:1",
            "enableworkspacereconnect:i:0",
            "disable wallpaper:i:0",
            "allow font smoothing:i:1",
            "allow desktop composition:i:1",
            "disable full window drag:i:1",
            "disable menu anims:i:1",
            "disable themes:i:0",
            "disable cursor setting:i:0",
            "bitmapcachepersistenable:i:1",
            "full address:s:$fullAddress",
            "audiomode:i:0",
            "redirectprinters:i:0",
            "redirectcomports:i:0",
            "redirectsmartcards:i:0",
            "redirectclipboard:i:1",
            "redirectposdevices:i:0",
            "autoreconnection enabled:i:1",
            "authentication level:i:2",
            "negotiate security layer:i:1",
            "enablecredsspsupport:i:1",
            "remoteapplicationmode:i:0",
            "gatewayusagemethod:i:4",
            "gatewaycredentialssource:i:4",
            "gatewayprofileusagemethod:i:0",
            "promptcredentialonce:i:0",
            "use redirection server name:i:0"
        )

        if (connection.usuario.isNotBlank()) {
            lines.add("username:s:${connection.usuario}")
        }

        val encryptedHex = encodeRdpPasswordHex(connection.password)
        if (encryptedHex != null) {
            lines.add("prompt for credentials:i:0")
            lines.add("password 51:b:$encryptedHex")
        } else {
            lines.add("prompt for credentials:i:1")
        }

        return lines.joinToString(separator = "\r\n", postfix = "\r\n")
    }

    private fun resolveTargetPath(connection: Connection): Path {
        if (connection.rutaRdp.isNotBlank() && isManagedPath(connection.rutaRdp)) {
            return Path.of(connection.rutaRdp)
        }

        val baseName = buildSafeFileName(connection)
        val primary = managedDirectory.resolve("$baseName.rdp")
        if (!Files.exists(primary)) {
            return primary
        }

        if (connection.id > 0L) {
            val withId = managedDirectory.resolve("${baseName}_${connection.id}.rdp")
            if (!Files.exists(withId)) return withId
        }

        var suffix = 2
        while (true) {
            val candidate = managedDirectory.resolve("${baseName}_$suffix.rdp")
            if (!Files.exists(candidate)) return candidate
            suffix++
        }
    }

    private fun buildSafeFileName(connection: Connection): String {
        val raw = listOf(connection.cliente, connection.nombre)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" - ")
            .ifBlank { connection.ip.ifBlank { "conexion" } }

        return raw
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trimEnd('.')
            .ifBlank { "conexion" }
    }

    private fun encodeRdpPasswordHex(password: String): String? {
        if (password.isEmpty() || !Platform.isWindows()) return null
        return runCatching {
            val utf16Bytes = password.toByteArray(StandardCharsets.UTF_16LE)
            val protectedBytes = Crypt32Util.cryptProtectData(utf16Bytes)
            protectedBytes.joinToString("") { byte -> "%02X".format(byte) }
        }.getOrNull()
    }

    companion object {
        fun defaultManagedDirectory(): Path =
            Path.of(System.getProperty("user.home"), "Documents", "ConexionRemota")
    }
}
