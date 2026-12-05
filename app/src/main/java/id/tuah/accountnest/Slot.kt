package id.tuah.accountnest

import org.json.JSONArray
import org.json.JSONObject

/**
 * Satu akun web (slot). Skema JSON
 * (id, service, label, category, url, colorIndex, favorite) ditambah
 * field opsional baru; field lama yang tidak dikenal diabaikan.
 */
data class Slot(
    val id: Long,
    var service: String,
    var label: String,
    var category: String,
    var url: String,
    var colorIndex: Int,
    var favorite: Boolean,
    var lastOpenedAt: Long = 0L,
    var openCount: Int = 0,
    // I-14: blokir pelacak/iklan per slot (default mati supaya login tidak rusak).
    var blockTrackers: Boolean = false,
    // I-40: proxy per slot — 0 = tidak pakai, 1 = HTTP, 2 = SOCKS5.
    var proxyType: Int = PROXY_NONE,
    var proxyHost: String = "",
    var proxyPort: Int = 0,
) {
    fun profileName(): String = "slot_$id"

    fun initial(): String =
        service.trim().takeIf { it.isNotEmpty() }?.substring(0, 1)?.uppercase().orEmpty().ifEmpty { "?" }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("service", service)
        put("label", label)
        put("category", category)
        put("url", url)
        put("colorIndex", colorIndex)
        put("favorite", favorite)
        if (lastOpenedAt > 0) put("lastOpenedAt", lastOpenedAt)
        if (openCount > 0) put("openCount", openCount)
        if (blockTrackers) put("blockTrackers", true)
        if (proxyType != PROXY_NONE) {
            put("proxyType", proxyType)
            put("proxyHost", proxyHost)
            put("proxyPort", proxyPort)
        }
    }

    companion object {
        val PALETTE = intArrayOf(
            0xFF0F766E.toInt(), 0xFF2563EB.toInt(), 0xFF7C3AED.toInt(), 0xFFDB2777.toInt(),
            0xFFEA580C.toInt(), 0xFF16A34A.toInt(), 0xFFCA8A04.toInt(), 0xFF475569.toInt(),
        )
        val COLOR_NAMES = arrayOf("Tosca", "Biru", "Ungu", "Pink", "Oranye", "Hijau", "Emas", "Abu")

        fun fromJson(o: JSONObject): Slot {
            return Slot(
                id = o.getLong("id"),
                service = o.optString("service", ""),
                label = o.optString("label", ""),
                category = o.optString("category", PresetCatalog.CAT_AI),
                url = o.optString("url", ""),
                colorIndex = o.optInt("colorIndex", 0),
                favorite = o.optBoolean("favorite", false),
                lastOpenedAt = o.optLong("lastOpenedAt", 0L),
                openCount = o.optInt("openCount", 0),
                blockTrackers = o.optBoolean("blockTrackers", false),
                proxyType = o.optInt("proxyType", PROXY_NONE),
                proxyHost = o.optString("proxyHost", ""),
                proxyPort = o.optInt("proxyPort", 0),
            )
        }

        const val PROXY_NONE = 0
        const val PROXY_HTTP = 1
        const val PROXY_SOCKS5 = 2

        fun listToJson(slots: List<Slot>): String {
            val arr = JSONArray()
            slots.forEach { arr.put(it.toJson()) }
            return arr.toString()
        }

        fun listFromJson(raw: String?): List<Slot> {
            if (raw.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(raw)
                List(arr.length()) { i -> fromJson(arr.getJSONObject(i)) }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}
