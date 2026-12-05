package id.tuah.accountnest

import android.content.Context
import android.content.SharedPreferences
import androidx.biometric.BiometricManager
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Kunci aplikasi OPSIONAL (koreksi Jimmy 4 Des 10:09): PIN 4–8 digit
 * DAN/ATAU pola 3x3 (keduanya kredensial terpisah yang bisa
 * hidup berdampingan) + biometrik sidik jari (bila perangkat
 * mendukung), HANYA di lapis depan saat membuka aplikasi pertama kali.
 * PIN dan pola disimpan sebagai hash SHA-256 + salt acak — aslinya
 * tidak pernah disimpan. Kunci kini hanya Sidik Jari / PIN / Pola
 * (koreksi Jimmy 4 Des 21:41). TIDAK ada
 * kunci per akun / per grup — buka akun tidak pernah minta biometrik
 * lagi. Default: kunci MATI — pengguna yang menyalakannya sendiri
 * dari menu.
 */
class AppLock(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    val isPinSet: Boolean
        get() = prefs.getString(KEY_PIN_HASH, null) != null

    /** Jenis kunci yang sedang dipakai: "pin" atau "pattern". */
    val lockType: String
        get() = prefs.getString(KEY_LOCK_TYPE, TYPE_PIN) ?: TYPE_PIN

    val isPatternSet: Boolean
        get() = prefs.getString(KEY_PATTERN_HASH, null) != null

    /** Ada kunci apa pun yang sudah diatur (PIN atau pola). */
    val isLockSet: Boolean
        get() = isPinSet || isPatternSet

    var lockEnabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(v) = prefs.edit().putBoolean(KEY_ENABLED, v).apply()

    var biometricEnabled: Boolean
        // default AKTIF: prompt sidik jari otomatis muncul bila
        // perangkat mendukung (perilaku lama). Menu "Sidik Jari:
        // Mati" menulis false dan dihormati maybeAskAppLock.
        get() = prefs.getBoolean(KEY_BIOMETRIC, true)
        set(v) = prefs.edit().putBoolean(KEY_BIOMETRIC, v).apply()

    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = hashSecret(pin, salt)
        // PIN dan Pola adalah DUA kredensial terpisah yang bisa
        // hidup berdampingan (dulu setPin menghapus pola dan sebaliknya,
        // sehingga dialog buka kunci tidak pernah bisa beralih).
        prefs.edit()
            .putString(KEY_PIN_SALT, salt.joinToString("") { "%02x".format(it) })
            .putString(KEY_PIN_HASH, hash)
            .putString(KEY_LOCK_TYPE, TYPE_PIN)
            .apply()
    }

    /** Pola berupa string indeks sel 0-8 (mis. "01258"), minimal 4 titik. */
    fun setPattern(pattern: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = hashSecret(pattern, salt)
        // lihat setPin: pola tidak lagi menghapus PIN.
        prefs.edit()
            .putString(KEY_PATTERN_SALT, salt.joinToString("") { "%02x".format(it) })
            .putString(KEY_PATTERN_HASH, hash)
            .putString(KEY_LOCK_TYPE, TYPE_PATTERN)
            .apply()
    }

    /** Ganti jenis kunci aktif — hanya dipakai bila kredensial jenis
     * itu SUDAH tersimpan (dipakai switch PIN/Pola). */
    fun setLockType(type: String) {
        prefs.edit().putString(KEY_LOCK_TYPE, type).apply()
    }

    /** Hapus kredensial PIN saja (dipakai switch PIN). Bila
     * tidak ada kredensial tersisa, kunci ikut nonaktif. Bila pola
     * masih tersimpan, jenis kunci pindah ke pola. */
    fun clearPin() {
        prefs.edit().remove(KEY_PIN_HASH).remove(KEY_PIN_SALT).apply()
        if (lockType == TYPE_PIN) {
            if (isPatternSet) prefs.edit().putString(KEY_LOCK_TYPE, TYPE_PATTERN).apply()
            else prefs.edit().remove(KEY_LOCK_TYPE).apply()
        }
        if (!isLockSet) lockEnabled = false
    }

    /** Hapus kredensial pola saja (dipakai switch Pola). */
    fun clearPattern() {
        prefs.edit().remove(KEY_PATTERN_HASH).remove(KEY_PATTERN_SALT).apply()
        if (lockType == TYPE_PATTERN) {
            if (isPinSet) prefs.edit().putString(KEY_LOCK_TYPE, TYPE_PIN).apply()
            else prefs.edit().remove(KEY_LOCK_TYPE).apply()
        }
        if (!isLockSet) lockEnabled = false
    }

    // mematikan kunci menghapus SEMUA kredensial + menonaktifkan
    // biometrik (versi lama tidak menghapus flag biometrik).
    fun clearLock() {
        prefs.edit()
            .remove(KEY_PIN_HASH).remove(KEY_PIN_SALT)
            .remove(KEY_PATTERN_HASH).remove(KEY_PATTERN_SALT)
            .remove(KEY_LOCK_TYPE)
            .putBoolean(KEY_ENABLED, false)
            .putBoolean(KEY_BIOMETRIC, false).apply()
    }

    fun checkPin(pin: String): Boolean {
        val saltHex = prefs.getString(KEY_PIN_SALT, null) ?: return false
        val expected = prefs.getString(KEY_PIN_HASH, null) ?: return false
        val salt = saltHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        return hashSecret(pin, salt) == expected
    }

    fun checkPattern(pattern: String): Boolean {
        val saltHex = prefs.getString(KEY_PATTERN_SALT, null) ?: return false
        val expected = prefs.getString(KEY_PATTERN_HASH, null) ?: return false
        val salt = saltHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        return hashSecret(pattern, salt) == expected
    }

    // terima BIOMETRIC_STRONG maupun BIOMETRIC_WEAK.
    // Kunci aplikasi ini hanya memakai sidik jari + PIN / Pola.
    fun canUseBiometric(context: Context): Boolean {
        val mgr = BiometricManager.from(context)
        return mgr.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS ||
            mgr.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    // Cek sidik jari (STRONG) — dipakai untuk status di menu Kunci
    fun canUseFingerprint(context: Context): Boolean {
        return BiometricManager.from(context)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun hashSecret(secret: String, salt: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        val out = digest.digest(secret.toByteArray(Charsets.UTF_8))
        return out.joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val PREFS = "accountnest_lock"
        const val KEY_PIN_HASH = "pin_hash"
        const val KEY_PIN_SALT = "pin_salt"
        const val KEY_ENABLED = "lock_enabled"
        const val KEY_BIOMETRIC = "biometric_enabled"
        const val KEY_LOCK_TYPE = "lock_type"
        const val TYPE_PIN = "pin"
        const val TYPE_PATTERN = "pattern"
        const val KEY_PATTERN_HASH = "pattern_hash"
        const val KEY_PATTERN_SALT = "pattern_salt"
    }
}
