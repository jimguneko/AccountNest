package id.tuah.accountnest

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import id.tuah.accountnest.UiFont.setScaledSize
import java.util.concurrent.Executor

class MainActivity : AppCompatActivity(), SlotAdapter.Listener {

    private lateinit var repo: SlotRepository
    private lateinit var appLock: AppLock
    private lateinit var adapter: SlotAdapter
    private lateinit var emptyText: TextView
    private lateinit var slotList: RecyclerView
    private lateinit var chipGroup: ChipGroup
    private lateinit var searchInput: EditText

    private var allSlots = mutableListOf<Slot>()
    private var currentCategory: String? = null // null = Semua
    private var query: String = ""
    private var unlockedThisSession = false
    private var pendingOpenSlotId: Long = -1L
    private var presetCheckDone = false

    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let { writeExport(it) }
    }
    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { readImport(it) }
    }
    // I-39: ekspor daftar layanan (TXT, tanpa sesi).
    private val exportListLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        uri?.let { writeExportList(it) }
    }
    // I-35: izin notifikasi runtime (Android 13+).
    private val notifPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
        SessionReminder.checkAndNotify(this, allSlots)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // tema UI HARUS dipasang SEBELUM super.onCreate supaya
        // seluruh Activity (termasuk decor) memakai palet yang dipilih.
        // SlotRepository hanya butuh applicationContext, jadi aman dibuat
        // sebelum super.onCreate (attach sudah jalan).
        repo = SlotRepository(this)
        appLock = AppLock(this)
        setTheme(UiTheme.resId(repo.uiTheme))
        super.onCreate(savedInstanceState)
        // I-38: terapkan bahasa pilihan sebelum layout dibuat.
        LocaleHelper.apply(repo.locale)
        applyTheme()
        // Android 12+ / target 36: edge-to-edge wajib.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)
        val toolbar = findViewById<androidx.appcompat.widget.Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        // Biru Sporty: judul toolbar putih tebal di atas navy.
        supportActionBar?.title = getString(R.string.app_name)
        UiFont.applyToolbarTitle(toolbar, repo.fontSizeMode)
        // ukuran font interface (default sudah dikecilkan di
        // layout; pengaturan Kecil/Normal/Besar diterapkan di sini).
        applyFontSizes()
        // kotak peringatan bisa ditutup (✕); pilihan tersimpan
        // di pengaturan, tampilkan lagi lewat menu ⋮.
        val warningRow = findViewById<View>(R.id.warningRow)
        if (repo.warningDismissed) warningRow.visibility = View.GONE
        findViewById<View>(R.id.warningDismiss)?.setOnClickListener {
            repo.warningDismissed = true
            warningRow.visibility = View.GONE
        }

        allSlots = repo.loadSlots()
        slotList = findViewById(R.id.slotList)
        adapter = SlotAdapter(this, repo.fontSizeMode)
        slotList.adapter = adapter
        applyLayoutManager()

        emptyText = findViewById(R.id.emptyText)
        chipGroup = findViewById(R.id.categoryChips)
        searchInput = findViewById(R.id.searchInput)
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                query = s.toString().trim().lowercase()
                refresh()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        findViewById<Button>(R.id.addButton).setOnClickListener { showEditDialog(null, false) }
        findViewById<Button>(R.id.refreshButton).setOnClickListener { refresh() }

        // I-32: widget membuka akun langsung lewat extra ini.
        pendingOpenSlotId = intent.getLongExtra(EXTRA_OPEN_SLOT_ID, -1L)

        // I-31: geser kanan = favorit, geser kiri = hapus (konfirmasi).
        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
            override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, t: RecyclerView.ViewHolder): Boolean = false
            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {
                val slot = adapter.getItem(vh.adapterPosition) ?: run { refresh(); return }
                if (direction == ItemTouchHelper.RIGHT) {
                    onToggleFavorite(slot)
                } else {
                    refresh() // kembalikan tampilan dulu; hapus hanya lewat konfirmasi
                    onDelete(slot)
                }
            }
        }).attachToRecyclerView(slotList)

        buildChips()
        refresh()
        maybeAskAppLock()
        checkSessionReminder()
        checkPresetUrlsOnce()
    }

    // I-35: pengingat sesi 30 hari — cek saat aplikasi dibuka.
    private fun checkSessionReminder() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            androidx.core.content.ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            val stale = SessionReminder.checkAndNotify(this, allSlots)
            if (stale.isNotEmpty()) {
                Toast.makeText(
                    this,
                    "${stale.size} akun sudah 30 hari tidak dibuka — sesinya mungkin habis. Cek menu ⋮ → Periksa Sesi Lama.",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    // I-37: beri tahu bila URL preset berubah — sekali per sesi aplikasi.
    private fun checkPresetUrlsOnce() {
        if (presetCheckDone) return
        presetCheckDone = true
        val mismatches = PresetChecker.findMismatches(allSlots)
        if (mismatches.isNotEmpty()) showPresetDialog(mismatches)
    }

    private fun showPresetDialog(mismatches: List<PresetChecker.Mismatch>) {
        val text = mismatches.joinToString("\n") { "• ${it.slot.service}: ${it.slot.url} → ${it.presetUrl}" }
        AlertDialog.Builder(this)
            .setTitle("URL preset berubah?")
            .setMessage(
                "Layanan ini pindah alamat (URL preset berubah):\n\n$text\n\nPerbarui URL slot ke alamat resmi terbaru?",
            )
            .setNegativeButton("Nanti", null)
            .setPositiveButton("Perbarui semua") { _, _ ->
                mismatches.forEach { it.slot.url = it.presetUrl }
                persistAndRefresh()
                Toast.makeText(this, "${mismatches.size} URL diperbarui.", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun showStaleDialog() {
        val stale = SessionReminder.staleSlots(allSlots)
        if (stale.isEmpty()) {
            Toast.makeText(this, "Tidak ada akun yang sudah 30 hari tidak dibuka.", Toast.LENGTH_SHORT).show()
            return
        }
        val text = stale.joinToString("\n") { "• ${it.service} — ${it.label}" }
        AlertDialog.Builder(this)
            .setTitle("Sesi lama (30 hari tidak dibuka)")
            .setMessage("Akun-akun ini mungkin sudah logout:\n\n$text\n\nBuka satu-satu untuk cek loginnya.")
            .setPositiveButton("Tutup", null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        maybeAskAppLock()
    }

    // ---------- Kunci aplikasi ----------

    // prompt biometrik otomatis hanya bila sidik jari
    // diaktifkan (menu "Sidik Jari: Nyala") DAN perangkat mendukung.
    // Default aktif (AppLock.biometricEnabled default true), jadi
    // perilaku lama tidak berubah bagi Jimmy; tapi toggle
    // "Sidik Jari: Mati" kini benar-benar mematikan prompt otomatis
    // (versi lama mengabaikan flag ini, jadi toggle itu tidak berpengaruh).
    private fun maybeAskAppLock() {
        if (!appLock.lockEnabled || !appLock.isLockSet || unlockedThisSession) {
            openPendingSlot()
            return
        }
        if (appLock.biometricEnabled && appLock.canUseBiometric(this)) {
            showBiometricPrompt(
                onOk = { unlockedThisSession = true; openPendingSlot() },
                onFallback = { showPinDialog { unlockedThisSession = true; openPendingSlot() } },
            )
        } else {
            showPinDialog { unlockedThisSession = true; openPendingSlot() }
        }
    }

    // I-32: widget meminta satu akun dibuka langsung setelah kunci (bila ada) terbuka.
    private fun openPendingSlot() {
        if (pendingOpenSlotId <= 0) return
        val slot = allSlots.firstOrNull { it.id == pendingOpenSlotId }
        pendingOpenSlotId = -1L
        slot?.let { onOpen(it) }
    }

    // dialog buka kunci menampilkan input SESUAI jenis kunci
    // yang diatur: PIN = kolom angka, Pola = grid pola 3x3. Semua
    // visibilitas + handler dipasang SEBELUM dialog.show().
    // Versi lama memasangnya di OnShowListener (setelah dialog tampil), sehingga
    // di sebagian perangkat grid pola terukur 0 dan sentuhan tidak
    // pernah tercatat — pola "tidak berfungsi sama sekali".
    private fun showPinDialog(onOk: () -> Unit) {
        // dialog buka kunci PERTAMA-BUKA (laporan Jimmy 4 Des
        // 22:53): PIN dan Pola adalah DUA kredensial terpisah yang bisa
        // hidup berdampingan, jadi dialog ini bisa beralih metode:
        // mode PIN (kolom angka + tombol "Pakai Pola" yang JELAS di
        // bawah kolom PIN, di atas tombol Biometrik) dan mode pola
        // (grid 3x3 titik kontras tinggi + tombol "Pakai PIN").
        // Bila metode yang diminta belum diatur, tombolnya mengarahkan
        // ke Atur PIN / Atur Pola, dan setelah berhasil diatur maka
        // kunci langsung terbuka (onOk).
        val startPattern = (appLock.lockType == AppLock.TYPE_PATTERN && appLock.isPatternSet) ||
            (!appLock.isPinSet && appLock.isPatternSet)
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_pin, null)
        val input = view.findViewById<EditText>(R.id.pinInput)
        val error = view.findViewById<TextView>(R.id.pinError)
        val patternView = view.findViewById<PatternLockView>(R.id.patternView)
        val patternHint = view.findViewById<TextView>(R.id.patternHint)
        val btnBio = view.findViewById<Button>(R.id.btnBiometric)
        val btnUsePattern = view.findViewById<Button>(R.id.btnUsePattern)
        val btnUsePin = view.findViewById<Button>(R.id.btnUsePin)
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (startPattern) "Gambar Pola" else "Masukkan PIN")
            .setView(view)
            .setCancelable(false)
            .setPositiveButton("Buka", null)
            .setNegativeButton("Tutup aplikasi") { _, _ -> finishAffinity() }
            .create()
        var isPatternMode = startPattern
        fun showMode(pattern: Boolean) {
            isPatternMode = pattern
            dialog.setTitle(if (pattern) "Gambar Pola" else "Masukkan PIN")
            error.visibility = View.GONE
            if (pattern) {
                input.visibility = View.GONE
                patternHint.visibility = View.VISIBLE
                patternHint.text = "Gambar pola yang sudah diatur."
                patternView.visibility = View.VISIBLE
                patternView.clearPattern()
                btnUsePattern.visibility = View.GONE
                btnUsePin.visibility = if (appLock.isPinSet) View.VISIBLE else View.GONE
                dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.visibility = View.GONE
            } else {
                input.visibility = View.VISIBLE
                patternHint.visibility = View.GONE
                patternView.visibility = View.GONE
                btnUsePin.visibility = View.GONE
                btnUsePattern.visibility = View.VISIBLE
                input.text?.clear()
                dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.visibility = View.VISIBLE
            }
        }
        // Handler pola dipasang SEBELUM dialog.show() (pelajaran:
        // grid yang dipasangi handler sesudah tampil bisa terukur 0
        // sehingga sentuhan tidak tercatat).
        patternView.onPatternComplete = { pattern ->
            if (pattern.length < 4) {
                error.visibility = View.VISIBLE
                error.text = "Pola minimal 4 titik."
            } else if (appLock.checkPattern(pattern)) {
                dialog.dismiss()
                onOk()
            } else {
                error.visibility = View.VISIBLE
                error.text = "Pola salah, coba lagi."
            }
        }
        btnUsePattern.setOnClickListener {
            if (appLock.isPatternSet) {
                showMode(true)
            } else {
                dialog.dismiss()
                showSetPatternDialog(onSet = onOk)
            }
        }
        btnUsePin.setOnClickListener {
            if (appLock.isPinSet) {
                showMode(false)
            } else {
                dialog.dismiss()
                showSetPinInput(onSet = onOk)
            }
        }
        // SATU tombol "Biometrik" saja: membuka prompt
        // biometrik sistem (sidik jari). Tidak ada tombol per
        // jenis biometrik.
        if (appLock.canUseBiometric(this)) {
            btnBio.visibility = View.VISIBLE
            btnBio.setOnClickListener {
                dialog.dismiss()
                showBiometricPrompt(
                    onOk = onOk,
                    onFallback = { showPinDialog(onOk) },
                )
            }
        }
        dialog.setOnShowListener {
            styleLockDialogButtons(dialog)
            showMode(isPatternMode)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
                if (appLock.checkPin(input.text.toString())) {
                    dialog.dismiss()
                    onOk()
                } else {
                    error.visibility = View.VISIBLE
                    error.text = "PIN salah, coba lagi."
                }
            }
        }
        dialog.show()
    }

    // tombol dialog kunci oranye + teks putih tebal (tema
    // tombol dialog kunci memakai aksen tema + teks appOnAccent
    // (dulu oranye + putih tetap — di tema beraksen terang teks putih
    // tidak terbaca). Sebelumnya tombol memakai warna default yang di
    // mode gelap jadi biru gelap di atas abu-abu, hampir tak terbaca
    // (screenshot Jimmy 4 Des 19:56).
    private fun styleLockDialogButtons(dialog: AlertDialog) {
        val accent = themeColor(R.attr.colorSecondary)
        val onAccent = themeColor(R.attr.appOnAccent)
        listOf(
            AlertDialog.BUTTON_POSITIVE,
            AlertDialog.BUTTON_NEGATIVE,
            AlertDialog.BUTTON_NEUTRAL,
        ).forEach { which ->
            dialog.getButton(which)?.apply {
                setBackgroundColor(accent)
                setTextColor(onAccent)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }
        }
    }

    // authenticator gabungan STRONG|WEAK (default) dan
    // subtitle NETRAL "Gunakan biometrik perangkat". Prompt otomatis
    // saat buka aplikasi tetap gabungan (sidik jari sudah berfungsi,
    // jangan diubah).
    private fun showBiometricPrompt(
        onOk: () -> Unit,
        onFallback: () -> Unit,
        authenticators: Int = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK,
        title: String = "Buka AccountNest Ultimate",
        subtitle: String = "Gunakan biometrik perangkat",
    ) {
        val executor: Executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(this, executor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onOk()
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                // semua jalan keluar dari prompt biometrik
                // (termasuk "Pakai PIN" / batal) kembali ke dialog PIN,
                // supaya pengguna tidak terjebak di layar terkunci tanpa
                // dialog apa pun.
                if (!isFinishing && !isDestroyed) onFallback()
            }
            override fun onAuthenticationFailed() {}
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(authenticators)
            // tombol fallback mengikuti jenis kunci yang aktif.
            .setNegativeButtonText(if (appLock.lockType == AppLock.TYPE_PATTERN) "Pakai Pola" else "Pakai PIN")
            .build()
        prompt.authenticate(info)
    }

    // ---------- Tema / tampilan ----------

    // terapkan pengaturan Ukuran Font ke teks layar utama
    // (ukuran dasar di layout sudah dikecilkan).
    private fun applyFontSizes() {
        val mode = repo.fontSizeMode
        findViewById<TextView>(R.id.taglineText)?.setScaledSize(12f, mode)
        findViewById<TextView>(R.id.hintText)?.setScaledSize(10f, mode)
        findViewById<TextView>(R.id.warningText)?.setScaledSize(11f, mode)
        findViewById<EditText>(R.id.searchInput)?.setScaledSize(14f, mode)
        findViewById<Button>(R.id.addButton)?.setScaledSize(15f, mode)
    }

    private fun applyTheme() {
        val mode = when (repo.themeMode) {
            SlotRepository.THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            SlotRepository.THEME_DARK -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    private fun applyLayoutManager() {
        // Layout responsif: kolom grid menyesuaikan lebar layar.
        // Daftar (list) selalu 1 kolom; grid: 1 kolom HP kecil,
        // 2 kolom HP besar/tablet kecil, 3 kolom tablet 10 inch,
        // 4 kolom tablet 14 inch / layar sangat lebar. Lebar dihitung
        // ulang tiap rotasi karena Activity dibuat ulang (portrait dan
        // landscape sama-sama didukung).
        val widthDp = resources.configuration.screenWidthDp
        slotList.layoutManager = if (repo.gridView) {
            GridLayoutManager(this, gridSpanCount(widthDp))
        } else {
            LinearLayoutManager(this)
        }
        // kartu grid menyembunyikan tombol "Buka" (ketuk = buka).
        adapter.setGridMode(repo.gridView)
    }

    // ---------- Daftar slot ----------

    private fun buildChips() {
        chipGroup.removeAllViews()
        // Biru Sporty: chip aktif = aksen + teks tebal.
        // chip TIDAK aktif: teks abu terang (text_dim) + garis
        // card_stroke yang terlihat di kedua mode. JANGAN pakai navy
        // (#0A1E5B / #1B3A8F) untuk teks: di mode gelap itu teks gelap
        // di atas permukaan gelap — bug di screenshot Jimmy 4 Des 19:03.
        // semua warna dari atribut tema (bukan R.color tetap).
        val accent = themeColor(R.attr.colorSecondary)
        val onAccent = themeColor(R.attr.appOnAccent)
        val surface = themeColor(R.attr.colorSurface)
        val dimText = themeColor(R.attr.colorOnSurfaceVariant)
        val stroke = themeColor(R.attr.appCardStroke)
        val cats = listOf<String?>(null) + allSlots.map { it.category }.distinct().sorted()
        for (cat in cats) {
            val active = currentCategory == cat
            val chip = Chip(this).apply {
                text = cat ?: "Semua"
                isCheckable = true
                isChecked = active
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f * UiFont.scale(repo.fontSizeMode))
                chipBackgroundColor = android.content.res.ColorStateList.valueOf(if (active) accent else surface)
                setTextColor(if (active) onAccent else dimText)
                chipStrokeColor = android.content.res.ColorStateList.valueOf(if (active) accent else stroke)
                chipStrokeWidth = resources.displayMetrics.density
                setOnClickListener {
                    currentCategory = cat
                    buildChips()
                    refresh()
                }
            }
            chipGroup.addView(chip)
        }
    }

    private fun refresh() {
        // I-31: pencarian global — nama layanan, label, kategori, dan URL.
        val filtered = allSlots.filter { s ->
            (currentCategory == null || s.category == currentCategory) &&
                (query.isEmpty() ||
                    s.service.lowercase().contains(query) ||
                    s.label.lowercase().contains(query) ||
                    s.category.lowercase().contains(query) ||
                    s.url.lowercase().contains(query))
        }.sortedWith(
            when (repo.sortMode) {
                SlotRepository.SORT_ALPHA -> compareBy { it.service.lowercase() }
                SlotRepository.SORT_LAST_OPENED -> compareByDescending<Slot> { it.lastOpenedAt }.thenBy { it.service.lowercase() }
                SlotRepository.SORT_MOST_OPENED -> compareByDescending<Slot> { it.openCount }.thenBy { it.service.lowercase() }
                SlotRepository.SORT_NEWEST -> compareByDescending<Slot> { it.id }
                else -> compareByDescending<Slot> { it.favorite }.thenBy { it.service.lowercase() }
            },
        )
        adapter.submit(filtered)
        emptyText.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        if (filtered.isEmpty()) {
            emptyText.text = if (allSlots.isEmpty()) {
                "Belum ada akun tersimpan.\nKetuk \"+ Tambah Akun\" untuk membuat akun pertamamu — pilih layanannya dari katalog, lalu login sekali di situs resminya.\n\nGratis & open source — slot unlimited, tanpa lisensi."
            } else {
                "Tidak ada akun yang cocok."
            }
        }
        supportActionBar?.subtitle = "${allSlots.size} akun · ${allSlots.count { it.favorite }} favorit"
        // I-32: widget selalu menampilkan daftar favorit terbaru.
        SlotWidgetProvider.updateWidgets(this)
    }

    private fun persistAndRefresh() {
        repo.saveSlots(allSlots)
        buildChips()
        refresh()
    }

    // ---------- SlotAdapter.Listener ----------

    override fun onOpen(slot: Slot) {
        slot.lastOpenedAt = System.currentTimeMillis()
        slot.openCount += 1
        repo.saveSlots(allSlots)
        refresh()
        val i = Intent(this, BrowserActivity::class.java).apply {
            putExtra(BrowserActivity.EXTRA_ID, slot.id)
            putExtra(BrowserActivity.EXTRA_NAME, slot.service)
            putExtra(BrowserActivity.EXTRA_LABEL, slot.label)
            putExtra(BrowserActivity.EXTRA_URL, slot.url)
            putExtra(BrowserActivity.EXTRA_BLOCK_TRACKERS, slot.blockTrackers)
            putExtra(BrowserActivity.EXTRA_PROXY_TYPE, slot.proxyType)
            putExtra(BrowserActivity.EXTRA_PROXY_HOST, slot.proxyHost)
            putExtra(BrowserActivity.EXTRA_PROXY_PORT, slot.proxyPort)
        }
        startActivity(i)
    }

    override fun onToggleFavorite(slot: Slot) {
        slot.favorite = !slot.favorite
        persistAndRefresh()
    }

    override fun onAddVariant(slot: Slot) {
        showEditDialog(slot, true)
    }

    override fun onEdit(slot: Slot) = showEditDialog(slot, false)

    override fun onDelete(slot: Slot) {
        AlertDialog.Builder(this)
            .setTitle("Hapus akun?")
            .setMessage("Hapus slot \"${slot.service} — ${slot.label}\"?\n\nProfil WebView slot ini (termasuk sesi loginnya) juga akan dihapus.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Hapus") { _, _ ->
                ProfileHelper.deleteProfileQuietly(slot.profileName())
                allSlots.remove(slot)
                persistAndRefresh()
                Toast.makeText(this, "Slot dihapus", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    // ---------- Tambah / edit slot ----------

    private fun showEditDialog(base: Slot?, asVariant: Boolean) {
        val form = LayoutInflater.from(this).inflate(R.layout.dialog_edit_slot, null)
        val name = form.findViewById<EditText>(R.id.editName)
        val label = form.findViewById<EditText>(R.id.editLabel)
        val url = form.findViewById<EditText>(R.id.editUrl)
        val category = form.findViewById<EditText>(R.id.editCategory)
        val color = form.findViewById<Spinner>(R.id.editColor)
        val preset = form.findViewById<Spinner>(R.id.presetSpinner)
        // I-14: blokir pelacak per slot. I-40: proxy per slot.
        val blockTrackersBox = form.findViewById<CheckBox>(R.id.editBlockTrackers)
        val proxyTypeSpinner = form.findViewById<Spinner>(R.id.editProxyType)
        val proxyHostInput = form.findViewById<EditText>(R.id.editProxyHost)
        val proxyPortInput = form.findViewById<EditText>(R.id.editProxyPort)
        proxyTypeSpinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item,
            arrayOf("Tanpa proxy", "HTTP", "SOCKS5"),
        )

        color.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, Slot.COLOR_NAMES)
        val presetNames = listOf("— Isi manual / layanan lain —") +
            PresetCatalog.PRESETS.map { "${it.service} (${it.category})" }
        preset.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, presetNames)
        preset.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (pos <= 0) return
                val p = PresetCatalog.PRESETS[pos - 1]
                name.setText(p.service)
                url.setText(p.url)
                category.setText(p.category)
                color.setSelection(p.colorIndex % Slot.COLOR_NAMES.size)
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }

        val editing = base != null && !asVariant
        if (base != null) {
            name.setText(base.service)
            url.setText(base.url)
            label.setText(if (asVariant) "" else base.label)
            category.setText(base.category)
            color.setSelection(base.colorIndex % Slot.COLOR_NAMES.size)
            blockTrackersBox.isChecked = base.blockTrackers
            proxyTypeSpinner.setSelection(base.proxyType)
            proxyHostInput.setText(base.proxyHost)
            if (base.proxyPort > 0) proxyPortInput.setText(base.proxyPort.toString())
        } else {
            category.setText(currentCategory ?: PresetCatalog.CAT_AI)
        }

        val title = if (editing) "Edit Akun" else if (asVariant) "Tambah Varian Akun" else "Tambah Akun"
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(form)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Simpan") { _, _ ->
                val service = name.text.toString().trim()
                var u = url.text.toString().trim()
                if (service.isEmpty() || u.isEmpty()) {
                    Toast.makeText(this, "Nama layanan dan URL wajib diisi", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://$u"
                val lbl = label.text.toString().trim().ifEmpty { "Akun utama" }
                val cat = category.text.toString().trim().ifEmpty { PresetCatalog.CAT_AI }
                val blockTrackers = blockTrackersBox.isChecked
                val proxyType = proxyTypeSpinner.selectedItemPosition
                val proxyHost = proxyHostInput.text.toString().trim()
                val proxyPort = proxyPortInput.text.toString().trim().toIntOrNull() ?: 0
                if (editing && base != null) {
                    base.service = service
                    base.label = lbl
                    base.url = u
                    base.category = cat
                    base.colorIndex = color.selectedItemPosition
                    base.blockTrackers = blockTrackers
                    base.proxyType = proxyType
                    base.proxyHost = proxyHost
                    base.proxyPort = proxyPort
                } else {
                    val s = Slot(
                        id = repo.nextId(allSlots),
                        service = service,
                        label = lbl,
                        category = cat,
                        url = u,
                        colorIndex = color.selectedItemPosition,
                        favorite = false,
                        blockTrackers = blockTrackers,
                        proxyType = proxyType,
                        proxyHost = proxyHost,
                        proxyPort = proxyPort,
                    )
                    allSlots.add(s)
                    currentCategory = s.category
                    Toast.makeText(this, "Slot baru dibuat dengan profil sesi sendiri: ${s.profileName()}", Toast.LENGTH_LONG).show()
                }
                persistAndRefresh()
            }
            .show()
    }

    // ---------- Menu ----------

    // menu ⋮ sistem (popup besar, teks besar, tanpa ikon,
    // hampir selayar — screenshot Jimmy 4 Des 21:07) DIGANTI bottom
    // sheet ringkas. menu_main.xml kini hanya berisi SATU tombol ⋮;
    // ketuk itu membuka showMainMenuSheet(). Semua isi menu lama
    // tetap ada di sana, dikelompokkan + berikon.
    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == R.id.menu_open_sheet) {
            showMainMenuSheet()
            return true
        }
        return if (onMenuAction(item.itemId)) true else super.onOptionsItemSelected(item)
    }

    // Semua aksi menu lama — dipanggil dari bottom sheet (dan tetap
    // dari onOptionsItemSelected bila ada).
    private fun onMenuAction(itemId: Int): Boolean {
        return when (itemId) {
            R.id.menu_sort_favorite -> { repo.sortMode = SlotRepository.SORT_FAVORITE; refresh(); true }
            R.id.menu_sort_alpha -> { repo.sortMode = SlotRepository.SORT_ALPHA; refresh(); true }
            R.id.menu_sort_last -> { repo.sortMode = SlotRepository.SORT_LAST_OPENED; refresh(); true }
            R.id.menu_sort_most -> { repo.sortMode = SlotRepository.SORT_MOST_OPENED; refresh(); true }
            R.id.menu_sort_newest -> { repo.sortMode = SlotRepository.SORT_NEWEST; refresh(); true }
            R.id.menu_toggle_view -> {
                repo.gridView = !repo.gridView
                applyLayoutManager()
                Toast.makeText(this, if (repo.gridView) "Tampilan grid" else "Tampilan daftar", Toast.LENGTH_SHORT).show()
                true
            }
            // edit slot lewat menu ⋮ (pilih akun dulu), selain
            // tahan kartu. Pengganti tombol ⋮ di kartu yang sudah dihapus.
            R.id.menu_edit_slot -> { showEditSlotChooser(); true }
            R.id.menu_show_warning -> {
                repo.warningDismissed = false
                findViewById<View>(R.id.warningRow)?.visibility = View.VISIBLE
                true
            }
            R.id.menu_theme -> { showThemeDialog(); true }
            R.id.menu_ui_theme -> { showUiThemeDialog(); true }
            R.id.menu_font_size -> { showFontSizeDialog(); true }
            R.id.menu_lock -> { showLockDialog(); true }
            R.id.menu_export -> { showExportWarning(); true }
            R.id.menu_import -> { importLauncher.launch(arrayOf("application/zip", "*/*")); true }
            R.id.menu_reset_all_sessions -> { showResetAllSessionsDialog(); true }
            R.id.menu_export_list -> { exportListLauncher.launch("accountnest-daftar-layanan.txt"); true }
            R.id.menu_check_presets -> {
                val m = PresetChecker.findMismatches(allSlots)
                if (m.isEmpty()) Toast.makeText(this, "Semua URL slot sudah cocok dengan preset terbaru.", Toast.LENGTH_SHORT).show()
                else showPresetDialog(m)
                true
            }
            R.id.menu_check_stale -> { showStaleDialog(); true }
            R.id.menu_language -> { showLanguageDialog(); true }
            R.id.menu_about -> { showAboutDialog(); true }
            else -> false
        }
    }

    // bottom sheet menu pengganti popup ⋮ sistem. Baris
    // compact (ikon 24dp + teks 14sp, tinggi 48dp), dikelompokkan,
    // tinggi maks 70% layar + scroll bila perlu. Isi SAMA dengan menu
    // lama (21 item), hanya tampilannya yang dirapikan.
    private fun showMainMenuSheet() {
        val dialog = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.dialog_menu_sheet, null)
        val container = view.findViewById<LinearLayout>(R.id.menuContainer)
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val textColor = themeColor(R.attr.colorOnSurface)
        val dimColor = themeColor(R.attr.colorOnSurfaceVariant)
        val selectable = TypedValue().let {
            theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)
            ContextCompat.getDrawable(this, it.resourceId)
        }
        fun section(title: String) {
            val tv = TextView(this).apply {
                text = title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor(dimColor)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                letterSpacing = 0.08f
                setPadding(dp(16), dp(14), dp(16), dp(6))
            }
            container.addView(tv)
        }
        fun row(iconRes: Int, title: String, action: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                minimumHeight = dp(48)
                setPadding(dp(16), dp(6), dp(16), dp(6))
                gravity = android.view.Gravity.CENTER_VERTICAL
                background = selectable
                isClickable = true
                isFocusable = true
            }
            val icon = ImageView(this).apply {
                setImageResource(iconRes)
                setColorFilter(textColor)
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply {
                    marginEnd = dp(16)
                }
            }
            val label = TextView(this).apply {
                text = title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(textColor)
            }
            row.addView(icon)
            row.addView(label)
            row.setOnClickListener {
                dialog.dismiss()
                action()
            }
            container.addView(row)
        }
        section("Urutkan")
        row(android.R.drawable.btn_star_big_on, getString(R.string.menu_sort_favorite)) { onMenuAction(R.id.menu_sort_favorite) }
        row(android.R.drawable.ic_menu_sort_alphabetically, getString(R.string.menu_sort_alpha)) { onMenuAction(R.id.menu_sort_alpha) }
        row(android.R.drawable.ic_menu_recent_history, getString(R.string.menu_sort_last)) { onMenuAction(R.id.menu_sort_last) }
        row(android.R.drawable.ic_menu_sort_by_size, getString(R.string.menu_sort_most)) { onMenuAction(R.id.menu_sort_most) }
        row(android.R.drawable.ic_menu_today, getString(R.string.menu_sort_newest)) { onMenuAction(R.id.menu_sort_newest) }
        section("Tampilan")
        row(android.R.drawable.ic_menu_view, getString(R.string.menu_toggle_view)) { onMenuAction(R.id.menu_toggle_view) }
        row(android.R.drawable.ic_menu_gallery, getString(R.string.menu_theme)) { onMenuAction(R.id.menu_theme) }
        row(android.R.drawable.ic_menu_slideshow, getString(R.string.menu_ui_theme)) { onMenuAction(R.id.menu_ui_theme) }
        row(android.R.drawable.ic_menu_preferences, getString(R.string.menu_font_size)) { onMenuAction(R.id.menu_font_size) }
        section("Akun")
        row(android.R.drawable.ic_menu_edit, getString(R.string.menu_edit_slot)) { onMenuAction(R.id.menu_edit_slot) }
        row(android.R.drawable.ic_dialog_alert, getString(R.string.menu_show_warning)) { onMenuAction(R.id.menu_show_warning) }
        section("Kunci & Backup")
        row(android.R.drawable.ic_lock_lock, getString(R.string.menu_lock)) { onMenuAction(R.id.menu_lock) }
        row(android.R.drawable.ic_menu_save, getString(R.string.menu_export)) { onMenuAction(R.id.menu_export) }
        row(android.R.drawable.ic_menu_upload, getString(R.string.menu_import)) { onMenuAction(R.id.menu_import) }
        row(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.menu_reset_all_sessions)) { onMenuAction(R.id.menu_reset_all_sessions) }
        row(android.R.drawable.ic_menu_agenda, getString(R.string.menu_export_list)) { onMenuAction(R.id.menu_export_list) }
        section("Lainnya")
        row(android.R.drawable.ic_menu_search, getString(R.string.menu_check_presets)) { onMenuAction(R.id.menu_check_presets) }
        row(android.R.drawable.ic_menu_my_calendar, getString(R.string.menu_check_stale)) { onMenuAction(R.id.menu_check_stale) }
        row(android.R.drawable.ic_menu_compass, getString(R.string.menu_language)) { onMenuAction(R.id.menu_language) }
        row(android.R.drawable.ic_menu_info_details, getString(R.string.menu_about)) { onMenuAction(R.id.menu_about) }
        dialog.setContentView(view)
        dialog.show()
        // Tinggi maks 70% layar; lebih dari itu bisa di-scroll.
        dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.let { sheet ->
            BottomSheetBehavior.from(sheet).maxHeight =
                (resources.displayMetrics.heightPixels * 0.7).toInt()
        }
    }

    // Ukuran Font interface (Kecil / Normal / Besar).
    // Mengubah font menu/judul/daftar (bukan isi WebView); tersimpan
    // di pengaturan dan ikut tercadangkan di backup (I-26).
    private fun showFontSizeDialog() {
        val names = arrayOf("Kecil", "Normal", "Besar")
        AlertDialog.Builder(this)
            .setTitle(R.string.font_size_title)
            .setSingleChoiceItems(names, repo.fontSizeMode) { dialog, which ->
                repo.fontSizeMode = which
                dialog.dismiss()
                recreate()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun showThemeDialog() {
        val names = arrayOf("Ikuti sistem", "Terang", "Gelap")
        AlertDialog.Builder(this)
            .setTitle("Tema")
            .setSingleChoiceItems(names, repo.themeMode) { dialog, which ->
                repo.themeMode = which
                applyTheme()
                dialog.dismiss()
                recreate()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    // 14 Tema UI (menu ⋮ → "Tema UI"). Pilihan tersimpan di
    // pengaturan dan ikut backup (I-26); langsung berlaku via
    // recreate() — tanpa restart manual.
    private fun showUiThemeDialog() {
        val names = resources.getStringArray(R.array.ui_theme_names)
        AlertDialog.Builder(this)
            .setTitle(R.string.ui_theme_title)
            .setSingleChoiceItems(names, repo.uiTheme) { dialog, which ->
                repo.uiTheme = which
                dialog.dismiss()
                recreate()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    // dialog Kunci Aplikasi ditulis ulang total (laporan Jimmy
    // 4 Des 22:39, "mana lho? pola ga ada? menu on off juga ga ada?").
    // BUG NYATA: showLockDialog() memakai .setMessage(...) DAN
    // .setItems(...) SEKALIGUS. Di Android, setMessage MENGGANTIKAN
    // daftar item — jadi "Atur PIN / Atur Pola / Sidik Jari /
    // Matikan Kunci Aplikasi" TIDAK PERNAH tampil; dialog hanya
    // menampilkan teks status + tombol "Tutup". Verifikasi DEX/string
    // tidak menangkap ini karena string itemnya memang ada di DEX.
    // Perbaikan: TANPA setItems dan TANPA setMessage — dialog kustom
    // dengan TextView status di atas + TOMBOL MaterialButton nyata
    // selebar layar di bawahnya, masing-masing langsung menjalankan
    // aksinya. Semua tombol terlihat sekaligus tanpa scroll tersembunyi.
    // (Audit 4 Des: dialog lain yang memakai setItems — pilih akun
    // edit, pilih berkas — TIDAK memakai setMessage, jadi aman.)
    private fun showLockDialog() {
        val fpStatus = if (appLock.canUseFingerprint(this)) "Terdaftar" else "Tidak terdaftar"
        val lockTypeLabel = when {
            !appLock.isLockSet -> "Belum diatur"
            // PIN dan Pola bisa tersimpan bersamaan.
            appLock.isPinSet && appLock.isPatternSet -> "PIN + Pola"
            appLock.lockType == AppLock.TYPE_PATTERN -> "Pola"
            else -> "PIN"
        }
        val statusLabel = when {
            !appLock.isLockSet -> "Mati (belum ada kunci)"
            appLock.lockEnabled -> "Aktif"
            else -> "Mati"
        }
        val density = resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val gap = (10 * density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        // status RINGKAS 2 baris (dulu 4 baris + baris kosong,
        // ikut membuat dialog kepanjangan sampai tombol terpotong).
        val status = TextView(this).apply {
            text = "Sidik jari: $fpStatus · Jenis kunci: $lockTypeLabel\nStatus kunci: $statusLabel"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        }
        container.addView(status)
        lateinit var dialog: AlertDialog
        // SWITCH on/off yang JELAS (laporan Jimmy 4 Des 22:49:
        // tombol on/off untuk PIN juga TIDAK ADA). Empat baris switch,
        // masing-masing menampilkan statusnya saat ini dan langsung
        // mengubah status saat diketuk, tanpa dialog berlapis — kecuali
        // mematikan kunci master yang tetap minta konfirmasi.
        // Switch tampil BERSAMA tombol "Atur PIN / Atur Pola" di bawah.
        var updatingSwitches = false
        lateinit var refreshSwitches: () -> Unit
        val switchRefreshers = mutableListOf<() -> Unit>()
        fun statusText(): String {
            val fp = if (appLock.canUseFingerprint(this)) "Terdaftar" else "Tidak terdaftar"
            val type = when {
                !appLock.isLockSet -> "Belum diatur"
                // PIN dan Pola bisa tersimpan bersamaan.
                appLock.isPinSet && appLock.isPatternSet -> "PIN + Pola"
                appLock.lockType == AppLock.TYPE_PATTERN -> "Pola"
                else -> "PIN"
            }
            val st = when {
                !appLock.isLockSet -> "Mati (belum ada kunci)"
                appLock.lockEnabled -> "Aktif"
                else -> "Mati"
            }
            return "Sidik jari: $fp · Jenis kunci: $type\nStatus kunci: $st"
        }
        fun addSwitch(
            title: String,
            subtitle: () -> String,
            isChecked: () -> Boolean,
            isEnabled: Boolean,
            onToggle: (Boolean) -> Unit,
        ) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, (10 * density).toInt(), 0, (10 * density).toInt())
            }
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f,
                )
            }
            val titleView = TextView(this).apply {
                text = title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            }
            val subView = TextView(this).apply {
                text = subtitle()
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            }
            texts.addView(titleView)
            texts.addView(subView)
            val sw = SwitchMaterial(this).apply {
                this.isChecked = isChecked()
                this.isEnabled = isEnabled
            }
            sw.setOnCheckedChangeListener { _, checked ->
                if (!updatingSwitches) onToggle(checked)
            }
            row.setOnClickListener { if (sw.isEnabled) sw.toggle() }
            row.addView(texts)
            row.addView(sw)
            container.addView(row)
            switchRefreshers.add {
                updatingSwitches = true
                sw.isChecked = isChecked()
                sw.isEnabled = isEnabled
                subView.text = subtitle()
                updatingSwitches = false
            }
        }
        refreshSwitches = {
            status.text = statusText()
            switchRefreshers.forEach { it() }
        }
        // switch master "Kunci Aplikasi" DIHAPUS (keputusan
        // Jimmy 4 Des 23:19): fungsinya dobel dengan tombol "Matikan
        // Kunci Aplikasi" di bawah. Dialog final: 3 switch (PIN, Pola,
        // Sidik Jari) + tombol Atur PIN / Atur Pola / Matikan Kunci.
        // 1. PIN on/off.
        addSwitch(
            title = "PIN",
            subtitle = {
                when {
                    // PIN adalah kredensial sendiri.
                    appLock.isPinSet && appLock.lockEnabled -> "Nyala — PIN bisa dipakai membuka"
                    appLock.isPinSet -> "Tersimpan tapi kunci mati"
                    else -> "Mati — belum diatur"
                }
            },
            isChecked = { appLock.isPinSet && appLock.lockEnabled },
            isEnabled = true,
        ) { on ->
            if (on) {
                if (appLock.isPinSet) {
                    appLock.setLockType(AppLock.TYPE_PIN)
                    appLock.lockEnabled = true
                    Toast.makeText(this, "Kunci memakai PIN", Toast.LENGTH_SHORT).show()
                    refreshSwitches()
                } else {
                    Toast.makeText(this, "Atur PIN dulu", Toast.LENGTH_SHORT).show()
                    refreshSwitches()
                    dialog.dismiss()
                    showSetPinInput()
                }
            } else {
                if (appLock.isPinSet) {
                    appLock.clearPin()
                    Toast.makeText(this, "PIN dimatikan", Toast.LENGTH_SHORT).show()
                }
                refreshSwitches()
            }
        }
        // 2. Pola on/off.
        addSwitch(
            title = "Pola",
            subtitle = {
                when {
                    // Pola adalah kredensial sendiri.
                    appLock.isPatternSet && appLock.lockEnabled -> "Nyala — pola bisa dipakai membuka"
                    appLock.isPatternSet -> "Tersimpan tapi kunci mati"
                    else -> "Mati — belum diatur"
                }
            },
            isChecked = { appLock.isPatternSet && appLock.lockEnabled },
            isEnabled = true,
        ) { on ->
            if (on) {
                if (appLock.isPatternSet) {
                    appLock.setLockType(AppLock.TYPE_PATTERN)
                    appLock.lockEnabled = true
                    Toast.makeText(this, "Kunci memakai pola", Toast.LENGTH_SHORT).show()
                    refreshSwitches()
                } else {
                    Toast.makeText(this, "Atur pola dulu", Toast.LENGTH_SHORT).show()
                    refreshSwitches()
                    dialog.dismiss()
                    showSetPatternDialog()
                }
            } else {
                if (appLock.isPatternSet) {
                    appLock.clearPattern()
                    Toast.makeText(this, "Pola dimatikan", Toast.LENGTH_SHORT).show()
                }
                refreshSwitches()
            }
        }
        // 3. Sidik Jari on/off.
        val bioAvailable = appLock.canUseBiometric(this)
        addSwitch(
            title = "Sidik Jari",
            subtitle = {
                when {
                    !bioAvailable -> "Tidak tersedia di perangkat ini"
                    appLock.biometricEnabled -> "Nyala — sidik jari diminta saat buka aplikasi"
                    else -> "Mati"
                }
            },
            isChecked = { bioAvailable && appLock.biometricEnabled },
            isEnabled = bioAvailable,
        ) { on ->
            appLock.biometricEnabled = on
            Toast.makeText(
                this,
                if (on) "Sidik jari aktif" else "Sidik jari mati",
                Toast.LENGTH_SHORT,
            ).show()
            refreshSwitches()
        }
        fun addAction(label: String, onClick: () -> Unit) {
            val button = MaterialButton(this).apply {
                text = label
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = gap }
                setOnClickListener { dialog.dismiss(); onClick() }
            }
            container.addView(button)
        }
        // HANYA dua tombol aksi + tombol matikan/nyalakan kunci.
        // Tombol "Sidik Jari: Mati/Nyala" DIHAPUS (duplikat switch Sidik
        // Jari). TAPI tombol "Matikan Kunci Aplikasi" WAJIB TETAP ADA
        // (klarifikasi Jimmy 4 Des 23:18: tombol kuning yang terpotong
        // di screenshot itu tombol inilah — sekali ketuk +
        // konfirmasi, semua kunci mati) — dialog kini di-ScrollView
        // supaya tombol ini tampil penuh dan tidak terpotong lagi.
        addAction("Atur PIN") { showSetPinInput() }
        addAction("Atur Pola") { showSetPatternDialog() }
        if (appLock.isLockSet && appLock.lockEnabled) {
            addAction("Matikan Kunci Aplikasi") { showDisableLockDialog() }
        } else if (appLock.isLockSet && !appLock.lockEnabled) {
            addAction("Nyalakan Kunci Aplikasi") {
                appLock.lockEnabled = true
                Toast.makeText(this, "Kunci aplikasi aktif", Toast.LENGTH_SHORT).show()
            }
        }
        // isi dialog dibungkus ScrollView supaya tidak ada
        // tombol yang terpotong bila layar kecil / font Besar.
        val scroll = ScrollView(this).apply { addView(container) }
        dialog = AlertDialog.Builder(this)
            .setTitle("Kunci Aplikasi")
            .setView(scroll)
            .setNegativeButton("Tutup", null)
            .create()
        dialog.show()
    }

    // mematikan kunci BENAR-BENAR mematikan: kredensial
    // (PIN/pola) dihapus, kunci + biometrik nonaktif, dengan dialog
    // konfirmasi. Setelah dimatikan, aplikasi langsung terbuka tanpa
    // kunci; menu menampilkan "Nyalakan Kunci Aplikasi" (atau Atur
    // PIN/Pola) untuk menghidupkan lagi. Tidak ada jalan buntu: kunci
    // selalu bisa dimatikan dari menu, tanpa hapus data aplikasi.
    private fun showDisableLockDialog(
        onConfirm: () -> Unit = {},
        onCancel: () -> Unit = {},
    ) {
        AlertDialog.Builder(this)
            .setTitle("Matikan Kunci Aplikasi")
            .setMessage(
                "Yakin matikan kunci? Aplikasi tidak lagi meminta PIN, pola, " +
                    "atau sidik jari saat dibuka. PIN/pola yang tersimpan akan dihapus.",
            )
            .setPositiveButton("Ya, matikan") { _, _ ->
                appLock.clearLock()
                Toast.makeText(this, "Kunci aplikasi dimatikan", Toast.LENGTH_SHORT).show()
                onConfirm()
            }
            .setNegativeButton("Batal") { _, _ -> onCancel() }
            .show()
    }

    private fun showSetPinInput(onSet: () -> Unit = {}) {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_pin, null)
        val input = view.findViewById<EditText>(R.id.pinInput)
        val error = view.findViewById<TextView>(R.id.pinError)
        input.hint = "PIN baru (4–8 angka)"
        val dialog = AlertDialog.Builder(this)
            .setTitle("Atur PIN")
            .setView(view)
            .setPositiveButton("Simpan", null)
            .setNegativeButton("Batal", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val pin = input.text.toString()
                if (pin.length in 4..8 && pin.all { it.isDigit() }) {
                    appLock.setPin(pin)
                    appLock.lockEnabled = true
                    // JANGAN paksa biometricEnabled = true di
                    // sini (perilaku lama): bila pengguna sudah
                    // mematikan switch Sidik Jari, atur PIN baru tidak
                    // boleh menyalakannya lagi diam-diam. Default
                    // biometricEnabled memang true, jadi pengguna baru
                    // tetap dapat sidik jari otomatis.
                    dialog.dismiss()
                    Toast.makeText(this, "PIN disimpan, kunci aplikasi aktif", Toast.LENGTH_SHORT).show()
                    // bila dipanggil dari dialog buka kunci
                    // (tombol "Pakai PIN" padahal PIN belum diatur),
                    // kunci langsung terbuka.
                    onSet()
                } else {
                    error.visibility = View.VISIBLE
                    error.text = "PIN harus 4–8 angka."
                }
            }
        }
        dialog.show()
    }

    // atur pola baru: gambar dua kali (pola + konfirmasi).
    // Pola disimpan sebagai hash SHA-256+salt, pola aslinya tidak
    // pernah disimpan (lihat AppLock.setPattern).
    private fun showSetPatternDialog(onSet: () -> Unit = {}) {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_pin, null)
        val input = view.findViewById<EditText>(R.id.pinInput)
        val error = view.findViewById<TextView>(R.id.pinError)
        val patternView = view.findViewById<PatternLockView>(R.id.patternView)
        val patternHint = view.findViewById<TextView>(R.id.patternHint)
        input.visibility = View.GONE
        patternHint.visibility = View.VISIBLE
        patternHint.text = "Gambar pola baru (minimal 4 titik)."
        patternView.visibility = View.VISIBLE
        var firstPattern: String? = null
        val dialog = AlertDialog.Builder(this)
            .setTitle("Atur Pola")
            .setView(view)
            .setNegativeButton("Batal", null)
            .create()
        dialog.show()
        patternView.onPatternComplete = { pattern ->
            if (pattern.length < 4) {
                error.visibility = View.VISIBLE
                error.text = "Pola minimal 4 titik."
            } else if (firstPattern == null) {
                firstPattern = pattern
                error.visibility = View.GONE
                patternHint.text = "Gambar sekali lagi untuk konfirmasi."
            } else if (firstPattern == pattern) {
                appLock.setPattern(pattern)
                appLock.lockEnabled = true
                // seperti Atur PIN: jangan paksa
                // biometricEnabled = true; hormati switch Sidik Jari.
                dialog.dismiss()
                Toast.makeText(this, "Pola disimpan, kunci aplikasi aktif", Toast.LENGTH_SHORT).show()
                // bila dipanggil dari dialog buka kunci
                // (tombol "Pakai Pola" padahal pola belum diatur),
                // kunci langsung terbuka.
                onSet()
            } else {
                firstPattern = null
                error.visibility = View.VISIBLE
                error.text = "Pola tidak sama, gambar lagi dari awal."
                patternHint.text = "Gambar pola baru (minimal 4 titik)."
            }
        }
    }

    // I-38: bahasa UI — Indonesia / Inggris / ikuti sistem.
    private fun showLanguageDialog() {
        val names = arrayOf("Ikuti sistem", "Bahasa Indonesia", "English")
        val current = when (repo.locale) {
            SlotRepository.LOCALE_ID -> 1
            SlotRepository.LOCALE_EN -> 2
            else -> 0
        }
        AlertDialog.Builder(this)
            .setTitle("Bahasa")
            .setSingleChoiceItems(names, current) { dialog, which ->
                repo.locale = when (which) {
                    1 -> SlotRepository.LOCALE_ID
                    2 -> SlotRepository.LOCALE_EN
                    else -> SlotRepository.LOCALE_SYSTEM
                }
                LocaleHelper.apply(repo.locale)
                dialog.dismiss()
                recreate()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    // I-39: ekspor daftar layanan (nama + URL saja, tanpa sesi, tanpa password).
    private fun writeExportList(uri: Uri) {
        try {
            val text = buildString {
                appendLine("AccountNest Ultimate — Daftar Layanan")
                appendLine("Jumlah akun: ${allSlots.size}")
                appendLine("Diekspor: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale("in", "ID")).format(java.util.Date())}")
                appendLine("Catatan: daftar ini HANYA nama + URL — tidak berisi sesi login maupun password.")
                appendLine()
                allSlots.sortedBy { it.service.lowercase() }.forEach { s ->
                    appendLine("- ${s.service} (${s.label}) [${s.category}]")
                    appendLine("  ${s.url}")
                }
            }
            contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            Toast.makeText(this, "Daftar ${allSlots.size} layanan diekspor.", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal mengekspor daftar: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    // pilih akun yang mau diedit (dari menu ⋮ → "Edit akun…").
    private fun showEditSlotChooser() {
        if (allSlots.isEmpty()) {
            Toast.makeText(this, "Belum ada akun — ketuk \"+ Tambah Akun\" dulu.", Toast.LENGTH_SHORT).show()
            return
        }
        val names = allSlots.sortedBy { it.service.lowercase() }
            .map { "${it.service} — ${it.label}" }.toTypedArray()
        val sorted = allSlots.sortedBy { it.service.lowercase() }
        AlertDialog.Builder(this)
            .setTitle(R.string.menu_edit_slot)
            .setItems(names) { _, which -> showEditDialog(sorted[which], false) }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun showAboutDialog() {
        AlertDialog.Builder(this)
            .setTitle("AccountNest Ultimate")
            .setMessage(
                "Versi 1.0\n\n" +
                    "Dikembangkan oleh Jimmy \u00d7 Muse\n" +
                    "Powered by Meta Muse\n\n" +
                    "Semua akunmu, satu tempat.",
            )
            .setPositiveButton("Tutup", null)
            .show()
    }

    private fun showResetAllSessionsDialog() {
        AlertDialog.Builder(this)
            .setTitle("Reset Semua Sesi?")
            .setMessage(
                "Hapus SEMUA sesi login di semua slot (${allSlots.size} akun)?\n\n" +
                    "Cookies + Web Storage semua profil dihapus, cache/history dibersihkan. " +
                    "Kamu harus login ulang di semua akun setelahnya. Daftar slot TIDAK ikut terhapus.",
            )
            .setNegativeButton("Batal", null)
            .setPositiveButton("Reset Semua Sesi") { _, _ ->
                ProfileHelper.resetAllSessions(this, allSlots.map { it.profileName() })
                allSlots.forEach { it.lastOpenedAt = 0L; it.openCount = 0 }
                repo.saveSlots(allSlots)
                refresh()
                Toast.makeText(this, "Semua sesi sudah direset — login ulang di tiap akun.", Toast.LENGTH_LONG).show()
            }
            .show()
    }

    // ---------- Backup / impor ----------

    private fun showExportWarning() {
        AlertDialog.Builder(this)
            .setTitle("Ekspor Backup (ZIP + sesi)")
            .setMessage(
                "Backup berisi daftar slot + pengaturan + SESI LOGIN aktif " +
                    "(${allSlots.size} akun), supaya restore di HP lain langsung login tanpa isi username/password lagi.\n\n" +
                    "Jujur: sebagian layanan bisa tetap minta login ulang karena mengikat sesi ke perangkat / 2FA — itu di luar kendali aplikasi.\n\n" +
                    "Simpan file ini di tempat AMAN dan jangan dibagikan ke siapa pun.",
            )
            .setNegativeButton("Batal", null)
            .setPositiveButton("Lanjut Ekspor") { _, _ ->
                exportLauncher.launch("accountnest-backup.zip")
            }
            .show()
    }

    private fun writeExport(uri: Uri) {
        try {
            contentResolver.openOutputStream(uri)?.use { out ->
                BackupManager.exportBackup(this, allSlots, repo.settingsToJson(), out)
            }
            Toast.makeText(this, "Backup tersimpan (${allSlots.size} slot + sesi login). Simpan di tempat aman.", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal mengekspor: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun readImport(uri: Uri) {
        val backup = try {
            contentResolver.openInputStream(uri)?.use { input ->
                BackupManager.importBackup(this, input)
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal membaca backup: ${e.message}", Toast.LENGTH_LONG).show()
            return
        } ?: return
        if (backup.slots.isEmpty()) {
            Toast.makeText(this, "File backup tidak berisi slot yang valid.", Toast.LENGTH_LONG).show()
            return
        }
        val sesiNote = if (backup.webViewDir != null) {
            "Sesi login dari backup juga akan dipulihkan (sebagian layanan bisa tetap minta login ulang karena kunci perangkat/2FA)."
        } else {
            "Backup ini TIDAK berisi data sesi — semua akun harus login ulang setelah restore."
        }
        AlertDialog.Builder(this)
            .setTitle("Restore Backup?")
            .setMessage(
                "Backup berisi ${backup.slots.size} slot.\n$sesiNote\n\n" +
                    "Daftar slot saat ini (${allSlots.size} akun) tetap ada — slot dari backup ditambahkan bila belum ada. " +
                    "Data sesi saat ini akan DIGANTI dengan sesi dari backup. Aplikasi akan restart setelah restore.",
            )
            .setNegativeButton("Batal", null)
            .setPositiveButton("Restore") { _, _ ->
                backup.settingsJson?.let { repo.applySettingsJson(it) }
                backup.webViewDir?.let { BackupManager.applyWebViewBackup(this, it) }
                mergeImported(backup.slots, "file backup")
                applyTheme()
                Toast.makeText(this, "Restore selesai — aplikasi restart.", Toast.LENGTH_LONG).show()
                restartApp()
            }
            .show()
    }

    private fun restartApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        startActivity(intent)
        finishAffinity()
    }

    companion object {
        // I-32: widget meminta MainActivity membuka satu slot langsung.
        const val EXTRA_OPEN_SLOT_ID = "extra_open_slot_id"

        /**
         * Jumlah kolom grid dari lebar layar (dp). Diuji di
         * 320/360/400/600/720/840/1000/1280dp — lihat BUILD-REPORT.md.
         * HP kecil 1 kolom, HP besar/tablet kecil 2 kolom, tablet
         * 10 inch 3 kolom, tablet 14 inch / layar sangat lebar 4 kolom.
         */
        fun gridSpanCount(widthDp: Int): Int = when {
            widthDp < 400 -> 1
            widthDp < 840 -> 2
            widthDp < 1200 -> 3
            else -> 4
        }
    }

    private fun mergeImported(imported: List<Slot>, source: String) {
        var added = 0
        var skipped = 0
        val existing = allSlots.map { it.service.lowercase() to it.url.lowercase() }.toSet()
        for (s in imported) {
            if (existing.contains(s.service.lowercase() to s.url.lowercase())) {
                skipped++
            } else {
                allSlots.add(s.copy(id = repo.nextId(allSlots)))
                added++
            }
        }
        persistAndRefresh()
        Toast.makeText(this, "Impor dari $source: $added ditambahkan, $skipped dilewati (sudah ada).", Toast.LENGTH_LONG).show()
    }
}
