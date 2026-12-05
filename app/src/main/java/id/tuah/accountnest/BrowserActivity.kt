package id.tuah.accountnest

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.webkit.DownloadListener
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import id.tuah.accountnest.UiFont.setScaledSize
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Browser di dalam slot — SENGAJA dibiarkan sesuai bawaan
 * (koreksi Jimmy 4 Des 10:04: I-09, I-10, I-11, I-12 DIBUANG).
 * WebView + kembali/maju/reload/tutup/keluar-sesi + progress bar +
 * file chooser + download dilempar ke aplikasi luar. Tanpa address bar,
 * tanpa tab, tanpa mode desktop / User-Agent switcher, tanpa download
 * manager internal, tanpa cari-di-halaman / pull-to-refresh / zoom teks.
 * Yang DITAMBAH (semua SETUJU Jimmy):
 * I-13 Safe Browsing + HTTPS-only + tolak SSL error,
 * I-14 blokir pelacak per slot, I-15 upload multi-file + kamera,
 * I-16 login passkey (WebAuthn), I-20 peringatan password beda domain,
 * I-40 proxy per slot (diterapkan saat slot dibuka, dibersihkan saat
 * ditutup — ProxyController bekerja di level aplikasi).
 */
class BrowserActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar

    private var slotId: Long = 0L
    private var slotTitle: String = ""
    private var slotUrl: String = ""
    private var slotHost: String = ""
    private var profileName: String = ""
    private var multiProfile: Boolean = false
    private var blockTrackers: Boolean = false
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var cameraUri: Uri? = null

    private val fileChooserLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val cb = filePathCallback ?: return@registerForActivityResult
            var results: Array<Uri>? = null
            if (result.resultCode == RESULT_OK && result.data != null) {
                val data = result.data!!
                val clip = data.clipData
                if (clip != null && clip.itemCount > 0) {
                    val list = mutableListOf<Uri>()
                    for (i in 0 until clip.itemCount) {
                        clip.getItemAt(i).uri?.let { list.add(it) }
                    }
                    if (list.isNotEmpty()) results = list.toTypedArray()
                } else if (data.data != null) {
                    results = arrayOf(data.data!!)
                }
            }
            cb.onReceiveValue(results)
            filePathCallback = null
        }

    private val takePictureLauncher: ActivityResultLauncher<Uri> =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
            val cb = filePathCallback ?: return@registerForActivityResult
            cb.onReceiveValue(if (ok) cameraUri?.let { arrayOf(it) } else null)
            filePathCallback = null
        }

    private val cameraPermissionLauncher: ActivityResultLauncher<String> =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) launchCamera() else {
                filePathCallback?.onReceiveValue(null)
                filePathCallback = null
                Toast.makeText(this, "Izin kamera ditolak — pilih berkas saja.", Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        // tema UI yang sama dengan MainActivity, dipasang
        // sebelum super.onCreate supaya toolbar + peringatan mengikuti
        // palet yang dipilih.
        setTheme(UiTheme.resId(SlotRepository(this).uiTheme))
        super.onCreate(savedInstanceState)
        // Android 12+ / target 36: edge-to-edge wajib — konten tidak
        // boleh tertutup status bar / navigation bar.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_browser)
        val browserToolbar = findViewById<androidx.appcompat.widget.Toolbar>(R.id.browserToolbar)
        setSupportActionBar(browserToolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        slotId = intent.getLongExtra(EXTRA_ID, 0L)
        val name = intent.getStringExtra(EXTRA_NAME).orEmpty()
        val label = intent.getStringExtra(EXTRA_LABEL).orEmpty()
        slotUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
        slotHost = try {
            Uri.parse(slotUrl).host?.lowercase().orEmpty()
        } catch (_: Exception) {
            ""
        }
        blockTrackers = intent.getBooleanExtra(EXTRA_BLOCK_TRACKERS, false)
        profileName = "slot_$slotId"
        slotTitle = if (label.isNotEmpty()) "$name — $label" else name
        supportActionBar?.title = slotTitle
        supportActionBar?.subtitle = "Profil: $profileName"
        // judul toolbar browser (navy, putih tebal) + ukuran
        // font mengikuti pengaturan Ukuran Font.
        val fontMode = SlotRepository(this).fontSizeMode
        UiFont.applyToolbarTitle(browserToolbar, fontMode)
        findViewById<TextView>(R.id.profileWarning)?.setScaledSize(11f, fontMode)
        findViewById<TextView>(R.id.passwordWarning)?.setScaledSize(11f, fontMode)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        progressBar = findViewById(R.id.progressBar)
        webView = findViewById(R.id.webView)

        multiProfile = WebViewFeature.isFeatureSupported("MULTI_PROFILE")
        if (multiProfile) {
            try {
                ProfileStore.getInstance().getOrCreateProfile(profileName)
                WebViewCompat.setProfile(webView, profileName)
            } catch (_: Exception) {
                multiProfile = false
            }
        }
        if (!multiProfile) {
            val warning = findViewById<TextView>(R.id.profileWarning)
            warning.text = "PERINGATAN: Perangkat / Android System WebView di HP ini belum mendukung profil WebView terpisah (MULTI_PROFILE). Semua slot akan berbagi sesi login yang sama dan akun bisa tercampur. Perbarui \"Android System WebView\" lewat Play Store, lalu coba lagi."
            warning.visibility = View.VISIBLE
        }

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.allowContentAccess = true
        settings.allowFileAccess = false
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.setSupportZoom(true)
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.setSupportMultipleWindows(false)
        settings.mediaPlaybackRequiresUserGesture = false
        settings.userAgentString = settings.userAgentString + " AccountNest/1.0"

        // I-13: Safe Browsing + HTTPS-only (tolak mixed content).
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
            try {
                WebSettingsCompat.setSafeBrowsingEnabled(settings, true)
            } catch (_: Exception) {
            }
        }
        // I-16: login passkey (WebAuthn) di WebView, bila WebView mendukung.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION)) {
            try {
                WebSettingsCompat.setWebAuthenticationSupport(
                    settings,
                    WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_APP,
                )
            } catch (_: Exception) {
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                handleUrl(request.url.toString())

            @Deprecated("Deprecated in Java")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = handleUrl(url)

            // I-14: blokir request ke host pelacak/iklan bila slot mengaktifkannya.
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (blockTrackers && TrackerBlocker.shouldBlock(request.url.toString())) {
                    return WebResourceResponse(
                        "text/plain", "UTF-8",
                        ByteArrayInputStream(ByteArray(0)),
                    )
                }
                return super.shouldInterceptRequest(view, request)
            }

            // I-13: tolak sertifikat SSL yang tidak valid — jangan lanjutkan.
            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                handler.cancel()
                Toast.makeText(
                    this@BrowserActivity,
                    "Koneksi tidak aman — sertifikat situs ini tidak valid. Halaman diblokir.",
                    Toast.LENGTH_LONG,
                ).show()
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                checkPasswordDomain(view)
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progressBar.progress = newProgress
                progressBar.visibility = if (newProgress >= 100) View.GONE else View.VISIBLE
            }

            // I-15: pilih banyak berkas sekaligus, atau ambil foto dari kamera.
            override fun onShowFileChooser(
                view: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams,
            ): Boolean {
                filePathCallback?.onReceiveValue(null)
                filePathCallback = callback
                AlertDialog.Builder(this@BrowserActivity)
                    .setTitle("Upload berkas")
                    .setItems(arrayOf("Pilih berkas (boleh banyak)", "Ambil foto dari kamera", "Batal")) { _, which ->
                        when (which) {
                            0 -> launchFilePicker()
                            1 -> requestCamera()
                            else -> {
                                filePathCallback?.onReceiveValue(null)
                                filePathCallback = null
                            }
                        }
                    }
                    .setOnCancelListener {
                        filePathCallback?.onReceiveValue(null)
                        filePathCallback = null
                    }
                    .show()
                return true
            }
        }
        webView.setDownloadListener(DownloadListener { downloadUrl, _, _, _, _ ->
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl)))
            } catch (_: Exception) {
                Toast.makeText(this, "Tidak ada aplikasi untuk membuka unduhan ini", Toast.LENGTH_SHORT).show()
            }
        })

        // I-40: terapkan proxy slot ini sebelum memuat halaman.
        val proxyType = intent.getIntExtra(EXTRA_PROXY_TYPE, Slot.PROXY_NONE)
        val proxyHost = intent.getStringExtra(EXTRA_PROXY_HOST).orEmpty()
        val proxyPort = intent.getIntExtra(EXTRA_PROXY_PORT, 0)
        ProxyManager.applyProxy(
            proxyType, proxyHost, proxyPort,
            ContextCompat.getMainExecutor(this),
        ) { ok ->
            if (!ok && proxyType != Slot.PROXY_NONE) {
                Toast.makeText(
                    this,
                    "Proxy slot ini tidak bisa diterapkan di WebView HP ini — halaman dibuka tanpa proxy.",
                    Toast.LENGTH_LONG,
                ).show()
            }
            loadSlotUrl()
        }
    }

    private fun loadSlotUrl() {
        if (slotUrl.isEmpty()) return
        // I-13: HTTPS-only — tolak URL http polos.
        if (slotUrl.startsWith("http://")) {
            Toast.makeText(
                this,
                "Diblokir: slot ini memakai http (tidak aman). Ubah URL slot ke https.",
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        webView.loadUrl(slotUrl)
    }

    private fun launchFilePicker() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        try {
            fileChooserLauncher.launch(Intent.createChooser(intent, "Pilih berkas"))
        } catch (_: ActivityNotFoundException) {
            filePathCallback?.onReceiveValue(null)
            filePathCallback = null
        }
    }

    private fun requestCamera() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            launchCamera()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun launchCamera() {
        try {
            val dir = File(cacheDir, "camera").apply { mkdirs() }
            val file = File(dir, "upload_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(this, "${applicationContext.packageName}.fileprovider", file)
            cameraUri = uri
            takePictureLauncher.launch(uri)
        } catch (_: Exception) {
            filePathCallback?.onReceiveValue(null)
            filePathCallback = null
            Toast.makeText(this, "Kamera tidak bisa dibuka.", Toast.LENGTH_SHORT).show()
        }
    }

    // I-20: bila halaman menampilkan kolom password tapi host-nya
    // berbeda dari host layanan slot ini, tampilkan peringatan phishing.
    private fun checkPasswordDomain(view: WebView) {
        if (slotHost.isEmpty()) return
        val js = "(function(){var p=document.querySelector('input[type=password]')!==null;" +
            "return p+'|'+location.host.toLowerCase();})()"
        try {
            view.evaluateJavascript(js) { raw ->
                val cleaned = raw?.trim()?.trim('"').orEmpty()
                val parts = cleaned.split("|")
                if (parts.size == 2 && parts[0] == "true") {
                    val pageHost = parts[1]
                    val warning = findViewById<TextView>(R.id.passwordWarning)
                    warning.visibility = if (pageHost != slotHost) View.VISIBLE else View.GONE
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun handleUrl(url: String): Boolean {
        // I-13: HTTPS-only — navigasi ke http polos diblokir.
        if (url.startsWith("http://")) {
            Toast.makeText(this, "Diblokir: hanya HTTPS yang diizinkan.", Toast.LENGTH_SHORT).show()
            return true
        }
        if (url.startsWith("https://") || url.startsWith("about:") || url.startsWith("data:")) {
            return false
        }
        try {
            val intent = if (url.startsWith("intent:")) {
                Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
            }
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "Tautan ini tidak bisa dibuka di dalam aplikasi", Toast.LENGTH_SHORT).show()
        }
        return true
    }

    // ---------- Menu: kembali / maju / reload / tutup / keluar sesi ----------

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_browser, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                finish()
                true
            }
            R.id.menu_back -> {
                if (webView.canGoBack()) webView.goBack() else finish()
                true
            }
            R.id.menu_forward -> {
                if (webView.canGoForward()) webView.goForward()
                true
            }
            R.id.menu_reload -> {
                webView.reload()
                true
            }
            R.id.menu_close -> {
                finish()
                true
            }
            R.id.menu_logout -> {
                confirmLogout()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun confirmLogout() {
        AlertDialog.Builder(this)
            .setTitle("Keluar sesi?")
            .setMessage("Hapus cookies & data login HANYA untuk slot \"$slotTitle\" (profil $profileName)?\n\nSlot lain tidak terpengaruh. Kamu harus login lagi di slot ini setelahnya.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Keluar sesi") { _, _ -> logoutThisProfile() }
            .show()
    }

    private fun logoutThisProfile() {
        try {
            webView.stopLoading()
            if (multiProfile) {
                ProfileStore.getInstance().getProfile(profileName)?.let { profile: Profile ->
                    profile.cookieManager.removeAllCookies(null)
                    profile.cookieManager.flush()
                    profile.webStorage.deleteAllData()
                }
            } else {
                ProfileHelper.clearProfileData(profileName)
            }
            webView.clearCache(true)
            webView.clearHistory()
            webView.loadUrl("about:blank")
        } catch (_: Exception) {
        }
        Toast.makeText(this, "Sesi slot ini sudah dihapus", Toast.LENGTH_SHORT).show()
        finish()
    }

    override fun onDestroy() {
        // I-40: bersihkan proxy slot ini supaya slot lain tidak ikut memakainya.
        try {
            ProxyManager.clearProxy(ContextCompat.getMainExecutor(this))
        } catch (_: Exception) {
        }
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_ID = "extra_id"
        const val EXTRA_NAME = "extra_name"
        const val EXTRA_LABEL = "extra_label"
        const val EXTRA_URL = "extra_url"
        const val EXTRA_BLOCK_TRACKERS = "extra_block_trackers"
        const val EXTRA_PROXY_TYPE = "extra_proxy_type"
        const val EXTRA_PROXY_HOST = "extra_proxy_host"
        const val EXTRA_PROXY_PORT = "extra_proxy_port"
    }
}
