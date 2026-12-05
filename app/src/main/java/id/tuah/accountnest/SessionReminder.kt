package id.tuah.accountnest

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * I-35: pengingat sesi — akun yang sudah 30 hari tidak dibuka, sesi
 * loginnya mungkin sudah habis. Notifikasi LOKAL saja (tanpa server,
 * tanpa akun, tanpa data keluar dari HP).
 * Batasan jujur: tidak ada WorkManager di repo offline sandbox, jadi
 * tidak ada pengecekan terjadwal di latar belakang. Pengecekan jalan
 * saat aplikasi dibuka + saat pengguna mengetuk menu "Periksa sesi lama".
 * Itu cukup untuk tujuannya: mencegah kaget saat akun dibutuhkan
 * ternyata sudah logout.
 */
object SessionReminder {

    const val REMINDER_DAYS = 30L
    private const val CHANNEL_ID = "accountnest_reminder"
    private const val NOTIF_ID = 1001

    /** Slot yang terakhir dibuka lebih dari 30 hari lalu. */
    fun staleSlots(slots: List<Slot>, now: Long = System.currentTimeMillis()): List<Slot> {
        val limit = REMINDER_DAYS * 24L * 60L * 60L * 1000L
        return slots.filter { it.lastOpenedAt > 0 && now - it.lastOpenedAt > limit }
            .sortedBy { it.lastOpenedAt }
    }

    /** Kirim notifikasi lokal bila ada slot lama. Kembalikan daftarnya. */
    fun checkAndNotify(context: Context, slots: List<Slot>): List<Slot> {
        val stale = staleSlots(slots)
        if (stale.isEmpty()) return emptyList()
        createChannel(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val pending = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val names = stale.take(3).joinToString(", ") { it.service }
        val more = if (stale.size > 3) " +${stale.size - 3} akun lain" else ""
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Sesi akun mungkin sudah habis")
            .setContentText("$names$more — sudah 30 hari tidak dibuka. Buka & cek loginnya.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    stale.joinToString("\n") { "• ${it.service} — ${it.label}" } +
                        "\n\nBuka & cek loginnya sebelum dibutuhkan.",
                ),
            )
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIF_ID, notif)
        } catch (_: Exception) {
            // Izin notifikasi belum diberikan — pengingat tetap tampil
            // di dalam aplikasi lewat dialog menu "Periksa sesi lama".
        }
        return stale
    }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Pengingat sesi",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Mengingatkan akun yang sudah 30 hari tidak dibuka"
        }
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        mgr.createNotificationChannel(channel)
    }
}
