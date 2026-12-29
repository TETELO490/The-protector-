package com.theprotector.mt5.admin

import android.content.Context
import android.util.Base64
import com.theprotector.mt5.license.LicenseCodec
import com.theprotector.mt5.license.LicensePlan
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec

/**
 * ADMIN-ONLY offline ECDSA P-256 signer.
 *
 * SECURITY ISOLATION:
 * This file lives exclusively inside `app/src/admin/java/...`.
 * Gradle NEVER compiles or packages `app/src/admin/` into the `user` flavor APK (`assembleUserDebug` / `assembleUserRelease`).
 * Keep the GitHub repository PRIVATE so nobody else can read this signing key.
 */
object AdminLicenseSigner {

    // ECDSA P-256 (secp256r1) PKCS#8 DER private signing key — matches LicensePublicKey in app/src/main/
    private const val ECDSA_PRIVATE_KEY_PKCS8_BASE64 =
        "MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQgy0VfCe3nvUrNc/E8lCrskQFkKEwuJDWx7VDY8Kg1+zShRANCAATr2JvpK0G9V7OUngCrOrMS1LQeme/F1hYsO0lFew7DNdf3+jW/CpKxMuUyXKsVzcHy86YlDbbAf9jn16Mfc6sM"

    private const val PREFS_NAME = "protector_admin_serial_prefs"
    private const val KEY_LAST_SERIAL = "last_serial"

    private val privateKey: PrivateKey by lazy {
        val der = Base64.decode(ECDSA_PRIVATE_KEY_PKCS8_BASE64, Base64.DEFAULT)
        KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(der))
    }

    data class GeneratedCode(
        val deviceCode: String,
        val planDays: Int,
        val serial: Long,
        val approvalCode: String
    )

    fun generate(context: Context, rawDeviceCode: String, plan: LicensePlan): GeneratedCode {
        val normalizedDevice = LicenseCodec.normalizeDeviceCode(rawDeviceCode)
            ?: throw IllegalArgumentException("Enter a valid Device Code (e.g. PRT-XXXXXX, no 0/O/1/I).")

        val serial = nextUniqueSerial(context)
        val payload = LicenseCodec.canonicalPayload(normalizedDevice, plan.days, serial)

        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(privateKey, SecureRandom())
        signer.update(payload)
        val derSig = signer.sign()
        val rawSig64 = LicenseCodec.derToRaw64(derSig)

        val approvalCode = LicenseCodec.encodeApprovalCode(plan.days, serial, rawSig64)
        return GeneratedCode(
            deviceCode = normalizedDevice,
            planDays = plan.days,
            serial = serial,
            approvalCode = approvalCode
        )
    }

    private fun nextUniqueSerial(context: Context): Long {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val last = prefs.getLong(KEY_LAST_SERIAL, 0L)
        val timeSeed = (System.currentTimeMillis() / 1000L) and 0xFFFFFFFFL
        val next = maxOf(last + 1L, timeSeed).let { if (it <= 0L) 1L else it } and 0xFFFFFFFFL
        prefs.edit().putLong(KEY_LAST_SERIAL, next).apply()
        return next
    }
}
