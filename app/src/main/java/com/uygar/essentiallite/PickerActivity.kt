package com.uygar.essentiallite

import android.graphics.Color
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.widget.EditText
import android.widget.ScrollView
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.util.Calendar

/**
 * Hatırlatıcı tarih ve saat seçici (tasarım 06c): TARİH ve SAAT sekmeleri, hızlı seçimler, ay takvimi,
 * saat ve dakika artırıcıları. Geçmiş zaman seçilemez. KUR'a basınca kayda hatırlatıcı kurulur.
 */
class PickerActivity : BaseActivity() {

    private var file: File? = null
    private var editing: Reminders.Item? = null
    private var repeat = Reminders.NONE
    private var manual = false
    private lateinit var titleField: EditText
    private lateinit var repeatRow: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var diffView: TextView
    private lateinit var kur: TextView

    private var tab = "date"
    private var vy = 0
    private var vm = 0
    private var sel = Triple(0, 0, 0) // yıl, ay (0-11), gün
    private var hour = 9
    private var minute = 0

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        file = intent.getStringExtra("path")?.let { File(it) }
        val rid = intent.getLongExtra(Reminders.EXTRA_ID, 0L)
        editing = if (rid != 0L) Reminders.find(this, rid)
        else file?.let { f -> Reminders.load(this).firstOrNull { it.note == f.name } }
        if (file == null) file = editing?.let { Reminders.noteFile(this, it) }

        // Varsayılan: bir saat sonrası (dakika 0), yani en yakın uygun zaman.
        val base = Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 1); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }
        // Takvimde bir gün seçiliyken eklenirse o gün; düzenlemede kayıtlı zaman.
        val day = intent.getLongExtra("day", 0L)
        if (day > 0L) {
            manual = true
            val nine = Calendar.getInstance().apply { timeInMillis = day; set(Calendar.HOUR_OF_DAY, 9) }.timeInMillis
            if (nine > System.currentTimeMillis()) base.timeInMillis = nine
        }
        editing?.let { base.timeInMillis = it.shown; repeat = it.repeat; manual = true }
        sel = Triple(base.get(Calendar.YEAR), base.get(Calendar.MONTH), base.get(Calendar.DAY_OF_MONTH))
        hour = base.get(Calendar.HOUR_OF_DAY)
        minute = base.get(Calendar.MINUTE)
        vy = sel.first
        vm = sel.second

        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        diffView = Ui.text(this, "", 11f, Ui.GREY).apply { letterSpacing = 0.14f }
        kur = Ui.text(this, T("SET", "KUR"), 12f, Ui.WHITE, bold = true).apply {
            letterSpacing = 0.2f
            gravity = Gravity.CENTER
            setPadding(dp(32), 0, dp(32), 0)
            Ui.pressAnim(this)
            setOnClickListener { if (targetMillis() > System.currentTimeMillis()) save() }
        }
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(Ui.text(this@PickerActivity, T("CANCEL", "İPTAL"), 11f, Ui.GREY, bold = true).apply {
                letterSpacing = 0.16f
                setPadding(dp(8), dp(18), dp(16), dp(18))
                setOnClickListener { finish() }
            })
            addView(View(this@PickerActivity), LinearLayout.LayoutParams(0, 1, 1f))
            addView(kur, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(56)))
        }
        titleField = EditText(this).apply {
            hint = T("What? e.g. tomorrow 15:00 dentist", "Ne? ör. yarın 15:00 dişçi")
            setHintTextColor(Ui.DIM)
            setTextColor(Ui.WHITE)
            textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = Ui.rounded(this@PickerActivity, Ui.BG, 22f, Ui.BORDER2)
            setPadding(dp(18), dp(12), dp(18), dp(12))
            setText(editing?.title.orEmpty())
            visibility = if (file == null) View.VISIBLE else View.GONE
            // Yazıdaki tarih/saat takvime kendiliğinden yansır; elle seçim yapılınca durur.
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (manual) return
                    val at = Reminders.parse(s.toString()) ?: return
                    val c = Calendar.getInstance().apply { timeInMillis = at }
                    sel = Triple(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
                    vy = sel.first
                    vm = sel.second
                    hour = c.get(Calendar.HOUR_OF_DAY)
                    minute = c.get(Calendar.MINUTE)
                    render()
                }
            })
        }
        repeatRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        drawRepeat()
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(body) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG)
            setPadding(dp(20), dp(44), dp(20), dp(28))
            addView(titleField, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 0, 0, dp(12)) })
            addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(repeatRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(10), 0, 0) })
            addView(footer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(0, dp(12), 0, 0)
            })
        }
        setContentView(root)
        render()
    }

    private fun targetMillis(): Long = Calendar.getInstance().apply {
        set(sel.first, sel.second, sel.third, hour, minute, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun drawRepeat() {
        repeatRow.removeAllViews()
        listOf(T("ONCE", "BİR KEZ"), T("DAILY", "GÜNLÜK"), T("WEEKLY", "HAFTALIK"), T("MONTHLY", "AYLIK"), T("YEARLY", "YILLIK")).forEachIndexed { i, label ->
            val on = i == repeat
            repeatRow.addView(Ui.text(this, label, 9f, if (on) Ui.WHITE else Ui.GREY, bold = on).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                background = Ui.rounded(this@PickerActivity, Color.TRANSPARENT, 18f, if (on) Ui.RED else Ui.LINE)
                setOnClickListener { repeat = i; drawRepeat() }
            }, LinearLayout.LayoutParams(0, dp(36), 1f).apply { setMargins(0, 0, if (i < 4) dp(5) else 0, 0) })
        }
    }

    private fun save() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
            return
        }
        commit()
    }

    override fun onRequestPermissionsResult(req: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(req, perms, results)
        if (req == 7 && targetMillis() > System.currentTimeMillis()) commit()
    }

    private fun commit() {
        val at = targetMillis()
        val f = file
        if (f != null) Reminders.set(this, f, at, repeat)
        else Reminders.save(this, Reminders.Item(editing?.id ?: System.currentTimeMillis(), titleField.text.toString().trim(), at, at, repeat))
        Store.toast(this, T("REMINDER: ${Store.stamp(at)}", "HATIRLATICI: ${Store.stamp(at)}"))
        finish()
    }

    private fun render() {
        body.removeAllViews()
        // Her çizimde yeni bir etiket: önceki satırda kalan görünüm yeniden eklenemez.
        diffView = Ui.text(this, "", 11f, Ui.GREY).apply { letterSpacing = 0.14f }
        val at = targetMillis()
        val diff = (at - System.currentTimeMillis()) / 60_000L
        val ok = diff > 0
        diffView.text = when {
            !ok -> T("PAST TIME", "GEÇMİŞ ZAMAN")
            diff >= 1440 -> T("IN ${diff / 1440} D ${diff % 1440 / 60} H", "${diff / 1440} G ${diff % 1440 / 60} SA SONRA")
            diff >= 60 -> T("IN ${diff / 60} H ${diff % 60} MIN", "${diff / 60} SA ${diff % 60} DK SONRA")
            else -> T("IN $diff MIN", "$diff DK SONRA")
        }
        diffView.setTextColor(if (ok) Ui.GREY else Ui.RED)
        kur.setTextColor(if (ok) Ui.WHITE else Ui.GREY)
        kur.background = Ui.rounded(this, Color.TRANSPARENT, 28f, if (ok) Ui.WHITE else Ui.BORDER2)

        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(Ui.kindLabel(this@PickerActivity, T("REMIND", "HATIRLAT")), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(diffView)
        })

        val dayNames = if (Lang.turkish) arrayOf("PZR", "PZT", "SAL", "ÇAR", "PER", "CUM", "CMT") else arrayOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT")
        val weekday = dayNames[Calendar.getInstance().apply { set(sel.first, sel.second, sel.third) }.get(Calendar.DAY_OF_WEEK) - 1]
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(tabBox(T("DATE · $weekday", "TARİH · $weekday"), "%02d.%02d".format(sel.third, sel.second + 1), tab == "date") { tab = "date"; render() },
                LinearLayout.LayoutParams(0, dp(92), 1f).apply { setMargins(0, dp(18), dp(4), 0) })
            addView(tabBox(T("CLOCK", "SAAT"), "%02d:%02d".format(hour, minute), tab == "time") { tab = "time"; render() },
                LinearLayout.LayoutParams(0, dp(92), 1f).apply { setMargins(dp(4), dp(18), 0, 0) })
        })

        val quick = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, 0)
        }
        quickChip(quick, T("TODAY 18:00", "BUGÜN 18:00"), 0, 18)
        quickChip(quick, T("TOMORROW 09:00", "YARIN 09:00"), 1, 9)
        quickChip(quick, T("NEXT WEEK 09:00", "GELECEK HAFTA 09:00"), 7, 9)
        body.addView(quick)

        val content = FrameLayout(this)
        content.addView(if (tab == "date") calendarView() else timeView())
        body.addView(content, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(14), 0, 0) })
    }

    private fun tabBox(label: String, value: String, selected: Boolean, onClick: () -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(12), dp(16), dp(10))
        background = Ui.rounded(this@PickerActivity, Color.BLACK, 24f, if (selected) Ui.WHITE else Ui.BORDER)
        Ui.pressAnim(this)
        setOnClickListener { onClick() }
        addView(Ui.text(this@PickerActivity, label, 10f, Ui.GREY).apply { letterSpacing = 0.14f })
        addView(Ui.display(this@PickerActivity, value, 40f, if (selected) Ui.WHITE else Ui.GREY2))
    }

    /** Hızlı seçim: bugünden [addDays] gün sonra, [hh]:00. Geçmiş zamanlar soluk ve seçilemez. */
    private fun quickChip(row: LinearLayout, label: String, addDays: Int, hh: Int) {
        val c = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, addDays)
            set(Calendar.HOUR_OF_DAY, hh)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
        }
        val valid = c.timeInMillis > System.currentTimeMillis()
        row.addView(Ui.text(this, label, 10f, if (valid) Ui.GREY2 else Ui.DIM).apply {
            letterSpacing = 0.1f
            gravity = Gravity.CENTER
            background = Ui.rounded(this@PickerActivity, Color.TRANSPARENT, 20f, Ui.LINE)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            if (valid) {
                Ui.pressAnim(this)
                setOnClickListener {
                    sel = Triple(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
                    vy = sel.first
                    vm = sel.second
                    hour = hh
                    minute = 0
                    manual = true
                    render()
                }
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 0, dp(8), 0) })
    }

    private fun calendarView(): View {
        val months = if (Lang.turkish) arrayOf("OCAK", "ŞUBAT", "MART", "NİSAN", "MAYIS", "HAZİRAN", "TEMMUZ", "AĞUSTOS", "EYLÜL", "EKİM", "KASIM", "ARALIK") else arrayOf("JANUARY", "FEBRUARY", "MARCH", "APRIL", "MAY", "JUNE", "JULY", "AUGUST", "SEPTEMBER", "OCTOBER", "NOVEMBER", "DECEMBER")
        val today = Calendar.getInstance()
        val tY = today.get(Calendar.YEAR)
        val tM = today.get(Calendar.MONTH)
        val tD = today.get(Calendar.DAY_OF_MONTH)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val canPrev = vy > tY || (vy == tY && vm > tM)
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(Ui.text(this@PickerActivity, "‹", 22f, if (canPrev) Ui.WHITE else Ui.DIM).apply {
                setPadding(dp(16), 0, dp(16), 0)
                if (canPrev) setOnClickListener { shiftMonth(-1) }
            })
            addView(Ui.text(this@PickerActivity, "${months[vm]} $vy", 12f, Ui.WHITE, bold = true).apply {
                letterSpacing = 0.2f
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(Ui.text(this@PickerActivity, "›", 22f, Ui.WHITE).apply {
                setPadding(dp(16), 0, dp(16), 0)
                setOnClickListener { shiftMonth(1) }
            })
        })

        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            (if (Lang.turkish) arrayOf("PZT", "SAL", "ÇAR", "PER", "CUM", "CMT", "PZR") else arrayOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")).forEach { d ->
                addView(Ui.text(this@PickerActivity, d, 9f, Ui.GREY).apply {
                    gravity = Gravity.CENTER
                    letterSpacing = 0.06f
                }, LinearLayout.LayoutParams(0, dp(28), 1f))
            }
        })

        val first = Calendar.getInstance().apply { set(vy, vm, 1) }
        val offset = (first.get(Calendar.DAY_OF_WEEK) + 5) % 7
        val days = first.getActualMaximum(Calendar.DAY_OF_MONTH)
        var day = 1 - offset
        repeat(6) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            repeat(7) {
                val d = day
                val inMonth = d in 1..days
                val past = inMonth && Calendar.getInstance().apply { set(vy, vm, d, 23, 59) }.timeInMillis < System.currentTimeMillis()
                val picked = inMonth && sel.first == vy && sel.second == vm && sel.third == d
                row.addView(FrameLayout(this).apply {
                    if (inMonth) {
                        addView(Ui.text(this@PickerActivity, d.toString(), 13f,
                            if (picked) Color.BLACK else if (past) Ui.DIM else Ui.WHITE, bold = picked).apply {
                            gravity = Gravity.CENTER
                            background = if (picked) Ui.rounded(this@PickerActivity, Ui.WHITE, 19f) else null
                        }, FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER))
                        if (vy == tY && vm == tM && d == tD) {
                            addView(View(this@PickerActivity).apply { background = Ui.rounded(this@PickerActivity, Ui.RED, 2f) },
                                FrameLayout.LayoutParams(dp(4), dp(4), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
                        }
                        if (!past) {
                            Ui.pressAnim(this)
                            setOnClickListener {
                                sel = Triple(vy, vm, d)
                                manual = true
                                render()
                            }
                        }
                    }
                }, LinearLayout.LayoutParams(0, dp(42), 1f))
                day++
            }
            col.addView(row)
        }
        return col
    }

    private fun shiftMonth(dir: Int) {
        val c = Calendar.getInstance().apply { set(vy, vm, 1); add(Calendar.MONTH, dir) }
        vy = c.get(Calendar.YEAR)
        vm = c.get(Calendar.MONTH)
        render()
    }

    private fun timeView(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        addView(stepper(hour) { d -> hour = (hour + d + 24) % 24 })
        addView(Ui.display(this@PickerActivity, ":", 64f, Ui.RED).apply { setPadding(dp(10), 0, dp(10), dp(14)) })
        addView(stepper(minute) { d -> minute = (minute + 5 * d + 60) % 60 })
    }

    /** Değer, yukarı ve aşağı oklarıyla. [onStep] +1 ya da -1 alır. */
    private fun stepper(value: Int, onStep: (Int) -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(arrow("+") { onStep(1); manual = true; render() })
        addView(Ui.display(this@PickerActivity, "%02d".format(value), 96f, Ui.WHITE).apply { gravity = Gravity.CENTER })
        addView(arrow("−") { onStep(-1); manual = true; render() })
    }

    private fun arrow(label: String, onClick: () -> Unit): TextView = Ui.text(this, label, 26f, Ui.GREY2, bold = true).apply {
        gravity = Gravity.CENTER
        setPadding(0, dp(6), 0, dp(6))
        Ui.pressAnim(this)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(dp(96), dp(52))
    }
}
