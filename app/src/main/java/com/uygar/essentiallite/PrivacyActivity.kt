package com.uygar.essentiallite

import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView

/** Gizlilik: neyin Gemini'ye gittiği ve neyin cihazda kaldığı. */
class PrivacyActivity : BaseActivity() {
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val sections = listOf(
            T("WHAT GEMINI RECEIVES", "GEMINI NE ALIR") to T("Sent only when you ask. The key is stored encrypted on the device.", "Yalnızca sen istediğinde gönderilir. Anahtar cihazda şifreli saklanır."),
            T("SUMMARY", "ÖZET") to T("The text of the note you pick, when you tap SEND.", "GÖNDER'e dokunduğunda seçtiğin notun metni."),
            T("AI TAGS (IF ENABLED)", "YZ ETİKETLERİ (AÇIKSA)") to T("Text read on device from the screenshot. The image itself isn't sent. At most 30 requests a day.", "Ekran görüntüsünden cihazda okunan metin. Görselin kendisi gönderilmez. Günde en fazla 30 istek."),
            T("NEVER LEAVES DEVICE", "CİHAZDAN ÇIKMAZ") to T("Images, voice memos, the archive (hidden section) and the on-device text recognition used for OCR.", "Görseller, ses notları, arşiv (gizli bölüm) ve OCR için kullanılan cihazdaki metin tanıma."),
            T("GOOGLE'S FREE TIER", "GOOGLE ÜCRETSİZ KATMAN") to T("On the free tier, Google may use the data sent to improve its products. Avoid sending sensitive information.", "Ücretsiz katmanda Google gönderilen veriyi ürünlerini geliştirmek için kullanabilir. Hassas bilgi göndermekten kaçın."),
            T("KEEP", "SAKLAMA") to T("Settings > DELETE ALL DATA removes the archive and records from the device.", "Ayarlar > TÜM VERİLERİ SİL arşivi ve kayıtları cihazdan kaldırır.")
        )
        val header = Ui.kindLabel(this, T("PRIVACY", "GİZLİLİK"))
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(44), dp(20), dp(32))
            addView(header)
            sections.forEach { (title, body) ->
                addView(Ui.text(this@PrivacyActivity, title, 10f, Ui.WHITE, bold = true).apply {
                    letterSpacing = 0.16f
                    setPadding(0, dp(24), 0, dp(8))
                })
                addView(Ui.text(this@PrivacyActivity, body, 13f, Ui.GREY2).apply { setLineSpacing(0f, 1.3f) })
            }
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            addView(col)
        })
    }
}
