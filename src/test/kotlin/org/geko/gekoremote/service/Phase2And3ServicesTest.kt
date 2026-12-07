package org.geko.gekoremote.service

import org.geko.gekoremote.model.Connection
import org.geko.gekoremote.model.ConnectionType
import org.geko.gekoremote.repository.DatabaseManager
import org.geko.gekoremote.repository.SettingsRepository
import org.geko.gekoremote.repository.SqliteConnectionRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime

class Phase2And3ServicesTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `ImportService importa carpeta rdp y omite duplicados`() {
        val db = DatabaseManager("jdbc:sqlite:${tempDir.resolve("import-test.db")}")
        val rdpService = RdpFileService(tempDir.resolve("Managed"))
        val connService = ConnectionService(SqliteConnectionRepository(db, DpapiCryptoService()), rdpService)
        val importService = ImportService(connService, rdpService)

        val importFolder = tempDir.resolve("Importar")
        Files.createDirectories(importFolder)
        Files.writeString(importFolder.resolve("srv1.rdp"), "full address:s:10.1.1.10\r\nusername:s:admin\r\n")
        Files.writeString(importFolder.resolve("srv2.rdp"), "full address:s:10.1.1.20:3390\r\n")
        Files.writeString(importFolder.resolve("notas.txt"), "ignorar")

        val first = importService.importDirectory(importFolder, defaultClient = "ClienteX", defaultGroup = "Prod")
        assertEquals(2, first.imported.size)
        assertEquals(0, first.skippedDuplicates)
        assertTrue(first.failedFiles.isEmpty())
        assertEquals("ClienteX", first.imported.first().cliente)

        // Segunda pasada sobre la misma carpeta debe omitir ambos por duplicado
        val second = importService.importDirectory(importFolder)
        assertEquals(0, second.imported.size)
        assertEquals(2, second.skippedDuplicates)
    }

    @Test
    fun `ExportService exporta JSON seguro y respalda SQLite`() {
        val db = DatabaseManager("jdbc:sqlite:${tempDir.resolve("export-src.db")}")
        val repo = SqliteConnectionRepository(db, DpapiCryptoService())
        val saved = repo.save(
            Connection(
                nombre = "DB \"Prod\"",
                cliente = "Acme",
                ip = "192.168.1.100",
                puerto = 3389,
                tipo = ConnectionType.RDP,
                usuario = "sa",
                password = "TopSecretPassword",
                ultimaConexion = LocalDateTime.of(2026, 12, 5, 11, 0)
            )
        )

        val exportService = ExportService(db)
        val jsonNoPass = tempDir.resolve("export-safe.json")
        exportService.exportToJson(listOf(saved), jsonNoPass, includePasswords = false)
        val safeContent = Files.readString(jsonNoPass)
        assertTrue(safeContent.contains("DB \\\"Prod\\\""))
        assertFalse(safeContent.contains("TopSecretPassword"))

        val jsonWithPass = tempDir.resolve("export-full.json")
        exportService.exportToJson(listOf(saved), jsonWithPass, includePasswords = true)
        assertTrue(Files.readString(jsonWithPass).contains("TopSecretPassword"))

        val backupDb = tempDir.resolve("backup.db")
        exportService.backupSqlite(backupDb)
        assertTrue(Files.exists(backupDb))
        val backupRepo = SqliteConnectionRepository(DatabaseManager("jdbc:sqlite:$backupDb"), DpapiCryptoService())
        assertEquals(1, backupRepo.findAll().size)
    }

    @Test
    fun `SettingsRepository persiste tema, ping previo y rutas de clientes`() {
        val db = DatabaseManager("jdbc:sqlite:${tempDir.resolve("settings-test.db")}")
        val repo = SettingsRepository(db)

        val custom = org.geko.gekoremote.model.AppSettings(
            darkTheme = false,
            pingBeforeConnect = true,
            sshCommand = "wt.exe ssh",
            puttyPath = "C:\\PuTTY\\putty.exe",
            vncPath = "C:\\VNC\\tvnviewer.exe",
            ssmsPath = "C:\\SQL\\ssms.exe"
        )
        repo.save(custom)

        val loaded = repo.load()
        assertEquals(custom, loaded)
    }

    @Test
    fun `PingService resuelve host y puerto desde rdp, carpeta compartida y URL Admin`() {
        val rdpService = RdpFileService(tempDir.resolve("Managed"))
        val rdpPath = tempDir.resolve("remote.rdp")
        Files.writeString(rdpPath, "full address:s:10.9.8.7:3395\r\n")

        val pingService = PingService(
            rdpFileService = rdpService,
            networkProbe = NetworkProbe { host, port, _ ->
                PingResult(host = host, port = port, icmpReachable = true, portOpen = true, latencyMs = 7)
            }
        )

        val rdpResult = pingService.check(Connection(nombre = "RDP", rutaRdp = rdpPath.toString()))
        assertEquals("10.9.8.7", rdpResult.host)
        assertEquals(3395, rdpResult.port)
        assertEquals("En línea · Puerto 3395 OK (7 ms)", rdpResult.statusLabel())

        val shareResult = pingService.check(
            Connection(nombre = "Share", ip = "\\\\filesrv01\\Docs", tipo = ConnectionType.SHARED_FOLDER)
        )
        assertEquals("filesrv01", shareResult.host)
        assertEquals(445, shareResult.port)

        val urlResult = pingService.check(
            Connection(nombre = "Panel", ip = "https://panel.acme.local:8443/admin", tipo = ConnectionType.ADMIN_URL)
        )
        assertEquals("panel.acme.local", urlResult.host)
        assertEquals(8443, urlResult.port)
    }
}
