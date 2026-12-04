# Devam notları (Claude → Codex devir)

Kural: her adım bitince bu dosyada kutuyu işaretle, kısa not yaz (hangi dosya, ne yapıldı, ne kaldı), commit + push et.
Eski veriler ASLA silinmez: Room şeması değişirse Migration yaz, fallbackToDestructiveMigration yasak; yedek biçimi geri uyumlu kalır.
Yayın: dal CI'da yeşil → `main`'e fast-forward → tek push → Release → telefondaki uygulama "güncelle" ile alır (versionCode = run numarası, açıklamadaki `versionCode:` satırına dokunma).

## Sürüm 1.1.0 planı

### 1. PDF güzergah haritası (dal: pdf-harita-altligi)
- [x] domain/: Web Mercator matematiği + zoom seçimi + birim testleri
  - Not: `domain/WebMercator.kt` (`WebMercator` lat/lng ↔ dünya pikseli/karo, `Viewport`, `fit()` zoom seçimi + ≤ maxTiles
    için zoom düşürme; `TrackThinner.keepIndices` nokta seyreltme). Testler: `app/src/test/.../WebMercatorTest.kt` (9 test).
- [x] report/MapTiles.kt: osmdroid önbelleği → yoksa MAPNIK indir (User-Agent), ≤30 karo, hata olursa düz çizime dön + not
  - Not: `MapTiles` (rapor başına bir oturum; önbellek `SqlTileWriter.getTileCursor`, indirme HttpURLConnection 5/8 sn,
    indirilen karo `saveFile` ile önbelleğe; 2 ardışık hata/UnknownHost → o rapor için çevrimdışı; 45 sn indirme bütçesi).
    `MapFrame`: kutu + Viewport, altlık, ölçek, kuzey, atıf, not, kutu dışına taşmayan etiket. İlk (sayfa sayma)
    geçişinde karo çekilmez (`PdfKit.isDryRun`).
- [x] drawRoute: harita altlığı, beyaz kenarlı kalın çizgi, yön okları, Ç/L/B işaretleri, ölçek, kuzey, "© OpenStreetMap katkıcıları"
  - Not: `ReportManager.drawRoute/drawTrack/segments`; renkler `COLOR_*` sabitleri.
- [x] Daha büyük harita kutusu
  - Not: `ROUTE_MAP_H = 480` pt (A4 595x842); ayrıntılar iki sütun (`gridRows`) → aynı sayfaya sığar.
- [x] Haftalık PDF'e ilk sayfa "Haftalık Güzergah Özeti" (tüm seferler tek haritada, renkli + numaralı açıklama)
  - Not: `ReportManager.drawWeekOverview` (`route(weekStart)` içinde; `routeSingle` özetsiz).
- [x] Nokta seyreltme (≥15 m, faz değişimi ve kesinti sınırları korunur)
  - Not: `TrackThinner` (domain, testli); `segments()` içinde 15 m (özet sayfasında 30 m).
- [x] Eski seferler: PDF zaten kayıtlı GPS noktalarından üretildiği için eski seferler de yeni haritayla çıkar (veri değişikliği yok) — doğrula
  - Not: doğrulandı — `route()/routeSingle()` noktaları `locationDao().getValid(tripId)` ile okur; şema/yedek değişmedi.
- [x] CI yeşil
  - Not: run 47271325631 (debug + testler + imzasız release) yeşil. Cihazda PDF görsel kontrolü henüz yapılmadı
    (karo çözünürlüğü/PDF boyutu gerçek telefonda denenmeli). Sıradaki iş: 2. widget (dal `widget-fotograf`, bu dalın üstüne).

### 2. Ana ekran widget'ı (dal: widget-fotograf, 1'in üstüne)
- [x] AppWidgetProvider + RemoteViews (yeni bağımlılık yok), koyu premium görünüm, 4x2, yeniden boyutlanır
  - Not: `widget/TripWidget.kt` (`TripWidget` çizim + `TripWidgetProvider`), `widget/WidgetPorts.kt` (saf, testli:
    `WidgetPortsTest`). Kaynaklar: `res/layout/widget_trip.xml` (iki kap: `widget_idle` / `widget_active`),
    `res/layout/widget_trip_preview.xml` (Android 12+ önizleme), `res/xml/trip_widget_info.xml` (250x110 dp = 4x2,
    `targetCell 4x2`, `resizeMode horizontal|vertical`, açıklama "Atasoy Sefer — hızlı sefer"), `res/values/widget.xml`
    (metinler + `WidgetPortButton/WidgetActionButton` stilleri), `res/drawable/widget_*.xml` (zemin, buton, hap).
    Manifest'te `.widget.TripWidgetProvider` alıcısı. DİKKAT: RemoteViews düzeninde düz `<View>` kullanmayın (eski
    sürümlerde desteklenmez); arka plan değişimi `setInt(id, "setBackgroundResource", ...)` ile.
- [x] Sefer yok: en çok 4 liman butonu + "Diğer" (uygulamayı açar); tık → MainActivity extra ile sefer başlatır (Android 14 FGS kuralı)
  - Not: Limanlar `WidgetPorts.pick` (ana sayfa sırası: gizli hariç, İstanbul → Tekirdağ → Diğer, grup içinde sira/id).
    Liman butonu = `PendingIntent.getActivity(MainActivity, action TripWidget.ACTION_START, extra
    "widget_start_port_id", istek kodu 300+sıra)`. `MainActivity.takeWidgetStart` extra'yı alıp intent'ten SİLER
    (onCreate'te yalnızca `savedInstanceState == null` ve "son uygulamalar"dan değilse; onNewIntent'te de);
    `handleWidgetStart` onResume'da (Activity görünür → `AppVisibility.isForeground` → Android 14+'da konum FGS izinli)
    `trips.startTrip(portId, fix)` çağırır = ana sayfa butonuyla aynı yol (hooks → `ServiceStarter.start`). Sonra aktif
    sefer ekranı açılır; konum izni yoksa sefer yine saatlerle başlar ve izin ekranı açılır. Aktif sefer varken
    `TripException` → tost + aktif sefer ekranı. "Diğer" ve boş alan uygulamayı açar (`Notif.openAppIntent`, istek 320/321).
- [x] Sefer var: hedef, durum, geçen süre (Chronometer), VARDIM / Limandan çık / Seferi bitir (bildirim aksiyonlarıyla aynı yol)
  - Not: `TripWidget.buildActive`: durum hapı (YOLDA amber / LİMANDA mavi / DÖNÜŞTE yeşil), hedef, "Çıkış hh:mm · Varış
    hh:mm", `Chronometer` (base = `elapsedRealtime() - (now - baslangicZamani)`, cihaz yeniden başlayınca widget yeniden
    çizilir). Aksiyonlar bildirimle BİREBİR aynı PendingIntent'ler: `Notif.action(ctx, ACTION_*, Notif.REQ_*)`
    (`Notif.action` artık public, istek kodları `REQ_ARRIVE/LEAVE/FINISH` = 11/12/13) → `NotificationActionReceiver`.
    YOLDA: VARDIM; LİMANDA: Limandan çık + Seferi bitir; DÖNÜŞTE: Seferi bitir. Widget'a dokunma → aktif sefer ekranı.
- [x] Durum değişince + uygulama açılışında widget yenilenir
  - Not: `TripWidget.observe(container)` (`AtasoySeferApp.onCreate`): `combine(trips.active, ports.ports)` →
    `distinctUntilChangedBy(renderKey)` (sefer id/durum/hedef/saatler + görünen 4 liman). İlk emisyon = açılışta yenileme;
    her `TripRepository` değişikliği (başlat/VARDIM/çıkış/bitir/geri al/iptal/sil, bildirimden veya uygulamadan) ve
    geri yükleme Room Flow ile yakalanır; GPS noktaları (km) anahtarı değiştirmediği için widget'ı yormaz. Widget yoksa
    çizim yapılmaz. Sistem `onUpdate`/boyut değişimi → `TripWidget.refresh` (goAsync + `CrashLog.handler`).
    Telefon açılışında BootReceiver süreci başlatır → Application.onCreate → widget yenilenir.
    Cihazda denenmesi gerekenler: Samsung One UI / HiOS başlatıcısında görünüm ve yeniden boyutlama.

### 3. Konteyner / irsaliye fotoğrafı (dal: widget-fotograf)
- [x] Room 1→2 Migration: `trip_photos` tablosu (eski veriler korunur)
  - Not: `data/Entities.kt` → `TripPhoto` (id, tripId [index], path, mediaStoreUri?, createdAt, kind TEXT varsayılan
    'KONTEYNER'; değerler `PhotoKind` KONTEYNER/IRSALIYE/DIGER). `AppDatabase` version = 2, `MIGRATION_1_2`
    (`addMigrations`), SQL `data/DbSchema.kt`'de. `MigrationSqlTest` CI'da KSP'nin ürettiği
    `app/schemas/com.atasoy.sefer.data.AppDatabase/2.json` ile SQL'i birebir karşılaştırır (şema dosyaları repoda
    değil, derlemede üretilir). `PhotoDao` + `data/PhotoRepository.kt` (`forTrip` Flow, `counts`, add/get/delete),
    `AppContainer.photos`. Sonraki şema değişikliği: version 3 + `MIGRATION_2_3` + `DbSchema`'ya SQL + test.
- [x] Aktif sefer + sefer detayında "Fotoğraf çek" / "Galeriden ekle", küçük resimler, tam ekran, silme onayı
  - Not: `ui/screens/TripPhotos.kt` → `TripPhotosSection(tripId)` (ActiveTripScreen'de konteyner/not satırının altında,
    TripDetailScreen'de bilgi kartının altında). Tür çipi Konteyner/İrsaliye/Diğer (rememberSaveable). "Fotoğraf çek" =
    `ActivityResultContracts.TakePicture` + `PhotoStore.newCameraFile/uriFor` (hedef yol rememberSaveable: kamera
    açıkken süreç ölse de sonuç işlenir; dosya doluysa kabul edilir). "Galeriden ekle" = `PickMultipleVisualMedia(10)`
    (yalnız resim). İçe aktarma `appScope`'ta (ekrandan çıkılsa da biter), sonuç Türkçe tost. Android 8–9'da önce
    depolama izni istenir (verilmezse yalnızca galeri aynası atlanır). Küçük resim 88 dp, `produceState` + IO;
    dokun → tam ekran `Dialog` (iki parmak yakınlaştırma), basılı tut / "Sil" → `ConfirmDialog`. Seferler listesinde
    `📷 N` (`PhotoRepository.counts`). Cihazda denenmeli: Samsung/Tecno kamera dönüşü, galeri seçici.
- [x] filesDir/photos/<tripId>/ + MediaStore Pictures/AtasoySefer/ aynası, JPEG ≤2000px, EXIF yönü doğru
  - Not: `photo/PhotoStore.kt` (`AppContainer.photoStore`). `import(tripId, uri, kind)`: önce sınırlar okunur,
    `inSampleSize` ile örneklenip uzun kenar ≤2000 px'e indirilir, EXIF yönü (platform `android.media.ExifInterface`)
    piksellere uygulanır, JPEG %85 → `filesDir/photos/<tripId>/<yyyyMMdd_HHmmss>_<tür>_<ms>.jpg`. `TripPhoto.path`
    filesDir'e GÖRE göreli ("photos/12/…"); `PhotoStore.file()` mutlak yolu da çözer. Ayna: API 29+ MediaStore
    `Resimler/AtasoySefer/<yyyy-MM-dd>_<liman>/` (RELATIVE_PATH + IS_PENDING, hata olursa kayıt silinir); API 26–28
    yalnızca `WRITE_EXTERNAL_STORAGE` (manifest `maxSdkVersion=28`) verilmişse, yoksa ayna atlanır. Ayna hatası
    fotoğrafı engellemez (AppLog). Silme: uygulama kopyası + satır; galerideki ayna BİLEREK silinmez.
    Kamera geçici dosyası `cache/camera/` (`file_paths.xml` → `camera`, FileProvider `${applicationId}.fileprovider`).
    Küçük resim `thumbnail()` (LruCache ~16 MB) ve `full()` örneklemeli çözer, OOM yakalanır. CAMERA izni bilerek
    YOK (ACTION_IMAGE_CAPTURE için gerekmez; manifest'e eklenirse izin istemek zorunlu olur).
- [x] Yedek data.json'a fotoğraf satırları (eski yedekler hâlâ geri yüklenir)
  - Not: `BackupData.photos: List<TripPhoto>? = null` (yalnızca satırlar; JPEG dosyaları zip'e GİRMEZ). `FORMAT` 1
    kaldı (eski uygulamalar `ignoreUnknownKeys` ile alanı yok sayar). Geri yükleme (`restoreLocked` + `mergePhotos`):
    önce mevcut seferlerin (id → olusturma) ve fotoğrafların kopyası alınır, `trip_photos` temizlenir; sonra
    (1) yedekteki satırlardan dosyası bu cihazda duran ve seferi yedekte olanlar, (2) eski/fotoğrafsız yedekte bile
    mevcut satırlardan seferi aynı (aynı id + aynı olusturma) ve dosyası duranlar yeni id ile eklenir. Uygulama silinip
    kurulunca filesDir boşalır → o satırlar atlanır (fotoğraflar Resimler/AtasoySefer'de kalır). Test: `BackupCompatTest`.

### 4. Yayın
- [x] version.properties → 1.1.0, README notu (README › "1.1.0 notları"; widget/fotoğraf bitince oraya eklenmeli)
  - Not: widget + fotoğraf README › "1.1.0 notları"na eklendi; AGENTS.md Room v2 notu güncellendi. `widget-fotograf`
    dalı CI'da yeşil (run 47273218177 ve sonrası). Sıradaki: cihazda dene (widget başlatıcıda, kamera/galeri, yedek
    geri yükleme), sonra main'e fast-forward.
- [x] main'e fast-forward + push → Release "Atasoy Sefer 1.1.0 (kararlı)" → uygulama içi güncellemede görünür
  - Not (Claude): kullanıcı yayın istedi; `widget-fotograf` (harita + widget + fotoğraf, CI yeşil) `main`'e fast-forward
    edildi ve tek push yapıldı → Actions imzalı APK + Release 1.1.0 üretir. Cihaz testi yapılmadı: ilk geri bildirimde
    Ayarlar › Hata kayıtları'na bakın.
  - Cihazda kontrol edilecekler (Codex için): 1.0.x'ten 1.1.0'a güncellemede eski seferler duruyor mu (Room 1→2);
    widget'tan arka planda/kapalıyken sefer başlatma (Samsung Android 14, Tecno Android 16); kamera dönüşü; haftalık
    PDF dosya boyutu ve harita okunurluğu.

## Sürüm 1.2.0 — Haftalık rapor + aylık kazanç yenileme

Dal: `rapor-kazanc-yenileme` (main'den). Kullanıcının seçimi: haftalık PDF "Premium tasarım" (özet kartları, renkli
tablo başlığı, gün gün gruplama, hesap kartı, "Sayfa x / y"), aylık kazanç ekranı (hero kart, Canvas grafikleri,
geçen ay karşılaştırması), aylık PDF aynı stilde. Haritayı haftalık PDF'e EKLEME, imza alanı / ücret gizleme EKLEME
(seçilmedi). Veri/şema değişikliği YOK: her şey mevcut seferlerden/ödemelerden hesaplanır (eski veriler otomatik görünür).

- [x] 1. domain/Insights.kt: günlük toplamlar, liman sayıları, hafta kovaları, dönem karşılaştırması (saf Kotlin + JUnit4)
  - Not: `domain/Insights.kt` → `DayTotal`, `PortShare`, `WeekBucket` (Pazartesi başlar, döneme kırpılır), `Delta`
    (`diff`, `trend` UP/DOWN/SAME, `percent` — önceki 0 ise null), `PeriodTotals`, `PeriodComparison`; `Insights.dailyTotals /
    portCounts (sayı↓, eşitlikte Türkçe ad) / portShares / weekBuckets / compare / groupByDay / bestDay /
    averagePerActiveDay`. Testler: `app/src/test/.../InsightsTest.kt` (8 test; yerelde kotlinc-embeddable ile geçti).
    `data/EarningsRepository.build` artık bunları kullanır (ücret mantığı aynı, tekrar yok): `PeriodSummary`'ye `days`,
    `weeks`, `completedTrips`, `totals` eklendi (`daily`/`dailyCounts`/`portCounts` korunur). Yeni
    `EarningsRepository.observeView(start, end, prevStart, h)` → `EarningsView(sum, previous, comparison, ports)`,
    `flowOn(Dispatchers.Default)` (hesap ana iş parçacığında değil). Kalan: PDF + ekran adımları.
- [x] 2. report/PdfStyle.kt: ortak PDF stil yardımcıları (marka başlığı, özet kartı, bölüm bandı, renkli tablo + gün satırı, çubuk grafik, yatay çubuk, hesap kartı)
  - Not: `report/PdfStyle.kt` — `PdfColors` (yazdırılabilir açık palet; amber/yeşil/kırmızı gri tonda da ayrışır),
    `PdfKit` uzantıları: `brandHeader` (logo + Atasoy Sefer + web, sağda başlık/dönem, amber çizgi, sürücü/plaka şeridi),
    `continuationHeader` (devam sayfaları; `k.onNewPage`'e bağlanır), `sectionBand(title, right, keep)` (yalnız başlık
    sayfa sonunda kalmaz), `statCards(List<PdfStat>)`, `comparisonCards(List<PdfCompare>)` + `trendMark` (▲ yeşil /
    ▼ kırmızı / — gri, Path ile; yazı tipi okuna güvenilmez), `barChart` (eksen `Insights.niceCeil`), `hBars(List<PdfBar>)`,
    `accountCard(sum, "hafta"/"ay")` (en çok 20 ödeme satırı + "… ve N ödeme daha"). `PdfTable(k, cols)`: koyu başlık
    bandı, `dayRow` (gün başlığı ilk satırla aynı sayfada), `row(zebra, colColors)`, `totalRow`, `emptyRow`; sayfa
    taşınca yeni sayfa + başlık tekrarı. `TrFormat.dayHeader` ("Pazartesi 1 Aralık"), `dayRange`, `delta` eklendi;
    `Insights.niceCeil` (+test). Güzergah PDF'leri eski `header()`'ı kullanmaya devam eder (harita yerleşimi bozulmasın).
- [x] 3. Haftalık PDF (`ReportManager.weekly`) yeni tasarım
  - Not: `ReportManager.weekly`: `brandHeader` + devam sayfalarında `continuationHeader` (`k.onNewPage`), 2 sıra özet
    kartı (`summaryCards`: sefer sayısı [ücrete dahil olmayan varsa "+N ücrete dahil değil"], toplam km, haftalık kazanç
    + sefer başı ort., **kalan alacak** amber; yol süresi [gidiş + dönüş, `Trip.driveMs`], limanda bekleme + ort.,
    devreden, alınan), "Seferler — gün gün" tablosu (`tripTable`: gün başlığı "Pazartesi 1 Aralık · N sefer · km · TL",
    sütunlar # / Liman [· konteyner no] / Çıkış / Varış / Bekleme / Km / Ücret, toplam satırı amber), "Liman dağılımı"
    (`portBars`: sefer, yüzde, ort. bekleme), "Hesap" kartı, mevcut imza satırları (zaten vardı; yeni imza alanı
    eklenmedi). Harita yok. `sum.completedTrips` = eski `allTrips.filter{TAMAMLANDI}` ile aynı küme.
- [x] 4. Aylık PDF (`ReportManager.monthly`) yeni tasarım (grafik + liman dağılımı + geçen ay karşılaştırması)
  - Not: `ReportManager.monthly`: aynı başlık + özet kartları; "Geçen aya göre" (önceki ay `c.earnings.load` ile,
    `Insights.compare` → `comparisonCards`: sefer / km / kazanç, ▲▼ + `TrFormat.delta` "+3 (%25)" / önceki 0 → "yeni");
    "Günlük kazanç" çubuk grafiği (`barChart`, ayın tüm günleri, en yüksek gün koyu amber, bant sağında en yüksek gün +
    seferli gün ortalaması); "Haftalara göre" (`sum.weeks`, mavi yatay çubuk); liman dağılımı; hesap kartı; en sonda gün
    gün sefer tablosu + imza satırları (eskiden vardı). Eski "Günlük döküm" ve liman tablosu kaldırıldı (bilgileri gün
    başlıklarında ve liman çubuklarında). Kullanılmayan `accountBlock` silindi; `header()` güzergah PDF'leri için duruyor.
- [x] 5. Kazanç ekranı (`ui/screens/EarningsScreen.kt`) premium tasarım + grafikler (hesaplama ana iş parçacığı dışında)
  - Not: Veri `c.earnings.observeView(start, end, prevStart, h)` (Default dispatcher); dönem değişirken aynı moddaki son
    görünüm gösterilir (boş ekran/zıplama yok). Gün / Hafta / Ay korunur, hepsi aynı stil. Bileşenler: `HeroCard`
    (amber degrade, dönem kazancı 38sp, sefer / km / sefer başı ort. çipleri, **Kalan alacak** amber kutu; Gün modunda
    seferler listesi), `ComparisonCard` + `DeltaTile` (önceki gün/hafta/ay; ▲ yeşil ▼ kırmızı — gri, `TrFormat.delta`,
    önceki 0 → "yeni"), `DailyChartCard` + `BarChartCanvas` (Compose Canvas + `rememberTextMeasurer`; bugün amber + nokta,
    hafta modunda gün adları + tutarlar, ay modunda 1/5/10/…/son gün etiketi; eksen üst sınırı `Insights.niceCeil`; dönem
    değişince 450 ms büyüme animasyonu), `WeeksCard` (yalnız Ay modunda, haftalar mavi, içinde bulunulan hafta amber),
    `PortsCard` (renkli yatay çubuklar, sefer + %), `AccountCard`, `PaymentsCard` (tarih + not + yeşil tutar + sil,
    "Ödeme aldım" korundu). Eski hata düzeltildi: grafikte "bugün" artık gün başlangıç saatiyle hesaplanıyor.
    CI: run 47278252441 yeşil. Cihazda denenmeli: küçük ekranda (Tecno) üç karşılaştırma kutusunun sığması.
- [x] 6. version.properties 1.2.0 + README "1.2.0 notları" + CI yeşil
  - Not: `VERSION_NAME=1.2.0`; README › "1.2.0 notları" + özellik tablosu (Kazanç, PDF) güncellendi; AGENTS.md'ye
    Insights/PdfStyle notu. CI: run 47278613847 (debug + testler + imzasız release) yeşil.
  - Kalan (Codex / sonraki oturum): cihazda haftalık + aylık PDF'i aç ve yazdır (siyah-beyaz okunurluk, çok sayfalı
    ayda tablo başlığı tekrarı), Kazanç ekranını Samsung + Tecno'da dene. Sorun yoksa `rapor-kazanc-yenileme` →
    `main` fast-forward + tek push → Release "Atasoy Sefer 1.2.0 (kararlı)". main'e Claude push ETMEDİ (koordinatör birleştirir).

## Sonraki sürüm için fikirler (kullanıcı henüz seçmedi)
- Masraf takibi (yakıt, otoyol, köprü, yemek) → kazançta net, PDF'te döküm
- Varış/çıkış saatini elle düzeltme + otomatik varışa "Yanlış, geri al"
- README › "Sonraki adımlar" listesindeki diğerleri

### 1.2.0 yayını
- [x] Kullanıcı yayını istedi: `rapor-kazanc-yenileme` (CI yeşil) `main`'e fast-forward edildi, tek push → Release 1.2.0.
  - Açık konular: PDF'lerdeki mevcut "Sürücü imza / Firma onayı" satırları korundu; aylık PDF'te eski "Günlük döküm"
    ve liman başına ortalama yol süresi tablosu kaldırıldı (içerik gün başlıklarına ve liman çubuklarına taşındı).
  - Cihazda bakılacaklar: Tecno küçük ekranda kıyas kutuları, uzun aylarda çok sayfalı PDF düzeni.
