import id.virelia.core.*
import java.io.File

var fails = 0; var passes = 0
fun check(name: String, ok: Boolean, extra: String = "") { if (ok) passes++ else { fails++; println("FAIL: $name $extra") } }
fun scene(v: String = Templates.PLATFORMER): Scene { val c = Vire.compile(v, Scene("Main")); if (c.scene == null) println("COMPILE FAIL: " + c.issues.joinToString { "${it.line}:${it.message}" }); return c.scene!! }

fun main() {
    // --- Vire parse/print roundtrip + PRD example
    val prd = """
entity Player { pos: vec2  vel: vec2  on_ground: bool }
entity Ground { pos: vec2 = vec2(180, 560) @size vec2(360,40) @solid true }
rule when Player.touches(Ground) { Player.on_ground = true  Player.vel.y = 0 }
RULE WHEN input.tap(Player) AND Player.on_ground { Player.vel.y = -12 }
rule every_frame { Player.vel.y += 0.4  Player.pos += Player.vel }
"""
    val s = scene(prd); check("prd compiles", s.rules.size == 3 && s.entities.size == 2)
    val t1 = Vire.print(s); val s2 = scene(t1); check("roundtrip stable", Vire.print(s2) == t1, t1)
    check("deepCopy", Vire.print(s.deepCopy()) == t1)
    // --- type errors
    fun err(src: String): String? = Vire.compile(src, Scene("x")).issues.firstOrNull { !it.warning }?.message
    val hdr = "entity Player { pos: vec2 vel: vec2 hp: num }\n"
    check("vec2+str rejected", err(hdr + "rule every_frame { Player.pos = Player.pos + \"Hello\" }")?.contains("vec2") == true, err(hdr + "rule every_frame { Player.pos = Player.pos + \"Hello\" }") ?: "null")
    check("cond must be bool", err(hdr + "rule when Player.hp { Player.hp = 1 }")?.contains("bool") == true)
    check("unknown entity", err(hdr + "rule when Foo.hp > 1 { Player.hp = 1 }")?.contains("Foo") == true)
    check("unknown prop", err(hdr + "rule every_frame { Player.zzz = 1 }")?.contains("zzz") == true)
    check("assign type", err(hdr + "rule every_frame { Player.hp = true }")?.contains("Tidak bisa") == true)
    check("readonly input", err(hdr + "rule every_frame { input.down = true }")?.contains("baca-saja") == true)
    check("syntax error reported", err(hdr + "rule when { }") != null)
    check("syntax err no partial", Vire.compile(hdr + "rule when {", Scene("x")).scene == null)
    check("dup name", err(hdr + "entity Player { }")?.contains("duplikat") == true)
    check("keyword case-insens", err("ENTITY A { POS: vec2 }") == null)
    // --- runtime: PRD platformer
    val pl = scene()
    val w = World(pl); val inp = InputState()
    repeat(120) { w.step(inp) }
    val p = w.inst("Player")!!; val g = w.inst("Ground")!!
    val py = (p.props["pos"] as Value.Vec).y; val top = (g.props["pos"] as Value.Vec).y - 20 - 20
    check("player settles on ground", kotlin.math.abs(py - top) < 1.0, "py=$py top=$top")
    check("on_ground true", p.props["on_ground"] == Value.Bool(true))
    inp.taps.add(Value.Vec((p.props["pos"] as Value.Vec).x, py)); w.step(inp)
    val vy = (p.props["vel"] as Value.Vec).y; check("jump applied", vy < -5, "vy=$vy")
    var minY = py; repeat(120) { w.step(inp); minY = minOf(minY, (p.props["pos"] as Value.Vec).y) }
    check("jumped high", py - minY > 100, "h=${py - minY}")
    // --- tween, destroy, every, on_start
    val sc3 = scene("entity A { vel2: vec2 } entity B { }\nrule on_start { tween(A.pos, vec2(300, 100), 0.5)  A.rot = 45 }\nrule every 0.5 { A.vel2.x += 1 }\nrule when A.touches(B) { destroy(B) }")
    val w3 = World(sc3); repeat(31) { w3.step() }
    val a = w3.inst("A")!!; check("tween done", (a.props["pos"] as Value.Vec).x > 299, a.props["pos"].toString()); check("every", (a.props["vel2"] as Value.Vec).x == 1.0, a.props["vel2"].toString()); check("rot", a.props["rot"] == Value.Num(45.0))
    check("destroy overlapping", w3.inst("B") == null && w3.aliveCount() == 1)
    val h = w3.all().first().handle; check("stale handle invalid", w3.get(h) != null)
    // generational: destroyed handle invalid after slot reuse
    val sc4 = scene("entity X { } entity Y { }"); val w4 = World(sc4); val hx = w4.inst("X")!!.handle; w4.destroy(w4.inst("X")!!); w4.spawn(EntityDef("Z")); check("generation guards stale", w4.get(hx) == null)
    // hierarchy transform
    val sc5 = scene("entity P { pos: vec2 = vec2(100, 100) scale: vec2 = vec2(2, 2) } entity C { pos: vec2 = vec2(10, 0) @parent P }"); val w5 = World(sc5); val cw = w5.wt(w5.inst("C")!!)
    check("hierarchical transform", kotlin.math.abs(cw.x - 120.0) < 1e-6 && kotlin.math.abs(cw.y - 100.0) < 1e-6, "${cw.x},${cw.y}")
    // constraints runtime: path, relation, zone, detect
    val sc6 = scene("entity M { pos: vec2 = vec2(0,0) } entity T { pos: vec2 = vec2(200,0) } entity F { pos: vec2 = vec2(0,100) }\npath P for M speed 5 [(0,0), (50,0)]\nzone Z trigger [(40,-20),(120,-20),(120,20),(40,20)]\nrelation R F follows T speed 5\ndetect D around T radius 300\nrule when M.in(Z) { M.rot = 1 }\nrule when T.detects(M) { T.rot = 2 }")
    val w6 = World(sc6); repeat(60) { w6.step() }
    check("path moves", (w6.inst("M")!!.props["pos"] as Value.Vec).x >= 49, w6.inst("M")!!.props["pos"].toString()); check("zone rule", w6.inst("M")!!.props["rot"] == Value.Num(1.0)); check("detect rule", w6.inst("T")!!.props["rot"] == Value.Num(2.0))
    check("relation follows", (w6.inst("F")!!.props["pos"] as Value.Vec).x > 50)
    // hot reload keeps state
    val w7 = World(scene()); repeat(100) { w7.step() }; val before = (w7.inst("Player")!!.props["pos"] as Value.Vec)
    val ns = scene(Templates.PLATFORMER + "\nrule on_start { Player.rot = 5 }"); val w8 = w7.hotReload(ns)
    check("hot reload keeps state", w8.inst("Player")!!.props["pos"] == before && w8.frame == w7.frame)
    // --- tokens
    val ts = scene()
    fun chips(vararg c: Chip) = c.toList()
    val ppos = Chip(TK.PROPERTY, "Player.pos", VT.VEC2); val plus = Chip(TK.OPERATOR, "+"); val v10 = Chip(TK.VALUE, "vec2(10, 0)", VT.VEC2); val hello = Chip(TK.VALUE, "\"Hello\"", VT.STR)
    check("token vec2+vec2 ok", Tokens.eval(ts, chips(ppos, plus, v10)).ok)
    val bad = Tokens.eval(ts, chips(ppos, plus, hello)); check("token vec2+str blocked", !bad.ok && bad.err.contains("vec2") && bad.err.contains("str"), bad.err)
    val slot = Slot(SK.EXPR, VT.VEC2, mutableListOf(ppos, plus)); check("slot rejects str", !Tokens.slotAccepts(ts, slot, hello).ok); check("slot accepts vec2", Tokens.slotAccepts(ts, slot, v10).ok)
    // and-chain: x > 1 and y < 2
    val vx = Chip(TK.PROPERTY, "Player.vel.x", VT.NUM)
    val and = chips(vx, Chip(TK.OPERATOR, ">"), Chip(TK.VALUE, "1", VT.NUM), Chip(TK.OPERATOR, "and"), vx, Chip(TK.OPERATOR, "<"), Chip(TK.VALUE, "2", VT.NUM))
    check("and chain valid", Tokens.eval(ts, and).let { it.ok && it.complete && it.type == VT.BOOL })
    check("prefix and+num ok (extendable)", Tokens.eval(ts, and.take(5)).ok)
    check("bool and num final invalid", !Tokens.eval(ts, and.take(4) + Chip(TK.VALUE, "3", VT.NUM)).let { it.ok && it.complete })
    check("operator after operator blocked", !Tokens.eval(ts, chips(vx, plus, plus)).ok)
    check("entity chip alone blocked", !Tokens.eval(ts, chips(Chip(TK.ENTITY, "Ground", VT.ENT))).ok)
    val cond = chips(Chip(TK.CONDITION, "touches", VT.BOOL), Chip(TK.ENTITY, "Player", VT.ENT), Chip(TK.ENTITY, "Ground", VT.ENT)); check("condition chips ok", Tokens.eval(ts, cond).let { it.ok && it.complete && it.type == VT.BOOL })
    check("condition incomplete ok prefix", Tokens.eval(ts, cond.take(2)).let { it.ok && !it.complete })
    // build rule from draft & roundtrip chips
    val draft = Tokens.draftOf(ts, ts.rules[1]); val bld = Tokens.build(ts, draft); check("draft->rule roundtrip", bld.rule != null && Vire.print(bld.rule!!) == Vire.print(ts.rules[1]), bld.errors.joinToString() + (bld.rule?.let { Vire.print(it) } ?: ""))
    val d2 = RuleDraft(); d2.trigger = "when"; d2.cond.chips.addAll(cond); val row = Tokens.newRow("set"); row.slots[0].chips.add(Chip(TK.PROPERTY, "Player.on_ground", VT.BOOL)); row.slots[1].chips.add(Chip(TK.VALUE, "true", VT.BOOL)); d2.rows.add(row)
    check("build from chips", Tokens.build(ts, d2).rule?.let { Vire.print(it).contains("Player.on_ground = true") } == true)
    row.slots[1].chips.clear(); row.slots[1].chips.add(Chip(TK.VALUE, "5", VT.NUM)); check("type mismatch caught", Tokens.build(ts, d2).rule == null)
    check("palette has 6 kinds", Tokens.palette(ts).size == 6 && Tokens.palette(ts).values.all { it.isNotEmpty() })
    // --- demo
    val ds = scene(Templates.PLATFORMER); val demo = DemoSession(ds, "Player")
    demo.userTap(); demo.userMove(Value.Vec(220.0, 300.0)); demo.userSet("on_ground", Value.Bool(false))
    val dr = demo.finish(); check("demo candidates", dr.candidates.size >= 2 && dr.candidates.all { it.valid }, dr.candidates.joinToString { it.title })
    check("demo trigger tap", dr.candidates[0].detail.contains("input.tap(Player)"))
    check("demo relative + absolute", dr.candidates.any { it.detail.contains("+= vec2(100, 0)") } && dr.candidates.any { it.detail.contains("Player.pos = vec2(220, 300)") }, dr.candidates.joinToString("\n") { it.detail })
    check("demo sandbox isolates design", (ds.entity("Player")!!.props["pos"]!!.default as Value.Vec).x == 120.0)
    val d3 = DemoSession(ds, "Player"); d3.userMove(Value.Vec(10.0, 10.0)); val r3 = d3.finish(); check("demo ambiguous gives choices", r3.candidates.map { it.detail }.toSet().size >= 3 && r3.candidates.any { it.detail.startsWith("rule on_start") } && r3.candidates.any { it.detail.contains("input.tap") })
    // sim changes are ignored
    val d4 = DemoSession(scene(), "Player"); d4.simulate = true; repeat(30) { d4.tick() }; d4.userTap(); check("sim events not user", d4.events.filter { it.kind == "prop" }.all { !it.user } && d4.events.any { !it.user })
    val r4 = d4.finish(); check("sim ignored in result", r4.candidates.isEmpty() || r4.candidates.none { it.detail.contains("vel.y +=") })
    // touches demo
    val ts2 = scene("entity A { pos: vec2 = vec2(50,50) } entity B { pos: vec2 = vec2(250,50) }"); val d5 = DemoSession(ts2, "A"); d5.userMove(Value.Vec(250.0, 50.0)); d5.userSet("rot", Value.Num(90.0)); val r5 = d5.finish()
    check("demo touches", r5.candidates.any { it.detail.contains("A.touches(B)") }, r5.candidates.joinToString { it.detail })
    // --- spatial
    val sp = scene(Templates.PLATFORMER)
    fun line(vararg p: Double) = p.toList().chunked(2).map { Value.Vec(it[0], it[1]) }
    val pr = Spatial.interpret("path", (0..20).map { Value.Vec(100.0 + it * 8, 300.0) }, sp, "Player", 1.0); check("path gesture", pr.options.size == 1 && pr.options[0].constraint is Constraint.PathC)
    check("path needs target", Spatial.interpret("path", (0..20).map { Value.Vec(10.0 + it * 8, 100.0) }, sp, null, 1.0).needsTarget)
    val circ = (0..40).map { val a = it / 40.0 * 6.2832; Value.Vec(120 + 60 * Math.cos(a), 300 + 60 * Math.sin(a)) }
    val zr = Spatial.interpret("zone", circ, sp, null, 1.0); check("closed around entity -> detect + zones", zr.options.first().constraint is Constraint.DetectC && zr.options.size == 4, zr.error ?: zr.options.joinToString { it.label })
    check("open under zone tool rejected", Spatial.interpret("zone", (0..20).map { Value.Vec(10.0 + it * 8, 100.0) }, sp, null, 1.0).error != null)
    val rr = Spatial.interpret("relation", line(120.0, 300.0, 150.0, 400.0, 180.0, 560.0), sp, null, 1.0); check("relation gesture", rr.options.firstOrNull()?.constraint is Constraint.RelationC, rr.error ?: "")
    check("constraints in scene coords roundtrip", run { val c = pr.options[0].constraint; val s9 = sp.deepCopy(); s9.constraints.add(c); Vire.print(s9.deepCopy()).contains("path Path for Player") })
    // --- history: atomic + undo/redo
    val proj = Project("T"); proj.scenes.add(scene()); val hist = History(proj)
    var iss = hist.commit("tambah rule") { proj.scene.rules.add(Vire.parseRule("rule on_start { Player.rot = 1 }")) }; check("commit ok", iss.none { !it.warning } && hist.canUndo && proj.scene.rules.size == 4)
    iss = hist.commit("rusak") { proj.scene.rules.add(Vire.parseRule("rule on_start { Player.nope = 1 }")) }; check("invalid rolled back", iss.any { !it.warning } && proj.scene.rules.size == 4)
    iss = hist.commit("multi") { proj.scene.entities.add(EntityDef("Coin")); proj.scene.rules.add(Vire.parseRule("rule when Player.touches(Coin) { destroy(Coin) }")) }; check("multi atomic", proj.scene.entities.size == 3 && proj.scene.rules.size == 5)
    hist.undo(); check("undo multi at once", proj.scene.entities.size == 2 && proj.scene.rules.size == 4); hist.redo(); check("redo", proj.scene.entities.size == 3)
    iss = hist.commit("delete entity used") { proj.scene.entities.removeIf { it.name == "Coin" } }; check("dangling ref blocked", iss.any { !it.warning } && proj.scene.entity("Coin") != null)
    // --- store, import, atlas, export
    val dir = File.createTempFile("vir", "").let { it.delete(); it.mkdirs(); it }; val store = ProjectStore(File(dir, "T"))
    fun png(w: Int, h: Int): ByteArray { val img = java.awt.image.BufferedImage(w, h, 2); img.setRGB(0, 0, 0xFFFF0000.toInt()); val o = java.io.ByteArrayOutputStream(); javax.imageio.ImageIO.write(img, "png", o); return o.toByteArray() }
    val r1 = store.importAsset(proj, "hero sprite.png", png(32, 48)); check("import png", r1.ok && r1.meta!!.w == 32 && r1.meta!!.h == 48, r1.message)
    check("dup content", store.importAsset(proj, "other.png", png(32, 48)).duplicate)
    check("dup name", store.importAsset(proj, "hero_sprite.png", png(16, 16)).duplicate)
    check("reject unsupported", !store.importAsset(proj, "a.gif", byteArrayOf(1, 2, 3)).ok && store.importAsset(proj, "a.gif", byteArrayOf(1)).message.contains("Format tidak didukung"))
    check("reject corrupt png", store.importAsset(proj, "bad.png", png(8, 8).copyOf(40)).message.contains("rusak"))
    check("reject denied", store.importAsset(proj, "x.png", null).message.contains("Izin"))
    check("failed import leaves no entry", proj.assets.size == 1)
    val wav = ByteArray(44 + 8000).also { b -> "RIFF".toByteArray().copyInto(b); "WAVE".toByteArray().copyInto(b, 8); "fmt ".toByteArray().copyInto(b, 12); b[16] = 16; b[20] = 1; b[22] = 1; b[24] = 0x40; b[25] = 0x1F; b[28] = 0x80.toByte(); b[29] = 0x3E; b[32] = 2; b[34] = 16; "data".toByteArray().copyInto(b, 36); b[40] = 0x40; b[41] = 0x1F }
    val r2 = store.importAsset(proj, "jump.wav", wav); check("import wav duration", r2.ok && r2.meta!!.durationMs == 500L, r2.message + " ${r2.meta?.durationMs}")
    proj.scene.entities.first { it.name == "Player" }.sprite = "hero_sprite"; proj.scene.rules.add(Vire.parseRule("rule on_start { play(\"jump\") }"))
    store.save(proj); val back = store.load(); check("save/load", Vire.print(back.scene) == Vire.print(proj.scene) && back.assets.size == 2 && back.scene.entity("Player")!!.sprite == "hero_sprite")
    check("project layout", listOf("project.json", "scripts/gameplay.vire", "scenes/Main.scene", "entities/Player.entity", "assets/images/hero_sprite.png", "assets/audio/jump.wav").all { File(store.root, it).exists() })
    check("rename asset updates refs", store.renameAsset(proj, hist, proj.assets[0], "hero").none { !it.warning } && proj.scene.entity("Player")!!.sprite == "hero" && File(store.root, "assets/images/hero.png").exists())
    check("delete in-use blocked", store.deleteAsset(proj, proj.assets.first { it.name == "hero" }).isNotEmpty())
    val pages = AtlasPacker.pack(listOf(Triple("a", 100, 100), Triple("b", 60, 200), Triple("c", 30, 30))); check("atlas pack", pages.size == 1 && pages[0].rects.size == 3 && pages[0].rects.values.none { r -> pages[0].rects.values.any { o -> o !== r && r.x < o.x + o.w && o.x < r.x + r.w && r.y < o.y + o.h && o.y < r.y + r.h } })
    val big = AtlasPacker.pack((0 until 40).map { Triple("i$it", 512, 512) }); check("atlas multi page", big.size >= 3 && big.all { it.w <= 2048 && it.h <= 2048 })
    val v1 = store.snapshot("awal"); proj.scene.rules.add(Vire.parseRule("rule on_start { Player.rot = 9 }")); store.save(proj); val v2 = store.snapshot("ubah"); check("versioning detects changed", v2.changed.any { it.contains("gameplay.vire") } && store.versions().size == 2)
    val bos = java.io.ByteArrayOutputStream(); val inc = Exporter.export(proj, store, bos); val names = java.util.zip.ZipInputStream(bos.toByteArray().inputStream()).let { z -> generateSequence { z.nextEntry }.map { it.name }.toList() }
    check("export package", names.contains("game/project.json") && names.contains(".github/workflows/virelia-build.yml") && inc.size == 2, names.toString())
    store.importAsset(proj, "unused.png", png(9, 9)); val bos2 = java.io.ByteArrayOutputStream(); Exporter.export(proj, store, bos2); check("unused asset excluded", java.util.zip.ZipInputStream(bos2.toByteArray().inputStream()).let { z -> generateSequence { z.nextEntry }.map { it.name }.toList() }.none { it.contains("unused") })
    // --- refactor
    run { val r = scene(Templates.PLATFORMER + "\nrelation Chase Ground follows Player speed 1\ndetect Radar around Player radius 50"); Refactor.rename(r, "Player", "Hero")
        check("rename updates refs", Vire.compile(Vire.print(r), Scene("x")).ok && Vire.print(r).contains("Hero.touches(Ground)") && !Vire.print(r).contains("Player"), Vire.print(r))
        val (rd, cd) = Refactor.delete(r, "Hero"); check("delete cascades", Vire.compile(Vire.print(r), Scene("x")).ok && r.entities.size == 1 && rd >= 3 && cd == 2, "$rd $cd") }
    println("\nHASIL: $passes lulus, $fails gagal"); if (fails > 0) System.exit(1)
}
