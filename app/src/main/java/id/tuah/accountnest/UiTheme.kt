package id.tuah.accountnest

import android.content.Context
import android.util.TypedValue
import androidx.annotation.AttrRes
import androidx.annotation.StyleRes

/**
 * 14 Tema UI (menu ⋮ → "Tema UI").
 * Cara kerja: setiap tema adalah satu style lengkap di themes.xml
 * (palet tetap + atribut kustom app*). Pilihan pengguna tersimpan di
 * SlotRepository.uiTheme (ikut backup/restore settings, I-26).
 * Activity memanggil setTheme(UiTheme.resId(...)) SEBELUM
 * super.onCreate, jadi seluruh tampilan — toolbar, tombol, chip,
 * kartu, latar, dialog — langsung memakai palet yang dipilih; ganti
 * tema hanya butuh recreate() (tanpa restart manual).
 * Warna per slot (PALETTE Slot.kt: Muse 1 hijau, Muse 2 biru, dst.)
 * TIDAK disentuh tema mana pun — tetap berlaku di semua tema.
 */
object UiTheme {
    const val SPORTY = 0
    const val EXPRESSIVE = 1
    const val MINIMAL = 2
    const val DARK_PREMIUM = 3
    const val COLORFUL_CATEGORY = 4
    const val BLACK_GOLD = 5
    const val TEAL = 6
    const val BOLD_COLORS = 7
    const val CYBERPUNK = 8
    const val GLASS = 9
    const val Y2K = 10
    const val AURORA = 11
    const val NEUMORPHISM = 12
    const val PASTEL = 13
    const val COUNT = 14

    @StyleRes
    fun resId(uiTheme: Int): Int = when (uiTheme.coerceIn(0, COUNT - 1)) {
        SPORTY -> R.style.Theme_AccountNest
        EXPRESSIVE -> R.style.Theme_AccountNest_Expressive
        MINIMAL -> R.style.Theme_AccountNest_Minimal
        DARK_PREMIUM -> R.style.Theme_AccountNest_DarkPremium
        COLORFUL_CATEGORY -> R.style.Theme_AccountNest_ColorfulCategory
        BLACK_GOLD -> R.style.Theme_AccountNest_BlackGold
        TEAL -> R.style.Theme_AccountNest_Teal
        BOLD_COLORS -> R.style.Theme_AccountNest_BoldColors
        CYBERPUNK -> R.style.Theme_AccountNest_Cyberpunk
        GLASS -> R.style.Theme_AccountNest_Glass
        Y2K -> R.style.Theme_AccountNest_Y2K
        AURORA -> R.style.Theme_AccountNest_Aurora
        NEUMORPHISM -> R.style.Theme_AccountNest_Neumorphism
        PASTEL -> R.style.Theme_AccountNest_Pastel
        else -> R.style.Theme_AccountNest
    }
}

/**
 * Baca warna dari atribut tema yang sedang aktif.
 * Pengganti ContextCompat.getColor(R.color....) untuk semua warna yang
 * harus mengikuti tema — R.color.* adalah nilai TETAP (dan masih
 * terpengaruh values-night), sedangkan atribut ini berubah per tema.
 */
fun Context.themeColor(@AttrRes attr: Int): Int {
    val tv = TypedValue()
    return if (theme.resolveAttribute(attr, tv, true)) tv.data else 0xFF000000.toInt()
}
