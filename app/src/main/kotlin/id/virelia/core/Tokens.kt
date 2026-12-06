package id.virelia.core

/** Token-Snap: chip bertipe, slot, validasi kompatibilitas tipe, dan konversi chip <-> IR. */
enum class TK { ENTITY, PROPERTY, ACTION, CONDITION, VALUE, OPERATOR }

data class Chip(val kind: TK, val text: String, val vt: VT = VT.VOID, val zone: Boolean = false) {
    val label get() = if (kind == TK.CONDITION) text else text
}
data class Compat(val ok: Boolean, val reason: String = "")

enum class SK { PROP, ENTITY, STR, NUM, EXPR }
class Slot(val kind: SK, val expect: VT? = null, val chips: MutableList<Chip> = mutableListOf())
class ActionRow(val action: String, val slots: List<Slot>)
class RuleDraft(var trigger: String = "when", val cond: Slot = Slot(SK.EXPR, VT.BOOL), var every: Double = 1.0, val rows: MutableList<ActionRow> = mutableListOf())

object Tokens {
    val ARITY = mapOf("touches" to 2, "in" to 2, "detects" to 2, "tap" to 1, "hold" to 1)
    private val PREC = mapOf("or" to 1, "and" to 2, "not" to 3, "<" to 4, ">" to 4, "<=" to 4, ">=" to 4, "==" to 4, "!=" to 4, "+" to 5, "-" to 5, "*" to 6, "/" to 6, "neg" to 8)
    val ASSIGN = mapOf("set" to "=", "add" to "+=", "sub" to "-=", "mul" to "*=")

    fun newRow(action: String): ActionRow = when (action) {
        "set", "add", "sub", "mul" -> ActionRow(action, listOf(Slot(SK.PROP), Slot(SK.EXPR)))
        "destroy" -> ActionRow(action, listOf(Slot(SK.ENTITY)))
        "play" -> ActionRow(action, listOf(Slot(SK.STR)))
        "tween" -> ActionRow(action, listOf(Slot(SK.PROP), Slot(SK.EXPR), Slot(SK.NUM)))
        else -> throw IllegalArgumentException(action)
    }

    // ---------------------------------------------------------------- evaluasi prefix ekspresi
    class Ev(val ok: Boolean, val err: String = "", val type: VT = VT.VOID, val complete: Boolean = false)
    private sealed class It { class Opd(val t: VT) : It(); class Op(val s: String, val unary: Boolean = false) : It(); object L : It(); object R : It() }

    private fun entityOk(sc: Scene, cond: String, idx: Int, c: Chip): String? {
        if (c.kind != TK.ENTITY) return "'$cond' memerlukan entity"
        return when {
            cond == "in" && idx == 1 -> if (!c.zone) "'in' memerlukan nama zona pada argumen kedua" else null
            c.zone -> "'$cond' memerlukan entity, bukan zona"
            else -> null
        }
    }

    private fun toItems(sc: Scene, chips: List<Chip>): Pair<List<It>?, String?> {
        val out = ArrayList<It>(); var i = 0
        while (i < chips.size) {
            val c = chips[i]
            when (c.kind) {
                TK.VALUE, TK.PROPERTY -> { out.add(It.Opd(c.vt)); i++ }
                TK.OPERATOR -> { out.add(when (c.text) { "(" -> It.L; ")" -> It.R; "not" -> It.Op("not", true)
                    "-" -> It.Op("-", out.isEmpty() || out.last().let { it is It.Op || it === It.L }); else -> It.Op(c.text) }); i++ }
                TK.CONDITION -> {
                    val n = ARITY[c.text] ?: return Pair(null, "Kondisi '${c.text}' tidak dikenal")
                    for (k in 0 until n) { val a = chips.getOrNull(i + 1 + k) ?: return Pair(out, "pending") ; entityOk(sc, c.text, k, a)?.let { return Pair(null, it) }
                        if (c.text == "detects" && k == 0 && sc.constraints.none { it is Constraint.DetectC && it.entity == a.text }) return Pair(null, "'${a.text}' tidak memiliki detection area") }
                    out.add(It.Opd(VT.BOOL)); i += 1 + n
                }
                TK.ENTITY -> return Pair(null, "Entity '${c.text}' harus menjadi argumen kondisi (touches, in, tap, ...)")
                TK.ACTION -> return Pair(null, "Chip aksi tidak bisa dipakai di dalam ekspresi")
            }
        }
        return Pair(out, null)
    }

    private fun reduce(vals: ArrayList<VT>, ops: ArrayList<It.Op>): String? {
        val op = ops.removeAt(ops.size - 1)
        if (op.unary) { val v = vals.removeAt(vals.size - 1)
            if (op.s == "not") { if (v != VT.BOOL && v != VT.ANY) return "'not' memerlukan bool, bukan ${v.label}"; vals.add(VT.BOOL) }
            else { if (v != VT.NUM && v != VT.VEC2 && v != VT.ANY) return "Negasi memerlukan num/vec2, bukan ${v.label}"; vals.add(v) }
            return null }
        val r = vals.removeAt(vals.size - 1); val l = vals.removeAt(vals.size - 1)
        val t = Check.binType(l, op.s, r) ?: return "${l.label} tidak cocok dengan ${r.label} pada '${op.s}'"
        vals.add(t); return null
    }

    private fun evalItems(items: List<It>): Ev {
        val vals = ArrayList<VT>(); val ops = ArrayList<It.Op>(); val marks = ArrayList<Int>(); var expectOpd = true
        fun prec(o: It.Op) = if (o.unary) (if (o.s == "not") 3 else 8) else PREC[o.s] ?: 0
        for (it in items) {
            when (it) {
                is It.Opd -> { if (!expectOpd) return Ev(false, "Diharapkan operator"); vals.add(it.t); expectOpd = false }
                is It.L -> { if (!expectOpd) return Ev(false, "Diharapkan operator"); ops.add(It.Op("(", true)); marks.add(1) }
                is It.R -> { if (expectOpd) return Ev(false, "Diharapkan nilai sebelum ')'"); if (marks.isEmpty()) return Ev(false, "')' tanpa '('")
                    while (ops.last().s != "(") reduce(vals, ops)?.let { e -> return Ev(false, e) }; ops.removeAt(ops.size - 1); marks.removeAt(marks.size - 1) }
                is It.Op -> {
                    if (it.unary) { if (!expectOpd) return Ev(false, "Diharapkan operator biner"); ops.add(it) }
                    else { if (expectOpd) return Ev(false, "Diharapkan nilai"); val p = prec(it)
                        while (ops.isNotEmpty() && ops.last().s != "(" && prec(ops.last()) >= p) reduce(vals, ops)?.let { e -> return Ev(false, e) }
                        ops.add(it); expectOpd = true }
                }
            }
        }
        if (expectOpd) return Ev(true, "", VT.VOID, false).let { _ ->  // prefix tidak lengkap: lengkapi dengan wildcard
            val v2 = ArrayList(vals); val o2 = ArrayList(ops); v2.add(VT.ANY)
            while (o2.isNotEmpty() && o2.last().s != "(") reduce(v2, o2)?.let { e -> return Ev(false, e) }
            Ev(true, "", v2.lastOrNull() ?: VT.ANY, false) }
        if (marks.isNotEmpty()) { val v2 = ArrayList(vals); val o2 = ArrayList(ops)
            while (o2.isNotEmpty()) { if (o2.last().s == "(") o2.removeAt(o2.size - 1) else reduce(v2, o2)?.let { e -> return Ev(false, e) } }
            return Ev(true, "", v2.last(), false) }
        while (ops.isNotEmpty()) reduce(vals, ops)?.let { e -> return Ev(false, e) }
        return Ev(true, "", vals.last(), true)
    }

    /** Evaluasi urutan chip. Prefix valid bila ada kelanjutan yang membuatnya valid (operand terakhir boleh diperluas). */
    fun eval(sc: Scene, chips: List<Chip>): Ev {
        val (items, e) = toItems(sc, chips)
        if (items == null) return Ev(false, e ?: "")
        val pending = e == "pending"
        val base = evalItems(items)
        if (pending) return if (base.ok || items.isEmpty()) Ev(true, "", VT.ANY, false) else base
        if (base.ok) return base
        // coba perluas operand terakhir dengan operator + wildcard
        if (items.lastOrNull() is It.Opd) for (op in listOf("+", "-", "*", "/", "<", "==", "and")) {
            val ext = evalItems(items + It.Op(op) + It.Opd(VT.ANY)); if (ext.ok) return Ev(true, "", VT.ANY, false) }
        return base
    }

    fun slotAccepts(sc: Scene, slot: Slot, c: Chip): Compat = when (slot.kind) {
        SK.PROP -> if (slot.chips.isNotEmpty()) Compat(false, "Slot sudah terisi") else if (c.kind != TK.PROPERTY) Compat(false, "Slot ini memerlukan properti")
            else if (c.text.startsWith("input.") || c.text.startsWith("time.")) Compat(false, "${c.text} bersifat baca-saja") else Compat(true)
        SK.ENTITY -> if (slot.chips.isNotEmpty()) Compat(false, "Slot sudah terisi") else if (c.kind == TK.ENTITY && !c.zone) Compat(true) else Compat(false, "Slot ini memerlukan entity")
        SK.STR -> if (slot.chips.isNotEmpty()) Compat(false, "Slot sudah terisi") else if (c.kind == TK.VALUE && c.vt == VT.STR) Compat(true) else Compat(false, "Slot ini memerlukan string")
        SK.NUM -> if (slot.chips.isNotEmpty()) Compat(false, "Slot sudah terisi") else if (c.kind == TK.VALUE && c.vt == VT.NUM) Compat(true) else Compat(false, "Slot ini memerlukan angka")
        SK.EXPR -> if (c.kind == TK.ACTION) Compat(false, "Aksi tidak bisa masuk ekspresi") else { val e = eval(sc, slot.chips + c); Compat(e.ok, e.err) }
    }

    // ---------------------------------------------------------------- chip -> teks / IR
    fun exprText(chips: List<Chip>): String? {
        val sb = StringBuilder(); var i = 0
        while (i < chips.size) { val c = chips[i]
            when (c.kind) {
                TK.CONDITION -> { val n = ARITY[c.text] ?: return null; if (chips.size - i - 1 < n) return null
                    val a = chips.subList(i + 1, i + 1 + n).map { it.text }
                    sb.append(if (c.text == "tap" || c.text == "hold") "input.${c.text}(${a[0]})" else "${a[0]}.${c.text}(${a[1]})"); i += 1 + n; sb.append(' ') }
                else -> { sb.append(c.text).append(' '); i++ } } }
        return sb.toString().trim()
    }
    private fun slotExpr(s: Slot): Expr? { val t = exprText(s.chips) ?: return null; if (t.isEmpty()) return null; return try { Vire.parseExpr(t) } catch (e: Vire.ParseEx) { null } }

    class Built(val rule: Rule?, val errors: List<String>)
    fun build(sc: Scene, d: RuleDraft): Built {
        val errs = ArrayList<String>()
        val trig: Trigger = when (d.trigger) {
            "when" -> { val e = slotExpr(d.cond); if (e == null) { errs.add("Kondisi belum lengkap"); Trigger.EveryFrame } else Trigger.When(e) }
            "on_start" -> Trigger.OnStart; "every" -> Trigger.Every(d.every); else -> Trigger.EveryFrame }
        val r = Rule(trig); r.origin = "token"
        for ((n, row) in d.rows.withIndex()) {
            val s = row.slots; val label = "Aksi ${n + 1}"
            fun ex(i: Int): Expr? = slotExpr(s[i]).also { if (it == null) errs.add("$label: ekspresi belum lengkap") }
            fun ref(i: Int): Expr.Ref? { val t = s[i].chips.firstOrNull()?.text ?: run { errs.add("$label: slot kosong"); return null }
                return try { Vire.parseExpr(t) as? Expr.Ref } catch (e: Vire.ParseEx) { null } }
            when (row.action) {
                "set", "add", "sub", "mul" -> { val t = ref(0); val v = ex(1); if (t != null && v != null) r.actions.add(Stmt.Assign(t, ASSIGN[row.action]!!, v)) }
                "destroy" -> { val t = ref(0); if (t != null) r.actions.add(Stmt.Act("destroy", listOf(t))) }
                "play" -> { val t = s[0].chips.firstOrNull(); if (t == null) errs.add("$label: slot kosong") else r.actions.add(Stmt.Act("play", listOf(Vire.parseExpr(t.text)))) }
                "tween" -> { val t = ref(0); val v = ex(1); val du = s[2].chips.firstOrNull(); if (du == null) errs.add("$label: durasi kosong")
                    if (t != null && v != null && du != null) r.actions.add(Stmt.Act("tween", listOf(t, v, Vire.parseExpr(du.text)))) }
            }
        }
        if (errs.isNotEmpty()) return Built(null, errs)
        val iss = Check.ruleIssues(sc, r).filter { !it.warning }
        return if (iss.isEmpty()) Built(r, emptyList()) else Built(null, iss.map { it.message })
    }

    /** Status validitas tampilan live per draft. */
    fun status(sc: Scene, d: RuleDraft): List<String> = build(sc, d).errors

    // ---------------------------------------------------------------- IR -> chip
    private fun chipOf(sc: Scene, e: Expr): List<Chip> = when (e) {
        is Expr.Lit -> listOf(Chip(TK.VALUE, e.v.show(), e.v.type))
        is Expr.Ref -> if (e.path.isEmpty()) listOf(Chip(TK.ENTITY, e.entity, VT.ENT, sc.constraint(e.entity) != null && sc.entity(e.entity) == null))
            else listOf(Chip(TK.PROPERTY, Vire.print(e), runCatching { Check.refType(sc, e) }.getOrDefault(VT.ANY)))
        is Expr.Un -> listOf(Chip(TK.OPERATOR, if (e.op == "not") "not" else "-")) + wrap(sc, e.e, e.e is Expr.Bin)
        is Expr.Bin -> { val p = PREC[e.op] ?: 0
            wrap(sc, e.l, e.l is Expr.Bin && (PREC[(e.l as Expr.Bin).op] ?: 0) < p) + Chip(TK.OPERATOR, e.op) + wrap(sc, e.r, e.r is Expr.Bin && (PREC[(e.r as Expr.Bin).op] ?: 0) <= p) }
        is Expr.Call -> when (e.fn) {
            "touches", "in", "detects" -> listOf(Chip(TK.CONDITION, e.fn, VT.BOOL)) + chipOf(sc, e.args[0]) + chipOf(sc, e.args[1])
            "input.tap", "input.hold" -> listOf(Chip(TK.CONDITION, e.fn.removePrefix("input."), VT.BOOL)) + chipOf(sc, e.args[0])
            else -> listOf(Chip(TK.VALUE, Vire.print(e), runCatching { Check.typeOf(sc, e) }.getOrDefault(VT.ANY)))
        }
    }
    private fun wrap(sc: Scene, e: Expr, p: Boolean): List<Chip> = if (p) listOf(Chip(TK.OPERATOR, "(")) + chipOf(sc, e) + Chip(TK.OPERATOR, ")") else chipOf(sc, e)
    fun chipsOf(sc: Scene, e: Expr) = chipOf(sc, e)

    fun draftOf(sc: Scene, r: Rule): RuleDraft {
        val d = RuleDraft()
        when (val t = r.trigger) { is Trigger.When -> { d.trigger = "when"; d.cond.chips.addAll(chipOf(sc, t.cond)) }
            Trigger.EveryFrame -> d.trigger = "every_frame"; Trigger.OnStart -> d.trigger = "on_start"; is Trigger.Every -> { d.trigger = "every"; d.every = t.seconds } }
        for (s in r.actions) when (s) {
            is Stmt.Assign -> { val a = ASSIGN.entries.first { it.value == s.op }.key; val row = newRow(a)
                row.slots[0].chips.add(Chip(TK.PROPERTY, Vire.print(s.target), runCatching { Check.refType(sc, s.target) }.getOrDefault(VT.ANY)))
                row.slots[1].chips.addAll(chipOf(sc, s.value)); d.rows.add(row) }
            is Stmt.Act -> { val row = newRow(s.fn)
                when (s.fn) { "destroy" -> row.slots[0].chips.addAll(chipOf(sc, s.args[0])); "play" -> row.slots[0].chips.addAll(chipOf(sc, s.args[0]))
                    "tween" -> { row.slots[0].chips.addAll(chipOf(sc, s.args[0])); row.slots[1].chips.addAll(chipOf(sc, s.args[1])); row.slots[2].chips.addAll(chipOf(sc, s.args[2])) } }
                d.rows.add(row) }
        }
        return d
    }

    // ---------------------------------------------------------------- palet
    fun palette(sc: Scene): Map<TK, List<Chip>> {
        val ent = sc.entities.map { Chip(TK.ENTITY, it.name, VT.ENT) } + sc.constraints.filter { it is Constraint.ZoneC || it is Constraint.DetectC }.map { Chip(TK.ENTITY, it.name, VT.ENT, true) }
        val props = ArrayList<Chip>()
        for (e in sc.entities) for ((k, p) in e.props) { props.add(Chip(TK.PROPERTY, "${e.name}.$k", p.type)); if (p.type == VT.VEC2) { props.add(Chip(TK.PROPERTY, "${e.name}.$k.x", VT.NUM)); props.add(Chip(TK.PROPERTY, "${e.name}.$k.y", VT.NUM)) } }
        Check.PSEUDO.forEach { (n, m) -> m.forEach { (k, t) -> props.add(Chip(TK.PROPERTY, "$n.$k", t)); if (t == VT.VEC2) { props.add(Chip(TK.PROPERTY, "$n.$k.x", VT.NUM)); props.add(Chip(TK.PROPERTY, "$n.$k.y", VT.NUM)) } } }
        val cond = listOf("touches", "in", "detects", "tap", "hold").map { Chip(TK.CONDITION, it, VT.BOOL) }
        val vals = listOf(Chip(TK.VALUE, "0", VT.NUM), Chip(TK.VALUE, "1", VT.NUM), Chip(TK.VALUE, "10", VT.NUM), Chip(TK.VALUE, "-12", VT.NUM), Chip(TK.VALUE, "0.4", VT.NUM),
            Chip(TK.VALUE, "true", VT.BOOL), Chip(TK.VALUE, "false", VT.BOOL), Chip(TK.VALUE, "vec2(0, 0)", VT.VEC2), Chip(TK.VALUE, "vec2(10, 0)", VT.VEC2), Chip(TK.VALUE, "\"teks\"", VT.STR))
        val ops = listOf("+", "-", "*", "/", "<", ">", "<=", ">=", "==", "!=", "and", "or", "not", "(", ")").map { Chip(TK.OPERATOR, it) }
        val acts = listOf("set", "add", "sub", "mul", "destroy", "play", "tween").map { Chip(TK.ACTION, it) }
        return linkedMapOf(TK.ENTITY to ent, TK.PROPERTY to props, TK.ACTION to acts, TK.CONDITION to cond, TK.VALUE to vals, TK.OPERATOR to ops)
    }
    /** Nilai literal kustom dari input pengguna -> chip bertipe. */
    fun valueChip(text: String): Chip? = try { val e = Vire.parseExpr(text); val v = Vire.constEval(e); if (v != null) Chip(TK.VALUE, v.show(), v.type) else null } catch (e: Exception) { null }
}
