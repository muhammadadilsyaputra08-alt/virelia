package id.virelia.core

import kotlin.math.hypot

class Interp(val label: String, val constraint: Constraint)
class SpatialResult(val options: List<Interp>, val error: String? = null, val needsTarget: Boolean = false)

/** Gesture-to-Rule: coretan (koordinat scene) -> constraint spasial. Hasil ambigu TIDAK diterapkan otomatis. */
object Spatial {
    fun interpret(tool: String, stroke: List<Value.Vec>, sc: Scene, selected: String?, tol: Double): SpatialResult {
        if (stroke.size < 2 || Geo.pathLen(stroke) < tol * 12) return SpatialResult(emptyList(), "Coretan terlalu pendek")
        val w = World(sc); val len = Geo.pathLen(stroke); val a = stroke.first(); val b = stroke.last()
        val closed = Geo.dist(a, b) < maxOf(tol * 18, len * 0.18) && len > tol * 60
        fun entityNear(p: Value.Vec, r: Double): String? = w.hit(p.x, p.y)?.def?.name
            ?: w.all().filter { w.visible(it) }.minByOrNull { w.wt(it).let { t -> hypot(t.x - p.x, t.y - p.y) } }?.takeIf { w.wt(it).let { t -> hypot(t.x - p.x, t.y - p.y) } <= r }?.def?.name
        val simp = Geo.simplify(stroke, tol * 3.0)
        when (tool) {
            "path" -> {
                if (closed) return SpatialResult(emptyList(), "Bentuk tertutup: gunakan alat Zona untuk area")
                val tgt = selected?.takeIf { sc.entity(it) != null } ?: entityNear(a, tol * 40) ?: return SpatialResult(emptyList(), null, true)
                val pts = simp.map { Value.Vec(Math.round(it.x * 10) / 10.0, Math.round(it.y * 10) / 10.0) }.toMutableList()
                return SpatialResult(listOf(Interp("Path gerak untuk $tgt (${pts.size} titik)", Constraint.PathC(sc.uniqueName("Path"), tgt, pts, 2.0, false))))
            }
            "zone" -> {
                if (!closed) return SpatialResult(emptyList(), "Area harus tertutup: akhiri coretan di dekat titik awal")
                var poly = simp; if (poly.size > 3 && Geo.dist(poly.first(), poly.last()) < tol * 24) poly = poly.dropLast(1)
                if (poly.size < 3) return SpatialResult(emptyList(), "Area terlalu sederhana")
                val pts = poly.map { Value.Vec(Math.round(it.x * 10) / 10.0, Math.round(it.y * 10) / 10.0) }
                val inside = w.all().filter { w.visible(it) && w.wt(it).let { t -> Geo.polyContains(pts, t.x, t.y) } }
                val opts = ArrayList<Interp>()
                if (inside.size == 1) { val e = inside[0]; val c = w.wt(e); val r = pts.map { hypot(it.x - c.x, it.y - c.y) }.average()
                    opts.add(Interp("Detection area di sekitar ${e.def.name} (radius ${fmt(r)})", Constraint.DetectC(sc.uniqueName("Detect"), e.def.name, Math.round(r * 10) / 10.0))) }
                for ((k, l) in listOf("trigger" to "Zona trigger", "hazard" to "Zona bahaya", "safe" to "Zona aman"))
                    opts.add(Interp("$l (${pts.size} titik)", Constraint.ZoneC(sc.uniqueName(k.replaceFirstChar { it.uppercase() }), k, pts.toMutableList())))
                return SpatialResult(opts)
            }
            "relation" -> {
                val from = entityNear(a, tol * 30); val to = entityNear(b, tol * 30)
                if (from == null || to == null) return SpatialResult(emptyList(), "Panah harus dimulai dari satu entity dan berakhir di entity lain")
                if (from == to) return SpatialResult(emptyList(), "Panah harus menghubungkan dua entity berbeda")
                return SpatialResult(listOf(Interp("$from mengikuti $to", Constraint.RelationC(sc.uniqueName("Rel"), from, to, 1.5))))
            }
        }
        return SpatialResult(emptyList(), "Alat tidak dikenal")
    }
    /** Hit-test constraint untuk pemilihan ulang/edit. */
    fun pick(sc: Scene, p: Value.Vec, tol: Double): Constraint? {
        val w = World(sc); var best: Constraint? = null; var bd = tol * 14
        for (c in sc.constraints) { val d = when (c) {
            is Constraint.PathC -> Geo.polyDist(p, c.pts, false)
            is Constraint.ZoneC -> if (Geo.polyContains(c.pts, p.x, p.y)) 0.0 else Geo.polyDist(p, c.pts, true)
            is Constraint.DetectC -> w.inst(c.entity)?.let { val t = w.wt(it); Math.abs(hypot(p.x - t.x, p.y - t.y) - c.radius) } ?: Double.MAX_VALUE
            is Constraint.RelationC -> { val a = w.inst(c.from); val b = w.inst(c.to); if (a != null && b != null) Geo.segDist(p, w.wt(a).let { Value.Vec(it.x, it.y) }, w.wt(b).let { Value.Vec(it.x, it.y) }) else Double.MAX_VALUE } }
            if (d < bd) { bd = d; best = c } }
        return best
    }
}
