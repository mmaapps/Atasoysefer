package com.atasoy.sefer.data

import androidx.room.withTransaction
import com.atasoy.sefer.domain.GeoFix
import com.atasoy.sefer.domain.LearnSample
import com.atasoy.sefer.domain.PayPeriod
import com.atasoy.sefer.domain.PaymentCalculator
import com.atasoy.sefer.domain.PortLearner
import com.atasoy.sefer.domain.PortRegion
import com.atasoy.sefer.domain.TariffDef
import com.atasoy.sefer.domain.TierDef
import com.atasoy.sefer.domain.EventSource
import com.atasoy.sefer.domain.WorkDay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.LocalDate

class SettingsRepository(private val db: AppDatabase) {
    val settings: Flow<AppSettings> = db.settingsDao().observe().map { it ?: AppSettings() }

    suspend fun get(): AppSettings = db.settingsDao().get() ?: AppSettings()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        db.withTransaction { db.settingsDao().upsert(transform(get())) }
    }
}

enum class LearnResult { FIRST_LEARNED, REFINED, FAR, INACCURATE, NO_FIX, NOT_A_PORT }

class PortRepository(private val db: AppDatabase, private val settings: SettingsRepository) {
    private val dao = db.portDao()
    val ports: Flow<List<Port>> = dao.observeAll()

    suspend fun get(id: Long): Port? = dao.get(id)

    suspend fun add(ad: String, bolge: PortRegion, altBaslik: String? = null): Long = db.withTransaction {
        dao.insert(
            Port(
                ad = ad.trim(),
                altBaslik = altBaslik?.trim()?.ifBlank { null },
                bolge = bolge,
                sira = dao.maxSira() + 1,
                olusturma = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun update(p: Port) = dao.update(p)

    suspend fun rename(id: Long, ad: String, altBaslik: String?) {
        val p = dao.get(id) ?: return
        dao.update(p.copy(ad = ad.trim(), altBaslik = altBaslik?.trim()?.ifBlank { null }))
    }

    suspend fun setHidden(id: Long, hidden: Boolean) {
        val p = dao.get(id) ?: return
        dao.update(p.copy(gizli = hidden))
    }

    suspend fun setRegion(id: Long, bolge: PortRegion) {
        val p = dao.get(id) ?: return
        dao.update(p.copy(bolge = bolge))
    }

    /** Siralamada bir yukari/asagi tasir. */
    suspend fun move(id: Long, up: Boolean) = db.withTransaction {
        val all = dao.getAll().toMutableList()
        val i = all.indexOfFirst { it.id == id }
        val j = if (up) i - 1 else i + 1
        if (i < 0 || j < 0 || j >= all.size) return@withTransaction
        val a = all[i]
        all[i] = all[j]
        all[j] = a
        all.forEachIndexed { idx, p -> if (p.sira != idx + 1) dao.update(p.copy(sira = idx + 1)) }
    }

    suspend fun resetLocation(id: Long) = db.withTransaction {
        val p = dao.get(id) ?: return@withTransaction
        dao.deleteSamples(id)
        dao.update(p.copy(merkezLat = null, merkezLng = null, ornekSayisi = 0))
    }

    /**
     * Yanlis varis geri alindiginda o seferin liman ornegi gecersiz sayilir ve merkez yeniden hesaplanir.
     * Gecerli ornek kalmazsa liman konumu "ogrenilmedi" durumuna doner.
     */
    suspend fun forgetTripSample(portId: Long, tripId: Long) = db.withTransaction {
        val p = dao.get(portId) ?: return@withTransaction
        dao.invalidateTripSamples(portId, tripId)
        val samples = dao.validSamples(portId, PortLearner.MAX_SAMPLES)
        val c = PortLearner.centroid(samples.map { LearnSample(it.lat, it.lng, it.dogrulukM) })
        val count = dao.validSampleCount(portId)
        dao.update(
            if (c == null) p.copy(merkezLat = null, merkezLng = null, ornekSayisi = 0)
            else p.copy(merkezLat = c.first, merkezLng = c.second, ornekSayisi = count),
        )
    }

    /** Kullanicinin ekledigi limani siler (varsayilan limanlar silinmez, gizlenir). Aktif sefer hedefiyse silinmez. */
    suspend fun delete(id: Long): Boolean = db.withTransaction {
        val p = dao.get(id) ?: return@withTransaction false
        if (p.varsayilan) return@withTransaction false
        if (db.tripDao().activeCountForPort(id) > 0) return@withTransaction false
        dao.deleteSamples(id)
        dao.deletePort(id)
        true
    }

    suspend fun radiusFor(p: Port): Int = p.yaricapM ?: settings.get().varsayilanYaricapM

    /** Varis konumunu limana ornek olarak ekler; ilk ornekse liman konumu ogrenilir. */
    suspend fun learn(portId: Long?, tripId: Long?, fix: GeoFix?, source: EventSource): LearnResult {
        if (portId == null) return LearnResult.NOT_A_PORT
        if (fix == null) return LearnResult.NO_FIX
        return db.withTransaction {
            val p = dao.get(portId) ?: return@withTransaction LearnResult.NOT_A_PORT
            val radius = radiusFor(p)
            val decision = PortLearner.classify(p.merkezLat, p.merkezLng, LearnSample(fix.lat, fix.lng, fix.accuracyM), radius)
            val valid = decision == PortLearner.Decision.FIRST || decision == PortLearner.Decision.ADD
            dao.insertSample(
                PortSample(
                    portId = portId, tripId = tripId, lat = fix.lat, lng = fix.lng, dogrulukM = fix.accuracyM,
                    kaynak = source, gecerli = valid, zaman = fix.time,
                ),
            )
            if (valid) {
                val samples = dao.validSamples(portId, PortLearner.MAX_SAMPLES)
                val c = PortLearner.centroid(samples.map { LearnSample(it.lat, it.lng, it.dogrulukM) })
                if (c != null) {
                    dao.update(p.copy(merkezLat = c.first, merkezLng = c.second, ornekSayisi = p.ornekSayisi + 1))
                }
            }
            when (decision) {
                PortLearner.Decision.FIRST -> LearnResult.FIRST_LEARNED
                PortLearner.Decision.ADD -> LearnResult.REFINED
                PortLearner.Decision.FAR -> LearnResult.FAR
                PortLearner.Decision.INACCURATE -> LearnResult.INACCURATE
            }
        }
    }
}

data class NextPrice(val sira: Int, val kurus: Long)

class TariffRepository(private val db: AppDatabase, private val settings: SettingsRepository) {
    private val dao = db.tariffDao()

    val defs: Flow<List<TariffDef>> = combine(dao.observeTariffs(), dao.observeTiers()) { t, tiers -> toDefs(t, tiers) }

    private fun toDefs(t: List<Tariff>, tiers: List<TariffTier>): List<TariffDef> = t.map { tr ->
        TariffDef(
            id = tr.id,
            startDay = tr.gecerlilikBaslangicGun,
            period = tr.periyot,
            tiers = tiers.filter { it.tariffId == tr.id }.map { TierDef(it.baslangicSirasi, it.ucretKurus) },
        )
    }

    suspend fun defs(): List<TariffDef> = toDefs(dao.tariffs(), dao.tiers())

    suspend fun calculator(): PaymentCalculator = PaymentCalculator(defs())

    /** Bugun gecerli tarife. */
    val current: Flow<TariffDef?> = combine(defs, settings.settings) { d, s ->
        PaymentCalculator(d).tariffFor(WorkDay.dateOf(System.currentTimeMillis(), s.gunBaslangicSaati).toEpochDay())
    }

    /** Bu donemde siradaki seferin ucreti. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun nextPrice(): Flow<NextPrice?> = combine(defs, settings.settings) { d, s -> d to s }.flatMapLatest { (d, s) ->
        val now = System.currentTimeMillis()
        val calc = PaymentCalculator(d)
        val t = calc.tariffFor(WorkDay.dateOf(now, s.gunBaslangicSaati).toEpochDay())
        if (t == null) {
            flowOf(null)
        } else {
            val key = WorkDay.periodKey(now, t.period, s.gunBaslangicSaati)
            db.tripDao().observeGroupCount(t.id, key).map { c -> NextPrice(c + 1, calc.nextPrice(t, c)) }
        }
    }

    /**
     * Yeni tarife kaydeder. [applyToPast] ise tum tarifeler silinir, tek tarife gecmise de uygulanir.
     * Degilse bugunden (is gunu) itibaren gecerli yeni tarife eklenir (eski seferler eski fiyati korur).
     * Donen deger: yeniden hesaplamanin baslayacagi gun (epochDay).
     */
    suspend fun save(tiers: List<TierDef>, period: PayPeriod, applyToPast: Boolean): Long = db.withTransaction {
        val now = System.currentTimeMillis()
        val s = settings.get()
        val today = WorkDay.dateOf(now, s.gunBaslangicSaati)
        if (applyToPast) {
            dao.clearTiers()
            dao.clearTariffs()
            val id = dao.insertTariff(Tariff(ad = "Tarife", gecerlilikBaslangicGun = LocalDate.of(2000, 1, 1).toEpochDay(), periyot = period, olusturma = now))
            dao.insertTiers(tiers.map { TariffTier(tariffId = id, baslangicSirasi = it.fromSira, ucretKurus = it.kurus) })
            Long.MIN_VALUE
        } else {
            val existing = dao.tariffs().firstOrNull { it.gecerlilikBaslangicGun == today.toEpochDay() }
            val id = if (existing != null) {
                dao.updateTariff(existing.copy(periyot = period))
                dao.deleteTiers(existing.id)
                existing.id
            } else {
                dao.insertTariff(
                    Tariff(ad = "${TrDate.short(today)} tarifesi", gecerlilikBaslangicGun = today.toEpochDay(), periyot = period, olusturma = now),
                )
            }
            dao.insertTiers(tiers.map { TariffTier(tariffId = id, baslangicSirasi = it.fromSira, ucretKurus = it.kurus) })
            today.toEpochDay()
        }
    }
}

private object TrDate {
    fun short(d: LocalDate) = "%02d.%02d.%d".format(d.dayOfMonth, d.monthValue, d.year)
}
