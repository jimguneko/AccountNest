package id.tuah.accountnest

import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.LayoutInflater
import id.tuah.accountnest.UiFont.setScaledSize
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.PopupMenu
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// kartu COMPACT: hanya badge + nama + email + meta + tombol
// "Buka". 3 tombol lingkaran di kanan kartu DIHAPUS TOTAL (Jimmy 4 Des
// 19:04: tidak berguna dan tidak bisa diklik — jangan cuma diperbaiki
// warnanya). Penggantinya: geser kanan = favorit, geser kiri = hapus
// (I-31, ItemTouchHelper di MainActivity), tahan kartu = popup menu
// (Favorit / Edit / Tambah Varian / Hapus). Favorit ditandai "★" di
// depan nama. Warna huruf awal tetap warna pilihan slot (PALETTE 8
// warna bawaan — TIDAK diubah), hanya cincin oranye (aksen Biru
// Sporty) di sekelilingnya. Di mode grid tombol "Buka" disembunyikan
// (ketuk kartu = buka) supaya kartu grid tidak sesak.
class SlotAdapter(
    private val listener: Listener,
    private val fontMode: Int = UiFont.NORMAL,
) : RecyclerView.Adapter<SlotAdapter.VH>() {

    interface Listener {
        fun onOpen(slot: Slot)
        fun onToggleFavorite(slot: Slot)
        fun onAddVariant(slot: Slot)
        fun onEdit(slot: Slot)
        fun onDelete(slot: Slot)
    }

    private val items = mutableListOf<Slot>()
    private var gridMode = false

    fun setGridMode(grid: Boolean) {
        if (gridMode != grid) {
            gridMode = grid
            notifyDataSetChanged()
        }
    }

    fun submit(slots: List<Slot>) {
        items.clear()
        items.addAll(slots)
        notifyDataSetChanged()
    }

    // I-31: dipakai swipe gesture (geser kanan = favorit, geser kiri = hapus).
    fun getItem(position: Int): Slot? = items.getOrNull(position)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_slot, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(h: VH, position: Int) {
        val s = items[position]
        // Favorit ditandai bintang di depan nama (pengganti tombol ☆ lama).
        h.name.text = if (s.favorite) "★ ${s.service}" else s.service
        h.label.text = if (s.label.isBlank()) s.category else s.label
        h.initial.text = s.initial()
        // Ukuran dasar COMPACT (17/14/11/10sp), lalu diskalakan
        // dengan pengaturan Ukuran Font.
        h.initial.setScaledSize(17f, fontMode)
        h.name.setScaledSize(14f, fontMode)
        h.label.setScaledSize(11f, fontMode)
        h.meta.setScaledSize(10f, fontMode)
        h.open.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f * UiFont.scale(fontMode))
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            // Isi = warna pilihan slot (8 warna bawaan, tidak diubah);
            // cincin = aksen tema yang sedang aktif (dulu oranye
            // tetap dari R.color.accent).
            setColor(Slot.PALETTE[Math.abs(s.colorIndex) % Slot.PALETTE.size])
            val strokePx = (3f * h.initial.resources.displayMetrics.density).toInt()
            setStroke(strokePx, h.initial.context.themeColor(R.attr.colorSecondary))
        }
        h.initial.background = bg
        val meta = buildString {
            append(s.category)
            if (s.openCount > 0) {
                append(" · Dibuka ${s.openCount}x")
                if (s.lastOpenedAt > 0) {
                    val fmt = SimpleDateFormat("d MMM yyyy HH:mm", Locale("in", "ID"))
                    append(" · ").append(fmt.format(Date(s.lastOpenedAt)))
                }
            }
        }
        h.meta.text = meta
        // Mode grid: tombol "Buka" disembunyikan, ketuk kartu = buka.
        h.open.visibility = if (gridMode) View.GONE else View.VISIBLE
        h.open.setOnClickListener { listener.onOpen(s) }
        h.itemView.setOnClickListener { listener.onOpen(s) }
        // tahan kartu = menu Edit / Tambah Varian / Hapus / Favorit
        // (pengganti tombol ⋮ yang sudah dihapus dari kartu).
        h.itemView.setOnLongClickListener { v ->
            val pm = PopupMenu(v.context, v)
            pm.menu.add(if (s.favorite) "☆ Hapus favorit" else "★ Jadikan favorit")
            pm.menu.add("Edit")
            pm.menu.add("Tambah Varian")
            pm.menu.add("Hapus")
            pm.setOnMenuItemClickListener { item: MenuItem ->
                when (item.title.toString()) {
                    "Edit" -> listener.onEdit(s)
                    "Tambah Varian" -> listener.onAddVariant(s)
                    "Hapus" -> listener.onDelete(s)
                    else -> listener.onToggleFavorite(s)
                }
                true
            }
            pm.show()
            true
        }
    }

    override fun getItemCount(): Int = items.size

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val initial: TextView = v.findViewById(R.id.initialText)
        val name: TextView = v.findViewById(R.id.nameText)
        val label: TextView = v.findViewById(R.id.labelText)
        val meta: TextView = v.findViewById(R.id.metaText)
        val open: Button = v.findViewById(R.id.openButton)
    }
}
