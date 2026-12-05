package id.tuah.accountnest

import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import java.util.concurrent.Executor

/**
 * I-40: proxy per slot (HTTP / SOCKS5).
 * Keterbatasan yang jujur: ProxyController WebView bekerja di level
 * aplikasi (bukan per profil WebView) — proxy berlaku selama slot itu
 * dibuka, dan DIBERSIHKAN saat BrowserActivity ditutup, supaya slot
 * lain yang dibuka setelahnya tidak ikut memakai proxy ini. Karena
 * AccountNest memang membuka 1 akun dalam satu waktu (keputusan Jimmy),
 * batasan ini tidak terasa di pemakaian normal.
 * Dukungan SOCKS5 tergantung versi Android System WebView di HP;
 * bila WebView menolak, proxy tidak diterapkan dan pengguna diberi tahu.
 */
object ProxyManager {

    fun isSupported(): Boolean =
        WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)

    /**
     * Terapkan proxy slot. Kembalikan true bila diterapkan / tidak perlu
     * proxy, false bila WebView tidak mendukung / konfigurasi ditolak.
     */
    fun applyProxy(proxyType: Int, proxyHost: String, proxyPort: Int, executor: Executor, onDone: (Boolean) -> Unit) {
        if (proxyType == Slot.PROXY_NONE || proxyHost.isBlank() || proxyPort <= 0) {
            clearProxy(executor) { onDone(true) }
            return
        }
        if (!isSupported()) {
            onDone(false)
            return
        }
        try {
            val scheme = when (proxyType) {
                Slot.PROXY_SOCKS5 -> "socks5"
                else -> "http"
            }
            val proxyUrl = "$scheme://${proxyHost.trim()}:$proxyPort"
            val config = ProxyConfig.Builder()
                .addProxyRule(ProxyConfig.MATCH_ALL_SCHEMES, proxyUrl)
                .build()
            ProxyController.getInstance().setProxyOverride(
                config, executor,
                Runnable { onDone(true) },
            )
        } catch (_: Exception) {
            onDone(false)
        }
    }

    fun clearProxy(executor: Executor, onDone: (() -> Unit)? = null) {
        if (!isSupported()) {
            onDone?.invoke()
            return
        }
        try {
            ProxyController.getInstance().clearProxyOverride(
                executor,
                Runnable { onDone?.invoke() },
            )
        } catch (_: Exception) {
            onDone?.invoke()
        }
    }
}
