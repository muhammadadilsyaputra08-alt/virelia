package id.virelia.core

import kotlin.math.*

class InputState {
    val taps = ArrayList<Value.Vec>()      // sentuhan baru pada frame ini (ruang scene)
    val down = ArrayList<Value.Vec>()      // sentuhan yang sedang ditekan
    var joystick = Value.Vec(0.0, 0.0)
    var tilt = Value.Vec(0.0, 0.0)
}
data class Change(val entity: String, val prop: String, val old: Value, val new: Value, val user: Boolean)
class Box(val x0: Double, val y0: Double, val x1: Double, val y1: Double) {
    fun contains(x: Double, y: Double) = x in x0..x1 && y in y0..y1
    fun overlaps(o: Box, m: Double = 0.0) = x0 - m < o.x1 && x1 + m > o.x0 && y0 - m < o.y1 && y1 + m > o.y0
    val cx get() = (x0 + x1) / 2; val cy get() = (y0 + y1) / 2
}
class WT(val x: Double, val y: Double, val rot: Double, val sx: Double, val sy: Double)

/** Entity runtime: handle bergenerasi (index + generation) agar referensi usang tidak valid. */
class Inst(val def: EntityDef, val handle: Long) {
    val props = HashMap<String, Value>(); var alive = true; var parent: Inst? = null
}
class Tween(val inst: Inst, val prop: String, val comp: String?, val from: Value, val to: Value, val dur: Double, var t: Double = 0.0)

/** World = ECS + interpreter. Preview, Play-in-Place, dan build final memakai kelas yang sama (Preview = Runtime). */
class World(val scene: Scene) {
    companion object { const val DT = 1.0 / 60.0
        fun handleIndex(h: Long) = (h and 0xffffffffL).toInt(); fun handleGen(h: Long) = (h shr 32).toInt() }
    private val slots = ArrayList<Inst?>(); private val gens = ArrayList<Int>(); private val free = ArrayDeque<Int>()
    private val byName = HashMap<String, Long>()
    var frame = 0L; var time = 0.0
    private var acc = 0.0; private var started = false
    val rules = scene.rules
    private val timers = DoubleArray(rules.size)
    val ruleCond = arrayOfNulls<Boolean>(rules.size)        // debug: nilai kondisi terakhir
    val ruleFired = LongArray(rules.size) { -1 }           // debug: frame terakhir rule dieksekusi
    val ruleError = arrayOfNulls<String>(rules.size)
    private val pathIdx = HashMap<String, Int>()
    val tweens = ArrayList<Tween>()
    val sounds = ArrayList<String>()
    var listener: ((Change) -> Unit)? = null
    var input = InputState(); private set
    private var tapNow: List<Value.Vec> = emptyList()
    var userMode = false      // true saat perubahan berasal dari tangan pengguna (demonstrasi)

    init {
        for (d in scene.entities) spawn(d)
        for (i in scene.entities) i.parent?.let { p -> inst(i.name)?.parent = inst(p) }
    }

    fun spawn(d: EntityDef): Long {
        val idx = if (free.isNotEmpty()) free.removeFirst() else { slots.add(null); gens.add(0); slots.size - 1 }
        val h = (gens[idx].toLong() shl 32) or idx.toLong()
        val i = Inst(d, h); for ((k, p) in d.props) i.props[k] = p.default
        slots[idx] = i; byName[d.name] = h; return h
    }
    fun get(h: Long): Inst? { val i = handleIndex(h); return if (i in slots.indices && gens[i] == handleGen(h)) slots[i] else null }
    fun inst(name: String): Inst? = byName[name]?.let { get(it) }
    fun destroy(i: Inst) { if (!i.alive) return; i.alive = false; val idx = handleIndex(i.handle); if (get(i.handle) === i) { slots[idx] = null; gens[idx] = gens[idx] + 1; free.addLast(idx); byName.remove(i.def.name) }
        emit(Change(i.def.name, "alive", Value.Bool(true), Value.Bool(false), userMode)) }
    fun all(): List<Inst> = slots.filterNotNull()
    fun aliveCount() = slots.count { it != null }

    // ------------------------------------------------------------ transform hierarkis
    fun wt(i: Inst, depth: Int = 0): WT {
        val p = (i.props["pos"] as? Value.Vec) ?: Value.Vec(0.0, 0.0); val r = (i.props["rot"] as? Value.Num)?.v ?: 0.0; val s = (i.props["scale"] as? Value.Vec) ?: Value.Vec(1.0, 1.0)
        val par = i.parent
        if (par == null || !par.alive || depth > 32) return WT(p.x, p.y, r, s.x, s.y)
        val pw = wt(par, depth + 1); val a = Math.toRadians(pw.rot); val lx = p.x * pw.sx; val ly = p.y * pw.sy
        return WT(pw.x + lx * cos(a) - ly * sin(a), pw.y + lx * sin(a) + ly * cos(a), pw.rot + r, pw.sx * s.x, pw.sy * s.y)
    }
    fun bounds(i: Inst): Box { val w = wt(i); val hw = i.def.size.x * abs(w.sx) / 2; val hh = i.def.size.y * abs(w.sy) / 2; return Box(w.x - hw, w.y - hh, w.x + hw, w.y + hh) }
    fun visible(i: Inst) = i.alive && (i.props["visible"] as? Value.Bool)?.v != false
    fun hit(x: Double, y: Double): Inst? = all().filter { visible(it) && bounds(it).contains(x, y) }.maxWithOrNull(compareBy({ it.def.layer }, { handleIndex(it.handle) }))
    fun hitAll(x: Double, y: Double): List<Inst> = all().filter { visible(it) && bounds(it).contains(x, y) }.sortedWith(compareByDescending<Inst> { it.def.layer }.thenByDescending { handleIndex(it.handle) })

    // ------------------------------------------------------------ evaluasi
    private fun emit(c: Change) { listener?.invoke(c) }
    fun get(i: Inst, prop: String, comp: String? = null): Value {
        val v = i.props[prop] ?: return Value.Num(0.0)
        if (comp == null || v !is Value.Vec) return v
        return Value.Num(if (comp == "x") v.x else v.y)
    }
    fun set(i: Inst, prop: String, comp: String?, nv: Value, user: Boolean = userMode) {
        if (!i.alive) return
        val old = i.props[prop] ?: return
        val value: Value = if (comp != null && old is Value.Vec && nv is Value.Num) (if (comp == "x") Value.Vec(nv.v, old.y) else Value.Vec(old.x, nv.v)) else nv
        if (value.type != old.type) return
        if (value == old) return
        i.props[prop] = value; listener?.invoke(Change(i.def.name, if (comp != null) "$prop.$comp" else prop, old, value, user))
    }

    fun eval(e: Expr): Value = when (e) {
        is Expr.Lit -> e.v
        is Expr.Ref -> evalRef(e)
        is Expr.Un -> { val v = eval(e.e); if (e.op == "not") Value.Bool(!((v as? Value.Bool)?.v ?: false)) else when (v) { is Value.Num -> Value.Num(-v.v); is Value.Vec -> Value.Vec(-v.x, -v.y); else -> v } }
        is Expr.Bin -> bin(e.op, e)
        is Expr.Call -> call(e)
    }
    fun evalRef(r: Expr.Ref): Value {
        when (r.entity) {
            "input" -> return when (r.path.firstOrNull()) { "joystick" -> sub(input.joystick, r.path); "tilt" -> sub(input.tilt, r.path)
                "pos" -> sub(input.down.firstOrNull() ?: tapNow.firstOrNull() ?: Value.Vec(0.0, 0.0), r.path); "down" -> Value.Bool(input.down.isNotEmpty()); else -> Value.Num(0.0) }
            "time" -> return Value.Num(when (r.path.firstOrNull()) { "t" -> time; "dt" -> DT; "frame" -> frame.toDouble(); else -> 0.0 })
        }
        val i = inst(r.entity) ?: run { val d = scene.entity(r.entity); val pv = d?.props?.get(r.path.firstOrNull() ?: "")?.default ?: Value.Num(0.0); return sub(pv, r.path) }
        return sub(i.props[r.path.firstOrNull() ?: ""] ?: Value.Num(0.0), r.path)
    }
    private fun sub(v: Value, path: List<String>): Value = if (path.size >= 2 && v is Value.Vec) Value.Num(if (path[1] == "x") v.x else v.y) else v
    private fun num(v: Value) = (v as? Value.Num)?.v ?: 0.0

    private fun bin(op: String, e: Expr.Bin): Value {
        if (op == "and") return Value.Bool((eval(e.l) as? Value.Bool)?.v == true && (eval(e.r) as? Value.Bool)?.v == true)
        if (op == "or") return Value.Bool((eval(e.l) as? Value.Bool)?.v == true || (eval(e.r) as? Value.Bool)?.v == true)
        return binV(op, eval(e.l), eval(e.r))
    }
    fun binV(op: String, a: Value, b: Value): Value {
        if (op == "==" || op == "!=") { val eq = when { a is Value.Num && b is Value.Num -> abs(a.v - b.v) < 1e-9; a is Value.Vec && b is Value.Vec -> abs(a.x - b.x) < 1e-9 && abs(a.y - b.y) < 1e-9; else -> a == b }
            return Value.Bool(if (op == "==") eq else !eq) }
        return when {
            a is Value.Num && b is Value.Num -> when (op) { "+" -> Value.Num(a.v + b.v); "-" -> Value.Num(a.v - b.v); "*" -> Value.Num(a.v * b.v); "/" -> Value.Num(if (b.v == 0.0) 0.0 else a.v / b.v)
                "<" -> Value.Bool(a.v < b.v); ">" -> Value.Bool(a.v > b.v); "<=" -> Value.Bool(a.v <= b.v); ">=" -> Value.Bool(a.v >= b.v); else -> a }
            a is Value.Vec && b is Value.Vec -> when (op) { "+" -> Value.Vec(a.x + b.x, a.y + b.y); "-" -> Value.Vec(a.x - b.x, a.y - b.y); else -> a }
            a is Value.Vec && b is Value.Num -> when (op) { "*" -> Value.Vec(a.x * b.v, a.y * b.v); "/" -> if (b.v == 0.0) Value.Vec(0.0, 0.0) else Value.Vec(a.x / b.v, a.y / b.v); else -> a }
            a is Value.Num && b is Value.Vec && op == "*" -> Value.Vec(b.x * a.v, b.y * a.v)
            a is Value.Str && b is Value.Str && op == "+" -> Value.Str(a.v + b.v)
            else -> a
        }
    }
    private fun entName(e: Expr) = (e as? Expr.Ref)?.entity ?: ""
    private fun call(c: Expr.Call): Value {
        val a = c.args
        return when (c.fn) {
            "vec2" -> Value.Vec(num(eval(a[0])), num(eval(a[1])))
            "abs" -> Value.Num(abs(num(eval(a[0])))); "sqrt" -> Value.Num(sqrt(max(0.0, num(eval(a[0]))))); "sin" -> Value.Num(sin(num(eval(a[0])))); "cos" -> Value.Num(cos(num(eval(a[0]))))
            "floor" -> Value.Num(floor(num(eval(a[0])))); "min" -> Value.Num(min(num(eval(a[0])), num(eval(a[1])))); "max" -> Value.Num(max(num(eval(a[0])), num(eval(a[1]))))
            "clamp" -> Value.Num(num(eval(a[0])).coerceIn(min(num(eval(a[1])), num(eval(a[2]))), max(num(eval(a[1])), num(eval(a[2])))))
            "len" -> { val v = eval(a[0]) as Value.Vec; Value.Num(hypot(v.x, v.y)) }
            "dist" -> { val p = eval(a[0]) as Value.Vec; val q = eval(a[1]) as Value.Vec; Value.Num(hypot(p.x - q.x, p.y - q.y)) }
            "touches" -> { val p = inst(entName(a[0])); val q = inst(entName(a[1])); Value.Bool(p != null && q != null && visible(p) && visible(q) && bounds(p).overlaps(bounds(q), 1.0)) }
            "in" -> { val p = inst(entName(a[0])); val z = scene.constraint(entName(a[1])); Value.Bool(p != null && visible(p) && z != null && inside(p, z)) }
            "detects" -> { val p = inst(entName(a[0])); val q = inst(entName(a[1])); val d = scene.constraints.firstOrNull { it is Constraint.DetectC && it.entity == entName(a[0]) } as? Constraint.DetectC
                Value.Bool(p != null && q != null && d != null && visible(q) && wt(p).let { w -> hypot(wt(q).x - w.x, wt(q).y - w.y) <= d.radius }) }
            "input.tap" -> { val b = inst(entName(a[0]))?.let { bounds(it) }; Value.Bool(b != null && tapNow.any { b.contains(it.x, it.y) }) }
            "input.hold" -> { val b = inst(entName(a[0]))?.let { bounds(it) }; Value.Bool(b != null && input.down.any { b.contains(it.x, it.y) }) }
            else -> Value.Num(0.0)
        }
    }
    fun inside(p: Inst, z: Constraint): Boolean { val w = wt(p)
        return when (z) { is Constraint.ZoneC -> Geo.polyContains(z.pts, w.x, w.y)
            is Constraint.DetectC -> inst(z.entity)?.let { o -> wt(o).let { ow -> hypot(w.x - ow.x, w.y - ow.y) <= z.radius } } ?: false
            else -> false } }

    // ------------------------------------------------------------ eksekusi
    private fun exec(s: Stmt) {
        when (s) {
            is Stmt.Assign -> { val i = inst(s.target.entity) ?: return; val prop = s.target.path[0]; val comp = s.target.path.getOrNull(1)
                val rhs = eval(s.value); val nv = if (s.op == "=") rhs else binV(s.op.dropLast(1), get(i, prop, comp), rhs); set(i, prop, comp, nv) }
            is Stmt.Act -> when (s.fn) {
                "destroy" -> inst(entName(s.args[0]))?.let { destroy(it) }
                "play" -> (eval(s.args[0]) as? Value.Str)?.let { sounds.add(it.v) }
                "tween" -> { val r = s.args[0] as Expr.Ref; val i = inst(r.entity) ?: return; val prop = r.path[0]; val comp = r.path.getOrNull(1)
                    tweens.removeAll { it.inst === i && it.prop == prop && it.comp == comp }
                    tweens.add(Tween(i, prop, comp, get(i, prop, comp), eval(s.args[1]), max(DT, num(eval(s.args[2]))))) }
            }
        }
    }
    private fun run(idx: Int, r: Rule) { ruleFired[idx] = frame; ruleError[idx] = null
        try { for (s in r.actions) exec(s) } catch (e: Exception) { ruleError[idx] = e.message ?: e.javaClass.simpleName } }

    /** Satu langkah simulasi tetap (1/60 dtk). */
    fun step(inp: InputState = input) {
        input = inp; tapNow = inp.taps.toList(); userMode = false
        val first = !started; started = true
        for ((idx, r) in rules.withIndex()) {
            if (!r.enabled) continue
            try {
                when (val t = r.trigger) {
                    is Trigger.When -> { val v = (eval(t.cond) as? Value.Bool)?.v == true; ruleCond[idx] = v; if (v) run(idx, r) }
                    Trigger.EveryFrame -> { ruleCond[idx] = true; run(idx, r) }
                    Trigger.OnStart -> if (first) { ruleCond[idx] = true; run(idx, r) } else ruleCond[idx] = false
                    is Trigger.Every -> { timers[idx] += DT; if (timers[idx] + 1e-9 >= t.seconds) { timers[idx] -= t.seconds; ruleCond[idx] = true; run(idx, r) } else ruleCond[idx] = false }
                }
            } catch (e: Exception) { ruleError[idx] = e.message ?: e.javaClass.simpleName }
        }
        constraints(); stepTweens(); resolveSolids()
        frame++; time += DT; inp.taps.clear()
    }
    /** Penggerak waktu nyata -> langkah tetap (frame pacing stabil). */
    fun update(realDt: Double, inp: InputState): Int { acc += min(realDt, 0.1); var n = 0; while (acc >= DT) { step(inp); acc -= DT; n++ }; return n }

    private fun moveToward(i: Inst, tx: Double, ty: Double, speed: Double): Boolean {
        val w = wt(i); val dx = tx - w.x; val dy = ty - w.y; val d = hypot(dx, dy)
        if (d <= max(speed, 0.5)) { shift(i, dx, dy); return true }
        shift(i, dx / d * speed, dy / d * speed); return false
    }
    private fun shift(i: Inst, dx: Double, dy: Double) { val p = i.props["pos"] as? Value.Vec ?: return; val par = i.parent
        // delta dunia -> delta lokal (abaikan rotasi parent untuk pergeseran kecil)
        val ps = par?.let { wt(it) }; val ldx = if (ps != null && ps.sx != 0.0) dx / ps.sx else dx; val ldy = if (ps != null && ps.sy != 0.0) dy / ps.sy else dy
        set(i, "pos", null, Value.Vec(p.x + ldx, p.y + ldy)) }
    private fun constraints() {
        for (c in scene.constraints) when (c) {
            is Constraint.PathC -> { val i = inst(c.entity) ?: continue; if (c.pts.isEmpty()) continue; var k = pathIdx[c.name] ?: 0
                if (k >= c.pts.size) { if (c.loop) k = 0 else continue }
                if (moveToward(i, c.pts[k].x, c.pts[k].y, c.speed)) k++
                if (k >= c.pts.size && c.loop) k = 0; pathIdx[c.name] = k }
            is Constraint.RelationC -> { val a = inst(c.from) ?: continue; val b = inst(c.to) ?: continue; val bw = wt(b); val aw = wt(a)
                if (hypot(bw.x - aw.x, bw.y - aw.y) > 1.0) moveToward(a, bw.x, bw.y, c.speed) }
            else -> {}
        }
    }
    private fun stepTweens() {
        val it = tweens.iterator()
        while (it.hasNext()) { val t = it.next(); if (!t.inst.alive) { it.remove(); continue }
            t.t += DT; val k = min(1.0, t.t / t.dur); val e = k * k * (3 - 2 * k)   // smoothstep
            val v: Value = when { t.from is Value.Num && t.to is Value.Num -> Value.Num(t.from.v + (t.to.v - t.from.v) * e)
                t.from is Value.Vec && t.to is Value.Vec -> Value.Vec(t.from.x + (t.to.x - t.from.x) * e, t.from.y + (t.to.y - t.from.y) * e); else -> t.to }
            set(t.inst, t.prop, t.comp, v); if (k >= 1.0) it.remove() }
    }
    private fun resolveSolids() {
        val solids = all().filter { it.def.solid && visible(it) }; if (solids.isEmpty()) return
        for (d in all()) { if (d.def.solid || !visible(d) || d.props["vel"] !is Value.Vec) continue
            for (s in solids) { val a = bounds(d); val b = bounds(s); if (!a.overlaps(b)) continue
                val px = min(a.x1, b.x1) - max(a.x0, b.x0); val py = min(a.y1, b.y1) - max(a.y0, b.y0)
                if (py <= px) shift(d, 0.0, if (a.cy < b.cy) -py else py) else shift(d, if (a.cx < b.cx) -px else px, 0.0) } }
    }

    /** Hot reload: IR baru diterapkan dengan mempertahankan state runtime sejauh struktur memungkinkan. */
    fun hotReload(ns: Scene): World {
        val w = World(ns); w.frame = frame; w.time = time; w.started = started
        for (n in w.all()) { val old = inst(n.def.name) ?: continue
            for ((k, v) in old.props) { val nv = n.props[k]; if (nv != null && nv.type == v.type) n.props[k] = v } }
        return w
    }
    /** Nilai ekspresi untuk Live-Lens / inline evaluation (aman: tidak mengubah state). */
    fun peek(e: Expr): Value? = try { eval(e) } catch (x: Exception) { null }
}

object Geo {
    fun polyContains(p: List<Value.Vec>, x: Double, y: Double): Boolean {
        var c = false; var j = p.size - 1
        for (i in p.indices) { if ((p[i].y > y) != (p[j].y > y) && x < (p[j].x - p[i].x) * (y - p[i].y) / (p[j].y - p[i].y) + p[i].x) c = !c; j = i }
        return c
    }
    fun dist(a: Value.Vec, b: Value.Vec) = hypot(a.x - b.x, a.y - b.y)
    fun pathLen(p: List<Value.Vec>): Double { var l = 0.0; for (i in 1 until p.size) l += dist(p[i - 1], p[i]); return l }
    /** Ramer-Douglas-Peucker */
    fun simplify(p: List<Value.Vec>, eps: Double): List<Value.Vec> {
        if (p.size < 3) return p
        var md = 0.0; var mi = 0; val a = p.first(); val b = p.last()
        for (i in 1 until p.size - 1) { val d = segDist(p[i], a, b); if (d > md) { md = d; mi = i } }
        if (md <= eps) return listOf(a, b)
        val l = simplify(p.subList(0, mi + 1), eps); val r = simplify(p.subList(mi, p.size), eps); return l.dropLast(1) + r
    }
    fun segDist(p: Value.Vec, a: Value.Vec, b: Value.Vec): Double {
        val dx = b.x - a.x; val dy = b.y - a.y; val l2 = dx * dx + dy * dy; if (l2 == 0.0) return dist(p, a)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / l2).coerceIn(0.0, 1.0); return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
    }
    fun polyDist(p: Value.Vec, pts: List<Value.Vec>, closed: Boolean): Double { var m = Double.MAX_VALUE
        for (i in 0 until pts.size - 1) m = min(m, segDist(p, pts[i], pts[i + 1])); if (closed && pts.size > 2) m = min(m, segDist(p, pts.last(), pts.first())); return m }
}
