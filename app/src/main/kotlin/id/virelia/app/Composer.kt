package id.virelia.app

import android.content.Context
import android.graphics.*
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import id.virelia.core.*
import kotlin.math.max

fun kindName(k: TK) = k.name.lowercase()
fun kindLabel(k: TK) = when (k) { TK.ENTITY -> "Entity"; TK.PROPERTY -> "Properti"; TK.ACTION -> "Aksi"; TK.CONDITION -> "Kondisi"; TK.VALUE -> "Nilai"; TK.OPERATOR -> "Operator" }

/** Chip bertipe: bentuk (siluet) + glyph + label; identitas tidak bergantung pada warna. */
class ChipView(ctx: Context, val chip: Chip?, val kind: TK, var state: String = "normal", val glyphOnly: Boolean = false) : View(ctx) {
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textSize = ctx.dpf(12f); color = Theme.ink }
    init { isClickable = true; isFocusable = true; refreshDesc() }
    fun refreshDesc() { contentDescription = "${kindLabel(kind)} ${chip?.text ?: ""}, ${when (state) { "blocked" -> "tidak kompatibel"; "held" -> "sedang dibawa"; else -> "siap" }}" }
    override fun onMeasure(w: Int, h: Int) { val S = Atlas.S
        val tw = if (glyphOnly || chip == null) 0 else tp.measureText(chip.text).toInt() + 12 * S
        setMeasuredDimension(max(24 * S, 24 * S + tw).coerceAtMost(context.dp(260)), 24 * S) }
    override fun onDraw(c: Canvas) {
        val st = state; val name = "chip_${kindName(kind)}_$st"; Atlas.draw(c, name, 0, 0, width, height)
        val S = Atlas.S; val col = if (st == "blocked") Theme.textDis else Theme.ink
        if (glyphOnly || chip == null) { Atlas.drawAt(c, "tk_${kindName(kind)}", width / 2f, height / 2f, col); return }
        Atlas.drawAt(c, "tk_${kindName(kind)}", 12f * S + 4 * S, height / 2f, col)
        tp.color = col; val fm = tp.fontMetrics; c.save(); c.clipRect(14 * S, 0, width - 8 * S, height)
        c.drawText(chip.text, (12 * S + 10 * S).toFloat(), height / 2f - (fm.ascent + fm.descent) / 2, tp); c.restore()
    }
}

/** Baris slot: deretan chip + target jatuh (slot kosong/kompatibel/tidak kompatibel). */
class SlotRow(ctx: Context, val slot: Slot, val owner: ComposerController) : HorizontalScrollView(ctx) {
    var hover: String? = null   // null | compatible | incompatible
    private val inner = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    init { isHorizontalScrollBarEnabled = false; addView(inner); build() }
    fun expectedKind(): TK = when (slot.kind) { SK.PROP -> TK.PROPERTY; SK.ENTITY -> TK.ENTITY; SK.STR, SK.NUM -> TK.VALUE
        SK.EXPR -> { val last = slot.chips.lastOrNull(); val open = slot.chips.indices.lastOrNull { slot.chips[it].kind == TK.CONDITION }
            if (open != null && slot.chips.size - open - 1 < (Tokens.ARITY[slot.chips[open].text] ?: 0)) TK.ENTITY
            else if (last == null || last.kind == TK.OPERATOR && last.text != ")") TK.PROPERTY else TK.OPERATOR } }
    fun build() { inner.removeAllViews()
        slot.chips.forEachIndexed { i, ch -> inner.addView(ChipView(context, ch, ch.kind).also { v -> v.setOnClickListener { owner.removeFrom(slot, i) } }, LinearLayout.LayoutParams(WRAP, WRAP).also { it.rightMargin = context.dp(4) }) }
        inner.addView(DropTarget(context, this), LinearLayout.LayoutParams(WRAP, WRAP))
        minimumHeight = Atlas.S * 24 }
    class DropTarget(ctx: Context, val row: SlotRow) : View(ctx) {
        init { isClickable = true; setOnClickListener { row.owner.active = row.slot; row.owner.refreshPalette() }; contentDescription = "Slot ${kindLabel(row.expectedKind())} kosong" }
        override fun onMeasure(w: Int, h: Int) { setMeasuredDimension(maxOf(context.dp(120), 24 * Atlas.S), 24 * Atlas.S) }
        override fun onDraw(c: Canvas) { val k = kindName(row.expectedKind()); val st = row.hover ?: "empty"; Atlas.draw(c, "slot_${k}_$st", 0, 0, width, height)
            if (row.owner.active === row.slot && row.hover == null) Atlas.draw(c, "focus_ring", 0, 0, width, height)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Theme.text2; textSize = context.dpf(12f) }; c.drawText(kindLabel(row.expectedKind()), 14f * Atlas.S, height / 2f + p.textSize / 3, p) }
    }
}

interface DragHost { fun targetAt(x: Int, y: Int): SlotRow?; fun compat(row: SlotRow, chip: Chip): Compat; fun drop(row: SlotRow, chip: Chip); fun lens(chip: Chip, row: SlotRow?, c: Compat?): List<String> }

/** Lapisan seret token (di atas semua) + Live-Lens. */
class DragLayer(ctx: Context) : View(ctx) {
    var chip: Chip? = null; var host: DragHost? = null; private var x = 0f; private var y = 0f; private var hover: SlotRow? = null; private var lens: List<String> = emptyList(); private var ok: Boolean? = null
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = ctx.dpf(13f) }
    val active get() = chip != null
    override fun onTouchEvent(e: MotionEvent) = false
    fun begin(c: Chip, h: DragHost, sx: Float, sy: Float) { chip = c; host = h; move(sx, sy) }
    fun move(sx: Float, sy: Float) { val loc = IntArray(2); getLocationOnScreen(loc); x = sx - loc[0]; y = sy - loc[1]
        val h = host ?: return; val ch = chip ?: return; val t = h.targetAt(sx.toInt(), sy.toInt())
        if (t !== hover) { hover?.let { it.hover = null; it.getChildAt(0).invalidate(); invalidateRow(it) }; hover = t }
        val cp = t?.let { h.compat(it, ch) }; ok = cp?.ok
        t?.let { it.hover = if (cp!!.ok) "compatible" else "incompatible"; invalidateRow(it) }
        lens = h.lens(ch, t, cp); invalidate() }
    private fun invalidateRow(r: SlotRow) { (r.getChildAt(0) as ViewGroup).let { g -> for (i in 0 until g.childCount) g.getChildAt(i).invalidate() } }
    fun end(): Pair<SlotRow?, Chip?> { val r = hover; val c = chip; r?.let { it.hover = null; invalidateRow(it) }; hover = null; chip = null; host = null; invalidate(); return r to c }
    override fun onDraw(c: Canvas) {
        val ch = chip ?: return; val S = Atlas.S; val k = kindName(ch.kind)
        val w = max(24 * S, tp.measureText(ch.text).toInt() + 40 * S / 2 + 24 * S / 2)
        val l = (x - w / 2).toInt(); val t = (y - 24 * S - context.dp(24)).toInt()
        Atlas.draw(c, "chip_${k}_held", l, t, l + w, t + 24 * S)
        tp.typeface = Typeface.DEFAULT_BOLD; tp.color = Theme.ink; Atlas.drawAt(c, "tk_$k", (l + 16 * S).toFloat(), (t + 12 * S).toFloat(), Theme.ink)
        c.drawText(ch.text, (l + 22 * S).toFloat(), t + 12f * S + tp.textSize / 3, tp)
        // Live-Lens
        if (lens.isNotEmpty()) {
            val pad = context.dp(12); tp.typeface = Typeface.DEFAULT; tp.textSize = context.dpf(13f)
            val bw = (lens.maxOf { tp.measureText(it) } + pad * 2 + context.dp(28)).toInt().coerceAtMost(width - context.dp(16)); val lh = context.dp(20); val bh = pad * 2 + lh * lens.size
            var bx = (x - bw / 2).toInt().coerceIn(context.dp(8), width - bw - context.dp(8)); var by = t - bh - context.dp(14); var down = true
            if (by < context.dp(8)) { by = t + 24 * S + context.dp(14); down = false }
            Atlas.draw(c, "lens_bubble", bx, by, bx + bw, by + bh)
            Atlas.drawAt(c, if (down) "lens_tail_down" else "lens_tail_up", x.coerceIn(bx + 24f, bx + bw - 24f), if (down) (by + bh + 5 * S / 2f) else (by - 5 * S / 2f))
            lens.forEachIndexed { i, s -> tp.color = if (i == 0) Theme.relation.let { Theme.accentHi } else Theme.text; tp.typeface = if (i == 0) Typeface.DEFAULT_BOLD else Typeface.DEFAULT; c.drawText(s, (bx + pad).toFloat(), (by + pad + lh * i + lh * 0.75f), tp) }
            ok?.let { Atlas.drawAt(c, if (it) "ic_valid" else "ic_error", (bx + bw - pad - 12 * S / 1.5f), (by + pad + lh * 0.6f), if (it) Theme.success else Theme.danger) }
        }
    }
}

/** Komposer Token: draft rule (typed slots) -> IR lewat Tokens.build -> History.commit. */
class ComposerController(val ctx: Context, val drag: DragLayer) : DragHost {
    var draft = RuleDraft(); var editing = -1; var active: Slot? = null; private var cat = TK.ENTITY
    val view = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, ctx.dp(8)) }
    private val paletteBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val rows = ArrayList<SlotRow>()
    private val chipScroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false }
    private val chipRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val sc get() = Session.scene

    init { view.addView(ScrollView(ctx).apply { addView(body) }, LinearLayout.LayoutParams(MATCH, 0, 1f)); view.addView(paletteBox, LinearLayout.LayoutParams(MATCH, WRAP)); chipScroll.addView(chipRow); buildPalette(); rebuild() }

    fun load(rule: Rule?, index: Int) { draft = if (rule != null) Tokens.draftOf(sc, rule) else RuleDraft(); editing = index; active = draft.cond; rebuild() }

    fun rebuild() { body.removeAllViews(); rows.clear(); if (active == null) active = draft.cond
        body.addView(ctx.txt(if (editing >= 0) "Edit aturan #${editing + 1}" else "Aturan baru", 12f, Theme.text2, true))
        val trig = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        for ((k, l) in listOf("when" to "Saat…", "every_frame" to "Tiap frame", "on_start" to "Mulai", "every" to "Tiap N dtk")) trig.addView(ctx.button(l, if (draft.trigger == k) "primary" else "secondary") { draft.trigger = k; if (k == "every") ctx.dialogInput("Interval (detik)", fmt(draft.every)) { s -> s.toDoubleOrNull()?.let { draft.every = it } ; rebuild() } else rebuild() }, LinearLayout.LayoutParams(0, ctx.dp(48), 1f).also { it.rightMargin = ctx.dp(4) })
        body.addView(trig)
        if (draft.trigger == "when") { body.addView(ctx.header("Kapan (kondisi bool)")); body.addView(slotRow(draft.cond)) }
        if (draft.trigger == "every") body.addView(ctx.txt("Setiap ${fmt(draft.every)} detik", 13f, Theme.text2))
        body.addView(ctx.header("Lakukan"))
        draft.rows.forEachIndexed { i, r -> val card = ctx.panel("panel_raised", 8); val top = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            top.addView(ctx.txt("${i + 1}. ${r.action.uppercase()}", 13f, Theme.tok("action"), true), LinearLayout.LayoutParams(0, WRAP, 1f)); top.addView(ctx.iconBtn("ic_delete", "Hapus aksi ${i + 1}") { draft.rows.removeAt(i); rebuild() }); card.addView(top)
            val labels = when (r.action) { "destroy" -> listOf("Entity"); "play" -> listOf("Nama aset audio (string)"); "tween" -> listOf("Properti", "Nilai akhir", "Durasi (detik)"); else -> listOf("Properti", if (r.action == "set") "Nilai baru" else "Nilai") }
            r.slots.forEachIndexed { j, s -> card.addView(ctx.txt(labels[j], 12f, Theme.text2)); card.addView(slotRow(s)) }
            body.addView(card, LinearLayout.LayoutParams(MATCH, WRAP).also { it.bottomMargin = ctx.dp(6) }) }
        body.addView(ctx.button("Tambah aksi", "secondary", "ic_add") { ctx.choose("Jenis aksi", listOf("set  (=)", "add  (+=)", "sub  (-=)", "mul  (*=)", "destroy", "play", "tween"), { i -> draft.rows.add(Tokens.newRow(listOf("set", "add", "sub", "mul", "destroy", "play", "tween")[i])); rebuild() }) })
        val errs = Tokens.status(sc, draft)
        val st = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ctx.dp(8), 0, 0) }
        st.addView(IconView(ctx, if (errs.isEmpty()) "ic_valid" else "ic_warning", if (errs.isEmpty()) Theme.success else Theme.warning), LinearLayout.LayoutParams(ctx.dp(32), ctx.dp(32)))
        st.addView(ctx.txt(if (errs.isEmpty()) "Valid — siap diterapkan" else errs.first(), 13f, if (errs.isEmpty()) Theme.success else Theme.warning), LinearLayout.LayoutParams(0, WRAP, 1f)); body.addView(st)
        val acts = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        acts.addView(ctx.button("Terapkan", "primary", "ic_check") { apply() }, LinearLayout.LayoutParams(0, WRAP, 1f).also { it.rightMargin = ctx.dp(6) })
        acts.addView(ctx.button("Kosongkan", "secondary") { load(null, -1) }, LinearLayout.LayoutParams(0, WRAP, 1f)); body.addView(acts)
        refreshPalette() }
    private fun slotRow(s: Slot): SlotRow { val r = SlotRow(ctx, s, this); rows.add(r); return r }

    fun removeFrom(slot: Slot, i: Int) { while (slot.chips.size > i) slot.chips.removeAt(slot.chips.size - 1); active = slot; rebuild() }
    fun apply() { val b = Tokens.build(sc, draft); val r = b.rule ?: run { ctx.toast(b.errors.first()); return }
        val label = if (editing >= 0) "Edit aturan" else "Aturan token"
        if (Session.commit(label) { if (editing >= 0 && editing < sc.rules.size) sc.rules[editing] = r else sc.rules.add(r) }) { ctx.toast("Aturan diterapkan"); editing = Session.scene.rules.indexOfFirst { Vire.print(it) == Vire.print(r) }; rebuild() } }

    // ---- palet
    private fun buildPalette() { paletteBox.removeAllViews(); paletteBox.background = AtlasDrawable("panel_inset")
        paletteBox.setPadding(ctx.dp(8), ctx.dp(8), ctx.dp(8), ctx.dp(8))
        paletteBox.addView(chipScroll, LinearLayout.LayoutParams(MATCH, ctx.dp(56)))
        val cats = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        for (k in TK.values()) cats.addView(ChipView(ctx, null, k, if (k == cat) "held" else "normal", true).also { v -> v.contentDescription = "Kategori ${kindLabel(k)}"; v.setOnClickListener { cat = k; buildPalette(); refreshPalette() } }, LinearLayout.LayoutParams(WRAP, WRAP).also { it.leftMargin = ctx.dp(4); it.rightMargin = ctx.dp(4) })
        paletteBox.addView(cats, LinearLayout.LayoutParams(MATCH, ctx.dp(52))) }
    fun refreshPalette() { chipRow.removeAllViews(); val a = active
        val chips = Tokens.palette(sc)[cat] ?: emptyList()
        for (ch in chips) { val comp = a?.let { Tokens.slotAccepts(sc, it, ch) }; val blocked = comp != null && !comp.ok && cat != TK.ACTION
            val v = ChipView(ctx, ch, ch.kind, if (blocked) "blocked" else "normal"); v.contentDescription = "${kindLabel(ch.kind)} ${ch.text}, ${if (blocked) "tidak kompatibel: ${comp?.reason}" else "siap"}"
            v.setOnClickListener { if (blocked) ctx.toast(comp!!.reason) else if (ch.kind == TK.ACTION) { draft.rows.add(Tokens.newRow(ch.text)); rebuild() } else a?.let { insert(it, ch) } }
            attachDrag(v, ch); chipRow.addView(v, LinearLayout.LayoutParams(WRAP, WRAP).also { it.rightMargin = ctx.dp(6) }) }
        if (cat == TK.VALUE) chipRow.addView(ctx.button("Nilai…", "secondary") { ctx.dialogInput("Nilai (mis. 3.5, vec2(1, 2), true, \"teks\")", "") { s -> val c = Tokens.valueChip(s); if (c == null) ctx.toast("Nilai tidak valid") else active?.let { insert(it, c) } } }) }
    private var downX = 0f; private var downY = 0f; private var dragging = false
    private fun attachDrag(v: View, ch: Chip) {
        v.setOnTouchListener { view, e -> when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; dragging = false; (view as ChipView).state = "pressed"; view.invalidate(); false }
            MotionEvent.ACTION_MOVE -> { if (!dragging && Math.hypot((e.rawX - downX).toDouble(), (e.rawY - downY).toDouble()) > ctx.dpf(10f) && (view as ChipView).state != "blocked") { dragging = true; view.parent.requestDisallowInterceptTouchEvent(true); drag.begin(ch, this, e.rawX, e.rawY) }
                if (dragging) { drag.move(e.rawX, e.rawY); true } else false }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { val cv = view as ChipView; cv.state = "normal"; cv.invalidate()
                if (dragging) { dragging = false; val (row, chip) = drag.end(); if (row != null && chip != null && e.actionMasked == MotionEvent.ACTION_UP) drop(row, chip); true } else false }
            else -> false } } }

    // ---- DragHost
    override fun targetAt(x: Int, y: Int): SlotRow? { val loc = IntArray(2); return rows.firstOrNull { r -> r.isShown && run { r.getLocationOnScreen(loc); x in loc[0]..(loc[0] + r.width) && y in (loc[1] - ctx.dp(8))..(loc[1] + r.height + ctx.dp(8)) } } }
    override fun compat(row: SlotRow, chip: Chip) = Tokens.slotAccepts(sc, row.slot, chip)
    override fun drop(row: SlotRow, chip: Chip) { val c = compat(row, chip); if (!c.ok) { ctx.toast(c.reason); return }; insert(row.slot, chip) }
    fun insert(slot: Slot, chip: Chip) { val c = Tokens.slotAccepts(sc, slot, chip); if (!c.ok) { ctx.toast(c.reason); return }; slot.chips.add(chip); active = slot; rebuild() }
    override fun lens(chip: Chip, row: SlotRow?, c: Compat?): List<String> {
        val w = Session.world ?: World(sc); val out = ArrayList<String>()
        when (chip.kind) {
            TK.PROPERTY -> { out.add(chip.text); val v = try { w.peek(Vire.parseExpr(chip.text)) } catch (_: Exception) { null }; out.add("= ${v?.show() ?: "?"}   ${chip.vt.label}") }
            TK.ENTITY -> { out.add(chip.text); val i = w.inst(chip.text); out.add(if (chip.zone) "zona / area" else "entity  pos=${i?.props?.get("pos")?.show()?.removePrefix("vec2") ?: "?"}") }
            TK.VALUE -> { out.add("Nilai ${chip.text}"); out.add("tipe ${chip.vt.label}") }
            TK.CONDITION -> { out.add("Kondisi ${chip.text}"); out.add("hasil bool, ${Tokens.ARITY[chip.text]} entity") }
            TK.OPERATOR -> { out.add("Operator ${chip.text}"); out.add("menggabungkan operand bertipe") }
            TK.ACTION -> { out.add("Aksi ${chip.text}"); out.add("menambah baris aksi") } }
        if (row != null) { val ex = Tokens.exprText(row.slot.chips) ?: row.slot.chips.joinToString(" ") { it.text }; if (ex.isNotEmpty()) out.add("konteks: ${ex.take(32)} …"); out.add(if (c?.ok == true) "cocok dengan slot" else (c?.reason ?: "")) }
        return out }
}
