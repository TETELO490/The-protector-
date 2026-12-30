package com.theprotector.mt5

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.theprotector.mt5.edition.EditionEntryScreen
import com.theprotector.mt5.license.SubscriptionState
import com.theprotector.mt5.service.ProtectorForegroundService
import com.theprotector.mt5.ui.screens.AppLockScreen
import com.theprotector.mt5.ui.screens.FomoScreen
import com.theprotector.mt5.ui.screens.HomeScreen
import com.theprotector.mt5.ui.screens.LiveMonitorScreen
import com.theprotector.mt5.ui.screens.ProtectionScreen
import com.theprotector.mt5.ui.screens.SettingsScreen
import com.theprotector.mt5.ui.screens.SetupPermissionsScreen
import com.theprotector.mt5.ui.theme.EmberAmber
import com.theprotector.mt5.ui.theme.FlameOrange
import com.theprotector.mt5.ui.theme.SafeGreen
import com.theprotector.mt5.ui.theme.SurfaceDark
import com.theprotector.mt5.ui.theme.TextSecondary
import com.theprotector.mt5.ui.theme.TheProtectorTheme
import kotlinx.coroutines.launch

private enum class AppTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Filled.Home),
    MONITOR("MT5 Live", Icons.Filled.MonitorHeart),
    FOMO("FOMO", Icons.Filled.GpsFixed),
    SETTINGS("Settings", Icons.Filled.Settings),
    PROTECTION("Guard", Icons.Filled.Security)
}

class MainActivity : ComponentActivity() {

    private val requestNotificationsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        val app = application as ProtectorApp
        if (!BuildConfig.IS_ADMIN_BUILD && app.licenseManager.isActive()) {
            lifecycleScope.launch {
                app.repository.tick(null)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as ProtectorApp

        setContent {
            TheProtectorTheme {
                EditionEntryScreen(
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
        if (BuildConfig.IS_ADMIN_BUILD) return
        val active = app.licenseManager.evaluateTick().isActive
        lifecycleScope.launch {
            if (active) {
                app.repository.tick(null)
            } else {
                app.repository.forceClearAllOverlaysForExpiredLicense()
            }
        }
    }
}

@Composable
fun ProtectorRootUi(
    app: ProtectorApp,
    subscription: SubscriptionState,
    onOpenSubscription: () -> Unit,
    onRequestNotificationPermission: () -> Unit
) {
    val state by app.repository.uiState.collectAsState()
    val events by app.repository.recentEventsFlow.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()

    var currentTab by remember { mutableStateOf(AppTab.HOME) }
    var showChecklistOverlay by remember { mutableStateOf(false) }
    var appUnlockedThisForeground by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                appUnlockedThisForeground = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val appLockActive = state.appLock.enabled && (state.appLock.hasPin || state.appLock.hasPattern)
    if (appLockActive && !appUnlockedThisForeground) {
        AppLockScreen(
            appLock = state.appLock,
            title = "Unlock The Protector",
            onVerifyPin = { pin -> app.repository.verifyAppLockPinSync(pin) },
            onVerifyPattern = { dots -> app.repository.verifyAppLockPatternSync(dots) },
            getLockoutRemainingSec = { app.repository.getAppLockLockoutRemainingSec() },
            onUnlocked = { appUnlockedThisForeground = true }
        )
        return
    }

    val mustShowSetup = showChecklistOverlay || (!state.testingBypassEnabled && (!state.protectionStarted || !state.permissions.requiredReady))

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // Exact user-provided lion shield image framed completely (not cropped) like preview
        Image(
            painter = painterResource(id = R.drawable.protector_logo),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )
        // Lighter vertical gradient scrim matching preview (0.38 -> 0.20 -> 0.48)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0x61000000),
                            Color(0x33000000),
                            Color(0x7A000000)
                        )
                    )
                )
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
                        protectionStarted = state.protectionStarted,
                        allowBackWithoutPermissions = state.testingBypassEnabled,
                        onBackToApp = { showChecklistOverlay = false },
                        onRequestNotificationRuntime = onRequestNotificationPermission,
                        onStartProtection = {
                            scope.launch {
                                val ok = app.repository.markProtectionStarted()
                                if (ok) {
                                    if (app.licenseManager.isActive() && !state.testingBypassEnabled) {
                                        ProtectorForegroundService.start(app)
                                    }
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
                topBar = {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xD907080B))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.clickable { currentTab = AppTab.HOME }
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.protector_logo),
                                    contentDescription = "The Protector icon",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(BorderStroke(1.dp, Color(0xFF332D22)), RoundedCornerShape(8.dp))
                                )
                                Text(
                                    text = "The Protector 🔥",
                                    color = Color(0xFFF1F5F9),
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Button(
                                onClick = { showChecklistOverlay = true },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = FlameOrange),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Text(
                                    text = "Permissions",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        HorizontalDivider(
                            color = Color(0xFF332D22),
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }
                },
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
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                ) {
                    if (state.testingBypassEnabled) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xF2211A0E))
                                .border(BorderStroke(1.dp, EmberAmber.copy(alpha = 0.6f)))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "TEST BYPASS ON — Logs & locks paused",
                                color = EmberAmber,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Button(
                                onClick = {
                                    scope.launch {
                                        app.repository.setTestingBypass(false)
                                    }
                                },
                                shape = RoundedCornerShape(6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = SafeGreen),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text("Clear", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when (currentTab) {
                        AppTab.HOME -> HomeScreen(
                            state = state,
                            onChooseAccountMode = { mode ->
                                scope.launch {
                                    app.repository.selectAccountMode(mode)
                                }
                            },
                            onOpenSettings = { currentTab = AppTab.SETTINGS },
                            onOpenLive = { currentTab = AppTab.MONITOR },
                            onOpenSetup = { showChecklistOverlay = true }
                        )
                        AppTab.MONITOR -> LiveMonitorScreen(state = state)
                        AppTab.FOMO -> FomoScreen(
                            state = state,
                            onSetFomoProtection = { turnOn, cb ->
                                scope.launch {
                                    val (ok, msg) = app.repository.setFomoProtection(turnOn)
                                    cb(ok, msg)
                                }
                            },
                            onCancelPendingFomoOff = {
                                scope.launch {
                                    app.repository.cancelPendingFomoOff()
                                }
                            },
                            onSaveTier2Setting = { key, value, cb ->
                                scope.launch {
                                    val (ok, msg) = app.repository.saveTier2Setting(key, value)
                                    cb(ok, msg)
                                }
                            },
                            onCancelPendingTier2Setting = { key ->
                                scope.launch {
                                    app.repository.cancelPendingTier2Setting(key)
                                }
                            }
                        )
                        AppTab.SETTINGS -> SettingsScreen(
                            state = state,
                            onSaveTier2Setting = { key, value, cb ->
                                scope.launch {
                                    val (ok, msg) = app.repository.saveTier2Setting(key, value)
                                    cb(ok, msg)
                                }
                            },
                            onCancelPendingTier2Setting = { key ->
                                scope.launch {
                                    app.repository.cancelPendingTier2Setting(key)
                                }
                            },
                            onSaveSessionTimes = { ls, le, ns, ne, cb ->
                                scope.launch {
                                    val (ok, msg) = app.repository.saveSessionTimes(ls, le, ns, ne)
                                    cb(ok, msg)
                                }
                            },
                            onCancelPendingSessionTimes = {
                                scope.launch {
                                    app.repository.cancelPendingSessionTimes()
                                }
                            },
                            onSetAppLockPin = { pin, cb ->
                                scope.launch {
                                    val (ok, msg) = app.repository.setAppLockPin(pin)
                                    cb(ok, msg)
                                }
                            },
                            onSetAppLockPattern = { dots, cb ->
                                scope.launch {
                                    val (ok, msg) = app.repository.setAppLockPattern(dots)
                                    cb(ok, msg)
                                }
                            },
                            onSetAppLockMethod = { method, cb ->
                                scope.launch {
                                    val (ok, msg) = app.repository.setAppLockMethod(method)
                                    cb(ok, msg)
                                }
                            },
                            onSetAppLockEnabled = { enabled, cb ->
                                scope.launch {
                                    val (ok, msg) = app.repository.setAppLockEnabled(enabled)
                                    if (ok && enabled) {
                                        appUnlockedThisForeground = true
                                    }
                                    cb(ok, msg)
                                }
                            },
                            onSetAppLockMt5Enabled = { enabled, cb ->
                                scope.launch {
                                    val (ok, msg) = app.repository.setAppLockMt5Enabled(enabled)
                                    cb(ok, msg)
                                }
                            },
                            onVerifyCurrentPin = { pin -> app.repository.verifyAppLockPinSync(pin) },
                            onVerifyCurrentPattern = { dots -> app.repository.verifyAppLockPatternSync(dots) },
                            onSetMultiAccountModeEnabled = { enabled, cb ->
                                scope.launch {
                                    val (ok, msg) = app.repository.setMultiAccountModeEnabled(enabled)
                                    cb(ok, msg)
                                }
                            },
                            onAddRegisteredAccount = { num, label, riskUsd, cb ->
                                scope.launch {
                                    val (ok, msg) = app.repository.addRegisteredAccount(num, label, riskUsd)
                                    cb(ok, msg)
                                }
                            },
                            onUpdateRegisteredAccountRisk = { num, riskUsd, cb ->
                                scope.launch {
                                    val (ok, msg) = app.repository.updateRegisteredAccountRisk(num, riskUsd)
                                    cb(ok, msg)
                                }
                            },
                            onRemoveRegisteredAccount = { num, cb ->
                                scope.launch {
                                    val (ok, msg) = app.repository.removeRegisteredAccount(num)
                                    cb(ok, msg)
                                }
                            }
                        )
                        AppTab.PROTECTION -> ProtectionScreen(
                            state = state,
                            events = events,
                            subscription = subscription,
                            onOpenSubscription = onOpenSubscription,
                            onOpenPermissions = { showChecklistOverlay = true },
                            onSyncNetworkTime = { onDone ->
                                scope.launch {
                                    val synced = app.repository.syncNetworkTimeNow()
                                    onDone(synced)
                                }
                            },
                            onSaveGuardProtection = { type, turnOn, cb ->
                                scope.launch {
                                    val (ok, msg) = app.repository.saveGuardProtection(type, turnOn)
                                    cb(ok, msg)
                                }
                            },
                            onCancelPendingGuardProtection = { type ->
                                scope.launch {
                                    app.repository.cancelPendingGuardProtection(type)
                                }
                            },
                            onSetTestingBypass = { enabled ->
                                scope.launch {
                                    app.repository.setTestingBypass(enabled)
                                }
                            },
                            onApplyAllPendingNow = { cb ->
                                scope.launch {
                                    val msg = app.repository.applyAllPendingNowForTesting()
                                    cb(msg)
                                }
                            }
                        )
                    }
                    }
                }
            }
        }
    }
}
