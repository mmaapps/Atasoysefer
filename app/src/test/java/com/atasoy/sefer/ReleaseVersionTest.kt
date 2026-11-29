package com.atasoy.sefer

import com.atasoy.sefer.update.ReleaseVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseVersionTest {
    @Test
    fun bodyLineWins() {
        val body = "Atasoy Sefer 1.0.0 (kararlı sürüm)\r\nversionName: 1.0.0\r\nversionCode: 12\r\nCommit: abc"
        assertEquals(12, ReleaseVersion.versionCode("v1.0.0", body))
        assertEquals("1.0.0", ReleaseVersion.versionName("v1.0.0", body))
    }

    @Test
    fun buildSuffixTag() {
        assertEquals(15, ReleaseVersion.versionCode("v1.0.0-b15", null))
        assertEquals("1.0.0", ReleaseVersion.versionName("v1.0.0-b15", null))
    }

    @Test
    fun oldScheme() {
        assertEquals(3, ReleaseVersion.versionCode("v1.0.3", "Atasoy Sefer 1.0.3\nCommit: x"))
        assertEquals("1.0.3", ReleaseVersion.versionName("v1.0.3", null))
    }

    @Test
    fun garbage() {
        assertNull(ReleaseVersion.versionCode("latest", "yok"))
    }
}
