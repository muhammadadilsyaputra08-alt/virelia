package id.virelia.core

/** Rule-by-Demonstration: rekam perubahan buatan pengguna (dibedakan dari simulasi), tafsirkan menjadi kandidat rule. */
class DemoEvent(val kind: String, val prop: String, val old: Value?, val new: Value?, val user: Boolean, val order: Int)
class Candidate(val rule: Rule, val title: String, val detail: String, val issues: List<Issue>) { val valid get() = issues.none { !it.warning } }
class DemoResult(val target: String, val conditions: List<String>, val actions: List<String>, val changes: List<String>, val context: List<String>, val candidates: List<Candidate>)

class DemoSession(scene: Scene, val target: String) {
    private val base = scene
    val world = World(scene.deepCopy())          // sandbox: tidak menyentuh data desain
    val events = ArrayList<DemoEvent>()
    var simulate = false
    private val initial = HashMap<String, Value>()
    private var n = 0
    init {
        world.inst(target)?.props?.forEach { (k, v) -> initial[k] = v }
        world.listener = { c -> events.add(DemoEvent(if (c.prop == "alive") "destroy" else "prop", c.prop, c.old, c.new, c.user, n++)) }
    }
    val inst get() = world.inst(target)
    fun userTap() { events.add(DemoEvent("tap", "", null, null, true, n++)); if (simulate) { world.input.taps.add(world.wt(inst ?: return).let { Value.Vec(it.x, it.y) }); world.step() } }
    fun userSet(prop: String, v: Value) { val i = inst ?: return; world.userMode = true; world.set(i, prop, null, v, true); world.userMode = false }
    fun userMove(to: Value.Vec) = userSet("pos", to)
    fun userDestroy() { val i = inst ?: return; world.userMode = true; world.destroy(i); world.userMode = false }
    /** Satu frame simulasi (perubahan ditandai bukan-pengguna dan diabaikan interpretasi). */
    fun tick() { if (simulate) world.step() }

    private fun ref(prop: String): Expr.Ref { val p = prop.split("."); return Expr.Ref(target, p) }
    private fun lit(v: Value): Expr = if (v is Value.Vec) Expr.Call("vec2", listOf(Expr.Lit(Value.Num(v.x)), Expr.Lit(Value.Num(v.y)))) else Expr.Lit(v)

    fun finish(): DemoResult {
        val ev = events.filter { it.user }
        val ctx = ArrayList<String>(); initial.entries.filter { it.key !in setOf("rot", "scale") }.sortedBy { it.key }.forEach { ctx.add("$target.${it.key} = ${it.value.show()}") }
        val tapAt = ev.indexOfFirst { it.kind == "tap" }
        // gerakan terakhir yang berakhir menumpuk entity lain -> kandidat kondisi touches
        var touchEnd = -1; var touchWith: String? = null
        ev.forEachIndexed { idx, e -> if (e.prop == "pos" && e.new is Value.Vec) { val saved = world.inst(target); val ow = base.entity(target)
            val others = base.entities.filter { it.name != target }
            val w = World(base.deepCopy()); w.inst(target)?.props?.set("pos", e.new); val t = w.inst(target)
            val hit = others.firstOrNull { o -> val oi = w.inst(o.name); t != null && oi != null && w.bounds(t).overlaps(w.bounds(oi)) }
            if (hit != null && saved != null && ow != null) { touchEnd = idx; touchWith = hit.name } } }
        // perubahan bersih per properti setelah titik pemicu
        val first = if (tapAt >= 0) tapAt + 1 else 0
        val acts = ev.drop(first).filter { it.kind != "tap" }
        val net = LinkedHashMap<String, DemoEvent>(); val destroy = acts.any { it.kind == "destroy" }
        for (e in acts) if (e.kind == "prop") { val p = net[e.prop]; net[e.prop] = if (p == null) e else DemoEvent("prop", e.prop, p.old, e.new, true, e.order) }
        net.entries.removeAll { it.value.old == it.value.new }
        val changeText = net.values.map { "${target}.${it.prop}: ${it.old?.show()} → ${it.new?.show()}" } + if (destroy) listOf("destroy($target)") else emptyList()

        // varian aksi
        fun variant(mode: String): List<Stmt> { val l = ArrayList<Stmt>()
            for (c in net.values) { val nv = c.new!!; val ov = c.old!!
                val comp = c.prop.contains('.')
                l.add(when {
                    mode == "tween" && nv is Value.Vec -> Stmt.Act("tween", listOf(ref(c.prop), lit(nv), Expr.Lit(Value.Num(0.5))))
                    mode == "rel" && nv is Value.Vec && ov is Value.Vec -> Stmt.Assign(ref(c.prop), "+=", lit(Value.Vec(nv.x - ov.x, nv.y - ov.y)))
                    mode == "rel" && nv is Value.Num && ov is Value.Num -> Stmt.Assign(ref(c.prop), "+=", lit(Value.Num(nv.v - ov.v)))
                    else -> Stmt.Assign(ref(c.prop), "=", lit(nv)) }.also { _ -> comp.hashCode() }) }
            if (destroy) l.add(Stmt.Act("destroy", listOf(Expr.Ref(target))))
            return l }
        val modes = ArrayList<String>()
        val hasRel = net.values.any { (it.new is Value.Vec && it.old is Value.Vec) || (it.new is Value.Num && it.old is Value.Num) }
        if (hasRel) modes.add("rel"); modes.add("abs"); if (net.containsKey("pos") && net["pos"]!!.new is Value.Vec) modes.add("tween")
        if (net.isEmpty() && !destroy) modes.clear()

        class T(val trig: Trigger, val label: String, val explicit: Boolean)
        val trigs = ArrayList<T>()
        val conds = ArrayList<String>()
        if (tapAt >= 0) { trigs.add(T(Trigger.When(Expr.Call("input.tap", listOf(Expr.Ref(target)))), "Saat $target di-tap", true)); conds.add("input.tap($target)") }
        else if (touchWith != null && touchEnd >= 0 && ev.drop(touchEnd + 1).any { it.kind == "destroy" || (it.kind == "prop" && it.prop != "pos") }) {
            // aksi terjadi setelah gerakan menumpuk: kondisi = touches
            trigs.add(T(Trigger.When(Expr.Call("touches", listOf(Expr.Ref(target), Expr.Ref(touchWith!!)))), "Saat $target menyentuh $touchWith", true)); conds.add("$target.touches($touchWith)") }
        else { trigs.add(T(Trigger.When(Expr.Call("input.tap", listOf(Expr.Ref(target)))), "Saat $target di-tap", false)); trigs.add(T(Trigger.OnStart, "Saat permainan dimulai", false)); conds.add("(ambigu) tap atau on_start") }

        val out = ArrayList<Candidate>(); val sc = base
        fun add(trig: T, mode: String, extra: Expr?, extraLabel: String) {
            val acts2 = if (touchWith != null && trig.explicit && tapAt < 0) { // aksi hanya yang setelah gerakan menumpuk
                variant(mode).filter { !(it is Stmt.Assign && it.target.path.firstOrNull() == "pos") || mode != "abs" } } else variant(mode)
            if (acts2.isEmpty()) return
            var t = trig.trig; if (extra != null && t is Trigger.When) t = Trigger.When(Expr.Bin("and", t.cond, extra))
            val r = Rule(t, acts2.toMutableList()); r.origin = "demo"
            val lbl = when (mode) { "rel" -> "perubahan relatif"; "tween" -> "tween halus 0,5 dtk"; else -> "nilai absolut" }
            val cand = Candidate(r, trig.label + extraLabel + " → " + lbl, Vire.print(r), Check.ruleIssues(sc, r))
            if (out.none { Vire.print(it.rule) == cand.detail }) out.add(cand)
        }
        for (t in trigs) for (m in modes) add(t, m, null, "")
        // varian konteks: syarat bool bernilai true saat demonstrasi
        val bt = initial.entries.firstOrNull { it.value == Value.Bool(true) && it.key != "visible" }
        if (bt != null && trigs.isNotEmpty() && modes.isNotEmpty() && trigs[0].trig is Trigger.When) add(trigs[0], modes[0], Expr.Ref(target, listOf(bt.key)), " dan ${bt.key}")
        return DemoResult(target, conds, acts.filter { it.kind != "tap" }.map { if (it.kind == "destroy") "destroy($target)" else "ubah ${it.prop}" }, changeText, ctx, out.take(6))
    }
}
