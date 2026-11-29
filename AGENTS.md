# AGENTS.md — Atasoy Sefer için notlar (yapay zekâ asistanları)

- Tek modül `:app`, Kotlin 2.0.21 + Compose (BOM 2024.12.01), AGP 8.7.3, Gradle 8.11.1 (wrapper), JVM 17,
  compileSdk/targetSdk 35, minSdk 26. Sürümler `gradle/libs.versions.toml`'da.
- DI yok: `AppContainer` (`AtasoySeferApp.kt`) — `context.container` ile erişilir.
- `domain/` saf Kotlin (Android import etme). Birim testleri `app/src/test` (JUnit4) — CI'da çalışır.
- Tüm sefer durum değişiklikleri `data/TripRepository` üzerinden (Mutex + Room transaction). UI DAO'ya doğrudan yazmaz.
- Para her zaman `Long` kuruş. Zamanlar epoch ms; gösterim `Europe/Istanbul`.
- Room `version = 1`. Şema değişirse **Migration yaz**; `fallbackToDestructiveMigration` YASAK (veri kaybı).
  Yedek biçimi (`backup/BackupManager.kt`, `FORMAT`) değişirse geri uyumluluğu koru.
- Derleme: yerelde Android SDK yoksa GitHub Actions derleyicidir. Push → `gh run list -R mmaapps/atasoysefer`
  → `gh run view <id> -R mmaapps/atasoysefer --log-failed`.
- CI (`.github/workflows/android.yml`): her zaman `assembleDebug` + `testDebugUnitTest`; `KEYSTORE_BASE64` secret'ı
  varsa imzalı `assembleRelease` + `v1.0.<run_number>` GitHub Release (uygulama bundan otomatik güncellenir).
  `versionCode = GITHUB_RUN_NUMBER`. Release imzası yalnızca `KEYSTORE_PATH/KEYSTORE_PASSWORD/KEY_ALIAS/KEY_PASSWORD`
  ortam değişkenleri varsa yapılandırılır.
- Debug yapı `applicationIdSuffix = ".debug"` ve otomatik güncelleme kapalı (`BuildConfig.AUTO_UPDATE`).
- R8/minify kapalı (bilerek). Kullanıcı arayüzü metinleri Türkçe.
- Sonraki işler: README › "Sonraki adımlar".
