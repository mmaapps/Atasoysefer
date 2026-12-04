package com.atasoy.sefer.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        Port::class, PortSample::class, Trip::class, LocationPoint::class, TripEvent::class,
        Payment::class, Tariff::class, TariffTier::class, AppSettings::class, TripPhoto::class,
    ],
    version = 2,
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
    abstract fun photoDao(): PhotoDao

    companion object {
        const val NAME = "atasoy_sefer.db"

        /** v1 -> v2: konteyner/irsaliye fotograflari tablosu. Eski tablolara dokunulmaz (veri korunur). */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(DbSchema.CREATE_TRIP_PHOTOS)
                db.execSQL(DbSchema.CREATE_TRIP_PHOTOS_INDEX)
            }
        }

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
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
