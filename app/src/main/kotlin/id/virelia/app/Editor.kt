package id.virelia.app

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import id.virelia.core.*
import kotlin.math.max
import kotlin.math.min

/** Tata letak editor: portrait (canvas · tool bar · bottom sheet · bottom nav) dan landscape (tool bar vertikal · canvas · dock 320dp). Safe-area di-inset. */
class EditorLayout(ctx: Context) : ViewGroup(ctx) {
    lateinit var topV: View; lateinit var canvas: View; lateinit var tool: LinearLayout; lateinit var sheet: View; lateinit var nav: View; lateinit var overlay: View; lateinit var drag: View
    val ins = Rect(); var sheetState = 0; var sheetH = 0f; var playFull = false
    val land get() = width > height
    private fun peek() = context.dp(96).toFloat()
    fun stateHeight(s: Int): Float { val avail = (height - ins.top - ins.bottom - context.dp(48 + 56)).toFloat(); return when (s) { 0 -> peek(); 1 -> avail * 0.5f; else -> min(avail * 0.92f, avail - context.dp(8)) } }
    fun setState(s: Int, animate: Boolean = true) { sheetState = s; val to = stateHeight(s); if (!animate || Session.ms(200) == 0) { sheetH = to; requestLayout() } else ValueAnimator.ofFloat(sheetH, to).apply { duration = Session.ms(200).toLong(); addUpdateListener { sheetH = it.animatedValue as Float; requestLayout() }; start() } }
    override fun onMeasure(w: Int, h: Int) { setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h)) }
    private fun put(v: View, l: Int, t: Int, r: Int, b: Int) { if (v.visibility == GONE) return; v.measure(MeasureSpec.makeMeasureSpec(max(0, r - l), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(max(0, b - t), MeasureSpec.EXACTLY)); v.layout(l, t, r, b) }
    override fun onLayout(c: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val W = r - l; val H = b - t; val topH = context.dp(48); val navH = context.dp(56); val toolH = context.dp(48)
        val inPlay = Session.mode == "play"; val hide = inPlay && playFull
        topV.visibility = if (hide) GONE else VISIBLE; nav.visibility = if (hide) GONE else VISIBLE; sheet.visibility = if (hide) GONE else VISIBLE; tool.visibility = if (inPlay) GONE else VISIBLE
        put(drag, 0, 0, W, H); put(overlay, 0, 0, W, H)
        if (!land) {
            val topY = ins.top; val navBottom = H - ins.bottom; val sheetBottom = navBottom - (if (hide) 0 else navH)
            if (sheetH == 0f) sheetH = stateHeight(sheetState)
            val sh = if (hide) 0f else min(sheetH, (sheetBottom - topY - topH).toFloat())
            val sheetTop = (sheetBottom - sh).toInt(); val toolTop = if (inPlay) sheetTop else sheetTop - toolH
            val canvasTop = if (hide) 0 else topY + topH; val canvasBottom = if (hide) H else max(toolTop, canvasTop + context.dp(140))
            tool.orientation = LinearLayout.HORIZONTAL
            put(canvas, ins.left, canvasTop, W - ins.right, canvasBottom)
            put(tool, ins.left, toolTop, W - ins.right, toolTop + toolH)
            put(sheet, ins.left, sheetTop, W - ins.right, sheetBottom); put(nav, ins.left, sheetBottom, W - ins.right, navBottom); put(topV, ins.left, topY, W - ins.right, topY + topH)
        } else {
            val dock = context.dp(320); val toolW = context.dp(48); val topY = ins.top; val bottom = H - ins.bottom
            val dl = if (hide) W else W - ins.right - dock
            tool.orientation = LinearLayout.VERTICAL
            put(topV, ins.left, topY, W - ins.right, topY + topH); val cTop = if (hide) 0 else topY + topH
            put(tool, ins.left, cTop, ins.left + toolW, bottom); put(canvas, if (inPlay || hide) 0 else ins.left + toolW, cTop, dl, if (hide) H else bottom)
            put(sheet, dl, cTop, W - ins.right, bottom - navH); put(nav, dl, bottom - navH, W - ins.right, bottom)
        }
    }
}

class BottomSheet(ctx: Context, val shell: EditorLayout) : LinearLayout(ctx) {
    val content = FrameLayout(ctx); private var y0 = 0f; private var h0 = 0f
    val handle = object : View(ctx) { override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(resolveSize(100, w), context.dp(24)); override fun onDraw(c: Canvas) { if (!shell.land) Atlas.drawAt(c, "sheet_handle", width / 2f, height / 2f + 2f) } }
    init { orientation = VERTICAL; background = AtlasDrawable("sheet_bottom"); addView(handle, LayoutParams(MATCH, ctx.dp(24))); addView(content, LayoutParams(MATCH, 0, 1f))
        handle.contentDescription = "Tarik untuk mengubah tinggi panel"; handle.isClickable = true
        handle.setOnClickListener { shell.setState((shell.sheetState + 1) % 3) }
        handle.setOnTouchListener { _, e -> if (shell.land) false else when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { y0 = e.rawY; h0 = shell.sheetH; false }
            MotionEvent.ACTION_MOVE -> { if (Math.abs(e.rawY - y0) > ctx.dpf(6f)) { shell.sheetH = (h0 + (y0 - e.rawY)).coerceIn(shell.stateHeight(0), shell.stateHeight(2)); shell.requestLayout(); true } else false }
            MotionEvent.ACTION_UP -> { if (Math.abs(e.rawY - y0) > ctx.dpf(6f)) { val s = (0..2).minByOrNull { Math.abs(shell.stateHeight(it) - shell.sheetH) }!!; shell.setState(s); true } else false }
            else -> false } } }
    fun set(v: View) { content.removeAllViews(); content.addView(v, FrameLayout.LayoutParams(MATCH, MATCH)) }
}

class NavBar(ctx: Context, val onSel: (Int) -> Unit) : View(ctx) {
    private val items = listOf("Scene" to "ic_scene", "Hirarki" to "ic_hierarchy", "Inspektur" to "ic_inspector", "Aset" to "ic_assets", "Vire" to "ic_code")
    var sel = 0; set(v) { field = v; invalidate() }
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = ctx.dpf(12f); textAlign = android.graphics.Paint.Align.CENTER }
    override fun onDraw(c: Canvas) { c.drawColor(Theme.panel); val w = width / items.size
        items.forEachIndexed { i, (l, ic) -> val cx = i * w + w / 2f; val on = i == sel; Atlas.drawAt(c, ic, cx, height * 0.36f, if (on) Theme.accent else Theme.text2)
            p.color = if (on) Theme.accent else Theme.text2; p.isFakeBoldText = on; c.drawText(l, cx, height * 0.86f, p)
            if (on) { p.color = Theme.accent; c.drawRect(i * w + w * 0.2f, 0f, i * w + w * 0.8f, context.dpf(3f), p) } } }
    override fun onTouchEvent(e: MotionEvent): Boolean { if (e.actionMasked == MotionEvent.ACTION_UP) { val i = (e.x / (width / items.size)).toInt().coerceIn(0, items.size - 1); performClick(); onSel(i) }; return true }
    override fun performClick(): Boolean { super.performClick(); return true }
    init { contentDescription = "Navigasi: ${items.joinToString { it.first }}" }
}

/** Pengendali layar editor: menghubungkan Session (IR) dengan tampilan; semua perubahan data lewat Session.commit. */
class EditorScreen(val ctx: Context, val host: Host) {
    val shell = EditorLayout(ctx); val scene = SceneView(ctx); val drag = DragLayer(ctx); val composer = ComposerController(ctx, drag)
    private val topBar = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(Theme.panel) }
    private val toolBar = LinearLayout(ctx).apply { gravity = Gravity.CENTER; setBackgroundColor(Theme.bg) }
    private val sheet = BottomSheet(ctx, shell); private val overlay = FrameLayout(ctx)
    private val nav = NavBar(ctx) { onNav(it) }
    private var kind = "composer"; private var tab = 0; private var lastDemo: DemoResult? = null
    private val title = ctx.txt("", 15f, Theme.text, true); private lateinit var undoB: View; private lateinit var redoB: View
    private lateinit var stopBtn: View

    init {
        shell.topV = topBar; shell.canvas = scene; shell.tool = toolBar; shell.sheet = sheet; shell.nav = nav; shell.overlay = overlay; shell.drag = drag
        listOf(scene, toolBar, sheet, nav, topBar, overlay, drag).forEach { shell.addView(it) }
        shell.setBackgroundColor(Theme.bg)
        shell.setOnApplyWindowInsetsListener { _, w -> var l = 0; var t = 0; var r = 0; var b = 0
            @Suppress("DEPRECATION") run { l = w.systemWindowInsetLeft; t = w.systemWindowInsetTop; r = w.systemWindowInsetRight; b = w.systemWindowInsetBottom }
            if (Build.VERSION.SDK_INT >= 28) w.displayCutout?.let { l = max(l, it.safeInsetLeft); t = max(t, it.safeInsetTop); r = max(r, it.safeInsetRight); b = max(b, it.safeInsetBottom) }
            shell.ins.set(l, t, r, b); shell.requestLayout(); w }
        buildTop(); buildOverlay(); scene.onStroke = { tool, s -> handleStroke(tool, s, null) }
        shell.setState(0, false); showSheet("composer"); Session.on { refresh() }; refresh()
    }

    // ---------------------------------------------------------------- bar atas
    private fun buildTop() { topBar.removeAllViews()
        topBar.addView(ctx.iconBtn("ic_menu", "Menu proyek") { projectMenu() })
        title.setOnClickListener { showSheet("scene"); if (shell.sheetState == 0) shell.setState(1) }; title.isClickable = true; title.contentDescription = "Scene aktif, ketuk untuk daftar scene"
        topBar.addView(title, LinearLayout.LayoutParams(0, MATCH, 1f).also { it.leftMargin = ctx.dp(4) }); title.gravity = Gravity.CENTER_VERTICAL
        undoB = ctx.iconBtn("ic_undo", "Undo") { Session.undo() }; redoB = ctx.iconBtn("ic_redo", "Redo") { Session.redo() }; topBar.addView(undoB); topBar.addView(redoB)
        val play = FrameLayout(ctx).apply { background = stateBg("btn_primary_normal", "btn_primary_pressed", "btn_primary_disabled"); isClickable = true; contentDescription = "Play-in-Place"; addView(IconView(ctx, "ic_play", Theme.ink), FrameLayout.LayoutParams(ctx.dp(48), ctx.dp(48), Gravity.CENTER)); setOnClickListener { Session.startPlay() } }
        topBar.addView(play, LinearLayout.LayoutParams(ctx.dp(64), ctx.dp(48)).also { it.leftMargin = ctx.dp(4); it.rightMargin = ctx.dp(4) })
    }
    private fun buildOverlay() { overlay.removeAllViews()
        val stop = FrameLayout(ctx).apply { background = stateBg("btn_danger_normal", "btn_danger_pressed"); isClickable = true; contentDescription = "Stop"; addView(IconView(ctx, "ic_stop", Theme.ink), FrameLayout.LayoutParams(ctx.dp(48), ctx.dp(48), Gravity.CENTER)); setOnClickListener { Session.stopPlay() } }
        val eye = ctx.iconBtn("ic_eye_off", "Sembunyikan/tampilkan editor") { shell.playFull = !shell.playFull; shell.requestLayout(); refresh() }
        overlay.addView(stop, FrameLayout.LayoutParams(ctx.dp(64), ctx.dp(56), Gravity.TOP or Gravity.END).also { it.setMargins(0, ctx.dp(8), ctx.dp(8), 0) }); stopBtn = stop
        overlay.addView(eye, FrameLayout.LayoutParams(ctx.dp(48), ctx.dp(48), Gravity.TOP or Gravity.END).also { it.setMargins(0, ctx.dp(12), ctx.dp(80), 0) })
        overlay.isClickable = false; overlay.visibility = View.GONE }
    private fun projectMenu() = ctx.choose("Proyek ${Session.project!!.name}", listOf("Simpan", "Pengaturan & Ekspor", "Memori & Debug", "Aturan & Pustaka", "Fit canvas", "Tutup proyek")) {
        when (it) { 0 -> { Session.save(); ctx.toast("Tersimpan") }; 1 -> host.openSettings(); 2 -> { showSheet("memory"); shell.setState(1) }; 3 -> { composer.rebuild(); tab = 1; showSheet("composer"); shell.setState(1) }; 4 -> scene.fit(); 5 -> host.back() } }

    // ---------------------------------------------------------------- toolbar
    private fun buildTools() { toolBar.removeAllViews()
        val land = shell.land; fun add(v: View) = toolBar.addView(v, if (land) LinearLayout.LayoutParams(ctx.dp(48), ctx.dp(48)) else LinearLayout.LayoutParams(0, ctx.dp(48), 1f))
        when (Session.mode) {
            "edit" -> for ((k, ic, d) in listOf(Triple("select", "ic_select", "Pilih"), Triple("move", "ic_move", "Pindah"), Triple("pan", "ic_hand", "Geser kanvas"), Triple("path", "ic_path", "Gambar path"), Triple("zone", "ic_zone", "Gambar zona"), Triple("relation", "ic_relation", "Gambar relasi"), Triple("demo", "ic_demo", "Demonstrasi")))
                add(ctx.iconBtn(ic, d, Session.tool == k) { if (k == "demo") startDemo() else { Session.tool = k; Session.changed() } })
            "demo" -> { val dm = Session.demo
                add(ctx.iconBtn("ic_playinplace", "Simulasi ${if (dm?.simulate == true) "aktif" else "mati"}", dm?.simulate == true) { dm?.simulate = !(dm?.simulate ?: false); Session.changed() })
                add(ctx.iconBtn("ic_inspector", "Ubah properti (direkam)") { demoProp() })
                add(ctx.iconBtn("ic_eye_off", "Sembunyikan objek (direkam)") { dm?.let { d -> d.userSet("visible", Value.Bool(!((d.inst?.props?.get("visible") as? Value.Bool)?.v ?: true))); Session.changed() } })
                add(ctx.iconBtn("ic_delete", "Hapus objek (direkam)") { Session.demo?.userDestroy(); Session.changed() })
                add(ctx.iconBtn("ic_stop", "Selesai demonstrasi", true) { finishDemo() }); add(ctx.iconBtn("ic_close", "Batal") { Session.endDemo() }) }
        } }
    private fun startDemo() { val n = Session.selection.singleOrNull(); if (n == null) { ctx.toast("Pilih satu entity untuk didemonstrasikan"); return }; Session.startDemo(n); showSheet("demohint"); shell.setState(0) }
    private fun demoProp() { val d = Session.demo ?: return; val e = Session.scene.entity(d.target) ?: return; val ps = e.props.filter { it.key != "pos" }.keys.toList()
        ctx.choose("Properti ${d.target}", ps) { i -> val n = ps[i]; val t = e.props[n]!!.type; ctx.dialogInput("$n : ${t.label}  (mis. ${when (t) { VT.NUM -> "3.5"; VT.BOOL -> "true"; VT.STR -> "\"teks\""; else -> "vec2(1, 2)" }})", d.inst?.props?.get(n)?.show() ?: "") { s ->
            val v = try { Vire.constEval(Vire.parseExpr(s)) } catch (_: Exception) { null }; if (v == null || v.type != t) ctx.toast("Nilai harus bertipe ${t.label}") else { d.userSet(n, v); Session.changed() } } } }
    private fun finishDemo() { val d = Session.demo ?: return; lastDemo = d.finish(); Session.endDemo(); showSheet("suggest"); shell.setState(1) }

    // ---------------------------------------------------------------- gesture spasial
    private fun handleStroke(tool: String, stroke: List<Value.Vec>, target: String?) {
        val tol = ctx.resources.displayMetrics.density / scene.zoom.toDouble()
        val res = Spatial.interpret(tool, stroke, Session.scene, target ?: Session.selection.singleOrNull(), tol)
        when { res.needsTarget -> { val names = Session.scene.entities.map { it.name }; ctx.choose("Pilih entity target path", names) { handleStroke(tool, stroke, names[it]) } }
            res.error != null -> ctx.toast(res.error)
            res.options.size == 1 && tool != "zone" -> applyInterp(res.options[0])
            else -> ctx.choose("Tafsirkan gambar sebagai…", res.options.map { it.label }) { applyInterp(res.options[it]) } } }
    private fun applyInterp(i: Interp) { val c = i.constraint; if (Session.commit("Gambar ${c.name}") { Session.scene.constraints.add(c) }) { Session.selection.clear(); Session.selConstraint = c.name; Session.changed(); ctx.toast("Ditambahkan: ${c.name}") } }

    // ---------------------------------------------------------------- sheet
    private fun onNav(i: Int) { when (i) { 0 -> { showSheet("composer"); if (shell.sheetState == 0) shell.setState(1) }; 1 -> { showSheet("hierarchy"); if (shell.sheetState == 0) shell.setState(1) }; 2 -> { showSheet("inspector"); if (shell.sheetState == 0) shell.setState(1) }; 3 -> host.openAssets(); 4 -> host.openVire() } }
    fun showSheet(k: String) { kind = k; nav.sel = when (k) { "hierarchy" -> 1; "inspector" -> 2; else -> 0 }; renderSheet() }
    private fun renderSheet() {
        val v: View = when (kind) {
            "composer" -> composerHost()
            "hierarchy" -> ctx.hierarchyView(); "inspector" -> ctx.inspectorView(); "scene" -> ctx.sceneListView(); "memory" -> memoryPane()
            "suggest" -> lastDemo?.let { ctx.suggestionView(it, { lastDemo = null; showSheet("composer"); shell.setState(0) }, { r -> composer.load(r, -1); tab = 0; showSheet("composer"); shell.setState(1) }) } ?: composerHost()
            "demohint" -> ctx.emptyState("ic_demo", "Mode demonstrasi", "Ketuk objek, seret, atau ubah properti. Tekan Selesai untuk melihat kandidat rule.")
            "debug" -> ctx.debugView()
            else -> composerHost() }
        sheet.set(v) }
    private fun memoryPane(): View = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(ctx.dp(12), ctx.dp(8), ctx.dp(12), ctx.dp(8)); addView(ctx.header("Memory budget")); addView(MemView(ctx)); addView(ctx.header("Debug")); addView(ctx.toggle("Debug visual saat Play", Session.debug) { Session.debug = it; Session.changed() }) }
    private fun composerHost(): View {
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(ctx.dp(8), 0, ctx.dp(8), 0) }
        val tabs = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        for ((i, l) in listOf("Token", "Aturan", "Vire").withIndex()) tabs.addView(FrameLayout(ctx).apply { background = stateBg("tab_inactive", null, null, "tab_active"); isSelected = tab == i; isClickable = true; contentDescription = "Tab $l"
            addView(ctx.txt(l, 14f, if (tab == i) Theme.text else Theme.text2, tab == i).also { it.gravity = Gravity.CENTER }, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER)); setOnClickListener { tab = i; renderSheet() } }, LinearLayout.LayoutParams(0, ctx.dp(48), 1f).also { it.rightMargin = ctx.dp(4) })
        col.addView(tabs)
        col.addView(when (tab) { 0 -> { (composer.view.parent as? ViewGroup)?.removeView(composer.view); composer.view }
            1 -> ctx.rulesView { i -> composer.load(Session.scene.rules[i], i); tab = 0; renderSheet() }
            else -> vireTab() }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        return col }
    private fun vireTab(): View { val b = Tokens.build(Session.scene, composer.draft); val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(ctx.dp(8), ctx.dp(8), ctx.dp(8), ctx.dp(8)) }
        col.addView(ctx.header("Representasi Vire dari draft token (satu IR)")); col.addView(ctx.txt(b.rule?.let { Vire.print(it) } ?: "// belum lengkap:\n" + b.errors.joinToString("\n") { "// $it" }, 13f, Theme.accentHi, mono = true))
        col.addView(ctx.spacer(12)); col.addView(ctx.button("Buka editor Vire penuh", "secondary", "ic_code") { host.openVire() }); return ScrollView(ctx).apply { addView(col) } }

    // ---------------------------------------------------------------- refresh
    private var lastSig = ""
    fun refresh() {
        val p = Session.project ?: return; val play = Session.mode == "play"
        title.text = (if (play) "▶ " else "") + p.scene.name + ".scene"
        undoB.alpha = if (Session.hist?.canUndo == true) 1f else 0.4f; redoB.alpha = if (Session.hist?.canRedo == true) 1f else 0.4f
        val sig = Session.mode + Session.tool + shell.land + (Session.demo?.simulate ?: "")
        if (sig != lastSig) { lastSig = sig; buildTools() } else for (i in 0 until toolBar.childCount) { val tools = listOf("select", "move", "pan", "path", "zone", "relation", "demo"); if (Session.mode == "edit") toolBar.getChildAt(i).isSelected = tools.getOrNull(i) == Session.tool }
        overlay.visibility = if (play) View.VISIBLE else View.GONE
        if (play && kind != "debug" && kind != "inspector" && kind != "hierarchy" && kind != "composer" && kind != "scene") kind = "debug"
        if (play && lastMode != "play") { kind = "debug"; nav.sel = 0; shell.setState(0) }
        if (!play && lastMode == "play") { shell.playFull = false; kind = "composer"; shell.setState(0) }
        if (Session.mode == "demo" && lastMode != "demo") { showSheetNoRender("demohint") }
        lastMode = Session.mode
        if (sheet.content.findFocus() is EditText) { shell.requestLayout(); return }
        if (kind == "composer" && tab == 0) { composer.refreshPalette(); if (composer.view.parent == null) renderSheet() else composer.rebuild() } else renderSheet()
        shell.requestLayout(); scene.invalidate()
    }
    private var lastMode = "edit"
    private fun showSheetNoRender(k: String) { kind = k }
    fun onBack(): Boolean { when {
        Session.mode == "play" -> Session.stopPlay(); Session.mode == "demo" -> Session.endDemo()
        shell.sheetState > 0 -> shell.setState(0); kind != "composer" -> { showSheet("composer") } else -> return false }; return true }
    fun onConfig() { buildTools(); shell.sheetH = shell.stateHeight(shell.sheetState); shell.requestLayout(); scene.fit() }
}
