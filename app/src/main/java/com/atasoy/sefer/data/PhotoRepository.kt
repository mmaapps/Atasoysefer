package com.atasoy.sefer.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Fotograf satirlari (DB). Dosya isleri photo/PhotoStore'da; UI bu sinifa dogrudan degil PhotoStore uzerinden yazar. */
class PhotoRepository(db: AppDatabase) {
    private val dao = db.photoDao()

    fun forTrip(tripId: Long): Flow<List<TripPhoto>> = dao.observeForTrip(tripId)

    /** tripId -> fotograf sayisi. */
    val counts: Flow<Map<Long, Int>> = dao.observeCounts().map { list -> list.associate { it.tripId to it.n } }

    suspend fun add(p: TripPhoto): Long = dao.insert(p)

    suspend fun get(id: Long): TripPhoto? = dao.get(id)

    suspend fun listForTrip(tripId: Long): List<TripPhoto> = dao.forTrip(tripId)

    suspend fun setMediaStoreUri(id: Long, uri: String?) = dao.setMediaStoreUri(id, uri)

    suspend fun delete(id: Long) = dao.delete(id)
}
