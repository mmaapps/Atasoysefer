package com.atasoy.sefer.data

import androidx.room.withTransaction
import com.atasoy.sefer.domain.EventSource
import com.atasoy.sefer.domain.EventType
import com.atasoy.sefer.domain.GeoFix
import com.atasoy.sefer.domain.PaymentCalculator
import com.atasoy.sefer.domain.PortRegion
import com.atasoy.sefer.domain.PricedItem
import com.atasoy.sefer.domain.TripPhase
import com.atasoy.sefer.domain.TripStatus
import com.atasoy.sefer.domain.WorkDay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class TripException(message: String) : Exception(message)

data class ArrivalOutcome(val trip: Trip, val learn: LearnResult)

/**
 * Tum sefer durum degisiklikleri buradan gecer (tek Mutex + Room transaction).
 * Durum makinesi: YOLDA -> LIMANDA -> DONUSTE -> TAMAMLANDI (gidis-donus = 1 sefer).
 */
class TripRepository(
    private val db: AppDatabase,
    private val ports: PortRepository,
    private val tariffs: TariffRepository,
    private val settings: SettingsRepository,
    private val hooks: Hooks,
) {
    interface Hooks {
        fun onTripStarted(trip: Trip)
        fun onTripChanged(trip: Trip)
        fun onTripFinished(trip: Trip)
    }

    private val mutex = Mutex()
    private val tripDao = db.tripDao()
    private val eventDao = db.eventDao()

    val active: Flow<Trip?> = tripDao.observeActive()

    fun observe(id: Long): Flow<Trip?> = tripDao.observe(id)

    fun history(limit: Int = 500): Flow<List<Trip>> = tripDao.observeHistory(limit)

    fun points(tripId: Long): Flow<List<LocationPoint>> = db.locationDao().observeValid(tripId)

    fun events(tripId: Long): Flow<List<TripEvent>> = eventDao.observeForTrip(tripId)

    suspend fun getActive(): Trip? = tripDao.getActive()

    suspend fun get(id: Long): Trip? = tripDao.get(id)

    private suspend fun event(trip: Trip, tip: EventType, old: TripStatus?, source: EventSource, fix: GeoFix?, detay: String? = null) {
        eventDao.insert(
            TripEvent(
                tripId = trip.id, tip = tip, oncekiDurum = old, yeniDurum = trip.durum,
                zaman = System.currentTimeMillis(), lat = fix?.lat, lng = fix?.lng, kaynak = source, detay = detay,
            ),
        )
    }

    /** Liman butonu veya "Diger yer". Aktif sefer varsa hata. */
    suspend fun startTrip(
        portId: Long?,
        digerAd: String? = null,
        digerAciklama: String? = null,
        saveAsPort: Boolean = false,
        fix: GeoFix? = null,
    ): Trip {
        val trip = mutex.withLock {
            db.withTransaction {
                if (tripDao.getActive() != null) throw TripException("Önce mevcut seferi bitirin.")
                var pid = portId
                val name: String
                var alt: String? = null
                if (pid != null) {
                    val p = ports.get(pid) ?: throw TripException("Liman bulunamadı.")
                    name = p.ad
                    alt = p.altBaslik
                } else {
                    val n = digerAd?.trim().orEmpty()
                    if (n.isEmpty()) throw TripException("Yer adı yazın.")
                    name = n
                    if (saveAsPort) pid = ports.add(n, PortRegion.DIGER, digerAciklama)
                }
                val now = System.currentTimeMillis()
                val t = Trip(
                    portId = pid,
                    hedefAdi = name,
                    hedefAciklama = if (portId == null) digerAciklama?.trim()?.ifBlank { null } else alt,
                    durum = TripStatus.YOLDA,
                    baslangicZamani = now,
                    baslangicLat = fix?.lat,
                    baslangicLng = fix?.lng,
                    olusturma = now,
                    guncelleme = now,
                )
                val id = tripDao.insert(t)
                val saved = t.copy(id = id)
                event(saved, EventType.OLUSTURULDU, null, EventSource.MANUEL, fix)
                saved
            }
        }
        hooks.onTripStarted(trip)
        return trip
    }

    suspend fun setStartLocationIfMissing(tripId: Long, fix: GeoFix) = mutex.withLock {
        db.withTransaction {
            val t = tripDao.get(tripId) ?: return@withTransaction
            if (t.baslangicLat != null) return@withTransaction
            val u = t.copy(baslangicLat = fix.lat, baslangicLng = fix.lng, guncelleme = System.currentTimeMillis())
            tripDao.update(u)
            event(u, EventType.BASLANGIC_KONUMU, u.durum, EventSource.SISTEM, fix)
        }
    }

    /** YOLDA -> LIMANDA. Manuel "VARDIM" veya otomatik varis. Liman konumu ogrenilir / iyilesir. */
    suspend fun markArrived(source: EventSource, fix: GeoFix?): ArrivalOutcome {
        val trip = mutex.withLock {
            db.withTransaction {
                val t = tripDao.getActive() ?: throw TripException("Aktif sefer yok.")
                if (t.durum != TripStatus.YOLDA) throw TripException("Zaten ${t.durum.label}.")
                val time = if (source == EventSource.OTOMATIK_KONUM && fix != null) fix.time else System.currentTimeMillis()
                val u = t.copy(
                    durum = TripStatus.LIMANDA,
                    varisZamani = time,
                    varisLat = fix?.lat,
                    varisLng = fix?.lng,
                    varisKaynagi = source,
                    guncelleme = System.currentTimeMillis(),
                )
                tripDao.update(u)
                event(u, EventType.VARILDI, t.durum, source, fix)
                u
            }
        }
        val learn = try {
            ports.learn(trip.portId, trip.id, fix, source)
        } catch (e: Exception) {
            LearnResult.NO_FIX
        }
        hooks.onTripChanged(trip)
        return ArrivalOutcome(trip, learn)
    }

    /** LIMANDA -> DONUSTE ("Limandan cıktım, dönüş"). Bekleme suresi = cikis - varis. */
    suspend fun markLeftPort(source: EventSource, fix: GeoFix?): Trip {
        val trip = mutex.withLock {
            db.withTransaction {
                val t = tripDao.getActive() ?: throw TripException("Aktif sefer yok.")
                if (t.durum != TripStatus.LIMANDA) throw TripException("Önce limana varış kaydedin.")
                val time = if (source == EventSource.OTOMATIK_KONUM && fix != null) fix.time else System.currentTimeMillis()
                val u = t.copy(
                    durum = TripStatus.DONUSTE,
                    limanCikisZamani = time,
                    limanCikisLat = fix?.lat,
                    limanCikisLng = fix?.lng,
                    guncelleme = System.currentTimeMillis(),
                )
                tripDao.update(u)
                event(u, EventType.LIMANDAN_CIKILDI, t.durum, source, fix)
                u
            }
        }
        hooks.onTripChanged(trip)
        return trip
    }

    /** Seferi bitir (DONUSTE, LIMANDA veya varissiz YOLDA). Ucret hesaplanir. */
    suspend fun finishTrip(source: EventSource, fix: GeoFix?): Trip {
        val trip = mutex.withLock {
            db.withTransaction {
                val t = tripDao.getActive() ?: throw TripException("Aktif sefer yok.")
                val now = System.currentTimeMillis()
                val u = t.copy(
                    durum = TripStatus.TAMAMLANDI,
                    limanCikisZamani = if (t.durum == TripStatus.LIMANDA) now else t.limanCikisZamani,
                    limanCikisLat = if (t.durum == TripStatus.LIMANDA) fix?.lat else t.limanCikisLat,
                    limanCikisLng = if (t.durum == TripStatus.LIMANDA) fix?.lng else t.limanCikisLng,
                    bitisZamani = now,
                    bitisLat = fix?.lat,
                    bitisLng = fix?.lng,
                    guncelleme = now,
                )
                tripDao.update(u)
                event(u, EventType.BITIRILDI, t.durum, source, fix)
                assignTariff(u, tariffs.calculator(), settings.get().gunBaslangicSaati)
            }
        }
        hooks.onTripFinished(trip)
        return trip
    }

    /**
     * Aktif seferde son adimi geri alir: LIMANDA -> YOLDA ("Yanlis varis") veya DONUSTE -> LIMANDA ("Yanlis cikis").
     * Varis geri alinirsa o varistan ogrenilen liman ornegi de gecersiz sayilir. Dondurulen: [geri alinan durum].
     */
    suspend fun undoLastStep(): Trip {
        var forgetPort: Long? = null
        val trip = mutex.withLock {
            db.withTransaction {
                val t = tripDao.getActive() ?: throw TripException("Aktif sefer yok.")
                val now = System.currentTimeMillis()
                val u = when (t.durum) {
                    TripStatus.LIMANDA -> t.copy(
                        durum = TripStatus.YOLDA,
                        varisZamani = null,
                        varisLat = null,
                        varisLng = null,
                        varisKaynagi = null,
                        gidisMesafeM = t.gidisMesafeM + t.limanIciMesafeM,
                        limanIciMesafeM = 0.0,
                        guncelleme = now,
                    )
                    TripStatus.DONUSTE -> t.copy(
                        durum = TripStatus.LIMANDA,
                        limanCikisZamani = null,
                        limanCikisLat = null,
                        limanCikisLng = null,
                        limanIciMesafeM = t.limanIciMesafeM + t.donusMesafeM,
                        donusMesafeM = 0.0,
                        guncelleme = now,
                    )
                    else -> throw TripException("Geri alınacak adım yok.")
                }
                tripDao.update(u)
                if (t.durum == TripStatus.LIMANDA) {
                    t.varisZamani?.let { db.locationDao().setPhaseFrom(t.id, it, TripPhase.GIDIS.name) }
                    forgetPort = t.portId
                } else {
                    t.limanCikisZamani?.let { db.locationDao().setPhaseFrom(t.id, it, TripPhase.LIMAN.name) }
                }
                event(u, EventType.GERI_ALINDI, t.durum, EventSource.MANUEL, null, "${t.durum.name}->${u.durum.name}")
                u
            }
        }
        forgetPort?.let { pid ->
            try {
                ports.forgetTripSample(pid, trip.id)
            } catch (_: Exception) {
            }
        }
        hooks.onTripChanged(trip)
        return trip
    }

    /** Yanlislikla baslatilan seferi iptal eder (ucrete dahil degil). */
    suspend fun cancelTrip(): Trip {
        val trip = mutex.withLock {
            db.withTransaction {
                val t = tripDao.getActive() ?: throw TripException("Aktif sefer yok.")
                val now = System.currentTimeMillis()
                val u = t.copy(durum = TripStatus.IPTAL, ucreteDahil = false, bitisZamani = now, guncelleme = now)
                tripDao.update(u)
                event(u, EventType.IPTAL_EDILDI, t.durum, EventSource.MANUEL, null)
                u
            }
        }
        hooks.onTripFinished(trip)
        return trip
    }

    /** Yumusak silme + ayni donemin siralarini yeniden hesaplar. */
    suspend fun deleteTrip(id: Long) {
        val trip = mutex.withLock {
            db.withTransaction {
                val t = tripDao.get(id) ?: return@withTransaction null
                val now = System.currentTimeMillis()
                val u = t.copy(
                    silindi = true,
                    durum = if (t.durum.isActive) TripStatus.IPTAL else t.durum,
                    bitisZamani = t.bitisZamani ?: now,
                    guncelleme = now,
                )
                tripDao.update(u)
                event(u, EventType.SILINDI, t.durum, EventSource.MANUEL, null)
                recalcGroupOf(t, tariffs.calculator())
                u
            }
        } ?: return
        hooks.onTripFinished(trip)
    }

    suspend fun updateInfo(id: Long, konteynerNo: String?, not: String?) = mutex.withLock {
        db.withTransaction {
            val t = tripDao.get(id) ?: return@withTransaction
            val u = t.copy(
                konteynerNo = konteynerNo?.trim()?.uppercase()?.ifBlank { null },
                notMetni = not?.trim()?.ifBlank { null },
                guncelleme = System.currentTimeMillis(),
            )
            tripDao.update(u)
            event(u, EventType.BILGI_DEGISTI, u.durum, EventSource.MANUEL, null)
        }
    }

    /** Ucreti elle belirle ([kurus] null => otomatige don). */
    suspend fun setManualPrice(id: Long, kurus: Long?) = mutex.withLock {
        db.withTransaction {
            val t = tripDao.get(id) ?: return@withTransaction
            val u = if (kurus == null) t.copy(ucretManuel = false) else t.copy(ucretManuel = true, ucretKurus = kurus)
            tripDao.update(u.copy(guncelleme = System.currentTimeMillis()))
            event(u, EventType.UCRET_DEGISTIRILDI, u.durum, EventSource.MANUEL, null, kurus?.toString())
            recalcGroupOf(u, tariffs.calculator())
        }
    }

    suspend fun setIncluded(id: Long, included: Boolean) = mutex.withLock {
        db.withTransaction {
            val t = tripDao.get(id) ?: return@withTransaction
            val u = t.copy(ucreteDahil = included, guncelleme = System.currentTimeMillis())
            tripDao.update(u)
            event(u, EventType.UCRET_DEGISTIRILDI, u.durum, EventSource.MANUEL, null, "ucreteDahil=$included")
            if (u.durum == TripStatus.TAMAMLANDI) {
                if (included && u.tarifeId == null) {
                    assignTariff(u, tariffs.calculator(), settings.get().gunBaslangicSaati)
                } else {
                    recalcGroupOf(u, tariffs.calculator())
                }
            }
        }
    }

    /** Servisten gelen konum noktasi: aninda yazilir, km faz bazli eklenir. */
    suspend fun addPoint(tripId: Long, fix: GeoFix, phase: TripPhase, valid: Boolean, addDistanceM: Double) = mutex.withLock {
        db.withTransaction {
            db.locationDao().insert(
                LocationPoint(
                    tripId = tripId, zaman = fix.time, lat = fix.lat, lng = fix.lng, dogrulukM = fix.accuracyM,
                    hizMs = fix.speedMs, faz = phase, gecerli = valid,
                ),
            )
            if (addDistanceM > 0) {
                when (phase) {
                    TripPhase.GIDIS -> tripDao.addDistance(tripId, addDistanceM, 0.0, 0.0)
                    TripPhase.LIMAN -> tripDao.addDistance(tripId, 0.0, addDistanceM, 0.0)
                    TripPhase.DONUS -> tripDao.addDistance(tripId, 0.0, 0.0, addDistanceM)
                }
            }
        }
    }

    suspend fun recordOutage(tripId: Long, gapMin: Long) = mutex.withLock {
        db.withTransaction {
            val t = tripDao.get(tripId) ?: return@withTransaction
            val u = t.copy(kesintiSayisi = t.kesintiSayisi + 1)
            tripDao.update(u)
            event(u, EventType.SERVIS_KESINTISI, u.durum, EventSource.SISTEM, null, "{\"boslukDk\":$gapMin}")
        }
    }

    /** Aktif sefer icin tahmini ucret (donemde kacinci sefer olacagi). */
    suspend fun estimate(trip: Trip): NextPrice? {
        val s = settings.get()
        val calc = tariffs.calculator()
        val t = calc.tariffFor(WorkDay.dateOf(trip.baslangicZamani, s.gunBaslangicSaati).toEpochDay()) ?: return null
        val key = WorkDay.periodKey(trip.baslangicZamani, t.period, s.gunBaslangicSaati)
        val c = tripDao.groupCount(t.id, key)
        return NextPrice(c + 1, calc.nextPrice(t, c))
    }

    /**
     * Tarife degisince: [fromDay] (is gunu, epochDay) ve sonrasindaki tamamlanmis seferlere tarife yeniden atanir,
     * etkilenen tum gruplar yeniden hesaplanir. Eski seferler eski fiyatini korur.
     */
    suspend fun recalcFrom(fromDay: Long) = mutex.withLock {
        db.withTransaction {
            val s = settings.get()
            val calc = tariffs.calculator()
            val groups = HashSet<Pair<Long, String>>()
            for (t in tripDao.allCompleted()) {
                val day = WorkDay.dateOf(t.baslangicZamani, s.gunBaslangicSaati).toEpochDay()
                if (day < fromDay) continue
                val tf = calc.tariffFor(day) ?: continue
                val key = WorkDay.periodKey(t.baslangicZamani, tf.period, s.gunBaslangicSaati)
                val oldTid = t.tarifeId
                val oldKey = t.donemAnahtari
                if (oldTid != null && oldKey != null) groups.add(oldTid to oldKey)
                groups.add(tf.id to key)
                if (oldTid != tf.id || oldKey != key) tripDao.update(t.copy(tarifeId = tf.id, donemAnahtari = key))
            }
            for ((tid, key) in groups) recalcGroup(tid, key, calc)
        }
    }

    // --- ic yardimcilar (transaction icinde cagrilir) ---

    private suspend fun assignTariff(trip: Trip, calc: PaymentCalculator, dayStartHour: Int): Trip {
        val day = WorkDay.dateOf(trip.baslangicZamani, dayStartHour).toEpochDay()
        val t = calc.tariffFor(day) ?: return trip
        val key = WorkDay.periodKey(trip.baslangicZamani, t.period, dayStartHour)
        val u = trip.copy(tarifeId = t.id, donemAnahtari = key)
        tripDao.update(u)
        recalcGroup(t.id, key, calc)
        return tripDao.get(trip.id) ?: u
    }

    private suspend fun recalcGroupOf(trip: Trip, calc: PaymentCalculator) {
        val tid = trip.tarifeId ?: return
        val key = trip.donemAnahtari ?: return
        recalcGroup(tid, key, calc)
    }

    private suspend fun recalcGroup(tarifeId: Long, key: String, calc: PaymentCalculator) {
        val tariff = calc.tariffById(tarifeId) ?: return
        val group = tripDao.getGroup(tarifeId, key)
        val assignments = calc.recalcGroup(tariff, group.map { PricedItem(it.id, it.baslangicZamani, it.ucretManuel) })
        val byId = group.associateBy { it.id }
        for (a in assignments) {
            val t = byId[a.tripId] ?: continue
            val newPrice = a.kurus ?: t.ucretKurus
            if (t.donemSirasi != a.sira || t.ucretKurus != newPrice) {
                tripDao.update(t.copy(donemSirasi = a.sira, ucretKurus = newPrice))
            }
        }
    }
}
