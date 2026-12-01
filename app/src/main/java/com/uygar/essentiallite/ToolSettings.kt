package com.uygar.essentiallite

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Settings of each tool, one section per tool: alarm, clock, battery, timer, metronome and memento.
 * Every value is read by its tool from "essentiallite_prefs" (memento keeps its own file).
 */
class ToolSettingsActivity : BaseActivity() {

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private val sp get() = getSharedPreferences("essentiallite_prefs", Context.MODE_PRIVATE)
    private lateinit var content: LinearLayout

    private fun matchWrap(top: Int = 0) =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(top), 0, 0) }

    private fun section(title: String) = content.addView(Ui.kindLabel(this, title), matchWrap(32))

    private fun divider() = content.addView(View(this).apply { setBackgroundColor(Ui.BORDER) },
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)))

    private fun labels(title: String, sub: String?) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(Ui.text(this@ToolSettingsActivity, title, 12f, Ui.WHITE, bold = true).apply { letterSpacing = 0.14f })
        if (sub != null) addView(Ui.text(this@ToolSettingsActivity, sub, 11f, Ui.GREY).apply { setPadding(0, dp(4), 0, 0) })
    }

    private fun toggle(title: String, sub: String?, key: String, def: Boolean, after: () -> Unit = {}) {
        val on = sp.getBoolean(key, def)
        val sw = FrameLayout(this).apply {
            background = Ui.rounded(this@ToolSettingsActivity, Color.TRANSPARENT, 16f, if (on) Ui.RED else Ui.LINE)
            addView(View(this@ToolSettingsActivity).apply {
                background = Ui.rounded(this@ToolSettingsActivity, if (on) Ui.RED else Ui.GREY, 10f)
            }, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER_VERTICAL or Gravity.START).apply {
                setMargins(if (on) dp(30) else dp(5), 0, 0, 0)
            })
        }
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64)
            setPadding(0, dp(10), 0, dp(10))
            addView(labels(title, sub), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(0, 0, dp(16), 0) })
            addView(sw, LinearLayout.LayoutParams(dp(56), dp(32)))
            Ui.pressAnim(this)
            setOnClickListener { sp.edit().putBoolean(key, !on).apply(); after(); rebuild() }
        }, matchWrap())
        divider()
    }

    /** A number with − and + buttons. */
    private fun stepper(title: String, sub: String?, get: () -> Int, set: (Int) -> Unit, min: Int, max: Int, step: Int = 1, fmt: (Int) -> String) {
        val v = get()
        fun btn(t: String, enabled: Boolean, act: () -> Unit) = Ui.text(this, t, 16f, if (enabled) Ui.WHITE else Ui.GREY, bold = true).apply {
            gravity = Gravity.CENTER
            background = Ui.rounded(this@ToolSettingsActivity, Color.TRANSPARENT, 20f, Ui.LINE)
            if (enabled) { Ui.pressAnim(this); setOnClickListener { act(); rebuild() } }
        }
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64)
            setPadding(0, dp(10), 0, dp(10))
            addView(labels(title, sub), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(0, 0, dp(10), 0) })
            addView(btn("−", v > min) { set((v - step).coerceAtLeast(min)) }, LinearLayout.LayoutParams(dp(44), dp(40)))
            addView(Ui.text(this@ToolSettingsActivity, fmt(v), 13f, Ui.WHITE, bold = true).apply { gravity = Gravity.CENTER; letterSpacing = 0.06f },
                LinearLayout.LayoutParams(dp(76), LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(btn("+", v < max) { set((v + step).coerceAtMost(max)) }, LinearLayout.LayoutParams(dp(44), dp(40)))
        }, matchWrap())
        divider()
    }

    private fun intStepper(title: String, sub: String?, key: String, def: Int, min: Int, max: Int, step: Int = 1, fmt: (Int) -> String) =
        stepper(title, sub, { sp.getInt(key, def).coerceIn(min, max) }, { sp.edit().putInt(key, it).apply() }, min, max, step, fmt)

    /** A row of choices; the selected one has a white outline. */
    private fun chips(title: String, options: List<Pair<String, Int>>, key: String, def: Int) {
        val cur = sp.getInt(key, def)
        content.addView(labels(title, null), matchWrap(16))
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            options.forEachIndexed { i, (label, value) ->
                val on = value == cur
                addView(Ui.text(this@ToolSettingsActivity, label, 11f, if (on) Ui.WHITE else Ui.GREY, bold = true).apply {
                    gravity = Gravity.CENTER
                    letterSpacing = 0.08f
                    background = Ui.rounded(this@ToolSettingsActivity, Color.TRANSPARENT, 22f, if (on) Ui.WHITE else Ui.LINE)
                    Ui.pressAnim(this)
                    setOnClickListener { sp.edit().putInt(key, value).apply(); rebuild() }
                }, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    setMargins(if (i == 0) 0 else dp(3), 0, if (i == options.size - 1) 0 else dp(3), 0)
                })
            }
        }, matchWrap(10))
        content.addView(View(this), LinearLayout.LayoutParams(1, dp(14)))
        divider()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(44), dp(20), dp(40))
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            addView(content)
        })
        rebuild()
    }

    private fun rebuild() {
        val y = (content.parent as? ScrollView)?.scrollY ?: 0
        content.removeAllViews()
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(Ui.text(this@ToolSettingsActivity, "‹", 18f).apply {
                contentDescription = T("Back", "Geri")
                setPadding(0, 0, dp(14), 0)
                setOnClickListener { finish() }
            })
            addView(Ui.kindLabel(this@ToolSettingsActivity, T("TOOL SETTINGS", "ARAÇ AYARLARI")),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }, matchWrap())
        val min = T("MIN", "DK")
        val sec = T("SEC", "SN")

        section(T("ALARM", "ALARM"))
        chips(T("MINUTE ARROWS MOVE BY", "DAKİKA OKLARI"), listOf("1 $min" to 1, "5 $min" to 5, "10 $min" to 10), "alarm_step", 1)
        toggle(T("REPEAT RINGS BY DEFAULT", "TEKRARLI ÇALMA VARSAYILAN"), T("New alarms ring several times", "Yeni alarmlar birkaç kez çalar"), "alarm_series", false)
        intStepper(T("RINGS", "KAÇ KEZ"), T("For new alarms", "Yeni alarmlar için"), "alarm_count", 6, 2, AlarmStore.MAX_RINGS) { "$it×" }
        intStepper(T("BETWEEN RINGS", "ARALIK"), T("For new alarms", "Yeni alarmlar için"), "alarm_gap", 1, 1, 30) { "$it $min" }
        intStepper(T("SNOOZE", "ERTELEME"), null, "alarm_snooze", 5, 1, 30) { "$it $min" }
        chips(T("STOPS RINGING AFTER", "ÇALMA SÜRESİ"), listOf("30 $sec" to 30, "1 $min" to 60, "2 $min" to 120, "5 $min" to 300), "alarm_ring_sec", 60)
        val count = AlarmStore.load(this).size
        if (count > 0) content.addView(Ui.text(this, T("Alarms you already made keep their own count and gap; change them in the alarm.",
            "Mevcut alarmlar kendi sayısını ve aralığını korur; alarmın içinden değiştirebilirsin."), 11f, Ui.GREY).apply { setLineSpacing(0f, 1.25f) }, matchWrap(12))

        section(T("CLOCK", "SAAT"))
        toggle(T("24-HOUR TIME", "24 SAAT"), T("Off: 12-hour with AM / PM", "Kapalı: ÖÖ / ÖS ile 12 saat"), "clock_24", true) { ToolWidgets.refreshAll(this) }
        toggle(T("SHOW SECONDS", "SANİYELERİ GÖSTER"), null, "clock_seconds", true)

        section(T("BATTERY", "PİL"))
        toggle(T("CHARGE LIMIT ALERT", "ŞARJ SINIRI UYARISI"), T("Notifies you to unplug", "Şarjı çıkarman için bildirir"), "batt_limit", true)
        chips(T("ALERT AT", "UYARI SEVİYESİ"), listOf(70, 80, 85, 90, 95).map { "%$it" to it }, "batt_limit_pct", 80)

        section(T("TIMER", "SAYAÇ"))
        intStepper(T("STARTS AT", "BAŞLANGIÇ SÜRESİ"), null, "timer_default_min", 5, 1, 180) { "$it $min" }

        section(T("METRONOME", "METRONOM"))
        intStepper(T("TEMPO", "TEMPO"), null, "metro_bpm", 120, 40, 220, 5) { "$it BPM" }

        section(T("MEMENTO MORI", "MEMENTO MORI"))
        stepper(T("LIFE EXPECTANCY", "BEKLENEN ÖMÜR"), null, { Memento.life(this) }, { Memento.setLife(this, it); MementoWidgetRefresh.go(this) },
            30, 120, 1) { T("$it YRS", "$it YIL") }

        content.post { (content.parent as? ScrollView)?.scrollTo(0, y) }
    }
}
