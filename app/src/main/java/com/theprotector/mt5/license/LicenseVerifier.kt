package com.theprotector.mt5.license

import android.util.Base64
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/**
 * Verifies Approval Codes offline using ONLY the ECDSA P-256 public key.
 * No private key or signing logic exists here.
 */
object LicenseVerifier {

    private val publicKey: PublicKey by lazy {
        val der = Base64.decode(LicensePublicKey.ECDSA_PUBLIC_KEY_SPKI_BASE64, Base64.DEFAULT)
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(der))
    }

    fun verify(deviceCode: String, decoded: LicenseCodec.DecodedApproval): Boolean {
        return try {
            val payload = LicenseCodec.canonicalPayload(deviceCode, decoded.days, decoded.serial)
            val derSig = LicenseCodec.raw64ToDer(decoded.rawSignature64)
            val sig = Signature.getInstance("SHA256withECDSA")
            sig.initVerify(publicKey)
            sig.update(payload)
            sig.verify(derSig)
        } catch (_: Exception) {
            false
        }
    }
}
