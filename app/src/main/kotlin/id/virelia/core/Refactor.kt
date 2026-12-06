package id.virelia.core

/** Refaktor aman atas IR: ganti nama / hapus entity beserta seluruh referensinya (satu operasi atomik lewat History). */
object Refactor {
    private fun ex(e: Expr, f: (String) -> String): Expr = when (e) {
        is Expr.Ref -> Expr.Ref(f(e.entity), e.path); is Expr.Bin -> Expr.Bin(e.op, ex(e.l, f), ex(e.r, f)); is Expr.Un -> Expr.Un(e.op, ex(e.e, f))
        is Expr.Call -> Expr.Call(e.fn, e.args.map { ex(it, f) }); else -> e }
    private fun refs(e: Expr, n: String): Boolean = when (e) { is Expr.Ref -> e.entity == n; is Expr.Bin -> refs(e.l, n) || refs(e.r, n); is Expr.Un -> refs(e.e, n)
        is Expr.Call -> e.args.any { refs(it, n) }; else -> false }
    fun rename(sc: Scene, old: String, new: String) {
        val f = { s: String -> if (s == old) new else s }
        sc.entities.forEach { if (it.name == old) it.name = new; if (it.parent == old) it.parent = new }
        for (c in sc.constraints) when (c) { is Constraint.PathC -> if (c.entity == old) c.entity = new; is Constraint.DetectC -> if (c.entity == old) c.entity = new
            is Constraint.RelationC -> { if (c.from == old) c.from = new; if (c.to == old) c.to = new }; is Constraint.ZoneC -> if (c.name == old) c.name = new }
        sc.constraints.filter { it.name == old }.forEach { it.name = new }
        for (r in sc.rules) { (r.trigger as? Trigger.When)?.let { r.trigger = Trigger.When(ex(it.cond, f)) }
            for (i in r.actions.indices) when (val a = r.actions[i]) {
                is Stmt.Assign -> r.actions[i] = Stmt.Assign(ex(a.target, f) as Expr.Ref, a.op, ex(a.value, f)).also { it.line = a.line }
                is Stmt.Act -> r.actions[i] = Stmt.Act(a.fn, a.args.map { ex(it, f) }).also { it.line = a.line } } }
    }
    /** Menghapus entity + semua rule/constraint yang memakainya; anak dilepas dari parent. Mengembalikan ringkasan. */
    fun delete(sc: Scene, name: String): Pair<Int, Int> {
        sc.entities.removeAll { it.name == name }; sc.entities.forEach { if (it.parent == name) it.parent = null }
        val rc = sc.constraints.count { c -> when (c) { is Constraint.PathC -> c.entity == name; is Constraint.DetectC -> c.entity == name; is Constraint.RelationC -> c.from == name || c.to == name; else -> false } }
        sc.constraints.removeAll { c -> when (c) { is Constraint.PathC -> c.entity == name; is Constraint.DetectC -> c.entity == name; is Constraint.RelationC -> c.from == name || c.to == name; else -> false } }
        // rule yang memakai constraint yang baru dihapus juga dibuang bila ia merujuk namanya
        val gone = HashSet<String>(); gone.add(name)
        val before = sc.rules.size
        sc.rules.removeAll { r -> (r.trigger as? Trigger.When)?.let { gone.any { g -> refs(it.cond, g) } } == true || r.actions.any { a -> when (a) { is Stmt.Assign -> gone.any { g -> a.target.entity == g || refs(a.value, g) }; is Stmt.Act -> gone.any { g -> a.args.any { refs(it, g) } } } } }
        // rule yang merujuk detect/zona yang hilang karena entity dihapus
        sc.rules.removeAll { r -> Check.ruleIssues(sc, r).any { !it.warning } }
        return (before - sc.rules.size) to rc
    }
    fun duplicate(sc: Scene, name: String): String? { val e = sc.entity(name) ?: return null; val c = e.copy(); c.name = sc.uniqueName(name + "_copy")
        val p = c.props["pos"]!!; val v = p.default as Value.Vec; p.default = Value.Vec(v.x + 24, v.y + 24); sc.entities.add(c); return c.name }
}
