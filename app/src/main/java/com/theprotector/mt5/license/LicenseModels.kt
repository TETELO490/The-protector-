package com.theprotector.mt5.license

enum class LicensePlan(val days: Int, val label: String) {
    DAYS_7(7, "7 Days"),
    DAYS_14(14, "14 Days"),
    DAYS_30(30, "30 Days");

    companion object {
        fun fromDays(days: Int): LicensePlan? = entries.firstOrNull { it.days == days }
    }
}

enum class LicenseStatus {
    NEVER_ACTIVATED,
    ACTIVE,
    EXPIRED,
    TAMPER_EXPIRED
}

data class SubscriptionState(
    val status: LicenseStatus = LicenseStatus.NEVER_ACTIVATED,
    val deviceCode: String = "",
    val planDays: Int = 0,
    val activatedEpochMs: Long = 0L,
    val expiryEpochMs: Long = 0L,
    val daysRemaining: Int = 0,
    val lastSeenEpochMs: Long = 0L,
    val usedSerialCount: Int = 0,
    val statusNote: String = ""
) {
    val isActive: Boolean
        get() = status == LicenseStatus.ACTIVE && expiryEpochMs > 0L
}

data class ActivationResult(
    val ok: Boolean,
    val message: String,
    val state: SubscriptionState
)
