package com.atasoy.sefer.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.atasoy.sefer.domain.EventSource
import com.atasoy.sefer.domain.EventType
import com.atasoy.sefer.domain.PayPeriod
import com.atasoy.sefer.domain.PortRegion
import com.atasoy.sefer.domain.TripPhase
import com.atasoy.sefer.domain.TripStatus
import kotlinx.serialization.Serializable

/** Tum zamanlar epoch milisaniye. Para Long kurus. */

@Serializable
@Entity(tableName = "ports", indices = [Index("sira")])
data class Port(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ad: String,
    val altBaslik: String? = null,
    val bolge: PortRegion,
    val sira: Int,
    val gizli: Boolean = false,
    val varsayilan: Boolean = false,
    /** Ogrenilmis merkez (ilk "VARDIM" ile olusur, her varista iyilesir). */
    val merkezLat: Double? = null,
    val merkezLng: Double? = null,
    val ornekSayisi: Int = 0,
    /** null => AppSettings.varsayilanYaricapM */
    val yaricapM: Int? = null,
    val olusturma: Long = 0,
)

val Port.learned: Boolean get() = merkezLat != null && merkezLng != null

@Serializable
@Entity(tableName = "port_samples", indices = [Index("portId")])
data class PortSample(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val portId: Long,
    val tripId: Long?,
    val lat: Double,
    val lng: Double,
    val dogrulukM: Float,
    val kaynak: EventSource,
    val gecerli: Boolean = true,
    val zaman: Long,
)

@Serializable
@Entity(
    tableName = "trips",
    indices = [Index("durum"), Index("baslangicZamani"), Index("donemAnahtari")],
)
data class Trip(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val portId: Long?,
    val hedefAdi: String,
    val hedefAciklama: String? = null,
    val durum: TripStatus,

    val baslangicZamani: Long,
    val baslangicLat: Double? = null,
    val baslangicLng: Double? = null,

    val varisZamani: Long? = null,
    val varisLat: Double? = null,
    val varisLng: Double? = null,
    val varisKaynagi: EventSource? = null,

    val limanCikisZamani: Long? = null,
    val limanCikisLat: Double? = null,
    val limanCikisLng: Double? = null,

    val bitisZamani: Long? = null,
    val bitisLat: Double? = null,
    val bitisLng: Double? = null,

    val gidisMesafeM: Double = 0.0,
    val limanIciMesafeM: Double = 0.0,
    val donusMesafeM: Double = 0.0,

    val konteynerNo: String? = null,
    val notMetni: String? = null,

    val ucreteDahil: Boolean = true,
    val tarifeId: Long? = null,
    val donemAnahtari: String? = null,
    val donemSirasi: Int? = null,
    val ucretKurus: Long? = null,
    val ucretManuel: Boolean = false,

    val kesintiSayisi: Int = 0,
    val silindi: Boolean = false,
    val olusturma: Long,
    val guncelleme: Long,
)

val Trip.totalDistanceM: Double get() = gidisMesafeM + limanIciMesafeM + donusMesafeM

/** Limanda bekleme (varis -> limandan cikis). */
val Trip.beklemeMs: Long?
    get() {
        val v = varisZamani ?: return null
        val c = limanCikisZamani ?: return null
        return c - v
    }

val Trip.yolSuresiMs: Long? get() = varisZamani?.let { it - baslangicZamani }

val Trip.counted: Boolean get() = durum == TripStatus.TAMAMLANDI && ucreteDahil && !silindi

@Serializable
@Entity(tableName = "location_points", indices = [Index(value = ["tripId", "zaman"])])
data class LocationPoint(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    val zaman: Long,
    val lat: Double,
    val lng: Double,
    val dogrulukM: Float,
    val hizMs: Float? = null,
    val faz: TripPhase,
    val gecerli: Boolean,
)

@Serializable
@Entity(tableName = "trip_events", indices = [Index(value = ["tripId", "zaman"])])
data class TripEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    val tip: EventType,
    val oncekiDurum: TripStatus? = null,
    val yeniDurum: TripStatus? = null,
    val zaman: Long,
    val lat: Double? = null,
    val lng: Double? = null,
    val kaynak: EventSource,
    val detay: String? = null,
)

/** Alinan odeme / avans. [zaman] = paranin alindigi gun. */
@Serializable
@Entity(tableName = "payments", indices = [Index("zaman")])
data class Payment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tutarKurus: Long,
    val zaman: Long,
    val aciklama: String? = null,
    val olusturma: Long = 0,
)

@Serializable
@Entity(tableName = "tariffs", indices = [Index("gecerlilikBaslangicGun")])
data class Tariff(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ad: String,
    /** LocalDate.toEpochDay() */
    val gecerlilikBaslangicGun: Long,
    val periyot: PayPeriod,
    val olusturma: Long = 0,
)

@Serializable
@Entity(tableName = "tariff_tiers", indices = [Index("tariffId")])
data class TariffTier(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tariffId: Long,
    /** 1 => 1. seferden itibaren, 3 => 3. seferden itibaren */
    val baslangicSirasi: Int,
    val ucretKurus: Long,
)

@Serializable
@Entity(tableName = "app_settings")
data class AppSettings(
    @PrimaryKey val id: Int = 1,
    val surucuAdi: String = "Muhammet Atasoy",
    val plaka: String = "",
    val firmaAdi: String = "",
    val varsayilanYaricapM: Int = 600,
    val gunBaslangicSaati: Int = 4,
    val otomatikVaris: Boolean = false,
    val otomatikLimanCikis: Boolean = false,
    val sesliUyari: Boolean = true,
)

/** Fotograf turu ([TripPhoto.kind]). Veritabaninda metin olarak saklanir. */
object PhotoKind {
    const val KONTEYNER = "KONTEYNER"
    const val IRSALIYE = "IRSALIYE"
    const val DIGER = "DIGER"
    val ALL = listOf(KONTEYNER, IRSALIYE, DIGER)

    fun label(kind: String): String = when (kind) {
        KONTEYNER -> "Konteyner"
        IRSALIYE -> "İrsaliye"
        else -> "Diğer"
    }
}

/**
 * Konteyner / irsaliye fotografi (sema v2). [path] = filesDir/photos/<tripId>/... (uygulama ici asil kopya),
 * [mediaStoreUri] = Resimler/AtasoySefer/ aynasi (yoksa null). DIKKAT: alan/tip/varsayilan degisirse
 * [DbSchema] SQL'i ve yeni bir Migration gerekir (bkz. AppDatabase.MIGRATION_1_2, MigrationSqlTest).
 */
@Serializable
@Entity(tableName = "trip_photos", indices = [Index("tripId")])
data class TripPhoto(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    val path: String,
    val mediaStoreUri: String? = null,
    val createdAt: Long,
    @ColumnInfo(defaultValue = "KONTEYNER") val kind: String = PhotoKind.KONTEYNER,
)
