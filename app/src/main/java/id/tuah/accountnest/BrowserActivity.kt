package id.tuah.accountnest

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Base64
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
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
import java.net.HttpURLConnection
import java.net.URL

/**
 * Browser di dalam slot — SENGAJA dibiarkan sesuai bawaan
 * (koreksi Jimmy 4 Des 10:04: I-09, I-10, I-11, I-12 DIBUANG).
 * WebView + kembali/maju/reload/tutup/keluar-sesi + progress bar +
 * file chooser + unduh file langsung di aplikasi (pemilih "Save as"
 * sistem — REVISI 1.5, Jimmy 6 Des 2026: saat tombol unduh diklik,
 * tampil dulu kartu pilih folder + nama file, baru unduhan dimulai;
 * dulu unduhan dilempar ke aplikasi luar, jadi selalu gagal karena
 * aplikasi luar tidak punya sesi login slot ini).
 * REVISI 1.2 (Jimmy, 6 Des 2026): DownloadManager GAGAL untuk URL
 * blob: (mis. unduhan dari muse.ai) — blob: hanya hidup di memori
 * WebView, DownloadManager sistem tidak bisa membacanya ("Can not
 * handle uri: blob:..."). URL blob: dibaca dari dalam WebView lewat
 * JavaScript (fetch -> base64) lalu disimpan ke folder Download
 * lewat MediaStore — tetap TANPA izin penyimpanan.
 * REVISI 1.3 (Jimmy, 6 Des 2026): 1.2 masih gagal — "Failed to fetch"
 * karena situs langsung revokeObjectURL() sesaat setelah tombol unduh
 * diklik, jadi blob-nya sudah hilang saat fetch jalan. Sekarang tiap
 * halaman dipasangi patch: URL.createObjectURL menyimpan blob-nya,
 * URL.revokeObjectURL ditahan — unduhan membaca blob yang disimpan,
 * bukan fetch ulang.
 * REVISI 1.4 (Jimmy, 6 Des 2026): 1.3 berhasil unduh TAPI nama file
 * jadi "5bc67d42-....bin" — guessFileName mengambil segmen terakhir
 * URL blob: (UUID) + ekstensi dari MIME, karena nama asli hanya ada
 * di atribut download anchor (<a download="nama.apk">) yang tidak
 * sampai ke DownloadListener. Patch sekarang juga merekam nama dari
 * anchor (click/dispatchEvent) dan dari File.name, lalu dipakai
 * sebagai nama file — nama + ekstensi asli TIDAK diubah.
 * REVISI 1.5 (Jimmy, 6 Des 2026): atas permintaan Jimmy, unduhan
 * TIDAK langsung jalan — saat tombol unduh diklik, tampil dulu
 * pemilih "Save as" sistem (SAF ACTION_CREATE_DOCUMENT): pengguna
 * pilih folder, lihat nama file asli, boleh rename, ketuk Simpan —
 * baru unduhan dimulai dan ditulis ke lokasi itu. DownloadManager +
 * MediaStore tidak dipakai lagi; http/https diunduh manual dengan
 * cookie sesi slot, blob: ditulis dari bytes yang sudah dibaca.
 * REVISI 1.6 (Jimmy, 6 Des 2026): file kecil (16 MB) lancar, file
 * besar (100 MB) FORCE CLOSE sebelum pemilih muncul — penyebabnya:
 * 1.5 membaca SELURUH blob ke memori 3x lipat (blob 100 MB +
 * base64 ~133 MB + bytes hasil decode 100 MB = 330 MB+) sehingga
 * heap Android jebol (OOM) sebelum pemilih sempat dibuka. Perbaikan:
 * pemilih tampil DULUAN (nama file ditanyakan dulu ke JS), baru
 * blob dialirkan per potongan 1 MB (slice + FileReader + bridge)
 * langsung ke file tujuan — memori tetap datar berapa pun ukuran
 * file. Jalur http sudah streaming dari 1.5.
 * Tanpa address bar, tanpa tab, tanpa mode desktop / User-Agent
 * switcher, tanpa cari-di-halaman / pull-to-refresh / zoom teks.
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

    // REVISI 1.5: unduhan tertunda — menunggu pengguna memilih lokasi +
    // nama file di pemilih "Save as" sistem (SAF), baru unduhan dimulai.
    private var pendingDownload: PendingDownload? = null
    // REVISI 1.6: stream tujuan unduhan blob (dibuka setelah pengguna
    // memilih lokasi) + Uri-nya (untuk menghapus file setengah jadi
    // bila streaming gagal di tengah jalan).
    private var pendingOut: java.io.OutputStream? = null
    private var pendingUri: Uri? = null

    private data class PendingDownload(
        val kind: Kind,
        val url: String,
        val userAgent: String,
        val cookie: String?,
        val mimeType: String,
        val fileName: String,
        val bytes: ByteArray? = null,
    ) {
        enum class Kind { HTTP, BLOB }
    }

    private val createDocumentLauncher: ActivityResultLauncher<String> =
        registerForActivityResult(ActivityResultContracts.CreateDocument()) { uri ->
            onSaveLocationPicked(uri)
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
        settings.userAgentString = settings.userAgentString + " AccountNest/1.7"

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
                // REVISI 1.3: pasang penangkap blob — situs seperti muse.ai
                // membuat blob lalu langsung revokeObjectURL() sesaat
                // setelah tombol unduh diklik, sehingga fetch(blob:) di
                // downloadBlobViaJs selalu "Failed to fetch". Patch ini
                // menyimpan blob-nya dan menahan revoke sampai unduhan selesai.
                injectBlobPatch(view)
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
        // REVISI 1.2: jembatan JavaScript untuk unduhan blob: — blob
        // hanya bisa dibaca dari dalam WebView (lihat downloadBlobViaJs).
        webView.addJavascriptInterface(BlobDownloadBridge(), "AccountNestBlob")
        // REVISI 1.1/1.5 (Jimmy, 6 Des 2026): unduhan JANGAN dilempar ke
        // aplikasi luar — aplikasi luar tidak punya sesi login slot ini,
        // jadi tombol unduh di WebView selalu gagal. Unduh di dalam
        // aplikasi: tampilkan pemilih "Save as" (pilih folder + nama
        // file), baru unduh dimulai dengan cookie sesi slot ini.
        webView.setDownloadListener(DownloadListener { downloadUrl, userAgent, contentDisposition, mimeType, _ ->
            downloadFile(downloadUrl, userAgent, contentDisposition, mimeType)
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

    /**
     * Unduh file dari WebView — REVISI 1.5: TIDAK langsung mengunduh.
     * Saat tombol unduh diklik, tampilkan dulu pemilih "Save as"
     * sistem: pengguna pilih folder, lihat nama file asli, boleh
     * rename, ketuk Simpan — baru unduhan dimulai ke lokasi itu.
     * Cookie diambil dari profil slot ini (bukan CookieManager global,
     * karena tiap slot punya profil + cookie sendiri) — tanpa cookie,
     * unduhan di balik login gagal.
     */
    private fun downloadFile(url: String, userAgent: String, contentDisposition: String, mimeType: String) {
        if (url.startsWith("blob:")) {
            downloadBlobViaJs(url, contentDisposition, mimeType)
            return
        }
        if (url.startsWith("data:")) {
            try {
                val base64 = url.substringAfter(",", "")
                val bytes = Base64.decode(base64, Base64.DEFAULT)
                askSaveLocation(
                    PendingDownload(
                        PendingDownload.Kind.BLOB, "", "", null, mimeType,
                        URLUtil.guessFileName(url, contentDisposition, mimeType), bytes,
                    ),
                )
            } catch (e: Exception) {
                Toast.makeText(this, "Unduhan gagal: ${e.message}", Toast.LENGTH_LONG).show()
            }
            return
        }
        val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
        val cookie = if (multiProfile) {
            ProfileStore.getInstance().getProfile(profileName)?.cookieManager?.getCookie(url)
                ?: CookieManager.getInstance().getCookie(url)
        } else {
            CookieManager.getInstance().getCookie(url)
        }
        askSaveLocation(
            PendingDownload(PendingDownload.Kind.HTTP, url, userAgent, cookie, mimeType, fileName),
        )
    }

    /** Tampilkan pemilih "Save as" sistem untuk unduhan yang tertunda. */
    private fun askSaveLocation(pending: PendingDownload) {
        pendingDownload = pending
        try {
            createDocumentLauncher.launch(pending.fileName)
        } catch (e: Exception) {
            pendingDownload = null
            Toast.makeText(this, "Tidak bisa membuka pemilih penyimpanan: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    /** Pengguna sudah memilih lokasi + nama file (atau membatalkan). */
    private fun onSaveLocationPicked(uri: Uri?) {
        val pending = pendingDownload ?: return
        if (uri == null) {
            pendingDownload = null
            Toast.makeText(this, "Unduhan dibatalkan", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(this, "Mengunduh…", Toast.LENGTH_SHORT).show()
        if (pending.kind == PendingDownload.Kind.BLOB) {
            val bytes = pending.bytes
            if (bytes != null) {
                // URL data: — bytes sudah ada di memori, tulis langsung.
                pendingDownload = null
                Thread {
                    val savedName = displayNameOf(uri) ?: pending.fileName
                    val error: String? = try {
                        contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                            ?: throw IllegalStateException("tidak bisa menulis file")
                        null
                    } catch (e: Exception) {
                        e.message
                    }
                    runOnUiThread {
                        if (error == null) {
                            Toast.makeText(this, "Tersimpan: $savedName", Toast.LENGTH_LONG).show()
                        } else {
                            Toast.makeText(this, "Unduhan gagal: $error", Toast.LENGTH_LONG).show()
                        }
                    }
                }.start()
                return
            }
            // URL blob: — dialirkan per potongan 1 MB (startBlobStream).
            // pendingDownload JANGAN di-null dulu, dipakai sampai
            // streaming selesai (onBlobDone) atau gagal (onBlobError).
            try {
                pendingOut = contentResolver.openOutputStream(uri)
                    ?: throw IllegalStateException("tidak bisa menulis file")
                pendingUri = uri
                startBlobStream(pending)
            } catch (e: Exception) {
                pendingDownload = null
                Toast.makeText(this, "Unduhan gagal: ${e.message}", Toast.LENGTH_LONG).show()
            }
            return
        }
        pendingDownload = null
        Thread {
            val savedName = displayNameOf(uri) ?: pending.fileName
            val error: String? = try {
                downloadHttpToUri(pending, uri)
            } catch (e: Exception) {
                e.message
            }
            runOnUiThread {
                if (error == null) {
                    Toast.makeText(this, "Tersimpan: $savedName", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this, "Unduhan gagal: $error", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    /**
     * Unduh URL http/https ke Uri hasil pemilih "Save as" — manual
     * dengan HttpURLConnection (User-Agent + cookie sesi slot),
     * streaming supaya file besar tidak memenuhi memori.
     * Mengembalikan null bila sukses, atau pesan error bila gagal.
     */
    private fun downloadHttpToUri(pending: PendingDownload, uri: Uri): String? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(pending.url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 30_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", pending.userAgent)
                if (!pending.cookie.isNullOrEmpty()) setRequestProperty("Cookie", pending.cookie)
            }
            val code = connection.responseCode
            if (code !in 200..299) return "server menjawab HTTP $code"
            contentResolver.openOutputStream(uri)?.use { out ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(8192)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        out.write(buffer, 0, read)
                    }
                }
            } ?: return "tidak bisa menulis file"
            null
        } catch (e: Exception) {
            e.message
        } finally {
            connection?.disconnect()
        }
    }

    /** Nama file yang dipilih pengguna di pemilih "Save as". */
    private fun displayNameOf(uri: Uri): String? {
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * REVISI 1.3/1.4: pasang penangkap blob di halaman — simpan setiap blob
     * yang dibuat URL.createObjectURL, dan tahan revokeObjectURL supaya
     * blob tetap hidup sampai unduhan selesai dibaca. Dipasang sekali
     * per dokumen (flag __accountNestBlobPatched); navigasi SPA tidak
     * menghapusnya karena window yang sama tetap dipakai.
     * REVISI 1.4: rekam juga NAMA ASLI file — dari File.name (bila blob
     * dibuat dari File) dan dari atribut download anchor saat diklik
     * (<a download="nama.apk">), karena DownloadListener tidak menerima
     * nama itu. Tanpa ini nama file jadi UUID + .bin.
     */
    private fun injectBlobPatch(view: WebView) {
        val js = "(function(){" +
            "if(window.__accountNestBlobPatched)return;" +
            "window.__accountNestBlobPatched=true;" +
            "window.__blobMap={};" +
            "window.__blobFileNames={};" +
            "var origCreate=URL.createObjectURL.bind(URL);" +
            "URL.createObjectURL=function(blob){" +
            "var url=origCreate(blob);" +
            "try{window.__blobMap[url]=blob;" +
            "if(blob&&blob.name){window.__blobFileNames[url]=blob.name;}" +
            "var keys=Object.keys(window.__blobMap);" +
            "if(keys.length>20){var old=keys[0];delete window.__blobMap[old];delete window.__blobFileNames[old];}}" +
            "catch(e){};" +
            "return url;};" +
            "URL.revokeObjectURL=function(url){};" +
            "var recordAnchor=function(a){" +
            "try{if(a&&a.download&&a.href){window.__blobFileNames[a.href]=a.download;}}catch(e){}};" +
            "var origClick=HTMLAnchorElement.prototype.click;" +
            "HTMLAnchorElement.prototype.click=function(){recordAnchor(this);return origClick.call(this);};" +
            "var origDispatch=HTMLAnchorElement.prototype.dispatchEvent;" +
            "HTMLAnchorElement.prototype.dispatchEvent=function(ev){" +
            "try{if(ev&&ev.type==='click'){recordAnchor(this);}}catch(e){};" +
            "return origDispatch.call(this,ev);};" +
            "})();"
        view.evaluateJavascript(js, null)
    }

    /**
     * REVISI 1.2/1.3: unduh URL blob: — blob hanya hidup di memori WebView,
     * jadi dibaca dari dalam halaman lewat JavaScript (blob yang disimpan
     * patch injectBlobPatch) lalu dikirim balik ke aplikasi lewat
     * JavascriptInterface.
     * REVISI 1.6: pemilih "Save as" tampil DULUAN — nama file ditanyakan
     * dulu ke JS (tanpa membaca isi blob), baru setelah pengguna memilih
     * lokasi, blob dialirkan per potongan 1 MB (startBlobStream). Kalau
     * isi blob dibaca dulu seperti 1.5, file 100 MB memenuhi memori 3x
     * lipat dan aplikasi force close sebelum pemilih muncul.
     */
    private fun downloadBlobViaJs(url: String, contentDisposition: String, mimeType: String) {
        val fallbackName = URLUtil.guessFileName(url, contentDisposition, mimeType)
        val esc = { s: String -> s.replace("\\", "\\\\").replace("'", "\\'") }
        webView.evaluateJavascript(
            "(window.__blobFileNames&&window.__blobFileNames['${esc(url)}'])||''",
        ) { raw ->
            var name = raw?.trim().orEmpty()
            if (name.length >= 2 && name.startsWith("\"") && name.endsWith("\"")) {
                name = name.substring(1, name.length - 1).replace("\\\"", "\"").replace("\\\\", "\\")
            }
            if (name.isEmpty() || name == "null") name = fallbackName
            askSaveLocation(
                PendingDownload(PendingDownload.Kind.BLOB, url, "", null, mimeType, name),
            )
        }
    }

    /**
     * REVISI 1.6: alirkan blob ke file tujuan per potongan 1 MB —
     * blob.slice + FileReader.readAsDataURL per potongan, tiap potongan
     * dikirim lewat bridge (onBlobChunk) dan langsung ditulis ke stream.
     * Memori tetap datar berapa pun ukuran file (bukan 3x ukuran file
     * seperti base64 sekali jalan di 1.5).
     */
    private fun startBlobStream(pending: PendingDownload) {
        val esc = { s: String -> s.replace("\\", "\\\\").replace("'", "\\'") }
        val js = "(function(){" +
            "var url='${esc(pending.url)}';" +
            "var CHUNK=1048576;" +
            "var fail=function(m){window.AccountNestBlob.onBlobError(m);};" +
            "var stream=function(blob){" +
            "var total=blob.size,index=0;" +
            "var next=function(){" +
            "if(index*CHUNK>=total){window.AccountNestBlob.onBlobDone();return;};" +
            "var slice=blob.slice(index*CHUNK,Math.min((index+1)*CHUNK,total));" +
            "var reader=new FileReader();" +
            "reader.onloadend=function(){" +
            "var last=(index+1)*CHUNK>=total;" +
            "window.AccountNestBlob.onBlobChunk(reader.result);" +
            "index++;" +
            "if(!last){next();}else{window.AccountNestBlob.onBlobDone();}};" +
            "reader.onerror=function(){fail('FileReader gagal membaca blob')};" +
            "reader.readAsDataURL(slice);};" +
            "next();};" +
            "if(window.__blobMap&&window.__blobMap[url]){" +
            "var b=window.__blobMap[url];delete window.__blobMap[url];stream(b);}" +
            "else{fetch(url).then(function(r){return r.blob();}).then(stream)" +
            ".catch(function(e){fail(e.message);});}" +
            "})();"
        webView.evaluateJavascript(js, null)
    }

    /** Jembatan JavaScript untuk streaming unduhan blob: (lihat startBlobStream). */
    private inner class BlobDownloadBridge {
        /** Satu potongan 1 MB (data: URL base64) — langsung tulis ke file. */
        @JavascriptInterface
        fun onBlobChunk(dataUrl: String) {
            try {
                val out = pendingOut ?: return
                val bytes = Base64.decode(dataUrl.substringAfter(",", ""), Base64.DEFAULT)
                out.write(bytes)
            } catch (e: Exception) {
                onBlobError(e.message ?: "gagal menulis potongan file")
            }
        }

        /** Semua potongan sudah terkirim — tutup file, beri tahu pengguna. */
        @JavascriptInterface
        fun onBlobDone() {
            val name = pendingDownload?.fileName.orEmpty()
            try {
                pendingOut?.flush()
                pendingOut?.close()
            } catch (_: Exception) {
            }
            pendingOut = null
            pendingUri = null
            pendingDownload = null
            runOnUiThread {
                Toast.makeText(this@BrowserActivity, "Tersimpan: $name", Toast.LENGTH_LONG).show()
            }
        }

        @JavascriptInterface
        fun onBlobError(message: String) {
            try {
                pendingOut?.close()
            } catch (_: Exception) {
            }
            pendingOut = null
            // Hapus file setengah jadi supaya tidak mengira unduhan berhasil.
            try {
                pendingUri?.let { contentResolver.delete(it, null, null) }
            } catch (_: Exception) {
            }
            pendingUri = null
            pendingDownload = null
            runOnUiThread {
                Toast.makeText(this@BrowserActivity, "Unduhan gagal: $message", Toast.LENGTH_LONG).show()
            }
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
