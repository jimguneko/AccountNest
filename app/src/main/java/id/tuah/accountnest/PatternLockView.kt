package id.tuah.accountnest

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import kotlin.math.min

/**
 * Kunci pola 3x3 ala kunci layar HP (koreksi Jimmy 4 Des 21:41:
 * kunci kini hanya Sidik Jari / PIN / Pola). Pengguna menggambar pola minimal 4 titik; pola yang
 * dihasilkan berupa string indeks sel 0-8 (mis. "01258") — pola aslinya
 * TIDAK PERNAH disimpan, hanya hash SHA-256+salt-nya (lihat AppLock).
 * Tidak ada dependensi library pola pihak ketiga — view ini digambar
 * sendiri (Canvas) supaya build manual tetap offline.
 * titik HARUS terlihat (laporan Jimmy 4 Des 22:49:
 * dialog "Atur Pola" tampak kosong, tidak ada titik 3x3 sama sekali).
 * Penyebab: titik digambar sebagai lingkaran KOSONG (stroke 4dp)
 * dengan warna textColorSecondary tema — di tema gelap/emas warna itu
 * hampir sama dengan latar dialog abu-abu gelap, jadi titik menyatu
 * dengan latar. Perbaikan: titik lingkaran BERISI putih terang +
 * cincin oranye tebal, di atas latar grid navy sendiri yang jelas
 * berbeda dari latar dialog; titik terpilih isi oranye + cincin putih,
 * garis penghubung oranye tebal. Warna TIDAK lagi diambil dari tema.
 */
class PatternLockView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    /** Dipanggil saat pengguna selesai menggambar (jari diangkat). */
    var onPatternComplete: ((String) -> Unit)? = null

    init {
        // view HARUS clickable supaya sentuhan selalu sampai
        // ke onTouchEvent, termasuk di dalam dialog.
        isClickable = true
        isFocusable = true
    }

    private val selected = mutableListOf<Int>()
    private var touchX = -1f
    private var touchY = -1f
    private var tracking = false

    private val dotCenters = Array(9) { FloatArray(2) }
    private var cellSize = 0f
    private var dotRadius = 0f

    // warna TETAP (tidak dari tema): oranye + putih di atas
    // latar navy, kontras tinggi di tema terang maupun gelap.
    private val density = resources.displayMetrics.density
    private val orange = Color.parseColor("#FF6B1A")
    private val gridBgColor = Color.parseColor("#1B2A52")

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = orange
        strokeWidth = 12f * density
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    // Titik belum dipilih: isi putih terang + cincin oranye tebal.
    private val dotFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    // cincin ditipiskan (dulu 5dp, ikut membuat titik
    // terlihat raksasa) supaya proporsional dengan titik yang lebih kecil.
    private val dotRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = orange
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
    }
    // Titik sudah dipilih: isi oranye penuh + cincin putih tebal.
    private val dotSelectedFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = orange
        style = Paint.Style.FILL
    }
    private val dotSelectedRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
    }
    // Latar grid: kotak navy dengan garis tepi, jelas berbeda dari
    // latar dialog (abu-abu gelap / putih).
    private val gridBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = gridBgColor
        style = Paint.Style.FILL
    }
    private val gridBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = orange
        alpha = 140
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }

    // ukuran SELALU persegi (tinggi = lebar, dibatasi tinggi
    // yang tersedia), minimal 280dp. Versi lama bisa menghasilkan tinggi
    // 0 / bukan persegi bila height spec tidak seperti yang diduga.
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val minPx = (280 * resources.displayMetrics.density).toInt()
        val w = MeasureSpec.getSize(widthMeasureSpec).takeIf { it > 0 } ?: minPx
        val hSpec = MeasureSpec.getSize(heightMeasureSpec)
        val size = when (MeasureSpec.getMode(heightMeasureSpec)) {
            MeasureSpec.UNSPECIFIED -> w
            else -> if (hSpec > 0) min(w, hSpec) else w
        }.coerceAtLeast(minPx)
        setMeasuredDimension(w, size)
    }

    // hitung geometri dari ukuran aktual; dipanggil dari
    // onSizeChanged DAN secara defensif dari onDraw/addDotAt, supaya
    // grid tidak pernah punya cellSize 0 (titik tidak tercatat).
    private fun ensureGeometry() {
        if (cellSize > 0f) return
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        val pad = 36 * resources.displayMetrics.density
        val side = min(w, h) - pad * 2
        if (side <= 0) return
        cellSize = side / 3f
        // titik diperkecil (dulu cellSize*0.28, terlalu besar
        // sampai hampir tidak ada jarak antar titik) + padding panel
        // diperbesar supaya jarak antar titik lega seperti kunci pola HP.
        dotRadius = cellSize * 0.16f
        for (r in 0..2) for (c in 0..2) {
            dotCenters[r * 3 + c][0] = pad + cellSize * (c + 0.5f)
            dotCenters[r * 3 + c][1] = pad + cellSize * (r + 0.5f)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cellSize = 0f
        ensureGeometry()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        ensureGeometry()
        // latar grid sendiri: rounded-rect navy + garis tepi
        // oranye tipis, supaya area pola terlihat sebagai kotak
        // tersendiri yang jelas berbeda dari latar dialog.
        val bgPad = 4f * density
        val bgRect = RectF(bgPad, bgPad, width - bgPad, height - bgPad)
        val bgRadius = 24f * density
        canvas.drawRoundRect(bgRect, bgRadius, bgRadius, gridBgPaint)
        canvas.drawRoundRect(bgRect, bgRadius, bgRadius, gridBorderPaint)
        // Garis antar titik yang sudah dipilih + garis ke jari.
        if (selected.isNotEmpty()) {
            val path = Path()
            val first = dotCenters[selected[0]]
            path.moveTo(first[0], first[1])
            for (i in 1 until selected.size) {
                val p = dotCenters[selected[i]]
                path.lineTo(p[0], p[1])
            }
            if (tracking && touchX >= 0f) path.lineTo(touchX, touchY)
            canvas.drawPath(path, linePaint)
        }
        // 9 titik: lingkaran BERISI + cincin (bukan lingkaran kosong).
        for (i in 0..8) {
            val p = dotCenters[i]
            if (i in selected) {
                canvas.drawCircle(p[0], p[1], dotRadius, dotSelectedFillPaint)
                canvas.drawCircle(p[0], p[1], dotRadius, dotSelectedRingPaint)
            } else {
                canvas.drawCircle(p[0], p[1], dotRadius, dotFillPaint)
                canvas.drawCircle(p[0], p[1], dotRadius, dotRingPaint)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        ensureGeometry()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                selected.clear()
                tracking = true
                touchX = event.x
                touchY = event.y
                addDotAt(event.x, event.y)
                invalidate()
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                touchX = event.x
                touchY = event.y
                addDotAt(event.x, event.y)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracking = false
                invalidate()
                if (event.actionMasked == MotionEvent.ACTION_UP && selected.isNotEmpty()) {
                    val pattern = selected.joinToString("") { it.toString() }
                    // Biarkan garis terlihat sebentar sebelum dibersihkan.
                    postDelayed({ clearPattern() }, 250)
                    onPatternComplete?.invoke(pattern)
                } else {
                    clearPattern()
                }
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun addDotAt(x: Float, y: Float) {
        ensureGeometry()
        if (cellSize <= 0f) return
        var best = -1
        var bestDist = Float.MAX_VALUE
        for (i in 0..8) {
            val p = dotCenters[i]
            val d = hypot(x - p[0], y - p[1])
            if (d < bestDist) {
                bestDist = d
                best = i
            }
        }
        if (best >= 0 && bestDist <= cellSize * 0.6f && best !in selected) {
            // titik yang DILEWATI garis ikut tercatat (standar
            // kunci pola: 0 -> 2 melewati 1, 0 -> 8 melewati 4). Tanpa ini,
            // pola yang digambar cepat bisa berbeda antara saat atur dan
            // saat buka, sehingga pola selalu "salah".
            if (selected.isNotEmpty()) {
                val last = dotCenters[selected.last()]
                val cur = dotCenters[best]
                val midX = (last[0] + cur[0]) / 2f
                val midY = (last[1] + cur[1]) / 2f
                for (i in 0..8) {
                    if (i in selected || i == best) continue
                    val p = dotCenters[i]
                    if (hypot(midX - p[0], midY - p[1]) <= cellSize * 0.15f) {
                        selected.add(i)
                        break
                    }
                }
            }
            selected.add(best)
        }
    }

    fun clearPattern() {
        selected.clear()
        touchX = -1f
        touchY = -1f
        tracking = false
        invalidate()
    }
}
