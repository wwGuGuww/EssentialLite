package com.uygar.essentiallite

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** Alarm kayıtları ve zamanlama (tasarım 14b). Günler Pazartesi'den Pazar'a doğru. */
object AlarmStore {
    /**
     * One alarm. [six] turns the follow-up series on; [count] is how many times it rings in total and [gap] the
     * minutes between rings (the series used to be fixed at 6 rings, 1 minute apart).
     */
    class A(val id: Long, var m: Int, var label: String, var days: BooleanArray, var on: Boolean, var six: Boolean,
            var tone: String = "", var glyph: String = "BREATHE", var count: Int = 6, var gap: Int = 1) {
        fun copy() = A(id, m, label, days.copyOf(), on, six, tone, glyph, count, gap)
    }

    const val MAX_RINGS = 15
    private const val SNOOZE_K = 19
    private const val CHANNEL = "alarm"
    private const val PREF = "essentiallite_prefs"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    /** Defaults for a new alarm, from the alarm settings. */
    fun defaultCount(ctx: Context) = sp(ctx).getInt("alarm_count", 6).coerceIn(2, MAX_RINGS)
    fun defaultGap(ctx: Context) = sp(ctx).getInt("alarm_gap", 1).coerceIn(1, 30)
    fun defaultSeries(ctx: Context) = sp(ctx).getBoolean("alarm_series", false)
    /** Minutes added by the minute arrows: 1, 5 or 10. */
    fun step(ctx: Context) = sp(ctx).getInt("alarm_step", 1)
    fun snoozeMin(ctx: Context) = sp(ctx).getInt("alarm_snooze", 5).coerceIn(1, 30)
    fun ringSeconds(ctx: Context) = sp(ctx).getInt("alarm_ring_sec", 60).coerceIn(15, 300)

    fun load(ctx: Context): MutableList<A> = runCatching {
        val arr = JSONArray(sp(ctx).getString("alarms", "[]"))
        MutableList(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            val d = o.getJSONArray("days")
            A(o.getLong("id"), o.getInt("m"), o.getString("label"), BooleanArray(7) { d.getInt(it) == 1 }, o.getBoolean("on"), o.getBoolean("six"),
                o.optString("tone", ""), o.optString("glyph", "BREATHE").let { g -> if (g == "NEFES") "BREATHE" else if (g == "KAPALI") "OFF" else g },
                o.optInt("count", 6).coerceIn(2, MAX_RINGS), o.optInt("gap", 1).coerceIn(1, 30))
        }
    }.getOrDefault(mutableListOf())

    fun save(ctx: Context, list: List<A>) {
        val arr = JSONArray()
        list.forEach { a ->
            arr.put(JSONObject().put("id", a.id).put("m", a.m).put("label", a.label)
                .put("days", JSONArray(a.days.map { if (it) 1 else 0 })).put("on", a.on).put("six", a.six)
                .put("tone", a.tone).put("glyph", a.glyph).put("count", a.count).put("gap", a.gap))
        }
        sp(ctx).edit().putString("alarms", arr.toString()).apply()
        refreshWidgets(ctx)
    }

    /** Alarm widget'ları değişikliği hemen göstersin diye yeniden çizer (dakikalık yenilemeyi beklemez). */
    fun refreshWidgets(ctx: Context) {
        val app = ctx.applicationContext
        Thread { runCatching { ToolWidgets.refreshAll(app) } }.start()
    }

    /**
     * Widget'taki anahtar: açıkken en yakın alarmı kapatır ve hatırlar; kapalıyken en son kapatılanı (yoksa ilk alarmı)
     * yeniden açar. Döndürülen metin ekranda kısa bir bildirim olarak gösterilir.
     */
    fun toggleNext(ctx: Context): String {
        val list = load(ctx)
        val now = System.currentTimeMillis()
        val next = list.filter { it.on }.minByOrNull { nextTrigger(it, now) }
        val target: A
        if (next != null) {
            target = next
            target.on = false
            sp(ctx).edit().putLong("widget_alarm_off", next.id).apply()
        } else {
            val id = sp(ctx).getLong("widget_alarm_off", 0L)
            target = list.firstOrNull { it.id == id } ?: list.firstOrNull() ?: return T("NO ALARM · OPEN THE APP", "ALARM YOK · UYGULAMAYI AÇ")
            target.on = true
        }
        save(ctx, list)
        schedule(ctx)
        val t = ToolUi.p2((target.m / 60).toLong()) + ":" + ToolUi.p2((target.m % 60).toLong())
        return if (target.on) T("ALARM ON · $t", "ALARM AÇIK · $t") else T("ALARM OFF · $t", "ALARM KAPALI · $t")
    }

    /** Index of the last ring of an alarm (0 when the series is off). */
    fun last(a: A) = if (a.six) a.count - 1 else 0

    /** Verilen alarmın bir sonraki çalma anı (ms). Gün seçilmemişse bir sonraki ilk uygun saat. */
    fun nextTrigger(a: A, from: Long = System.currentTimeMillis()): Long {
        for (off in 0..8) {
            val c = Calendar.getInstance().apply {
                timeInMillis = from
                add(Calendar.DAY_OF_YEAR, off)
                set(Calendar.HOUR_OF_DAY, a.m / 60); set(Calendar.MINUTE, a.m % 60); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            val idx = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7
            if (c.timeInMillis > from && (a.days.none { it } || a.days[idx])) return c.timeInMillis
        }
        return from + 24 * 3600_000L
    }

    /** Açık alarmlar arasından en yakını: ("HH:MM", "n SA m DK SONRA"). */
    fun next(ctx: Context): Pair<String, String>? {
        val now = System.currentTimeMillis()
        val best = load(ctx).filter { it.on }.map { it to nextTrigger(it, now) }.minByOrNull { it.second } ?: return null
        val min = ((best.second - now + 59_999L) / 60000).toInt()
        val t = ToolUi.p2((best.first.m / 60).toLong()) + ":" + ToolUi.p2((best.first.m % 60).toLong())
        return t to T("IN ${min / 60} H ${min % 60} MIN", "${min / 60} SA ${min % 60} DK SONRA")
    }

    /** First ring time of a series that is running now, or null. */
    private fun series(ctx: Context, a: A): Long? {
        val parts = (sp(ctx).getString("alarm_seq_" + a.id, null) ?: return null).split(',')
        val at = parts[0].toLong()
        return if (parts[1].toInt() == a.m && System.currentTimeMillis() < at + a.count * a.gap * 60_000L) at else null
    }

    fun startSeries(ctx: Context, a: A) {
        val minute = System.currentTimeMillis() / 60_000L * 60_000L
        sp(ctx).edit().putString("alarm_seq_" + a.id, "$minute,${a.m}").apply()
    }

    fun endSeries(ctx: Context, id: Long) = sp(ctx).edit().remove("alarm_seq_$id").apply()

    private fun code(id: Long, k: Int) = ((id % 100000L).toInt() * 20 + k)

    private fun pi(ctx: Context, a: A, k: Int): PendingIntent = PendingIntent.getBroadcast(
        ctx, code(a.id, k),
        Intent(ctx, AlarmReceiver::class.java).putExtra("id", a.id).putExtra("k", k).putExtra("m", a.m).putExtra("label", a.label),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun cancelCodes(ctx: Context, id: Long, ks: IntRange) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val dummy = A(id, 0, "", BooleanArray(7), false, false)
        for (k in ks) am.cancel(pi(ctx, dummy, k))
    }

    /** Alarms set by older versions used request codes id*10+k; they are cancelled once. */
    private fun dropLegacy(ctx: Context, ids: List<Long>) {
        if (sp(ctx).getBoolean("alarm_codes_v2", false)) return
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        for (id in ids) for (k in (0..5) + 9) {
            am.cancel(PendingIntent.getBroadcast(ctx, (id % 100000L).toInt() * 10 + k, Intent(ctx, AlarmReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }
        sp(ctx).edit().putBoolean("alarm_codes_v2", true).apply()
    }

    private val ALL = 0 until MAX_RINGS

    /** Tüm alarmları baştan kurar. */
    fun schedule(ctx: Context) {
        val list = load(ctx)
        val known = (sp(ctx).getString("alarm_ids", "") ?: "").split(',').mapNotNull { it.toLongOrNull() }
        dropLegacy(ctx, (known + list.map { it.id }).distinct())
        list.forEach { setOne(ctx, it, ALL) }
        known.filter { id -> list.none { it.id == id } }.forEach { cancelCodes(ctx, it, ALL) }
        sp(ctx).edit().putString("alarm_ids", list.joinToString(",") { it.id.toString() }).apply()
    }

    /** Tek bir alarmın verilen kodlarını kurar (kapalıysa ya da serinin dışındaysa iptal eder). */
    fun setOne(ctx: Context, a: A, ks: IntRange) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val show = PendingIntent.getActivity(ctx, 7003, Intent(ctx, AlarmActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val base = nextTrigger(a)
        if (!a.on || !a.six) endSeries(ctx, a.id)
        val running = series(ctx, a)
        for (k in ks) {
            if (!a.on || k > last(a)) { am.cancel(pi(ctx, a, k)); continue }
            // A reschedule in the middle of a series (app opened, another alarm edited, reboot) keeps the rings still due.
            var at = base + k * a.gap * 60_000L
            if (k > 0 && running != null) {
                at = running + k * a.gap * 60_000L
                if (at <= System.currentTimeMillis()) continue
            }
            try {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pi(ctx, a, k))
            } catch (e: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(ctx, a, k))
            }
        }
    }

    /** "I'm up": drops the rest of the series. A repeating alarm gets its follow-ups back for the next day. */
    fun cancelFollowUps(ctx: Context, id: Long) {
        cancelCodes(ctx, id, 1 until MAX_RINGS)
        endSeries(ctx, id)
        val list = load(ctx)
        val a = list.firstOrNull { it.id == id } ?: return
        if (a.days.none { it }) { a.on = false; save(ctx, list) }
        setOne(ctx, a, 1 until MAX_RINGS)
    }

    /** Çalan alarmı [minutes] dakika sonraya ertelenmiş tek seferlik bir alarmla yeniden kurar (kayıtlı alarmı değiştirmez). */
    fun snooze(ctx: Context, id: Long, m: Int, label: String, minutes: Int) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = PendingIntent.getBroadcast(
            ctx, code(id, SNOOZE_K),
            Intent(ctx, AlarmReceiver::class.java).putExtra("id", id).putExtra("k", SNOOZE_K).putExtra("m", m).putExtra("label", label),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val show = PendingIntent.getActivity(ctx, 7003, Intent(ctx, AlarmActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val at = System.currentTimeMillis() + minutes * 60_000L
        try { am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), intent) }
        catch (e: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent) }
    }

    fun channel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Alarm", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), attrs)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 500, 300, 500, 300, 500)
        })
    }

    /** Alarmı çaldırır: ses, titreşim ve tam ekran bildirimi [AlarmRingService] üstlenir; sesi ve Glyph desenini alarm belirler. */
    fun notifyRing(ctx: Context, id: Long, m: Int, label: String, left: Int = 0) {
        val a = load(ctx).firstOrNull { it.id == id }
        val intent = Intent(ctx, AlarmRingService::class.java)
            .putExtra("id", id).putExtra("m", m).putExtra("label", label).putExtra("left", left)
            .putExtra("tone", a?.tone ?: "").putExtra("glyph", a?.glyph ?: "BREATHE")
        runCatching { ctx.startForegroundService(intent) }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        val id = intent.getLongExtra("id", 0)
        val k = intent.getIntExtra("k", 0)
        val list = AlarmStore.load(app)
        val a = list.firstOrNull { it.id == id }
        AlarmStore.refreshWidgets(app)
        val last = a?.let { AlarmStore.last(it) } ?: 0
        val left = if (a != null && k < last) last - k else 0
        AlarmStore.notifyRing(app, id, intent.getIntExtra("m", 0), intent.getStringExtra("label") ?: "", left)
        if (a == null || k >= AlarmStore.MAX_RINGS) return
        val repeating = a.days.any { it }
        if (k == 0) {
            if (a.six) AlarmStore.startSeries(app, a)
            if (repeating) AlarmStore.setOne(app, a, 0..0)
        }
        // A one-time alarm stays on until its last ring, otherwise a reschedule would cancel the follow-ups.
        if (k == last) {
            AlarmStore.endSeries(app, id)
            if (!repeating) { a.on = false; AlarmStore.save(app, list) }
            else if (a.six) AlarmStore.setOne(app, a, 1 until AlarmStore.MAX_RINGS)
        }
    }
}

/** Silences the current ring. With "all", the remaining rings of the series are cancelled too. */
class AlarmDismissReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getLongExtra("id", 0)
        if (intent.getBooleanExtra("all", false)) AlarmStore.cancelFollowUps(ctx.applicationContext, id)
        AlarmRingService.stop(ctx.applicationContext)
        (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(id.toInt())
    }
}

class AlarmActivity : BaseActivity() {
    private var alarms = mutableListOf<AlarmStore.A>()
    private lateinit var nextView: TextView
    private lateinit var nextIn: TextView
    private lateinit var listBox: LinearLayout
    private lateinit var overlay: FrameLayout
    private lateinit var panel: LinearLayout
    private var edit: AlarmStore.A? = null
    private var editNew = false
    private val L get() = if (Lang.turkish) listOf("P", "S", "Ç", "P", "C", "C", "P") else listOf("M", "T", "W", "T", "F", "S", "S")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fun dp(v: Int) = ToolUi.dp(this, v)
        nextView = Ui.display(this, "--:--", 48f)
        nextIn = Ui.text(this, "", 11f, Ui.GREY).apply { letterSpacing = 0.14f }
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val add = outlineBtn(this, T("ADD ALARM", "ALARM EKLE"), true, Ui.WHITE, Ui.WHITE) { openSheet(null) }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(ToolUi.tabs(this@AlarmActivity, 1), LinearLayout.LayoutParams(MATCH, dp(44)))
            addView(LinearLayout(this@AlarmActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.text(this@AlarmActivity, T("NEXT", "SONRAKİ"), 10f, Ui.GREY).apply { letterSpacing = 0.18f })
                addView(nextView, LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(0, dp(8), 0, 0) })
                addView(nextIn, LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(0, dp(10), 0, 0) })
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(18), 0, 0) })
            addView(View(this@AlarmActivity).apply { setBackgroundColor(Ui.BORDER) }, LinearLayout.LayoutParams(MATCH, dp(1)).apply { setMargins(0, dp(18), 0, 0) })
            addView(ScrollView(this@AlarmActivity).apply {
                isVerticalScrollBarEnabled = false
                addView(listBox)
            }, LinearLayout.LayoutParams(MATCH, 0, 1f))
            addView(add, LinearLayout.LayoutParams(MATCH, dp(56)).apply { setMargins(0, dp(18), 0, 0) })
        }
        ToolUi.screen(this, "ALARM", ToolUi.dateLabel(), body)

        // Düzenleme sayfası: koyu perde + alttan çıkan panel.
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Ui.SURFACE)
                val r = 32 * resources.displayMetrics.density
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                setStroke(resources.displayMetrics.density.toInt().coerceAtLeast(1), Ui.BORDER)
            }
            setPadding(dp(20), dp(24), dp(20), dp(28))
        }
        overlay = FrameLayout(this).apply {
            visibility = View.GONE
            addView(View(this@AlarmActivity).apply {
                setBackgroundColor(0xB8000000.toInt())
                setOnClickListener { closeSheet() }
            }, FrameLayout.LayoutParams(MATCH, MATCH))
            addView(panel, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        }
        (findViewById<ViewGroup>(android.R.id.content)).addView(overlay, FrameLayout.LayoutParams(MATCH, MATCH))

        alarms = AlarmStore.load(this)
        render()
    }

    private fun fmt(m: Int) = ToolUi.p2((m / 60).toLong()) + ":" + ToolUi.p2((m % 60).toLong())

    private fun persist() {
        AlarmStore.save(this, alarms)
        AlarmStore.schedule(this)
        render()
    }

    private fun render() {
        fun dp(v: Int) = ToolUi.dp(this, v)
        val nx = AlarmStore.next(this)
        nextView.text = nx?.first ?: "--:--"
        nextIn.text = nx?.second ?: T("NO ACTIVE ALARMS", "AÇIK ALARM YOK")
        listBox.removeAllViews()
        alarms.forEach { a ->
            val sub = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(Ui.text(this@AlarmActivity, a.label, 10f, if (a.on) Ui.WHITE else Ui.PROG).apply { letterSpacing = 0.14f })
                addView(LinearLayout(this@AlarmActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    L.forEachIndexed { j, l ->
                        addView(Ui.text(this@AlarmActivity, l, 10f, if (a.days[j]) (if (a.on) Ui.WHITE else Ui.PROG) else Ui.BORDER2).apply { letterSpacing = 0.14f },
                            LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(dp(5), 0, 0, 0) })
                    }
                }, LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(dp(10), 0, 0, 0) })
                if (a.six) addView(Ui.text(this@AlarmActivity, "● ×${a.count}", 10f, Ui.RED).apply { letterSpacing = 0.14f }, LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(dp(10), 0, 0, 0) })
            }
            listBox.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(14), 0, dp(14))
                addView(LinearLayout(this@AlarmActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(Ui.display(this@AlarmActivity, fmt(a.m), 34f, if (a.on) Ui.WHITE else Ui.PROG))
                    addView(sub, LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(0, dp(8), 0, 0) })
                    setOnClickListener { openSheet(a) }
                }, LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(DesignSwitch(this@AlarmActivity, a.on) { on -> a.on = on; persist() })
            }, LinearLayout.LayoutParams(MATCH, WRAP))
            listBox.addView(View(this).apply { setBackgroundColor(Ui.BORDER) }, LinearLayout.LayoutParams(MATCH, dp(1)))
        }
    }

    private fun openSheet(a: AlarmStore.A?) {
        editNew = a == null
        edit = a?.copy()
            ?: AlarmStore.A(System.currentTimeMillis(), 420, "ALARM", booleanArrayOf(true, true, true, true, true, false, false), true,
                AlarmStore.defaultSeries(this), count = AlarmStore.defaultCount(this), gap = AlarmStore.defaultGap(this))
        buildSheet()
        overlay.visibility = View.VISIBLE
        panel.translationY = 2000f
        panel.animate().translationY(0f).setDuration(Ui.motion(this, 360)).start()
    }

    private fun closeSheet() {
        panel.animate().translationY(panel.height.toFloat()).setDuration(Ui.motion(this, 240)).withEndAction { overlay.visibility = View.GONE }.start()
    }

    private fun buildSheet() {
        fun dp(v: Int) = ToolUi.dp(this, v)
        val e = edit ?: return
        val step = AlarmStore.step(this).coerceIn(1, 30)
        panel.removeAllViews()
        val title = Ui.text(this, "", 11f, Ui.WHITE, bold = true).apply {
            text = ToolUi.dotText(if (editNew) T("NEW ALARM", "YENİ ALARM") else T("EDIT ALARM", "ALARMI DÜZENLE"))
            letterSpacing = 0.18f
        }
        panel.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(Ui.text(this@AlarmActivity, T("CANCEL", "İPTAL"), 11f, Ui.GREY).apply {
                letterSpacing = 0.16f
                gravity = Gravity.CENTER
                setPadding(dp(4), 0, dp(4), 0)
                setOnClickListener { closeSheet() }
            }, LinearLayout.LayoutParams(WRAP, dp(44)))
        }, LinearLayout.LayoutParams(MATCH, WRAP))

        fun stepper(value: String, up: () -> Unit, dn: () -> Unit) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            fun arrow(t: String, act: () -> Unit) = Ui.text(this@AlarmActivity, t, 14f, Ui.WHITE).apply {
                gravity = Gravity.CENTER
                background = Ui.rounded(this@AlarmActivity, Color.TRANSPARENT, 22f, Ui.LINE)
                Ui.pressAnim(this)
                setOnClickListener { act() }
            }
            addView(arrow("▲", up), LinearLayout.LayoutParams(dp(72), dp(44)))
            addView(Ui.display(this@AlarmActivity, value, 72f), LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(0, dp(6), 0, dp(6)) })
            addView(arrow("▼", dn), LinearLayout.LayoutParams(dp(72), dp(44)))
        }
        panel.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(stepper(ToolUi.p2((e.m / 60).toLong()), { e.m = (e.m + 60) % 1440; buildSheet() }, { e.m = (e.m - 60 + 1440) % 1440; buildSheet() }))
            addView(Ui.display(this@AlarmActivity, ":", 48f, Ui.RED), LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(dp(10), 0, dp(10), dp(6)) })
            addView(stepper(ToolUi.p2((e.m % 60).toLong()), { e.m = ((e.m / step + 1) * step) % 1440; buildSheet() }, { e.m = ((e.m + step - 1) / step * step - step + 1440) % 1440; buildSheet() }))
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(18), 0, 0) })

        panel.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            L.forEachIndexed { j, l ->
                val on = e.days[j]
                addView(Ui.text(this@AlarmActivity, l, 11f, if (on) Ui.WHITE else Ui.GREY, bold = true).apply {
                    gravity = Gravity.CENTER
                    background = Ui.rounded(this@AlarmActivity, Color.TRANSPARENT, 22f, if (on) Ui.WHITE else Ui.LINE)
                    setOnClickListener { e.days[j] = !e.days[j]; buildSheet() }
                }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { setMargins(if (j == 0) 0 else dp(3), 0, if (j == 6) 0 else dp(3), 0) })
            }
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(18), 0, 0) })

        // SES: telefonun kendi alarm sesleri (sistem seçicisi)
        panel.addView(View(this).apply { setBackgroundColor(Ui.BORDER) }, LinearLayout.LayoutParams(MATCH, dp(1)).apply { setMargins(0, dp(18), 0, 0) })
        panel.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
            addView(LinearLayout(this@AlarmActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.text(this@AlarmActivity, T("ALARM SOUND", "ALARM SESİ"), 12f, Ui.WHITE, bold = true).apply { letterSpacing = 0.12f })
                addView(Ui.text(this@AlarmActivity, toneName(e.tone), 10f, Ui.GREY).apply { letterSpacing = 0.1f; maxLines = 1 },
                    LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(0, dp(6), 0, 0) })
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(Ui.text(this@AlarmActivity, T("SELECT →", "SEÇ →"), 11f, Ui.WHITE, bold = true).apply {
                letterSpacing = 0.14f
                gravity = Gravity.CENTER
                setPadding(dp(14), 0, dp(14), 0)
                background = Ui.rounded(this@AlarmActivity, Color.TRANSPARENT, 22f, Ui.LINE)
                Ui.pressAnim(this)
                setOnClickListener { pickTone(e) }
            }, LinearLayout.LayoutParams(WRAP, dp(44)))
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(12), 0, 0) })

        // GLYPH: Nothing Phone (1) ışıkları; seçince kısa süre önizlenir
        if (NothingGlyph.supported()) {
            panel.addView(Ui.text(this, T("GLYPH LIGHTS", "GLYPH IŞIKLARI"), 12f, Ui.WHITE, bold = true).apply { letterSpacing = 0.12f },
                LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(0, dp(14), 0, 0) })
            panel.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                NothingGlyph.patterns.forEachIndexed { j, (key, name) ->
                    val on = e.glyph == key
                    addView(Ui.text(this@AlarmActivity, name, 10f, if (on) Ui.WHITE else Ui.GREY, bold = true).apply {
                        gravity = Gravity.CENTER
                        letterSpacing = 0.06f
                        background = Ui.rounded(this@AlarmActivity, Color.TRANSPARENT, 22f, if (on) Ui.WHITE else Ui.LINE)
                        setOnClickListener {
                            e.glyph = key
                            NothingGlyph.start(this@AlarmActivity, key)
                            glyphHandler.removeCallbacks(glyphStop)
                            glyphHandler.postDelayed(glyphStop, 3500)
                            buildSheet()
                        }
                    }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { setMargins(if (j == 0) 0 else dp(3), 0, if (j == 3) 0 else dp(3), 0) })
                }
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(10), 0, 0) })
        }

        val lastAt = (e.m + (e.count - 1) * e.gap) % 1440
        val note = Ui.text(this, if (e.six) fmt(e.m) + " → " + fmt(lastAt) + T(" · UNTIL STOPPED", " · UYANANA KADAR") else T("OFF · SINGLE ALARM", "KAPALI · TEK ALARM"), 10f, Ui.GREY).apply { letterSpacing = 0.1f }
        panel.addView(View(this).apply { setBackgroundColor(Ui.BORDER) }, LinearLayout.LayoutParams(MATCH, dp(1)).apply { setMargins(0, dp(18), 0, 0) })
        panel.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, 0)
            addView(LinearLayout(this@AlarmActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.text(this@AlarmActivity, T("REPEAT RINGS", "TEKRARLI ÇALMA"), 12f, Ui.WHITE, bold = true).apply { letterSpacing = 0.12f })
                addView(note, LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(0, dp(6), 0, 0) })
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(DesignSwitch(this@AlarmActivity, e.six) { on -> e.six = on; buildSheet() })
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        if (e.six) {
            fun counter(label: String, value: String, dn: () -> Unit, up: () -> Unit) = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(Ui.text(this@AlarmActivity, label, 10f, Ui.GREY).apply { letterSpacing = 0.12f }, LinearLayout.LayoutParams(0, WRAP, 1f))
                fun btn(t: String, act: () -> Unit) = Ui.text(this@AlarmActivity, t, 16f, Ui.WHITE, bold = true).apply {
                    gravity = Gravity.CENTER
                    background = Ui.rounded(this@AlarmActivity, Color.TRANSPARENT, 20f, Ui.LINE)
                    Ui.pressAnim(this)
                    setOnClickListener { act() }
                }
                addView(btn("−", dn), LinearLayout.LayoutParams(dp(44), dp(40)))
                addView(Ui.text(this@AlarmActivity, value, 13f, Ui.WHITE, bold = true).apply { gravity = Gravity.CENTER; letterSpacing = 0.08f },
                    LinearLayout.LayoutParams(dp(72), WRAP))
                addView(btn("+", up), LinearLayout.LayoutParams(dp(44), dp(40)))
            }
            panel.addView(counter(T("HOW MANY", "KAÇ KEZ"), "${e.count}×",
                { e.count = (e.count - 1).coerceAtLeast(2); buildSheet() },
                { e.count = (e.count + 1).coerceAtMost(AlarmStore.MAX_RINGS); buildSheet() }),
                LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(12), 0, 0) })
            panel.addView(counter(T("EVERY", "ARALIK"), T("${e.gap} MIN", "${e.gap} DK"),
                { e.gap = (e.gap - 1).coerceAtLeast(1); buildSheet() },
                { e.gap = (e.gap + 1).coerceAtMost(30); buildSheet() }),
                LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(8), 0, 0) })
        }

        panel.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            if (!editNew) addView(Ui.text(this@AlarmActivity, T("DELETE", "SİL"), 12f, Ui.RED, bold = true).apply {
                gravity = Gravity.CENTER
                letterSpacing = 0.18f
                setPadding(dp(22), 0, dp(22), 0)
                background = Ui.rounded(this@AlarmActivity, Color.TRANSPARENT, 28f, Ui.LINE)
                setOnClickListener { alarms.removeAll { it.id == e.id }; closeSheet(); persist() }
            }, LinearLayout.LayoutParams(WRAP, dp(56)).apply { setMargins(0, 0, dp(10), 0) })
            addView(outlineBtn(this@AlarmActivity, T("SAVE", "KAYDET"), false, Ui.WHITE, Ui.WHITE) {
                e.on = true
                val i = alarms.indexOfFirst { it.id == e.id }
                if (i >= 0) alarms[i] = e else alarms.add(e)
                alarms.sortBy { it.m }
                closeSheet()
                persist()
            }, LinearLayout.LayoutParams(0, dp(56), 1f))
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(18), 0, 0) })
    }

    private val glyphHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val glyphStop = Runnable { NothingGlyph.stop() }

    private fun toneName(uri: String): String {
        if (uri.isEmpty()) return T("DEFAULT ALARM SOUND", "VARSAYILAN ALARM SESİ")
        return runCatching { RingtoneManager.getRingtone(this, android.net.Uri.parse(uri))?.getTitle(this)?.uppercase() }.getOrNull() ?: T("CUSTOM SOUND", "ÖZEL SES")
    }

    private fun pickTone(e: AlarmStore.A) {
        val existing = if (e.tone.isNotEmpty()) android.net.Uri.parse(e.tone) else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val i = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, T("ALARM SOUND", "ALARM SESİ"))
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existing)
        @Suppress("DEPRECATION")
        startActivityForResult(i, 91)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(req, res, data)
        if (req == 91 && res == RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = data?.getParcelableExtra<android.net.Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            val def = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            edit?.tone = if (uri == null || uri == def) "" else uri.toString()
            buildSheet()
        }
    }

    override fun onPause() {
        super.onPause()
        glyphHandler.removeCallbacks(glyphStop)
        NothingGlyph.stop()
    }

    override fun onBackPressed() {
        if (overlay.visibility == View.VISIBLE) closeSheet() else super.onBackPressed()
    }
}
