package com.uygar.essentiallite

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/**
 * Memento mori: doğum tarihi ve beklenen ömürden, yaşamdan geriye kalan süreyi hesaplar.
 * Tamamen telefonda tutulur; sadece iki değer saklanır (doğum tarihi, ömür beklentisi). Bir tahmindir, tıbbi bir şey değildir.
 */
object Memento {
    private const val P = "essentiallite_memento"
    val FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")

    class State(
        val birth: LocalDate, val end: LocalDate, val life: Int,
        val weeksLived: Long, val weeksTotal: Long, val secondsLeft: Long, val left: Period, val percent: Int
    ) {
        val yearsLeft get() = left.years
        val weeksLeft get() = (weeksTotal - weeksLived).coerceAtLeast(0)
    }

    private fun sp(ctx: Context) = ctx.getSharedPreferences(P, Context.MODE_PRIVATE)

    fun birth(ctx: Context): LocalDate? = runCatching { LocalDate.parse(sp(ctx).getString("birth", null)) }.getOrNull()
    fun life(ctx: Context): Int = sp(ctx).getInt("life", 80)
    fun setBirth(ctx: Context, d: LocalDate) = sp(ctx).edit().putString("birth", d.toString()).apply()
    fun setLife(ctx: Context, y: Int) = sp(ctx).edit().putInt("life", y.coerceIn(30, 120)).apply()

    /** Doğum tarihi girilmemişse null. */
    fun state(ctx: Context): State? {
        val birth = birth(ctx) ?: return null
        val life = life(ctx)
        val end = birth.plusYears(life.toLong())
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val today = LocalDate.now(zone)
        val endMs = end.atStartOfDay(zone).toInstant().toEpochMilli()
        val secLeft = ((endMs - now) / 1000).coerceAtLeast(0)
        val total = ChronoUnit.DAYS.between(birth, end).coerceAtLeast(1)
        val lived = ChronoUnit.DAYS.between(birth, today).coerceIn(0, total)
        val left = if (today.isBefore(end)) Period.between(today, end) else Period.ZERO
        return State(birth, end, life, lived / 7, total / 7, secLeft, left, (lived * 100 / total).toInt())
    }

    fun grouped(n: Long): String = String.format(java.util.Locale.US, "%,d", n).replace(',', '.')
}

/** 52 sütun × yıl satırı: her nokta bir hafta. Yaşanan beyaz, bu hafta kırmızı, gelecek koyu. */
private class LifeGrid(ctx: Context, private val years: Int, private val lived: Long) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cols = 52

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, (years * (width / cols.toFloat())).toInt() + 4)
    }

    override fun onDraw(c: Canvas) {
        val pitch = width / cols.toFloat()
        val r = pitch * 0.30f
        for (y in 0 until years) for (x in 0 until cols) {
            val i = y * cols + x
            p.color = when {
                i < lived -> Ui.WHITE
                i.toLong() == lived -> Ui.RED
                else -> Ui.OFF
            }
            c.drawCircle((x + 0.5f) * pitch, (y + 0.5f) * pitch, if (i.toLong() == lived) r * 1.5f else r, p)
        }
    }
}

class MementoActivity : BaseActivity() {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var col: LinearLayout
    private var secondsView: TextView? = null
    private var base = 0L
    private var baseAt = 0L

    private val tick = object : Runnable {
        override fun run() {
            secondsView?.let {
                val left = (base - (System.currentTimeMillis() - baseAt) / 1000).coerceAtLeast(0)
                it.text = Memento.grouped(left)
            }
            h.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(col) }
        ToolUi.screen(this, T("MEMENTO MORI", "MEMENTO MORİ"), "", scroll, topGap = 16)
        render()
    }

    override fun onResume() { super.onResume(); h.post(tick) }
    override fun onPause() { super.onPause(); h.removeCallbacks(tick) }

    private fun askBirth() {
        val cur = Memento.birth(this)
        Sheet.input(this, T("BIRTH DATE", "DOĞUM TARİHİ"), T("DD.MM.YYYY", "GG.AA.YYYY"), cur?.format(Memento.FMT) ?: "") { v ->
            val d = runCatching { LocalDate.parse(v.trim(), Memento.FMT) }.getOrNull()
            if (d == null || d.isAfter(LocalDate.now()) || d.year < 1900) Store.toast(this, T("INVALID DATE · DD.MM.YYYY", "GEÇERSİZ TARİH · GG.AA.YYYY"))
            else { Memento.setBirth(this, d); render(); MementoWidgetRefresh.go(this) }
        }
    }

    private fun render() {
        fun dp(v: Int) = ToolUi.dp(this, v)
        col.removeAllViews()
        val s = Memento.state(this)
        if (s == null) {
            col.addView(Ui.display(this, T("EVERY DOT\nIS A WEEK", "HER NOKTA\nBİR HAFTA"), 40f).apply { setLineSpacing(0f, 0.9f) })
            col.addView(Ui.text(this, T("Enter your birth date; the time left in your life shows up dot by dot. Everything stays on this phone.", "Doğum tarihini gir; hayatında kalan süre nokta nokta görünür. Her şey bu telefonda kalır."), 11f, Ui.GREY).apply {
                letterSpacing = 0.06f; setLineSpacing(0f, 1.45f)
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(18), 0, dp(24)) })
            col.addView(outlineBtn(this, T("ENTER BIRTH DATE", "DOĞUM TARİHİNİ GİR"), true, Ui.WHITE, Ui.WHITE) { askBirth() }, LinearLayout.LayoutParams(MATCH, dp(56)))
            secondsView = null
            return
        }
        base = s.secondsLeft
        baseAt = System.currentTimeMillis()

        col.addView(Ui.text(this, "", 10f, Ui.GREY).apply {
            text = ToolUi.dotText(T("LIFE REMAINING", "KALAN ÖMÜR")); letterSpacing = 0.18f
        })
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            addView(Ui.display(this@MementoActivity, s.yearsLeft.toString(), 96f))
            addView(Ui.text(this@MementoActivity, T("YEARS", "YIL"), 14f, Ui.GREY).apply { letterSpacing = 0.14f }, LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(dp(10), 0, 0, dp(12)) })
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(10), 0, 0) })
        col.addView(Ui.text(this, T("${s.left.months} MO · ${s.left.days} DAYS · ${Memento.grouped(s.weeksLeft)} WEEKS", "${s.left.months} AY · ${s.left.days} GÜN · ${Memento.grouped(s.weeksLeft)} HAFTA"), 11f, Ui.WHITE).apply { letterSpacing = 0.14f },
            LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(0, dp(10), 0, 0) })

        // Canlı sayaç: her saniye azalır
        col.addView(Ui.text(this, T("SECONDS LEFT", "KALAN SANİYE"), 10f, Ui.GREY).apply { letterSpacing = 0.18f },
            LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(0, dp(24), 0, dp(6)) })
        val sec = Ui.display(this, Memento.grouped(s.secondsLeft), 32f, Ui.RED).apply { maxLines = 1 }
        secondsView = sec
        col.addView(sec, LinearLayout.LayoutParams(WRAP, WRAP))

        // Yaşanan oran: 40 noktalık şerit
        val prog = DotsView(this, 40, 1, 4f, 4f).apply {
            val lit = s.percent * 40 / 100
            colors = IntArray(40) { i -> if (i < lit) Ui.WHITE else if (i == lit) Ui.RED else Ui.BORDER2 }
        }
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(Ui.text(this@MementoActivity, T("LIVED", "YAŞANAN"), 10f, Ui.GREY).apply { letterSpacing = 0.16f }, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(Ui.text(this@MementoActivity, "%${s.percent}", 10f, Ui.WHITE).apply { letterSpacing = 0.14f })
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(24), 0, dp(8)) })
        col.addView(prog, LinearLayout.LayoutParams(MATCH, dp(4)))

        // Hayat takvimi
        col.addView(Ui.text(this, "", 10f, Ui.GREY).apply { text = ToolUi.dotText(T("LIFE CALENDAR · EACH DOT 1 WEEK", "HAYAT TAKVİMİ · HER NOKTA 1 HAFTA")); letterSpacing = 0.14f },
            LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(0, dp(28), 0, dp(12)) })
        col.addView(LifeGrid(this, s.life, s.weeksLived), LinearLayout.LayoutParams(MATCH, WRAP))

        // Ayarlar
        fun row(label: String, value: String, action: String, onTap: () -> Unit) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, dp(14))
            addView(LinearLayout(this@MementoActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.text(this@MementoActivity, label, 10f, Ui.GREY).apply { letterSpacing = 0.16f })
                addView(Ui.text(this@MementoActivity, value, 13f, Ui.WHITE, bold = true).apply { letterSpacing = 0.1f }, LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(0, dp(6), 0, 0) })
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(Ui.text(this@MementoActivity, action, 11f, Ui.WHITE, bold = true).apply {
                letterSpacing = 0.14f
                gravity = Gravity.CENTER
                setPadding(dp(16), 0, dp(16), 0)
                background = Ui.rounded(this@MementoActivity, Color.TRANSPARENT, 22f, Ui.LINE)
                Ui.pressAnim(this)
                setOnClickListener { onTap() }
            }, LinearLayout.LayoutParams(WRAP, dp(44)))
        }
        col.addView(View(this).apply { setBackgroundColor(Ui.BORDER) }, LinearLayout.LayoutParams(MATCH, 1).apply { setMargins(0, dp(28), 0, 0) })
        col.addView(row(T("BIRTH DATE", "DOĞUM TARİHİ"), s.birth.format(Memento.FMT), T("CHANGE", "DEĞİŞTİR")) { askBirth() }, LinearLayout.LayoutParams(MATCH, WRAP))
        col.addView(View(this).apply { setBackgroundColor(Ui.BORDER) }, LinearLayout.LayoutParams(MATCH, 1))
        col.addView(row(T("LIFE EXPECTANCY", "BEKLENEN ÖMÜR"), T("${s.life} YEARS", "${s.life} YIL"), T("+5 YEARS", "+5 YIL")) {
            Memento.setLife(this, if (s.life >= 100) 60 else s.life + 5); render(); MementoWidgetRefresh.go(this)
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        col.addView(Ui.text(this, T("This is only an estimate. The real time is unknown; this counter is just a reminder to use today.", "Bu yalnızca bir tahmindir. Gerçek süre bilinmez; bu sayaç sadece bugünü iyi kullanmanı hatırlatır."), 10f, Ui.GREY).apply {
            letterSpacing = 0.06f; setLineSpacing(0f, 1.4f)
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(14), 0, dp(24)) })
        h.removeCallbacks(tick); h.post(tick)
    }
}
