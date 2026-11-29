package com.atasoy.sefer.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        Port::class, PortSample::class, Trip::class, LocationPoint::class, TripEvent::class,
        Payment::class, Tariff::class, TariffTier::class, AppSettings::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun portDao(): PortDao
    abstract fun tripDao(): TripDao
    abstract fun locationDao(): LocationDao
    abstract fun eventDao(): EventDao
    abstract fun paymentDao(): PaymentDao
    abstract fun tariffDao(): TariffDao
    abstract fun settingsDao(): SettingsDao

    companion object {
        const val NAME = "atasoy_sefer.db"

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, NAME)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        Seed.run(db)
                    }

                    override fun onOpen(db: SupportSQLiteDatabase) {
                        // Dayaniklilik oncelikli: her commit diske yazilir.
                        db.query("PRAGMA synchronous=FULL").close()
                    }
                })
                // ONEMLI: fallbackToDestructiveMigration ASLA kullanilmaz. Yeni surumde Migration yazin.
                .build()
    }
}
