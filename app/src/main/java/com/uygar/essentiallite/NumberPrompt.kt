package com.uygar.essentiallite

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout

/** A small dialog that asks for one or more numbers. */
object NumberPrompt {
    class Field(val label: String, val initial: String, val decimal: Boolean = false)

    private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    fun show(a: Activity, title: String, fields: List<Field>, onOk: (List<String>) -> Unit) {
        fun dp(v: Int) = ToolUi.dp(a, v)
        val dialog = Dialog(a)
        val inputs = fields.map { f ->
            EditText(a).apply {
                setText(f.initial)
                setTextColor(Ui.WHITE)
                textSize = 22f
                gravity = Gravity.CENTER
                inputType = InputType.TYPE_CLASS_NUMBER or (if (f.decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0)
                setSingleLine(true)
                setSelectAllOnFocus(true)
                background = Ui.rounded(a, Ui.BG, 20f, Ui.BORDER)
                setPadding(dp(12), dp(12), dp(12), dp(12))
            }
        }
        val card = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(a, Ui.SURFACE, 28f, Ui.BORDER2)
            setPadding(dp(20), dp(20), dp(20), dp(20))
            addView(Ui.kindLabel(a, title))
            addView(LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                fields.forEachIndexed { i, f ->
                    addView(LinearLayout(a).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(Ui.text(a, f.label, 10f, Ui.GREY).apply { letterSpacing = 0.14f; gravity = Gravity.CENTER },
                            LinearLayout.LayoutParams(MATCH, WRAP))
                        addView(inputs[i], LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(8), 0, 0) })
                    }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(if (i == 0) 0 else dp(8), 0, 0, 0) })
                }
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(16), 0, 0) })
            addView(LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                addView(Ui.text(a, T("CANCEL", "İPTAL"), 11f, Ui.GREY, bold = true).apply {
                    letterSpacing = 0.14f
                    setPadding(dp(14), dp(14), dp(18), dp(14))
                    setOnClickListener { dialog.dismiss() }
                })
                addView(Ui.pill(a, T("OK", "TAMAM")) {
                    onOk(inputs.map { it.text.toString().trim() })
                    dialog.dismiss()
                })
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(16), 0, 0) })
        }
        dialog.setContentView(card)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(minOf(a.resources.displayMetrics.widthPixels - dp(48), dp(340)), WRAP)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        }
        dialog.show()
        inputs.first().requestFocus()
    }
}
