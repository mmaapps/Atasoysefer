package com.atasoy.sefer.data

/**
 * Migration SQL'leri (saf Kotlin, birim testli: MigrationSqlTest). Room'un entity'den urettigi SQL ile BIREBIR ayni
 * olmalidir; aksi halde Room acilista "Migration didn't properly handle" hatasiyla coker. Test, CI'da KSP'nin urettigi
 * app/schemas/.../2.json ile karsilastirir.
 */
object DbSchema {
    /** v2: [TripPhoto] tablosu. */
    const val CREATE_TRIP_PHOTOS =
        "CREATE TABLE IF NOT EXISTS `trip_photos` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`tripId` INTEGER NOT NULL, " +
            "`path` TEXT NOT NULL, " +
            "`mediaStoreUri` TEXT, " +
            "`createdAt` INTEGER NOT NULL, " +
            "`kind` TEXT NOT NULL DEFAULT 'KONTEYNER')"

    const val CREATE_TRIP_PHOTOS_INDEX =
        "CREATE INDEX IF NOT EXISTS `index_trip_photos_tripId` ON `trip_photos` (`tripId`)"
}
