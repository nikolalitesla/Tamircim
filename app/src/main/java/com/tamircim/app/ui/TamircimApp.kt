package com.tamircim.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import com.tamircim.app.ui.appointmentmanagement.BusinessAppointmentsScreen
import com.tamircim.app.ui.appointments.AppointmentsScreen
import com.tamircim.app.ui.auth.AuthScreen
import com.tamircim.app.ui.business.BusinessApplicationScreen
import com.tamircim.app.ui.businessdetail.BusinessDetailScreen
import com.tamircim.app.ui.businessowner.BusinessOwnerScreen
import com.tamircim.app.ui.components.PlaceholderScreen
import com.tamircim.app.ui.favorites.FavoritesScreen
import com.tamircim.app.ui.home.HomeScreen
import com.tamircim.app.ui.mechanic.MechanicInvitationsScreen
import com.tamircim.app.ui.mechanic.MechanicProfileScreen
import com.tamircim.app.ui.navigation.ProfileScreen
import com.tamircim.app.ui.navigation.TabNavigationState
import com.tamircim.app.ui.navigation.TamircimDestination
import com.tamircim.app.ui.team.TeamManagementScreen
import com.tamircim.app.ui.theme.TamircimTheme

/**
 * Uygulamanın ana iskeleti.
 *
 * Alt navigasyon ile beş sekme arasında geçiş yapar. Her sekme kendi gezinme
 * geçmişini korur; seçili sekmeye tekrar basıldığında yalnızca o sekme kök
 * ekranına döner. Geri tuşu önce mevcut sekmenin geçmişinde geri gider,
 * kök ekranda uygulamanın varsayılan geri davranışı geçerlidir.
 */
@Composable
fun TamircimApp(modifier: Modifier = Modifier) {
    var navigationState by rememberSaveable(stateSaver = TabNavigationState.Saver) {
        mutableStateOf(TabNavigationState())
    }
    val tabStateHolder = rememberSaveableStateHolder()

    BackHandler(enabled = navigationState.canNavigateBack) {
        navigationState = navigationState.navigateBack()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        bottomBar = {
            NavigationBar {
                TamircimDestination.entries.forEach { destination ->
                    NavigationBarItem(
                        selected = destination == navigationState.selectedTab,
                        onClick = { navigationState = navigationState.onTabSelected(destination) },
                        icon = {
                            Icon(
                                painter = painterResource(id = destination.iconRes),
                                contentDescription = destination.label
                            )
                        },
                        label = { Text(text = destination.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        // Her sekmenin ekran durumu (kaydırma konumu, form alanları) korunur.
        tabStateHolder.SaveableStateProvider(navigationState.selectedTab.name) {
            when (navigationState.selectedTab) {
                // Ana Sayfa: yayınlanmış işletmelerin keşif listesi ve işletme detayı.
                TamircimDestination.HOME -> {
                    val businessId = navigationState.homeBusinessId
                    if (businessId == null) {
                        HomeScreen(
                            onBusinessClick = { clickedBusinessId ->
                                navigationState =
                                    navigationState.openBusinessDetail(clickedBusinessId)
                            },
                            onSignIn = {
                                navigationState = navigationState.openProfileRoot()
                            },
                            modifier = Modifier.padding(innerPadding)
                        )
                    } else {
                        BusinessDetailScreen(
                            businessId = businessId,
                            onBack = { navigationState = navigationState.navigateBack() },
                            onSignIn = {
                                navigationState = navigationState.openProfileRoot()
                            },
                            modifier = Modifier.padding(innerPadding)
                        )
                    }
                }
                TamircimDestination.APPOINTMENTS -> AppointmentsScreen(
                    onSignIn = {
                        navigationState = navigationState.openProfileRoot()
                    },
                    modifier = Modifier.padding(innerPadding)
                )
                TamircimDestination.FAVORITES -> FavoritesScreen(
                    onSignIn = {
                        navigationState = navigationState.openProfileRoot()
                    },
                    modifier = Modifier.padding(innerPadding)
                )
                // Profil sekmesi hesap girişi/kaydı, işletme başvurusu ve işletme yönetimi içindir.
                TamircimDestination.PROFILE -> {
                    val profileEntry = navigationState.profileEntry
                    when (profileEntry.screen) {
                        ProfileScreen.BUSINESS_APPLICATION -> BusinessApplicationScreen(
                            onBack = { navigationState = navigationState.navigateBack() },
                            modifier = Modifier.padding(innerPadding)
                        )

                        ProfileScreen.BUSINESS_OWNER -> BusinessOwnerScreen(
                            onBack = { navigationState = navigationState.navigateBack() },
                            onOpenTeamManagement = { businessId ->
                                navigationState = navigationState.openProfileScreen(
                                    screen = ProfileScreen.BUSINESS_TEAM,
                                    businessId = businessId
                                )
                            },
                            onOpenAppointmentManagement = { businessId ->
                                navigationState = navigationState.openProfileScreen(
                                    screen = ProfileScreen.BUSINESS_APPOINTMENTS,
                                    businessId = businessId
                                )
                            },
                            modifier = Modifier.padding(innerPadding)
                        )

                        ProfileScreen.BUSINESS_APPOINTMENTS -> BusinessAppointmentsScreen(
                            initialBusinessId = profileEntry.businessId,
                            onBack = { navigationState = navigationState.navigateBack() },
                            modifier = Modifier.padding(innerPadding)
                        )

                        ProfileScreen.BUSINESS_TEAM -> TeamManagementScreen(
                            initialBusinessId = profileEntry.businessId,
                            onBack = { navigationState = navigationState.navigateBack() },
                            modifier = Modifier.padding(innerPadding)
                        )

                        ProfileScreen.MECHANIC_INVITATIONS -> MechanicInvitationsScreen(
                            onBack = { navigationState = navigationState.navigateBack() },
                            modifier = Modifier.padding(innerPadding)
                        )

                        ProfileScreen.MECHANIC_PROFILE -> MechanicProfileScreen(
                            onBack = { navigationState = navigationState.navigateBack() },
                            modifier = Modifier.padding(innerPadding)
                        )

                        ProfileScreen.AUTH -> AuthScreen(
                            onOpenBusinessApplication = {
                                navigationState = navigationState.openProfileScreen(
                                    screen = ProfileScreen.BUSINESS_APPLICATION
                                )
                            },
                            onOpenBusinessOwner = {
                                navigationState = navigationState.openProfileScreen(
                                    screen = ProfileScreen.BUSINESS_OWNER
                                )
                            },
                            onOpenTeamManagement = {
                                navigationState = navigationState.openProfileScreen(
                                    screen = ProfileScreen.BUSINESS_TEAM
                                )
                            },
                            onOpenAppointmentManagement = {
                                navigationState = navigationState.openProfileScreen(
                                    screen = ProfileScreen.BUSINESS_APPOINTMENTS
                                )
                            },
                            onOpenMechanicInvitations = {
                                navigationState = navigationState.openProfileScreen(
                                    screen = ProfileScreen.MECHANIC_INVITATIONS
                                )
                            },
                            onOpenMechanicProfile = {
                                navigationState = navigationState.openProfileScreen(
                                    screen = ProfileScreen.MECHANIC_PROFILE
                                )
                            },
                            modifier = Modifier.padding(innerPadding)
                        )
                    }
                }
                // Diğer sekmeler mevcut yer tutucu ekranlarını korur.
                else -> PlaceholderScreen(
                    title = navigationState.selectedTab.title,
                    description = navigationState.selectedTab.description,
                    iconRes = navigationState.selectedTab.iconRes,
                    modifier = Modifier.padding(innerPadding)
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun TamircimAppPreview() {
    TamircimTheme {
        TamircimApp()
    }
}
