package com.atasoy.sefer.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

private const val ACTIVE = "('YOLDA','LIMANDA','DONUSTE')"
private const val COUNTED = "durum = 'TAMAMLANDI' AND ucreteDahil = 1 AND silindi = 0"

@Dao
interface PortDao {
    @Query("SELECT * FROM ports ORDER BY sira, id")
    fun observeAll(): Flow<List<Port>>

    @Query("SELECT * FROM ports ORDER BY sira, id")
    suspend fun getAll(): List<Port>

    @Query("SELECT * FROM ports WHERE id = :id")
    suspend fun get(id: Long): Port?

    @Query("SELECT COALESCE(MAX(sira), 0) FROM ports")
    suspend fun maxSira(): Int

    @Query("SELECT COUNT(*) FROM ports")
    suspend fun count(): Int

    @Insert
    suspend fun insert(p: Port): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(p: List<Port>)

    @Update
    suspend fun update(p: Port)

    @Insert
    suspend fun insertSample(s: PortSample): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSamples(s: List<PortSample>)

    @Query("SELECT * FROM port_samples WHERE portId = :portId AND gecerli = 1 ORDER BY zaman DESC LIMIT :limit")
    suspend fun validSamples(portId: Long, limit: Int): List<PortSample>

    @Query("SELECT COUNT(*) FROM port_samples WHERE portId = :portId")
    suspend fun sampleCount(portId: Long): Int

    @Query("DELETE FROM port_samples WHERE portId = :portId")
    suspend fun deleteSamples(portId: Long)

    @Query("UPDATE port_samples SET gecerli = 0 WHERE portId = :portId AND tripId = :tripId AND gecerli = 1")
    suspend fun invalidateTripSamples(portId: Long, tripId: Long): Int

    @Query("SELECT COUNT(*) FROM port_samples WHERE portId = :portId AND gecerli = 1")
    suspend fun validSampleCount(portId: Long): Int

    @Query("DELETE FROM ports WHERE id = :id")
    suspend fun deletePort(id: Long)

    @Query("SELECT * FROM port_samples ORDER BY id")
    suspend fun allSamples(): List<PortSample>

    @Query("DELETE FROM ports")
    suspend fun clearPorts()

    @Query("DELETE FROM port_samples")
    suspend fun clearSamples()
}

@Dao
interface TripDao {
    @Query("SELECT * FROM trips WHERE durum IN $ACTIVE AND silindi = 0 ORDER BY id DESC LIMIT 1")
    fun observeActive(): Flow<Trip?>

    @Query("SELECT * FROM trips WHERE durum IN $ACTIVE AND silindi = 0 ORDER BY id DESC LIMIT 1")
    suspend fun getActive(): Trip?

    @Query("SELECT * FROM trips WHERE id = :id")
    fun observe(id: Long): Flow<Trip?>

    @Query("SELECT * FROM trips WHERE id = :id")
    suspend fun get(id: Long): Trip?

    @Insert
    suspend fun insert(t: Trip): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(t: List<Trip>)

    @Update
    suspend fun update(t: Trip)

    @Query("UPDATE trips SET gidisMesafeM = gidisMesafeM + :g, limanIciMesafeM = limanIciMesafeM + :l, donusMesafeM = donusMesafeM + :d WHERE id = :id")
    suspend fun addDistance(id: Long, g: Double, l: Double, d: Double)

    /** Gecmis listesi (silinmemis, iptal dahil). */
    @Query("SELECT * FROM trips WHERE silindi = 0 ORDER BY baslangicZamani DESC LIMIT :limit")
    fun observeHistory(limit: Int): Flow<List<Trip>>

    @Query("SELECT * FROM trips WHERE silindi = 0 AND baslangicZamani >= :from AND baslangicZamani < :to ORDER BY baslangicZamani")
    fun observeRange(from: Long, to: Long): Flow<List<Trip>>

    @Query("SELECT * FROM trips WHERE silindi = 0 AND baslangicZamani >= :from AND baslangicZamani < :to ORDER BY baslangicZamani")
    suspend fun getRange(from: Long, to: Long): List<Trip>

    @Query("SELECT * FROM trips WHERE $COUNTED AND tarifeId = :tarifeId AND donemAnahtari = :key ORDER BY baslangicZamani, id")
    suspend fun getGroup(tarifeId: Long, key: String): List<Trip>

    @Query("SELECT COUNT(*) FROM trips WHERE $COUNTED AND tarifeId = :tarifeId AND donemAnahtari = :key")
    fun observeGroupCount(tarifeId: Long, key: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM trips WHERE $COUNTED AND tarifeId = :tarifeId AND donemAnahtari = :key")
    suspend fun groupCount(tarifeId: Long, key: String): Int

    @Query("SELECT COALESCE(SUM(ucretKurus), 0) FROM trips WHERE $COUNTED AND baslangicZamani < :before")
    fun observeEarningsBefore(before: Long): Flow<Long>

    @Query("SELECT COALESCE(SUM(ucretKurus), 0) FROM trips WHERE $COUNTED AND baslangicZamani < :before")
    suspend fun earningsBefore(before: Long): Long

    @Query("SELECT COUNT(*) FROM trips WHERE portId = :portId AND durum IN $ACTIVE AND silindi = 0")
    suspend fun activeCountForPort(portId: Long): Int

    @Query("SELECT * FROM trips WHERE durum = 'TAMAMLANDI' AND silindi = 0 ORDER BY baslangicZamani, id")
    suspend fun allCompleted(): List<Trip>

    @Query("SELECT * FROM trips ORDER BY id")
    suspend fun all(): List<Trip>

    @Query("DELETE FROM trips")
    suspend fun clear()
}

@Dao
interface LocationDao {
    @Insert
    suspend fun insert(p: LocationPoint): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(p: List<LocationPoint>)

    @Query("SELECT * FROM location_points WHERE tripId = :tripId AND gecerli = 1 ORDER BY zaman")
    fun observeValid(tripId: Long): Flow<List<LocationPoint>>

    @Query("SELECT * FROM location_points WHERE tripId = :tripId AND gecerli = 1 ORDER BY zaman")
    suspend fun getValid(tripId: Long): List<LocationPoint>

    @Query("SELECT * FROM location_points WHERE tripId = :tripId AND gecerli = 1 ORDER BY zaman DESC LIMIT 1")
    suspend fun lastValid(tripId: Long): LocationPoint?

    @Query("SELECT * FROM location_points WHERE tripId = :tripId ORDER BY zaman DESC LIMIT 1")
    suspend fun last(tripId: Long): LocationPoint?

    @Query("SELECT * FROM location_points WHERE id > :afterId ORDER BY id LIMIT :limit")
    suspend fun page(afterId: Long, limit: Int): List<LocationPoint>

    @Query("SELECT COUNT(*) FROM location_points")
    suspend fun count(): Long

    @Query("SELECT COALESCE(MAX(id), 0) FROM location_points")
    suspend fun maxId(): Long

    @Query("SELECT * FROM location_points WHERE id > :afterId AND id <= :maxId ORDER BY id LIMIT :limit")
    suspend fun pageUpTo(afterId: Long, maxId: Long, limit: Int): List<LocationPoint>

    /** Geri alma: [from] anindan sonraki noktalarin fazini degistirir (faz = TripPhase.name). */
    @Query("UPDATE location_points SET faz = :faz WHERE tripId = :tripId AND zaman >= :from")
    suspend fun setPhaseFrom(tripId: Long, from: Long, faz: String)

    @Query("DELETE FROM location_points")
    suspend fun clear()
}

@Dao
interface EventDao {
    @Insert
    suspend fun insert(e: TripEvent): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(e: List<TripEvent>)

    @Query("SELECT * FROM trip_events WHERE tripId = :tripId ORDER BY zaman, id")
    fun observeForTrip(tripId: Long): Flow<List<TripEvent>>

    @Query("SELECT * FROM trip_events ORDER BY id")
    suspend fun all(): List<TripEvent>

    @Query("DELETE FROM trip_events")
    suspend fun clear()
}

@Dao
interface PaymentDao {
    @Insert
    suspend fun insert(p: Payment): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(p: List<Payment>)

    @Query("DELETE FROM payments WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM payments WHERE zaman >= :from AND zaman < :to ORDER BY zaman, id")
    fun observeRange(from: Long, to: Long): Flow<List<Payment>>

    @Query("SELECT * FROM payments WHERE zaman >= :from AND zaman < :to ORDER BY zaman, id")
    suspend fun getRange(from: Long, to: Long): List<Payment>

    @Query("SELECT COALESCE(SUM(tutarKurus), 0) FROM payments WHERE zaman < :before")
    fun observeSumBefore(before: Long): Flow<Long>

    @Query("SELECT COALESCE(SUM(tutarKurus), 0) FROM payments WHERE zaman < :before")
    suspend fun sumBefore(before: Long): Long

    @Query("SELECT * FROM payments ORDER BY id")
    suspend fun all(): List<Payment>

    @Query("DELETE FROM payments")
    suspend fun clear()
}

@Dao
interface TariffDao {
    @Query("SELECT * FROM tariffs ORDER BY gecerlilikBaslangicGun, id")
    fun observeTariffs(): Flow<List<Tariff>>

    @Query("SELECT * FROM tariff_tiers ORDER BY tariffId, baslangicSirasi")
    fun observeTiers(): Flow<List<TariffTier>>

    @Query("SELECT * FROM tariffs ORDER BY gecerlilikBaslangicGun, id")
    suspend fun tariffs(): List<Tariff>

    @Query("SELECT * FROM tariff_tiers ORDER BY tariffId, baslangicSirasi")
    suspend fun tiers(): List<TariffTier>

    @Insert
    suspend fun insertTariff(t: Tariff): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTariffs(t: List<Tariff>)

    @Update
    suspend fun updateTariff(t: Tariff)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTiers(t: List<TariffTier>)

    @Query("DELETE FROM tariff_tiers WHERE tariffId = :tariffId")
    suspend fun deleteTiers(tariffId: Long)

    @Query("DELETE FROM tariffs")
    suspend fun clearTariffs()

    @Query("DELETE FROM tariff_tiers")
    suspend fun clearTiers()
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM app_settings WHERE id = 1")
    fun observe(): Flow<AppSettings?>

    @Query("SELECT * FROM app_settings WHERE id = 1")
    suspend fun get(): AppSettings?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(s: AppSettings)
}

/** Sefer basina fotograf sayisi (liste satirindaki "📷 N"). */
data class PhotoCount(val tripId: Long, val n: Int)

@Dao
interface PhotoDao {
    @Insert
    suspend fun insert(p: TripPhoto): Long

    @Insert
    suspend fun insertAll(p: List<TripPhoto>)

    @Query("SELECT * FROM trip_photos WHERE tripId = :tripId ORDER BY createdAt, id")
    fun observeForTrip(tripId: Long): Flow<List<TripPhoto>>

    @Query("SELECT * FROM trip_photos WHERE tripId = :tripId ORDER BY createdAt, id")
    suspend fun forTrip(tripId: Long): List<TripPhoto>

    @Query("SELECT * FROM trip_photos WHERE id = :id")
    suspend fun get(id: Long): TripPhoto?

    @Query("UPDATE trip_photos SET mediaStoreUri = :uri WHERE id = :id")
    suspend fun setMediaStoreUri(id: Long, uri: String?)

    @Query("DELETE FROM trip_photos WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT tripId, COUNT(*) AS n FROM trip_photos GROUP BY tripId")
    fun observeCounts(): Flow<List<PhotoCount>>

    @Query("SELECT * FROM trip_photos ORDER BY id")
    suspend fun all(): List<TripPhoto>

    @Query("DELETE FROM trip_photos")
    suspend fun clear()
}
