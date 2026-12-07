package org.geko.gekoremote.service

import org.geko.gekoremote.model.Connection
import org.geko.gekoremote.model.ConnectionType
import org.geko.gekoremote.repository.DatabaseManager
import org.geko.gekoremote.repository.SqliteConnectionRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class ConnectionServiceTest {

    @TempDir
    lateinit var tempDir: Path

    private fun createService(): ConnectionService {
        val db = DatabaseManager("jdbc:sqlite:${tempDir.resolve("service-test.db")}")
        return ConnectionService(SqliteConnectionRepository(db, DpapiCryptoService()))
    }

    @Test
    fun `save valida campos obligatorios y asigna puerto por defecto`() {
        val service = createService()

        assertThrows(IllegalArgumentException::class.java) {
            service.save(Connection(nombre = "  ", ip = "10.0.0.1"))
        }

        assertThrows(IllegalArgumentException::class.java) {
            service.save(Connection(nombre = "Sin destino", ip = "", rutaRdp = ""))
        }

        assertThrows(IllegalArgumentException::class.java) {
            service.save(Connection(nombre = "Puerto invalido", ip = "10.0.0.1", puerto = 70000))
        }

        val saved = service.save(
            Connection(nombre = "  SRV-RDP  ", ip = " 10.10.10.1 ", puerto = 0, tipo = ConnectionType.RDP)
        )
        assertEquals("SRV-RDP", saved.nombre)
        assertEquals("10.10.10.1", saved.ip)
        assertEquals(3389, saved.puerto)
    }

    @Test
    fun `filter soporta busqueda multi-token en tiempo real y filtros por cliente o favoritos`() {
        val service = createService()
        val list = listOf(
            Connection(
                id = 1,
                nombre = "DB SQL Principal",
                cliente = "Acme",
                grupo = "Prod",
                ip = "172.16.1.10",
                tags = "sql,erp",
                favorito = true
            ),
            Connection(
                id = 2,
                nombre = "Web IIS",
                cliente = "Acme",
                grupo = "QA",
                ip = "172.16.2.20",
                tags = "web",
                favorito = false
            ),
            Connection(
                id = 3,
                nombre = "Bastion Interno",
                cliente = "",
                ip = "192.168.0.5",
                favorito = false
            )
        )

        val multiToken = service.filter(list, "acme sql")
        assertEquals(listOf(1L), multiToken.map { it.id })

        val byIp = service.filter(list, "172.16.2")
        assertEquals(listOf(2L), byIp.map { it.id })

        val favOnly = service.filter(list, "", favoritesOnly = true)
        assertEquals(listOf(1L), favOnly.map { it.id })

        val noClient = service.filter(list, "", clientFilter = ConnectionService.NO_CLIENT_FILTER)
        assertEquals(listOf(3L), noClient.map { it.id })
    }
}
