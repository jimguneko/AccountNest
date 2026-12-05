package id.tuah.accountnest

import android.util.TypedValue
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.widget.Toolbar

/**
 * Ukuran Font interface (bukan WebView).
 * Jimmy bilang font menu/judul/daftar di kebesaran (4 Des 18:09),
 * jadi ukuran DASAR di layout sudah dikecilkan (judul toolbar 20→18sp,
 * nama akun 16→14sp, label 13→11sp, meta 11→10sp, tagline 13→12sp,
 * peringatan 12→11sp, huruf awal 22→17sp). Di atas itu, pengguna
 * memilih Kecil / Normal / Besar di menu ⋮ → "Ukuran Font"; pilihan
 * tersimpan di SlotRepository.fontSizeMode dan ikut tercadangkan (I-26).
 * Skala: Kecil 0.85x, Normal 1.0x (default), Besar 1.15x.
 */
object UiFont {
    const val SMALL = 0
    const val NORMAL = 1
    const val LARGE = 2

    fun scale(mode: Int): Float = when (mode) {
        SMALL -> 0.85f
        LARGE -> 1.15f
        else -> 1.0f
    }

    fun TextView.setScaledSize(baseSp: Float, mode: Int) {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp * scale(mode))
    }

    /** Judul toolbar dibuat AppCompat di dalam Toolbar — cari TextView
     * yang teksnya sama dengan judul, lalu atur ukurannya. */
    fun applyToolbarTitle(toolbar: Toolbar, mode: Int) {
        val title = toolbar.title?.toString().orEmpty()
        val subtitle = toolbar.subtitle?.toString().orEmpty()
        fun walk(group: ViewGroup) {
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (child is TextView) {
                    val t = child.text?.toString().orEmpty()
                    when {
                        t.isNotEmpty() && t == title -> child.setScaledSize(18f, mode)
                        t.isNotEmpty() && t == subtitle -> child.setScaledSize(12f, mode)
                    }
                } else if (child is ViewGroup) {
                    walk(child)
                }
            }
        }
        walk(toolbar)
    }
}
