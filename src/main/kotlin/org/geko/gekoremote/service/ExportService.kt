package org.geko.gekoremote.service

import org.geko.gekoremote.model.Connection
import org.geko.gekoremote.repository.DatabaseManager
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * Exporta conexiones a JSON y genera respaldos consistentes de la base de datos SQLite.
 */
class ExportService(
    private val databaseManager: DatabaseManager
) {
    fun exportToJson(
        connections: List<Connection>,
        targetFile: Path,
        includePasswords: Boolean = false
    ) {
        val parent = targetFile.toAbsolutePath().parent
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent)
        }
        Files.writeString(targetFile, toJson(connections, includePasswords), StandardCharsets.UTF_8)
    }

    fun backupSqlite(targetFile: Path) {
        databaseManager.backupTo(targetFile)
    }

    fun toJson(connections: List<Connection>, includePasswords: Boolean = false): String {
        val sb = StringBuilder()
        sb.append("[\n")
        connections.forEachIndexed { index, conn ->
            sb.append("  {\n")
            appendJsonField(sb, "id", conn.id, trailingComma = true)
            appendJsonField(sb, "nombre", conn.nombre, trailingComma = true)
            appendJsonField(sb, "cliente", conn.cliente, trailingComma = true)
            appendJsonField(sb, "grupo", conn.grupo, trailingComma = true)
            appendJsonField(sb, "ip", conn.ip, trailingComma = true)
            appendJsonField(sb, "puerto", conn.puerto, trailingComma = true)
            appendJsonField(sb, "tipo", conn.tipo.name, trailingComma = true)
            appendJsonField(sb, "usuario", conn.usuario, trailingComma = true)
            appendJsonField(
                sb,
                "password",
                if (includePasswords) conn.password else "",
                trailingComma = true
            )
            appendJsonField(sb, "ruta_rdp", conn.rutaRdp, trailingComma = true)
            appendJsonField(sb, "descripcion", conn.descripcion, trailingComma = true)
            appendJsonField(sb, "favorito", conn.favorito, trailingComma = true)
            appendJsonField(sb, "ultima_conexion", conn.ultimaConexion?.toString(), trailingComma = true)
            appendJsonField(sb, "cantidad_conexiones", conn.cantidadConexiones, trailingComma = true)
            appendJsonField(sb, "color", conn.color, trailingComma = true)
            appendJsonField(sb, "icono", conn.icono, trailingComma = true)
            appendJsonField(sb, "tags", conn.tags, trailingComma = false)
            sb.append("  }")
            if (index < connections.lastIndex) sb.append(',')
            sb.append('\n')
        }
        sb.append("]\n")
        return sb.toString()
    }

    private fun appendJsonField(sb: StringBuilder, key: String, value: Any?, trailingComma: Boolean) {
        sb.append("    \"").append(escapeJson(key)).append("\": ")
        when (value) {
            null -> sb.append("null")
            is Number, is Boolean -> sb.append(value.toString())
            else -> sb.append('"').append(escapeJson(value.toString())).append('"')
        }
        if (trailingComma) sb.append(',')
        sb.append('\n')
    }

    private fun escapeJson(raw: String): String {
        val out = StringBuilder(raw.length + 8)
        for (ch in raw) {
            when (ch) {
                '\\' -> out.append("\\\\")
                '"' -> out.append("\\\"")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (ch < ' ') {
                    out.append(String.format("\\u%04x", ch.code))
                } else {
                    out.append(ch)
                }
            }
        }
        return out.toString()
    }
}
