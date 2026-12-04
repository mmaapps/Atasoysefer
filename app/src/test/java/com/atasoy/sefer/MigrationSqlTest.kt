package com.atasoy.sefer

import com.atasoy.sefer.data.DbSchema
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * MIGRATION_1_2 SQL'i, Room'un TripPhoto entity'sinden urettigi SQL ile birebir ayni mi?
 * KSP derlemede app/schemas/com.atasoy.sefer.data.AppDatabase/2.json dosyasini yazar (room.schemaLocation);
 * birim testleri app/ dizininde calisir.
 */
class MigrationSqlTest {
    private fun schema(version: Int): File {
        val candidates = listOf(
            File("schemas/com.atasoy.sefer.data.AppDatabase/$version.json"),
            File("app/schemas/com.atasoy.sefer.data.AppDatabase/$version.json"),
        )
        return candidates.firstOrNull { it.exists() }
            ?: throw AssertionError("Room şema dosyası bulunamadı: ${candidates.map { it.absolutePath }}")
    }

    @Test
    fun migration12_roomSemasiylaAyni() {
        val root = Json.parseToJsonElement(schema(2).readText()).jsonObject
        val database = root["database"]!!.jsonObject
        assertEquals(2, database["version"]!!.jsonPrimitive.int)
        val entity = database["entities"]!!.jsonArray.map { it.jsonObject }
            .first { it["tableName"]!!.jsonPrimitive.content == "trip_photos" }
        val create = entity["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", "trip_photos")
        assertEquals(DbSchema.CREATE_TRIP_PHOTOS, create)
        val indices = entity["indices"]!!.jsonArray.map {
            it.jsonObject["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", "trip_photos")
        }
        assertEquals(listOf(DbSchema.CREATE_TRIP_PHOTOS_INDEX), indices)
        // Diger tablolar v2'de de var (migration onlara dokunmaz).
        val tables = database["entities"]!!.jsonArray.map { it.jsonObject["tableName"]!!.jsonPrimitive.content }.toSet()
        assertTrue(tables.containsAll(listOf("ports", "port_samples", "trips", "location_points", "trip_events", "payments", "tariffs", "tariff_tiers", "app_settings")))
    }
}
