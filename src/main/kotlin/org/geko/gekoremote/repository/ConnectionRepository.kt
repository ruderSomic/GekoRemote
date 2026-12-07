package org.geko.gekoremote.repository

import org.geko.gekoremote.model.Connection
import java.time.LocalDateTime

/**
 * Repositorio para operaciones de persistencia sobre conexiones remotas.
 */
interface ConnectionRepository {
    fun findAll(): List<Connection>
    fun findById(id: Long): Connection?
    fun save(connection: Connection): Connection
    fun deleteById(id: Long): Boolean
    fun recordUsage(id: Long, connectedAt: LocalDateTime): Connection?
    fun setFavorite(id: Long, favorite: Boolean): Connection?
}
