package org.geko.gekoremote.service

import org.geko.gekoremote.model.Connection
import org.geko.gekoremote.model.ConnectionType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class RdpHostManagerTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `ensureHostExecutable extrae GekoRdpHost exe del classpath`() {
        val binDir = tempDir.resolve("bin")
        val manager = RdpHostManager(binDirectory = binDir)

        val exePath = manager.ensureHostExecutable()
        assertTrue(Files.isRegularFile(exePath))
        assertTrue(Files.size(exePath) > 0L)
        assertEquals(RdpHostManager.HOST_EXE_NAME, exePath.fileName.toString())
    }

    @Test
    fun `resolveTarget extrae servidor puerto usuario y password desde conexion o rdp`() {
        val rdpFileService = RdpFileService(tempDir.resolve("ConexionRemota"))
        val manager = RdpHostManager(binDirectory = tempDir.resolve("bin"), rdpFileService = rdpFileService)

        val rdpFile = tempDir.resolve("server.rdp")
        Files.writeString(rdpFile, "full address:s:10.77.1.25:3393\r\nusername:s:CORP\\operador\r\n")

        val fromRdp = manager.resolveTarget(
            Connection(
                nombre = "DesdeRDP",
                ip = "",
                puerto = 0,
                tipo = ConnectionType.RDP,
                rutaRdp = rdpFile.toString()
            )
        ).getOrThrow()

        assertEquals("10.77.1.25", fromRdp.server)
        assertEquals(3393, fromRdp.port)
        assertEquals("CORP\\operador", fromRdp.username)

        val invalidType = manager.resolveTarget(
            Connection(nombre = "SSH", ip = "10.0.0.1", tipo = ConnectionType.SSH)
        )
        assertTrue(invalidType.isFailure)
    }
}
