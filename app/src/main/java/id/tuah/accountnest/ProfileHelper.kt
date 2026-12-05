package id.tuah.accountnest

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import java.io.File

/** Operasi sesi WebView per slot (profil "slot_<id>"). */
object ProfileHelper {

    fun isMultiProfileSupported(): Boolean =
        WebViewFeature.isFeatureSupported("MULTI_PROFILE")

    fun webViewDataDir(context: Context): File =
        File(context.applicationInfo.dataDir, "app_webview")

    fun clearProfileData(profileName: String) {
        if (!isMultiProfileSupported()) {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            return
        }
        try {
            ProfileStore.getInstance().getProfile(profileName)?.let { profile ->
                profile.cookieManager.removeAllCookies(null)
                profile.cookieManager.flush()
                profile.webStorage.deleteAllData()
            }
        } catch (_: Exception) {
        }
    }

    fun deleteProfileQuietly(profileName: String) {
        if (!isMultiProfileSupported()) {
            clearProfileData(profileName)
            return
        }
        try {
            ProfileStore.getInstance().deleteProfile(profileName)
        } catch (_: Exception) {
            clearProfileData(profileName)
        }
    }

    /**
     * Reset SEMUA sesi (tombol manual global, I-19b): hapus tiap profil
     * slot, cookies + Web Storage global, lalu hapus isi direktori data
     * WebView. Panggil hanya saat tidak ada WebView yang sedang aktif.
     */
    fun resetAllSessions(context: Context, profileNames: List<String>) {
        for (name in profileNames) {
            deleteProfileQuietly(name)
        }
        try {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
        } catch (_: Exception) {
        }
        try {
            val dir = webViewDataDir(context)
            if (dir.exists()) {
                dir.listFiles()?.forEach { it.deleteRecursively() }
            }
        } catch (_: Exception) {
        }
        try {
            context.cacheDir?.deleteRecursively()
        } catch (_: Exception) {
        }
    }
}
