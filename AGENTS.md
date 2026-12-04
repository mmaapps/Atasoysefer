# AGENTS.md — Atasoy Sefer için notlar (yapay zekâ asistanları)

Devam eden iş ve adım adım durum: `DEVAM_NOTLARI.md` — önce onu okuyun.

- Tek modül `:app`, Kotlin 2.0.21 + Compose (BOM 2024.12.01), AGP 8.7.3, Gradle 8.11.1 (wrapper), JVM 17,
  compileSdk/targetSdk 35, minSdk 26. Sürümler `gradle/libs.versions.toml`'da.
- DI yok: `AppContainer` (`AtasoySeferApp.kt`) — `context.container` ile erişilir.
- `domain/` saf Kotlin (Android import etme). Birim testleri `app/src/test` (JUnit4) — CI'da çalışır.
- Tüm sefer durum değişiklikleri `data/TripRepository` üzerinden (Mutex + Room transaction). UI DAO'ya doğrudan yazmaz.
- Para her zaman `Long` kuruş. Zamanlar epoch ms; gösterim `Europe/Istanbul`.
- Room `version = 2` (1→2: `trip_photos`, `AppDatabase.MIGRATION_1_2`, SQL `data/DbSchema.kt`, `MigrationSqlTest`
  CI'da üretilen şema JSON'u ile karşılaştırır). Şema değişirse **Migration yaz**; `fallbackToDestructiveMigration` YASAK (veri kaybı).
  Yedek biçimi (`backup/BackupManager.kt`, `FORMAT`) değişirse geri uyumluluğu koru.
- Derleme: yerelde Android SDK yoksa GitHub Actions derleyicidir. Push → `gh run list -R mmaapps/atasoysefer`
  → `gh run view <id> -R mmaapps/atasoysefer --log-failed`. `gh release` GraphQL kullanır; engelliyse
  `gh api repos/mmaapps/Atasoysefer/releases/latest` (REST) kullanın.
- **Çalışma akışı:** her işi ayrı bir dalda yapın (her dal push'unda CI debug + imzasız release + test çalıştırır,
  Release OLUŞTURMAZ). Dal yeşil olunca `main`'e fast-forward birleştirip bir kez push edin → tek Release.
- **Sürümleme:** `version.properties` → `VERSION_NAME` (ör. 1.0.0) = versionName; `versionCode = GITHUB_RUN_NUMBER`.
  `main` + `KEYSTORE_BASE64` secret'ı → imzalı APK, etiket `v<VERSION_NAME>` (varsa `v<VERSION_NAME>-b<run>`),
  başlık "Atasoy Sefer <VERSION_NAME> (kararlı)", dosya `AtasoySefer-<VERSION_NAME>.apk`, açıklamada
  `versionCode: <run>` satırı (güncelleyici bunu okur: `update/ReleaseVersion.kt`, birim testli). Bu satırı kaldırmayın.
  Release imzası yalnızca `KEYSTORE_PATH/KEYSTORE_PASSWORD/KEY_ALIAS/KEY_PASSWORD` ortam değişkenleri varsa yapılandırılır.
- **Yedek:** `backup/BackupManager.kt` tek dosya `Belgeler/AtasoySefer/yedek/AtasoySefer_yedek.zip` üzerine yazar
  (30 dk'lık `Work.BACKUP_PERIODIC` + `Work.scheduleBackupSoon` debounce). Geri yükleme ve yedek aynı Mutex'i kullanır.
- **Çökme kaydı:** `core/CrashLog.kt` (varsayılan istisna işleyicisi + `CrashLog.handler(...)` coroutine işleyicisi).
  Yeni arka plan kapsamı açarsanız `CrashLog.handler("ad")` ekleyin. Kayıtlar: Ayarlar › Hata kayıtları.
- **Servis başlatma:** yalnızca `ServiceStarter.start` üzerinden (izin + ön plan/arka plan kontrolü yapar, istisna atmaz).
  `TrackingService` içinde `startForeground` başarısızsa `stopSelf`'ten önce mutlaka yedek `startForeground` çağrılır.
- Aktif sefer düzeltmeleri: `TripRepository.undoLastStep()` (LIMANDA→YOLDA, DONUSTE→LIMANDA; `EventType.GERI_ALINDI`),
  `cancelTrip()`, `deleteTrip()` (yumuşak silme + dönem yeniden hesaplama). `Prefs.undoSuppressTripId` otomatik
  algılamayı geçici susturur.
- Debug yapı `applicationIdSuffix = ".debug"` ve otomatik güncelleme kapalı (`BuildConfig.AUTO_UPDATE`).
- Widget: `widget/TripWidget.kt` (RemoteViews; liman → MainActivity extra `widget_start_port_id`, sefer ön planda
  başlar). Fotoğraf: `photo/PhotoStore.kt` (dosyalar) + `data/PhotoRepository.kt` (satırlar) + `ui/screens/TripPhotos.kt`.
- Kazanç/rapor hesapları: `data/EarningsRepository` (`PeriodSummary`, `observeView` → `EarningsView`, Default dispatcher)
  + saf `domain/Insights.kt` (günlük toplam, liman, hafta, karşılaştırma). Ücret mantığını tekrar yazmayın.
  PDF stili (1.2.0): `report/PdfStyle.kt` (`brandHeader`, `statCards`, `sectionBand`, `PdfTable`, `barChart`, `hBars`,
  `accountCard`); güzergah PDF'leri `ReportManager.header()` kullanır.
- R8/minify kapalı (bilerek). Kullanıcı arayüzü metinleri Türkçe.
- Sonraki işler: README › "Sonraki adımlar".
