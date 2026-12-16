package com.tamircim.app.ui.navigation

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver

/** Profil sekmesindeki alt ekranlar. */
internal enum class ProfileScreen {
    AUTH,
    BUSINESS_APPLICATION,
    BUSINESS_OWNER,
    BUSINESS_APPOINTMENTS,
    BUSINESS_TEAM,
    MECHANIC_INVITATIONS,
    MECHANIC_PROFILE
}

/** Profil sekmesi geri yığınındaki bir ekran ve varsa işletme kimliği. */
internal data class ProfileEntry(
    val screen: ProfileScreen,
    val businessId: String? = null
)

/**
 * Ana iskeletin sekme bazlı gezinme durumu.
 *
 * Uygulamanın navigasyon mimarisinin merkezidir: sekme seçimi, sekme bazlı geri
 * yığınları ve sistem geri tuşu bu durum üzerinden yönetilir. Yeni sekmeler ve
 * alt ekranlar burada tanımlanmalı; `TamircimApp` içinde ayrı gezinme durum
 * değişkenleri tutulmamalıdır.
 *
 * Her sekme kendi gezinme geçmişini ayrı tutar. Sekme değiştirildiğinde diğer
 * sekmelerin geçmişi korunur; seçili sekmeye tekrar basıldığında yalnızca o
 * sekmenin geçmişi kök ekranına döner.
 */
internal data class TabNavigationState(
    val selectedTab: TamircimDestination = TamircimDestination.HOME,
    val homeBusinessIds: List<String> = emptyList(),
    val profileEntries: List<ProfileEntry> = listOf(ProfileEntry(ProfileScreen.AUTH))
) {
    /** Ana Sayfa sekmesinde açık olan işletme detayı. */
    val homeBusinessId: String?
        get() = homeBusinessIds.lastOrNull()

    /** Profil sekmesinde gösterilen ekran. */
    val profileEntry: ProfileEntry
        get() = profileEntries.last()

    /** Mevcut sekmenin kökün üstünde bir ekranı var mı? */
    val canNavigateBack: Boolean
        get() = when (selectedTab) {
            TamircimDestination.HOME -> homeBusinessIds.isNotEmpty()
            TamircimDestination.PROFILE -> profileEntries.size > 1
            else -> false
        }

    /**
     * Alt navigasyon tıklaması. Farklı sekme seçilirse geçmişler korunarak
     * geçiş yapılır; seçili sekmeye tekrar basılırsa sekme köküne dönülür.
     */
    fun onTabSelected(tab: TamircimDestination): TabNavigationState =
        if (tab == selectedTab) {
            resetToRoot()
        } else {
            copy(selectedTab = tab)
        }

    /** Seçili sekmenin gezinme geçmişini kök ekranına indirger. */
    fun resetToRoot(): TabNavigationState = when (selectedTab) {
        TamircimDestination.HOME -> copy(homeBusinessIds = emptyList())
        TamircimDestination.PROFILE ->
            copy(profileEntries = listOf(ProfileEntry(ProfileScreen.AUTH)))
        else -> this
    }

    /** Ana Sayfa sekmesinde işletme detayını açar. */
    fun openBusinessDetail(businessId: String): TabNavigationState =
        copy(homeBusinessIds = homeBusinessIds + businessId)

    /** Oturum gerektiren bir işlemden Profil sekmesinin giriş ekranına geçer. */
    fun openProfileRoot(): TabNavigationState = copy(
        selectedTab = TamircimDestination.PROFILE,
        profileEntries = listOf(ProfileEntry(ProfileScreen.AUTH))
    )

    /** Profil sekmesinde yeni bir alt ekran açar. */
    fun openProfileScreen(
        screen: ProfileScreen,
        businessId: String? = null
    ): TabNavigationState =
        copy(profileEntries = profileEntries + ProfileEntry(screen, businessId))

    /** Mevcut sekmenin geçmişinde bir adım geri gider. */
    fun navigateBack(): TabNavigationState = when (selectedTab) {
        TamircimDestination.HOME -> copy(homeBusinessIds = homeBusinessIds.dropLast(1))
        TamircimDestination.PROFILE -> copy(profileEntries = profileEntries.dropLast(1))
        else -> this
    }

    companion object {
        /** Yapılandırma değişikliğinde gezinme geçmişini koruyan kaydedici. */
        val Saver: Saver<TabNavigationState, Any> = listSaver(
            save = { state ->
                listOf(
                    state.selectedTab.name,
                    ArrayList(state.homeBusinessIds),
                    ArrayList(
                        state.profileEntries.map { entry ->
                            entry.screen.name + ENTRY_SEPARATOR + (entry.businessId ?: "")
                        }
                    )
                )
            },
            restore = { saved ->
                fun text(index: Int): List<String> =
                    (saved.getOrNull(index) as? List<*>).orEmpty().filterIsInstance<String>()

                TabNavigationState(
                    selectedTab = TamircimDestination.entries
                        .firstOrNull { it.name == saved.firstOrNull() }
                        ?: TamircimDestination.HOME,
                    homeBusinessIds = text(1),
                    profileEntries = text(2)
                        .mapNotNull { encoded ->
                            val separator = encoded.indexOf(ENTRY_SEPARATOR)
                            if (separator < 0) return@mapNotNull null
                            val screen = ProfileScreen.entries
                                .firstOrNull { it.name == encoded.substring(0, separator) }
                                ?: return@mapNotNull null
                            ProfileEntry(
                                screen = screen,
                                businessId = encoded.substring(separator + 1).ifEmpty { null }
                            )
                        }
                        .ifEmpty { listOf(ProfileEntry(ProfileScreen.AUTH)) }
                )
            }
        )

        private const val ENTRY_SEPARATOR = ':'
    }
}
