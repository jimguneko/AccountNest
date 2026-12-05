package id.tuah.accountnest

/**
 * I-37: beri tahu bila URL preset berubah. Slot yang nama layanannya
 * cocok dengan preset, tapi URL-nya berbeda dari URL preset saat ini
 * (mis. layanan pindah domain), ditawarkan untuk diperbarui.
 * Tidak ada yang diubah otomatis — pengguna yang mengetuk "Perbarui".
 */
object PresetChecker {

    data class Mismatch(val slot: Slot, val presetUrl: String)

    fun findMismatches(slots: List<Slot>): List<Mismatch> {
        val byName = PresetCatalog.PRESETS.associateBy { it.service.lowercase() }
        return slots.mapNotNull { slot ->
            val preset = byName[slot.service.lowercase()] ?: return@mapNotNull null
            if (normalize(slot.url) != normalize(preset.url)) {
                Mismatch(slot, preset.url)
            } else {
                null
            }
        }
    }

    private fun normalize(url: String): String =
        url.trim().lowercase().removeSuffix("/")
}
