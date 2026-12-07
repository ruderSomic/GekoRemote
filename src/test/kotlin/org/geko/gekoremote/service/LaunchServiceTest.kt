package org.geko.gekoremote.service

import org.geko.gekoremote.model.AppSettings
import org.geko.gekoremote.model.Connection
import org.geko.gekoremote.model.ConnectionType
import org.geko.gekoremote.repository.DatabaseManager
import org.geko.gekoremote.repository.SqliteConnectionRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class LaunchServiceTest {

    @TempDir
    lateinit var tempDir: Path

    private fun createConnectionService(): ConnectionService {
        val db = DatabaseManager("jdbc:sqlite:${tempDir.resolve("launch-test.db")}")
        return ConnectionService(SqliteConnectionRepository(db, DpapiCryptoService()))
    }

    @Test
    fun `launch usa mstsc con archivo rdp cuando existe y registra uso`() {
        val connectionService = createConnectionService()
        val rdpFile = tempDir.resolve("prod.rdp")
        Files.writeString(rdpFile, "full address:s:10.0.0.10\n")

        val saved = connectionService.save(
            Connection(nombre = "Prod RDP", rutaRdp = rdpFile.toString(), tipo = ConnectionType.RDP)
        )

        val launchedCommands = mutableListOf<List<String>>()
        val launchService = LaunchService(
            connectionService = connectionService,
            processLauncher = ProcessLauncher { cmd -> launchedCommands.add(cmd) }
        )

        val result = launchService.launch(saved)
        assertTrue(result is LaunchResult.Success)
        val success = result as LaunchResult.Success
        assertEquals(listOf("mstsc.exe", rdpFile.toString()), success.command)
        assertEquals(launchedCommands.single(), success.command)
        assertEquals(1, success.updatedConnection?.cantidadConexiones)
    }

    @Test
    fun `launch usa mstsc con host y puerto personalizado cuando no hay archivo rdp`() {
        val connectionService = createConnectionService()
        val saved = connectionService.save(
            Connection(nombre = "Custom Port", ip = "10.20.30.40", puerto = 3391, tipo = ConnectionType.RDP)
        )

        val launchedCommands = mutableListOf<List<String>>()
        val launchService = LaunchService(
            connectionService = connectionService,
            processLauncher = ProcessLauncher { cmd -> launchedCommands.add(cmd) }
        )

        val result = launchService.launch(saved)
        assertTrue(result is LaunchResult.Success)
        assertEquals(listOf("mstsc.exe", "/v:10.20.30.40:3391"), launchedCommands.single())
    }

    @Test
    fun `launch falla si el archivo rdp no existe o si el tipo es OTHER`() {
        val connectionService = createConnectionService()
        val launchService = LaunchService(
            connectionService = connectionService,
            processLauncher = ProcessLauncher { error("No debe ejecutarse") }
        )

        val missingRdp = Connection(
            nombre = "Missing",
            rutaRdp = tempDir.resolve("no-existe.rdp").toString(),
            tipo = ConnectionType.RDP
        )
        assertTrue(launchService.launch(missingRdp) is LaunchResult.Failure)

        val otherConn = Connection(
            nombre = "Informativo",
            ip = "10.0.0.99",
            tipo = ConnectionType.OTHER
        )
        assertTrue(launchService.launch(otherConn) is LaunchResult.Failure)
    }

    @Test
    fun `buildCommand soporta SSH, PuTTY, VNC, SQL Server, Carpeta compartida y URL Admin`() {
        val connectionService = createConnectionService()
        val settings = AppSettings(
            sshCommand = "ssh.exe",
            puttyPath = "C:\\Tools\\putty.exe",
            vncPath = "C:\\Tools\\vncviewer.exe",
            ssmsPath = "C:\\Tools\\ssms.exe"
        )
        val launchService = LaunchService(
            connectionService = connectionService,
            settingsProvider = { settings }
        )

        val sshCmd = launchService.buildCommand(
            Connection(nombre = "Linux01", ip = "10.0.0.20", puerto = 2222, usuario = "root", tipo = ConnectionType.SSH)
        ).getOrThrow()
        assertEquals(listOf("cmd.exe", "/c", "start", "SSH - Linux01", "ssh.exe", "-p", "2222", "root@10.0.0.20"), sshCmd)

        val puttyCmd = launchService.buildCommand(
            Connection(nombre = "Switch", ip = "10.0.0.30", puerto = 22, usuario = "admin", password = "pw1", tipo = ConnectionType.PUTTY)
        ).getOrThrow()
        assertEquals(listOf("C:\\Tools\\putty.exe", "-ssh", "10.0.0.30", "-P", "22", "-l", "admin", "-pw", "pw1"), puttyCmd)

        val vncCmd = launchService.buildCommand(
            Connection(nombre = "Kiosko", ip = "10.0.0.40", puerto = 5901, tipo = ConnectionType.VNC)
        ).getOrThrow()
        assertEquals(listOf("C:\\Tools\\vncviewer.exe", "10.0.0.40::5901"), vncCmd)

        val sqlCmd = launchService.buildCommand(
            Connection(nombre = "BD", ip = "10.0.0.50", puerto = 1434, usuario = "sa", tipo = ConnectionType.SQL_SERVER)
        ).getOrThrow()
        assertEquals(listOf("C:\\Tools\\ssms.exe", "-S", "10.0.0.50,1434", "-U", "sa"), sqlCmd)

        val shareCmd = launchService.buildCommand(
            Connection(nombre = "Compartida", ip = "10.0.0.60\\Backups", tipo = ConnectionType.SHARED_FOLDER)
        ).getOrThrow()
        assertEquals(listOf("explorer.exe", "\\\\10.0.0.60\\Backups"), shareCmd)

        val urlCmd = launchService.buildCommand(
            Connection(nombre = "Proxmox", ip = "10.0.0.70", puerto = 8006, tipo = ConnectionType.ADMIN_URL)
        ).getOrThrow()
        assertEquals(listOf("rundll32.exe", "url.dll,FileProtocolHandler", "https://10.0.0.70:8006"), urlCmd)
    }
}
