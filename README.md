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
| Liman konumu | Yalnızca uygulamadaki veya bildirimdeki **VARDIM** düğmesi varışı onaylar. Güncel GPS ölçümü uygunsa seçilen limanın konumu bu noktayla güncellenir. Limana yaklaşmak yalnızca hatırlatma gösterir. |
| Sefer akışı | YOLDA → LİMANDA (varış) → DÖNÜŞTE ("Limandan çıktım, dönüş": bekleme süresi) → TAMAMLANDI ("Seferi bitir"). Gidiş + dönüş = 1 sefer. Konteyner no ve not eklenebilir. km GPS'ten hesaplanır. |
| Yanlış kayıtları düzeltme | Aktif seferde **"Yanlış varış — geri al"** (LİMANDA → YOLDA; o varıştan öğrenilen liman konumu da geri alınır, alandan çıkana kadar yaklaşma hatırlatması susar), **"Yanlış çıkış — geri al"** (DÖNÜŞTE → LİMANDA), **"Seferi iptal et"** ve **"Seferi sil"**. Seferler listesinde kaydı sola kaydırarak veya basılı tutarak, sefer detayında "Sefer kaydını sil" ile silme. Ödemeler Kazanç ekranından silinir. Limanlar ekranında öğrenilen konum silinir/sıfırlanır, sonradan eklenen liman silinebilir. Hepsi onay ister ("Bu kaydı silmek istiyor musun? Geri alınamaz."); silmeden sonra ücret sırası ve kazanç yeniden hesaplanır. |
| Ücret | Varsayılan: dönemdeki 1. ve 2. sefer 510 TL, 3. ve sonrası 1.020 TL. Dönem: Günlük (varsayılan) / Haftalık / Yıllık. Gün başlangıç saati (varsayılan 04:00) gece seferlerini aynı iş gününe sayar. Tarife geçmişi tutulur; eski seferler eski fiyatını korur. Sefer silinince sıra yeniden hesaplanır. Para kuruş (Long) olarak saklanır. |
| Kazanç ve ödemeler | Gün / Hafta / Ay. Devreden alacak + bu dönem eklenen − alınan ödemeler = **kalan alacak**. "Ödeme aldım" ile tarih + tutar + not. Büyük kazanç kartı, önceki döneme göre karşılaştırma (▲/▼, %), günlük kazanç grafiği (bugün vurgulu), ay içinde haftalara göre grafik, liman dağılımı. |
| Arka plan | Ön plan servisi (konum), kalıcı bildirim (VARDIM / Limandan çıktım / Seferi bitir butonlarıyla), START_STICKY, telefon açılınca / uygulama güncellenince devam, 15 dk'lık WorkManager bekçisi, her GPS noktası anında veritabanına yazılır. İzin ekranında Samsung ve Tecno/HiOS için adım adım rehber. |
| Harita | osmdroid + OpenStreetMap karoları (bir kez görülen bölge önbellekten internetsiz de görünür). Aktif sefer ve sefer detayında rota + işaretçiler. **Takip ve varış konumu kaydı tamamen GPS ile çalışır, internet gerekmez.** |
| PDF | Her sayfada renkli uygulama logosu + "Atasoy Sefer" başlığı, altta "www.atasoyyazilim.com" ve "Sayfa x / n". Haftalık sefer raporu (özet kartları, gün gün gruplu renkli sefer tablosu, liman dağılımı, hesap kartı: devreden/eklenen/alınan/kalan, imza satırları), güzergah PDF'i (haftalıkta ilk sayfa tüm seferlerin tek haritada özeti; sonra her sefer bir sayfa; rota GPS'ten, gerçek OpenStreetMap haritası üzerine çizilir), aylık özet ve kazanç (özet kartları, geçen aya göre karşılaştırma, günlük kazanç grafiği, haftalar, liman dağılımı, hesap kartı, gün gün sefer tablosu). `Belgeler/AtasoySefer/Raporlar` klasörüne kaydedilir, WhatsApp ile paylaşılır veya yazdırılır. |
| Yedek | **Her 30 dakikada** (WorkManager) + sefer bitince / ödeme değişince (1 dk gecikmeli, art arda değişiklikte tek yedek) otomatik yedek. Hep **aynı dosyanın üzerine** yazılır: `Belgeler/AtasoySefer/yedek/AtasoySefer_yedek.zip` (uygulama silinse bile kalır). Yedek sırasında kayıt durmaz (küçük tablolar kısa bir transaction'da, konum noktaları o anki son id'ye kadar sayfa sayfa okunur). Raporlar ve Ayarlar'da "Son yedek: …" göstergesi. Ayarlar › "Yedekten geri yükle" ile geri alınır (geri yüklemeden önce mevcut veri `AtasoySefer_yedek_geri_yukleme_oncesi.zip` dosyasına yazılır). "Yedeği paylaş" ile WhatsApp'tan gönderilebilir. |
| Çökme kaydı | Uygulama çökerse rapor (hata yığını + cihaz/Android/uygulama sürümü + son günlük satırları) `files/crash/` ve `Belgeler/AtasoySefer/hata_kayitlari/` klasörüne yazılır. Bir sonraki açılışta **"Uygulama beklenmedik şekilde kapandı"** diyaloğu: "Hata raporunu paylaş" / "Kapat". Ayarlar › **Hata kayıtları**: görüntüle, paylaş, sil. Servis/arka plan coroutine'lerinde yakalanan hatalar da (uygulamayı çökertmeden) buraya "Yakalanan hata" olarak yazılır. |
| Açılış ekranı | Sistem açılış ekranı (core-splashscreen, koyu zemin + simge) ardından 3 sn'lik animasyonlu ekran (simge, amber yükleme halkası, rota noktaları, "Atasoy Sefer" + "www.atasoyyazilim.com"). Bildirimden açılışta 0,8 sn. Başlatma işleri bu sırada arka planda sürer. |
| Otomatik güncelleme | Uygulama açılışta ve her gün GitHub Releases'ı kontrol eder, yeni sürüm varsa bildirim + "Yeni sürüm var" bandı gösterir, APK'yi indirip kurulumu açar. |

## 1.2.0 notları

- **Haftalık sefer raporu (PDF) yeni tasarım:** marka başlığı (logo + Atasoy Sefer + www.atasoyyazilim.com, sağda rapor
  adı ve tarih aralığı), üstte özet kartları (sefer sayısı, toplam km, haftalık kazanç, **kalan alacak**; ikinci sırada
  toplam yol süresi, limanda bekleme, devreden, alınan), koyu başlık bandlı renkli tablo, seferler gün gün gruplu
  ("Pazartesi 1 Aralık · 2 sefer · … km · … TL"), liman dağılımı çubukları, kart şeklinde hesap bloğu. Çok sayfada tablo
  başlığı ve küçük marka başlığı tekrar edilir; altta "Sayfa x / y". Açık zemin: siyah-beyaz yazıcıda da okunur.
- **Aylık PDF** aynı stilde + geçen aya göre karşılaştırma (sefer / km / kazanç, ▲▼ ve yüzde), günlük kazanç çubuk
  grafiği, haftalara göre dağılım, liman dağılımı, gün gün sefer tablosu.
- **Kazanç ekranı:** büyük kazanç kartı (sefer, km, sefer başı ortalama, vurgulu kalan alacak), önceki gün / hafta / aya
  göre karşılaştırma (yeşil artış, kırmızı düşüş; önceki dönem boşsa "yeni"), Canvas ile çizilen günlük kazanç grafiği
  (bugün amber), Ay modunda haftalara göre grafik, renkli liman dağılımı, düzenli ödeme listesi ve "Ödeme aldım".
  Hesaplar arka planda yapılır (kaydırma akıcı). Yeni grafik kütüphanesi yok.
- Veri/şema değişikliği yok (Room v2 aynı): eski seferler ve ödemeler yeni tasarımda kendiliğinden görünür.
  Kod: `domain/Insights.kt` (testli: `InsightsTest`), `report/PdfStyle.kt`, `report/ReportManager.kt`,
  `ui/screens/EarningsScreen.kt`, `data/EarningsRepository.kt` (`observeView`).

## 1.1.0 notları

- **PDF güzergah haritası:** rota artık gerçek OpenStreetMap altlığı (sokaklar, yer adları, kıyı) üzerine çizilir.
  Karolar önce uygulama içi haritanın önbelleğinden (`files/osmdroid/tiles/cache.db`) okunur, yoksa internetten
  indirilip önbelleğe yazılır (harita başına en çok 30 karo). İnternet yoksa ve önbellekte yoksa eski düz çizim yapılır
  ve haritada "Harita altlığı yüklenemedi (internet yok) — yalnızca GPS izi çizildi" notu çıkar. Çizgi beyaz kenarlı ve
  kalın, yön okları var; ölçek, kuzey oku ve "© OpenStreetMap katkıcıları" atfı haritada. Haftalık güzergah PDF'inin ilk
  sayfası "Haftalık Güzergah Özeti" (tüm seferler tek haritada, renkli + numaralı). Uzun rotalar çizim için seyreltilir
  (≥15 m; faz değişimi ve GPS kesintisi sınırları korunur). Eski seferler de yeni haritayla çıkar (kayıtlı GPS
  noktalarından üretilir, veri/şema değişikliği yok). Kod: `domain/WebMercator.kt` (testli), `report/MapTiles.kt`,
  `report/ReportManager.kt`.
- **Ana ekran widget'ı** (4x2, yeniden boyutlanır): sefer yokken en çok 4 liman butonu (ana sayfa sırası) + "Diğer";
  limana dokununca uygulama açılır ve sefer hemen başlar (Android 14+ kuralı gereği konum servisi uygulama önde iken
  başlatılır). Sefer varken hedef, durum (Yolda / Limanda / Dönüşte), çıkış/varış saati, canlı süre ve bildirimdeki
  düğmelerin aynısı (VARDIM / Limandan çık / Seferi bitir). Kod: `widget/TripWidget.kt`.
- **Konteyner / irsaliye fotoğrafı:** aktif sefer ekranında ve sefer detayında "Fotoğraf çek" / "Galeriden ekle",
  tür (Konteyner / İrsaliye / Diğer), küçük resimler, tam ekran (yakınlaştırma), basılı tutup onaylı silme. Fotoğraflar
  en çok 2000 px JPEG olarak uygulamaya (`files/photos/<sefer>/`) kaydedilir ve galeriye
  `Resimler/AtasoySefer/<tarih>_<liman>/` klasörüne kopyalanır (uygulamadan silinen fotoğrafın galeri kopyası kalır).
  Seferler listesinde "📷 N". Veritabanı 1→2 Migration ile güncellenir (eski veriler korunur). Yedekte fotoğraf
  satırları tutulur (dosyalar zip'e girmez); eski yedekler aynen geri yüklenir. Kod: `photo/PhotoStore.kt`,
  `ui/screens/TripPhotos.kt`.

## Kurulum

1. GitHub'da **Releases** sayfasından en son `AtasoySefer-1.0.0.apk` dosyasını telefona indirin
   (imza anahtarı eklenene kadar: **Actions** › son başarılı çalışma › *Artifacts* › `AtasoySefer-test-…` = test sürümü).
2. APK'yi açın; "Bilinmeyen uygulamaları yükle" izni istenirse verin.
3. İlk açılışta izin ekranındaki 5 adımı tamamlayın (bildirim, hassas konum, **"Her zaman izin ver"**, pil kısıtlaması, telefona özel ayarlar).
4. Ayarlar'dan plaka bilgisini girin.

> Test sürümü (`debug`) ayrı bir uygulama olarak kurulur (`com.atasoy.sefer.debug`, adı "Atasoy Sefer Test") ve
> otomatik güncelleme yapmaz. Gerçek kullanım için imzalı sürümü kurun. Test sürümündeki veriyi taşımak için:
> Test sürümü › Ayarlar › Yedeği paylaş / Şimdi yedekle → İmzalı sürüm › Ayarlar › Yedekten geri yükle.

## Sürümleme ve otomatik güncelleme

- **Sürüm adı** kök dizindeki `version.properties` dosyasından okunur (`VERSION_NAME=1.0.0`). Yeni bir kararlı sürüm
  için yalnızca bu satırı değiştirin (ör. `1.1.0`).
- **versionCode** = GitHub Actions çalışma numarası (`GITHUB_RUN_NUMBER`), her derlemede artar. Güncelleme
  karşılaştırması **yalnızca versionCode** ile yapılır.
- **CI:** her dalda (push) `assembleDebug` + `testDebugUnitTest` + imzasız `assembleRelease` (derleme kontrolü).
  **Yalnızca `main`** dalında ve imza secret'ları varsa imzalı APK + GitHub Release oluşturulur:
  - Etiket `v<VERSION_NAME>` (ör. `v1.0.0`); bu etiket zaten varsa `v<VERSION_NAME>-b<çalışma no>` (ör. `v1.0.0-b9`).
  - Başlık `Atasoy Sefer 1.0.0 (kararlı)`, dosya `AtasoySefer-1.0.0.apk`.
  - Release açıklamasında makinece okunur satırlar: `versionName: 1.0.0` ve **`versionCode: <N>`**.
- Uygulama `https://api.github.com/repos/mmaapps/atasoysefer/releases/latest` adresini okur; açıklamadaki
  `versionCode:` satırını (yoksa eski uyumluluk için etiketin sonundaki sayıyı) kendi `versionCode`'u ile karşılaştırır.
- APK uygulama önbelleğine indirilir ve Android kurulum ekranı açılır. Aynı anahtarla imzalandığı için
  **veriler silinmez**.
- Ayarlar › "Sürüm ve güncelleme" bölümünde sürüm adı ve kodu ile "Güncellemeleri denetle" butonu vardır.
- **1.0.3'ten geçiş:** telefondaki 1.0.3'ün eski güncelleyicisi etiketin son sayısına baktığı için `v1.0.0`'ı yeni
  görmez. 1.0.0'ı **bir kez elle** kurun (Releases › `AtasoySefer-1.0.0.apk`); imza aynı ve versionCode daha büyük
  olduğu için üzerine kurulur, veriler korunur. Sonraki sürümler otomatik bulunur.
- Geliştirme akışı: değişiklikleri bir dalda yapın (CI yeşil olana kadar), sonra `main`'e fast-forward birleştirip
  **bir kez** push edin → tek bir kararlı Release oluşur.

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
- `data.json` — ayarlar, limanlar, liman örnekleri, tarifeler, seferler, olaylar, ödemeler, fotoğraf satırları
  (`photos`, 1.1.0+; isteğe bağlı — fotoğraf dosyaları zip'e girmez)
- `location_points.jsonl` — her satır bir GPS noktası (JSON)

Otomatik yedek tek dosyadır (`Belgeler/AtasoySefer/yedek/AtasoySefer_yedek.zip`) ve her seferinde yerinde güncellenir
(MediaStore'da ad + klasörle bulunur, `"wt"` ile açılır; yoksa oluşturulur). 1.0.3 ve öncesinin `yedekler/` klasöründeki
eski tarihli dosyalara dokunulmaz (elle silinebilir). Uygulama silinip yeniden kurulursa eski dosya yeni kuruluma ait
olmadığından MediaStore yeni bir dosya ("… (1).zip") oluşturabilir; geri yükleme için dosya seçici kullanılır.

## Proje yapısı

```
app/src/main/java/com/atasoy/sefer/
├── AtasoySeferApp.kt      AppContainer (elle DI), AppVisibility (ön plan takibi), kurtarma
├── MainActivity.kt        Açılış ekranı (splash) + Compose host, güncelleme kontrolü
├── core/                  Para (kuruş) ve Türkçe tarih biçimleri, Prefs, AppLog, CrashLog (çökme kaydı)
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

## Kararlılık notları (1.0.0)

- Konum servisi (`service/TrackingService.kt`): konum izni yoksa servis başlatılmaz, sefer yalnızca saatlerle kaydedilir
  ve "Konum izni gerekli" bildirimi gösterilir. Android 14+'da uygulama arka plandayken "Her zaman" izni yoksa servis
  başlatılmaz ("Sefer kaydı durdu — dokunun" bildirimi). `startForeground(location)` yine de reddedilirse servis
  `shortService` türüyle sözleşmeyi yerine getirip hemen durur (aksi halde Android uygulamayı çökertir).
- Servis ve uygulama coroutine kapsamlarında `CoroutineExceptionHandler` var (`CrashLog.handler`).
- Harita (`map/OsmMap.kt`): MapView `AndroidView` factory'de oluşturulur, `onRelease`'de bir kez `onDetach`
  edilir; veri değişmedikçe katmanlar yeniden kurulmaz.
- Gerçek cihazdan çökme raporu gelirse: Ayarlar › Hata kayıtları › Paylaş; rapordaki yığına göre düzeltin.

## Sonraki adımlar

Başka bir yapay zekâ / geliştirici buradan devam edebilir:

1. **Gömülü offline harita:** `osmdroid-mapsforge` + Marmara `.map` dosyası (bbox 40.50,26.90 – 41.65,29.95),
   ayrı bir workflow ile üretip Release asset olarak saklayıp derlemede `assets/maps/`'e indirmek
   (`map/OsmMap.kt` içinde TODO). Şu an karolar internetten gelir ve önbelleğe alınır.
2. **Hızlı ayar kutucuğu** (TileService): VARDIM / Seferi bitir. (Ana ekran widget'ı 1.1.0'da eklendi.)
3. **Fotoğraf:** fotoğrafları PDF rapora ekleme; isteğe bağlı olarak fotoğraf dosyalarını da yedeğe katma.
4. **Masraflar:** yakıt, otoyol, köprü, yemek; kazanç ekranında net hesap ve PDF'te döküm.
5. Saatlerin elle düzeltilmesi (varış / çıkış saatini düzenleme) ve otomatik varış bildirimine "Yanlış, geri al" aksiyonu.
6. Bir limana **birden fazla kapı** (en çok 3 küme) ve haritada merkez sürükleyerek düzeltme.
7. Garaj / başlangıç noktası öğrenme ve dönüşte otomatik "Seferi bitir".
8. Hareket moduna göre konum sıklığı (pil tasarrufu), GPS kapandı uyarısı, Sağlık ekranı (son nokta, kesinti sayısı).
9. Ayrı tarife geçmişi ekranı (tarihli tarife listesi), haftalık rapor için ücret gizleme seçeneği.
10. PDF önizleme (PdfRenderer), Room migration testleri, Robolectric ile yedek → geri yükleme testi.
11. Metinlerin `strings.xml`'e taşınması.
