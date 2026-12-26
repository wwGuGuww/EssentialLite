package com.uygar.essentiallite

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.res.ResourcesCompat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.hypot
import kotlin.math.roundToInt

private val TR = Locale("tr", "TR")
private const val RED = 0xFFF0303A.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()
private const val GREY = 0xFF8C8C8C.toInt()
private const val OFF = 0xFF1E1E1E.toInt()
private const val LINE = 0xFF333333.toInt()
private const val EDGE = 0xFF2A2A2A.toInt()
private const val TILE = 0xFF141414.toInt()

/**
 * Araç widget'larının resmi (tasarım 24). Her widget siyah, 32 dp yuvarlak, nokta matrisi bir resim olarak çizilir;
 * böylece ana ekranda Doto yazı tipiyle tasarımdaki gibi görünür. Koordinatlar dp cinsindendir (4×2 = 372×176).
 */
class Art(internal val ctx: Context, private val wDp: Int, private val hDp: Int) {
    internal val d = ctx.resources.displayMetrics.density
    private val bmp = Bitmap.createBitmap((wDp * d).toInt(), (hDp * d).toInt(), Bitmap.Config.ARGB_8888)
    internal val c = Canvas(bmp)
    internal val p = Paint(Paint.ANTI_ALIAS_FLAG)
    internal val doto: Typeface = ResourcesCompat.getFont(ctx, R.font.doto_family) ?: Typeface.MONOSPACE
    private val mono: Typeface = Typeface.MONOSPACE
    private val right = wDp - 18f

    internal fun text(s: String, x: Float, y: Float, size: Float, color: Int, tf: Typeface = mono, bold: Boolean = false,
                     align: Paint.Align = Paint.Align.LEFT, spacing: Float = 0f) {
        p.reset(); p.isAntiAlias = true
        p.typeface = tf; p.textSize = size * d; p.color = color; p.isFakeBoldText = bold; p.textAlign = align; p.letterSpacing = spacing
        c.drawText(s, x * d, y * d, p)
    }

    internal fun width(s: String, size: Float, tf: Typeface = mono, bold: Boolean = false, spacing: Float = 0f): Float {
        p.reset(); p.typeface = tf; p.textSize = size * d; p.isFakeBoldText = bold; p.letterSpacing = spacing
        return p.measureText(s) / d
    }

    internal fun rr(l: Float, t: Float, r: Float, b: Float, rad: Float, fill: Int? = null, stroke: Int? = null) {
        val rect = RectF(l * d, t * d, r * d, b * d)
        if (fill != null) { p.reset(); p.isAntiAlias = true; p.color = fill; c.drawRoundRect(rect, rad * d, rad * d, p) }
        if (stroke != null) { p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = stroke; c.drawRoundRect(rect, rad * d, rad * d, p) }
    }

    internal fun dot(x: Float, y: Float, r: Float, color: Int) {
        p.reset(); p.isAntiAlias = true; p.color = color
        c.drawCircle(x * d, y * d, r * d, p)
    }

    private fun strip(n: Int, y: Float, lit: Int, radius: Float, off: Int = OFF) {
        val pitch = (wDp - 36f) / n
        for (i in 0 until n) dot(18f + pitch * (i + 0.5f), y, radius, if (i < lit) WHITE else if (i == lit) RED else off)
    }

    private fun header(title: String, rightText: String) {
        text("●", 18f, 27f, 11f, RED)
        text(title, 18f + 13f, 27f, 11f, WHITE, bold = true, spacing = 0.16f)
        text(rightText, right, 27f, 11f, GREY, align = Paint.Align.RIGHT, spacing = 0.12f)
    }

    private fun pill(l: Float, r: Float, on: Boolean, label: String, dotRed: Boolean = false, top: Float = 120f) {
        rr(l, top, r, top + 40f, 20f, null, if (on) WHITE else LINE)
        val cx = (l + r) / 2
        val base = top + 24f
        if (dotRed) {
            val w = width(label, 10f, bold = true, spacing = 0.14f) + 14f
            text("●", cx - w / 2, base, 10f, RED)
            text(label, cx - w / 2 + 14f, base, 10f, WHITE, bold = true, spacing = 0.14f)
        } else text(label, cx, base, 10f, WHITE, bold = true, align = Paint.Align.CENTER, spacing = 0.14f)
    }

    private fun twoPills(a: String, b: String, bRed: Boolean = true) {
        val w = (wDp - 36f - 8f) / 2
        pill(18f, 18f + w, false, a)
        pill(18f + w + 8f, right, true, b, dotRed = bRed)
    }

    private fun frame() {
        rr(0.5f, 0.5f, wDp - 0.5f, hDp - 0.5f, if (hDp != 80) 32f else if (wDp == 176) 28f else 40f, 0xFF000000.toInt(), EDGE)
    }

    private fun tempo(b: Int) = when {
        b < 60 -> "LARGO"; b < 76 -> "ADAGIO"; b < 108 -> "ANDANTE"; b < 120 -> "MODERATO"; b < 156 -> "ALLEGRO"; else -> "PRESTO"
    }

    fun render(kind: String): Bitmap {
        frame()
        when (kind) {
            "saat" -> saat()
            "alarm" -> alarm()
            "krono" -> krono()
            "sayac" -> sayac()
            "hesap" -> hesap()
            "pil" -> pil()
            "terazi" -> terazi()
            "metro" -> metro()
            "sifre" -> sifre()
            "pc" -> pc()
            "memento" -> memento()
            "saat2" -> saat2()
            "pil2" -> pil2()
            else -> small(kind)
        }
        return bmp
    }

    // ---------- Widget'lar ----------

    private fun saat() {
        val cal = Calendar.getInstance()
        val city = TimeZone.getDefault().id.substringAfter('/').replace('_', ' ').uppercase(TR)
        header(T("CLOCK", "SAAT"), "$city · ${ToolUi.dateLabel()}")
        text(ToolUi.p2(cal.get(Calendar.HOUR_OF_DAY).toLong()) + ":" + ToolUi.p2(cal.get(Calendar.MINUTE).toLong()), 18f, 100f, 72f, WHITE, doto)
        strip(60, 154f, cal.get(Calendar.MINUTE), 1.5f)
    }

    private fun alarm() {
        val all = AlarmStore.load(ctx).filter { it.on }
        val next = all.minByOrNull { AlarmStore.nextTrigger(it) }
        header(T("ALARM", "ALARM"), if (all.isEmpty()) T("NO ALARMS ON", "AÇIK ALARM YOK") else T(if (all.size == 1) "1 ALARM ON" else "${all.size} ALARMS ON", "${all.size} ALARM AÇIK"))
        val nx = AlarmStore.next(ctx)
        text(nx?.first ?: "--:--", 18f, 92f, 60f, WHITE, doto)
        text(nx?.second ?: T("SET AN ALARM", "ALARM KUR"), 18f, 118f, 10f, GREY, spacing = 0.14f)
        if (next != null) {
            val letters = if (Lang.turkish) listOf("P", "S", "Ç", "P", "C", "C", "P") else listOf("M", "T", "W", "T", "F", "S", "S")
            for (i in 0..6) text(letters[i], right - (6 - i) * 16f, 72f, 11f, if (next.days[i]) WHITE else 0xFF4A4A4A.toInt(), align = Paint.Align.RIGHT, spacing = 0.1f)
            rr(right - 52f, 84f, right, 110f, 13f, null, RED)
            dot(right - 14f, 97f, 8f, RED)
        }
        strip(24, 154f, Calendar.getInstance().get(Calendar.HOUR_OF_DAY), 1.5f)
    }

    private fun krono() {
        header(T("STOPWATCH", "KRONOMETRE"), T("READY", "HAZIR"))
        text("00:00", 18f, 92f, 56f, WHITE, doto)
        text(".0", 18f + width("00:00", 56f, doto) + 4f, 92f, 30f, GREY, doto)
        twoPills(T("RESET", "SIFIRLA"), T("START", "BAŞLAT"))
    }

    private fun sayac() {
        header(T("TIMER · FOCUS", "SAYAÇ · ODAK"), T("ROUND 1 / 4", "TUR 1 / 4"))
        text("25:00", 18f, 92f, 60f, WHITE, doto)
        text(T("THEN 05:00 BREAK", "SONRA 05:00 MOLA"), 18f, 118f, 10f, GREY, spacing = 0.14f)
        pill(right - 122f, right, true, T("START", "BAŞLAT"), dotRed = true, top = 68f)
        val pitch = (wDp - 36f) / 40
        for (i in 0 until 40) dot(18f + pitch * (i + 0.5f), 154f, 2f, if (i == 0) RED else EDGE)
    }

    private fun hesap() {
        header(T("CALC", "HESAP"), T("BASIC", "TEMEL"))
        text("0", right, 68f, 40f, WHITE, doto, align = Paint.Align.RIGHT)
        val keys = listOf(listOf("7", "8", "9", "÷", "AC"), listOf("4", "5", "6", "×", "="))
        val kw = (wDp - 36f - 4 * 6f) / 5
        keys.forEachIndexed { r, row ->
            row.forEachIndexed { i, k ->
                val l = 18f + i * (kw + 6f)
                val t = 94f + r * 34f
                if (k == "=") rr(l, t, l + kw, t + 30f, 15f, null, WHITE) else rr(l, t, l + kw, t + 30f, 15f, TILE)
                val col = when (k) { "÷", "×" -> RED; "AC" -> GREY; else -> WHITE }
                text(k, l + kw / 2, t + 20f, 12f, col, bold = true, align = Paint.Align.CENTER)
            }
        }
    }

    private fun pil() {
        val s = BatteryWatch.snapshot(ctx)
        val health = if (s.fullMah != null && s.designMah != null) (s.fullMah / s.designMah * 100).coerceAtMost(100.0).roundToInt().takeIf { it >= 40 } else null
        header(T("BATTERY", "PİL"), if (s.charging) T("CHARGING", "ŞARJ OLUYOR") + (s.remainMin?.let { " · $it ${T("MIN", "DK")}" } ?: "") else (s.remainMin?.let { "${it / 60}${T("H", "SA")} ${it % 60}${T("M", "DK")}" } ?: ""))
        text(s.level.toString(), 18f, 98f, 64f, WHITE, doto)
        text("%", 18f + width(s.level.toString(), 64f, doto) + 6f, 98f, 20f, GREY, doto)
        val limitOn = ctx.getSharedPreferences("essentiallite_prefs", Context.MODE_PRIVATE).getBoolean("batt_on", false)
        if (health != null) {
            text(T("HEALTH", "SAĞLIK"), right - width(" $health", 10f, spacing = 0.12f) - 1f, 70f, 10f, GREY, align = Paint.Align.RIGHT, spacing = 0.12f)
            text(" $health", right, 70f, 10f, WHITE, align = Paint.Align.RIGHT, spacing = 0.12f)
        }
        text(if (limitOn) T("LIMIT ${BatteryWatch.limitPct(ctx)}%", "SINIR %${BatteryWatch.limitPct(ctx)}") else String.format(TR, "%.0f° · %.1f V", s.tempC, s.volt), right, 90f, 10f, if (limitOn) RED else GREY, align = Paint.Align.RIGHT, spacing = 0.12f)
        cells(s.level, s.charging, 18f, 138f, 154f, 3f)
    }

    internal fun cells(level: Int, charging: Boolean, x0: Float, top: Float, bottom: Float, gap: Float) {
        val n = 10
        val w = (wDp - x0 * 2 - gap * (n - 1)) / n
        val lit = (level / 10f).roundToInt()
        for (i in 0 until n) {
            val col = if (i < lit) (if (charging && i == lit - 1) RED else WHITE) else OFF
            rr(x0 + i * (w + gap), top, x0 + i * (w + gap) + w, bottom, 2f, col)
        }
    }

    private fun terazi() {
        header(T("SPIRIT LEVEL", "SU TERAZİSİ"), T("SURFACE", "YÜZEY"))
        val pitch = 12.5f
        val x0 = 24f
        val y0 = 44f
        for (r in -4..4) for (cc in -4..4) {
            val dist = hypot(cc.toFloat(), r.toFloat())
            var col = 0
            var rad = 1.5f
            if (dist > 3.4f && dist <= 4.5f) { col = EDGE; rad = 1.5f }
            else if ((cc == 0 || r == 0) && dist < 3.4f) { col = OFF; rad = 1f }
            if (dist < 1.3f) { col = if (dist < 0.7f) WHITE else 0xFFB3B3B3.toInt(); rad = if (dist < 0.7f) 4f else 3f }
            if (col != 0) dot(x0 + (cc + 4) * pitch, y0 + (r + 4) * pitch, rad, col)
        }
        text("0.0°", right, 96f, 52f, WHITE, doto, align = Paint.Align.RIGHT)
        text("●", right - width(T("LEVEL", "DÜZ"), 10f, spacing = 0.14f) - 14f, 118f, 10f, RED)
        text(T("LEVEL", "DÜZ"), right, 118f, 10f, GREY, align = Paint.Align.RIGHT, spacing = 0.14f)
        pill(right - 130f, right, false, T("START MEASURING", "ÖLÇMEYE BAŞLA"), top = 126f)
    }

    private fun metro() {
        val bpm = ctx.getSharedPreferences("essentiallite_prefs", Context.MODE_PRIVATE).getInt("metro_bpm", 120)
        header(T("METRONOME", "METRONOM"), "4/4 · ${tempo(bpm)}")
        text(bpm.toString(), 18f, 98f, 64f, WHITE, doto)
        text("BPM", 18f + width(bpm.toString(), 64f, doto) + 8f, 98f, 10f, GREY, spacing = 0.14f)
        dot(right - 86f, 90f, 7f, RED)
        for (i in 1..3) dot(right - 86f + i * 28f, 92f, 4f, LINE)
        pill(18f, 18f + 84f, false, T("TAP", "DOKUN"))
        pill(18f + 84f + 8f, right, true, T("PLAY", "ÇAL"), dotRed = true)
    }

    private fun sifre() {
        val sp = ctx.getSharedPreferences("essentiallite_prefs", Context.MODE_PRIVATE)
        val pass = sp.getString("w_pass", null) ?: PasswordActivity.sample(16).also { sp.edit().putString("w_pass", it).apply() }
        header(T("PASSWORD", "ŞİFRE"), T("${pass.length} CHARS · STRONG", "${pass.length} KARAKTER · GÜÇLÜ"))
        text(pass, 18f, 70f, 23f, WHITE, bold = true, spacing = 0.12f)
        for (i in 0 until 5) rr(18f + i * 22f, 86f, 18f + i * 22f + 18f, 89f, 1.5f, WHITE)
        twoPills(T("REFRESH", "YENİLE"), T("COPY", "KOPYALA"))
    }

    private fun pc() {
        val live = Link.live
        header(T("PC LINK", "PC BAĞLANTISI"), if (live && Link.ping > 0) "${Link.ping} MS" else "")
        rr(18f, 46f, 34f, 72f, 4f, null, if (live) WHITE else 0xFF4A4A4A.toInt())
        for (i in 0 until 24) {
            val x = 44f + (right - 34f - 44f) * (i + 0.5f) / 24
            dot(x, 59f, if (live && i == 14) 3f else 1.5f, if (!live) OFF else if (i == 14) RED else if (i < 14) 0xFFB3B3B3.toInt() else 0xFF4A4A4A.toInt())
        }
        rr(right - 34f, 47f, right, 71f, 4f, null, if (live) WHITE else 0xFF4A4A4A.toInt())
        if (live) {
            text("●", 18f, 98f, 10f, RED)
            text("${Link.pcName.take(14)} · ${T("ENCRYPTED", "ŞİFRELİ")}", 32f, 98f, 10f, GREY, spacing = 0.14f)
        } else text(T("NOT CONNECTED · CONNECT WITH QR", "BAĞLI DEĞİL · QR İLE BAĞLAN"), 18f, 98f, 10f, GREY, spacing = 0.14f)
        twoPills(T("FILE ↗", "DOSYA ↗"), T("CONTROL", "KONTROL"))
    }

    private fun memento() {
        val s = Memento.state(ctx)
        header(T("MEMENTO MORI", "MEMENTO MORI"), s?.let { T("${it.percent}% LIVED", "%${it.percent} YAŞANDI") } ?: "")
        if (s == null) {
            text(T("ENTER YOUR", "DOĞUM"), 18f, 84f, 20f, WHITE, doto)
            text(T("BIRTH DATE", "TARİHİNİ GİR"), 18f, 112f, 20f, WHITE, doto)
            text(T("TAP TO START", "BAŞLAMAK İÇİN DOKUN"), 18f, 140f, 10f, GREY, spacing = 0.14f)
            return
        }
        text(s.yearsLeft.toString(), 18f, 98f, 64f, WHITE, doto)
        text(T("YRS", "YIL"), 18f + width(s.yearsLeft.toString(), 64f, doto) + 8f, 98f, 10f, GREY, spacing = 0.14f)
        text(T("${s.left.months} MO · ${s.left.days} DAYS", "${s.left.months} AY · ${s.left.days} GÜN"), right, 70f, 10f, WHITE, align = Paint.Align.RIGHT, spacing = 0.12f)
        text(T("${Memento.grouped(s.weeksLeft)} WEEKS", "${Memento.grouped(s.weeksLeft)} HAFTA"), right, 90f, 10f, GREY, align = Paint.Align.RIGHT, spacing = 0.12f)
        strip(40, 152f, s.percent * 40 / 100, 2f, EDGE)
    }

    private fun saat2() {
        val cal = Calendar.getInstance()
        text("●", 16f, 26f, 10f, RED)
        text(T("CLOCK", "SAAT"), 28f, 26f, 10f, WHITE, bold = true, spacing = 0.16f)
        text(ToolUi.p2(cal.get(Calendar.HOUR_OF_DAY).toLong()), 16f, 90f, 54f, WHITE, doto)
        text(ToolUi.p2(cal.get(Calendar.MINUTE).toLong()), 16f, 142f, 54f, WHITE, doto)
        text(ToolUi.dateLabel(), wDp - 16f, 160f, 9f, GREY, align = Paint.Align.RIGHT, spacing = 0.12f)
    }

    private fun pil2() {
        val s = BatteryWatch.snapshot(ctx)
        text("●", 16f, 26f, 10f, RED)
        text(T("BATTERY", "PİL"), 28f, 26f, 10f, WHITE, bold = true, spacing = 0.16f)
        text(s.level.toString(), 16f, 100f, 56f, WHITE, doto)
        text("%", 16f + width(s.level.toString(), 56f, doto) + 4f, 100f, 16f, GREY, doto)
        if (s.charging) text(T("CHG", "ŞRJ"), wDp - 16f, 26f, 9f, GREY, align = Paint.Align.RIGHT, spacing = 0.12f)
        cells(s.level, s.charging, 16f, 140f, 156f, 2f)
    }
}

/** Tüm araç widget'larının tanımı: tür, boyut (dp) ve dokununca açılan ekran. */
object ToolWidgets {
    class Def(val kind: String, val cls: Class<out AppWidgetProvider>, val w: Int, val h: Int, val target: Class<*>, val start: Boolean = false)

    val DEFS = listOf(
        Def("saat", WSaat::class.java, 372, 176, ClockActivity::class.java),
        Def("alarm", WAlarm::class.java, 372, 176, AlarmActivity::class.java),
        Def("krono", WKrono::class.java, 372, 176, StopwatchActivity::class.java),
        Def("sayac", WSayac::class.java, 372, 176, TimerActivity::class.java),
        Def("hesap", WHesap::class.java, 372, 176, CalcActivity::class.java),
        Def("pil", WPil::class.java, 372, 176, BatteryActivity::class.java),
        Def("terazi", WTerazi::class.java, 372, 176, LevelActivity::class.java),
        Def("metro", WMetro::class.java, 372, 176, MetronomeActivity::class.java),
        Def("sifre", WSifre::class.java, 372, 176, PasswordActivity::class.java),
        Def("pc", WPc::class.java, 372, 176, LinkActivity::class.java),
        Def("memento", WMemento::class.java, 372, 176, MementoActivity::class.java),
        Def("saat2", WSaat2::class.java, 176, 176, ClockActivity::class.java),
        Def("pil2", WPil2::class.java, 176, 176, BatteryActivity::class.java),
        Def("s_saat", S1Saat::class.java, 80, 80, ClockActivity::class.java),
        Def("s_pil", S1Pil::class.java, 80, 80, BatteryActivity::class.java),
        Def("s_alarm", S1Alarm::class.java, 80, 80, AlarmActivity::class.java),
        Def("s_sayac", S1Sayac::class.java, 80, 80, TimerActivity::class.java, start = true),
        Def("s_ekran", S1Ekran::class.java, 80, 80, QuickShotActivity::class.java),
        Def("s_not", S1Not::class.java, 80, 80, NoteActivity::class.java),
        Def("s_ses", S1Ses::class.java, 80, 80, RecordActivity::class.java),
        Def("s_pc", S1Pc::class.java, 80, 80, LinkActivity::class.java),
        Def("s_qr", S1Qr::class.java, 80, 80, LinkScanActivity::class.java),
        Def("s_sifre", S1Sifre::class.java, 80, 80, PasswordActivity::class.java),
        Def("m_saat", S2Saat::class.java, 176, 80, ClockActivity::class.java),
        Def("m_alarm", S2Alarm::class.java, 176, 80, AlarmActivity::class.java),
        Def("m_pil", S2Pil::class.java, 176, 80, BatteryActivity::class.java),
        Def("m_sayac", S2Sayac::class.java, 176, 80, TimerActivity::class.java, start = true),
        Def("m_metro", S2Metro::class.java, 176, 80, MetronomeActivity::class.java, start = true),
        Def("m_memento", S2Memento::class.java, 176, 80, MementoActivity::class.java),
        Def("m_remind", S2Remind::class.java, 176, 80, RemindersActivity::class.java),
        Def("l_yakala", S4Yakala::class.java, 372, 80, MainActivity::class.java),
        Def("l_ozet", S4Ozet::class.java, 372, 80, ClockActivity::class.java),
        Def("l_krono", S4Krono::class.java, 372, 80, StopwatchActivity::class.java, start = true)
    )

    fun def(kind: String) = DEFS.first { it.kind == kind }

    private fun open(ctx: Context, code: Int, target: Class<*>, start: Boolean = false): PendingIntent =
        PendingIntent.getActivity(ctx, code, Intent(ctx, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("start", start), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun action(ctx: Context, code: Int, act: String): PendingIntent =
        PendingIntent.getBroadcast(ctx, code, Intent(ctx, WidgetAction::class.java).setAction(act), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun update(ctx: Context, mgr: AppWidgetManager, id: Int, d: Def) {
        val bar = d.w == 372 && d.h == 80
        val rv = RemoteViews(ctx.packageName, if (bar) R.layout.widget_bar else if (d.kind == "m_alarm") R.layout.widget_alarm else R.layout.widget_tool)
        rv.setImageViewBitmap(R.id.img, runCatching { Art(ctx, d.w, d.h).render(d.kind) }.getOrNull())
        val base = d.kind.hashCode() and 0xFFFFF
        rv.setOnClickPendingIntent(R.id.hit, open(ctx, base, d.target, d.start && d.kind != "l_krono"))
        when (d.kind) {
            "s_sifre" -> rv.setOnClickPendingIntent(R.id.hit, action(ctx, base, WidgetAction.COPY))
            "m_alarm" -> rv.setOnClickPendingIntent(R.id.btnR, action(ctx, base + 1, WidgetAction.ALARM))
            "l_yakala" -> {
                rv.setOnClickPendingIntent(R.id.btnA, open(ctx, base + 1, QuickShotActivity::class.java))
                rv.setOnClickPendingIntent(R.id.btnB, open(ctx, base + 2, NoteActivity::class.java))
                rv.setOnClickPendingIntent(R.id.btnC, open(ctx, base + 3, RecordActivity::class.java))
            }
            "l_krono" -> rv.setOnClickPendingIntent(R.id.btnC, open(ctx, base + 1, StopwatchActivity::class.java, true))
            "l_ozet" -> {}
            "sifre" -> {
                rv.setViewVisibility(R.id.overlay, View.VISIBLE)
                rv.setOnClickPendingIntent(R.id.btnL, action(ctx, base + 1, WidgetAction.REGEN))
                rv.setOnClickPendingIntent(R.id.btnR, action(ctx, base + 2, WidgetAction.COPY))
            }
            "pc" -> {
                rv.setViewVisibility(R.id.overlay, View.VISIBLE)
                rv.setOnClickPendingIntent(R.id.btnL, open(ctx, base + 1, LinkSendActivity::class.java))
                rv.setOnClickPendingIntent(R.id.btnR, open(ctx, base + 2, LinkControlActivity::class.java))
            }
            else -> if (d.h != 80) rv.setViewVisibility(R.id.overlay, View.GONE)
        }
        runCatching { mgr.updateAppWidget(id, rv) }
    }

    fun refreshAll(ctx: Context) {
        val mgr = AppWidgetManager.getInstance(ctx)
        for (d in DEFS) mgr.getAppWidgetIds(ComponentName(ctx, d.cls)).forEach { update(ctx, mgr, it, d) }
    }

    /**
     * Widget seçicide gerçek görünümü göstermek için (Android 15+): her widget'ın önizlemesi çizilip sisteme verilir.
     * Uygulama her güncellendiğinde bir kez yapılır (sistem çağrı sayısını sınırlar).
     */
    fun publishPreviews(ctx: Context) {
        if (Build.VERSION.SDK_INT < 35) return
        val app = ctx.applicationContext
        val stamp = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime }.getOrDefault(0L)
        val sp = app.getSharedPreferences("essentiallite_prefs", Context.MODE_PRIVATE)
        val mgr = AppWidgetManager.getInstance(app)
        for (d in DEFS) {
            val key = "widget_preview_${d.kind}"
            if (sp.getLong(key, 0L) == stamp) continue
            val bar = d.w == 372 && d.h == 80
            val rv = RemoteViews(app.packageName, if (bar) R.layout.widget_bar else R.layout.widget_tool)
            rv.setImageViewBitmap(R.id.img, runCatching { Art(app, d.w, d.h).render(d.kind) }.getOrNull())
            if (!bar) rv.setViewVisibility(R.id.overlay, View.GONE)
            // Sistem saatte birkaç çağrıya izin verir: olmayanlar sonraki açılışta yeniden denenir.
            val done = runCatching { mgr.setWidgetPreview(ComponentName(app, d.cls), android.appwidget.AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN, rv) }.getOrDefault(false)
            if (!done) break
            sp.edit().putLong(key, stamp).apply()
        }
    }

    fun any(ctx: Context): Boolean {
        val mgr = AppWidgetManager.getInstance(ctx)
        return DEFS.any { mgr.getAppWidgetIds(ComponentName(ctx, it.cls)).isNotEmpty() }
    }
}

/** Widget ve hafıza ekranından çağrılan kısa yol. */
object MementoWidgetRefresh { fun go(ctx: Context) = ToolWidgets.refreshAll(ctx.applicationContext) }

abstract class ToolWidget(private val kind: String) : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        val d = ToolWidgets.def(kind)
        ids.forEach { ToolWidgets.update(ctx, mgr, it, d) }
        WidgetTick.schedule(ctx)
    }

    override fun onEnabled(ctx: Context) { WidgetTick.schedule(ctx) }
}

class WSaat : ToolWidget("saat")
class WAlarm : ToolWidget("alarm")
class WKrono : ToolWidget("krono")
class WSayac : ToolWidget("sayac")
class WHesap : ToolWidget("hesap")
class WPil : ToolWidget("pil")
class WTerazi : ToolWidget("terazi")
class WMetro : ToolWidget("metro")
class WSifre : ToolWidget("sifre")
class WPc : ToolWidget("pc")
class WMemento : ToolWidget("memento")
class WSaat2 : ToolWidget("saat2")
class WPil2 : ToolWidget("pil2")
class S1Saat : ToolWidget("s_saat")
class S1Pil : ToolWidget("s_pil")
class S1Alarm : ToolWidget("s_alarm")
class S1Sayac : ToolWidget("s_sayac")
class S1Ekran : ToolWidget("s_ekran")
class S1Not : ToolWidget("s_not")
class S1Ses : ToolWidget("s_ses")
class S1Pc : ToolWidget("s_pc")
class S1Qr : ToolWidget("s_qr")
class S1Sifre : ToolWidget("s_sifre")
class S2Saat : ToolWidget("m_saat")
class S2Alarm : ToolWidget("m_alarm")
class S2Pil : ToolWidget("m_pil")
class S2Sayac : ToolWidget("m_sayac")
class S2Metro : ToolWidget("m_metro")
class S2Memento : ToolWidget("m_memento")
class S2Remind : ToolWidget("m_remind")
class S4Yakala : ToolWidget("l_yakala")
class S4Ozet : ToolWidget("l_ozet")
class S4Krono : ToolWidget("l_krono")

/** Her dakikanın başında widget'ları yeniler (saat, pil, alarm kalan süresi, PC durumu). Widget yoksa durur. */
object WidgetTick {
    fun schedule(ctx: Context) {
        if (!ToolWidgets.any(ctx)) return
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(ctx, 7099, Intent(ctx, WidgetTickReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val at = (System.currentTimeMillis() / 60000 + 1) * 60000 + 500
        try { am.setExactAndAllowWhileIdle(AlarmManager.RTC, at, pi) } catch (e: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC, at, pi) }
    }
}

class WidgetTickReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        ToolWidgets.refreshAll(app)
        WidgetTick.schedule(app)
    }
}

/** Şifre widget'ının YENİLE ve KOPYALA düğmeleri. */
class WidgetAction : BroadcastReceiver() {
    companion object { const val REGEN = "com.uygar.essentiallite.W_REGEN"; const val COPY = "com.uygar.essentiallite.W_COPY"; const val ALARM = "com.uygar.essentiallite.W_ALARM" }

    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        val sp = app.getSharedPreferences("essentiallite_prefs", Context.MODE_PRIVATE)
        when (intent.action) {
            ALARM -> { Store.toast(app, AlarmStore.toggleNext(app)); ToolWidgets.refreshAll(app) }
            REGEN -> { sp.edit().putString("w_pass", PasswordActivity.sample(16)).apply(); ToolWidgets.refreshAll(app) }
            COPY -> {
                val pass = sp.getString("w_pass", null) ?: PasswordActivity.sample(16).also { sp.edit().putString("w_pass", it).apply() }
                val clip = ClipData.newPlainText("PASSWORD", pass)
                if (Build.VERSION.SDK_INT >= 33) clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
                (app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
                Store.toast(app, T("PASSWORD COPIED", "ŞİFRE KOPYALANDI"))
            }
        }
    }
}
