# Devam notları (Claude → Codex devir)

Kural: her adım bitince bu dosyada kutuyu işaretle, kısa not yaz (hangi dosya, ne yapıldı, ne kaldı), commit + push et.
Eski veriler ASLA silinmez: Room şeması değişirse Migration yaz, fallbackToDestructiveMigration yasak; yedek biçimi geri uyumlu kalır.
Yayın: dal CI'da yeşil → `main`'e fast-forward → tek push → Release → telefondaki uygulama "güncelle" ile alır (versionCode = run numarası, açıklamadaki `versionCode:` satırına dokunma).

## Sürüm 1.1.0 planı

### 1. PDF güzergah haritası (dal: pdf-harita-altligi)
- [x] domain/: Web Mercator matematiği + zoom seçimi + birim testleri
  - Not: `domain/WebMercator.kt` (`WebMercator` lat/lng ↔ dünya pikseli/karo, `Viewport`, `fit()` zoom seçimi + ≤ maxTiles
    için zoom düşürme; `TrackThinner.keepIndices` nokta seyreltme). Testler: `app/src/test/.../WebMercatorTest.kt` (9 test).
- [ ] report/MapTiles.kt: osmdroid önbelleği → yoksa MAPNIK indir (User-Agent), ≤30 karo, hata olursa düz çizime dön + not
- [ ] drawRoute: harita altlığı, beyaz kenarlı kalın çizgi, yön okları, Ç/L/B işaretleri, ölçek, kuzey, "© OpenStreetMap katkıcıları"
- [ ] Daha büyük harita kutusu
- [ ] Haftalık PDF'e ilk sayfa "Haftalık Güzergah Özeti" (tüm seferler tek haritada, renkli + numaralı açıklama)
- [x] Nokta seyreltme (≥15 m, faz değişimi ve kesinti sınırları korunur)
  - Not: algoritma `TrackThinner` (domain, testli); PDF'te kullanımı drawRoute adımıyla gelir.
- [ ] Eski seferler: PDF zaten kayıtlı GPS noktalarından üretildiği için eski seferler de yeni haritayla çıkar (veri değişikliği yok) — doğrula
- [ ] CI yeşil

### 2. Ana ekran widget'ı (dal: widget-fotograf, 1'in üstüne)
- [ ] AppWidgetProvider + RemoteViews (yeni bağımlılık yok), koyu premium görünüm, 4x2, yeniden boyutlanır
- [ ] Sefer yok: en çok 4 liman butonu + "Diğer" (uygulamayı açar); tık → MainActivity extra ile sefer başlatır (Android 14 FGS kuralı)
- [ ] Sefer var: hedef, durum, geçen süre (Chronometer), VARDIM / Limandan çık / Seferi bitir (bildirim aksiyonlarıyla aynı yol)
- [ ] Durum değişince + uygulama açılışında widget yenilenir

### 3. Konteyner / irsaliye fotoğrafı (dal: widget-fotograf)
- [ ] Room 1→2 Migration: `trip_photos` tablosu (eski veriler korunur)
- [ ] Aktif sefer + sefer detayında "Fotoğraf çek" / "Galeriden ekle", küçük resimler, tam ekran, silme onayı
- [ ] filesDir/photos/<tripId>/ + MediaStore Pictures/AtasoySefer/ aynası, JPEG ≤2000px, EXIF yönü doğru
- [ ] Yedek data.json'a fotoğraf satırları (eski yedekler hâlâ geri yüklenir)

### 4. Yayın
- [ ] version.properties → 1.1.0, README notu
- [ ] main'e fast-forward + push → Release "Atasoy Sefer 1.1.0 (kararlı)" → uygulama içi güncellemede görünür
