package id.virelia.core

class TErr(msg: String) : Exception(msg)

/** Type checker + validator IR. Dipakai SEMUA jalur (demo, token, gesture, teks) sebelum IR berubah. */
object Check {
    val PSEUDO: Map<String, Map<String, VT>> = mapOf(
        "input" to mapOf("joystick" to VT.VEC2, "tilt" to VT.VEC2, "pos" to VT.VEC2, "down" to VT.BOOL),
        "time" to mapOf("t" to VT.NUM, "dt" to VT.NUM, "frame" to VT.NUM))

    fun refType(sc: Scene, r: Expr.Ref): VT {
        val ps = PSEUDO[r.entity]
        if (ps != null) {
            if (r.path.isEmpty()) throw TErr("'${r.entity}' harus diikuti properti (${ps.keys.joinToString()})")
            if (r.path.size > 1) throw TErr("'${r.entity}.${r.path[0]}' tidak memiliki anggota '${r.path[1]}'")
            return ps[r.path[0]] ?: throw TErr("'${r.entity}' tidak memiliki properti '${r.path[0]}'")
        }
        val e = sc.entity(r.entity)
        if (r.path.isEmpty()) { if (e != null || sc.constraint(r.entity) != null) return VT.ENT; throw TErr("Entity '${r.entity}' tidak ditemukan") }
        if (e == null) throw TErr("Entity '${r.entity}' tidak ditemukan")
        val p = e.props[r.path[0]] ?: throw TErr("Entity '${r.entity}' tidak memiliki properti '${r.path[0]}'")
        if (r.path.size == 1) return p.type
        if (r.path.size == 2 && p.type == VT.VEC2 && r.path[1] in setOf("x", "y")) return VT.NUM
        throw TErr("'${r.entity}.${r.path[0]}' bertipe ${p.type.label}; anggota '${r.path.drop(1).joinToString(".")}' tidak ada")
    }

    fun binType(l: VT, op: String, r: VT): VT? {
        if (l == VT.ANY || r == VT.ANY) return when (op) {
            "<", ">", "<=", ">=", "==", "!=", "and", "or" -> VT.BOOL
            else -> if (l == VT.ANY) (if (r == VT.ANY) VT.ANY else r) else l }
        return when (op) {
            "+" -> when { l == VT.NUM && r == VT.NUM -> VT.NUM; l == VT.VEC2 && r == VT.VEC2 -> VT.VEC2; l == VT.STR && r == VT.STR -> VT.STR; else -> null }
            "-" -> when { l == VT.NUM && r == VT.NUM -> VT.NUM; l == VT.VEC2 && r == VT.VEC2 -> VT.VEC2; else -> null }
            "*" -> when { l == VT.NUM && r == VT.NUM -> VT.NUM; l == VT.VEC2 && r == VT.NUM -> VT.VEC2; l == VT.NUM && r == VT.VEC2 -> VT.VEC2; else -> null }
            "/" -> when { l == VT.NUM && r == VT.NUM -> VT.NUM; l == VT.VEC2 && r == VT.NUM -> VT.VEC2; else -> null }
            "<", ">", "<=", ">=" -> if (l == VT.NUM && r == VT.NUM) VT.BOOL else null
            "==", "!=" -> if (l == r && l != VT.ENT && l != VT.VOID) VT.BOOL else null
            "and", "or" -> if (l == VT.BOOL && r == VT.BOOL) VT.BOOL else null
            else -> null
        }
    }

    fun typeOf(sc: Scene, e: Expr): VT = when (e) {
        is Expr.Lit -> e.v.type
        is Expr.Ref -> refType(sc, e)
        is Expr.Un -> { val t = typeOf(sc, e.e)
            if (e.op == "not") { if (t != VT.BOOL && t != VT.ANY) throw TErr("'not' memerlukan bool, ditemukan ${t.label}"); VT.BOOL }
            else { if (t != VT.NUM && t != VT.VEC2) throw TErr("Negasi memerlukan num atau vec2, ditemukan ${t.label}"); t } }
        is Expr.Bin -> { val l = typeOf(sc, e.l); val r = typeOf(sc, e.r)
            binType(l, e.op, r) ?: throw TErr("${l.label} tidak cocok dengan ${r.label} pada operator '${e.op}'") }
        is Expr.Call -> callType(sc, e)
    }

    private fun need(sc: Scene, fn: String, args: List<Expr>, vararg t: VT) {
        if (args.size != t.size) throw TErr("$fn memerlukan ${t.size} argumen, diberikan ${args.size}")
        args.forEachIndexed { i, a -> val at = typeOf(sc, a); if (at != t[i]) throw TErr("Argumen ${i + 1} $fn harus ${t[i].label}, ditemukan ${at.label}") }
    }
    private fun entArg(sc: Scene, a: Expr, fn: String): EntityDef {
        val r = a as? Expr.Ref; if (r == null || r.path.isNotEmpty()) throw TErr("$fn: argumen harus berupa nama entity")
        return sc.entity(r.entity) ?: throw TErr("$fn: entity '${r.entity}' tidak ditemukan")
    }

    fun callType(sc: Scene, c: Expr.Call): VT {
        val a = c.args
        when (c.fn) {
            "vec2" -> { need(sc, "vec2", a, VT.NUM, VT.NUM); return VT.VEC2 }
            "abs", "sqrt", "sin", "cos", "floor" -> { need(sc, c.fn, a, VT.NUM); return VT.NUM }
            "min", "max" -> { need(sc, c.fn, a, VT.NUM, VT.NUM); return VT.NUM }
            "clamp" -> { need(sc, "clamp", a, VT.NUM, VT.NUM, VT.NUM); return VT.NUM }
            "len" -> { need(sc, "len", a, VT.VEC2); return VT.NUM }
            "dist" -> { need(sc, "dist", a, VT.VEC2, VT.VEC2); return VT.NUM }
            "touches" -> { if (a.size != 2) throw TErr("touches memerlukan 2 entity"); entArg(sc, a[0], "touches"); entArg(sc, a[1], "touches"); return VT.BOOL }
            "in" -> { if (a.size != 2) throw TErr("in memerlukan entity dan zona"); entArg(sc, a[0], "in")
                val z = (a[1] as? Expr.Ref)?.takeIf { it.path.isEmpty() }?.let { sc.constraint(it.entity) }
                if (z !is Constraint.ZoneC && z !is Constraint.DetectC) throw TErr("in: argumen kedua harus nama zona"); return VT.BOOL }
            "detects" -> { if (a.size != 2) throw TErr("detects memerlukan 2 entity"); val d = entArg(sc, a[0], "detects"); entArg(sc, a[1], "detects")
                if (sc.constraints.none { it is Constraint.DetectC && it.entity == d.name }) throw TErr("'${d.name}' tidak memiliki detection area (gambar area di sekitar objek)"); return VT.BOOL }
            "input.tap", "input.hold" -> { if (a.size != 1) throw TErr("${c.fn} memerlukan 1 entity"); entArg(sc, a[0], c.fn); return VT.BOOL }
        }
        throw TErr("Fungsi '${c.fn}' tidak dikenal")
    }

    fun stmtCheck(sc: Scene, s: Stmt) {
        when (s) {
            is Stmt.Assign -> {
                if (s.target.entity in PSEUDO) throw TErr("'${s.target.entity}' bersifat baca-saja")
                if (s.target.path.isEmpty()) throw TErr("Target penugasan harus berupa properti, mis. ${s.target.entity}.pos")
                val tt = refType(sc, s.target); val vt = typeOf(sc, s.value)
                if (s.op == "=") { if (tt != vt) throw TErr("Tidak bisa menetapkan ${vt.label} ke ${s.target.entity}.${s.target.path.joinToString(".")} (${tt.label})") }
                else { val rt = binType(tt, s.op.dropLast(1), vt) ?: throw TErr("${tt.label} tidak cocok dengan ${vt.label} pada '${s.op}'")
                    if (rt != tt) throw TErr("Hasil '${s.op}' bertipe ${rt.label}, properti bertipe ${tt.label}") }
            }
            is Stmt.Act -> when (s.fn) {
                "destroy" -> { if (s.args.size != 1) throw TErr("destroy memerlukan 1 entity"); entArg(sc, s.args[0], "destroy") }
                "play" -> need(sc, "play", s.args, VT.STR)
                "tween" -> { if (s.args.size != 3) throw TErr("tween(properti, nilai_akhir, durasi) memerlukan 3 argumen")
                    val tg = s.args[0] as? Expr.Ref; if (tg == null || tg.path.isEmpty() || tg.entity in PSEUDO) throw TErr("tween: argumen pertama harus properti entity")
                    val tt = refType(sc, tg); val vt = typeOf(sc, s.args[1]); if (tt != vt) throw TErr("tween: nilai akhir ${vt.label}, properti ${tt.label}")
                    if (tt != VT.NUM && tt != VT.VEC2) throw TErr("tween hanya untuk num/vec2"); if (typeOf(sc, s.args[2]) != VT.NUM) throw TErr("tween: durasi harus num") }
                else -> throw TErr("Aksi '${s.fn}' tidak dikenal")
            }
        }
    }

    private val ID = Regex("[A-Za-z_][A-Za-z0-9_]*")
    private val RESERVED = setOf("input", "time", "entity", "rule", "path", "zone", "detect", "relation", "when", "and", "or", "not", "true", "false", "every", "every_frame", "on_start")

    fun validate(sc: Scene, assets: Set<String>? = null): List<Issue> {
        val out = ArrayList<Issue>()
        fun err(m: String, l: Int = 0) { out.add(Issue(m, l)) }
        val names = HashSet<String>()
        for (e in sc.entities) {
            if (!ID.matches(e.name) || e.name.lowercase() in RESERVED) err("Nama entity '${e.name}' tidak valid", e.line)
            if (!names.add(e.name)) err("Nama '${e.name}' duplikat", e.line)
            for ((k, p) in e.props) if (p.default.type != p.type) err("${e.name}.$k: nilai awal ${p.default.type.label}, tipe ${p.type.label}", e.line)
            if (e.parent != null && sc.entity(e.parent!!) == null) err("${e.name}: parent '${e.parent}' tidak ditemukan", e.line)
            var p = e.parent; var n = 0; while (p != null && n++ < 64) { if (p == e.name) { err("${e.name}: hirarki parent melingkar", e.line); break }; p = sc.entity(p)?.parent }
            val sp = e.sprite; if (sp != null && assets != null && sp !in assets) out.add(Issue("${e.name}: aset '$sp' tidak ada di proyek", e.line, true))
        }
        for (c in sc.constraints) {
            if (!ID.matches(c.name) || c.name.lowercase() in RESERVED) err("Nama constraint '${c.name}' tidak valid", c.line)
            if (!names.add(c.name)) err("Nama '${c.name}' duplikat", c.line)
            fun ent(n: String) { if (sc.entity(n) == null) err("${c.name}: entity '$n' tidak ditemukan", c.line) }
            when (c) {
                is Constraint.PathC -> { ent(c.entity); if (c.pts.size < 2) err("${c.name}: path memerlukan minimal 2 titik", c.line); if (c.speed < 0) err("${c.name}: speed negatif", c.line) }
                is Constraint.ZoneC -> if (c.pts.size < 3) err("${c.name}: zona memerlukan minimal 3 titik", c.line)
                is Constraint.DetectC -> { ent(c.entity); if (c.radius <= 0) err("${c.name}: radius harus > 0", c.line) }
                is Constraint.RelationC -> { ent(c.from); ent(c.to); if (c.from == c.to) err("${c.name}: relasi ke diri sendiri", c.line) }
            }
        }
        for (r in sc.rules) {
            try {
                when (val t = r.trigger) {
                    is Trigger.When -> { val ty = typeOf(sc, t.cond); if (ty != VT.BOOL) throw TErr("Kondisi rule harus bool, ditemukan ${ty.label}") }
                    is Trigger.Every -> if (t.seconds <= 0) throw TErr("every memerlukan durasi > 0")
                    else -> {}
                }
            } catch (e: TErr) { err(e.message ?: "", r.line) }
            if (r.actions.isEmpty()) out.add(Issue("Rule tidak memiliki aksi", r.line, true))
            for (s in r.actions) try { stmtCheck(sc, s) } catch (e: TErr) { err(e.message ?: "", s.line.takeIf { it > 0 } ?: r.line) }
        }
        return out
    }

    fun ruleIssues(sc: Scene, r: Rule): List<Issue> { val t = Scene(sc.name); t.entities.addAll(sc.entities); t.constraints.addAll(sc.constraints); t.rules.add(r); return validate(t) }
}
