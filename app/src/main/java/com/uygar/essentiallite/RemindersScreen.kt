package com.uygar.essentiallite

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.CalendarContract
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/**
 * Hatırlatıcılar: üstte nokta matrisli ay takvimi (hatırlatıcı olan günde kırmızı nokta), altta
 * gecikenler / bugün / yaklaşanlar. Güne dokununca yalnızca o gün listelenir.
 */
class RemindersActivity : BaseActivity() {

    private lateinit var col: LinearLayout
    private var month = Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1) }
    private var day = 0L // seçili günün başlangıcı; 0 = seçili değil

    private fun dp(v: Int) = ToolUi.dp(this, v)

    private fun dayStart(t: Long) = Calendar.getInstance().apply {
        timeInMillis = t
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun nextDay(t: Long) = Calendar.getInstance().apply { timeInMillis = t; add(Calendar.DAY_OF_YEAR, 1) }.timeInMillis

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(ScrollView(this@RemindersActivity).apply { isVerticalScrollBarEnabled = false; addView(col) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
            addView(outlineBtn(this@RemindersActivity, T("NEW REMINDER", "YENİ HATIRLATICI"), true, Ui.WHITE, Ui.WHITE) {
                startActivity(Intent(this@RemindersActivity, PickerActivity::class.java).putExtra("day", day))
            }, LinearLayout.LayoutParams(MATCH, dp(56)).apply { setMargins(0, dp(12), 0, 0) })
        }
        ToolUi.screen(this, T("REMINDERS", "HATIRLATICI"), ToolUi.dateLabel(), body)
    }

    override fun onResume() {
        super.onResume()
        Reminders.migrate(this)
        render()
    }

    private fun render() {
        col.removeAllViews()
        val items = Reminders.visible(this)
        col.addView(calendar(items))

        val now = System.currentTimeMillis()
        val today = dayStart(now)
        if (day != 0L) {
            val loc = if (Lang.turkish) Locale("tr") else Locale.ENGLISH
            val list = items.filter { Reminders.occurs(it, day, nextDay(day)) }
            section(SimpleDateFormat("dd.MM EEEE", loc).format(Date(day)).uppercase(loc), list, Ui.GREY)
            if (list.isEmpty()) empty(T("Nothing on this day.", "Bu günde hatırlatıcı yok."))
            return
        }
        val overdue = items.filter { it.overdue(now) }
        val rest = items - overdue.toSet()
        val todays = rest.filter { it.shown < nextDay(today) }
        section(T("OVERDUE", "GECİKENLER"), overdue, Ui.RED)
        section(T("TODAY", "BUGÜN"), todays, Ui.GREY)
        section(T("UPCOMING", "YAKLAŞAN"), rest - todays.toSet(), Ui.GREY)
        if (items.isEmpty()) empty(T("No reminders yet.", "Henüz hatırlatıcı yok."))
    }

    private fun empty(text: String) {
        col.addView(Ui.text(this, text, 11f, Ui.GREY).apply { setPadding(0, dp(12), 0, 0) })
    }

    private fun section(title: String, list: List<Reminders.Item>, color: Int) {
        if (list.isEmpty()) return
        col.addView(Ui.text(this, title, 10f, color).apply { letterSpacing = 0.2f; setPadding(0, dp(18), 0, dp(8)) })
        val repeats = listOf("", T("DAILY", "HER GÜN"), T("WEEKLY", "HER HAFTA"), T("MONTHLY", "HER AY"), T("YEARLY", "HER YIL"))
        list.forEach { item ->
            col.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = Ui.rounded(this@RemindersActivity, Ui.SURFACE, 22f, Ui.BORDER)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                addView(Ui.text(this@RemindersActivity, Reminders.label(this@RemindersActivity, item), 13f, Ui.WHITE, bold = true).apply {
                    maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                })
                val info = listOf(Store.stamp(item.shown), repeats[item.repeat.coerceIn(0, 4)], if (item.snooze > 0) T("SNOOZED", "ERTELENDİ") else "",
                    if (item.note.isNotBlank()) T("NOTE", "NOT") else "").filter { it.isNotEmpty() }.joinToString(" · ")
                addView(Ui.text(this@RemindersActivity, info, 10f, Ui.GREY).apply { letterSpacing = 0.1f }, LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(0, dp(6), 0, 0) })
                Ui.pressAnim(this)
                setOnClickListener { actions(item) }
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, 0, 0, dp(8)) })
        }
    }

    private fun actions(item: Reminders.Item) {
        val list = mutableListOf<Sheet.Action>()
        if (item.repeat == Reminders.NONE) list.add(Sheet.Action(T("DONE", "TAMAMLANDI"), Ui.WHITE) { Reminders.remove(this, item.id); render() })
        else list.add(Sheet.Action(T("SKIP NEXT", "SIRADAKİNİ ATLA"), Ui.WHITE) {
            Reminders.save(this, item.copy(at = Reminders.next(item.start, item.repeat, item.at), snooze = 0L))
            render()
        })
        list.add(Sheet.Action(T("EDIT", "DÜZENLE"), Ui.WHITE) {
            startActivity(Intent(this, PickerActivity::class.java).putExtra(Reminders.EXTRA_ID, item.id))
        })
        val note = Reminders.noteFile(this, item)
        if (note != null && note.extension == "txt") list.add(Sheet.Action(T("OPEN NOTE", "NOTU AÇ"), Ui.WHITE) {
            startActivity(Intent(this, NoteActivity::class.java).putExtra("path", note.absolutePath))
        })
        list.add(Sheet.Action(T("ADD TO PHONE CALENDAR", "TELEFON TAKVİMİNE EKLE"), Ui.WHITE) { toCalendar(item) })
        list.add(Sheet.Action(T("DELETE", "SİL"), Ui.RED) { Reminders.remove(this, item.id); render() })
        Sheet.show(this, T("REMINDER", "HATIRLATICI"), Reminders.label(this, item), list)
    }

    /** Takvim uygulamasının "yeni etkinlik" ekranını doldurur; izin gerektirmez, kaydetmek kullanıcıya kalır. */
    private fun toCalendar(item: Reminders.Item) {
        val i = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, item.shown)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, item.shown + 30 * 60_000L)
            .putExtra(CalendarContract.Events.TITLE, Reminders.label(this, item))
        val rule = listOf(null, "DAILY", "WEEKLY", "MONTHLY", "YEARLY").getOrNull(item.repeat)
        if (rule != null) i.putExtra(CalendarContract.Events.RRULE, "FREQ=$rule")
        runCatching { startActivity(i) }.onFailure { Store.toast(this, T("NO CALENDAR APP", "TAKVİM UYGULAMASI YOK")) }
    }

    private fun calendar(items: List<Reminders.Item>): View {
        val names = if (Lang.turkish) arrayOf("OCAK", "ŞUBAT", "MART", "NİSAN", "MAYIS", "HAZİRAN", "TEMMUZ", "AĞUSTOS", "EYLÜL", "EKİM", "KASIM", "ARALIK")
        else arrayOf("JANUARY", "FEBRUARY", "MARCH", "APRIL", "MAY", "JUNE", "JULY", "AUGUST", "SEPTEMBER", "OCTOBER", "NOVEMBER", "DECEMBER")
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun arrow(label: String, dir: Int) = Ui.text(this, label, 22f, Ui.WHITE).apply {
            setPadding(dp(16), 0, dp(16), 0)
            setOnClickListener { month.add(Calendar.MONTH, dir); day = 0L; render() }
        }
        box.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(arrow("‹", -1))
            addView(Ui.text(this@RemindersActivity, "${names[month.get(Calendar.MONTH)]} ${month.get(Calendar.YEAR)}", 12f, Ui.WHITE, bold = true).apply {
                letterSpacing = 0.2f
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(arrow("›", 1))
        })
        box.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            (if (Lang.turkish) arrayOf("PZT", "SAL", "ÇAR", "PER", "CUM", "CMT", "PZR") else arrayOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")).forEach {
                addView(Ui.text(this@RemindersActivity, it, 9f, Ui.GREY).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, dp(28), 1f))
            }
        })
        val c = (month.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
        c.timeInMillis = dayStart(c.timeInMillis)
        val offset = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7
        val days = c.getActualMaximum(Calendar.DAY_OF_MONTH)
        val today = dayStart(System.currentTimeMillis())
        var d = 1 - offset
        while (d <= days) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            repeat(7) {
                val cell = FrameLayout(this)
                if (d in 1..days) {
                    val from = (c.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, d) }.timeInMillis
                    val picked = from == day
                    cell.addView(Ui.text(this, d.toString(), 13f, if (picked) Ui.BG else if (from < today) Ui.DIM else Ui.WHITE, bold = picked || from == today).apply {
                        gravity = Gravity.CENTER
                        background = if (picked) Ui.rounded(this@RemindersActivity, Ui.WHITE, 19f)
                        else if (from == today) Ui.rounded(this@RemindersActivity, Color.TRANSPARENT, 19f, Ui.WHITE) else null
                    }, FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER_HORIZONTAL or Gravity.TOP))
                    if (items.any { Reminders.occurs(it, from, nextDay(from)) }) {
                        cell.addView(View(this).apply { background = Ui.rounded(this@RemindersActivity, Ui.RED, 3f) },
                            FrameLayout.LayoutParams(dp(5), dp(5), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
                    }
                    cell.setOnClickListener { day = if (picked) 0L else from; render() }
                }
                row.addView(cell, LinearLayout.LayoutParams(0, dp(44), 1f))
                d++
            }
            box.addView(row)
        }
        return box
    }
}
