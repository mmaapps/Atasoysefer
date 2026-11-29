package com.atasoy.sefer.update

/**
 * Saf Kotlin: GitHub Release'ten surum bilgisini cikarir (birim testli).
 * Yeni bicim (1.0.0 ve sonrasi): release govdesinde makinece okunur satirlar
 *   versionCode: 12
 *   versionName: 1.0.0
 * Eski bicim (uyumluluk): etiketin sonundaki sayi (v1.0.3 -> 3, v1.0.0-b12 -> 12).
 */
object ReleaseVersion {
    private val codeLine = Regex("""(?im)^\s*versionCode\s*[:=]\s*(\d+)\s*$""")
    private val nameLine = Regex("""(?im)^\s*versionName\s*[:=]\s*([0-9A-Za-z.\-_]+)\s*$""")
    private val trailingNumber = Regex("""(\d+)\s*$""")

    fun versionCode(tag: String, body: String?): Int? {
        body?.let { b -> codeLine.find(b)?.groupValues?.get(1)?.toIntOrNull()?.let { return it } }
        return trailingNumber.find(tag.trim())?.groupValues?.get(1)?.toIntOrNull()
    }

    fun versionName(tag: String, body: String?): String {
        body?.let { b -> nameLine.find(b)?.groupValues?.get(1)?.let { return it } }
        return tag.trim().removePrefix("v").removePrefix("V").substringBefore("-b")
    }
}
