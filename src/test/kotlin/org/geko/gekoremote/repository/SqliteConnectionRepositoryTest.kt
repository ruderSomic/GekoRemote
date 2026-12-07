package org.geko.gekoremote.repository

import org.geko.gekoremote.model.Connection
import org.geko.gekoremote.model.ConnectionType
import org.geko.gekoremote.service.DpapiCryptoService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.time.LocalDateTime

class SqliteConnectionRepositoryTest {

    @TempDir
    lateinit var tempDir: Path

    private fun createRepository(): Pair<DatabaseManager, SqliteConnectionRepository> {
        val dbFile = tempDir.resolve("gekoremote-test.db")
        val dbManager = DatabaseManager("jdbc:sqlite:$dbFile")
        val repo = SqliteConnectionRepository(dbManager, DpapiCryptoService())
        return dbManager to repo
    }

    @Test
    fun `crud completo y cifrado de password en sqlite`() {
        val (dbManager, repo) = createRepository()

        val created = repo.save(
            Connection(
                nombre = "SRV-APP-01",
                cliente = "Acme",
                grupo = "Producción",
                ip = "192.168.1.50",
                puerto = 3389,
                tipo = ConnectionType.RDP,
                usuario = "ACME\\admin",
                password = "S3cretPassword!",
                tags = "erp,windows",
                descripcion = "Servidor principal"
            )
        )

        assertTrue(created.id > 0L)

        // Verificar que en SQLite la contraseña no está en texto plano
        dbManager.getConnection().use { sqlConn ->
            sqlConn.prepareStatement("SELECT password FROM conexiones WHERE id = ?").use { stmt ->
                stmt.setLong(1, created.id)
                stmt.executeQuery().use { rs ->
                    assertTrue(rs.next())
                    val stored = rs.getString("password")
                    assertNotEquals("S3cretPassword!", stored)
                    assertTrue(stored.isNotBlank())
                }
            }
        }

        // Lectura descifra correctamente
        val loaded = repo.findById(created.id)
        assertNotNull(loaded)
        assertEquals("S3cretPassword!", loaded!!.password)
        assertEquals("SRV-APP-01", loaded.nombre)

        // Actualización
        val updated = repo.save(loaded.copy(nombre = "SRV-APP-01-EDIT", puerto = 3390))
        assertEquals("SRV-APP-01-EDIT", updated.nombre)
        assertEquals(3390, repo.findById(created.id)?.puerto)

        // Eliminación
        assertTrue(repo.deleteById(created.id))
        assertNull(repo.findById(created.id))
    }

    @Test
    fun `recordUsage y setFavorite actualizan contadores y orden`() {
        val (_, repo) = createRepository()

        val first = repo.save(Connection(nombre = "Beta", ip = "10.0.0.2"))
        val second = repo.save(Connection(nombre = "Alpha", ip = "10.0.0.1"))

        val timestamp = LocalDateTime.of(2026, 12, 5, 11, 30)
        val afterUsage = repo.recordUsage(first.id, timestamp)
        assertNotNull(afterUsage)
        assertEquals(1, afterUsage!!.cantidadConexiones)
        assertEquals(timestamp, afterUsage.ultimaConexion)

        val fav = repo.setFavorite(first.id, true)
        assertTrue(fav?.favorito == true)

        val all = repo.findAll()
        assertEquals(2, all.size)
        // Favorito aparece primero aunque alfabéticamente sea "Beta"
        assertEquals(first.id, all.first().id)
        assertFalse(all.last().favorito)
        assertEquals(second.id, all.last().id)
    }
}
