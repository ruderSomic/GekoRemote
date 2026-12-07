package org.geko.gekoremote.service

import com.sun.jna.Platform
import org.geko.gekoremote.model.Connection
import org.geko.gekoremote.model.ConnectionType
import org.geko.gekoremote.repository.DatabaseManager
import org.geko.gekoremote.repository.SqliteConnectionRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

class RdpFileServiceTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `defaultManagedDirectory apunta a Documents ConexionRemota`() {
        val expected = Path.of(System.getProperty("user.home"), "Documents", "ConexionRemota")
        assertEquals(expected, RdpFileService.defaultManagedDirectory())
    }

    @Test
    fun `guardar sin rutaRdp no crea el archivo aun sino al conectarse y luego sincroniza ediciones`() {
        val db = DatabaseManager("jdbc:sqlite:${tempDir.resolve("rdp-gen.db")}")
        val rdpDir = tempDir.resolve("ConexionRemota")
        val rdpFileService = RdpFileService(rdpDir)
        val connectionService = ConnectionService(
            repository = SqliteConnectionRepository(db, DpapiCryptoService()),
            rdpFileService = rdpFileService
        )

        val saved = connectionService.save(
            Connection(
                nombre = "SRV:PROD/01",
                cliente = "Acme",
                ip = "192.168.10.20",
                puerto = 3391,
                tipo = ConnectionType.RDP,
                usuario = "ACME\\admin",
                password = "MySecretPassword"
            )
        )

        // Al guardar sin .rdp no se crea todavía en disco
        assertEquals("", saved.rutaRdp)
        assertFalse(Files.exists(rdpDir))

        // Al conectarse por primera vez, se crea automáticamente en ConexionRemota
        val launchedCommands = mutableListOf<List<String>>()
        val launchService = LaunchService(
            connectionService = connectionService,
            processLauncher = ProcessLauncher { cmd -> launchedCommands.add(cmd) }
        )
        val launchResult = launchService.launch(saved)
        assertTrue(launchResult is LaunchResult.Success)

        val afterLaunch = connectionService.findById(saved.id)!!
        assertTrue(afterLaunch.rutaRdp.isNotBlank())
        val generatedFile = Path.of(afterLaunch.rutaRdp)
        assertTrue(Files.exists(generatedFile))
        assertTrue(rdpFileService.isManagedPath(afterLaunch.rutaRdp))
        assertEquals("Acme - SRV_PROD_01.rdp", generatedFile.fileName.toString())
        assertEquals(listOf("mstsc.exe", generatedFile.toString()), launchedCommands.single())

        val content = Files.readString(generatedFile)
        assertTrue(content.contains("full address:s:192.168.10.20:3391"))
        assertTrue(content.contains("username:s:ACME\\admin"))
        if (Platform.isWindows()) {
            assertTrue(content.contains("prompt for credentials:i:0"))
            assertTrue(content.contains("password 51:b:"))
        }

        // Editar IP actualiza el archivo .rdp ya creado
        val edited = connectionService.save(afterLaunch.copy(ip = "10.0.0.88", puerto = 3389))
        assertEquals(afterLaunch.rutaRdp, edited.rutaRdp)
        val updatedContent = Files.readString(generatedFile)
        assertTrue(updatedContent.contains("full address:s:10.0.0.88\r\n"))

        // Eliminar conexión borra el archivo .rdp administrado
        assertTrue(connectionService.delete(edited.id))
        assertFalse(Files.exists(generatedFile))
    }

    @Test
    fun `parseRdpFile extrae nombre ip puerto usuario y password desde UTF-8 y UTF-16LE`() {
        val rdpFileService = RdpFileService(tempDir.resolve("ConexionRemota"))

        // 1. Archivo generado con DPAPI (UTF-8)
        val generated = rdpFileService.generateOrUpdate(
            Connection(
                nombre = "ERP-Principal",
                ip = "10.50.1.15",
                puerto = 3392,
                tipo = ConnectionType.RDP,
                usuario = "CORP\\jdoe",
                password = "ClaveSegura#2026"
            )
        )
        val parsedGenerated = rdpFileService.parseRdpFile(generated)
        assertEquals("ERP-Principal", parsedGenerated.nombre)
        assertEquals("10.50.1.15", parsedGenerated.ip)
        assertEquals(3392, parsedGenerated.puerto)
        assertEquals("CORP\\jdoe", parsedGenerated.usuario)
        if (Platform.isWindows()) {
            assertEquals("ClaveSegura#2026", parsedGenerated.password)
        }

        // 2. Archivo típico de Windows mstsc.exe en UTF-16LE con BOM y domain separado
        val utf16File = tempDir.resolve("Servidor-Legacy.rdp")
        val text = "full address:s:172.20.5.9\r\nusername:s:soporte\r\ndomain:s:EMPRESA\r\n"
        val bom = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
        Files.write(utf16File, bom + text.toByteArray(StandardCharsets.UTF_16LE))

        val parsedUtf16 = rdpFileService.parseRdpFile(utf16File)
        assertEquals("Servidor-Legacy", parsedUtf16.nombre)
        assertEquals("172.20.5.9", parsedUtf16.ip)
        assertEquals(3389, parsedUtf16.puerto)
        assertEquals("EMPRESA\\soporte", parsedUtf16.usuario)
    }

    @Test
    fun `launch recrea archivo rdp administrado si fue borrado del disco`() {
        val db = DatabaseManager("jdbc:sqlite:${tempDir.resolve("rdp-recreate.db")}")
        val rdpDir = tempDir.resolve("ConexionRemota")
        val rdpFileService = RdpFileService(rdpDir)
        val connectionService = ConnectionService(
            repository = SqliteConnectionRepository(db, DpapiCryptoService()),
            rdpFileService = rdpFileService
        )

        val saved = connectionService.save(
            Connection(nombre = "App01", ip = "172.16.0.10", tipo = ConnectionType.RDP)
        )

        val launchedCommands = mutableListOf<List<String>>()
        val launchService = LaunchService(
            connectionService = connectionService,
            processLauncher = ProcessLauncher { cmd -> launchedCommands.add(cmd) }
        )

        // Primera conexión crea el archivo
        assertTrue(launchService.launch(saved) is LaunchResult.Success)
        val afterFirst = connectionService.findById(saved.id)!!
        val generatedPath = Path.of(afterFirst.rutaRdp)
        assertTrue(Files.exists(generatedPath))

        // Si el archivo administrado se borra del disco, la siguiente conexión lo recrea
        Files.deleteIfExists(generatedPath)
        assertFalse(Files.exists(generatedPath))

        val result = launchService.launch(afterFirst)
        assertTrue(result is LaunchResult.Success)
        assertTrue(Files.exists(generatedPath))
        assertEquals(listOf("mstsc.exe", generatedPath.toString()), launchedCommands.last())
    }

    @Test
    fun `eliminar conexion no borra archivo rdp externo fuera de ConexionRemota`() {
        val db = DatabaseManager("jdbc:sqlite:${tempDir.resolve("rdp-external.db")}")
        val rdpDir = tempDir.resolve("ConexionRemota")
        val externalFile = tempDir.resolve("manual-externo.rdp")
        Files.writeString(externalFile, "full address:s:10.0.0.5\n")

        val connectionService = ConnectionService(
            repository = SqliteConnectionRepository(db, DpapiCryptoService()),
            rdpFileService = RdpFileService(rdpDir)
        )

        val saved = connectionService.save(
            Connection(nombre = "Manual", rutaRdp = externalFile.toString(), tipo = ConnectionType.RDP)
        )
        assertTrue(connectionService.delete(saved.id))
        assertTrue(Files.exists(externalFile))
    }
}
