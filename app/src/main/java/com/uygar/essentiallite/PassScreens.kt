package com.uygar.essentiallite

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

private fun typeLabel(type: String) = when (type) {
    "email" -> T("E-MAIL", "E-POSTA")
    "user" -> T("USERNAME", "KULLANICI ADI")
    else -> T("OTHER", "DİĞER")
}

private fun field(a: Activity, hint: String, type: Int) = EditText(a).apply {
    this.hint = hint
    setHintTextColor(Ui.DIM)
    setTextColor(Ui.WHITE)
    textSize = 14f
    setSingleLine(true)
    inputType = type
    importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
    background = Ui.rounded(a, Ui.BG, 22f, Ui.BORDER2)
    setPadding(ToolUi.dp(a, 18), ToolUi.dp(a, 12), ToolUi.dp(a, 18), ToolUi.dp(a, 12))
}

/** Alttan açılan küçük form. [body] doldurulur; KAYDET'e basınca [onOk] true dönerse kapanır. */
private fun form(a: Activity, title: String, body: LinearLayout, onOk: () -> Boolean) {
    val decor = a.window.decorView as ViewGroup
    val d = a.resources.displayMetrics.density
    fun dp(v: Int) = (v * d).toInt()
    val scrim = View(a).apply { setBackgroundColor(0xFF000000.toInt()); alpha = 0.78f }
    lateinit var box: LinearLayout
    fun close() { decor.removeView(box); decor.removeView(scrim) }
    scrim.setOnClickListener { close() }
    box = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        isClickable = true
        background = GradientDrawable().apply {
            setColor(Ui.SURFACE)
            cornerRadii = floatArrayOf(32 * d, 32 * d, 32 * d, 32 * d, 0f, 0f, 0f, 0f)
            setStroke(dp(1), Ui.BORDER2)
        }
        setPadding(dp(20), dp(20), dp(20), dp(32))
        addView(Ui.kindLabel(a, title), LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(0, 0, 0, dp(12)) })
        addView(body, LinearLayout.LayoutParams(MATCH, WRAP))
        addView(Ui.pill(a, T("SAVE", "KAYDET")) { if (onOk()) close() }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(14), 0, 0) })
    }
    decor.addView(scrim, FrameLayout.LayoutParams(MATCH, MATCH))
    decor.addView(box, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
    if (Build.VERSION.SDK_INT >= 35) {
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(box) { v, insets ->
            val bottom = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime() or androidx.core.view.WindowInsetsCompat.Type.navigationBars()).bottom
            (v.layoutParams as FrameLayout.LayoutParams).bottomMargin = bottom
            v.requestLayout()
            insets
        }
        androidx.core.view.ViewCompat.requestApplyInsets(box)
    }
}

/** Üretilen şifreyi kaydetme formu: ad, tür ve giriş bilgisi; hiçbiri zorunlu değil. */
fun askToSavePassword(a: Activity, password: String, onSaved: () -> Unit) {
    var type = "email"
    val name = field(a, T("Where? (optional)", "Nerenin? (isteğe bağlı)"), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
    val login = field(a, "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
    val chips = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
    fun draw() {
        login.hint = typeLabel(type).lowercase().replaceFirstChar { it.uppercase() } + T(" (optional)", " (isteğe bağlı)")
        chips.removeAllViews()
        listOf("email", "user", "other").forEachIndexed { i, t ->
            chips.addView(Ui.text(a, typeLabel(t), 10f, if (t == type) Ui.WHITE else Ui.GREY, bold = true).apply {
                gravity = Gravity.CENTER
                background = Ui.rounded(a, android.graphics.Color.TRANSPARENT, 22f, if (t == type) Ui.WHITE else Ui.LINE)
                setOnClickListener { type = t; draw() }
            }, LinearLayout.LayoutParams(0, ToolUi.dp(a, 44), 1f).apply { setMargins(if (i == 0) 0 else ToolUi.dp(a, 6), 0, 0, 0) })
        }
    }
    draw()
    val body = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        addView(name)
        addView(chips, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, ToolUi.dp(a, 10), 0, ToolUi.dp(a, 10)) })
        addView(login)
    }
    form(a, T("SAVE PASSWORD", "ŞİFREYİ KAYDET"), body) {
        if (!PassStore.add(a, name.text.toString(), type, login.text.toString(), password)) {
            Store.toast(a, T("COULDN'T SAVE", "KAYDEDİLEMEDİ"))
            false
        } else {
            val app = a.applicationContext
            Thread { PassStore.sync(app) }.start()
            Store.toast(a, if (PassStore.hasCopy(a)) T("PASSWORD SAVED", "ŞİFRE KAYDEDİLDİ") else T("SAVED ON THIS PHONE ONLY", "YALNIZCA BU TELEFONA KAYDEDİLDİ"))
            onSaved()
            true
        }
    }
}

/** Kayıtlı şifreler: parmak izi / ekran kilidi ile açılır, ekran görüntüsüne kapalıdır. */
class SavedPasswordsActivity : BaseActivity() {
    companion object { private const val REQ_CREATE = 71; private const val REQ_OPEN = 72 }

    private lateinit var list: LinearLayout
    private var unlocked = false
    private var picking = false
    private var shown = -1L
    private var pendingPw: CharArray? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ToolUi.screen(this, T("SAVED", "KAYITLI"), T("ENCRYPTED", "ŞİFRELİ"), ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(list)
        })
        if (AppLock.available(this)) AppLock.authenticate(this, { unlocked = true; render() }, { finish() })
        else { unlocked = true; render() }
    }

    override fun onStop() {
        super.onStop()
        // Ekrandan çıkınca kilitlenir; dosya seçiciye giderken açık kalır.
        if (unlocked && !picking && !isChangingConfigurations) finish()
    }

    private fun label(text: String, color: Int, size: Float = 11f) = Ui.text(this, text, size, color).apply {
        letterSpacing = 0.06f
        setLineSpacing(0f, 1.3f)
    }

    private fun render() {
        fun dp(v: Int) = ToolUi.dp(this, v)
        list.removeAllViews()
        val copy = when {
            !PassStore.hasCopy(this) -> T("These passwords are only on this phone. If it breaks, they are lost. Put an encrypted copy on Drive.", "Bu şifreler yalnızca bu telefonda. Telefon bozulursa kaybolur. Drive'a şifreli bir kopya koy.")
            PassStore.copyFailed(this) -> T("Couldn't update the copy. Check your connection, or set it up again.", "Kopya güncellenemedi. Bağlantını kontrol et ya da yeniden kur.")
            else -> T("Encrypted copy is up to date", "Şifreli kopya güncel") + " · " + Store.stamp(PassStore.copiedAt(this))
        }
        list.addView(label(copy, if (!PassStore.hasCopy(this) || PassStore.copyFailed(this)) Ui.RED else Ui.GREY))
        list.addView(outlineBtn(this, if (PassStore.hasCopy(this)) T("CHANGE COPY FILE", "KOPYA DOSYASINI DEĞİŞTİR") else T("SET UP ENCRYPTED COPY", "ŞİFRELİ KOPYA KUR"), !PassStore.hasCopy(this), if (PassStore.hasCopy(this)) Ui.LINE else Ui.WHITE, Ui.WHITE) { askSetUp() },
            LinearLayout.LayoutParams(MATCH, dp(52)).apply { setMargins(0, dp(10), 0, 0) })
        list.addView(outlineBtn(this, T("RESTORE FROM A COPY", "KOPYADAN GERİ YÜKLE"), false, Ui.LINE, Ui.GREY) {
            pick(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }, REQ_OPEN)
        }, LinearLayout.LayoutParams(MATCH, dp(52)).apply { setMargins(0, dp(8), 0, dp(18)) })

        val items = PassStore.list(this)
        if (items.isEmpty()) list.addView(label(T("Nothing saved yet. Use SAVE on the password screen.", "Henüz kayıt yok. Şifre ekranındaki KAYDET'i kullan."), Ui.GREY))
        for (p in items) {
            val open = shown == p.id
            list.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = Ui.rounded(this@SavedPasswordsActivity, Ui.SURFACE, 24f, Ui.BORDER)
                setPadding(dp(18), dp(14), dp(18), dp(14))
                addView(label(p.name.ifBlank { p.login.ifBlank { Store.stamp(p.id) } }, Ui.WHITE, 14f))
                if (p.login.isNotBlank()) addView(label(typeLabel(p.type) + " · " + p.login, Ui.GREY).apply { setOnClickListener { copyText(p.login, false) } })
                addView(label(if (open) p.password else "●".repeat(8), Ui.WHITE, 15f).apply { setPadding(0, dp(8), 0, dp(8)) })
                addView(LinearLayout(this@SavedPasswordsActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(outlineBtn(this@SavedPasswordsActivity, T("COPY", "KOPYALA"), true, Ui.WHITE, Ui.WHITE) { copyText(p.password, true) }, LinearLayout.LayoutParams(0, dp(44), 1f))
                    addView(outlineBtn(this@SavedPasswordsActivity, if (open) T("HIDE", "GİZLE") else T("SHOW", "GÖSTER"), false, Ui.LINE, Ui.WHITE) { shown = if (open) -1L else p.id; render() },
                        LinearLayout.LayoutParams(0, dp(44), 1f).apply { setMargins(dp(8), 0, 0, 0) })
                    addView(outlineBtn(this@SavedPasswordsActivity, T("DELETE", "SİL"), false, Ui.LINE, Ui.GREY) { confirmDelete(p) },
                        LinearLayout.LayoutParams(0, dp(44), 1f).apply { setMargins(dp(8), 0, 0, 0) })
                })
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, 0, 0, dp(10)) })
        }
    }

    private fun confirmDelete(p: PassStore.Item) {
        Sheet.show(this, T("DELETE PASSWORD?", "ŞİFRE SİLİNSİN Mİ?"), p.name.ifBlank { p.login }, listOf(
            Sheet.Action(T("DELETE", "SİL"), Ui.RED) {
                PassStore.remove(this, p.id)
                background { PassStore.sync(applicationContext) }
                render()
            },
            Sheet.Action(T("CANCEL", "VAZGEÇ"), Ui.GREY) {}
        ))
    }

    private fun copyText(text: String, secret: Boolean) {
        val clip = ClipData.newPlainText("Dotmatter", text)
        if (secret && Build.VERSION.SDK_INT >= 33) clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
        Store.toast(this, T("COPIED", "KOPYALANDI"))
    }

    private fun askSetUp() {
        val kind = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        val a = field(this, T("Recovery password (8+)", "Kurtarma parolası (en az 8)"), kind)
        val b = field(this, T("Repeat it", "Tekrar yaz"), kind)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(T("You need this password to open the copy on another phone. It can't be recovered if you forget it. Then choose Drive in the next screen.", "Kopyayı başka telefonda açmak için bu parola gerekir. Unutursan kurtarılamaz. Sonraki ekranda Drive'ı seç."), Ui.GREY))
            addView(a, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, ToolUi.dp(context, 12), 0, ToolUi.dp(context, 8)) })
            addView(b)
        }
        form(this, T("ENCRYPTED COPY", "ŞİFRELİ KOPYA"), body) {
            val pw = a.text.toString()
            when {
                pw.length < 8 -> { Store.toast(this, T("AT LEAST 8 CHARACTERS", "EN AZ 8 KARAKTER")); false }
                pw != b.text.toString() -> { Store.toast(this, T("PASSWORDS DON'T MATCH", "PAROLALAR AYNI DEĞİL")); false }
                else -> {
                    pendingPw = pw.toCharArray()
                    pick(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE); type = "application/octet-stream"
                        putExtra(Intent.EXTRA_TITLE, "dotmatter-passwords.dmp")
                    }, REQ_CREATE)
                    true
                }
            }
        }
    }

    private fun pick(i: Intent, req: Int) {
        picking = true
        AppLock.holdForExternal()
        startActivityForResult(i, req)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(req, res, data)
        picking = false
        val uri = data?.data
        if (res != RESULT_OK || uri == null) { pendingPw = null; return }
        keep(uri)
        if (req == REQ_CREATE) {
            val pw = pendingPw ?: return
            pendingPw = null
            background {
                val ok = PassStore.setUp(applicationContext, uri, pw)
                pw.fill('\u0000')
                Store.toast(applicationContext, if (ok) T("ENCRYPTED COPY SAVED", "ŞİFRELİ KOPYA KAYDEDİLDİ") else T("COULDN'T WRITE THE COPY", "KOPYA YAZILAMADI"))
            }
        } else {
            val input = field(this, T("Recovery password", "Kurtarma parolası"), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
            form(this, T("OPEN THE COPY", "KOPYAYI AÇ"), LinearLayout(this).apply { addView(input, LinearLayout.LayoutParams(MATCH, WRAP)) }) {
                val pw = input.text.toString().toCharArray()
                background {
                    val msg = try {
                        val n = PassStore.restore(applicationContext, uri, pw)
                        T("$n PASSWORDS RESTORED", "$n ŞİFRE GERİ YÜKLENDİ")
                    } catch (e: PassStore.BadPassword) {
                        T("WRONG PASSWORD", "YANLIŞ PAROLA")
                    } catch (e: Exception) {
                        AppLog.e(applicationContext, "passwords", e)
                        T("COULDN'T OPEN THE FILE", "DOSYA AÇILAMADI")
                    }
                    pw.fill('\u0000')
                    Store.toast(applicationContext, msg)
                }
                true
            }
        }
    }

    /** Dosyaya sonraki açılışlarda da yazabilmek için izni kalıcı yapar. */
    private fun keep(uri: Uri) {
        runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
    }

    private fun background(work: () -> Unit) {
        Thread { work(); runOnUiThread { if (!isFinishing) render() } }.start()
    }
}
