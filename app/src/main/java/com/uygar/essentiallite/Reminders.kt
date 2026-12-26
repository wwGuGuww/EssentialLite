package com.uygar.essentiallite

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.Locale

/** Nottan tarih/saat bulma, alarm kurma ve bildirim. */
object Reminders {
    private const val CHANNEL = "reminders"

    private val DAYS = mapOf(
        "pazartesi" to Calendar.MONDAY, "salı" to Calendar.TUESDAY, "çarşamba" to Calendar.WEDNESDAY,
        "perşembe" to Calendar.THURSDAY, "cuma" to Calendar.FRIDAY, "cumartesi" to Calendar.SATURDAY,
        "pazar" to Calendar.SUNDAY
    )

    private val DAYS_EN = mapOf(
        "monday" to Calendar.MONDAY, "tuesday" to Calendar.TUESDAY, "wednesday" to Calendar.WEDNESDAY,
        "thursday" to Calendar.THURSDAY, "friday" to Calendar.FRIDAY, "saturday" to Calendar.SATURDAY,
        "sunday" to Calendar.SUNDAY
    )

    /**
     * Finds a date/time in text, English and Turkish: "tomorrow 3pm", "monday", "10.11 14:30", "in 3 days",
     * "in 2 hours", "tonight", "morning" (Turkish: "yarın 15:00", "3 gün sonra", "akşam").
     * Returns the future time in ms, or null when nothing is found.
     * Metinde tarih/saat arar: "yarın 15:00", "pazartesi", "10.11 14:30", "3 gün sonra", "2 saat sonra",
     * "akşam", "sabah". Bulursa gelecekteki zamanı (ms), bulamazsa null döner.
     */
    fun parse(text: String, now: Long = System.currentTimeMillis()): Long? {
        val t = text.lowercase(Locale("tr"))
        val te = text.lowercase(Locale.ROOT)
        val cal = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        var dateFound = false
        var hour = -1
        var minute = 0

        // Göreli süre: "N dakika/saat/gün/hafta sonra"
        Regex("""(\d{1,3})\s*(dakika|dk|saat|gün|hafta)\s*sonra""").find(t)?.let {
            val n = it.groupValues[1].toInt()
            when (it.groupValues[2]) {
                "dakika", "dk" -> return now + n * 60_000L
                "saat" -> return now + n * 3_600_000L
                "gün" -> { cal.add(Calendar.DAY_OF_YEAR, n); dateFound = true }
                "hafta" -> { cal.add(Calendar.DAY_OF_YEAR, 7 * n); dateFound = true }
            }
        }
        if (!dateFound) Regex("""\bin\s+(\d{1,3})\s*(minutes?|mins?|hours?|hrs?|days?|weeks?)\b""").find(te)?.let {
            val n = it.groupValues[1].toInt()
            val u = it.groupValues[2]
            when {
                u.startsWith("min") -> return now + n * 60_000L
                u.startsWith("h") -> return now + n * 3_600_000L
                u.startsWith("d") -> { cal.add(Calendar.DAY_OF_YEAR, n); dateFound = true }
                else -> { cal.add(Calendar.DAY_OF_YEAR, 7 * n); dateFound = true }
            }
        }
        // Açık tarih: 10.11, 10/11, 10.11.2026
        if (!dateFound) Regex("""\b(\d{1,2})[./](\d{1,2})(?:[./](\d{2,4}))?\b""").find(t)?.let {
            val d = it.groupValues[1].toInt()
            val m = it.groupValues[2].toInt()
            if (d in 1..31 && m in 1..12) {
                var y = it.groupValues[3].let { s -> if (s.isEmpty()) cal.get(Calendar.YEAR) else if (s.length == 2) 2000 + s.toInt() else s.toInt() }
                cal.set(y, m - 1, d)
                if (it.groupValues[3].isEmpty() && cal.timeInMillis < now - 3_600_000L) { y += 1; cal.set(y, m - 1, d) }
                dateFound = true
            }
        }
        if (!dateFound) {
            when {
                "yarından sonra" in t || "öbür gün" in t || "ertesi gün" in t -> { cal.add(Calendar.DAY_OF_YEAR, 2); dateFound = true }
                "yarın" in t -> { cal.add(Calendar.DAY_OF_YEAR, 1); dateFound = true }
                "bugün" in t || "bu akşam" in t || "bu sabah" in t -> dateFound = true
                "haftaya" in t -> { cal.add(Calendar.DAY_OF_YEAR, 7); dateFound = true }
                "day after tomorrow" in te -> { cal.add(Calendar.DAY_OF_YEAR, 2); dateFound = true }
                "tomorrow" in te -> { cal.add(Calendar.DAY_OF_YEAR, 1); dateFound = true }
                "next week" in te -> { cal.add(Calendar.DAY_OF_YEAR, 7); dateFound = true }
                "today" in te || "tonight" in te || "this evening" in te || "this morning" in te -> dateFound = true
            }
        }
        if (!dateFound) {
            for ((name, dow) in DAYS) {
                if (Regex("""\b$name\b""").containsMatchIn(t) || Regex("""\b$name(ya|ye|da|de|ye kadar)\b""").containsMatchIn(t)) {
                    var add = (dow - cal.get(Calendar.DAY_OF_WEEK) + 7) % 7
                    if (add == 0) add = 7
                    cal.add(Calendar.DAY_OF_YEAR, add)
                    dateFound = true
                    break
                }
            }
        }
        if (!dateFound) {
            for ((name, dow) in DAYS_EN) {
                if (Regex("""\b$name\b""").containsMatchIn(te)) {
                    var add = (dow - cal.get(Calendar.DAY_OF_WEEK) + 7) % 7
                    if (add == 0) add = 7
                    cal.add(Calendar.DAY_OF_YEAR, add)
                    dateFound = true
                    break
                }
            }
        }

        // Saat: 15:00 (iki nokta) ya da, tarih parçası çıkarıldıktan sonra kalan metinde, 15.30; ayrıca "saat 15"
        val rest = Regex("""\b\d{1,2}[./]\d{1,2}(?:[./]\d{2,4})?\b""").replace(t, " ")
        Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""").find(t)?.let {
            hour = it.groupValues[1].toInt(); minute = it.groupValues[2].toInt()
        }
        if (hour == -1) Regex("""\b([01]?\d|2[0-3])\.([0-5]\d)\b""").find(rest)?.let {
            hour = it.groupValues[1].toInt(); minute = it.groupValues[2].toInt()
        }
        if (hour == -1) Regex("""saat\s*(\d{1,2})\b""").find(t)?.let {
            val h = it.groupValues[1].toInt()
            if (h in 0..23) { hour = h; minute = 0 }
        }
        if (hour == -1) Regex("""\b(1[0-2]|0?[1-9])(?::([0-5]\d))?\s*(am|pm)\b""").find(te)?.let {
            var h = it.groupValues[1].toInt() % 12
            if (it.groupValues[3] == "pm") h += 12
            hour = h; minute = it.groupValues[2].ifEmpty { "0" }.toInt()
        }
        if (hour == -1) Regex("""\bat\s*(\d{1,2})\b""").find(te)?.let {
            val h = it.groupValues[1].toInt()
            if (h in 0..23) { hour = h; minute = 0 }
        }
        if (hour == -1) {
            when {
                "afternoon" in te -> hour = 15
                "noon" in te -> hour = 12
                "tonight" in te -> hour = 21
                "evening" in te -> hour = 19
                "night" in te -> hour = 22
                "morning" in te -> hour = 9
                "öğleden sonra" in t -> hour = 15
                "öğle" in t -> hour = 12
                "akşam" in t -> hour = 19
                "gece" in t -> hour = 22
                "sabah" in t -> hour = 9
            }
        }
        if (!dateFound && hour == -1) return null

        if (hour == -1) { hour = 9; minute = 0 }
        cal.set(Calendar.HOUR_OF_DAY, hour)
        cal.set(Calendar.MINUTE, minute)
        // Yalnızca saat verilmişse ve geçmişse yarına al.
        if (!dateFound && cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_YEAR, 1)
        return if (cal.timeInMillis > now) cal.timeInMillis else null
    }

    const val NONE = 0
    const val DAILY = 1
    const val WEEKLY = 2
    const val MONTHLY = 3
    const val YEARLY = 4

    /**
     * Bir hatırlatıcı. [start] tekrarın ilk zamanı, [at] sıradaki zaman, [note] bağlı kaydın dosya adı
     * (yoksa boş), [snooze] ertelenen zaman, [fired] tek seferlik olanın bildirimi gösterildi mi.
     */
    data class Item(
        val id: Long, val title: String, val start: Long, val at: Long, val repeat: Int,
        val note: String = "", val snooze: Long = 0L, val fired: Boolean = false
    ) {
        /** Listede gösterilen zaman. */
        val shown: Long get() = if (snooze > 0) snooze else at
        fun overdue(now: Long = System.currentTimeMillis()) = repeat == NONE && shown <= now
    }

    private fun file(ctx: Context) = File(Store.dir(ctx), "reminders.json")

    private fun decode(text: String): List<Item> = runCatching {
        val a = JSONArray(text)
        (0 until a.length()).map { i ->
            val j = a.getJSONObject(i)
            Item(
                j.getLong("id"), j.optString("title"), j.getLong("start"), j.getLong("at"),
                j.optInt("repeat"), j.optString("note"), j.optLong("snooze"), j.optBoolean("fired")
            )
        }
    }.getOrDefault(emptyList())

    @Synchronized
    fun load(ctx: Context): List<Item> = file(ctx).let { if (it.exists()) decode(it.readText()) else emptyList() }

    @Synchronized
    private fun store(ctx: Context, items: List<Item>) {
        val a = JSONArray()
        items.forEach {
            a.put(JSONObject().put("id", it.id).put("title", it.title).put("start", it.start).put("at", it.at)
                .put("repeat", it.repeat).put("note", it.note).put("snooze", it.snooze).put("fired", it.fired))
        }
        file(ctx).writeText(a.toString())
    }

    fun find(ctx: Context, id: Long) = load(ctx).firstOrNull { it.id == id }

    /** Bağlı kaydın dosyası; kayıt silinmiş ya da gizlenmişse null. */
    fun noteFile(ctx: Context, item: Item): File? =
        if (item.note.isBlank()) null else File(Store.dir(ctx), item.note).takeIf { it.exists() }

    /** Silinen ya da gizlenen kayda bağlı hatırlatıcılar gösterilmez. */
    fun visible(ctx: Context): List<Item> =
        load(ctx).filter { it.note.isBlank() || noteFile(ctx, it) != null }.sortedBy { it.shown }

    /** Başlık; kayda bağlıysa her seferinde kayıttan okunur (kopyası saklanmaz). */
    fun label(ctx: Context, item: Item): String {
        val f = noteFile(ctx, item)
        if (f != null) {
            val own = Info.read(f).title.ifBlank {
                if (f.extension == "txt") f.useLines { l -> l.firstOrNull { it.isNotBlank() }?.take(80) }.orEmpty() else ""
            }
            return own.ifBlank { T("Note reminder", "Not hatırlatıcısı") }
        }
        return item.title.ifBlank { T("Reminder", "Hatırlatıcı") }
    }

    private fun field(repeat: Int) = when (repeat) {
        DAILY -> Calendar.DAY_OF_YEAR
        WEEKLY -> Calendar.WEEK_OF_YEAR
        MONTHLY -> Calendar.MONTH
        else -> Calendar.YEAR
    }

    /** Tekrarın [after] zamanından sonraki ilk zamanı. Hep [start]'tan sayılır: ayın 31'i kaymaz. */
    fun next(start: Long, repeat: Int, after: Long): Long {
        if (repeat == NONE || start > after) return start
        var k = 0
        while (true) {
            val t = Calendar.getInstance().apply { timeInMillis = start; add(field(repeat), k) }.timeInMillis
            if (t > after) return t
            k++
        }
    }

    /** [from, to) aralığında (takvimde bir gün) hatırlatıcı var mı. */
    fun occurs(item: Item, from: Long, to: Long): Boolean {
        if (item.shown in from until to) return true
        if (item.repeat == NONE || item.at >= to) return false
        return next(item.start, item.repeat, maxOf(from, item.at) - 1) < to
    }

    private fun pending(ctx: Context, id: Long): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, id.hashCode(),
            Intent(ctx, ReminderReceiver::class.java).setData(Uri.parse("remind:$id")).putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun due(item: Item): Long? = when {
        item.snooze > 0 -> if (item.repeat == NONE) item.snooze else minOf(item.snooze, item.at)
        item.repeat != NONE || !item.fired -> item.at
        else -> null
    }

    /** Sıradaki alarmı kurar (tam zamanlı); gerek yoksa kaldırır. */
    private fun schedule(ctx: Context, item: Item) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val due = due(item)
        if (due == null) { am.cancel(pending(ctx, item.id)); return }
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, pending(ctx, item.id))
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, pending(ctx, item.id))
        }
    }

    /** Kayıt kartında görünen hatırlatıcı zamanını eşitler. */
    private fun mirror(ctx: Context, item: Item, removed: Boolean = false) {
        val f = noteFile(ctx, item) ?: return
        val at = if (!removed && item.shown > System.currentTimeMillis()) item.shown else 0L
        if (Info.read(f).remind != at) Info.update(f) { it.copy(remind = at) }
    }

    /** Ekler ya da günceller, alarmını kurar. */
    @Synchronized
    fun save(ctx: Context, item: Item) {
        store(ctx, load(ctx).filter { it.id != item.id } + item)
        mirror(ctx, item)
        schedule(ctx, item)
        refresh(ctx)
    }

    @Synchronized
    fun remove(ctx: Context, id: Long) {
        val item = find(ctx, id) ?: return
        store(ctx, load(ctx).filter { it.id != id })
        mirror(ctx, item, removed = true)
        ctx.getSystemService(AlarmManager::class.java).cancel(pending(ctx, id))
        ctx.getSystemService(NotificationManager::class.java).cancel(id.hashCode())
        refresh(ctx)
    }

    private fun refresh(ctx: Context) {
        val app = ctx.applicationContext
        Thread { runCatching { ToolWidgets.refreshAll(app); CaptureWidget.refreshAll(app) } }.start()
    }

    /** Kayda bağlı hatırlatıcı kurar (kayıt başına bir tane). */
    fun set(ctx: Context, f: File, at: Long, repeat: Int = NONE) {
        val old = load(ctx).firstOrNull { it.note == f.name }
        save(ctx, Item(old?.id ?: System.currentTimeMillis(), "", at, at, repeat, f.name))
    }

    fun cancel(ctx: Context, f: File) {
        load(ctx).filter { it.note == f.name }.forEach { remove(ctx, it.id) }
        Info.update(f) { it.copy(remind = 0L) }
    }

    /** Eski sürümde yalnızca kayıt bilgisinde duran hatırlatıcıları listeye taşır. */
    @Synchronized
    fun migrate(ctx: Context) {
        val known = load(ctx).map { it.note }.toSet()
        val old = Store.all(ctx).filter { it.remind > 0 && it.file.name !in known }
        val am = ctx.getSystemService(AlarmManager::class.java)
        old.forEachIndexed { i, e ->
            am.cancel(PendingIntent.getBroadcast(
                ctx, e.file.nameWithoutExtension.hashCode(), Intent(ctx, ReminderReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            ))
            val item = Item(System.currentTimeMillis() + i, "", e.remind, e.remind, NONE, e.file.name)
            store(ctx, load(ctx) + item)
            schedule(ctx, item)
        }
    }

    /**
     * Cihaz yeniden başlayınca, uygulama güncellenince ya da yedek dönünce alarmları yeniden kurar.
     * Telefon kapalıyken zamanı geçenler hemen bildirilir.
     */
    fun rescheduleAll(ctx: Context) {
        migrate(ctx)
        val now = System.currentTimeMillis()
        load(ctx).forEach {
            val due = due(it)
            if (due != null && due <= now) fire(ctx, it.id) else schedule(ctx, it)
        }
    }

    /** Zamanı gelen hatırlatıcı: bildirim gösterir, tekrarlıysa sıradakini kurar. */
    @Synchronized
    internal fun fire(ctx: Context, id: Long) {
        val item = find(ctx, id) ?: return
        if (item.note.isNotBlank() && noteFile(ctx, item) == null) return
        notify(ctx, item)
        val now = System.currentTimeMillis() + 1000
        var done = item
        if (done.snooze in 1..now) done = done.copy(snooze = 0L)
        if (done.at <= now) {
            done = if (done.repeat == NONE) done.copy(fired = true)
            else done.copy(at = next(done.start, done.repeat, now))
        }
        save(ctx, done)
    }

    private fun notify(ctx: Context, item: Item) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, T("Reminders", "Hatırlatıcılar"), NotificationManager.IMPORTANCE_HIGH))
        val body = label(ctx, item)
        val note = noteFile(ctx, item)
        val target = if (note != null && note.extension == "txt")
            Intent(ctx, NoteActivity::class.java).putExtra("path", note.absolutePath)
        else Intent(ctx, RemindersActivity::class.java)
        val open = PendingIntent.getActivity(
            ctx, item.id.hashCode(),
            target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("● DOTMATTER")
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(action(ctx, item.id, ACTION_DONE, 0, T("DONE", "TAMAM")))
            .addAction(action(ctx, item.id, ACTION_SNOOZE, 10, T("10 MIN", "10 DK")))
            .addAction(action(ctx, item.id, ACTION_SNOOZE, 60, T("1 HOUR", "1 SAAT")))
            .build()
        nm.notify(item.id.hashCode(), n)
    }

    const val ACTION_SNOOZE = "com.uygar.essentiallite.SNOOZE"
    const val ACTION_DONE = "com.uygar.essentiallite.REMIND_DONE"
    const val EXTRA_ID = "rid"
    const val EXTRA_MIN = "min"

    private fun action(ctx: Context, id: Long, act: String, minutes: Int, label: String): Notification.Action {
        val pi = PendingIntent.getBroadcast(
            ctx, id.hashCode(),
            Intent(ctx, ReminderReceiver::class.java).setAction(act).setData(Uri.parse("remind:$id/$minutes"))
                .putExtra(EXTRA_ID, id).putExtra(EXTRA_MIN, minutes),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        @Suppress("DEPRECATION")
        return Notification.Action.Builder(0, label, pi).build()
    }

    /** Ertelenmiş zaman: [minutes] dakika sonrası ya da -1 ise yarın 09:00. */
    fun snoozeTime(minutes: Int, now: Long = System.currentTimeMillis()): Long {
        if (minutes >= 0) return now + minutes * 60_000L
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 9)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    /** Yedekten gelen listeyi mevcutla birleştirir. */
    @Synchronized
    fun merge(ctx: Context, text: String): Int {
        val have = load(ctx)
        val extra = decode(text).filter { n -> have.none { it.id == n.id } }
        if (extra.isNotEmpty()) store(ctx, have + extra)
        return extra.size
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getLongExtra(Reminders.EXTRA_ID, 0L)
        val item = Reminders.find(ctx, id) ?: return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        when (intent.action) {
            Reminders.ACTION_DONE -> {
                nm.cancel(id.hashCode())
                if (item.repeat == Reminders.NONE) Reminders.remove(ctx, id)
                else Reminders.save(ctx, item.copy(snooze = 0L))
            }
            Reminders.ACTION_SNOOZE -> {
                nm.cancel(id.hashCode())
                val at = Reminders.snoozeTime(intent.getIntExtra(Reminders.EXTRA_MIN, 10))
                Reminders.save(ctx, item.copy(snooze = at))
                Store.toast(ctx, T("SNOOZED: ${Store.stamp(at)}", "ERTELENDİ: ${Store.stamp(at)}"))
            }
            else -> Reminders.fire(ctx, id)
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            try {
                Reminders.rescheduleAll(ctx.applicationContext)
                if (Prefs.get(ctx, "batt_on", false)) BatteryWatch.schedule(ctx.applicationContext)
                AlarmStore.schedule(ctx.applicationContext)
                ToolWidgets.refreshAll(ctx.applicationContext)
                WidgetTick.schedule(ctx.applicationContext)
            } finally { pending.finish() }
        }.start()
    }
}
