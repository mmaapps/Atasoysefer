package com.atasoy.sefer.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.atasoy.sefer.BuildConfig
import com.atasoy.sefer.container
import com.atasoy.sefer.core.AppLog
import com.atasoy.sefer.core.Prefs
import com.atasoy.sefer.service.Notif
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

@Serializable
data class GhAsset(
    val name: String,
    @SerialName("browser_download_url") val url: String,
    val size: Long = 0,
)

@Serializable
data class GhRelease(
    @SerialName("tag_name") val tag: String,
    val name: String? = null,
    val body: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GhAsset> = emptyList(),
)

data class UpdateInfo(val versionName: String, val run: Int, val apkUrl: String, val size: Long, val notes: String?)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val latest: String?) : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val progress: Float) : UpdateState
    data class Ready(val info: UpdateInfo, val file: File) : UpdateState
    data class Error(val message: String) : UpdateState
}

/**
 * GitHub Releases ile otomatik guncelleme. Release govdesindeki "versionCode: N" satiri (yoksa etiketin sonundaki sayi)
 * BuildConfig.VERSION_CODE'dan buyukse yeni surum vardir.
 * Ayni imza anahtariyla imzalandigi icin guncelleme verileri korur.
 */
class UpdateManager(private val ctx: Context, private val prefs: Prefs) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state

    private val apiUrl = "https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest"


    suspend fun check(notify: Boolean = false): UpdateState = withContext(Dispatchers.IO) {
        val cur = _state.value
        if (cur is UpdateState.Downloading || cur is UpdateState.Ready) return@withContext cur
        _state.value = UpdateState.Checking
        val result: UpdateState = try {
            val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "AtasoySefer-Android/${BuildConfig.VERSION_NAME}")
            }
            try {
                when (conn.responseCode) {
                    200 -> {
                        val body = conn.inputStream.use { it.readBytes().decodeToString() }
                        val rel = json.decodeFromString(GhRelease.serializer(), body)
                        val run = ReleaseVersion.versionCode(rel.tag, rel.body)
                        val apk = rel.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
                        prefs.lastUpdateCheck = System.currentTimeMillis()
                        if (run != null && apk != null && run > BuildConfig.VERSION_CODE && !rel.draft) {
                            val vn = ReleaseVersion.versionName(rel.tag, rel.body)
                            val info = UpdateInfo("$vn (kod $run)", run, apk.url, apk.size, rel.body)
                            if (notify && prefs.notifiedUpdateRun != run) {
                                prefs.notifiedUpdateRun = run
                                Notif.showUpdate(ctx, info.versionName)
                            }
                            UpdateState.Available(info)
                        } else {
                            UpdateState.UpToDate(rel.tag)
                        }
                    }
                    404 -> UpdateState.UpToDate(null) // henuz yayinlanmis surum yok
                    else -> UpdateState.Error("Sunucu yanıtı: ${conn.responseCode}")
                }
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            AppLog.w("Update", "Kontrol basarisiz", e)
            UpdateState.Error("İnternet bağlantısı yok veya GitHub'a ulaşılamadı")
        }
        _state.value = result
        result
    }

    suspend fun download(info: UpdateInfo): File? = withContext(Dispatchers.IO) {
        _state.value = UpdateState.Downloading(info, 0f)
        try {
            val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val target = File(dir, "AtasoySefer-${info.run}.apk")
            val part = File(dir, target.name + ".part")
            val conn = openFollowing(info.apkUrl)
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.size
            conn.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var read: Int
                    var done = 0L
                    var lastEmit = 0L
                    while (input.read(buf).also { read = it } >= 0) {
                        out.write(buf, 0, read)
                        done += read
                        if (total > 0 && done - lastEmit > 256 * 1024) {
                            lastEmit = done
                            _state.value = UpdateState.Downloading(info, (done.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            conn.disconnect()
            if (info.size > 0 && part.length() != info.size) throw IOException("Dosya eksik indi")
            if (!part.renameTo(target)) throw IOException("Dosya kaydedilemedi")
            _state.value = UpdateState.Ready(info, target)
            target
        } catch (e: Exception) {
            AppLog.w("Update", "Indirme basarisiz", e)
            _state.value = UpdateState.Error(e.message ?: "İndirme başarısız")
            null
        }
    }

    private fun openFollowing(urlStr: String): HttpURLConnection {
        var url = URL(urlStr)
        repeat(6) {
            val c = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "AtasoySefer-Android/${BuildConfig.VERSION_NAME}")
                setRequestProperty("Accept", "application/octet-stream")
            }
            val code = c.responseCode
            when {
                code == 200 -> return c
                code in 300..399 -> {
                    val loc = c.getHeaderField("Location")
                    c.disconnect()
                    if (loc == null) throw IOException("Yönlendirme hatası")
                    url = URL(url, loc)
                }
                else -> {
                    c.disconnect()
                    throw IOException("İndirme hatası: $code")
                }
            }
        }
        throw IOException("Çok fazla yönlendirme")
    }

    /** Kurulum ekranini acar. Bilinmeyen kaynak izni yoksa ilgili ayara yonlendirir ve false doner. */
    fun install(activityCtx: Context, file: File): Boolean {
        if (Build.VERSION.SDK_INT >= 26 && !activityCtx.packageManager.canRequestPackageInstalls()) {
            try {
                activityCtx.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activityCtx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            } catch (e: Exception) {
                AppLog.w("Update", "Bilinmeyen kaynak ayari acilamadi", e)
            }
            return false
        }
        val uri = FileProvider.getUriForFile(activityCtx, "${activityCtx.packageName}.fileprovider", file)
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        activityCtx.startActivity(i)
        return true
    }
}

class UpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        try {
            applicationContext.container.updates.check(notify = true)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.w("Update", "Worker", e)
        }
        return Result.success()
    }
}
