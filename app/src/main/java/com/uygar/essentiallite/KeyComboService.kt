package com.uygar.essentiallite

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

/**
 * Ses açma + ses kısma birlikte basılınca hangi uygulamada olursanız olun hızlı erişim paneli açılır.
 * Panel içinde EKRAN (yakalama), NOT (yazma) ve SES (kayıt) modları var. Tasarım: 10, 11, 12.
 *
 * Panel ve perde pencereleri bir kez oluşturulur ve görünürlük değiştirilerek kullanılır; her açılış
 * ve kapanışta pencere eklenip kaldırılmaz. Böylece sistemin pencere animasyonuyla çakışma olmaz.
 */
class KeyComboService : AccessibilityService() {

    private var volUp = false
    private var volDown = false
    private var fired = false

    // Kalıcı pencereler (bir kez eklenir)
    private var stageContainer: FrameLayout? = null
    private var stageScrim: View? = null
    private var panelFocusable = false

    // Panel şu an gösteriliyorsa dolu
    private var panel: FrameLayout? = null
    private var scrim: View? = null

    // Ekran yakalama sonrası geçici pencereler
    private var thumbWin: View? = null
    private var cardWin: View? = null
    private var shotFile: File? = null

    // Panel içi ses kaydı
    private var rec: MediaRecorder? = null
    private var recFile: File? = null
    private var recStart = 0L
    private var recTick = 0
    private var voiceLabel: TextView? = null
    private var voiceTime: TextView? = null
    private var voiceField: DotField? = null
    private var voiceBtn: TextView? = null

    private val main = Handler(Looper.getMainLooper())

    private val density get() = resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()
    private fun wm() = getSystemService(WINDOW_SERVICE) as WindowManager
    private fun dur(ms: Long) = Ui.motion(this, ms)

    private fun ov(w: Int, h: Int, grav: Int, flags: Int) =
        WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT)
            .apply {
                gravity = grav
                windowAnimations = R.style.NoWindowAnim
            }

    private fun safeRemove(v: View) {
        runCatching { wm().removeView(v) }
    }

    /**
     * Pencereyi doğrudan kaldırmak son karede içeriğin bir an yanlış (beyaz) çizilmesine yol açıyor.
     * Bu yüzden önce görünmez yapılır, birkaç kare sonra kaldırılır.
     */
    private fun retire(v: View) {
        v.visibility = View.INVISIBLE
        main.postDelayed({ safeRemove(v) }, 100)
    }

    companion object {
        /** Çalışan servis; asistan oturumu (güç tuşu uzun basış) paneli buradan açar. */
        @Volatile var instance: KeyComboService? = null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    /** Asistan açıldığında ekranı yakalar ve kartı (OCR yazısıyla) gösterir. */
    fun showAssistCapture() {
        main.post { captureFlow() }
    }

    /** Paneli (açık değilse) açar. Başka bir yerden, ör. asistan olarak çağrılır. */
    fun showPanel() {
        main.post { if (panel == null) togglePanel() }
    }

    /**
     * Screen capture without Shizuku. Blocks until the system answers, so call it from a background thread.
     * Windows that block screenshots (banking apps and the like) come out black.
     */
    @androidx.annotation.RequiresApi(30)
    fun screenshot(): Bitmap? {
        Thread.sleep(120) // a panel that was just removed must not be in the picture
        val done = java.util.concurrent.CountDownLatch(1)
        var out: Bitmap? = null
        val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            takeScreenshot(android.view.Display.DEFAULT_DISPLAY, worker, object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    val buffer = result.hardwareBuffer
                    out = runCatching {
                        Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                    }.getOrNull()
                    buffer.close()
                    done.countDown()
                }

                override fun onFailure(errorCode: Int) {
                    AppLog.e(this@KeyComboService, "SCREEN: accessibility screenshot failed, code=$errorCode")
                    done.countDown()
                }
            })
            done.await(3, java.util.concurrent.TimeUnit.SECONDS)
        } catch (e: Throwable) {
            AppLog.e(this, "SCREEN: accessibility screenshot error ${e.javaClass.simpleName}")
        } finally {
            worker.shutdown()
        }
        return out
    }

    // ---------- PC'den uzaktan kontrol (PC bağlantısı) ----------

    /** Ekranda (x1,y1)'den (x2,y2)'ye [ms] sürede bir dokunuş çizer; aynı nokta ise dokunma / uzun basma olur. */
    fun remoteStroke(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long) {
        val path = android.graphics.Path().apply { moveTo(x1, y1); if (x1 != x2 || y1 != y2) lineTo(x2, y2) }
        val g = android.accessibilityservice.GestureDescription.Builder()
            .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, ms)).build()
        dispatchGesture(g, null, null)
    }

    fun remoteKey(k: String) {
        when (k) {
            "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            "power" -> performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            "volup" -> (getSystemService(AUDIO_SERVICE) as android.media.AudioManager).adjustSuggestedStreamVolume(android.media.AudioManager.ADJUST_RAISE, android.media.AudioManager.USE_DEFAULT_STREAM_TYPE, android.media.AudioManager.FLAG_SHOW_UI)
            "voldown" -> (getSystemService(AUDIO_SERVICE) as android.media.AudioManager).adjustSuggestedStreamVolume(android.media.AudioManager.ADJUST_LOWER, android.media.AudioManager.USE_DEFAULT_STREAM_TYPE, android.media.AudioManager.FLAG_SHOW_UI)
            "del" -> editFocused { it.dropLast(1) }
            "enter" -> rootInActiveWindow?.findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT)
                ?.performAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
    }

    fun remoteText(s: String) = editFocused { it + s }

    private fun editFocused(change: (String) -> String) {
        val node = rootInActiveWindow?.findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT) ?: return
        val cur = if (node.isShowingHintText) "" else node.text?.toString().orEmpty()
        val b = android.os.Bundle()
        b.putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, change(cur))
        node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, b)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        stageContainer?.let { safeRemove(it) }
        stageScrim?.let { safeRemove(it) }
        pick?.let { safeRemove(it) }
        pick = null
        thumbWin?.let { safeRemove(it) }
        cardWin?.let { safeRemove(it) }
        stageContainer = null
        stageScrim = null
        super.onDestroy()
    }

    // ---------- Tuş algılama ----------

    /** Tek basışta karar bekleyen ses tuşları (birlikte basış değilse sonradan yeniden gönderilir). */
    private val pendingKeys = mutableSetOf<Int>()
    /** Kendi yeniden gönderdiğimiz tuşları tekrar yakalamamak için pencere. */
    private var replayUntil = 0L

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        val down = event.action == KeyEvent.ACTION_DOWN
        val up = event.action == KeyEvent.ACTION_UP
        if (down && event.repeatCount == 0) {
            if (code == KeyEvent.KEYCODE_VOLUME_UP) volUp = true else volDown = true
        }
        if (up) {
            if (code == KeyEvent.KEYCODE_VOLUME_UP) volUp = false else volDown = false
        }
        if (!(volUp && volDown)) fired = false

        if (System.currentTimeMillis() < replayUntil) return false

        if (volUp && volDown && !fired) {
            fired = true
            pendingKeys.clear()
            if (Prefs.hold(this)) {
                // 1 sn basılı tut modu: süre dolunca hâlâ basılıysa aç.
                main.postDelayed({ if (volUp && volDown) togglePanel() }, 1000)
            } else {
                main.post { togglePanel() }
            }
            return true
        }

        // Shizuku yoksa ses tuşlarına dokunmadan normal davran.
        if (!Shot.shizuku()) return false

        if (down && event.repeatCount == 0) {
            // Birlikte basış olabilir diye kısa süre beklenir; tek basışsa sonra yeniden gönderilir.
            pendingKeys.add(code)
            main.postDelayed({ commitSingle(code) }, 180)
            return true
        }
        if (down) return pendingKeys.contains(code)
        if (up && pendingKeys.remove(code)) {
            replaySingle(code)
            return true
        }
        return false
    }

    private fun commitSingle(code: Int) {
        if (pendingKeys.remove(code)) replaySingle(code)
    }

    /** Tek basışı sistemin ses çubuğunu da içeren normal biçimde yeniden gönderir. */
    private fun replaySingle(code: Int) {
        replayUntil = System.currentTimeMillis() + 400
        Thread { Shell.run("input", "keyevent", code.toString()) }.start()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    // ---------- Panel aç / kapa ----------

    private fun togglePanel() {
        Ui.apply(this)
        if (panel != null) {
            hidePanel()
            return
        }
        if (!android.provider.Settings.canDrawOverlays(this)) {
            Store.toast(this, T("DISPLAY-OVER-APPS PERMISSION NEEDED", "DİĞER UYGULAMALARIN ÜSTÜNDE GÖSTERME İZNİ GEREKLİ"))
            return
        }
        try {
            vibrate()
            if (Shot.ready()) {
                // Panel görüntüye girmesin diye ekran önce yakalanır (yaklaşık 0,2 sn), sonra panel açılır; yazı arkada okunur.
                Thread {
                    val bmp = try { Shot.grab() } catch (e: Throwable) { null }
                    main.post {
                        if (panel == null) {
                            try { openPanel() } catch (e: Throwable) {
                                Store.toast(this, T("PANEL ERROR: ${e.javaClass.simpleName}", "PANEL HATASI: ${e.javaClass.simpleName}"))
                            }
                            if (bmp != null) readPanelText(bmp)
                        }
                    }
                }.start()
            } else openPanel()
        } catch (e: Throwable) {
            android.util.Log.e("KeyCombo", "panel error", e)
            Store.toast(this, T("PANEL ERROR: ${e.javaClass.simpleName}", "PANEL HATASI: ${e.javaClass.simpleName}"))
        }
    }

    /** Titreşim ayarı açıksa panel açılırken kısa bir titreşim. */
    private fun vibrate() {
        if (!Prefs.haptic(this)) return
        runCatching {
            val v = getSystemService(VIBRATOR_SERVICE) as android.os.Vibrator
            v.vibrate(android.os.VibrationEffect.createOneShot(25, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    /** Panel ve perde pencerelerini ilk kullanımda bir kez ekler; sonra yalnızca görünürlükleri değişir. */
    private fun ensureStage() {
        if (stageContainer != null) return
        val s = View(this).apply {
            setBackgroundColor(0xFF000000.toInt())
            alpha = 0f
            visibility = View.GONE
        }
        // Panel dışındaki boş yere dokunmak paneli kapatır (panelin kendisi bu perdenin üstündeki ayrı pencere).
        s.setOnClickListener { hidePanel() }
        wm().addView(s, ov(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            Gravity.TOP, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE))
        // Yazı seçici: perde ile panel arasında durur; satırlar ekrandaki yerlerinde seçilebilir.
        val pk = OcrPick(this).apply {
            visibility = View.GONE
            onEmpty = { hidePanel() }
            onSelection = { _, count -> updateSelectionPill(count) }
            onCopy = { text ->
                if (text.isNotEmpty()) {
                    (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                        .setPrimaryClip(android.content.ClipData.newPlainText("EL", text))
                    Store.toast(this@KeyComboService, T("COPIED", "KOPYALANDI"))
                    pick?.clearSelection()
                }
            }
            onQr = { raw -> updateQrPill(raw) }
            onQrOpen = { raw -> hidePanel(); openQr(raw) }
            onQrCopy = { raw ->
                (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                    .setPrimaryClip(android.content.ClipData.newPlainText("EL", raw))
                Store.toast(this@KeyComboService, T("COPIED", "KOPYALANDI"))
            }
        }
        wm().addView(pk, ov(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            Gravity.TOP or Gravity.START, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS))
        pick = pk
        val c = FrameLayout(this).apply {
            setPadding(0, 0, 0, dp(20))
            visibility = View.GONE
        }
        wm().addView(c, panelParams(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE))
        stageScrim = s
        stageContainer = c
        panelFocusable = false
    }

    private fun panelWidth() = minOf(resources.displayMetrics.widthPixels - dp(56), dp(340))

    private fun panelParams(flags: Int) = ov(panelWidth(),
        WindowManager.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, flags)

    /** Açılış: perde solarak koyulaşır; panel 56 dp yukarıdan, %94 ölçekten %100'e 340 ms'de gelir. */
    private fun openPanel() {
        ensureStage()
        val c = stageContainer ?: return
        val s = stageScrim ?: return
        c.animate().cancel()
        s.animate().cancel()
        c.removeAllViews()
        c.addView(buildMenu(), FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        c.translationY = dp(56).toFloat()
        c.scaleX = 0.94f
        c.scaleY = 0.94f
        c.alpha = 0f
        s.alpha = 0f
        c.visibility = View.VISIBLE
        s.visibility = View.VISIBLE
        c.animate().translationY(0f).scaleX(1f).scaleY(1f).alpha(1f)
            .setDuration(dur(340)).setInterpolator(DecelerateInterpolator()).start()
        s.animate().alpha(0.5f).setDuration(dur(260)).start()
        panel = c
        scrim = s
    }

    /** Kapanış: 40 dp aşağı kayar, 240 ms'de söner; bitince pencere gizlenir (kaldırılmaz). */
    private fun hidePanel() {
        if (rec != null) stopVoice(keepPanel = false)
        val c = panel ?: return
        pick?.let { it.clear(); it.visibility = View.GONE }
        val s = scrim
        panel = null
        scrim = null
        runCatching { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(c.windowToken, 0) }
        val ms = dur(240)
        c.animate().cancel()
        c.animate().translationY(dp(40).toFloat()).alpha(0f).setDuration(ms)
            .withEndAction { finishHide() }.start()
        s?.animate()?.cancel()
        s?.animate()?.alpha(0f)?.setDuration(ms)?.start()
    }

    /** Pencereler görünmez olur; klavye için odak almış olabilirse ayar eski haline döner. */
    private fun finishHide() {
        if (panel != null) return // bu arada yeniden açıldıysa dokunma
        val c = stageContainer ?: return
        c.visibility = View.GONE
        c.removeAllViews()
        stageScrim?.visibility = View.GONE
        resetFocusable()
    }

    private fun resetFocusable() {
        val c = stageContainer ?: return
        if (panelFocusable) {
            panelFocusable = false
            runCatching {
                wm().updateViewLayout(c, panelParams(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE))
            }
        }
    }

    /** Ekran yakalama başlarken panel anında kaybolur (animasyonsuz). */
    private fun removePanelNow() {
        pick?.let { it.clear(); it.visibility = View.GONE }
        stageContainer?.let {
            it.animate().cancel()
            it.visibility = View.GONE
            it.removeAllViews()
        }
        stageScrim?.let {
            it.animate().cancel()
            it.visibility = View.GONE
        }
        panel = null
        scrim = null
        resetFocusable()
    }

    // ---------- Panel içerikleri ----------

    private fun header(title: String, onClose: () -> Unit): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(if (title.isEmpty()) Ui.brand(this@KeyComboService) else Ui.kindLabel(this@KeyComboService, title),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(iconButton(LineIcon.Kind.CLOSE, T("Close", "Kapat"), onClose))
    }

    private fun iconButton(kind: LineIcon.Kind, label: String, onClick: () -> Unit) = FrameLayout(this).apply {
        contentDescription = label
        addView(LineIcon(this@KeyComboService, kind, Ui.GREY, 18),
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(40))
        Ui.pressAnim(this)
        setOnClickListener { onClick() }
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Ui.rounded(this@KeyComboService, Ui.BG, 24f, Ui.BORDER2)
        setPadding(dp(14), dp(4), dp(10), dp(14))
    }

    private fun smallTile(label: String, icon: LineIcon.Kind, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = Ui.rounded(this@KeyComboService, Ui.SURFACE2, 16f)
        addView(LineIcon(this@KeyComboService, icon))
        addView(Ui.text(this@KeyComboService, label, 9f, Ui.WHITE).apply {
            letterSpacing = 0.1f
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, 0)
        })
        layoutParams = LinearLayout.LayoutParams(0, dp(58), 1f).apply { setMargins(dp(3), 0, dp(3), 0) }
        Ui.pressAnim(this)
        setOnClickListener { onClick() }
    }

    /** A scroll view that grows with its content up to [maxHeight] pixels. */
    private fun cappedScroll(content: View, maxHeight: Int) = object : ScrollView(this) {
        override fun onMeasure(widthSpec: Int, heightSpec: Int) =
            super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST))
    }.apply { addView(content) }

    /** Pinned entries (or the latest notes when nothing is pinned), readable without opening the app. */
    private fun buildNotes(): View? {
        fun small(t: String) = Ui.text(this, t, 9f, Ui.GREY).apply {
            letterSpacing = 0.14f
            setPadding(dp(3), dp(12), 0, dp(4))
        }
        // With the app lock on, notes stay behind it.
        if (AppLock.enabled(this)) return small(T("NOTES ARE HIDDEN WHILE APP LOCK IS ON", "UYGULAMA KİLİDİ AÇIKKEN NOTLAR GİZLİ"))
        val all = runCatching { Store.all(this) }.getOrDefault(emptyList())
        val pinned = all.filter { it.pinned && (it.text.isNotBlank() || it.title.isNotBlank()) }
        val list = pinned.ifEmpty { all.filter { it.kind == "NOTE" && it.text.isNotBlank() }.take(2) }
        if (list.isEmpty()) return null
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        list.forEach { e ->
            rows.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = Ui.rounded(this@KeyComboService, Ui.SURFACE, 14f)
                setPadding(dp(12), 0, dp(6), 0)
                addView(Ui.text(this@KeyComboService, e.title.ifBlank { e.preview }, 12f, Ui.WHITE).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(LineIcon(this@KeyComboService, LineIcon.Kind.ARROW, Ui.GREY, 16))
                Ui.pressAnim(this)
                setOnClickListener { showReader(e) }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42)).apply {
                setMargins(dp(3), 0, dp(3), dp(5))
            })
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(small(if (pinned.isEmpty()) T("RECENT NOTES", "SON NOTLAR") else T("PINNED", "SABİTLENENLER")))
            addView(cappedScroll(rows, dp(141)))
        }
    }

    /** Full text of one note, inside the pop-up. */
    private fun showReader(e: Entry) {
        if (panel == null) return
        val body = listOf(e.title, e.text).filter { it.isNotBlank() }.joinToString("\n\n")
        var pinned = e.pinned
        val view = card()
        view.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(iconButton(LineIcon.Kind.BACK, T("Back", "Geri")) { replacePanelContent(buildMenu(), focusable = false) })
            addView(Ui.text(this@KeyComboService, e.kind + " · " + Store.stamp(e.time), 10f, Ui.GREY).apply { letterSpacing = 0.12f },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(iconButton(LineIcon.Kind.CLOSE, T("Close", "Kapat")) { hidePanel() })
        })
        val text = Ui.text(this, body, 13f, Ui.WHITE).apply {
            setLineSpacing(0f, 1.3f)
            setPadding(dp(4), dp(4), dp(8), dp(8))
        }
        view.addView(cappedScroll(text, minOf(dp(320), resources.displayMetrics.heightPixels / 2)))
        fun chip(label: String, onClick: (TextView) -> Unit) = Ui.text(this, label, 11f, Ui.WHITE, bold = true).apply {
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
            background = Ui.rounded(this@KeyComboService, Color.TRANSPARENT, 20f, Ui.LINE)
            Ui.pressAnim(this)
            setOnClickListener { onClick(this) }
        }
        view.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), dp(4), 0)
            addView(chip(T("COPY", "KOPYALA")) {
                (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                    .setPrimaryClip(android.content.ClipData.newPlainText("EL", body))
                Store.toast(this@KeyComboService, T("COPIED", "KOPYALANDI"))
            }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(0, 0, dp(6), 0) })
            addView(chip(if (pinned) T("UNPIN", "KALDIR") else T("PIN", "SABİTLE")) { v ->
                pinned = !pinned
                Info.update(e.file) { it.copy(pinned = pinned) }
                v.text = if (pinned) T("UNPIN", "KALDIR") else T("PIN", "SABİTLE")
            }, LinearLayout.LayoutParams(0, dp(40), 1f))
        })
        replacePanelContent(view, focusable = false)
    }

    /** Menü (tasarım 10): EKRAN / NOT / SES karoları. */
    private fun buildMenu(): View {
        val ctx = this
        val tiles = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, 0)
            addView(smallTile(T("SCREEN", "EKRAN"), LineIcon.Kind.SHOT) { captureFlow() })
            addView(smallTile(T("NOTE", "NOT"), LineIcon.Kind.NOTE) { showNoteMode() })
            addView(smallTile(T("VOICE", "SES"), LineIcon.Kind.VOICE) { showVoiceMode() })
            addView(smallTile("GEMINI", LineIcon.Kind.AI) { askGemini() })
        }
        return card().apply {
            addView(header("", onClose = { hidePanel() }))
            // Ekrandaki yazılar panelde listelenmez; ekranda dokunularak seçilir. Burada yalnızca ipucu ve KOPYALA düğmesi var.
            addView(Ui.text(ctx, "", 11f, Ui.GREY, bold = true).apply {
                letterSpacing = 0.12f
                setPadding(dp(4), dp(10), dp(4), dp(6))
                visibility = View.GONE
                isClickable = true
                setOnClickListener {
                    val p = pick ?: return@setOnClickListener
                    val t = p.selectedQr ?: p.selectedText()
                    if (t.isNotEmpty()) {
                        (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                            .setPrimaryClip(android.content.ClipData.newPlainText("EL", t))
                        Store.toast(ctx, T("COPIED", "KOPYALANDI"))
                        p.clearSelection()
                    }
                }
                panelOcr = this
            })
            addView(tiles)
            buildNotes()?.let { addView(it) }
        }
    }

    private val AI_STAR = listOf("0001000", "0001000", "0011100", "1111111", "0011100", "0001000", "0001000")

    private var aiWin: View? = null
    private var aiAnim: android.animation.ValueAnimator? = null
    private var aiCancelled = false

    /**
     * AI (tasarım 13): panel kapanır, ekran görüntüsü alınır (panel görüntüye girmesin), "GEMINI AÇILIYOR"
     * kartı oynarken görüntü paylaşım dosyasına yazılır ve Gemini uygulaması görüntü ekli açılır.
     */
    private fun askGemini() {
        aiCancelled = false
        removePanelNow()
        Thread {
            val bmp = try { Shot.grab() } catch (e: Throwable) { null }
            main.post { showAiCard() }
            val t0 = System.currentTimeMillis()
            var uri: android.net.Uri? = null
            if (bmp != null) {
                try {
                    val dir = File(cacheDir, "ai").apply { mkdirs() }
                    val f = File(dir, "ekran.png")
                    f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    bmp.recycle()
                    uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.files", f)
                } catch (e: Throwable) {
                }
            }
            val wait = dur(1000) - (System.currentTimeMillis() - t0)
            if (wait > 0) Thread.sleep(wait)
            main.post {
                hideAiCard()
                when {
                    aiCancelled -> {}
                    uri == null -> Store.toast(this, T("COULDN'T CAPTURE SCREEN", "EKRAN YAKALANAMADI"))
                    else -> launchGemini(uri)
                }
            }
        }.start()
    }

    private fun launchGemini(uri: android.net.Uri) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            grantUriPermission("com.google.android.apps.bard", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent(send).setPackage("com.google.android.apps.bard"))
        } catch (e: Throwable) {
            try {
                startActivity(Intent.createChooser(send, "Gemini").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (t: Throwable) {
                Store.toast(this, T("COULDN'T OPEN GEMINI", "GEMINI AÇILAMADI"))
            }
        }
    }

    private fun showAiCard() {
        hideAiCard(animate = false)
        val star = DotField(this, 7, 7)
        val bar = DotField(this, 24, 1)
        val lit = AI_STAR.flatMap { r -> r.map { it == '1' } }
        val total = dur(1000)
        val anim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = total
            repeatCount = 0
            addUpdateListener {
                val t = (it.animatedFraction * total).toLong()
                val ms = t * 1000f / total // tasarımdaki zaman ölçeğine çevir
                star.colors = IntArray(49) { i ->
                    if (!lit[i]) return@IntArray Ui.OFF
                    val d = Math.hypot((i / 7 - 3).toDouble(), (i % 7 - 3).toDouble())
                    val pop = ((ms - d * 60) / 250.0).toFloat().coerceIn(0f, 1f)
                    val pulse = 0.65f + 0.35f * Math.sin(ms / 120.0 + d).toFloat()
                    val a = (255 * pop * (if (pop >= 1f) pulse else 1f)).toInt().coerceIn(0, 255)
                    (a shl 24) or (Ui.WHITE and 0x00FFFFFF)
                }
                bar.colors = IntArray(24) { i ->
                    val on = ms >= 130 + i * 34
                    if (on) Ui.WHITE else Ui.OFF
                }
                star.invalidate()
                bar.invalidate()
            }
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(this@KeyComboService, Ui.BG, 32f, Ui.BORDER2)
            setPadding(dp(16), dp(6), dp(16), dp(22))
            addView(LinearLayout(this@KeyComboService).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(Ui.kindLabel(this@KeyComboService, "AI"), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(DotIcon(this@KeyComboService, Ui.ICON_CLOSE, Ui.GREY).apply {
                    Ui.pressAnim(this)
                    setOnClickListener { aiCancelled = true; hideAiCard() }
                })
            })
            addView(star, LinearLayout.LayoutParams(dp(98), dp(98)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setMargins(0, dp(14), 0, dp(18))
            })
            addView(Ui.text(this@KeyComboService, T("OPENING GEMINI", "GEMINI AÇILIYOR"), 13f, Ui.WHITE, bold = true).apply {
                letterSpacing = 0.18f
                gravity = Gravity.CENTER
            })
            addView(Ui.text(this@KeyComboService, T("Adding screenshot", "Ekran görüntüsü ekleniyor"), 11f, Ui.GREY).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(8), 0, dp(18))
            })
            addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(7)))
        }
        val holder = FrameLayout(this).apply {
            setPadding(0, 0, 0, dp(20))
            addView(card, FrameLayout.LayoutParams(panelWidth(), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        }
        card.alpha = 0f
        card.translationY = dp(40).toFloat()
        wm().addView(holder, ov(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE))
        card.animate().alpha(1f).translationY(0f).setDuration(dur(300)).start()
        aiWin = holder
        aiAnim = anim
        anim.start()
    }

    private fun hideAiCard(animate: Boolean = true) {
        aiAnim?.cancel()
        aiAnim = null
        val w = aiWin ?: return
        aiWin = null
        if (animate) w.animate().alpha(0f).translationY(dp(24).toFloat()).setDuration(dur(240)).withEndAction { retire(w) }.start()
        else safeRemove(w)
    }

    private fun replacePanelContent(card: View, focusable: Boolean) {
        val container = stageContainer ?: return
        container.removeAllViews()
        container.addView(card, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        if (focusable != panelFocusable) {
            panelFocusable = focusable
            val flags = if (focusable) 0 else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            runCatching {
                wm().updateViewLayout(container, panelParams(flags))
            }
        }
    }

    /** NOT modu (tasarım 12): panelin içinde yazı alanı ve KAYDET. Klavye için pencere odak alır. */
    private fun showNoteMode() {
        if (panel == null) return
        val et = EditText(this).apply {
            hint = T("Write your note...", "Notunu yaz...")
            setHintTextColor(Ui.DIM)
            setTextColor(Ui.WHITE)
            typeface = Typeface.MONOSPACE
            textSize = 14f
            gravity = Gravity.TOP
            background = Ui.rounded(this@KeyComboService, Ui.SURFACE, 20f, Ui.BORDER)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        var pin = false
        val card = card().apply {
            addView(header(T("NOTE", "NOT"), onClose = { hidePanel() }))
            addView(et, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(110)).apply {
                setMargins(0, dp(4), dp(4), dp(10))
            })
            addView(LinearLayout(this@KeyComboService).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(Ui.text(this@KeyComboService, T("○ PIN", "○ SABİTLE"), 11f, Ui.GREY, bold = true).apply {
                    letterSpacing = 0.14f
                    setPadding(dp(6), dp(10), dp(12), dp(10))
                    setOnClickListener {
                        pin = !pin
                        text = if (pin) T("● PIN", "● SABİTLE") else T("○ PIN", "○ SABİTLE")
                        setTextColor(if (pin) Ui.WHITE else Ui.GREY)
                    }
                })
                addView(View(this@KeyComboService), LinearLayout.LayoutParams(0, 1, 1f))
                addView(Ui.pill(this@KeyComboService, T("SAVE", "KAYDET")) { saveNoteText(et.text.toString(), pin) },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        setMargins(0, 0, dp(4), 0)
                    })
            })
        }
        replacePanelContent(card, focusable = true)
        et.requestFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(et, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun saveNoteText(text: String, pin: Boolean = false) {
        if (text.isBlank()) {
            hidePanel()
            return
        }
        val app = applicationContext
        Thread {
            val f = Store.newFile(app, "txt")
            f.writeText(text)
            if (pin) Info.update(f) { it.copy(pinned = true) }
            CaptureWidget.refreshAll(app)
        }.start()
        Store.toast(this, T("NOTE SAVED", "NOT KAYDEDİLDİ"))
        hidePanel()
    }

    /** SES modu (tasarım 11): zaman, seviye alanı ve KAYDET / DURDUR. */
    private fun showVoiceMode() {
        if (panel == null) return
        val label = Ui.text(this, T("READY", "HAZIR"), 11f, Ui.GREY, bold = true).apply { letterSpacing = 0.2f }
        val time = Ui.display(this, "00:00", 64f).apply { gravity = Gravity.CENTER }
        val field = DotField(this, 48, 7).apply { colors = IntArray(48 * 7) { Ui.OFF } }
        val btn = Ui.pill(this, T("● SAVE", "● KAYDET")) { if (rec == null) startVoice() else stopVoice(keepPanel = true) }
        voiceLabel = label
        voiceTime = time
        voiceField = field
        voiceBtn = btn

        val card = card().apply {
            addView(header("", onClose = { if (rec != null) stopVoice(keepPanel = false) else hidePanel() }).apply {
                removeViewAt(0)
                addView(label, 0, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            })
            addView(LinearLayout(this@KeyComboService).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(20), 0, dp(16))
                addView(time)
                addView(field, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56)).apply {
                    setMargins(0, dp(16), 0, 0)
                })
            })
            addView(btn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        replacePanelContent(card, focusable = false)
    }

    private val voiceFrame = object : Runnable {
        override fun run() {
            if (rec == null) return
            recTick++
            paintVoice()
            voiceTime?.text = "%02d:%02d".format(((System.currentTimeMillis() - recStart) / 1000 / 60) % 100,
                ((System.currentTimeMillis() - recStart) / 1000) % 60)
            main.postDelayed(this, 125)
        }
    }

    private fun paintVoice() {
        val field = voiceField ?: return
        val cols = 48
        val rows = 7
        val colors = IntArray(cols * rows) { Ui.OFF }
        for (c in 0 until cols) {
            val t = recTick.toDouble()
            val v = Math.abs(Math.sin(t * 0.37 + c * 0.45) * Math.sin(t * 0.13 + c * 0.9 + 1.2))
            val h = 1 + (v * 6).toInt()
            val half = (h - 1) / 2
            for (r in 0 until rows) {
                if (Math.abs(r - 3) <= half) {
                    colors[r * cols + c] = if (c == cols - 1) Ui.RED else Ui.WHITE
                }
            }
        }
        field.colors = colors
        field.invalidate()
    }

    private fun startVoice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Store.toast(this, T("OPEN THE APP TO GRANT MICROPHONE PERMISSION", "MİKROFON İZNİ İÇİN UYGULAMAYI AÇ"))
            return
        }
        val f = Store.newFile(this, "m4a")
        try {
            rec = MediaRecorder().apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setOutputFile(f.absolutePath)
                prepare()
                start()
            }
        } catch (e: Throwable) {
            rec?.release()
            rec = null
            f.delete()
            Store.toast(this, T("COULDN'T START RECORDING", "KAYIT BAŞLATILAMADI"))
            return
        }
        recFile = f
        recStart = System.currentTimeMillis()
        recTick = 0
        voiceLabel?.text = Ui.withDot(T("RECORDING", "KAYIT YAPILIYOR"), Ui.RED)
        voiceLabel?.setTextColor(Ui.RED)
        voiceBtn?.text = T("■ STOP", "■ DURDUR")
        main.post(voiceFrame)
    }

    /** Kaydı bitirir; ses paneli kapanır ve yerine "SES KAYDEDİLDİ" kartı gelir. */
    private fun stopVoice(keepPanel: Boolean) {
        main.removeCallbacks(voiceFrame)
        val f = recFile
        try {
            rec?.stop()
        } catch (e: RuntimeException) {
            f?.delete()
        }
        rec?.release()
        rec = null
        recFile = null
        voiceField = null
        voiceTime = null
        voiceLabel = null
        voiceBtn = null
        val saved = f != null && f.exists()
        removePanelNow()
        if (saved && f != null) {
            shotFile = f
            showCard(f, T("VOICE MEMO SAVED", "SES KAYDEDİLDİ"))
        } else {
            Store.toast(this, T("RECORDING TOO SHORT", "KAYIT ÇOK KISA"))
        }
    }

    // ---------- Ekran yakalama ----------

    /** Parlama → kısa bekleme → yakalama → küçük resim köşeye iner → "EKRAN KAYDEDİLDİ" kartı. */
    private fun captureFlow() {
        removePanelNow()
        Thread {
            // Hızlı yol: ham görüntü bellekte alınır (~200 ms); parlama ve küçülme hemen başlar.
            // PNG yazma ve kaynak uygulamayı bulma, ekranda animasyon oynarken arka planda yapılır.
            val full = try { Shot.grab() } catch (e: Throwable) { null }
            if (full == null) {
                // Ham biçim desteklenmiyorsa eski (PNG'li) yola dön.
                val file = try { Shot.capture(this, null) } catch (e: Throwable) { null }
                val bmp = file?.let { decodeSample(it, 720) }
                main.post {
                    Ui.flashOverlay(this)
                    if (file != null) showCapture(file, bmp) else Store.toast(this, T("COULDN'T CAPTURE SCREEN", "EKRAN YAKALANAMADI"))
                }
                return@Thread
            }
            val file = Store.newFile(this, "png")
            val w = 720
            val small = Bitmap.createScaledBitmap(full, w, (full.height * w / full.width.toFloat()).toInt(), true)
            main.post {
                Ui.flashOverlay(this)
                showCapture(file, small)
            }
            try { Shot.write(this, full, file, null) } catch (e: Throwable) { Store.toast(this, T("COULDN'T SAVE", "KAYDEDİLEMEDİ")) }
            full.recycle()
            val src = try { Shell.foregroundPackage() } catch (e: Throwable) { null }
            if (src != null) {
                Store.saveMeta(file, src)
                CaptureWidget.refreshAll(this)
            }
            // Okunan metin aramada kullanılır; AI etiket ayarı açıksa başlık/etiket de eklenir.
            Ocr.afterSave(this, file)
        }.start()
    }

    private fun showCapture(file: File, bmp: Bitmap?) {
        dismissCapture()
        shotFile = file
        val dm = resources.displayMetrics
        val sw = dm.widthPixels
        val sh = dm.heightPixels

        val thumb = buildThumb(bmp, file, 1f)
        wm().addView(thumb, ov(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            Gravity.TOP or Gravity.START, THUMB_FLAGS))
        thumbWin = thumb

        // Tasarımdaki hedef: sol alt, 16 dp kenar, 0.2 ölçek (556/914 yükseklikte).
        val targetX = dp(16).toFloat()
        val targetY = sh * (556f / 914f)
        thumb.pivotX = 0f
        thumb.pivotY = 0f
        thumb.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        thumb.animate()
            .scaleX(0.2f).scaleY(0.2f)
            .translationX(targetX).translationY(targetY)
            .setStartDelay(dur(140))
            .setDuration(dur(520))
            .setInterpolator(PathInterpolator(0.3f, 0.8f, 0.2f, 1f))
            .withEndAction { shrinkThumb(thumb, bmp, file, sw, sh, targetX, targetY) }
            .start()

        main.postDelayed({ showCard(file, T("SCREEN SAVED", "EKRAN KAYDEDİLDİ")) }, dur(140) + dur(520) + 60)
    }

    /** Tam ekran küçük resim penceresi: ekran koordinatları (sistem çubuklarına göre kaymaz). */
    private val THUMB_FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

    /**
     * Beyaz çerçeveli küçük resim. [scale] 1 tam ekran halidir; 0.2'de çerçeve, köşe yuvarlaklığı ve
     * boşluk da aynı oranda küçülür; böylece küçülmüş pencere animasyonun son karesiyle birebir aynı görünür.
     */
    private fun buildThumb(bmp: Bitmap?, file: File, scale: Float): FrameLayout = FrameLayout(this).apply {
        // Zemin şeffaf, yalnızca beyaz çerçeve: görüntü çizilmeden önceki ilk karede ekran beyaz kalmasın.
        background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = 40f * scale * density
            setColor(Color.TRANSPARENT)
            setStroke((6 * density * scale).toInt().coerceAtLeast(1), Ui.WHITE)
        }
        val pad = (6 * density * scale).toInt()
        setPadding(pad, pad, pad, pad)
        val img = ImageView(this@KeyComboService).apply {
            setImageBitmap(bmp)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = Ui.rounded(this@KeyComboService, Ui.BG, 34f * scale)
            clipToOutline = true
        }
        addView(img, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setOnClickListener { openEditor(file) }
    }

    /**
     * Küçülme bitince pencere yeniden boyutlandırılmaz (sistem onu kaydırıp şekli bozuyordu).
     * Bunun yerine aynı görünümde küçük bir pencere eklenir, büyük olan bir kare sonra kaldırılır.
     */
    private fun shrinkThumb(big: View, bmp: Bitmap?, file: File, sw: Int, sh: Int, x: Float, y: Float) {
        if (thumbWin !== big) return
        val small = buildThumb(bmp, file, 0.2f)
        val lp = ov((sw * 0.2f).toInt(), (sh * 0.2f).toInt(), Gravity.TOP or Gravity.START,
            THUMB_FLAGS or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
        lp.x = x.toInt()
        lp.y = y.toInt()
        small.setOnTouchListener { _, ev -> if (ev.action == MotionEvent.ACTION_OUTSIDE) { dismissCapture(); true } else false }
        runCatching { wm().addView(small, lp) }
        thumbWin = small
        // Küçük pencere çizilene kadar büyük olan görünür kalır; sonra önce gizlenir, ardından kaldırılır.
        main.postDelayed({ retire(big) }, 80)
    }

    /** Kaydedildi kartı (tasarım 10): başlık, GERİ AL, DÜZENLE (yalnızca ekran görüntüsü) ve TAMAM. */
    private fun showCard(file: File, title: String) {
        if (shotFile != file) return
        val isShot = title.startsWith(T("SCREEN", "EKRAN"))
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(this@KeyComboService, Ui.BG, 24f, Ui.BORDER2)
            setPadding(dp(16), dp(14), dp(8), dp(8))
            addView(Ui.kindLabel(this@KeyComboService, title))
            if (isShot) {
                // Ekrandaki yazı: varsa gösterilir. Yazıya dokunmak kartı kapatmaz; basılı tutmak kopyalar.
                addView(Ui.text(this@KeyComboService, "", 11f, Ui.GREY).apply {
                    letterSpacing = 0.04f
                    setLineSpacing(0f, 1.35f)
                    maxLines = 3
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(0, dp(10), dp(6), dp(4))
                    visibility = View.GONE
                    isClickable = true
                    setOnLongClickListener {
                        (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                            .setPrimaryClip(android.content.ClipData.newPlainText("EL", text))
                        Store.toast(this@KeyComboService, T("TEXT COPIED", "METİN KOPYALANDI"))
                        true
                    }
                    ocrView = this
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
            addView(LinearLayout(this@KeyComboService).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, dp(6), 0, 0)
                addView(action(T("UNDO", "GERİ AL"), Ui.GREY) { undoCapture() })
                if (isShot) {
                    addView(action(T("EDIT", "DÜZENLE"), Ui.WHITE) {
                        openEditor(file)
                        dismissCapture()
                    })
                }
                addView(action(T("OK", "TAMAM"), Ui.WHITE) { dismissCapture() }.apply {
                    // Basılı tutunca ekran görüntüsündeki okunmuş metin panoya kopyalanır.
                    setOnLongClickListener {
                        val text = Info.readOcr(file).trim()
                        if (text.isEmpty()) Store.toast(this@KeyComboService, T("NO TEXT", "METİN YOK"))
                        else {
                            (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                                .setPrimaryClip(android.content.ClipData.newPlainText("EL", text))
                            Store.toast(this@KeyComboService, T("TEXT COPIED", "METİN KOPYALANDI"))
                        }
                        true
                    }
                })
            })
        }
        // Pencere tüm ekranı kaplar: kartın dışındaki boş yere dokunmak kartı kapatır.
        // Kartın kendisi dokunuşu yutar, böylece kart içine basmak kapatmaz.
        val holder = FrameLayout(this).apply {
            setOnClickListener { dismissCapture() }
            addView(card, FrameLayout.LayoutParams(panelWidth(), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                setMargins(0, 0, 0, dp(20))
            })
        }
        card.alpha = 0f
        card.translationY = dp(24).toFloat()
        // Belli süre işlem yapılmazsa kart ve küçük resim kendiliğinden kalkar.
        wm().addView(holder, ov(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            Gravity.TOP or Gravity.START, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE))
        card.animate().alpha(1f).translationY(0f).setDuration(dur(300)).start()
        cardWin = holder
        // OCR ekran görüntüsü kaydedildikten sonra arka planda biter; hazır olunca yazıyı göster (en çok 8 sn bekler).
        ocrView?.let { v ->
            var tries = 0
            val poll = object : Runnable {
                override fun run() {
                    if (cardWin !== holder) return
                    val t = Info.readOcr(file).trim()
                    if (t.isNotEmpty()) { v.text = t; v.visibility = View.VISIBLE; return }
                    if (++tries < 27) main.postDelayed(this, 300)
                }
            }
            main.postDelayed(poll, 300)
        }
        autoDismiss?.let { main.removeCallbacks(it) }
        autoDismiss = Runnable { if (shotFile == file) dismissCapture() }
        main.postDelayed(autoDismiss!!, AUTO_DISMISS_MS)
    }

    private var autoDismiss: Runnable? = null
    private var ocrView: TextView? = null
    private var panelOcr: TextView? = null
    private var pick: OcrPick? = null

    /** Seçim değişince paneldeki düğme: seçim varsa "KOPYALA · n SATIR", yoksa kısa bir ipucu. */
    private fun updateSelectionPill(count: Int) {
        val v = panelOcr ?: return
        if (panel == null) return
        val p = pick
        if (count > 0) {
            v.text = T("● COPY · $count WORDS", "● KOPYALA · $count KELİME")
            v.setTextColor(Ui.WHITE)
            v.visibility = View.VISIBLE
        } else if (p != null && p.lineCount > 0) {
            v.text = if (p.hasQr) T("TAP A WORD OR A QR CODE", "BİR KELİMEYE VEYA QR KODUNA DOKUN") else T("TAP A WORD · DRAG THE ENDS TO EXTEND", "BİR KELİMEYE DOKUN · UÇLARI SÜRÜKLEYEREK GENİŞLET")
            v.setTextColor(Ui.GREY)
            v.visibility = View.VISIBLE
        } else v.visibility = View.GONE
    }

    /** QR seçilince paneldeki satır içeriği gösterir (tek satır); seçim kalkınca kelime ipucuna döner. */
    private fun updateQrPill(raw: String?) {
        val v = panelOcr ?: return
        if (panel == null) return
        if (raw == null) { updateSelectionPill(0); return }
        v.maxLines = 1
        v.ellipsize = android.text.TextUtils.TruncateAt.END
        v.text = "● QR · " + raw.replace("\n", " ").take(60)
        v.setTextColor(Ui.WHITE)
        v.visibility = View.VISIBLE
    }

    private fun openQr(raw: String) {
        val i = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(raw.trim())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(i) }.onFailure { Store.toast(this, T("COULD NOT OPEN", "AÇILAMADI")) }
    }

    /** Panel açıldığı andaki ekran görüntüsündeki yazıyı satır satır, ekrandaki konumlarıyla okur (cihazda, ağ yok). */
    private fun readPanelText(bmp: Bitmap) {
        val dm = resources.displayMetrics
        Thread {
            var qrFound: List<OcrPick.Qr> = emptyList()
            val found: List<OcrPick.Word> = try {
                val big = maxOf(bmp.width, bmp.height)
                val scaled = if (big > 2600) Bitmap.createScaledBitmap(bmp, bmp.width * 2600 / big, bmp.height * 2600 / big, true) else bmp
                val sx = dm.widthPixels / scaled.width.toFloat()
                val sy = dm.heightPixels / scaled.height.toFloat()
                val rec = com.google.mlkit.vision.text.TextRecognition.getClient(com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS)
                try {
                    val res = com.google.android.gms.tasks.Tasks.await(rec.process(com.google.mlkit.vision.common.InputImage.fromBitmap(scaled, 0)), 20, java.util.concurrent.TimeUnit.SECONDS)
                    // Kelime kelime: her kelime kendi kutusuyla, hangi satırda olduğu bilgisiyle.
                    val words = res.textBlocks.flatMap { it.lines }.flatMapIndexed { li, l ->
                        l.elements.mapNotNull { el ->
                            val b = el.boundingBox ?: return@mapNotNull null
                            if (el.text.isBlank()) null
                            else OcrPick.Word(el.text, android.graphics.RectF(b.left * sx, b.top * sy, b.right * sx, b.bottom * sy), li)
                        }
                    }
                    // QR kodlar da aynı görüntüden cihazda okunur (ağ gerekmez).
                    qrFound = try {
                        val opts = com.google.mlkit.vision.barcode.BarcodeScannerOptions.Builder()
                            .setBarcodeFormats(com.google.mlkit.vision.barcode.common.Barcode.FORMAT_QR_CODE).build()
                        val sc = com.google.mlkit.vision.barcode.BarcodeScanning.getClient(opts)
                        try {
                            com.google.android.gms.tasks.Tasks.await(sc.process(com.google.mlkit.vision.common.InputImage.fromBitmap(scaled, 0)), 15, java.util.concurrent.TimeUnit.SECONDS)
                                .mapNotNull { bc ->
                                    val b = bc.boundingBox ?: return@mapNotNull null
                                    val raw = bc.rawValue ?: return@mapNotNull null
                                    OcrPick.Qr(raw, android.graphics.RectF(b.left * sx, b.top * sy, b.right * sx, b.bottom * sy))
                                }
                        } finally { sc.close() }
                    } catch (e: Throwable) { emptyList() }
                    words
                } finally { rec.close(); if (scaled !== bmp) scaled.recycle(); bmp.recycle() }
            } catch (e: Throwable) { emptyList() }
            val qrs = qrFound
            main.post {
                val p = pick
                if (panel != null && p != null && (found.isNotEmpty() || qrs.isNotEmpty())) {
                    p.setWords(found)
                    p.setQrs(qrs)
                    p.visibility = View.VISIBLE
                    updateSelectionPill(0)
                }
            }
        }.start()
    }
    private val AUTO_DISMISS_MS = 6000L

    private fun action(label: String, color: Int, onClick: () -> Unit) =
        Ui.text(this, label, 11f, color, bold = true).apply {
            letterSpacing = 0.14f
            setPadding(dp(14), dp(12), dp(14), dp(12))
            Ui.pressAnim(this)
            setOnClickListener { onClick() }
        }

    private fun undoCapture() {
        val f = shotFile
        dismissCapture()
        if (f != null) {
            Thread {
                Store.delete(f)
                CaptureWidget.refreshAll(applicationContext)
            }.start()
            Store.toast(this, T("UNDONE", "GERİ ALINDI"))
        }
    }

    private fun openEditor(file: File) {
        startActivity(Intent(this, EditorActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("path", file.absolutePath))
    }

    /** Küçük resim ve kart kısa bir solmayla kaldırılır. */
    private fun dismissCapture() {
        autoDismiss?.let { main.removeCallbacks(it) }
        autoDismiss = null
        shotFile = null
        val t = thumbWin
        val c = cardWin
        thumbWin = null
        cardWin = null
        if (t != null) {
            t.animate().cancel()
            t.animate().alpha(0f).setDuration(dur(200)).withEndAction { retire(t) }.start()
        }
        if (c != null) {
            c.animate().cancel()
            c.animate().alpha(0f).setDuration(dur(200)).withEndAction { retire(c) }.start()
        }
    }

    private fun decodeSample(f: File, maxSide: Int): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
        BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (e: Throwable) {
        null
    }
}
