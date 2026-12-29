package com.theprotector.mt5.license

/**
 * PUBLIC verification key ONLY (ECDSA P-256 / secp256r1, X.509 SubjectPublicKeyInfo DER, Base64).
 *
 * Safe to include in the User APK — it can ONLY verify signatures and CANNOT generate codes.
 * The matching private signing key exists EXCLUSIVELY inside the `admin` Gradle flavor sourceSet
 * (`app/src/admin/`), which is NEVER compiled or packaged into the `user` APK.
 */
object LicensePublicKey {
    const val ECDSA_PUBLIC_KEY_SPKI_BASE64: String =
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE69ib6StBvVezlJ4AqzqzEtS0HpnvxdYWLDtJRXsOwzXX9/o1vwqSsTLlMlyrFc3B8vOmJQ22wH/Y59ejH3OrDA=="
}
