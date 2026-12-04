package com.atasoy.sefer.ui.screens

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atasoy.sefer.container
import com.atasoy.sefer.core.AppLog
import com.atasoy.sefer.core.TrFormat
import com.atasoy.sefer.data.PhotoKind
import com.atasoy.sefer.data.TripPhoto
import com.atasoy.sefer.ui.Card
import com.atasoy.sefer.ui.ConfirmDialog
import com.atasoy.sefer.ui.SecondaryButton
import com.atasoy.sefer.ui.theme.C
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Sefer fotograflari karti (aktif sefer ekrani + sefer detayi): tur secimi (Konteyner / Irsaliye / Diger),
 * "Fotograf cek" (TakePicture + FileProvider), "Galeriden ekle" (PickMultipleVisualMedia), kucuk resimler,
 * dokun -> tam ekran, basili tut -> onayla sil. Dosya isleri photo/PhotoStore.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TripPhotosSection(tripId: Long, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val c = ctx.container
    val store = c.photoStore
    val scope = rememberCoroutineScope()
    val photos by remember(tripId) { c.photos.forTrip(tripId) }.collectAsStateWithLifecycle(emptyList())
    var kind by rememberSaveable { mutableStateOf(PhotoKind.KONTEYNER) }
    // Kamera acikken surec olebilir: hedef dosya yolu kaydedilir.
    var cameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<TripPhoto?>(null) }
    var deleting by remember { mutableStateOf<TripPhoto?>(null) }
    var afterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }

    fun importAll(uris: List<Uri>, k: String, cleanup: File? = null) {
        if (uris.isEmpty()) {
            cleanup?.delete()
            return
        }
        busy = true
        val app = ctx.applicationContext
        // Uygulama kapsami: ekrandan cikilsa da kayit yarida kalmaz.
        c.appScope.launch {
            var ok = 0
            var noMirror = 0
            var error: String? = null
            for (u in uris) {
                try {
                    val (_, mirrored) = store.import(tripId, u, k)
                    ok++
                    if (!mirrored) noMirror++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLog.w("Photos", "Fotograf eklenemedi", e)
                    error = e.message ?: e.javaClass.simpleName
                }
            }
            cleanup?.delete()
            withContext(Dispatchers.Main) {
                busy = false
                val msg = when {
                    ok == 0 -> "Fotoğraf eklenemedi: ${error ?: "bilinmeyen hata"}"
                    error != null -> "$ok fotoğraf eklendi, bazıları eklenemedi: $error"
                    else -> (if (ok == 1) "Fotoğraf eklendi." else "$ok fotoğraf eklendi.") +
                        if (noMirror > 0) " (Galeriye kopyalanamadı, uygulamada kayıtlı.)" else ""
                }
                app.toast(msg, long = ok == 0 || error != null || noMirror > 0)
            }
        }
    }

    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { _ ->
        val path = cameraPath
        cameraPath = null
        if (path != null) {
            val f = File(path)
            // Bazi kamera uygulamalari sonucu yanlis bildirir: dosya doluysa kabul edilir.
            if (f.exists() && f.length() > 0) importAll(listOf(Uri.fromFile(f)), kind, cleanup = f) else f.delete()
        }
    }
    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        importAll(uris, kind)
    }
    // Yalnizca Android 8-9: galeri aynasi icin depolama izni (verilmezse fotograf yine uygulamaya kaydedilir).
    val legacyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
        afterPermission?.invoke()
        afterPermission = null
    }

    fun withStorage(action: () -> Unit) {
        val needs = Build.VERSION.SDK_INT < 29 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        if (needs) {
            afterPermission = action
            legacyPermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            action()
        }
    }

    fun launchCamera() {
        try {
            val f = store.newCameraFile()
            cameraPath = f.absolutePath
            takePicture.launch(store.uriFor(f))
        } catch (e: ActivityNotFoundException) {
            cameraPath = null
            ctx.toast("Kamera uygulaması bulunamadı.")
        } catch (e: Exception) {
            cameraPath = null
            AppLog.w("Photos", "Kamera acilamadi", e)
            ctx.toast("Kamera açılamadı: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun launchGallery() {
        try {
            pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (e: Exception) {
            AppLog.w("Photos", "Galeri acilamadi", e)
            ctx.toast("Galeri açılamadı: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    Card(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Fotoğraflar", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
            if (photos.isNotEmpty()) Text("${photos.size} fotoğraf", color = C.Muted, fontSize = 13.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PhotoKind.ALL.forEach { k ->
                KindChip(PhotoKind.label(k), selected = k == kind) { kind = k }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton("Fotoğraf çek", { withStorage { launchCamera() } }, Modifier.weight(1f), enabled = !busy, icon = Icons.Filled.PhotoCamera)
            SecondaryButton("Galeriden ekle", { withStorage { launchGallery() } }, Modifier.weight(1f), enabled = !busy, icon = Icons.Filled.PhotoLibrary)
        }
        if (busy) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(color = C.Amber, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("Fotoğraf kaydediliyor…", color = C.Muted, fontSize = 13.sp)
            }
        }
        if (photos.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(photos, key = { it.id }) { p ->
                    PhotoThumb(p, onClick = { viewing = p }, onLongClick = { deleting = p })
                }
            }
            Text("Büyütmek için dokunun, silmek için basılı tutun.", color = C.Muted, fontSize = 12.sp)
        }
    }

    viewing?.let { p ->
        PhotoViewer(p, onDismiss = { viewing = null }, onDelete = {
            viewing = null
            deleting = p
        })
    }
    deleting?.let { p ->
        ConfirmDialog(
            "Fotoğraf silinsin mi?",
            "${PhotoKind.label(p.kind)} · ${TrFormat.dateTime(p.createdAt)}\nFotoğraf bu seferden silinir. " +
                "Galerideki kopyası (Resimler/AtasoySefer) silinmez.",
            "Sil",
            onConfirm = {
                scope.launch {
                    try {
                        store.delete(p)
                        ctx.toast("Fotoğraf silindi.")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        AppLog.w("Photos", "Silinemedi", e)
                        ctx.toast("Silinemedi: ${e.message ?: e.javaClass.simpleName}")
                    }
                }
            },
            onDismiss = { deleting = null },
            destructive = true,
        )
    }
}

@Composable
private fun KindChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(999.dp)
    Box(
        Modifier
            .clip(shape)
            .background(if (selected) C.AmberBg else C.Surface2)
            .border(1.dp, if (selected) C.Amber else C.Border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(text, color = if (selected) C.Amber else C.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoThumb(p: TripPhoto, onClick: () -> Unit, onLongClick: () -> Unit) {
    val store = LocalContext.current.container.photoStore
    val px = with(LocalDensity.current) { 88.dp.roundToPx() }
    val bmp by produceState<ImageBitmap?>(null, p.id, p.path) {
        value = withContext(Dispatchers.IO) { store.thumbnail(p, px) }?.asImageBitmap()
    }
    Box(
        Modifier
            .size(88.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(C.Surface2)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center,
    ) {
        val b = bmp
        if (b != null) {
            Image(b, contentDescription = PhotoKind.label(p.kind), contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(Icons.Filled.Image, null, tint = C.Muted)
        }
        Text(
            PhotoKind.label(p.kind),
            color = C.Text,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .background(C.Bg.copy(alpha = 0.7f), RoundedCornerShape(topEnd = 8.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/** Tam ekran goruntuleyici: iki parmakla yakinlastirma/kaydirma, kapat, sil. */
@Composable
private fun PhotoViewer(p: TripPhoto, onDismiss: () -> Unit, onDelete: () -> Unit) {
    val store = LocalContext.current.container.photoStore
    val cfg = LocalConfiguration.current
    val maxPx = with(LocalDensity.current) { maxOf(cfg.screenWidthDp, cfg.screenHeightDp).dp.roundToPx() }.coerceIn(800, 2000)
    val state by produceState<Pair<Boolean, ImageBitmap?>>(false to null, p.id) {
        value = true to withContext(Dispatchers.IO) { store.full(p, maxPx) }?.asImageBitmap()
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            val (loaded, img) = state
            when {
                img != null -> Image(
                    img,
                    contentDescription = PhotoKind.label(p.kind),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(p.id) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                scale = (scale * zoom).coerceIn(1f, 5f)
                                offset = if (scale == 1f) Offset.Zero else offset + pan
                            }
                        }
                        .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
                )
                loaded -> Text("Fotoğraf dosyası bulunamadı.", color = C.Muted, modifier = Modifier.align(Alignment.Center))
                else -> CircularProgressIndicator(color = C.Amber, modifier = Modifier.align(Alignment.Center))
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(PhotoKind.label(p.kind), color = C.Text, fontWeight = FontWeight.Bold)
                    Text(TrFormat.dateTime(p.createdAt), color = C.Muted, fontSize = 12.sp)
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Kapat", tint = C.Text) }
            }
            TextButton(
                onClick = onDelete,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(24.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(12.dp)),
            ) {
                Icon(Icons.Filled.Delete, null, tint = C.Red)
                Text("  Sil", color = C.Red, fontWeight = FontWeight.Bold)
            }
        }
    }
}
