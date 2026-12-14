package com.tamircim.app.ui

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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import com.tamircim.app.ui.auth.AuthScreen
import com.tamircim.app.ui.business.BusinessApplicationScreen
import com.tamircim.app.ui.components.PlaceholderScreen
import com.tamircim.app.ui.home.HomeScreen
import com.tamircim.app.ui.navigation.TamircimDestination
import com.tamircim.app.ui.theme.TamircimTheme

/**
 * Uygulamanın ana iskeleti.
 *
 * Alt navigasyon ile beş sekme arasında geçiş yapar. Seçili sekme
 * yapılandırma değişikliklerinde korunur.
 */
@Composable
fun TamircimApp(modifier: Modifier = Modifier) {
    var selectedDestination by rememberSaveable { mutableStateOf(TamircimDestination.HOME) }
    var showBusinessApplication by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        bottomBar = {
            NavigationBar {
                TamircimDestination.entries.forEach { destination ->
                    NavigationBarItem(
                        selected = destination == selectedDestination,
                        onClick = { selectedDestination = destination },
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
        when (selectedDestination) {
            // Ana Sayfa: yayınlanmış işletmelerin keşif listesi.
            TamircimDestination.HOME -> HomeScreen(modifier = Modifier.padding(innerPadding))
            // Profil sekmesi hesap girişi/kaydı ve işletme başvurusu için kullanılır.
            TamircimDestination.PROFILE -> if (showBusinessApplication) {
                BusinessApplicationScreen(
                    onBack = { showBusinessApplication = false },
                    modifier = Modifier.padding(innerPadding)
                )
            } else {
                AuthScreen(
                    onOpenBusinessApplication = { showBusinessApplication = true },
                    modifier = Modifier.padding(innerPadding)
                )
            }
            // Diğer sekmeler mevcut yer tutucu ekranlarını korur.
            else -> PlaceholderScreen(
                title = selectedDestination.title,
                description = selectedDestination.description,
                iconRes = selectedDestination.iconRes,
                modifier = Modifier.padding(innerPadding)
            )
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
