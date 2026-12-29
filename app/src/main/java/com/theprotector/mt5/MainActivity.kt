package com.theprotector.mt5

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.theprotector.mt5.service.ProtectorForegroundService
import com.theprotector.mt5.ui.screens.HomeScreen
import com.theprotector.mt5.ui.screens.LiveMonitorScreen
import com.theprotector.mt5.ui.screens.ProtectionScreen
import com.theprotector.mt5.ui.screens.SettingsScreen
import com.theprotector.mt5.ui.screens.SetupPermissionsScreen
import com.theprotector.mt5.ui.theme.FlameOrange
import com.theprotector.mt5.ui.theme.SurfaceDark
import com.theprotector.mt5.ui.theme.TextSecondary
import com.theprotector.mt5.ui.theme.TheProtectorTheme
import kotlinx.coroutines.launch

private enum class AppTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Filled.Home),
    MONITOR("MT5 Live", Icons.Filled.MonitorHeart),
    SETTINGS("Settings", Icons.Filled.Settings),
    PROTECTION("Guard", Icons.Filled.Security)
}

class MainActivity : ComponentActivity() {

    private val requestNotificationsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        val app = application as ProtectorApp
        lifecycleScope.launch {
            app.repository.tick(null)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as ProtectorApp

        setContent {
            TheProtectorTheme {
                ProtectorRootUi(
                    app = app,
                    onRequestNotificationPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            requestNotificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val app = application as ProtectorApp
        lifecycleScope.launch {
            app.repository.tick(null)
        }
    }
}

@Composable
private fun ProtectorRootUi(
    app: ProtectorApp,
    onRequestNotificationPermission: () -> Unit
) {
    val state by app.repository.uiState.collectAsState()
    val events by app.repository.recentEventsFlow.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()

    var currentTab by remember { mutableStateOf(AppTab.HOME) }
    var showChecklistOverlay by remember { mutableStateOf(false) }

    val mustShowSetup = !state.protectionStarted || !state.permissions.requiredReady || showChecklistOverlay

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // Exact user-provided logo image used as app background (not regenerated)
        Image(
            painter = painterResource(id = R.drawable.protector_logo),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        // Light scrim so the golden lion emblem stands out clearly while keeping text sharp
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x52050608))
        )

        if (mustShowSetup) {
            Scaffold(containerColor = Color.Transparent) { padding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                ) {
                    SetupPermissionsScreen(
                        permissions = state.permissions,
                        onRequestNotificationRuntime = onRequestNotificationPermission,
                        onStartProtection = {
                            scope.launch {
                                val ok = app.repository.markProtectionStarted()
                                if (ok) {
                                    ProtectorForegroundService.start(app)
                                    showChecklistOverlay = false
                                }
                            }
                        }
                    )
                }
            }
        } else {
            Scaffold(
                containerColor = Color.Transparent,
                bottomBar = {
                    NavigationBar(containerColor = SurfaceDark) {
                        AppTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = currentTab == tab,
                                onClick = { currentTab = tab },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = FlameOrange,
                                    selectedTextColor = FlameOrange,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary,
                                    indicatorColor = FlameOrange.copy(alpha = 0.14f)
                                )
                            )
                        }
                    }
                }
            ) { padding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                ) {
                    when (currentTab) {
                        AppTab.HOME -> HomeScreen(state = state)
                        AppTab.MONITOR -> LiveMonitorScreen(state = state)
                        AppTab.SETTINGS -> SettingsScreen(
                            state = state,
                            onSavePendingRules = { newRules ->
                                scope.launch {
                                    app.repository.savePendingRulesForTomorrow(newRules)
                                }
                            }
                        )
                        AppTab.PROTECTION -> ProtectionScreen(
                            state = state,
                            events = events,
                            onOpenPermissions = { showChecklistOverlay = true },
                            onSyncNetworkTime = {
                                scope.launch {
                                    app.repository.syncNetworkTimeNow()
                                }
                            },
                            onStartAntiBypassRequest = { reqType ->
                                scope.launch {
                                    app.repository.startAntiBypassRequest(reqType)
                                }
                            },
                            onConfirmSecondStep = { typed, callback ->
                                scope.launch {
                                    val (ok, msg) = app.repository.confirmSecondStepAndOpen5MinWindow(typed)
                                    callback(ok, msg)
                                }
                            },
                            onClearTamperFlag = {
                                scope.launch {
                                    app.repository.clearTamperFlagDuringUnlockWindow()
                                }
                            },
                            onCancelAntiBypass = {
                                scope.launch {
                                    app.repository.cancelAntiBypassAndRelock()
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
