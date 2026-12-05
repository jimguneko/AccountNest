package id.tuah.accountnest

import android.content.Context
import android.webkit.CookieManager
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Backup / restore ZIP yang MEMBAWA SESI LOGIN (I-23 hasil koreksi
 * Jimmy 4 Des 09:52).
 * Isi ZIP:
 * - slots.json: daftar slot (skema backup + field baru)
 * - settings.json: tema, tampilan, sortir
 * - webview/: salinan direktori data WebView (app_webview),
 * berisi cookies, local storage, dan data profil
 * tiap slot (slot_<id>). Sesi login ikut pindah.
 * - MANIFEST.txt: info backup (versi, tanggal, jumlah slot)
 * JUJUR DI UI: restore di HP lain biasanya langsung login — TAPI sebagian
 * layanan mengikat sesi ke perangkat / 2FA / sidik jari, jadi bisa tetap
 * minta login ulang. Itu di luar kendali aplikasi. File backup berisi
 * sesi login AKTIF: simpan di tempat aman, JANGAN dibagikan.
 */
object BackupManager {

    private val SKIP_DIRS = setOf(
        "Cache", "GPUCache", "Code Cache", "Crashpad",
        "Service Worker", "DawnCache", "GraphiteDawnCache",
    )
    private val SKIP_SUFFIXES = listOf(".lock", ".tmp", ".log")

    data class ImportedBackup(
        val slots: List<Slot>,
        val settingsJson: String?,
        val webViewDir: File?,
    )

    fun exportBackup(
        context: Context,
        slots: List<Slot>,
        settingsJson: String,
        out: OutputStream,
    ) {
        // Pastikan cookies terbaru sudah tersimpan ke disk.
        try {
            CookieManager.getInstance().flush()
        } catch (_: Exception) {
        }
        ZipOutputStream(out).use { zip ->
            val date = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale("in", "ID")).format(Date())
            zip.putNextEntry(ZipEntry("MANIFEST.txt"))
            zip.write(
                ("AccountNest Ultimate backup\nversi=1.0\ntanggal=$date\njumlah_slot=${slots.size}\n" +
                    "PERINGATAN: file ini berisi sesi login aktif. Simpan di tempat aman, jangan dibagikan.\n").toByteArray(Charsets.UTF_8),
            )
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("slots.json"))
            zip.write(Slot.listToJson(slots).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("settings.json"))
            zip.write(settingsJson.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            val webDir = File(context.applicationInfo.dataDir, "app_webview")
            if (webDir.exists()) {
                addDirToZip(zip, webDir, "webview/")
            }
        }
    }

    private fun addDirToZip(zip: ZipOutputStream, dir: File, prefix: String) {
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (child.name in SKIP_DIRS) continue
            if (SKIP_SUFFIXES.any { child.name.endsWith(it) }) continue
            val entryName = prefix + child.name
            if (child.isDirectory) {
                addDirToZip(zip, child, "$entryName/")
            } else {
                try {
                    zip.putNextEntry(ZipEntry(entryName))
                    FileInputStream(child).use { it.copyTo(zip) }
                    zip.closeEntry()
                } catch (_: Exception) {
                }
            }
        }
    }

    /** Baca ZIP backup ke staging; belum mengubah data apa pun. */
    fun importBackup(context: Context, input: InputStream): ImportedBackup {
        val staging = File(context.cacheDir, "restore-staging")
        staging.deleteRecursively()
        staging.mkdirs()
        var slotsJson: String? = null
        var settingsJson: String? = null
        var hasWebView = false
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                when {
                    name == "slots.json" -> {
                        slotsJson = zip.readBytes().toString(Charsets.UTF_8)
                    }
                    name == "settings.json" -> {
                        settingsJson = zip.readBytes().toString(Charsets.UTF_8)
                    }
                    name.startsWith("webview/") && !entry.isDirectory -> {
                        hasWebView = true
                        val target = File(staging, name.removePrefix("webview/"))
                        target.parentFile?.mkdirs()
                        FileOutputStream(target).use { out -> zip.copyTo(out) }
                    }
                    else -> {
                        // MANIFEST.txt dan entri lain: abaikan isinya.
                        zip.readBytes()
                    }
                }
                entry = zip.nextEntry
            }
        }
        val slots = Slot.listFromJson(slotsJson)
        return ImportedBackup(
            slots = slots,
            settingsJson = settingsJson,
            webViewDir = if (hasWebView) staging else null,
        )
    }

    /**
     * Terapkan data sesi dari staging ke direktori WebView aplikasi.
     * Panggil hanya saat tidak ada WebView aktif, lalu restart aplikasi.
     */
    fun applyWebViewBackup(context: Context, stagingDir: File) {
        val target = File(context.applicationInfo.dataDir, "app_webview")
        try {
            if (target.exists()) target.deleteRecursively()
        } catch (_: Exception) {
        }
        target.mkdirs()
        stagingDir.listFiles()?.forEach { child ->
            try {
                if (child.isDirectory) child.copyRecursively(File(target, child.name), overwrite = true)
                else child.copyTo(File(target, child.name), overwrite = true)
            } catch (_: Exception) {
            }
        }
    }
}
