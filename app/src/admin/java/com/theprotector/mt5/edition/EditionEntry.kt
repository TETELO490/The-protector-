package com.theprotector.mt5.edition

import androidx.compose.runtime.Composable
import com.theprotector.mt5.ProtectorApp
import com.theprotector.mt5.admin.AdminGeneratorScreen

/**
 * ADMIN edition entry point (`com.theprotector.mt5.admin`).
 * Launches the offline ECDSA Approval Code generator directly on the owner's phone.
 */
@Composable
fun EditionEntryScreen(
    app: ProtectorApp,
    onRequestNotificationPermission: () -> Unit
) {
    AdminGeneratorScreen()
}
