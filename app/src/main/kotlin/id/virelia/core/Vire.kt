package id.virelia.core

/** Bahasa Vire: lexer + parser (teks -> IR) dan printer (IR -> teks). Keyword case-insensitive, indentasi opsional. */
object Vire {
    val FUNCS = mapOf("vec2" to 2, "abs" to 1, "min" to 2, "max" to 2, "clamp" to 3, "sqrt" to 1, "sin" to 1, "cos" to 1, "len" to 1, "dist" to 2, "floor" to 1)
    val METHODS = setOf("touches", "in", "detects")           // E.touches(F)
    val INPUT_CALLS = setOf("tap", "hold")                    // input.tap(E)
    val ACTS = setOf("destroy", "play", "tween")
    private val TOP = setOf("entity", "rule", "path", "zone", "detect", "relation")

    class Tok(val k: Char, val t: String, val line: Int, val col: Int)
    class ParseEx(msg: String, val line: Int) : Exception(msg)
    class ParseResult(val scene: Scene?, val errors: List<Issue>)

    // ------------------------------------------------------------ lexer
    fun lex(src: String): List<Tok> {
        val out = ArrayList<Tok>(); var i = 0; var line = 1; var ls = 0
        while (i < src.length) {
            val c = src[i]
            when {
                c == '\n' -> { line++; i++; ls = i }
                c.isWhitespace() -> i++
                c == '#' || (c == '/' && i + 1 < src.length && src[i + 1] == '/') -> { while (i < src.length && src[i] != '\n') i++ }
                c.isLetter() || c == '_' -> { val s = i; while (i < src.length && (src[i].isLetterOrDigit() || src[i] == '_')) i++; out.add(Tok('i', src.substring(s, i), line, s - ls + 1)) }
                c.isDigit() -> {
                    val s = i; while (i < src.length && src[i].isDigit()) i++
                    if (i < src.length && src[i] == '.' && i + 1 < src.length && src[i + 1].isDigit()) { i++; while (i < src.length && src[i].isDigit()) i++ }
                    out.add(Tok('n', src.substring(s, i), line, s - ls + 1))
                }
                c == '"' -> { val sb = StringBuilder(); val s = i; i++
                    while (i < src.length && src[i] != '"' && src[i] != '\n') { if (src[i] == '\\' && i + 1 < src.length) { i++; sb.append(src[i]) } else sb.append(src[i]); i++ }
                    if (i >= src.length || src[i] != '"') throw ParseEx("String tidak ditutup", line)
                    i++; out.add(Tok('s', sb.toString(), line, s - ls + 1)) }
                else -> {
                    val two = if (i + 1 < src.length) src.substring(i, i + 2) else ""
                    if (two in setOf("==", "!=", "<=", ">=", "+=", "-=", "*=", "/=")) { out.add(Tok('y', two, line, i - ls + 1)); i += 2 }
                    else if (c in "{}()[],.:=<>+-*/@") { out.add(Tok('y', c.toString(), line, i - ls + 1)); i++ }
                    else throw ParseEx("Karakter tidak dikenal '$c'", line)
                }
            }
        }
        out.add(Tok('e', "", line, 1)); return out
    }

    // ------------------------------------------------------------ parser
    private class P(val toks: List<Tok>) {
        var i = 0; var depth = 0
        val errors = ArrayList<Issue>()
        val cur get() = toks[i]
        fun fail(msg: String, t: Tok = cur): Nothing = throw ParseEx(msg, t.line)
        fun isSym(s: String) = cur.k == 'y' && cur.t == s
        fun isKw(s: String) = cur.k == 'i' && cur.t.equals(s, true)
        fun next(): Tok { val t = cur; if (t.k != 'e') i++; return t }
        fun sym(s: String) { if (!isSym(s)) fail("Diharapkan '$s' tetapi menemukan ${desc()}"); if (s == "{") depth++; if (s == "}") depth--; i++ }
        fun trySym(s: String): Boolean { if (isSym(s)) { sym(s); return true }; return false }
        fun kw(s: String) { if (!isKw(s)) fail("Diharapkan '$s' tetapi menemukan ${desc()}"); i++ }
        fun ident(what: String): String { if (cur.k != 'i') fail("Diharapkan $what tetapi menemukan ${desc()}"); return next().t }
        fun number(): Double { var neg = false; if (isSym("-")) { neg = true; i++ }; if (cur.k != 'n') fail("Diharapkan angka"); val v = next().t.toDouble(); return if (neg) -v else v }
        fun desc() = when (cur.k) { 'e' -> "akhir berkas"; 's' -> "string"; else -> "'${cur.t}'" }

        fun file(): Scene {
            val sc = Scene("")
            while (cur.k != 'e') {
                try {
                    val line = cur.line
                    when {
                        isKw("entity") -> { i++; sc.entities.add(entity().also { it.line = line }) }
                        isKw("rule") -> { i++; sc.rules.add(rule().also { it.line = line }) }
                        isKw("path") -> { i++; sc.constraints.add(path().also { it.line = line }) }
                        isKw("zone") -> { i++; sc.constraints.add(zone().also { it.line = line }) }
                        isKw("detect") -> { i++; sc.constraints.add(detect().also { it.line = line }) }
                        isKw("relation") -> { i++; sc.constraints.add(relation().also { it.line = line }) }
                        else -> fail("Diharapkan entity, rule, path, zone, detect, atau relation tetapi menemukan ${desc()}")
                    }
                } catch (e: ParseEx) {
                    errors.add(Issue(e.message ?: "Sintaks salah", e.line))
                    i++; // sync ke deklarasi top-level berikutnya
                    while (cur.k != 'e') { if (isSym("{")) depth++; if (isSym("}")) depth--; if (depth <= 0 && cur.k == 'i' && cur.t.lowercase() in TOP) break; i++ }
                    depth = 0
                }
            }
            return sc
        }

        fun entity(): EntityDef {
            val e = EntityDef(ident("nama entity")); sym("{")
            while (!isSym("}")) {
                if (cur.k == 'e') fail("Blok entity '${e.name}' tidak ditutup")
                if (trySym("@")) {
                    val a = ident("nama atribut").lowercase()
                    when (a) {
                        "sprite" -> { if (cur.k != 's') fail("@sprite memerlukan string"); e.sprite = next().t.ifEmpty { null } }
                        "size" -> { val ex = expr(); val v = constEval(ex) as? Value.Vec ?: fail("@size memerlukan vec2(w, h)"); e.size = v }
                        "color" -> { if (cur.k != 's') fail("@color memerlukan string #RRGGBB"); e.color = next().t }
                        "parent" -> e.parent = ident("nama parent")
                        "solid" -> { e.solid = ident("true/false").equals("true", true) }
                        "layer" -> e.layer = number().toInt()
                        else -> fail("Atribut tidak dikenal @$a")
                    }
                } else {
                    val n = ident("nama properti"); sym(":")
                    val tn = ident("tipe"); val t = VT.parse(tn) ?: fail("Tipe tidak dikenal '$tn' (num, bool, str, vec2)")
                    var d: Value = Value.default(t)
                    if (trySym("=")) { val ex = expr(); d = constEval(ex) ?: fail("Nilai awal '$n' harus konstanta") }
                    if (d.type != t) fail("Nilai awal '$n' bertipe ${d.type.label}, diharapkan ${t.label}")
                    e.props[n] = PropDef(t, d)
                }
            }
            sym("}"); return e
        }

        fun rule(): Rule {
            val trig: Trigger = when {
                isKw("when") -> { i++; Trigger.When(expr()) }
                isKw("every_frame") -> { i++; Trigger.EveryFrame }
                isKw("on_start") -> { i++; Trigger.OnStart }
                isKw("every") -> { i++; Trigger.Every(number()) }
                else -> fail("Diharapkan when, every_frame, on_start, atau every")
            }
            val r = Rule(trig); sym("{")
            while (!isSym("}")) { if (cur.k == 'e') fail("Blok rule tidak ditutup"); r.actions.add(stmt()) }
            sym("}"); return r
        }

        fun stmt(): Stmt {
            val line = cur.line; val n = ident("pernyataan")
            if (isSym("(") && n.lowercase() in ACTS) { sym("("); val a = args(); return Stmt.Act(n.lowercase(), a).also { it.line = line } }
            val path = ArrayList<String>(); while (trySym(".")) path.add(ident("nama properti"))
            val op = cur.t
            if (cur.k != 'y' || op !in setOf("=", "+=", "-=", "*=", "/=")) fail("Setelah '$n' diharapkan '=' / '+=' / '-=' (atau aksi seperti destroy(...))")
            i++; return Stmt.Assign(Expr.Ref(n, path), op, expr()).also { it.line = line }
        }

        fun args(): List<Expr> { val a = ArrayList<Expr>(); if (!isSym(")")) { a.add(expr()); while (trySym(",")) a.add(expr()) }; sym(")"); return a }

        fun pts(): MutableList<Value.Vec> {
            val l = ArrayList<Value.Vec>(); sym("[")
            while (!isSym("]")) { sym("("); val x = number(); sym(","); val y = number(); sym(")"); l.add(Value.Vec(x, y)); trySym(",") ; if (cur.k == 'e') fail("Daftar titik tidak ditutup") }
            sym("]"); return l
        }
        fun path(): Constraint { val n = ident("nama path"); kw("for"); val e = ident("entity"); var sp = 2.0; var lp = false
            while (!isSym("[")) { if (isKw("speed")) { i++; sp = number() } else if (isKw("loop")) { i++; lp = true } else fail("Diharapkan speed, loop, atau [titik]") }
            return Constraint.PathC(n, e, pts(), sp, lp) }
        fun zone(): Constraint { val n = ident("nama zona"); val k = ident("jenis (safe/hazard/trigger)").lowercase()
            if (k !in setOf("safe", "hazard", "trigger")) fail("Jenis zona harus safe, hazard, atau trigger"); return Constraint.ZoneC(n, k, pts()) }
        fun detect(): Constraint { val n = ident("nama"); kw("around"); val e = ident("entity"); kw("radius"); return Constraint.DetectC(n, e, number()) }
        fun relation(): Constraint { val n = ident("nama"); val a = ident("entity"); kw("follows"); val b = ident("entity"); var sp = 1.5; if (isKw("speed")) { i++; sp = number() }; return Constraint.RelationC(n, a, b, sp) }

        // ---- ekspresi
        fun expr(): Expr = orE()
        fun orE(): Expr { var l = andE(); while (isKw("or")) { i++; l = Expr.Bin("or", l, andE()) }; return l }
        fun andE(): Expr { var l = notE(); while (isKw("and")) { i++; l = Expr.Bin("and", l, notE()) }; return l }
        fun notE(): Expr { if (isKw("not")) { i++; return Expr.Un("not", notE()) }; return cmp() }
        fun cmp(): Expr { var l = add(); while (cur.k == 'y' && cur.t in setOf("<", ">", "<=", ">=", "==", "!=")) { val o = next().t; l = Expr.Bin(o, l, add()) }; return l }
        fun add(): Expr { var l = mul(); while (cur.k == 'y' && (cur.t == "+" || cur.t == "-")) { val o = next().t; l = Expr.Bin(o, l, mul()) }; return l }
        fun mul(): Expr { var l = unary(); while (cur.k == 'y' && (cur.t == "*" || cur.t == "/")) { val o = next().t; l = Expr.Bin(o, l, unary()) }; return l }
        fun unary(): Expr { if (isSym("-")) { i++; val e = unary(); return if (e is Expr.Lit && e.v is Value.Num) Expr.Lit(Value.Num(-e.v.v)) else Expr.Un("-", e) }; return primary() }
        fun primary(): Expr {
            val t = cur
            when (t.k) {
                'n' -> { i++; return Expr.Lit(Value.Num(t.t.toDouble())) }
                's' -> { i++; return Expr.Lit(Value.Str(t.t)) }
                'y' -> { if (t.t == "(") { i++; val e = expr(); sym(")"); return e }; fail("Ekspresi tidak valid dekat ${desc()}") }
                'i' -> {
                    i++; val lc = t.t.lowercase()
                    if (lc == "true") return Expr.Lit(Value.Bool(true)); if (lc == "false") return Expr.Lit(Value.Bool(false))
                    if (isSym("(") && lc in FUNCS) { i++; return Expr.Call(lc, args()) }
                    val path = ArrayList<String>()
                    while (isSym(".")) {
                        i++; val m = ident("nama anggota")
                        if (isSym("(")) {
                            i++; val a = args()
                            if (t.t == "input") { if (m.lowercase() !in INPUT_CALLS) fail("input.$m tidak dikenal (tap, hold)", t); return Expr.Call("input." + m.lowercase(), a) }
                            if (m.lowercase() !in METHODS) fail("Metode '$m' tidak dikenal (touches, in, detects)", t)
                            return Expr.Call(m.lowercase(), listOf<Expr>(Expr.Ref(t.t, path.toList())) + a)
                        }
                        path.add(m)
                    }
                    return Expr.Ref(t.t, path)
                }
                else -> fail("Ekspresi tidak lengkap")
            }
        }
    }

    fun constEval(e: Expr): Value? = when (e) {
        is Expr.Lit -> e.v
        is Expr.Un -> if (e.op == "-") (constEval(e.e) as? Value.Num)?.let { Value.Num(-it.v) } else null
        is Expr.Call -> if (e.fn == "vec2" && e.args.size == 2) { val a = constEval(e.args[0]) as? Value.Num; val b = constEval(e.args[1]) as? Value.Num
            if (a != null && b != null) Value.Vec(a.v, b.v) else null } else null
        else -> null
    }

    /** Parse teks Vire menjadi Scene (berbagi nama/ukuran dengan base). scene == null bila ada galat sintaks. */
    fun parse(src: String, base: Scene): ParseResult {
        val toks = try { lex(src) } catch (e: ParseEx) { return ParseResult(null, listOf(Issue(e.message ?: "", e.line))) }
        val p = P(toks); val sc = p.file()
        if (p.errors.isNotEmpty()) return ParseResult(null, p.errors)
        val out = Scene(base.name); out.w = base.w; out.h = base.h; out.joystick = base.joystick
        out.entities.addAll(sc.entities); out.rules.addAll(sc.rules); out.constraints.addAll(sc.constraints)
        return ParseResult(out, emptyList())
    }

    /** Parse + validasi tipe/referensi. Tidak pernah mengembalikan scene setengah jadi. */
    class Compiled(val scene: Scene?, val issues: List<Issue>) { val ok get() = scene != null && issues.none { !it.warning } }
    fun compile(src: String, base: Scene, assets: Set<String>? = null): Compiled {
        val r = parse(src, base); val sc = r.scene ?: return Compiled(null, r.errors)
        val iss = Check.validate(sc, assets)
        return if (iss.any { !it.warning }) Compiled(null, iss) else Compiled(sc, iss)
    }

    fun parseExpr(src: String): Expr { val p = P(lex(src)); val e = p.expr(); if (p.cur.k != 'e') p.fail("Sisa teks tidak terduga ${p.desc()}"); return e }
    fun parseRule(src: String): Rule { val p = P(lex(src)); p.kw("rule"); val r = p.rule(); if (p.cur.k != 'e') p.fail("Sisa teks tidak terduga"); return r }
    fun parseStmt(src: String): Stmt { val p = P(lex("$src\n")); val s = p.stmt(); if (p.cur.k != 'e') p.fail("Sisa teks tidak terduga"); return s }

    // ------------------------------------------------------------ printer
    private fun prec(op: String) = when (op) { "or" -> 1; "and" -> 2; "<", ">", "<=", ">=", "==", "!=" -> 4; "+", "-" -> 5; "*", "/" -> 6; else -> 9 }
    fun print(e: Expr, parent: Int = 0, right: Boolean = false): String = when (e) {
        is Expr.Lit -> e.v.show()
        is Expr.Ref -> (listOf(e.entity) + e.path).joinToString(".")
        is Expr.Un -> if (e.op == "not") { val s = "not " + print(e.e, 3); if (parent > 3) "($s)" else s } else "-" + print(e.e, 8)
        is Expr.Bin -> { val p = prec(e.op); val s = print(e.l, p) + " " + e.op + " " + print(e.r, p, true); if (p < parent || (p == parent && right)) "($s)" else s }
        is Expr.Call -> when {
            e.fn in METHODS -> print(e.args[0], 9) + "." + e.fn + "(" + e.args.drop(1).joinToString(", ") { print(it) } + ")"
            else -> e.fn + "(" + e.args.joinToString(", ") { print(it) } + ")"
        }
    }
    fun print(s: Stmt): String = when (s) { is Stmt.Assign -> "${print(s.target)} ${s.op} ${print(s.value)}"; is Stmt.Act -> s.fn + "(" + s.args.joinToString(", ") { print(it) } + ")" }
    fun print(t: Trigger): String = when (t) { is Trigger.When -> "when " + print(t.cond); Trigger.EveryFrame -> "every_frame"; Trigger.OnStart -> "on_start"; is Trigger.Every -> "every " + fmt(t.seconds) }
    fun print(r: Rule): String = "rule " + print(r.trigger) + " {\n" + r.actions.joinToString("") { "  " + print(it) + "\n" } + "}"
    fun print(e: EntityDef): String {
        val sb = StringBuilder("entity ${e.name} {\n")
        val b = EntityDef("x")
        for ((k, p) in e.props) {
            val isB = k in b.props; val bd = b.props[k]
            if (isB && k != "pos" && bd!!.default == p.default && bd.type == p.type) continue
            sb.append("  $k: ${p.type.label}")
            if (p.default != Value.default(p.type)) sb.append(" = ${p.default.show()}")
            sb.append("\n")
        }
        e.sprite?.let { sb.append("  @sprite ${Value.Str(it).show()}\n") }
        sb.append("  @size ${e.size.show()}\n  @color ${Value.Str(e.color).show()}\n")
        e.parent?.let { sb.append("  @parent $it\n") }
        if (e.solid) sb.append("  @solid true\n"); if (e.layer != 0) sb.append("  @layer ${e.layer}\n")
        return sb.append("}").toString()
    }
    private fun pts(l: List<Value.Vec>) = "[" + l.joinToString(", ") { "(${fmt(it.x)}, ${fmt(it.y)})" } + "]"
    fun print(c: Constraint): String = when (c) {
        is Constraint.PathC -> "path ${c.name} for ${c.entity} speed ${fmt(c.speed)}${if (c.loop) " loop" else ""} ${pts(c.pts)}"
        is Constraint.ZoneC -> "zone ${c.name} ${c.kind} ${pts(c.pts)}"
        is Constraint.DetectC -> "detect ${c.name} around ${c.entity} radius ${fmt(c.radius)}"
        is Constraint.RelationC -> "relation ${c.name} ${c.from} follows ${c.to} speed ${fmt(c.speed)}"
    }
    fun print(s: Scene): String {
        val parts = ArrayList<String>()
        s.entities.forEach { parts.add(print(it)) }; s.constraints.forEach { parts.add(print(it)) }; s.rules.forEach { parts.add(print(it)) }
        return parts.joinToString("\n\n") + if (parts.isEmpty()) "" else "\n"
    }
}
