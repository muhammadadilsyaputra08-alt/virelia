package id.virelia.app

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()
fun Context.dpf(v: Float) = v * resources.displayMetrics.density
val MATCH = ViewGroup.LayoutParams.MATCH_PARENT; val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
fun lp(w: Int = MATCH, h: Int = WRAP, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

fun Context.txt(s: CharSequence, sp: Float = 14f, color: Int = Theme.text, bold: Boolean = false, mono: Boolean = false): TextView = TextView(this).apply {
    text = s; setTextSize(TypedValue.COMPLEX_UNIT_SP, maxOf(12f, sp)); setTextColor(color)
    typeface = if (mono) Typeface.MONOSPACE else if (bold) Typeface.DEFAULT_BOLD else Typeface.SANS_SERIF; includeFontPadding = false }

/** Ikon dari atlas (tint) pada skala integer. */
class IconView(ctx: Context, var icon: String, var tint: Int = Theme.text) : View(ctx) {
    override fun onMeasure(w: Int, h: Int) { val d = context.dp(48); setMeasuredDimension(resolveSize(d, w), resolveSize(d, h)) }
    override fun onDraw(c: Canvas) { Atlas.drawAt(c, icon, width / 2f, height / 2f, if (isEnabled) tint else Theme.textDis) }
}
private fun clearBg(pressed: String, selected: String?): Drawable = android.graphics.drawable.StateListDrawable().apply {
    addState(intArrayOf(android.R.attr.state_pressed), AtlasDrawable(pressed))
    if (selected != null) addState(intArrayOf(android.R.attr.state_selected), AtlasDrawable(selected))
    addState(intArrayOf(), android.graphics.drawable.ColorDrawable(0)) }
fun Context.iconBtn(icon: String, desc: String, selected: Boolean = false, tint: Int = Theme.text, onClick: () -> Unit): FrameLayout = FrameLayout(this).apply {
    background = clearBg("iconbtn_pressed", "iconbtn_selected"); isSelected = selected; contentDescription = desc; isClickable = true; isFocusable = true
    addView(IconView(context, icon, tint), FrameLayout.LayoutParams(context.dp(48), context.dp(48), Gravity.CENTER))
    minimumWidth = context.dp(48); minimumHeight = context.dp(48); setOnClickListener { onClick() } }

/** kind: primary | secondary | danger */
fun Context.button(label: String, kind: String = "secondary", icon: String? = null, onClick: () -> Unit): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; minimumHeight = dp(48); setPadding(dp(14), 0, dp(14), 0)
    background = stateBg("btn_${kind}_normal", "btn_${kind}_pressed", "btn_${kind}_disabled"); isClickable = true; isFocusable = true; contentDescription = label
    val col = if (kind == "secondary") Theme.text else Theme.ink
    if (icon != null) addView(IconView(context, icon, col).also { it.minimumWidth = 0 }, LinearLayout.LayoutParams(dp(32), dp(32)))
    addView(txt(label, 14f, col, true).also { it.gravity = Gravity.CENTER }, LinearLayout.LayoutParams(WRAP, WRAP).also { it.leftMargin = if (icon != null) dp(4) else 0 })
    setOnClickListener { onClick() } }

fun Context.panel(kind: String = "panel", pad: Int = 12): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = AtlasDrawable(kind); setPadding(dp(pad), dp(pad), dp(pad), dp(pad)) }
fun Context.field(hint: String, value: String = "", multiline: Boolean = false, mono: Boolean = false): EditText = EditText(this).apply {
    setText(value); this.hint = hint; setHintTextColor(Theme.textDis); setTextColor(Theme.text); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
    typeface = if (mono) Typeface.MONOSPACE else Typeface.SANS_SERIF; minimumHeight = dp(48); setPadding(dp(12), dp(8), dp(12), dp(8))
    background = stateBg("field_normal", null, null, "field_focus"); inputType = if (multiline) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS else InputType.TYPE_CLASS_TEXT
    setOnFocusChangeListener { v, f -> v.isSelected = f } }
fun Context.row(content: View, onClick: (() -> Unit)? = null): FrameLayout = FrameLayout(this).apply {
    minimumHeight = dp(48); background = clearBg("row_pressed", "row_selected")
    addView(content, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER_VERTICAL)); if (onClick != null) { isClickable = true; setOnClickListener { onClick() } } }
fun Context.hbar(vararg v: View): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; v.forEach { addView(it) } }
fun Context.spacer(h: Int = 8) = View(this).apply { layoutParams = LinearLayout.LayoutParams(MATCH, dp(h)) }
fun Context.header(s: String) = txt(s.uppercase(), 12f, Theme.text2, true).also { it.setPadding(0, dp(12), 0, dp(4)) }

fun Context.toggle(label: String, on: Boolean, onChange: (Boolean) -> Unit): View = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(56); isClickable = true
    var state = on
    val sw = object : View(context) { override fun onMeasure(w: Int, h: Int) { setMeasuredDimension(context.dp(56), context.dp(48)) }
        override fun onDraw(c: Canvas) { Atlas.drawAt(c, if (state) "toggle_on" else "toggle_off", width / 2f, height / 2f) } }
    addView(txt(label, 14f), LinearLayout.LayoutParams(0, WRAP, 1f)); addView(sw)
    contentDescription = label; setOnClickListener { state = !state; sw.invalidate(); onChange(state) } }

fun Context.dialogInput(title: String, initial: String, ok: (String) -> Unit) {
    val f = field("", initial)
    android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(title).setView(FrameLayout(this).apply { setPadding(dp(16), dp(8), dp(16), 0); addView(f) })
        .setPositiveButton("OK") { _, _ -> ok(f.text.toString().trim()) }.setNegativeButton("Batal", null).show()
}
fun Context.choose(title: String, items: List<String>, pick: (Int) -> Unit) {
    android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(title).setItems(items.toTypedArray()) { _, i -> pick(i) }.setNegativeButton("Batal", null).show() }
fun Context.toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
