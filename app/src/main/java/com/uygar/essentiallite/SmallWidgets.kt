package com.uygar.essentiallite

import android.content.Context
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import java.util.Calendar
import kotlin.math.roundToInt

/* 1×1 (80×80), 2×1 (176×80) ve 4×1 (372×80) küçük widget'lar. */

private const val RED = 0xFFF0303A.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()
private const val GREY = 0xFF9A9A9A.toInt()
private const val OFF = 0xFF1E1E1E.toInt()
private const val LINE = 0xFF333333.toInt()

private fun Art.mid(s: String, x: Float, y: Float, size: Float, color: Int = WHITE, tf: Typeface = Typeface.MONOSPACE, bold: Boolean = false) =
    text(s, x, y, size, color, tf, bold, Paint.Align.CENTER)

private fun Art.big(s: String, x: Float, y: Float, size: Float, color: Int = WHITE, center: Boolean = false) =
    text(s, x, y, size, color, doto, true, if (center) Paint.Align.CENTER else Paint.Align.LEFT)

private fun Art.small(s: String, x: Float, y: Float, color: Int = GREY, right: Boolean = false, size: Float = 9f) =
    text(s, x, y, size, color, align = if (right) Paint.Align.RIGHT else Paint.Align.LEFT, spacing = 0.12f)

/** 24×24'lük çizgi ikon, merkezi (cx, cy). */
private fun Art.icon(name: String, cx: Float, cy: Float, sz: Float) {
    val path = Path()
    fun line(vararg v: Float) { path.moveTo(v[0], v[1]); var i = 2; while (i < v.size) { path.lineTo(v[i], v[i + 1]); i += 2 } }
    fun box(l: Float, t: Float, r: Float, b: Float, rad: Float = 0.5f) = path.addRoundRect(l, t, r, b, rad, rad, Path.Direction.CW)
    when (name) {
        "shot" -> { line(4f, 8f, 4f, 4f, 8f, 4f); line(16f, 4f, 20f, 4f, 20f, 8f); line(20f, 16f, 20f, 20f, 16f, 20f); line(8f, 20f, 4f, 20f, 4f, 16f); path.addCircle(12f, 12f, 2.5f, Path.Direction.CW) }
        "note" -> line(4f, 20f, 5f, 16f, 16f, 5f, 19f, 8f, 8f, 19f, 4f, 20f)
        "mic" -> { box(9f, 3f, 15f, 14f, 3f); path.moveTo(5f, 11f); path.arcTo(5f, 4f, 19f, 18f, 180f, -180f, false); line(12f, 18f, 12f, 21f) }
        "pc" -> { box(3f, 5f, 21f, 16f, 1.5f); line(8f, 20f, 16f, 20f); line(12f, 16f, 12f, 20f) }
        "qr" -> { box(4f, 4f, 10f, 10f); box(14f, 4f, 20f, 10f); box(4f, 14f, 10f, 20f); box(14f, 14f, 16f, 16f); box(18f, 18f, 20f, 20f); line(18f, 14f, 20f, 14f); line(14f, 20f, 16f, 20f) }
    }
    val k = sz / 24f
    p.reset(); p.isAntiAlias = true; p.color = WHITE; p.style = Paint.Style.STROKE
    p.strokeWidth = 1.7f; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
    c.save()
    c.translate((cx - sz / 2) * d, (cy - sz / 2) * d)
    c.scale(k * d, k * d)
    c.drawPath(path, p)
    c.restore()
}

/** Yuvarlak düğme: beyaz ya da sönük çerçeve. */
private fun Art.ring(cx: Float, cy: Float, r: Float, on: Boolean) = rr(cx - r, cy - r, cx + r, cy + r, r, null, if (on) WHITE else LINE)

private fun Art.cellRow(level: Int, n: Int, x0: Float, y: Float, w: Float, h: Float) {
    val lit = (level * n / 100f).roundToInt()
    for (i in 0 until n) rr(x0 + i * (w + 2f), y, x0 + i * (w + 2f) + w, y + h, 1f, if (i < lit) WHITE else OFF)
}

private fun Art.timerText(ctx: Context): String {
    val min = ctx.getSharedPreferences("essentiallite_prefs", Context.MODE_PRIVATE).getInt("timer_default_min", 5)
    return ToolUi.p2(min.toLong())
}

internal fun Art.small(kind: String) {
    val cal = Calendar.getInstance()
    val hh = ToolUi.p2(cal.get(Calendar.HOUR_OF_DAY).toLong())
    val mm = ToolUi.p2(cal.get(Calendar.MINUTE).toLong())
    fun battery() = BatteryWatch.snapshot(ctx)
    val prefs = ctx.getSharedPreferences("essentiallite_prefs", Context.MODE_PRIVATE)
    val alarm = if (kind.endsWith("alarm") || kind == "l_ozet") AlarmStore.next(ctx) else null
    fun iconDot(name: String) { icon(name, 40f, 34f, 26f); dot(40f, 58f, 2.5f, RED) }

    when (kind) {
        "s_saat" -> { big(hh, 40f, 37f, 26f, center = true); big(mm, 40f, 62f, 26f, RED, center = true) }
        "s_pil" -> { val s = battery(); big(s.level.toString(), 40f, 45f, 28f, center = true); cellRow(s.level, 8, 17f, 53f, 4f, 7f) }
        "s_alarm" -> { dot(40f, 21f, 3.5f, if (alarm != null) RED else LINE); big(alarm?.first ?: "--:--", 40f, 47f, 18f, center = true); mid(if (alarm != null) T("ON", "AÇIK") else T("OFF", "KAPALI"), 40f, 62f, 9f, GREY) }
        "s_sayac" -> { big(timerText(ctx), 40f, 45f, 28f, center = true); dot(18f, 58f, 3f, RED); mid(T("START", "BAŞLAT"), 45f, 61f, 8f, bold = true) }
        "s_ekran" -> iconDot("shot")
        "s_not" -> iconDot("note")
        "s_ses" -> iconDot("mic")
        "s_pc" -> { icon("pc", 40f, 34f, 26f); mid(if (Link.live) T("LINKED", "BAĞLI") else "PC", 40f, 61f, 8f, GREY) }
        "s_qr" -> icon("qr", 40f, 40f, 26f)
        "s_sifre" -> { big("***", 40f, 42f, 22f, center = true); mid(T("COPY", "KOPYALA"), 40f, 59f, 8f, GREY) }

        "m_saat" -> {
            big("$hh:$mm", 14f, 52f, 32f)
            val date = ToolUi.dateLabel().split(' ')
            text(date.getOrElse(1) { "" }, 162f, 36f, 10f, WHITE, bold = true, align = Paint.Align.RIGHT)
            small(date.first(), 162f, 52f, right = true, size = 10f)
        }
        "m_alarm" -> {
            big(alarm?.first ?: "--:--", 16f, 45f, 29f)
            small(alarm?.second ?: T("NO ALARM", "ALARM YOK"), 16f, 62f, size = 8f)
            val on = alarm != null
            rr(122f, 29f, 162f, 51f, 11f, null, if (on) RED else LINE)
            dot(if (on) 151f else 133f, 40f, 7f, if (on) RED else LINE)
        }
        "m_pil" -> {
            val s = battery()
            big("${s.level}%", 16f, 43f, 28f)
            cellRow(s.level, 10, 16f, 52f, 6f, 8f)
            small(String.format(java.util.Locale.US, "%.0f°", s.tempC), 162f, 34f, right = true, size = 10f)
            if (s.charging) small(T("CHARGING", "ŞARJDA"), 162f, 52f, RED, right = true, size = 8f)
        }
        "m_sayac" -> { big(timerText(ctx) + ":00", 16f, 44f, 28f); small(T("TAP TO START", "BAŞLAT"), 16f, 62f); ring(138f, 40f, 22f, true); dot(138f, 40f, 5f, RED) }
        "m_metro" -> { big(prefs.getInt("metro_bpm", 120).toString(), 16f, 46f, 33f); small("BPM", 16f, 63f); ring(138f, 40f, 22f, false); dot(138f, 40f, 5f, RED) }
        "m_memento" -> {
            val s = Memento.state(ctx)
            if (s == null) { big(T("BIRTH DATE", "DOĞUM TARİHİ"), 88f, 42f, 15f, center = true); mid(T("TAP TO ENTER", "GİRMEK İÇİN DOKUN"), 88f, 60f, 9f, GREY) }
            else {
                big(s.yearsLeft.toString(), 16f, 46f, 33f)
                small(T("YEARS LEFT", "YIL KALDI"), 16f, 63f)
                text(T("${s.percent}%", "%${s.percent}"), 162f, 36f, 11f, WHITE, bold = true, align = Paint.Align.RIGHT)
                small(T("${Memento.grouped(s.weeksLeft)} WK", "${Memento.grouped(s.weeksLeft)} HF"), 162f, 54f, right = true)
            }
        }

        "m_remind" -> {
            val next = Reminders.visible(ctx).firstOrNull { it.shown > System.currentTimeMillis() }
            if (next == null) { big("--:--", 16f, 45f, 29f); small(T("NO REMINDER", "HATIRLATICI YOK"), 16f, 63f, size = 8f) }
            else {
                big(Store.stamp(next.shown).substringAfter(' '), 16f, 45f, 29f)
                text(Store.dateOf(next.shown), 162f, 36f, 11f, WHITE, bold = true, align = Paint.Align.RIGHT)
                val label = Reminders.label(ctx, next)
                small(if (label.length > 22) label.take(21) + "…" else label, 16f, 64f, size = 9f)
                dot(155f, 55f, 3.5f, RED)
            }
        }

        "l_yakala" -> {
            dot(24f, 40f, 3.5f, RED)
            text("DOTMATTER", 34f, 44f, 11f, WHITE, bold = true, spacing = 0.14f)
            listOf("shot" to 205f, "note" to 269f, "mic" to 333f).forEach { (n, x) -> ring(x, 40f, 29f, false); icon(n, x, 40f, 22f) }
        }
        "l_ozet" -> {
            big("$hh:$mm", 22f, 52f, 36f)
            text("${battery().level}%", 176f, 37f, 12f, WHITE, bold = true); small(T("BATTERY", "PİL"), 176f, 54f)
            text(alarm?.first ?: "--:--", 254f, 37f, 12f, WHITE, bold = true); small("ALARM", 254f, 54f)
            dot(340f, 40f, 5f, if (alarm != null) RED else LINE)
        }
        "l_krono" -> {
            big("00:00.0", 22f, 51f, 32f)
            small(T("READY", "HAZIR"), 290f, 44f, right = true)
            ring(333f, 40f, 29f, true); dot(333f, 40f, 6f, RED)
        }
    }
}
