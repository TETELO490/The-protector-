package com.theprotector.mt5.edition

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.theprotector.mt5.ProtectorApp
import com.theprotector.mt5.ProtectorRootUi
import com.theprotector.mt5.service.ProtectorForegroundService
import com.theprotector.mt5.ui.screens.SubscriptionScreen

/**
 * USER edition entry point (`com.theprotector.mt5`).
 *
 * Contains ONLY the public-key Subscription gate + full Protector app.
 * NO private signing key, NO signer class, and NO Admin generator screen exist anywhere
 * inside the `user` flavor sourceSet or compiled User APK.
 */
@Composable
fun EditionEntryScreen(
    app: ProtectorApp,
    onRequestNotificationPermission: () -> Unit
) {
    val subscription by app.licenseManager.state.collectAsState()
    var showSubscriptionManager by remember { mutableStateOf(false) }

    // Always require an active Admin-signed Approval Code before the user app can function,
    // even if Temporary Testing Bypass is enabled.
    if (!subscription.isActive || showSubscriptionManager) {
        SubscriptionScreen(
            subscription = subscription,
            onActivateCode = { rawCode ->
                val result = app.licenseManager.activateCode(rawCode)
                if (result.ok) {
                    showSubscriptionManager = false
                    if (app.repository.uiState.value.protectionStarted &&
                        app.repository.uiState.value.permissions.requiredReady
                    ) {
                        ProtectorForegroundService.start(app)
                    }
                }
                result
            },
            onBack = if (subscription.isActive) {
                { showSubscriptionManager = false }
            } else {
                null
            }
        )
    } else {
        ProtectorRootUi(
            app = app,
            subscription = subscription,
            onOpenSubscription = { showSubscriptionManager = true },
            onRequestNotificationPermission = onRequestNotificationPermission
        )
    }
}
