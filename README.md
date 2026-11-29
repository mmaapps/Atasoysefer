# Atasoy Sefer

Konteyner tır şoförü **Muhammet Atasoy** için sefer takip uygulaması (Android).
İstanbul (Marport, Kumport, Mardaş, Haydarpaşa) ve Tekirdağ (Asyaport, Ceyport, Martaş) limanlarına yapılan
seferleri tek dokunuşla kaydeder, ücreti otomatik hesaplar, alınan ödemeleri tutar ve PDF rapor üretir.

- Paket adı: `com.atasoy.sefer` · Uygulama adı: **Atasoy Sefer**
- Android 8.0+ (minSdk 26), hedef Android 15 (targetSdk 35)
- Hedef telefonlar: Samsung (Android 14) ve Tecno Camon Spark Slim 5G (Android 16)

## Ne yapar?

| Özellik | Açıklama |
|---|---|
| Liman butonları | Ana sayfada İstanbul / Tekirdağ grupları. Dokununca sefer başlar (çıkış saati + konum). "Diğer yer" ile ad + açıklama girilir. |
| Öğrenen limanlar | Limanların hazır koordinatı yoktur. İlk seferde **VARDIM**'a basınca o konum liman merkezi olur. Sonraki seferlerde 600 m (ayarlanabilir) içine girince **otomatik "Varıldı"** + sesli bildirim. Her varış merkezi iyileştirir (son 20 örneğin doğruluk ağırlıklı ortalaması). |
| Sefer akışı | YOLDA → LİMANDA (varış) → DÖNÜŞTE ("Limandan çıktım, dönüş": bekleme süresi) → TAMAMLANDI ("Seferi bitir"). Gidiş + dönüş = 1 sefer. Konteyner no ve not eklenebilir. km GPS'ten hesaplanır. |
| Ücret | Varsayılan: dönemdeki 1. ve 2. sefer 510 TL, 3. ve sonrası 1.020 TL. Dönem: Günlük (varsayılan) / Haftalık / Yıllık. Gün başlangıç saati (varsayılan 04:00) gece seferlerini aynı iş gününe sayar. Tarife geçmişi tutulur; eski seferler eski fiyatını korur. Sefer silinince sıra yeniden hesaplanır. Para kuruş (Long) olarak saklanır. |
| Kazanç ve ödemeler | Gün / Hafta / Ay. Devreden alacak + bu dönem eklenen − alınan ödemeler = **kalan alacak**. "Ödeme aldım" ile tarih + tutar + not. Haftalık çubuk grafik, limanlara göre sefer sayısı. |
| Arka plan | Ön plan servisi (konum), kalıcı bildirim (VARDIM / Limandan çıktım / Seferi bitir butonlarıyla), START_STICKY, telefon açılınca / uygulama güncellenince devam, 15 dk'lık WorkManager bekçisi, her GPS noktası anında veritabanına yazılır. İzin ekranında Samsung ve Tecno/HiOS için adım adım rehber. |
| Harita | osmdroid + OpenStreetMap karoları (bir kez görülen bölge önbellekten internetsiz de görünür). Aktif sefer ve sefer detayında rota + işaretçiler. **Takip ve otomatik varış tamamen GPS ile çalışır, internet gerekmez.** |
| PDF | Haftalık sefer raporu (yalnızca gidilen limanlar, devreden/eklenen/alınan/kalan, imza satırları), güzergah PDF'i (her sefer bir sayfa, rota GPS'ten çizilir), aylık özet ve kazanç. `Belgeler/AtasoySefer/Raporlar` klasörüne kaydedilir, WhatsApp ile paylaşılır veya yazdırılır. |
| Yedek | Her gün otomatik + her sefer bitince yedek: `Belgeler/AtasoySefer/yedekler/AtasoySefer_yedek_*.zip` (uygulama silinse bile kalır). Ayarlar › "Yedekten geri yükle" ile geri alınır. "Yedeği paylaş" ile WhatsApp'tan gönderilebilir. |
| Otomatik güncelleme | Uygulama açılışta ve her gün GitHub Releases'ı kontrol eder, yeni sürüm varsa bildirim + "Yeni sürüm var" bandı gösterir, APK'yi indirip kurulumu açar. |

## Kurulum

1. GitHub'da **Releases** sayfasından en son `AtasoySefer-1.0.X.apk` dosyasını telefona indirin
   (imza anahtarı eklenene kadar: **Actions** › son başarılı çalışma › *Artifacts* › `AtasoySefer-test-…` = test sürümü).
2. APK'yi açın; "Bilinmeyen uygulamaları yükle" izni istenirse verin.
3. İlk açılışta izin ekranındaki 5 adımı tamamlayın (bildirim, hassas konum, **"Her zaman izin ver"**, pil kısıtlaması, telefona özel ayarlar).
4. Ayarlar'dan plaka bilgisini girin.

> Test sürümü (`debug`) ayrı bir uygulama olarak kurulur (`com.atasoy.sefer.debug`, adı "Atasoy Sefer Test") ve
> otomatik güncelleme yapmaz. Gerçek kullanım için imzalı sürümü kurun. Test sürümündeki veriyi taşımak için:
> Test sürümü › Ayarlar › Yedeği paylaş / Şimdi yedekle → İmzalı sürüm › Ayarlar › Yedekten geri yükle.

## Otomatik güncelleme nasıl çalışır?

- Her `main` push'unda GitHub Actions çalışır. İmza anahtarı (secrets) tanımlıysa imzalı APK derlenir ve
  `v1.0.<çalışma numarası>` etiketiyle GitHub Release oluşturulur (ör. `v1.0.27`, dosya `AtasoySefer-1.0.27.apk`).
- `versionCode` = GitHub çalışma numarası. Uygulama `https://api.github.com/repos/mmaapps/atasoysefer/releases/latest`
  adresini okur; etiketteki sayı kendi `versionCode`'undan büyükse güncelleme önerir.
- APK uygulama önbelleğine indirilir ve Android kurulum ekranı açılır. Aynı anahtarla imzalandığı için
  **veriler silinmez**.
- Ayarlar › "Sürüm ve güncelleme" bölümünde mevcut sürüm ve "Güncellemeleri denetle" butonu vardır.

## İmza anahtarı (zorunlu, bir kere)

Otomatik güncellemenin çalışması için tüm sürümler **aynı anahtarla** imzalanmalıdır. Bir kez oluşturun:

```bash
keytool -genkeypair -v -keystore atasoy-sefer.jks -alias atasoysefer \
  -keyalg RSA -keysize 4096 -validity 36500
base64 -w0 atasoy-sefer.jks > keystore.b64
```

GitHub → depo **Settings → Secrets and variables → Actions → New repository secret** ile 4 secret ekleyin:

| Secret | Değer |
|---|---|
| `KEYSTORE_BASE64` | `keystore.b64` dosyasının içeriği |
| `KEYSTORE_PASSWORD` | keystore şifresi |
| `KEY_ALIAS` | `atasoysefer` |
| `KEY_PASSWORD` | anahtar şifresi (genelde keystore şifresiyle aynı) |

Bundan sonra her push imzalı bir Release oluşturur ve uygulama kendini bu Release'lerden günceller.
**Anahtarı asla değiştirmeyin ve kaybetmeyin** (`atasoy-sefer.jks` + şifreyi güvenli bir yerde, ör. bilgisayarda
ve bir USB bellekte saklayın). Anahtar değişirse yeni sürüm eskisinin üzerine kurulamaz; uygulamayı silip
yeniden kurmak gerekir (veri ancak yedekten geri yüklenebilir).

## Yedek dosya biçimi

`AtasoySefer_yedek_YYYY-MM-DD_HHmm.zip` içinde:
- `manifest.json` — biçim sürümü, uygulama sürümü, sefer/nokta sayısı
- `data.json` — ayarlar, limanlar, liman örnekleri, tarifeler, seferler, olaylar, ödemeler
- `location_points.jsonl` — her satır bir GPS noktası (JSON)

Son 30 otomatik yedek tutulur; "geri_yukleme_oncesi" yedekleri silinmez.

## Proje yapısı

```
app/src/main/java/com/atasoy/sefer/
├── AtasoySeferApp.kt      AppContainer (elle DI), çökme logu, kurtarma
├── MainActivity.kt        Compose host, güncelleme kontrolü
├── core/                  Para (kuruş) ve Türkçe tarih biçimleri, Prefs, AppLog
├── domain/                Saf Kotlin: ücret hesabı, dönem anahtarı, öğrenen liman, varış/çıkış algılama, nokta filtresi
├── data/                  Room entity/DAO, seed, repository'ler (TripRepository = tek durum makinesi)
├── location/              Fused + LocationManager yedeği, anlık konum
├── service/               TrackingService (FGS), bildirimler, Boot/Watchdog/Action receiver, WorkManager
├── backup/                ZIP/JSON yedek, MediaStore, geri yükleme, günlük worker
├── update/                GitHub Releases güncelleyici
├── report/                PdfDocument ile haftalık / güzergah / aylık PDF, paylaş/yazdır
├── map/                   osmdroid Compose sarmalayıcı
└── ui/                    Tema, bileşenler, navigasyon, ekranlar
```

Ayrıntılı teknik tasarım (veri modeli, algoritmalar): ayrı `TEKNIK_TASARIM.md` belgesi.

## Sonraki adımlar

Başka bir yapay zekâ / geliştirici buradan devam edebilir:

1. **Gömülü offline harita:** `osmdroid-mapsforge` + Marmara `.map` dosyası (bbox 40.50,26.90 – 41.65,29.95),
   ayrı bir workflow ile üretip Release asset olarak saklayıp derlemede `assets/maps/`'e indirmek
   (`map/OsmMap.kt` içinde TODO). Şu an karolar internetten gelir ve önbelleğe alınır.
2. **Ana ekran widget'ı** (Glance) ve **hızlı ayar kutucuğu** (TileService): liman butonları / VARDIM / Seferi bitir.
3. **Fotoğraf:** CameraX ile konteyner ve irsaliye fotoğrafı, `Belgeler/AtasoySefer/fotograflar` aynası.
4. **Masraflar:** yakıt, otoyol, köprü, yemek; kazanç ekranında net hesap ve PDF'te döküm.
5. Varış sonrası **"Yanlış, geri al"** (son 10 dk içindeki geçişi geri alma) ve saatlerin elle düzeltilmesi.
6. Bir limana **birden fazla kapı** (en çok 3 küme) ve haritada merkez sürükleyerek düzeltme.
7. Garaj / başlangıç noktası öğrenme ve dönüşte otomatik "Seferi bitir".
8. Hareket moduna göre konum sıklığı (pil tasarrufu), GPS kapandı uyarısı, Sağlık ekranı (son nokta, kesinti sayısı).
9. Ayrı tarife geçmişi ekranı (tarihli tarife listesi), haftalık rapor için ücret gizleme seçeneği.
10. PDF önizleme (PdfRenderer), Room migration testleri, Robolectric ile yedek → geri yükleme testi.
11. Metinlerin `strings.xml`'e taşınması.
