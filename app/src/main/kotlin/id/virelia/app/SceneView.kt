package id.virelia.app

import android.content.Context
import android.graphics.*
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import id.virelia.core.*
import kotlin.math.*

/** Scene Canvas: ruang kerja utama. Koordinat objek = ruang scene; zoom/pan hanya mengubah kamera. Mode: edit, demo, play. */
class SceneView(ctx: Context) : View(ctx), SensorEventListener {
    var zoom = 1f; var panX = 0f; var panY = 0f; private var fitted = false
    private var ew: World? = null; private var ewRev = -1
    private val inp = InputState(); private val pointers = HashMap<Int, Value.Vec>(); private var joyPtr = -1
    private val handler = Handler(Looper.getMainLooper()); private var last = 0L; private var looping = false
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val np = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
    private val textP = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.SANS_SERIF }
    private val density = ctx.resources.displayMetrics.density
    private var sm: SensorManager? = null
    var onStroke: ((String, List<Value.Vec>) -> Unit)? = null

    // ---- state gesture
    private enum class G { NONE, ENT, MARQ, PAN, STROKE, NODE, RESIZE, ROTATE, DEMO }
    private var g = G.NONE; private var downX = 0f; private var downY = 0f; private var curX = 0f; private var curY = 0f; private var moved = false
    private var pinching = false; private var ignore = false; private var pd = 1f; private var pz = 1f; private var pmx = 0f; private var pmy = 0f; private var ppx = 0f; private var ppy = 0f
    private val startPos = HashMap<String, Value.Vec>(); private var startSize: Value.Vec? = null; private var startRot = 0.0
    private val stroke = ArrayList<Value.Vec>(); private var nodeIdx = -1; private var nodeBackup: List<Value.Vec>? = null; private var nodeRadius = 0.0
    private var hits: List<Inst> = emptyList(); private var longFired = false
    private var demoStart: Value.Vec? = null
    private val longPress = Runnable { if (g == G.ENT && !moved && Session.tool == "select" && hits.size > 1) { longFired = true; performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val cur = Session.selection.firstOrNull(); val i = hits.indexOfFirst { it.def.name == cur }; val nx = hits[(i + 1) % hits.size].def.name
        Session.selection.clear(); Session.selection.add(nx); Session.selConstraint = null; Session.changed() } }

    init { Session.on { ensureLoop(); invalidate() }; isFocusable = true }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); ensureLoop() }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); looping = false; unregisterSensor() }

    fun world(): World = when (Session.mode) {
        "play" -> Session.world ?: editWorld()
        "demo" -> Session.demo?.world ?: editWorld()
        else -> editWorld() }
    private fun editWorld(): World { if (ew == null || ewRev != Session.rev) { ew = World(Session.scene); ewRev = Session.rev }; return ew!! }
    private fun dirty() { ewRev = -1; invalidate() }
    fun fit() { val sc = Session.scene; if (width == 0) return; zoom = min(width / sc.w.toFloat(), height / sc.h.toFloat()) * 0.94f; panX = (width - sc.w.toFloat() * zoom) / 2; panY = (height - sc.h.toFloat() * zoom) / 2; fitted = true; invalidate() }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { if (!fitted || ow == 0) fit() }
    fun sx(x: Double) = panX + x.toFloat() * zoom; fun sy(y: Double) = panY + y.toFloat() * zoom
    fun tx(x: Float) = ((x - panX) / zoom).toDouble(); fun ty(y: Float) = ((y - panY) / zoom).toDouble()
    private val tol: Double get() = (density / zoom).toDouble()

    // ---------------------------------------------------------------- loop (runtime & simulasi demo)
    private fun ensureLoop() {
        val need = Session.mode == "play" || (Session.mode == "demo" && Session.demo?.simulate == true)
        if (need && !looping) { looping = true; last = System.nanoTime(); handler.post(tick); if (Session.mode == "play") registerSensor() }
        if (!need) { looping = false; unregisterSensor() }
    }
    private val tick = object : Runnable { override fun run() {
        if (!looping || !isAttachedToWindow) return
        val now = System.nanoTime(); val dt = (now - last) / 1e9; last = now
        if (Session.mode == "play") { val w = Session.world; if (w != null && !Session.debugPaused) { w.update(dt, inp); if (w.sounds.isNotEmpty()) { w.sounds.toList().forEach { Audio.play(it) }; w.sounds.clear() } } }
        else if (Session.mode == "demo") { val d = Session.demo; if (d != null && d.simulate) d.world.update(dt, InputState()) }
        invalidate(); postOnAnimation(this) } }
    private fun registerSensor() { sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager; sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sm?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) } }
    private fun unregisterSensor() { sm?.unregisterListener(this); sm = null }
    override fun onSensorChanged(e: SensorEvent) { inp.tilt = Value.Vec((-e.values[0] / 9.81).coerceIn(-1.0, 1.0), (e.values[1] / 9.81).coerceIn(-1.0, 1.0)) }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    // ---------------------------------------------------------------- render
    override fun onDraw(c: Canvas) {
        if (Session.project == null) return
        val sc = Session.scene; val w = world(); val mode = Session.mode
        c.drawColor(Theme.inset)
        // area scene
        p.style = Paint.Style.FILL; p.color = Theme.bg; p.shader = null
        val x0 = sx(0.0); val y0 = sy(0.0); val x1 = sx(sc.w); val y1 = sy(sc.h)
        c.drawRect(x0, y0, x1, y1, p)
        if (mode != "play") drawGrid(c, sc)
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dpf(1f); p.color = Theme.border; c.drawRect(x0, y0, x1, y1, p)
        c.save(); c.clipRect(x0, y0, x1, y1)
        drawConstraints(c, sc, w, mode)
        drawEntities(c, w, mode)
        if (mode == "play" && Session.debug) drawDebug(c, w)
        c.restore()
        if (mode == "edit") drawGizmos(c, w, sc)
        if (g == G.STROKE && stroke.size > 1) { p.style = Paint.Style.STROKE; p.strokeWidth = context.dpf(3f); p.color = Theme.accentHi; p.pathEffect = null; val path = Path(); stroke.forEachIndexed { i, v -> if (i == 0) path.moveTo(sx(v.x), sy(v.y)) else path.lineTo(sx(v.x), sy(v.y)) }; c.drawPath(path, p) }
        if (g == G.MARQ) { p.style = Paint.Style.STROKE; p.strokeWidth = context.dpf(1.5f); p.color = Theme.accent; p.pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f); c.drawRect(min(downX, curX), min(downY, curY), max(downX, curX), max(downY, curY), p); p.pathEffect = null }
        if (mode == "demo") { Atlas.draw(c, "demo_frame", 0, 0, width, height); val l = context.dp(12); val t = context.dp(12); Atlas.draw(c, "rec_pill", l, t, l + context.dp(84), t + context.dp(32))
            Atlas.drawAt(c, "rec_dot", (l + context.dp(20)).toFloat(), (t + context.dp(16)).toFloat()); textP.color = Theme.text; textP.textSize = context.dpf(13f) * 1f; textP.isFakeBoldText = true; c.drawText("REC", (l + context.dp(36)).toFloat(), (t + context.dp(21)).toFloat(), textP) }
        if (mode == "play") drawJoystick(c, sc)
    }
    private fun drawGrid(c: Canvas, sc: Scene) {
        var step = 20.0; while (step * zoom < context.dpf(24f)) step *= 5
        val (gw, gh) = Atlas.size("grid_tile"); var gx = 0.0
        while (gx <= sc.w) { var gy = 0.0; while (gy <= sc.h) { Atlas.drawAt(c, "grid_tile", sx(gx), sy(gy)); gy += step }; gx += step }
    }
    private fun drawConstraints(c: Canvas, sc: Scene, w: World, mode: String) {
        for (k in sc.constraints) { val sel = k.name == Session.selConstraint && mode == "edit"
            when (k) {
                is Constraint.ZoneC -> { val path = poly(k.pts); p.style = Paint.Style.FILL; p.shader = Atlas.shader("zone_" + k.kind); p.alpha = if (mode == "play") 70 else 150; c.drawPath(path, p); p.shader = null; p.alpha = 255
                    p.style = Paint.Style.STROKE; p.strokeWidth = context.dpf(if (sel) 3f else 1.5f); p.color = zoneColor(k.kind); c.drawPath(path, p)
                    if (mode != "play") { textP.color = zoneColor(k.kind); textP.textSize = context.dpf(12f); val f = k.pts.first(); c.drawText(k.name, sx(f.x), sy(f.y) - context.dpf(4f), textP) } }
                is Constraint.DetectC -> { val e = w.inst(k.entity) ?: continue; val t = w.wt(e); p.style = Paint.Style.FILL; p.shader = Atlas.shader("zone_detect"); p.alpha = if (mode == "play") 50 else 110; c.drawCircle(sx(t.x), sy(t.y), k.radius.toFloat() * zoom, p); p.shader = null; p.alpha = 255
                    p.style = Paint.Style.STROKE; p.strokeWidth = context.dpf(if (sel) 3f else 1.5f); p.color = Theme.warning; p.pathEffect = DashPathEffect(floatArrayOf(14f, 8f), 0f); c.drawCircle(sx(t.x), sy(t.y), k.radius.toFloat() * zoom, p); p.pathEffect = null }
                is Constraint.PathC -> if (mode != "play") { p.style = Paint.Style.STROKE; p.strokeWidth = context.dpf(if (sel) 3.5f else 2f); p.color = Theme.accent; p.pathEffect = DashPathEffect(floatArrayOf(16f, 10f), 0f); c.drawPath(poly(k.pts, false), p); p.pathEffect = null
                    k.pts.forEachIndexed { i, v -> Atlas.drawAt(c, if (sel && i == nodeIdx) "node_path_sel" else "node_path", sx(v.x), sy(v.y)) } }
                is Constraint.RelationC -> if (mode != "play") { val a = w.inst(k.from) ?: continue; val b = w.inst(k.to) ?: continue; val ta = w.wt(a); val tb = w.wt(b)
                    p.style = Paint.Style.STROKE; p.strokeWidth = context.dpf(if (sel) 3.5f else 2f); p.color = Theme.relation; p.pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f); c.drawLine(sx(ta.x), sy(ta.y), sx(tb.x), sy(tb.y), p); p.pathEffect = null
                    val ang = Math.toDegrees(atan2((tb.y - ta.y), (tb.x - ta.x))).toFloat(); val mx = (sx(ta.x) + sx(tb.x)) / 2; val my = (sy(ta.y) + sy(tb.y)) / 2
                    c.save(); c.translate(mx, my); c.rotate(ang); Atlas.drawAt(c, "arrow_head", 0f, 0f); c.restore() }
            } }
    }
    private fun zoneColor(k: String) = when (k) { "hazard" -> Theme.danger; "safe" -> Theme.success; else -> Theme.info }
    private fun poly(pts: List<Value.Vec>, close: Boolean = true): Path { val path = Path(); pts.forEachIndexed { i, v -> if (i == 0) path.moveTo(sx(v.x), sy(v.y)) else path.lineTo(sx(v.x), sy(v.y)) }; if (close) path.close(); return path }

    private fun drawEntities(c: Canvas, w: World, mode: String) {
        val list = w.all().filter { mode != "play" || w.visible(it) }.sortedWith(compareBy({ it.def.layer }, { World.handleIndex(it.handle) }))
        var lastPage: Bitmap? = null
        for (e in list) {
            val t = w.wt(e); val vis = w.visible(e); val hw = (e.def.size.x * abs(t.sx) * zoom / 2).toFloat(); val hh = (e.def.size.y * abs(t.sy) * zoom / 2).toFloat()
            c.save(); c.translate(sx(t.x), sy(t.y)); c.rotate(t.rot.toFloat())
            val spr = Assets.sprite(e.def.sprite); val dst = RectF(-hw, -hh, hw, hh)
            np.alpha = if (vis) 255 else 80
            if (spr != null) { c.drawBitmap(spr.first, spr.second, dst, np); lastPage = spr.first }
            else { p.style = Paint.Style.FILL; p.shader = null; p.color = try { Color.parseColor(e.def.color) } catch (_: Exception) { Theme.info }; p.alpha = if (vis) 255 else 80; c.drawRect(dst, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = context.dpf(2f); p.color = Theme.ink; p.alpha = if (vis) 255 else 80; c.drawRect(dst, p); p.alpha = 255 }
            c.restore()
            if (mode != "play") { textP.color = Theme.text; textP.textSize = context.dpf(12f); textP.textAlign = Paint.Align.CENTER; c.drawText(e.def.name, sx(t.x), sy(t.y) + hh + context.dpf(14f), textP); textP.textAlign = Paint.Align.LEFT }
        }
        np.alpha = 255
    }
    private fun drawDebug(c: Canvas, w: World) {
        textP.textSize = context.dpf(12f); val hot = HashSet<String>()
        w.rules.forEachIndexed { i, r -> if (w.ruleFired[i] >= 0 && w.frame - w.ruleFired[i] < 20) { refs(r).forEach { hot.add(it) } } }
        for (e in w.all()) { val t = w.wt(e); val b = w.bounds(e)
            if (e.def.name in hot) { p.style = Paint.Style.STROKE; p.strokeWidth = context.dpf(3f); p.color = Theme.warning; c.drawRect(sx(b.x0) - 4, sy(b.y0) - 4, sx(b.x1) + 4, sy(b.y1) + 4, p) }
            val sb = StringBuilder(e.def.name); e.props.entries.filter { it.key != "scale" && it.key != "visible" && it.key != "rot" }.take(3).forEach { sb.append("\n${it.key}=${it.value.show().removePrefix("vec2")}") }
            textP.color = Theme.accentHi; sb.lines().forEachIndexed { i, s -> c.drawText(s, sx(b.x1) + 6, sy(b.y0) + context.dpf(12f) * (i + 1), textP) } }
    }
    private fun refs(r: Rule): Set<String> { val s = HashSet<String>()
        fun walk(e: Expr) { when (e) { is Expr.Ref -> s.add(e.entity); is Expr.Bin -> { walk(e.l); walk(e.r) }; is Expr.Un -> walk(e.e); is Expr.Call -> e.args.forEach { walk(it) }; else -> {} } }
        (r.trigger as? Trigger.When)?.let { walk(it.cond) }; r.actions.forEach { a -> when (a) { is Stmt.Assign -> { s.add(a.target.entity); walk(a.value) }; is Stmt.Act -> a.args.forEach { walk(it) } } }; return s }
    private fun drawGizmos(c: Canvas, w: World, sc: Scene) {
        val sel = Session.selection.mapNotNull { w.inst(it) }
        for (e in sel) { val b = w.bounds(e); val l = sx(b.x0); val t = sy(b.y0); val r = sx(b.x1); val bt = sy(b.y1)
            p.style = Paint.Style.STROKE; p.strokeWidth = context.dpf(1.5f); p.color = Theme.accent; p.pathEffect = DashPathEffect(floatArrayOf(10f, 6f), 0f); c.drawRect(l, t, r, bt, p); p.pathEffect = null
            if (sel.size == 1) { for ((x, y) in listOf(l to t, r to t, l to bt, r to bt)) Atlas.drawAt(c, "handle_corner", x, y)
                Atlas.drawAt(c, "handle_rotate", (l + r) / 2, t - context.dpf(32f)); p.strokeWidth = context.dpf(1f); c.drawLine((l + r) / 2, t, (l + r) / 2, t - context.dpf(28f), p)
                val tt = w.wt(e); Atlas.drawAt(c, "pivot_cross", sx(tt.x), sy(tt.y)) } }
        val k = Session.selConstraint?.let { sc.constraint(it) }
        if (k is Constraint.DetectC) { val e = w.inst(k.entity); if (e != null) { val t = w.wt(e); Atlas.drawAt(c, "handle_edge", sx(t.x + k.radius), sy(t.y)) } }
    }
    private fun joyCenter() = PointF(context.dpf(84f), height - context.dpf(110f))
    private fun drawJoystick(c: Canvas, sc: Scene) { if (!sc.joystick) return; val j = joyCenter(); Atlas.drawAt(c, "joystick_base", j.x, j.y)
        Atlas.drawAt(c, "joystick_knob", j.x + inp.joystick.x.toFloat() * context.dpf(40f), j.y + inp.joystick.y.toFloat() * context.dpf(40f)) }

    // ---------------------------------------------------------------- sentuhan
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (Session.mode == "play") return playTouch(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { ignore = false; pinching = false; down(e.x, e.y) }
            MotionEvent.ACTION_POINTER_DOWN -> { if (e.pointerCount == 2) { cancelGesture(); pinching = true; ignore = true
                pd = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)); pz = zoom; pmx = (e.getX(0) + e.getX(1)) / 2; pmy = (e.getY(0) + e.getY(1)) / 2; ppx = panX; ppy = panY } }
            MotionEvent.ACTION_MOVE -> { if (pinching && e.pointerCount >= 2) { val d = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)); val mx = (e.getX(0) + e.getX(1)) / 2; val my = (e.getY(0) + e.getY(1)) / 2
                val nz = (pz * d / max(pd, 1f)).coerceIn(0.15f, 12f); val sxp = (pmx - ppx) / pz; val syp = (pmy - ppy) / pz   // titik scene di bawah jari
                zoom = nz; panX = mx - sxp * nz; panY = my - syp * nz; invalidate() } else if (!ignore) move(e.x, e.y) }
            MotionEvent.ACTION_POINTER_UP -> { if (e.pointerCount <= 2) pinching = false }
            MotionEvent.ACTION_UP -> { if (!ignore) up(e.x, e.y); pinching = false; ignore = false }
            MotionEvent.ACTION_CANCEL -> { cancelGesture(); pinching = false; ignore = false }
        }
        return true
    }
    private fun cancelGesture() { handler.removeCallbacks(longPress)
        if (g == G.ENT) { restoreStarts() } ; if (g == G.NODE) restoreNode(); if (g == G.RESIZE || g == G.ROTATE) restoreXform()
        if (g == G.DEMO) Session.demo?.let { d -> demoStart?.let { s -> d.inst?.props?.set("pos", s) } }
        g = G.NONE; stroke.clear(); dirty() }

    private fun single(): EntityDef? = Session.selection.singleOrNull()?.let { Session.scene.entity(it) }
    private fun down(x: Float, y: Float) {
        downX = x; downY = y; curX = x; curY = y; moved = false; longFired = false
        val w = world(); val sp = Value.Vec(tx(x), ty(y)); val sc = Session.scene
        if (Session.mode == "demo") { val d = Session.demo ?: return; val t = d.inst
            if (t != null && w.bounds(t).contains(sp.x, sp.y)) { g = G.DEMO; demoStart = t.props["pos"] as? Value.Vec } else g = G.PAN; return }
        val tool = Session.tool
        if (tool == "pan") { g = G.PAN; return }
        // handle constraint terpilih
        val k = Session.selConstraint?.let { sc.constraint(it) }
        if (k != null && (tool != "select" && tool != "move" || true)) {
            val r = context.dpf(26f)
            val pts = when (k) { is Constraint.PathC -> k.pts; is Constraint.ZoneC -> k.pts; else -> null }
            if (pts != null) { val i = pts.indexOfFirst { hypot(sx(it.x) - x, sy(it.y) - y) < r }; if (i >= 0) { g = G.NODE; nodeIdx = i; nodeBackup = pts.map { it }; return } }
            if (k is Constraint.DetectC) { val e = w.inst(k.entity); if (e != null) { val t = w.wt(e); if (hypot(sx(t.x + k.radius) - x, sy(t.y) - y) < r) { g = G.NODE; nodeIdx = -2; nodeRadius = k.radius; return } } }
        }
        if (tool == "path" || tool == "zone" || tool == "relation") { g = G.STROKE; stroke.clear(); stroke.add(sp); return }
        // gizmo entity tunggal
        val se = single()?.let { w.inst(it.name) }
        if (se != null) { val b = w.bounds(se); val r = context.dpf(26f)
            if (hypot((sx(b.x0 + b.x1) / 2) - x, sy(b.y0) - context.dpf(32f) - y) < r) { g = G.ROTATE; startRot = (se.def.props["rot"]?.default as? Value.Num)?.v ?: 0.0; return }
            if (listOf(sx(b.x0) to sy(b.y0), sx(b.x1) to sy(b.y0), sx(b.x0) to sy(b.y1), sx(b.x1) to sy(b.y1)).any { hypot(it.first - x, it.second - y) < r }) { g = G.RESIZE; startSize = se.def.size; return } }
        hits = w.hitAll(sp.x, sp.y)
        if (hits.isNotEmpty()) {
            val name = if (tool == "select" && Session.selection.any { s -> hits.any { it.def.name == s } }) Session.selection.first { s -> hits.any { it.def.name == s } } else hits[0].def.name
            if (name !in Session.selection) { Session.selection.clear(); Session.selection.add(name); Session.selConstraint = null; Session.changed() }
            g = G.ENT; startPos.clear(); for (n in Session.selection) sc.entity(n)?.let { startPos[n] = it.props["pos"]!!.default as Value.Vec }
            if (tool == "select") handler.postDelayed(longPress, 450)
        } else if (tool == "select") g = G.MARQ else g = G.PAN
    }
    private fun move(x: Float, y: Float) {
        val dx = x - curX; val dy = y - curY; curX = x; curY = y
        if (!moved && hypot(x - downX, y - downY) > context.dpf(8f)) { moved = true; handler.removeCallbacks(longPress) }
        if (!moved) return
        val sc = Session.scene; val w = world()
        when (g) {
            G.PAN -> { panX += dx; panY += dy; invalidate() }
            G.ENT -> { if (longFired) return; val ddx = (x - downX) / zoom.toDouble(); val ddy = (y - downY) / zoom.toDouble()
                for ((n, s) in startPos) { val d = sc.entity(n) ?: continue; val par = d.parent?.let { w.inst(it) }?.let { w.wt(it) }
                    d.props["pos"]!!.default = Value.Vec(round1(s.x + ddx / (par?.sx ?: 1.0)), round1(s.y + ddy / (par?.sy ?: 1.0))) }; dirty() }
            G.MARQ -> invalidate()
            G.STROKE -> { stroke.add(Value.Vec(tx(x), ty(y))); invalidate() }
            G.NODE -> { val k = Session.selConstraint?.let { sc.constraint(it) }; val sp = Value.Vec(round1(tx(x)), round1(ty(y)))
                when (k) { is Constraint.PathC -> if (nodeIdx >= 0) k.pts[nodeIdx] = sp; is Constraint.ZoneC -> if (nodeIdx >= 0) k.pts[nodeIdx] = sp
                    is Constraint.DetectC -> { val e = w.inst(k.entity); if (e != null) { val t = w.wt(e); k.radius = max(8.0, round1(hypot(tx(x) - t.x, ty(y) - t.y))) } }; else -> {} }; dirty() }
            G.RESIZE -> { val d = single() ?: return; val se = w.inst(d.name) ?: return; val t = w.wt(se); d.size = Value.Vec(max(8.0, round1(abs(tx(x) - t.x) * 2 / abs(t.sx))), max(8.0, round1(abs(ty(y) - t.y) * 2 / abs(t.sy)))); dirty() }
            G.ROTATE -> { val d = single() ?: return; val se = w.inst(d.name) ?: return; val t = w.wt(se); val a = Math.toDegrees(atan2(ty(y) - t.y, tx(x) - t.x)) + 90
                d.props["rot"]!!.default = Value.Num(round1((a + 360) % 360)); dirty() }
            G.DEMO -> { val d = Session.demo ?: return; d.inst?.props?.set("pos", Value.Vec(round1(tx(x)), round1(ty(y)))); invalidate() }
            else -> {}
        }
    }
    private fun round1(v: Double) = Math.round(v * 10) / 10.0
    private fun up(x: Float, y: Float) {
        handler.removeCallbacks(longPress); val sc = Session.scene; val gg = g; g = G.NONE
        when (gg) {
            G.ENT -> { if (moved && !longFired) { val fin = startPos.keys.associateWith { sc.entity(it)!!.props["pos"]!!.default as Value.Vec }; restoreStarts()
                Session.commit(if (fin.size > 1) "Pindah ${fin.size} objek" else "Pindah ${fin.keys.first()}") { for ((n, v) in fin) sc.entity(n)!!.props["pos"]!!.default = v } } else if (!moved) dirty() }
            G.MARQ -> { if (moved) { val l = tx(min(downX, x)); val r = tx(max(downX, x)); val t = ty(min(downY, y)); val b = ty(max(downY, y)); val w = world()
                Session.selection.clear(); w.all().filter { w.visible(it) }.forEach { val tt = w.wt(it); if (tt.x in l..r && tt.y in t..b) Session.selection.add(it.def.name) }; Session.selConstraint = null }
                else { Session.selection.clear(); val k = Spatial.pick(sc, Value.Vec(tx(x), ty(y)), tol); Session.selConstraint = k?.name }; Session.changed() }
            G.STROKE -> { if (!moved || stroke.size < 3) { val k = Spatial.pick(sc, Value.Vec(tx(x), ty(y)), tol); Session.selConstraint = if (k?.name == Session.selConstraint) null else k?.name; Session.changed() }
                else onStroke?.invoke(Session.tool, stroke.toList()); stroke.clear(); invalidate() }
            G.NODE -> { val k = Session.selConstraint?.let { sc.constraint(it) }
                if (moved && k != null) { val fp = when (k) { is Constraint.PathC -> k.pts.toList(); is Constraint.ZoneC -> k.pts.toList(); else -> null }; val fr = (k as? Constraint.DetectC)?.radius; restoreNode()
                    Session.commit("Edit ${k.name}") { when (k) { is Constraint.PathC -> { k.pts.clear(); k.pts.addAll(fp!!) }; is Constraint.ZoneC -> { k.pts.clear(); k.pts.addAll(fp!!) }; is Constraint.DetectC -> k.radius = fr!!; else -> {} } } } else dirty(); nodeIdx = -1 }
            G.RESIZE, G.ROTATE -> { val d = single(); if (moved && d != null) { val ns = d.size; val nr = d.props["rot"]!!.default; restoreXform(); Session.commit(if (gg == G.RESIZE) "Ubah ukuran ${d.name}" else "Putar ${d.name}") { if (gg == G.RESIZE) d.size = ns else d.props["rot"]!!.default = nr } } else dirty() }
            G.DEMO -> { val d = Session.demo; if (d != null) { if (moved) { val fin = d.inst?.props?.get("pos") as? Value.Vec; demoStart?.let { s -> d.inst?.props?.set("pos", s) }; if (fin != null) d.userMove(fin) } else d.userTap(); Session.changed() } }
            else -> {}
        }
    }
    private fun restoreStarts() { val sc = Session.scene; for ((n, s) in startPos) sc.entity(n)?.props?.get("pos")?.default = s; dirty() }
    private fun restoreNode() { val k = Session.selConstraint?.let { Session.scene.constraint(it) }; val b = nodeBackup
        when (k) { is Constraint.PathC -> if (b != null) { k.pts.clear(); k.pts.addAll(b) }; is Constraint.ZoneC -> if (b != null) { k.pts.clear(); k.pts.addAll(b) }; is Constraint.DetectC -> if (nodeIdx == -2) k.radius = nodeRadius; else -> {} }; dirty() }
    private fun restoreXform() { val d = single() ?: return; startSize?.let { d.size = it }; d.props["rot"]!!.default = Value.Num(startRot); dirty() }

    // ---------------------------------------------------------------- input gameplay (terpisah dari gesture editor)
    private fun playTouch(e: MotionEvent): Boolean {
        val sc = Session.scene; val j = joyCenter()
        fun upd() { inp.down.clear(); inp.down.addAll(pointers.values) }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> { val i = e.actionIndex; val id = e.getPointerId(i); val x = e.getX(i); val y = e.getY(i)
                if (sc.joystick && joyPtr < 0 && hypot(x - j.x, y - j.y) < context.dpf(72f)) { joyPtr = id; joy(x, y) } else { val v = Value.Vec(tx(x), ty(y)); pointers[id] = v; inp.taps.add(v); upd() } }
            MotionEvent.ACTION_MOVE -> { for (i in 0 until e.pointerCount) { val id = e.getPointerId(i); if (id == joyPtr) joy(e.getX(i), e.getY(i)) else if (pointers.containsKey(id)) pointers[id] = Value.Vec(tx(e.getX(i)), ty(e.getY(i))) }; upd() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> { val id = e.getPointerId(e.actionIndex); if (id == joyPtr) { joyPtr = -1; inp.joystick = Value.Vec(0.0, 0.0) } else pointers.remove(id); upd() }
            MotionEvent.ACTION_CANCEL -> { pointers.clear(); joyPtr = -1; inp.joystick = Value.Vec(0.0, 0.0); upd() }
        }
        return true
    }
    private fun joy(x: Float, y: Float) { val j = joyCenter(); var dx = (x - j.x) / context.dpf(40f); var dy = (y - j.y) / context.dpf(40f); val l = hypot(dx, dy); if (l > 1) { dx /= l; dy /= l }; inp.joystick = Value.Vec(dx.toDouble(), dy.toDouble()) }
}
