package id.virelia.app

import android.content.Context
import android.graphics.*
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.*
import id.virelia.core.*

private fun Context.vcol(vararg v: View): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; v.forEach { addView(it) } }

fun Context.numRow(label: String, value: String, signed: Boolean = true, onCommit: (String) -> Unit): View {
    val f = field(label, value).apply { inputType = InputType.TYPE_CLASS_NUMBER or (if (signed) InputType.TYPE_NUMBER_FLAG_SIGNED else 0) or InputType.TYPE_NUMBER_FLAG_DECIMAL; imeOptions = EditorInfo.IME_ACTION_DONE; contentDescription = label }
    var orig = value; fun go() { val t = f.text.toString().trim(); if (t != orig) { orig = t; onCommit(t) } }
    f.setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_DONE) { go(); f.clearFocus(); true } else false }
    f.setOnFocusChangeListener { v, h -> v.isSelected = h; if (!h) go() }
    return hbar(txt(label, 13f, Theme.text2).also { it.minWidth = dp(72) }, f.also { it.layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f) })
}
fun Context.textRow(label: String, value: String, onCommit: (String) -> Unit): View {
    val f = field(label, value); var orig = value; fun go() { val t = f.text.toString().trim(); if (t != orig) { orig = t; onCommit(t) } }
    f.imeOptions = EditorInfo.IME_ACTION_DONE; f.setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_DONE) { go(); f.clearFocus(); true } else false }
    f.setOnFocusChangeListener { v, h -> v.isSelected = h; if (!h) go() }
    return hbar(txt(label, 13f, Theme.text2).also { it.minWidth = dp(72) }, f.also { it.layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f) })
}
private fun d(s: String) = s.replace(',', '.').toDoubleOrNull()

// ======================================================================= INSPEKTUR
fun Context.inspectorView(): View {
    val sc = Session.scene; val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(4), dp(12), dp(16)) }
    val k = Session.selConstraint?.let { sc.constraint(it) }
    if (Session.selection.size > 1) { col.addView(header("${Session.selection.size} objek terpilih"))
        col.addView(button("Hapus semua", "danger", "ic_delete") { Session.commit("Hapus objek") { Session.selection.toList().forEach { Refactor.delete(sc, it) } } })
        col.addView(spacer(8)); col.addView(button("Duplikat semua", "secondary", "ic_duplicate") { Session.commit("Duplikat") { Session.selection.toList().forEach { Refactor.duplicate(sc, it) } } }); return ScrollView(this).apply { addView(col) } }
    if (k != null) return ScrollView(this).apply { addView(constraintInspector(k, col)) }
    val e = Session.selection.singleOrNull()?.let { sc.entity(it) }
    if (e == null) { col.addView(emptyState("ic_inspector", "Tidak ada objek terpilih", "Ketuk objek di canvas atau Hirarki")); return ScrollView(this).apply { addView(col) } }
    val live = Session.world?.inst(e.name)
    val demo = Session.demo?.takeIf { Session.mode == "demo" && it.target == e.name }
    fun setP(p: String, v: Value) { if (demo != null) { demo.userSet(p, v); Session.changed() } else if (live == null) Session.commit("Ubah ${e.name}.$p") { e.props[p]!!.default = v } }
    fun curr(p: String): Value = live?.props?.get(p) ?: demo?.inst?.props?.get(p) ?: e.props[p]!!.default
    val ro = live != null
    col.addView(header(if (ro) "Runtime (baca-saja)" else if (demo != null) "Demonstrasi: perubahan direkam" else "Entity"))
    col.addView(textRow("Nama", e.name) { n -> if (ro) return@textRow; if (n != e.name) Session.commit("Ganti nama") { Refactor.rename(sc, e.name, n); Session.selection.clear(); Session.selection.add(n) } })
    col.addView(header("Transform"))
    val pos = curr("pos") as Value.Vec; val sca = curr("scale") as Value.Vec; val rot = (curr("rot") as Value.Num).v
    col.addView(hbar(numRow("X", fmt(pos.x)) { s -> d(s)?.let { setP("pos", Value.Vec(it, pos.y)) } }.also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) }, numRow("Y", fmt(pos.y)) { s -> d(s)?.let { setP("pos", Value.Vec(pos.x, it)) } }.also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) }))
    col.addView(numRow("Rotasi", fmt(rot)) { s -> d(s)?.let { setP("rot", Value.Num(it)) } })
    col.addView(hbar(numRow("Skala X", fmt(sca.x)) { s -> d(s)?.let { setP("scale", Value.Vec(it, sca.y)) } }.also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) }, numRow("Y", fmt(sca.y)) { s -> d(s)?.let { setP("scale", Value.Vec(sca.x, it)) } }.also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) }))
    if (!ro) {
        col.addView(hbar(numRow("Lebar", fmt(e.size.x), false) { s -> d(s)?.takeIf { it > 0 }?.let { Session.commit("Ukuran") { e.size = Value.Vec(it, e.size.y) } } }.also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) }, numRow("Tinggi", fmt(e.size.y), false) { s -> d(s)?.takeIf { it > 0 }?.let { Session.commit("Ukuran") { e.size = Value.Vec(e.size.x, it) } } }.also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) }))
        col.addView(numRow("Layer", e.layer.toString()) { s -> d(s)?.let { Session.commit("Layer") { e.layer = it.toInt() } } })
        col.addView(textRow("Warna", e.color) { s -> if (Regex("#[0-9A-Fa-f]{6}").matches(s)) Session.commit("Warna") { e.color = s } else toast("Format #RRGGBB") })
        col.addView(toggle("Solid (tabrakan padat)", e.solid) { v -> Session.commit("Solid") { e.solid = v } })
        col.addView(row(hbar(txt("Parent: ${e.parent ?: "—"}", 14f).also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) }, IconView(this, "ic_chevron_right")), { val opts = listOf("(tanpa parent)") + sc.entities.filter { it.name != e.name }.map { it.name }
            choose("Parent", opts) { i -> Session.commit("Parent") { e.parent = if (i == 0) null else opts[i] } } }))
        val imgs = Session.project!!.assets.filter { it.kind == "image" && it.valid }
        col.addView(row(hbar(txt("Sprite: ${e.sprite ?: "— (kotak warna)"}", 14f).also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) }, IconView(this, "ic_image")), { val opts = listOf("(tanpa sprite)") + imgs.map { it.name }
            if (imgs.isEmpty()) toast("Belum ada aset gambar: impor di Asset Browser") else choose("Sprite", opts) { i -> Session.commit("Sprite") { e.sprite = if (i == 0) null else opts[i] } } }))
    }
    col.addView(header("Properti"))
    for ((pn, pd) in e.props) { if (pn in setOf("pos", "rot", "scale")) continue
        val v = curr(pn)
        col.addView(when (pd.type) {
            VT.BOOL -> toggle("$pn : bool", (v as Value.Bool).v) { b -> if (!ro) setP(pn, Value.Bool(b)) }
            VT.NUM -> numRow("$pn : num", fmt((v as Value.Num).v)) { s -> d(s)?.let { setP(pn, Value.Num(it)) } }
            VT.STR -> textRow("$pn : str", (v as Value.Str).v) { s -> setP(pn, Value.Str(s)) }
            else -> { val vv = v as Value.Vec; hbar(numRow("$pn.x", fmt(vv.x)) { s -> d(s)?.let { setP(pn, Value.Vec(it, vv.y)) } }.also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) }, numRow("y", fmt(vv.y)) { s -> d(s)?.let { setP(pn, Value.Vec(vv.x, it)) } }.also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) }) } })
        if (!ro && pn != "visible" && demo == null) col.addView(button("Hapus $pn", "secondary", "ic_delete") { Session.commit("Hapus properti") { e.props.remove(pn) } })
    }
    if (!ro && demo == null) { col.addView(spacer(8)); col.addView(button("Tambah properti", "secondary", "ic_add") { dialogInput("Nama:tipe (mis. health:num)", "") { s -> val p = s.split(":"); val t = VT.parse(p.getOrElse(1) { "num" }.trim()); val n = p[0].trim()
        if (t == null || !Regex("[A-Za-z_][A-Za-z0-9_]*").matches(n) || e.props.containsKey(n)) toast("Nama/tipe tidak valid atau sudah ada") else Session.commit("Tambah properti") { e.props[n] = PropDef(t, Value.default(t)) } } })
        col.addView(spacer(8)); col.addView(button("Hapus entity", "danger", "ic_delete") { confirmDelete(e.name) }) }
    return ScrollView(this).apply { addView(col) }
}
fun Context.confirmDelete(name: String) {
    android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Hapus $name?").setMessage("Rule dan constraint yang memakai $name juga dihapus.")
        .setPositiveButton("Hapus") { _, _ -> Session.commit("Hapus $name") { Refactor.delete(Session.scene, name) } }.setNegativeButton("Batal", null).show() }
private fun Context.constraintInspector(k: Constraint, col: LinearLayout): View {
    val sc = Session.scene
    col.addView(header(when (k) { is Constraint.PathC -> "Movement path"; is Constraint.ZoneC -> "Zona spasial"; is Constraint.DetectC -> "Detection area"; is Constraint.RelationC -> "Relasi entity" }))
    col.addView(textRow("Nama", k.name) { n -> if (n != k.name) Session.commit("Ganti nama") { val old = k.name; Refactor.rename(sc, old, n); Session.selConstraint = n } })
    when (k) {
        is Constraint.PathC -> { col.addView(txt("Entity: ${k.entity}   Titik: ${k.pts.size}", 13f, Theme.text2)); col.addView(numRow("Speed", fmt(k.speed), false) { s -> d(s)?.let { Session.commit("Speed") { k.speed = it } } }); col.addView(toggle("Loop", k.loop) { v -> Session.commit("Loop") { k.loop = v } }) }
        is Constraint.ZoneC -> { col.addView(row(hbar(txt("Jenis: ${k.kind}", 14f).also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) }, IconView(this, "ic_chevron_right")), { choose("Jenis zona", listOf("trigger", "hazard", "safe")) { i -> Session.commit("Jenis zona") { k.kind = listOf("trigger", "hazard", "safe")[i] } } })) }
        is Constraint.DetectC -> { col.addView(txt("Di sekitar: ${k.entity}", 13f, Theme.text2)); col.addView(numRow("Radius", fmt(k.radius), false) { s -> d(s)?.takeIf { it > 0 }?.let { Session.commit("Radius") { k.radius = it } } }) }
        is Constraint.RelationC -> { col.addView(txt("${k.from} mengikuti ${k.to}", 13f, Theme.text2)); col.addView(numRow("Speed", fmt(k.speed), false) { s -> d(s)?.let { Session.commit("Speed") { k.speed = it } } }) } }
    col.addView(txt("Teks Vire:", 12f, Theme.text2)); col.addView(txt(Vire.print(k), 12f, Theme.accentHi, mono = true))
    col.addView(spacer(8)); col.addView(button("Hapus constraint", "danger", "ic_delete") { Session.commit("Hapus ${k.name}") { sc.constraints.remove(k); sc.rules.removeAll { r -> Check.ruleIssues(Scene("t").also { t -> t.entities.addAll(sc.entities); t.constraints.addAll(sc.constraints); }, r).any { !it.warning } } } })
    return col
}
fun Context.emptyState(icon: String, title: String, sub: String): View = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(16), dp(32), dp(16), dp(32))
    addView(IconView(context, icon, Theme.text2).also { it.scaleX = 1.6f; it.scaleY = 1.6f }, LinearLayout.LayoutParams(dp(64), dp(64))); addView(txt(title, 15f, Theme.text, true).also { it.gravity = Gravity.CENTER; it.setPadding(0, dp(12), 0, dp(4)) }); addView(txt(sub, 13f, Theme.text2).also { it.gravity = Gravity.CENTER }) }

// ======================================================================= HIRARKI
fun Context.hierarchyView(): View {
    val sc = Session.scene; val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(4), dp(8), dp(16)) }
    col.addView(hbar(button("Entity baru", "primary", "ic_add") { Session.commit("Entity baru") { val e = EntityDef(sc.uniqueName("Entity")); val v = e.props["pos"]!!; v.default = Value.Vec(sc.w / 2 + sc.entities.size * 16, sc.h / 2 + sc.entities.size * 16); sc.entities.add(e); Session.selection.clear(); Session.selection.add(e.name) } }.also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) },
        iconBtn("ic_duplicate", "Duplikat terpilih") { val s = Session.selection.toList(); Session.commit("Duplikat") { s.forEach { n -> Refactor.duplicate(sc, n) } } },
        iconBtn("ic_delete", "Hapus terpilih") { Session.selection.singleOrNull()?.let { confirmDelete(it) } ?: Session.commit("Hapus") { Session.selection.toList().forEach { Refactor.delete(sc, it) } } }))
    fun addNode(e: EntityDef, depth: Int, seen: Set<String>) {
        val sel = e.name in Session.selection; val vis = (e.props["visible"]!!.default as Value.Bool).v
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8 + depth * 20), 0, 0, 0) }
        line.addView(IconView(this, if (e.parent != null) "ic_hierarchy" else "ic_entity", if (sel) Theme.accentHi else Theme.text2), LinearLayout.LayoutParams(dp(40), dp(48)))
        line.addView(txt(e.name + (if (e.solid) "  ▪solid" else ""), 14f, if (sel) Theme.accentHi else Theme.text, sel), LinearLayout.LayoutParams(0, WRAP, 1f))
        line.addView(iconBtn(if (vis) "ic_eye" else "ic_eye_off", if (vis) "Sembunyikan ${e.name}" else "Tampilkan ${e.name}") { Session.commit("Visibilitas") { e.props["visible"]!!.default = Value.Bool(!vis) } })
        val r = row(line, { Session.selection.clear(); Session.selection.add(e.name); Session.selConstraint = null; Session.changed() }); r.isSelected = sel
        r.setOnLongClickListener { if (e.name in Session.selection) Session.selection.remove(e.name) else Session.selection.add(e.name); Session.changed(); true }
        r.contentDescription = "Entity ${e.name}${if (sel) ", terpilih" else ""}"; col.addView(r)
        sc.entities.filter { it.parent == e.name && it.name !in seen }.forEach { addNode(it, depth + 1, seen + e.name) }
    }
    if (sc.entities.isEmpty()) col.addView(emptyState("ic_hierarchy", "Scene kosong", "Tambah entity untuk memulai"))
    sc.entities.filter { it.parent == null || sc.entity(it.parent!!) == null }.forEach { addNode(it, 0, emptySet()) }
    if (sc.constraints.isNotEmpty()) { col.addView(header("Constraint spasial"))
        for (k in sc.constraints) { val sel = k.name == Session.selConstraint; val ic = when (k) { is Constraint.PathC -> "ic_path"; is Constraint.ZoneC -> "ic_zone"; is Constraint.DetectC -> "ic_zone"; is Constraint.RelationC -> "ic_relation" }
            val r = row(hbar(IconView(this, ic, if (sel) Theme.accentHi else Theme.text2), txt("${k.name}  ·  ${Vire.print(k).substringAfter(' ').substringAfter(' ').take(28)}", 13f, if (sel) Theme.accentHi else Theme.text)), { Session.selection.clear(); Session.selConstraint = k.name; Session.changed() }); r.isSelected = sel; col.addView(r) } }
    col.addView(header("Atur parent"))
    col.addView(button("Jadikan anak dari…", "secondary", "ic_hierarchy") { val s = Session.selection.singleOrNull() ?: return@button toast("Pilih satu entity"); val opts = sc.entities.filter { it.name != s }.map { it.name }
        choose("Parent untuk $s", opts) { i -> Session.commit("Parent") { sc.entity(s)!!.parent = opts[i] } } })
    return ScrollView(this).apply { addView(col) }
}

// ======================================================================= SCENE
fun Context.sceneListView(): View {
    val p = Session.project!!; val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(4), dp(12), dp(16)) }
    col.addView(header("Scene"))
    p.scenes.forEachIndexed { i, s -> val sel = i == p.active
        val r = row(hbar(IconView(this, "ic_scene", if (sel) Theme.accentHi else Theme.text2), txt("${s.name}   ${fmt(s.w)}×${fmt(s.h)}", 14f, if (sel) Theme.accentHi else Theme.text, sel)), { if (!sel) Session.commit("Ganti scene") { p.active = i }.also { Session.selection.clear(); Session.selConstraint = null } }); r.isSelected = sel; col.addView(r) }
    col.addView(hbar(button("Scene baru", "secondary", "ic_add") { dialogInput("Nama scene", "Level${p.scenes.size + 1}") { n -> if (n.isNotEmpty() && p.scenes.none { it.name == n }) Session.commit("Scene baru") { p.scenes.add(Scene(n)); p.active = p.scenes.size - 1 } else toast("Nama kosong/duplikat") } }.also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) },
        iconBtn("ic_duplicate", "Duplikat scene") { Session.commit("Duplikat scene") { val c = p.scene.deepCopy(); var n = p.scene.name + "_copy"; while (p.scenes.any { it.name == n }) n += "_"; c.name = n; p.scenes.add(c); p.active = p.scenes.size - 1 } },
        iconBtn("ic_delete", "Hapus scene") { if (p.scenes.size > 1) Session.commit("Hapus scene") { p.scenes.removeAt(p.active); p.active = 0 } else toast("Minimal satu scene") }))
    col.addView(header("Pengaturan scene"))
    val sc = p.scene
    col.addView(textRow("Nama", sc.name) { n -> if (n.isNotEmpty() && p.scenes.none { it.name == n }) Session.commit("Ganti nama scene") { sc.name = n } })
    col.addView(hbar(numRow("Lebar", fmt(sc.w), false) { s -> d(s)?.takeIf { it >= 100 }?.let { Session.commit("Ukuran scene") { sc.w = it } } }.also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) }, numRow("Tinggi", fmt(sc.h), false) { s -> d(s)?.takeIf { it >= 100 }?.let { Session.commit("Ukuran scene") { sc.h = it } } }.also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) }))
    col.addView(toggle("Virtual joystick saat Play", sc.joystick) { v -> Session.commit("Joystick") { sc.joystick = v } })
    return ScrollView(this).apply { addView(col) }
}

// ======================================================================= ATURAN (rules + Custom Rule Library)
fun Context.rulesView(onEdit: (Int) -> Unit): View {
    val sc = Session.scene; val p = Session.project!!; val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(4), dp(8), dp(16)) }
    col.addView(header("Aturan scene (${sc.rules.size})"))
    if (sc.rules.isEmpty()) col.addView(txt("Belum ada aturan. Gunakan Token, Demonstrasi, atau Vire.", 13f, Theme.text2))
    sc.rules.forEachIndexed { i, r -> val card = panel("panel_raised", 8); val iss = Check.ruleIssues(sc, r).filter { !it.warning }
        card.addView(hbar(IconView(this, if (iss.isEmpty()) "ic_valid" else "ic_error", if (iss.isEmpty()) Theme.success else Theme.danger).also { it.layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)) }, txt("#${i + 1}  ${r.origin}", 12f, Theme.text2, true)))
        card.addView(txt(Vire.print(r), 12f, if (r.enabled) Theme.accentHi else Theme.textDis, mono = true))
        card.addView(hbar(toggle("Aktif", r.enabled) { v -> Session.commit("Aktif/nonaktif") { r.enabled = v } }.also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) }, iconBtn("ic_inspector", "Edit aturan ${i + 1}") { onEdit(i) },
            iconBtn("ic_duplicate", "Duplikat aturan ${i + 1}") { Session.commit("Duplikat rule") { sc.rules.add(i + 1, Vire.parseRule(Vire.print(r))) } },
            iconBtn("ic_save", "Simpan ke pustaka") { dialogInput("Nama di pustaka", "rule_${p.library.size + 1}") { n -> if (n.isNotEmpty()) Session.commit("Simpan ke pustaka") { p.library.removeAll { it.first == n }; p.library.add(n to Vire.parseRule(Vire.print(r))) } } },
            iconBtn("ic_delete", "Hapus aturan ${i + 1}") { Session.commit("Hapus rule") { sc.rules.removeAt(i) } }))
        col.addView(card, LinearLayout.LayoutParams(MATCH, WRAP).also { it.bottomMargin = dp(6) }) }
    col.addView(header("Pustaka aturan kustom (${p.library.size})"))
    if (p.library.isEmpty()) col.addView(txt("Simpan aturan dengan tombol disket. Pustaka menyimpan struktur typed IR, bukan salinan string.", 12f, Theme.text2))
    for ((n, r) in p.library.toList()) { val card = panel("panel", 8); card.addView(txt(n, 13f, Theme.text, true)); card.addView(txt(Vire.print(r), 12f, Theme.text2, mono = true))
        card.addView(hbar(button("Pakai di scene", "primary", "ic_add") { Session.commit("Pakai dari pustaka") { sc.rules.add(Vire.parseRule(Vire.print(r))) } }.also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) }, iconBtn("ic_delete", "Hapus dari pustaka") { Session.commit("Hapus pustaka") { p.library.removeAll { it.first == n } } }))
        col.addView(card, LinearLayout.LayoutParams(MATCH, WRAP).also { it.bottomMargin = dp(6) }) }
    return ScrollView(this).apply { addView(col) }
}

// ======================================================================= PANEL SARAN RULE (Rule-by-Demonstration)
fun Context.suggestionView(res: DemoResult, onDone: () -> Unit, onEdit: (Rule) -> Unit): View {
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(4), dp(8), dp(16)) }
    col.addView(header("Hasil demonstrasi: ${res.target}"))
    col.addView(txt("Kondisi terdeteksi: " + (res.conditions.joinToString().ifEmpty { "—" }), 13f, Theme.text2))
    col.addView(txt("Aksi terdeteksi: " + (res.actions.distinct().joinToString().ifEmpty { "—" }), 13f, Theme.text2))
    res.changes.forEach { col.addView(txt("Δ $it", 12f, Theme.info, mono = true)) }
    if (res.context.isNotEmpty()) col.addView(txt("Konteks: " + res.context.take(4).joinToString("; "), 12f, Theme.text2))
    col.addView(txt("Kandidat tidak diterapkan otomatis — pilih yang sesuai.", 12f, Theme.warning))
    if (res.candidates.isEmpty()) col.addView(emptyState("ic_demo", "Tidak ada perubahan terekam", "Seret objek, ketuk, atau ubah properti saat demonstrasi"))
    for (c in res.candidates) { val card = panel("panel_raised", 8)
        card.addView(hbar(IconView(this, if (c.valid) "ic_valid" else "ic_error", if (c.valid) Theme.success else Theme.danger).also { it.layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)) }, txt(c.title, 13f, Theme.text, true).also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) }))
        card.addView(txt(c.detail, 12f, Theme.accentHi, mono = true))
        c.issues.filter { !it.warning }.forEach { card.addView(txt("✗ ${it.message}", 12f, Theme.danger)) }
        card.addView(hbar(button("Terima", "primary", "ic_check") { if (c.valid) { if (Session.commit("Rule dari demonstrasi") { Session.scene.rules.add(Vire.parseRule(c.detail).also { it.origin = "demo" }) }) { toast("Rule diterima"); onDone() } } else toast("Rule tidak valid") }.also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) },
            button("Edit", "secondary") { onEdit(Vire.parseRule(c.detail)) }.also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f).also { l -> l.leftMargin = dp(6); l.rightMargin = dp(6) } },
            button("Tolak", "danger") { toast("Kandidat ditolak"); col.removeView(card) }.also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) }))
        col.addView(card, LinearLayout.LayoutParams(MATCH, WRAP).also { it.bottomMargin = dp(8) }) }
    col.addView(button("Selesai tanpa menerima", "secondary") { onDone() })
    return ScrollView(this).apply { addView(col) }
}

// ======================================================================= DEBUG (Play-in-Place)
fun Context.debugView(): View {
    val w = Session.world; val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(4), dp(12), dp(16)) }
    if (w == null) { col.addView(emptyState("ic_debug", "Runtime tidak aktif", "Tekan Play")); return col }
    col.addView(hbar(button(if (Session.debugPaused) "Lanjut" else "Jeda", "secondary", if (Session.debugPaused) "ic_play" else "ic_pause") { Session.debugPaused = !Session.debugPaused; Session.changed() }.also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) },
        button("1 frame", "secondary", "ic_hotreload") { w.step(); Session.changed() }.also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f).also { l -> l.leftMargin = dp(6) } }))
    col.addView(toggle("Debug visual di scene", Session.debug) { v -> Session.debug = v; Session.changed() })
    col.addView(txt("frame ${w.frame}   t=${fmt(w.time)}s   entity hidup ${w.aliveCount()}", 12f, Theme.text2, mono = true))
    col.addView(header("Rule"))
    w.rules.forEachIndexed { i, r -> val active = w.ruleFired[i] >= 0 && w.frame - w.ruleFired[i] < 10; val c = w.ruleCond[i]
        col.addView(txt("${if (active) "▶" else "·"} #${i + 1} ${Vire.print(r.trigger)}  →  ${when (c) { true -> "benar"; false -> "salah"; null -> "—" }}${w.ruleError[i]?.let { "  ✗ $it" } ?: ""}", 12f, if (active) Theme.warning else Theme.text2, mono = true)) }
    col.addView(header("Entity"))
    for (e in w.all()) col.addView(txt(e.def.name + ": " + e.props.entries.filter { it.key != "scale" && it.key != "rot" }.joinToString("  ") { "${it.key}=${it.value.show().removePrefix("vec2")}" }, 12f, Theme.text, mono = true))
    return ScrollView(this).apply { addView(col) }
}

// ======================================================================= MEMORY MONITOR
class MemView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = ctx.dpf(12f) }
    fun rows(): List<MemRow> {
        val rt = Runtime.getRuntime(); val heap = rt.totalMemory() - rt.freeMemory(); val nat = android.os.Debug.getNativeHeapAllocatedSize()
        val tex = Assets.textureBytes() + Assets.thumbBytes(); val sceneB = Session.project?.let { Vire.print(it.scene).length * 4L + it.scene.entities.size * 600L } ?: 0L
        val run = Session.world?.let { it.aliveCount() * 700L + it.rules.size * 300L } ?: 0L
        val editor = (heap + nat - tex - sceneB - run).coerceAtLeast(0)
        return listOf(MemRow("runtime", "Runtime", run), MemRow("editor", "Editor", editor), MemRow("asset", "Aset (disk)", Assets.assetBytes()), MemRow("texture", "Texture", tex), MemRow("audio", "Audio", Assets.audioBytes()), MemRow("scene", "Scene", sceneB)) }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(resolveSize(100, w), context.dp(30 * 6 + 36))
    override fun onDraw(c: Canvas) { val budget = Session.memBudgetMb * 1048576L; val r = rows(); val S = Atlas.S; var y = 0
        r.forEach { row -> p.color = Theme.text; c.drawText(row.label, 0f, y + context.dpf(14f), p); p.color = Theme.text2; val s = "%.1f MB".format(row.bytes / 1048576.0); c.drawText(s, width - p.measureText(s), y + context.dpf(14f), p)
            val top = y + context.dp(18); val bh = 8 * S; Atlas.draw(c, "meter_track", 0, top, width, top + bh)
            val fw = ((width - 6 * S) * (row.bytes.toDouble() / budget).coerceIn(0.0, 1.0)).toInt(); if (fw > 6 * S) Atlas.draw(c, "meter_fill_${row.key}", 3 * S, top, 3 * S + fw, top + bh); y += context.dp(30) }
        val tot = r.sumOf { it.bytes }; val warn = Mem.warn(r, budget); p.color = if (warn) Theme.warning else Theme.text2
        if (warn) Atlas.drawAt(c, "ic_warning", context.dpf(12f), y + context.dpf(18f), Theme.warning)
        c.drawText((if (warn) "     Peringatan: >85% budget  " else "") + "Total %.1f / %d MB".format(tot / 1048576.0, Session.memBudgetMb), 0f, y + context.dpf(22f), p) }
}
