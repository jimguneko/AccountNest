package id.tuah.accountnest

/**
 * I-14: pemblokir pelacak & iklan ringan, OPSIONAL per slot.
 * Default mati (Slot.blockTrackers = false) supaya login tidak rusak;
 * pengguna yang menyalakannya sendiri di dialog edit slot.
 * Hanya memblokir host pelacak/iklan yang sudah dikenal — bukan seluruh
 * domain layanan (mis. facebook.com tetap jalan; yang diblokir hanya
 * subdomain pelacaknya seperti connect.facebook.net). Bila situs mogok,
 * matikan lagi per slot.
 */
object TrackerBlocker {

    private val BLOCKED_SUFFIXES = listOf(
        // Iklan
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "ads.yahoo.com",
        "adsystem.com",
        "adnxs.com",
        "criteo.com",
        "taboola.com",
        "outbrain.com",
        // Analitik / pelacak
        "google-analytics.com",
        "googletagmanager.com",
        "googletagservices.com",
        "analytics.google.com",
        "hotjar.com",
        "mixpanel.com",
        "segment.io",
        "amplitude.com",
        "matomo.org",
        // Pelacak sosial (bukan domain loginnya)
        "connect.facebook.net",
        "facebook.com/tr",
        "platform.twitter.com",
        "analytics.twitter.com",
        "ads.linkedin.com",
        "px.ads.linkedin.com",
        "analytics.tiktok.com",
        "business-api.tiktok.com",
        // Lainnya
        "scorecardresearch.com",
        "quantserve.com",
        "crashlytics.com",
        "app-measurement.com",
    )

    fun shouldBlock(url: String): Boolean {
        val host = try {
            android.net.Uri.parse(url).host?.lowercase().orEmpty()
        } catch (_: Exception) {
            return false
        }
        if (host.isEmpty()) return false
        return BLOCKED_SUFFIXES.any { suffix ->
            host == suffix || host.endsWith(".$suffix") || url.lowercase().contains(suffix)
        }
    }
}
