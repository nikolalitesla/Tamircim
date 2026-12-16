package com.tamircim.app.ui.navigation

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sekme bazlı gezinme geçmişinin davranışları. */
class TabNavigationStateTest {

    @Test
    fun `farkli sekmeye gecis onceki sekmenin detayini korur`() {
        val state = TabNavigationState()
            .openBusinessDetail("biz-1")
            .onTabSelected(TamircimDestination.APPOINTMENTS)
            .onTabSelected(TamircimDestination.HOME)

        assertEquals(TamircimDestination.HOME, state.selectedTab)
        assertEquals("biz-1", state.homeBusinessId)
        assertTrue(state.canNavigateBack)
    }

    @Test
    fun `secili sekmeye tekrar basinca sekme kokune doner`() {
        val state = TabNavigationState()
            .openBusinessDetail("biz-1")
            .onTabSelected(TamircimDestination.HOME)

        assertNull(state.homeBusinessId)
        assertFalse(state.canNavigateBack)
    }

    @Test
    fun `profil gecmisi sekme degisiminde korunur`() {
        val state = TabNavigationState()
            .onTabSelected(TamircimDestination.PROFILE)
            .openProfileScreen(ProfileScreen.BUSINESS_TEAM, businessId = "biz-1")
            .onTabSelected(TamircimDestination.HOME)
            .onTabSelected(TamircimDestination.PROFILE)

        assertEquals(ProfileScreen.BUSINESS_TEAM, state.profileEntry.screen)
        assertEquals("biz-1", state.profileEntry.businessId)
        assertEquals(2, state.profileEntries.size)
    }

    @Test
    fun `secili profil sekmesine tekrar basinca giris ekranina doner`() {
        val state = TabNavigationState()
            .onTabSelected(TamircimDestination.PROFILE)
            .openProfileScreen(ProfileScreen.BUSINESS_OWNER)
            .openProfileScreen(ProfileScreen.BUSINESS_TEAM, businessId = "biz-1")
            .onTabSelected(TamircimDestination.PROFILE)

        assertEquals(ProfileScreen.AUTH, state.profileEntry.screen)
        assertEquals(1, state.profileEntries.size)
        assertFalse(state.canNavigateBack)
    }

    @Test
    fun `sekme kokunde tekrar basmak durumu degistirmez`() {
        val state = TabNavigationState().onTabSelected(TamircimDestination.FAVORITES)

        assertSame(state, state.onTabSelected(TamircimDestination.FAVORITES))
    }

    @Test
    fun `tekrar basmak diger sekmelerin gecmisini sifirlamaz`() {
        val state = TabNavigationState()
            .openBusinessDetail("biz-1")
            .onTabSelected(TamircimDestination.FAVORITES)
            .onTabSelected(TamircimDestination.FAVORITES)
            .onTabSelected(TamircimDestination.HOME)

        assertEquals("biz-1", state.homeBusinessId)
        assertTrue(state.canNavigateBack)
    }

    @Test
    fun `geri tusu once isletme detayindan cikar`() {
        val state = TabNavigationState().openBusinessDetail("biz-1")

        val root = state.navigateBack()

        assertNull(root.homeBusinessId)
        assertFalse(root.canNavigateBack)
    }

    @Test
    fun `geri tusu profil gecmisinde adim adim ilerler`() {
        val team = TabNavigationState()
            .onTabSelected(TamircimDestination.PROFILE)
            .openProfileScreen(ProfileScreen.BUSINESS_OWNER)
            .openProfileScreen(ProfileScreen.BUSINESS_TEAM, businessId = "biz-1")

        val owner = team.navigateBack()
        assertEquals(ProfileScreen.BUSINESS_OWNER, owner.profileEntry.screen)
        assertTrue(owner.canNavigateBack)

        val auth = owner.navigateBack()
        assertEquals(ProfileScreen.AUTH, auth.profileEntry.screen)
        assertFalse(auth.canNavigateBack)
    }

    @Test
    fun `oturum istegi profile kokune goturur`() {
        val state = TabNavigationState()
            .openBusinessDetail("biz-1")
            .openProfileScreen(ProfileScreen.BUSINESS_OWNER)
            .openProfileRoot()

        assertEquals(TamircimDestination.PROFILE, state.selectedTab)
        assertEquals(ProfileScreen.AUTH, state.profileEntry.screen)
        assertEquals("biz-1", state.homeBusinessId)
    }

    @Test
    fun `kaydedilen gezinme gecmisi geri yuklenir`() {
        val state = TabNavigationState()
            .openBusinessDetail("biz-1")
            .openProfileScreen(ProfileScreen.BUSINESS_TEAM, businessId = "biz-2")
            .onTabSelected(TamircimDestination.PROFILE)

        val scope = object : SaverScope {
            override fun canBeSaved(value: Any): Boolean = true
        }
        val saved = TabNavigationState.Saver.run { scope.save(state) }

        assertEquals(state, TabNavigationState.Saver.restore(requireNotNull(saved)))
    }
}
