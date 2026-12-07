package org.geko.gekoremote.repository

import org.geko.gekoremote.model.Connection
import org.geko.gekoremote.model.ConnectionType
import org.geko.gekoremote.service.CryptoService
import org.geko.gekoremote.service.DpapiCryptoService
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Statement
import java.sql.Types
import java.time.LocalDateTime

/**
 * Implementación JDBC sobre SQLite de [ConnectionRepository].
 */
class SqliteConnectionRepository(
    private val databaseManager: DatabaseManager,
    private val cryptoService: CryptoService = DpapiCryptoService()
) : ConnectionRepository {

    override fun findAll(): List<Connection> {
        val sql = """
            SELECT $ALL_COLUMNS
            FROM conexiones
            ORDER BY favorito DESC, LOWER(nombre) ASC
        """.trimIndent()

        databaseManager.getConnection().use { conn ->
            conn.prepareStatement(sql).use { stmt ->
                stmt.executeQuery().use { rs ->
                    val items = mutableListOf<Connection>()
                    while (rs.next()) {
                        items.add(mapRow(rs))
                    }
                    return items
                }
            }
        }
    }

    override fun findById(id: Long): Connection? {
        val sql = "SELECT $ALL_COLUMNS FROM conexiones WHERE id = ?"
        databaseManager.getConnection().use { conn ->
            conn.prepareStatement(sql).use { stmt ->
                stmt.setLong(1, id)
                stmt.executeQuery().use { rs ->
                    return if (rs.next()) mapRow(rs) else null
                }
            }
        }
    }

    override fun save(connection: Connection): Connection {
        return if (connection.id == 0L) {
            insert(connection)
        } else {
            update(connection)
        }
    }

    override fun deleteById(id: Long): Boolean {
        val sql = "DELETE FROM conexiones WHERE id = ?"
        databaseManager.getConnection().use { conn ->
            conn.prepareStatement(sql).use { stmt ->
                stmt.setLong(1, id)
                return stmt.executeUpdate() > 0
            }
        }
    }

    override fun recordUsage(id: Long, connectedAt: LocalDateTime): Connection? {
        val sql = """
            UPDATE conexiones
            SET ultima_conexion = ?,
                cantidad_conexiones = cantidad_conexiones + 1
            WHERE id = ?
        """.trimIndent()

        databaseManager.getConnection().use { conn ->
            conn.prepareStatement(sql).use { stmt ->
                stmt.setString(1, connectedAt.toString())
                stmt.setLong(2, id)
                if (stmt.executeUpdate() == 0) return null
            }
        }
        return findById(id)
    }

    override fun setFavorite(id: Long, favorite: Boolean): Connection? {
        val sql = "UPDATE conexiones SET favorito = ? WHERE id = ?"
        databaseManager.getConnection().use { conn ->
            conn.prepareStatement(sql).use { stmt ->
                stmt.setInt(1, if (favorite) 1 else 0)
                stmt.setLong(2, id)
                if (stmt.executeUpdate() == 0) return null
            }
        }
        return findById(id)
    }

    private fun insert(connection: Connection): Connection {
        val sql = """
            INSERT INTO conexiones (
                nombre, cliente, grupo, ip, puerto, tipo, usuario, password,
                ruta_rdp, descripcion, favorito, ultima_conexion, cantidad_conexiones,
                color, icono, tags
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """.trimIndent()

        databaseManager.getConnection().use { conn ->
            conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS).use { stmt ->
                bindWriteColumns(stmt, connection)
                stmt.executeUpdate()
                stmt.generatedKeys.use { keys ->
                    val generatedId = if (keys.next()) keys.getLong(1) else 0L
                    return connection.copy(id = generatedId)
                }
            }
        }
    }

    private fun update(connection: Connection): Connection {
        val sql = """
            UPDATE conexiones SET
                nombre = ?,
                cliente = ?,
                grupo = ?,
                ip = ?,
                puerto = ?,
                tipo = ?,
                usuario = ?,
                password = ?,
                ruta_rdp = ?,
                descripcion = ?,
                favorito = ?,
                ultima_conexion = ?,
                cantidad_conexiones = ?,
                color = ?,
                icono = ?,
                tags = ?
            WHERE id = ?
        """.trimIndent()

        databaseManager.getConnection().use { conn ->
            conn.prepareStatement(sql).use { stmt ->
                bindWriteColumns(stmt, connection)
                stmt.setLong(17, connection.id)
                val updated = stmt.executeUpdate()
                require(updated > 0) { "No existe la conexión con id=${connection.id}" }
                return connection
            }
        }
    }

    private fun bindWriteColumns(stmt: PreparedStatement, c: Connection) {
        stmt.setString(1, c.nombre.trim())
        stmt.setString(2, c.cliente.trim())
        stmt.setString(3, c.grupo.trim())
        stmt.setString(4, c.ip.trim())
        stmt.setInt(5, c.puerto)
        stmt.setString(6, c.tipo.name)
        stmt.setString(7, c.usuario.trim())
        stmt.setString(8, cryptoService.encrypt(c.password))
        stmt.setString(9, c.rutaRdp.trim())
        stmt.setString(10, c.descripcion.trim())
        stmt.setInt(11, if (c.favorito) 1 else 0)
        if (c.ultimaConexion != null) {
            stmt.setString(12, c.ultimaConexion.toString())
        } else {
            stmt.setNull(12, Types.VARCHAR)
        }
        stmt.setInt(13, c.cantidadConexiones)
        stmt.setString(14, c.color.ifBlank { Connection.DEFAULT_COLOR })
        stmt.setString(15, c.icono.ifBlank { Connection.DEFAULT_ICON })
        stmt.setString(16, c.tags.trim())
    }

    private fun mapRow(rs: ResultSet): Connection {
        val lastConnRaw = rs.getString("ultima_conexion")
        val lastConn = if (lastConnRaw.isNullOrBlank()) {
            null
        } else {
            runCatching { LocalDateTime.parse(lastConnRaw) }.getOrNull()
        }

        return Connection(
            id = rs.getLong("id"),
            nombre = rs.getString("nombre").orEmpty(),
            cliente = rs.getString("cliente").orEmpty(),
            grupo = rs.getString("grupo").orEmpty(),
            ip = rs.getString("ip").orEmpty(),
            puerto = rs.getInt("puerto"),
            tipo = ConnectionType.fromString(rs.getString("tipo")),
            usuario = rs.getString("usuario").orEmpty(),
            password = cryptoService.decrypt(rs.getString("password").orEmpty()),
            rutaRdp = rs.getString("ruta_rdp").orEmpty(),
            descripcion = rs.getString("descripcion").orEmpty(),
            favorito = rs.getInt("favorito") == 1,
            ultimaConexion = lastConn,
            cantidadConexiones = rs.getInt("cantidad_conexiones"),
            color = rs.getString("color").orEmpty().ifBlank { Connection.DEFAULT_COLOR },
            icono = rs.getString("icono").orEmpty().ifBlank { Connection.DEFAULT_ICON },
            tags = rs.getString("tags").orEmpty()
        )
    }

    companion object {
        private const val ALL_COLUMNS = """
            id, nombre, cliente, grupo, ip, puerto, tipo, usuario, password,
            ruta_rdp, descripcion, favorito, ultima_conexion, cantidad_conexiones,
            color, icono, tags
        """
    }
}
