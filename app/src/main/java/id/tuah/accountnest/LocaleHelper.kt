package id.tuah.accountnest

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/**
 * I-38: bahasa UI — Indonesia / Inggris / ikuti sistem.
 * Diterapkan lewat per-app locales AppCompat, jadi berlaku untuk
 * semua Activity tanpa restart manual per layar. String yang
 * diterjemahkan ada di res/values (Indonesia) dan res/values-en.
 */
object LocaleHelper {

    fun apply(locale: String) {
        when (locale) {
            SlotRepository.LOCALE_ID -> AppCompatDelegate.setApplicationLocales(
                LocaleListCompat.forLanguageTags("id"),
            )
            SlotRepository.LOCALE_EN -> AppCompatDelegate.setApplicationLocales(
                LocaleListCompat.forLanguageTags("en"),
            )
            else -> AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
        }
    }
}
