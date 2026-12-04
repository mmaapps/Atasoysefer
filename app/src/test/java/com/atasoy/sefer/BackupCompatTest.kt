package com.atasoy.sefer

import com.atasoy.sefer.backup.BackupData
import com.atasoy.sefer.data.PhotoKind
import com.atasoy.sefer.data.TripPhoto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Yedek data.json geri uyumlulugu: fotografsiz (1.1.0 oncesi) yedekler okunur; yeni alan gidip gelir. */
class BackupCompatTest {
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    @Test
    fun eskiYedekFotografAlaniOlmadanOkunur() {
        val old = """{"settings":null,"ports":[],"portSamples":[],"tariffs":[],"tariffTiers":[],"trips":[],"events":[],"payments":[]}"""
        val d = json.decodeFromString(BackupData.serializer(), old)
        assertNull(d.photos)
    }

    @Test
    fun fotografSatirlariGidipGelir() {
        val p = TripPhoto(id = 3, tripId = 12, path = "photos/12/a.jpg", mediaStoreUri = null, createdAt = 1700000000000, kind = PhotoKind.IRSALIYE)
        val text = json.encodeToString(BackupData.serializer(), BackupData(photos = listOf(p)))
        val back = json.decodeFromString(BackupData.serializer(), text)
        assertEquals(listOf(p), back.photos)
        // Eksik "kind" alani varsayilana duser.
        val noKind = """{"photos":[{"id":1,"tripId":2,"path":"photos/2/b.jpg","createdAt":5}]}"""
        assertEquals(PhotoKind.KONTEYNER, json.decodeFromString(BackupData.serializer(), noKind).photos!!.single().kind)
    }
}
