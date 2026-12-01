package com.uygar.essentiallite

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Asistan açılırken ekranın üstüne çizilen seçici; telefonun kendi metin seçimi gibi çalışır.
 * Her kelime ve her QR kod ekranda gerçekte durduğu yerdedir.
 *
 * Kelime: dokununca seçilir; iki ucundaki tutamaçlar seçimi kelime kelime, satır satır genişletir; bir kelimeden
 * başlayıp sürüklemek de aralık seçer. Üstünde KOPYALA / TÜMÜ çubuğu çıkar.
 * QR: köşe işaretleriyle gösterilir; dokununca içeriği okunur ve üstünde AÇ (açılabilirse) / KOPYALA çubuğu çıkar.
 * Boş yere dokunmak asistanı kapatır.
 */
class OcrPick(ctx: Context) : View(ctx) {
    class Word(val text: String, val r: RectF, val line: Int)
    class Qr(val raw: String, val r: RectF)

    var onEmpty: () -> Unit = {}
    var onCopy: (String) -> Unit = {}
    var onSelection: (text: String, count: Int) -> Unit = { _, _ -> }
    /** QR seçilince (içeriğiyle) ya da seçim kalkınca (null) çağrılır. */
    var onQr: (String?) -> Unit = {}
    var onQrOpen: (String) -> Unit = {}
    var onQrCopy: (String) -> Unit = {}

    private var words: List<Word> = emptyList()
    private var qrs: List<Qr> = emptyList()
    private var s = -1
    private var e = -1
    private var qrSel = -1

    private val d = ctx.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FFFFFF }
    private val handleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.RED }
    private val handleEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2 * d; color = 0xFFFFFFFF.toInt() }
    private val stem = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2 * d; color = Ui.RED }
    private val barFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF2161616.toInt() }
    private val barEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = d; color = 0xFF3A3A3A.toInt() }
    private val barText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt(); textSize = 13 * d; typeface = android.graphics.Typeface.MONOSPACE
        isFakeBoldText = true; letterSpacing = 0.1f; textAlign = Paint.Align.CENTER
    }
    private val qrCorner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 3 * d; color = Ui.RED; strokeCap = Paint.Cap.ROUND
    }
    private val qrFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33F0303A }

    /** Çubuk düğmeleri: ekran koordinatında dikdörtgen + etiket + işlem. */
    private class Btn(val r: RectF, val label: String, val act: () -> Unit)
    private var btns: List<Btn> = emptyList()

    private var downX = 0f
    private var downY = 0f
    private var downWord = -1
    private var downQr = -1
    private var moved = false
    private var mode = 0 // 0 dokunma/aralık, 1 başlangıç tutamacı, 2 bitiş tutamacı, 3 çubuk

    fun setWords(w: List<Word>) {
        words = w
        s = -1; e = -1
        changed()
    }

    fun setQrs(q: List<Qr>) {
        qrs = q
        qrSel = -1
        invalidate()
    }

    fun clear() {
        words = emptyList()
        qrs = emptyList()
        s = -1; e = -1; qrSel = -1
        btns = emptyList()
        invalidate()
    }

    fun clearSelection() {
        s = -1; e = -1
        changed()
    }

    /** Dokunulabilir öğe sayısı (kelimeler + QR'lar). */
    val lineCount get() = words.size + qrs.size
    val hasQr get() = qrs.isNotEmpty()
    val selectedQr: String? get() = if (qrSel >= 0) qrs[qrSel].raw else null

    /** Seçili kelimeler okuma sırasıyla; satır değişince alt satıra geçilir. */
    fun selectedText(): String {
        if (s < 0) return ""
        val sb = StringBuilder()
        for (i in s..e) {
            if (i > s) sb.append(if (words[i].line != words[i - 1].line) "\n" else " ")
            sb.append(words[i].text)
        }
        return sb.toString()
    }

    private fun changed() {
        invalidate()
        onSelection(selectedText(), if (s < 0) 0 else e - s + 1)
    }

    private fun selectQr(i: Int) {
        qrSel = i
        if (i >= 0) { s = -1; e = -1; onSelection("", 0) }
        onQr(if (i >= 0) qrs[i].raw else null)
        invalidate()
    }

    private fun hit(x: Float, y: Float): Int {
        val pad = 5 * d
        var best = -1
        var bestArea = Float.MAX_VALUE
        words.forEachIndexed { i, w ->
            if (x >= w.r.left - pad && x <= w.r.right + pad && y >= w.r.top - pad && y <= w.r.bottom + pad) {
                val a = w.r.width() * w.r.height()
                if (a < bestArea) { best = i; bestArea = a }
            }
        }
        return best
    }

    private fun hitQr(x: Float, y: Float): Int {
        val pad = 10 * d
        qrs.forEachIndexed { i, q ->
            if (x >= q.r.left - pad && x <= q.r.right + pad && y >= q.r.top - pad && y <= q.r.bottom + pad) return i
        }
        return -1
    }

    /** Parmağa en yakın kelime (tutamaç sürüklerken her zaman bir kelime döner). */
    private fun nearest(x: Float, y: Float): Int {
        var best = -1
        var bestD = Float.MAX_VALUE
        words.forEachIndexed { i, w ->
            val dx = max(max(w.r.left - x, x - w.r.right), 0f)
            val dy = max(max(w.r.top - y, y - w.r.bottom), 0f)
            val dist = dx * dx + dy * dy * 3f
            if (dist < bestD) { bestD = dist; best = i }
        }
        return best
    }

    private fun startHandle() = if (s >= 0) floatArrayOf(words[s].r.left, words[s].r.bottom + 12 * d) else null
    private fun endHandle() = if (e >= 0) floatArrayOf(words[e].r.right, words[e].r.bottom + 12 * d) else null

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val x = ev.rawX
        val y = ev.rawY
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = x; downY = y; moved = false
                downWord = hit(x, y)
                downQr = hitQr(x, y)
                mode = 0
                val sh = startHandle()
                val eh = endHandle()
                val r = 30 * d
                if (btns.any { it.r.contains(x, y) }) mode = 3
                else if (sh != null && hypot(x - sh[0], y - sh[1]) < r) mode = 1
                else if (eh != null && hypot(x - eh[0], y - eh[1]) < r) mode = 2
            }
            MotionEvent.ACTION_MOVE -> {
                if (hypot(x - downX, y - downY) > slop) moved = true
                if (!moved) return true
                val w = nearest(x, y)
                if (w < 0) return true
                when (mode) {
                    1 -> { if (w > e) { s = e; e = w; mode = 2 } else s = w; changed() }
                    2 -> { if (w < s) { e = s; s = w; mode = 1 } else e = w; changed() }
                    0 -> if (downWord >= 0 && downQr < 0) { qrSelClear(); s = min(downWord, w); e = max(downWord, w); changed() }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (mode == 3) {
                    btns.firstOrNull { it.r.contains(x, y) }?.act?.invoke()
                } else if (!moved && mode == 0) {
                    when {
                        // QR kelimeden önce: QR'ın üstündeki yazı da bir kelime sayılabilir, ama kullanıcı QR'a dokunuyor.
                        downQr >= 0 -> selectQr(if (qrSel == downQr) -1 else downQr)
                        downWord >= 0 -> {
                            qrSelClear()
                            if (s == downWord && e == downWord) { s = -1; e = -1 } else { s = downWord; e = downWord }
                            changed()
                        }
                        else -> onEmpty()
                    }
                }
            }
        }
        return true
    }

    private fun qrSelClear() { if (qrSel >= 0) { qrSel = -1; onQr(null) } }

    private fun bar(c: Canvas, left: Float, top: Float, bottom: Float, items: List<Pair<String, () -> Unit>>) {
        val pad = 28 * d
        val widths = items.map { barText.measureText(it.first) + pad }
        val bw = widths.sum()
        val bh = 44 * d
        var by = top - bh - 20 * d
        if (by < 90 * d) by = bottom + 48 * d
        val bx = left.coerceIn(8 * d, width - bw - 8 * d)
        val rr = RectF(bx, by, bx + bw, by + bh)
        c.drawRoundRect(rr, bh / 2, bh / 2, barFill)
        c.drawRoundRect(rr, bh / 2, bh / 2, barEdge)
        val base = rr.centerY() - (barText.descent() + barText.ascent()) / 2
        var x0 = rr.left
        val list = mutableListOf<Btn>()
        items.forEachIndexed { i, it ->
            c.drawText(it.first, x0 + widths[i] / 2, base, barText)
            list += Btn(RectF(x0, rr.top, x0 + widths[i], rr.bottom), it.first, it.second)
            x0 += widths[i]
        }
        btns = list
    }

    override fun onDraw(c: Canvas) {
        btns = emptyList()
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        c.save()
        c.translate(-loc[0].toFloat(), -loc[1].toFloat())

        // QR kodlar: köşe işaretleri (seçiliyse hafif dolgu); işaretler dokunulabilir olduklarını gösterir.
        qrs.forEachIndexed { i, q ->
            val r = RectF(q.r.left - 6 * d, q.r.top - 6 * d, q.r.right + 6 * d, q.r.bottom + 6 * d)
            if (i == qrSel) c.drawRoundRect(r, 6 * d, 6 * d, qrFill)
            val len = min(min(r.width(), r.height()) / 3f, 28 * d)
            for ((cx, cy, dx, dy) in listOf(
                listOf(r.left, r.top, 1f, 1f), listOf(r.right, r.top, -1f, 1f),
                listOf(r.left, r.bottom, 1f, -1f), listOf(r.right, r.bottom, -1f, -1f)
            )) {
                c.drawLine(cx, cy, cx + dx * len, cy, qrCorner)
                c.drawLine(cx, cy, cx, cy + dy * len, qrCorner)
            }
        }
        if (qrSel >= 0) {
            val q = qrs[qrSel]
            val raw = q.raw
            val openable = Regex("""^(https?://|tel:|mailto:|geo:|sms:|smsto:)""", RegexOption.IGNORE_CASE).containsMatchIn(raw.trim())
            val items = mutableListOf<Pair<String, () -> Unit>>()
            if (openable) items += T("OPEN", "AÇ") to { onQrOpen(raw) }
            items += T("COPY", "KOPYALA") to { onQrCopy(raw) }
            bar(c, q.r.left, q.r.top, q.r.bottom, items)
        }

        if (s >= 0) {
            // Aynı satırdaki seçili kelimeler tek şerit olur.
            var i = s
            var topAll = Float.MAX_VALUE
            var leftAll = Float.MAX_VALUE
            var botAll = 0f
            while (i <= e) {
                var j = i
                while (j + 1 <= e && words[j + 1].line == words[i].line) j++
                var t = Float.MAX_VALUE
                var b = 0f
                for (k in i..j) { t = min(t, words[k].r.top); b = max(b, words[k].r.bottom) }
                val rect = RectF(words[i].r.left - 3 * d, t - 2 * d, words[j].r.right + 3 * d, b + 2 * d)
                c.drawRoundRect(rect, 3 * d, 3 * d, fill)
                topAll = min(topAll, rect.top); botAll = max(botAll, rect.bottom); leftAll = min(leftAll, rect.left)
                i = j + 1
            }
            val sh = startHandle()!!
            val eh = endHandle()!!
            for (h in listOf(sh, eh)) {
                c.drawLine(h[0], h[1] - 12 * d, h[0], h[1] - 4 * d, stem)
                c.drawCircle(h[0], h[1], 8 * d, handleFill)
                c.drawCircle(h[0], h[1], 8 * d, handleEdge)
            }
            bar(c, leftAll, topAll, botAll, listOf(
                T("COPY", "KOPYALA") to { onCopy(selectedText()) },
                T("ALL", "TÜMÜ") to { s = 0; e = words.size - 1; changed() }
            ))
        }
        c.restore()
    }
}
