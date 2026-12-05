package id.tuah.accountnest

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import org.json.JSONObject

/**
 * Penyimpanan slot + pengaturan aplikasi.
 * Sesuai koreksi Jimmy (4 Des 09:52): slot disimpan POLOS
 * (SharedPreferences biasa, JSON tanpa enkripsi) — praktis, dan supaya
 * backup/restore sesi login bisa jalan. Konsekuensi yang dicatat di UI:
 * file backup berisi sesi login aktif, jadi harus disimpan di tempat
 * aman dan jangan dibagikan ke orang lain.
 * jalur impor lama DIHAPUS (koreksi Jimmy 4 Des 21:44 —
 * semua akun sudah dipindahkan) — yang dipertahankan hanya Impor
 * Backup (ZIP).
 */
class SlotRepository(context: Context) {

    private val appContext = context.applicationContext

    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSlots(): MutableList<Slot> {
        val raw = prefs.getString(KEY_SLOTS, null)
        return Slot.listFromJson(raw).toMutableList()
    }

    fun saveSlots(slots: List<Slot>) {
        prefs.edit().putString(KEY_SLOTS, Slot.listToJson(slots)).apply()
    }

    fun nextId(slots: List<Slot>): Long = (slots.maxOfOrNull { it.id } ?: 0L) + 1

    /** Direktori data WebView (cookies, local storage, profil slot_<id>). */
    fun webViewDataDir(): File = File(appContext.applicationInfo.dataDir, "app_webview")

    // ---- Pengaturan aplikasi (disimpan di prefs yang sama) ----

    var themeMode: Int
        get() = prefs.getInt(KEY_THEME, THEME_SYSTEM)
        set(v) = prefs.edit().putInt(KEY_THEME, v).apply()

    var gridView: Boolean
        get() = prefs.getBoolean(KEY_GRID, false)
        set(v) = prefs.edit().putBoolean(KEY_GRID, v).apply()

    var sortMode: Int
        get() = prefs.getInt(KEY_SORT, SORT_FAVORITE)
        set(v) = prefs.edit().putInt(KEY_SORT, v).apply()

    // I-38: bahasa UI — "system" (ikuti sistem), "id", atau "en".
    var locale: String
        get() = prefs.getString(KEY_LOCALE, LOCALE_SYSTEM) ?: LOCALE_SYSTEM
        set(v) = prefs.edit().putString(KEY_LOCALE, v).apply()

    // Ukuran Font interface (Kecil 0 / Normal 1 / Besar 2).
    // Default Normal; ukuran dasar di layout sudah dikecilkan.
    var fontSizeMode: Int
        get() = prefs.getInt(KEY_FONT_SIZE, UiFont.NORMAL).coerceIn(0, 2)
        set(v) = prefs.edit().putInt(KEY_FONT_SIZE, v.coerceIn(0, 2)).apply()

    // Tema UI (14 pilihan, menu ⋮ → "Tema UI"). Default 0
    // (Biru Sporty + Oranye). Ikut tercadangkan di backup (I-26).
    var uiTheme: Int
        get() = prefs.getInt(KEY_UI_THEME, UI_THEME_SPORTY).coerceIn(0, UI_THEME_COUNT - 1)
        set(v) = prefs.edit().putInt(KEY_UI_THEME, v.coerceIn(0, UI_THEME_COUNT - 1)).apply()

    // kotak peringatan di layar utama bisa ditutup (✕) dan
    // pilihan itu tersimpan; tampilkan lagi lewat menu ⋮.
    var warningDismissed: Boolean
        get() = prefs.getBoolean(KEY_WARNING_DISMISSED, false)
        set(v) = prefs.edit().putBoolean(KEY_WARNING_DISMISSED, v).apply()

    // I-26: pengaturan yang ikut tercadangkan di backup ZIP.
    // Sengaja TIDAK termasuk PIN/biometrik — kunci tidak ikut dibackup.
    fun settingsToJson(): String = JSONObject().apply {
        put("themeMode", themeMode)
        put("gridView", gridView)
        put("sortMode", sortMode)
        put("locale", locale)
        put("fontSizeMode", fontSizeMode)
        put("uiTheme", uiTheme)
        put("warningDismissed", warningDismissed)
    }.toString()

    fun applySettingsJson(raw: String?) {
        if (raw.isNullOrBlank()) return
        try {
            val o = JSONObject(raw)
            themeMode = o.optInt("themeMode", themeMode)
            gridView = o.optBoolean("gridView", gridView)
            sortMode = o.optInt("sortMode", sortMode)
            val loc = o.optString("locale", "")
            if (loc in setOf(LOCALE_SYSTEM, LOCALE_ID, LOCALE_EN)) locale = loc
            if (o.has("fontSizeMode")) fontSizeMode = o.optInt("fontSizeMode", fontSizeMode)
            if (o.has("uiTheme")) uiTheme = o.optInt("uiTheme", uiTheme)
            if (o.has("warningDismissed")) warningDismissed = o.optBoolean("warningDismissed", warningDismissed)
        } catch (_: Exception) {
        }
    }

    companion object {
        const val PREFS_NAME = "accountnest_ultimate"
        const val KEY_SLOTS = "slots_json"

        const val KEY_THEME = "theme_mode"
        const val KEY_GRID = "grid_view"
        const val KEY_SORT = "sort_mode"
        const val KEY_LOCALE = "locale"
        const val KEY_FONT_SIZE = "font_size_mode"
        const val KEY_UI_THEME = "ui_theme"
        const val KEY_WARNING_DISMISSED = "warning_dismissed"
        const val LOCALE_SYSTEM = "system"
        const val LOCALE_ID = "id"
        const val LOCALE_EN = "en"

        const val THEME_SYSTEM = 0
        const val THEME_LIGHT = 1
        const val THEME_DARK = 2

        // indeks Tema UI (lihat UiTheme + R.array.ui_theme_names;
        // urutan HARUS sama). Default SPORTY.
        const val UI_THEME_SPORTY = 0
        const val UI_THEME_EXPRESSIVE = 1
        const val UI_THEME_MINIMAL = 2
        const val UI_THEME_DARK_PREMIUM = 3
        const val UI_THEME_COLORFUL_CATEGORY = 4
        const val UI_THEME_BLACK_GOLD = 5
        const val UI_THEME_TEAL = 6
        const val UI_THEME_BOLD_COLORS = 7
        const val UI_THEME_CYBERPUNK = 8
        const val UI_THEME_GLASS = 9
        const val UI_THEME_Y2K = 10
        const val UI_THEME_AURORA = 11
        const val UI_THEME_NEUMORPHISM = 12
        const val UI_THEME_PASTEL = 13
        const val UI_THEME_COUNT = 14

        const val SORT_FAVORITE = 0
        const val SORT_ALPHA = 1
        const val SORT_LAST_OPENED = 2
        const val SORT_MOST_OPENED = 3
        const val SORT_NEWEST = 4
    }
}
