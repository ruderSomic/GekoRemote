package org.geko.gekoremote.service

import org.geko.gekoremote.model.Connection
import org.geko.gekoremote.model.ConnectionType
import java.nio.file.Files
import java.nio.file.Path

data class ImportResult(
    val imported: List<Connection>,
    val skippedDuplicates: Int,
    val failedFiles: List<Pair<Path, String>>
)

/**
 * Importa archivos `.rdp` existentes (individuales o por carpeta) hacia SQLite.
 */
class ImportService(
    private val connectionService: ConnectionService,
    private val rdpFileService: RdpFileService
) {
    fun importDirectory(
        directory: Path,
        defaultClient: String = "",
        defaultGroup: String = "",
        recursive: Boolean = false
    ): ImportResult {
        if (!Files.isDirectory(directory)) {
            return ImportResult(emptyList(), 0, listOf(directory to "La carpeta no existe."))
        }

        val maxDepth = if (recursive) Int.MAX_VALUE else 1
        val files = Files.walk(directory, maxDepth).use { stream ->
            stream
                .filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".rdp", ignoreCase = true) }
                .sorted()
                .toList()
        }
        return importFiles(files, defaultClient, defaultGroup)
    }

    fun importFiles(
        files: List<Path>,
        defaultClient: String = "",
        defaultGroup: String = ""
    ): ImportResult {
        val existingPaths = connectionService.getAll()
            .mapNotNull { conn ->
                conn.rutaRdp.takeIf { it.isNotBlank() }?.let { normalizePath(Path.of(it)) }
            }
            .toMutableSet()

        val imported = mutableListOf<Connection>()
        var skipped = 0
        val failed = mutableListOf<Pair<Path, String>>()

        for (file in files) {
            val normalized = normalizePath(file)
            if (normalized in existingPaths) {
                skipped++
                continue
            }

            runCatching {
                val parsed = rdpFileService.parseRdpFile(file)
                val connection = Connection(
                    nombre = parsed.nombre.ifBlank { file.fileName.toString().removeSuffix(".rdp") },
                    cliente = defaultClient.trim(),
                    grupo = defaultGroup.trim(),
                    ip = parsed.ip,
                    puerto = parsed.puerto,
                    tipo = ConnectionType.RDP,
                    usuario = parsed.usuario,
                    password = parsed.password,
                    rutaRdp = file.toAbsolutePath().normalize().toString()
                )
                connectionService.save(connection)
            }.onSuccess { saved ->
                imported.add(saved)
                existingPaths.add(normalized)
            }.onFailure { err ->
                failed.add(file to (err.message ?: err::class.simpleName.orEmpty()))
            }
        }

        return ImportResult(
            imported = imported,
            skippedDuplicates = skipped,
            failedFiles = failed
        )
    }

    private fun normalizePath(path: Path): String =
        path.toAbsolutePath().normalize().toString().lowercase()
}
