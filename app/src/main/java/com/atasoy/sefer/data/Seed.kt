package com.atasoy.sefer.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import java.time.LocalDate

/** Ilk kurulumda (DB olusturulurken) varsayilan limanlar ve 2026 tarifesi. Koordinat YOK: limanlar ogrenilir. */
object Seed {
    data class SeedPort(val ad: String, val alt: String, val bolge: String)

    val PORTS = listOf(
        SeedPort("Marport", "Ambarlı", "ISTANBUL"),
        SeedPort("Kumport", "Ambarlı", "ISTANBUL"),
        SeedPort("Mardaş", "Ambarlı", "ISTANBUL"),
        SeedPort("Haydarpaşa", "Kadıköy", "ISTANBUL"),
        SeedPort("Asyaport", "Barbaros", "TEKIRDAG"),
        SeedPort("Ceyport", "Tekirdağ merkez", "TEKIRDAG"),
        SeedPort("Martaş", "Marmara Ereğlisi", "TEKIRDAG"),
    )

    fun run(db: SupportSQLiteDatabase) {
        val now = System.currentTimeMillis()
        PORTS.forEachIndexed { i, p ->
            val cv = ContentValues().apply {
                put("ad", p.ad)
                put("altBaslik", p.alt)
                put("bolge", p.bolge)
                put("sira", i + 1)
                put("gizli", 0)
                put("varsayilan", 1)
                putNull("merkezLat")
                putNull("merkezLng")
                put("ornekSayisi", 0)
                putNull("yaricapM")
                put("olusturma", now)
            }
            db.insert("ports", SQLiteDatabase.CONFLICT_ABORT, cv)
        }
        val tariffId = db.insert(
            "tariffs",
            SQLiteDatabase.CONFLICT_ABORT,
            ContentValues().apply {
                put("ad", "2026 Tarifesi")
                put("gecerlilikBaslangicGun", LocalDate.of(2026, 1, 1).toEpochDay())
                put("periyot", "GUNLUK")
                put("olusturma", now)
            },
        )
        listOf(1 to 51000L, 3 to 102000L).forEach { (sira, kurus) ->
            db.insert(
                "tariff_tiers",
                SQLiteDatabase.CONFLICT_ABORT,
                ContentValues().apply {
                    put("tariffId", tariffId)
                    put("baslangicSirasi", sira)
                    put("ucretKurus", kurus)
                },
            )
        }
    }
}
