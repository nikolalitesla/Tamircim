package com.tamircim.app.ui.navigation

import androidx.annotation.DrawableRes
import com.tamircim.app.R

/**
 * Araç sahibi alt navigasyon sekmeleri.
 *
 * Her sekme bağımsız bir gezinme geçmişinin köküdür; sekme geçmişleri
 * [TabNavigationState] tarafından yönetilir. [title], [description] ve
 * [iconRes] yalnızca kendi ekranına bağlanmamış sekmelerde kullanılır.
 */
enum class TamircimDestination(
    val label: String,
    val title: String,
    val description: String,
    @param:DrawableRes val iconRes: Int
) {
    HOME(
        label = "Ana Sayfa",
        title = "Ana Sayfa",
        description = "Yakınınızdaki onaylı oto tamir ve bakım servislerini keşfedin.",
        iconRes = R.drawable.ic_home
    ),
    MAP(
        label = "Harita",
        title = "Harita",
        description = "Servisleri harita üzerinde görüntüleyin ve konumunuza göre inceleyin.",
        iconRes = R.drawable.ic_map
    ),
    APPOINTMENTS(
        label = "Randevu",
        title = "Randevu",
        description = "Servislerden randevu talep edin ve taleplerinizi takip edin.",
        iconRes = R.drawable.ic_appointment
    ),
    FAVORITES(
        label = "Favoriler",
        title = "Favoriler",
        description = "Kaydettiğiniz servis ve ustaları burada bulabilirsiniz.",
        iconRes = R.drawable.ic_favorites
    ),
    PROFILE(
        label = "Profil",
        title = "Profil",
        description = "Hesap bilgilerinizi ve uygulama ayarlarınızı yönetin.",
        iconRes = R.drawable.ic_profile
    )
}
