package com.uygar.essentiallite

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * Ayarlar, gruplar halinde: GEMİNİ · ÖZELLİKLER · ARŞİV · TEMA · VERİ. Her grupta bir tane düğme/anahtar; aynı işi
 * yapan birden çok düğme yok.
 */
class SettingsActivity : BaseActivity() {

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun matchWrap(top: Int = 0) =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            setMargins(0, dp(top), 0, 0)
        }

    private fun section(title: String, top: Int = 32) = Ui.kindLabel(this, title).apply {
        layoutParams = matchWrap(top)
    }

    private fun divider() = View(this).apply { setBackgroundColor(Ui.BORDER) }

    /** Başlık, kısa açıklama ve sürgü. Satıra dokununca değişir. */
    private fun toggleRow(title: String, sub: String, on: Boolean, onToggle: () -> Unit): View {
        val sw = FrameLayout(this).apply {
            background = Ui.rounded(this@SettingsActivity, Color.TRANSPARENT, 16f, if (on) Ui.RED else Ui.LINE)
            addView(View(this@SettingsActivity).apply {
                background = Ui.rounded(this@SettingsActivity, if (on) Ui.RED else Ui.GREY, 10f)
            }, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER_VERTICAL or Gravity.START).apply {
                setMargins(if (on) dp(30) else dp(5), 0, 0, 0)
            })
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64)
            setPadding(0, dp(10), 0, dp(10))
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.text(this@SettingsActivity, title, 12f, Ui.WHITE, bold = true).apply { letterSpacing = 0.14f })
                addView(Ui.text(this@SettingsActivity, sub, 11f, Ui.GREY).apply { setPadding(0, dp(4), 0, 0) })
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(0, 0, dp(16), 0) })
            addView(sw, LinearLayout.LayoutParams(dp(56), dp(32)))
            Ui.pressAnim(this)
            setOnClickListener { onToggle() }
        }
    }

    private fun link(label: String, color: Int = Ui.WHITE, onClick: () -> Unit) = Ui.pill(this, label) { onClick() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val hasKey = Settings.apiKey(this) != null

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(Ui.text(this@SettingsActivity, "‹", 18f).apply {
                contentDescription = T("Back", "Geri")
                setPadding(0, 0, dp(14), 0)
                setOnClickListener { finish() }
            })
            addView(Ui.kindLabel(this@SettingsActivity, T("SETTINGS", "AYARLAR")),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }

        // GEMİNİ: tek alan, tek kaydet, anahtar varsa silme bağlantısı
        val keyStatus = Ui.text(this, if (hasKey) T("KEY STORED", "ANAHTAR KAYITLI") else T("NO KEY", "ANAHTAR YOK"), 10f, Ui.GREY)
            .apply { letterSpacing = 0.14f }
        val field = EditText(this).apply {
            hint = "AIza..."
            setHintTextColor(Ui.DIM)
            setTextColor(Ui.WHITE)
            typeface = Typeface.MONOSPACE
            textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            background = Ui.rounded(this@SettingsActivity, Ui.SURFACE, 22f, Ui.BORDER)
            setPadding(dp(18), dp(12), dp(18), dp(12))
        }
        val save = Ui.pill(this, T("SAVE", "KAYDET")) {
            val typed = field.text.toString()
            if (typed.isBlank()) { Store.toast(this, T("ENTER KEY", "ANAHTARI GİR")); return@pill }
            val ok = Settings.saveApiKey(this, typed)
            field.text.clear()
            Store.toast(this, if (ok) T("KEY SAVED", "ANAHTAR KAYDEDİLDİ") else T("COULDN'T SAVE", "KAYDEDİLEMEDİ"))
            recreate()
        }
        val removeKey = Ui.text(this, T("DELETE KEY", "ANAHTARI SİL"), 10f, Ui.RED).apply {
            letterSpacing = 0.14f
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
            setOnClickListener {
                Sheet.show(this@SettingsActivity, T("DELETE KEY?", "ANAHTAR SİLİNSİN Mİ?"), null, listOf(
                    Sheet.Action(T("DELETE", "SİL"), Ui.RED) {
                        Settings.saveApiKey(this@SettingsActivity, "")
                        Store.toast(this@SettingsActivity, T("KEY DELETED", "ANAHTAR SİLİNDİ"))
                        recreate()
                    },
                    Sheet.Action(T("CANCEL", "İPTAL"), Ui.GREY) {}
                ))
            }
        }

        // ÖZELLİKLER
        val aiOn = Prefs.get(this, "ai_tag", false)
        val aiRow = toggleRow(T("AI TAGS", "AI ETİKETLERİ"), T("Title and tags for screenshots", "Ekran görüntülerine başlık ve etiket"), aiOn) {
            when {
                aiOn -> { Prefs.set(this, "ai_tag", false); recreate() }
                !hasKey -> Store.toast(this, T("ENTER KEY FIRST", "ÖNCE ANAHTARI GİR"))
                else -> Sheet.show(this, T("AI TAGS", "AI ETİKETLERİ"), T("Text read from the screenshot is sent to Gemini. At most ${Summarizer.DAILY_LIMIT} requests a day.", "Ekran görüntüsünden okunan yazı Gemini'ye gönderilir. Günde en fazla ${Summarizer.DAILY_LIMIT} istek."), listOf(
                    Sheet.Action(T("TURN ON", "AÇ"), Ui.WHITE) { Prefs.set(this, "ai_tag", true); recreate() },
                    Sheet.Action(T("CANCEL", "İPTAL"), Ui.GREY) {}
                ))
            }
        }
        val backupRow = Ui.text(this, T("BACKUP AND RESTORE →", "YEDEK VE GERİ YÜKLEME →"), 11f, Ui.WHITE, bold = true).apply {
            letterSpacing = 0.14f
            setPadding(0, dp(18), 0, dp(18))
            Ui.pressAnim(this)
            setOnClickListener { startActivity(Intent(this@SettingsActivity, BackupActivity::class.java)) }
        }
        val lockOn = Prefs.get(this, "applock", false)
        val lockRow = toggleRow(T("APP LOCK", "UYGULAMA KİLİDİ"), T("Fingerprint on launch", "Açılışta parmak izi"), lockOn) {
            if (lockOn) {
                Prefs.set(this, "applock", false)
                recreate()
            } else if (!AppLock.available(this)) {
                Store.toast(this, T("SET UP A FINGERPRINT FIRST", "ÖNCE PARMAK İZİ KUR"))
            } else {
                AppLock.authenticate(this,
                    onOk = { Prefs.set(this, "applock", true); recreate() },
                    onFail = {},
                    onUnavailable = { Store.toast(this, T("COULDN'T OPEN VERIFICATION", "DOĞRULAMA AÇILAMADI")) })
            }
        }
        val calmOn = Prefs.get(this, "calm", false)
        val calmRow = toggleRow(T("REDUCE MOTION", "HAREKETİ AZALT"), T("Reduces animations", "Animasyonları azaltır"), calmOn) {
            Prefs.set(this, "calm", !calmOn); recreate()
        }
        val hapticOn = Prefs.get(this, "haptic", true)
        val hapticRow = toggleRow(T("VIBRATION", "TİTREŞİM"), T("Short vibration on long press", "Uzun basınca kısa titreşim"), hapticOn) {
            Prefs.set(this, "haptic", !hapticOn); recreate()
        }
        val popOn = Prefs.get(this, "pop", true)
        val popRow = toggleRow(T("STARTUP SOUND", "AÇILIŞ SESİ"), T("Short pop on long press", "Uzun basınca kısa ses"), popOn) {
            Prefs.set(this, "pop", !popOn); recreate()
        }
        val holdOn = Prefs.hold(this)
        val triggerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            listOf(T("INSTANT", "ANINDA") to false, T("HOLD 1 SEC", "1 SN BASILI TUT") to true).forEachIndexed { i, (label, value) ->
                val selected = holdOn == value
                addView(Ui.text(this@SettingsActivity, label, 11f, if (selected) Ui.WHITE else Ui.GREY).apply {
                    letterSpacing = 0.1f
                    gravity = Gravity.CENTER
                    background = Ui.rounded(this@SettingsActivity, Color.TRANSPARENT, 24f, if (selected) Ui.WHITE else Ui.BORDER)
                    Ui.pressAnim(this)
                    setOnClickListener { Prefs.set(this@SettingsActivity, "hold", value); recreate() }
                }, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    setMargins(if (i == 0) 0 else dp(4), 0, if (i == 0) dp(4) else 0, 0)
                })
            }
        }

        // DİL
        val lang = Lang.get(this)
        val langRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            listOf(T("SYSTEM", "SİSTEM") to "", "ENGLISH" to "en", "TÜRKÇE" to "tr").forEachIndexed { i, (label, value) ->
                val selected = lang == value
                addView(Ui.text(this@SettingsActivity, label, 11f, if (selected) Ui.WHITE else Ui.GREY).apply {
                    letterSpacing = 0.1f
                    gravity = Gravity.CENTER
                    background = Ui.rounded(this@SettingsActivity, Color.TRANSPARENT, 24f, if (selected) Ui.WHITE else Ui.BORDER)
                    Ui.pressAnim(this)
                    setOnClickListener {
                        Lang.set(this@SettingsActivity, value)
                        ToolWidgets.refreshAll(this@SettingsActivity)
                        // Every open screen is rebuilt in the new language.
                        startActivity(Intent(this@SettingsActivity, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                        startActivity(Intent(this@SettingsActivity, SettingsActivity::class.java))
                    }
                }, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    setMargins(if (i == 0) 0 else dp(4), 0, if (i == 2) 0 else dp(4), 0)
                })
            }
        }
        val toolsRow = Ui.text(this, T("TOOL SETTINGS →", "ARAÇ AYARLARI →"), 11f, Ui.WHITE, bold = true).apply {
            letterSpacing = 0.14f
            setPadding(0, dp(18), 0, dp(18))
            Ui.pressAnim(this)
            setOnClickListener { startActivity(Intent(this@SettingsActivity, ToolSettingsActivity::class.java)) }
        }

        // TEMA
        val theme = Prefs.theme(this)
        val themeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            listOf(T("SYSTEM", "SİSTEM"), T("DARK", "KOYU"), T("LIGHT", "AÇIK")).forEachIndexed { i, label ->
                val selected = theme == i
                addView(Ui.text(this@SettingsActivity, label, 11f, if (selected) Ui.WHITE else Ui.GREY).apply {
                    letterSpacing = 0.1f
                    gravity = Gravity.CENTER
                    background = Ui.rounded(this@SettingsActivity, Color.TRANSPARENT, 24f, if (selected) Ui.WHITE else Ui.BORDER)
                    Ui.pressAnim(this)
                    setOnClickListener {
                        Prefs.setTheme(this@SettingsActivity, i)
                        Ui.apply(this@SettingsActivity)
                        recreate()
                    }
                }, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    setMargins(if (i == 0) 0 else dp(4), 0, if (i == 2) 0 else dp(4), 0)
                })
            }
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(44), dp(20), dp(32))
            addView(header, matchWrap())

            addView(section("GEMINI", 28))
            addView(keyStatus, matchWrap(10))
            addView(field, matchWrap(12))
            addView(save, matchWrap(12))
            if (hasKey) addView(removeKey, matchWrap())

            addView(section(T("LANGUAGE", "DİL")))
            addView(langRow, matchWrap(12))

            addView(section(T("TOOLS", "ARAÇLAR")))
            addView(toolsRow)
            addView(divider())

            addView(section(T("FEATURES", "ÖZELLİKLER")))
            addView(aiRow, matchWrap(8))
            addView(divider())
            addView(lockRow)
            addView(backupRow)
            addView(divider())
            addView(calmRow)
            addView(divider())
            addView(hapticRow)
            addView(divider())
            addView(popRow)
            addView(divider())
            addView(Ui.text(this@SettingsActivity, T("TRIGGER", "TETİK"), 10f, Ui.GREY).apply { letterSpacing = 0.14f }, matchWrap(16))
            addView(triggerRow, matchWrap(10))

            if (Vault.hasPin(this@SettingsActivity)) {
                addView(section(T("ARCHIVE", "ARŞİV")))
                addView(link(T("CHANGE PASSWORD", "ŞİFREYİ DEĞİŞTİR")) {
                    startActivity(Intent(this@SettingsActivity, VaultActivity::class.java).putExtra("mode", "change"))
                }, matchWrap(12))
            }

            addView(section(T("THEME", "TEMA")))
            addView(themeRow, matchWrap(12))

            addView(section(T("SETUP", "KURULUM")))
            addView(link(T("SET UP PERMISSIONS AND ASSISTANT", "İZİNLERİ VE ASİSTANI KUR")) {
                startActivity(Intent(this@SettingsActivity, OnboardActivity::class.java))
            }, matchWrap(12))

            addView(section(T("DATA", "VERİ")))
            addView(link(T("PRIVACY", "GİZLİLİK")) { startActivity(Intent(this@SettingsActivity, PrivacyActivity::class.java)) }, matchWrap(12))
            addView(link(T("ERROR LOG", "HATA GÜNLÜĞÜ")) { startActivity(Intent(this@SettingsActivity, LogActivity::class.java)) }, matchWrap(12))
            addView(Ui.text(this@SettingsActivity, T("DELETE ALL DATA", "TÜM VERİLERİ SİL"), 10f, Ui.RED).apply {
                letterSpacing = 0.14f
                gravity = Gravity.CENTER
                setPadding(0, dp(24), 0, 0)
                setOnClickListener { confirmWipe() }
            }, matchWrap())
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            addView(content)
        })
    }

    private fun confirmWipe() {
        Sheet.show(this, T("DELETE ALL DATA?", "TÜM VERİLER SİLİNSİN Mİ?"),
            T("Records, screenshots, the archive and reminders are deleted. This can't be undone.", "Kayıtlar, ekran görüntüleri, arşiv ve hatırlatıcılar silinir. Geri alınamaz."),
            listOf(
                Sheet.Action(T("DELETE", "SİL"), Ui.RED) {
                    Store.wipeAll(this)
                    Store.toast(this, T("ALL DATA DELETED", "TÜM VERİLER SİLİNDİ"))
                    recreate()
                },
                Sheet.Action(T("CANCEL", "İPTAL"), Ui.GREY) {}
            ))
    }
}
