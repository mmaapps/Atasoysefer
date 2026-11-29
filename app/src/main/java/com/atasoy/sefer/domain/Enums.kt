package com.atasoy.sefer.domain

/** Liman grubu. Ana ekranda bolum basligi olarak kullanilir. */
enum class PortRegion(val label: String) {
    ISTANBUL("İstanbul"),
    TEKIRDAG("Tekirdağ"),
    DIGER("Diğer"),
}

/** Sefer durumu. Gidis + donus = tek sefer. */
enum class TripStatus(val label: String) {
    YOLDA("Yolda"),
    LIMANDA("Limanda"),
    DONUSTE("Dönüşte"),
    TAMAMLANDI("Tamamlandı"),
    IPTAL("İptal"),
    ;

    val isActive: Boolean get() = this == YOLDA || this == LIMANDA || this == DONUSTE
}

enum class TripPhase { GIDIS, LIMAN, DONUS }

enum class EventSource { MANUEL, OTOMATIK_KONUM, BILDIRIM, SISTEM }

enum class EventType {
    OLUSTURULDU, BASLANGIC_KONUMU, VARILDI, LIMANDAN_CIKILDI, BITIRILDI, IPTAL_EDILDI,
    SILINDI, SERVIS_KESINTISI, BILGI_DEGISTI, UCRET_DEGISTIRILDI, GERI_ALINDI,
}

/** Ucret siralamasinin sifirlandigi donem. */
enum class PayPeriod(val label: String) {
    GUNLUK("Her gün"),
    HAFTALIK("Her hafta"),
    YILLIK("Her yıl"),
}

fun TripStatus.phase(): TripPhase = when (this) {
    TripStatus.LIMANDA -> TripPhase.LIMAN
    TripStatus.DONUSTE, TripStatus.TAMAMLANDI -> TripPhase.DONUS
    else -> TripPhase.GIDIS
}
