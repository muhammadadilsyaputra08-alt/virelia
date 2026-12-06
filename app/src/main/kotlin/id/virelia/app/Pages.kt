package id.virelia.app

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.text.Editable
import android.text.Spannable
import android.text.SpannableString
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.*
import id.virelia.core.*

interface Host {
    fun back()
    fun openProject(name: String)
    fun pickAssets(tree: Boolean)
    fun saveExport()
    fun openVire(); fun openAssets(); fun openSettings()
    fun playPreview(a: AssetMeta)
}

private fun Context.pageTop(title: String, host: Host, vararg right: View): View = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = ColorDrawableOf(Theme.panel); setPadding(dp(4), 0, dp(4), 0)
    addView(iconBtn("ic_back", "Kembali") { host.back() }); addView(txt(title, 16f, Theme.text, true), LinearLayout.LayoutParams(0, WRAP, 1f)); right.forEach { addView(it) } }
class ColorDrawableOf(val c: Int) : android.graphics.drawable.ColorDrawable(c)
private fun Context.page(top: View, body: View, bottom: View? = null): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Theme.bg)
    addView(top, LinearLayout.LayoutParams(MATCH, dp(56))); addView(body, LinearLayout.LayoutParams(MATCH, 0, 1f)); bottom?.let { addView(it) } }

// ======================================================================= HOME
fun Context.homePage(host: Host, refresh: () -> Unit): View {
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(24), dp(16), dp(24)) }
    val logo = object : View(this) { override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(resolveSize(100, w), dp(120))
        override fun onDraw(c: Canvas) { Atlas.drawAt(c, "logo_mark", width / 2f, dp(46).toFloat(), null); val s = Atlas.S; val (ww, wh) = Atlas.size("wordmark"); Atlas.draw(c, "wordmark", (width - ww * 5 / 2) / 2, dp(96), (width + ww * 5 / 2) / 2, dp(96) + wh * 5 / 2, Theme.text) } }
    col.addView(logo); col.addView(txt("Atur logika game dengan demonstrasi, gambar, dan token hidup — langsung di layar sentuh.", 13f, Theme.text2).also { it.gravity = Gravity.CENTER; it.setPadding(0, 0, 0, dp(16)) })
    val name = field("Nama proyek", "Proyek Saya"); col.addView(name)
    col.addView(spacer(8)); col.addView(button("Proyek baru: Platformer (contoh PRD)", "primary", "ic_add") { Session.create(name.text.toString().ifBlank { "Platformer" }, Templates.PLATFORMER); host.openProject(Session.project!!.name) })
    col.addView(spacer(8)); col.addView(button("Proyek baru: Kosong", "secondary", "ic_scene") { Session.create(name.text.toString().ifBlank { "Kosong" }, Templates.EMPTY); host.openProject(Session.project!!.name) })
    col.addView(header("Proyek"))
    val ps = Session.projects()
    if (ps.isEmpty()) col.addView(emptyState("ic_folder", "Belum ada proyek", "Buat proyek pertama Anda di atas"))
    for (n in ps) col.addView(row(hbar(IconView(this, "ic_folder", Theme.text2), txt(n, 15f, Theme.text, true).also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) },
        iconBtn("ic_delete", "Hapus proyek $n") { android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Hapus proyek $n?").setPositiveButton("Hapus") { _, _ -> Session.delete(n); refresh() }.setNegativeButton("Batal", null).show() }), { host.openProject(n) }))
    col.addView(header("Pengaturan")); col.addView(toggle("Tema High-Contrast", Session.hc) { Session.applyHc(it); refresh() }); col.addView(toggle("Kurangi gerak", Session.reduceMotion) { Session.setReduce(it) })
    return ScrollView(this).apply { setBackgroundColor(Theme.bg); addView(col) }
}

// ======================================================================= ASSET BROWSER
class AssetThumb(ctx: Context, val a: AssetMeta) : View(ctx) {
    private val pt = Paint().apply { isFilterBitmap = false }
    override fun onMeasure(w: Int, h: Int) { val s = context.dp(64); setMeasuredDimension(s, s) }
    override fun onDraw(c: Canvas) {
        val ph = if (!a.valid) "ph_broken" else if (a.kind == "audio") "ph_audio" else "ph_image"; Atlas.draw(c, ph, 0, 0, width, height)
        if (a.kind == "image" && a.valid) { val b = Assets.thumb(a, 128); if (b != null) { val m = context.dp(6); val box = RectF(m.toFloat(), m.toFloat(), (width - m).toFloat(), (height - m).toFloat()); val sc = minOf(box.width() / b.width, box.height() / b.height)
            val w = b.width * sc; val h = b.height * sc; c.drawBitmap(b, null, RectF(box.centerX() - w / 2, box.centerY() - h / 2, box.centerX() + w / 2, box.centerY() + h / 2), pt) } } }
}

class AssetBrowserState { var tab = "image"; var query = ""; var results: List<ImportResult> = emptyList() }
fun Context.assetBrowserPage(host: Host, st: AssetBrowserState, refresh: () -> Unit): View {
    val p = Session.project!!; val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(88)) }
    val q = field("Cari aset", st.query).apply { setOnEditorActionListener { v, _, _ -> st.query = v.text.toString(); refresh(); true } }
    col.addView(hbar(IconView(this, "ic_search", Theme.text2), q.also { it.layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f) }))
    val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    for ((k, l) in listOf("image" to "Gambar", "audio" to "Audio", "atlas" to "Atlas")) tabs.addView(FrameLayout(this).apply { background = stateBg("tab_inactive", null, null, "tab_active"); isSelected = st.tab == k; isClickable = true; contentDescription = "Tab $l"
        addView(txt(l, 14f, if (st.tab == k) Theme.text else Theme.text2, st.tab == k).also { it.gravity = Gravity.CENTER }, FrameLayout.LayoutParams(MATCH, dp(48), Gravity.CENTER)); setOnClickListener { st.tab = k; refresh() } }, LinearLayout.LayoutParams(0, dp(48), 1f))
    col.addView(tabs, LinearLayout.LayoutParams(MATCH, dp(48)).also { it.topMargin = dp(8) })
    if (st.results.isNotEmpty()) { col.addView(header("Hasil import"))
        val card = panel("panel_raised", 8)
        for (r in st.results) { val ic = if (r.ok) "ic_valid" else if (r.duplicate) "ic_warning" else "ic_error"; val cl = if (r.ok) Theme.success else if (r.duplicate) Theme.warning else Theme.danger
            card.addView(hbar(IconView(this, ic, cl).also { it.layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)) }, txt("${r.fileName}\n${r.message}", 12f, Theme.text).also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) })) }
        val dups = st.results.filter { it.duplicate && !it.ok }
        card.addView(hbar(button("Tutup", "secondary") { st.results = emptyList(); refresh() }.also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) }))
        col.addView(card) }
    when (st.tab) {
        "atlas" -> { col.addView(header("Atlas otomatis"))
            if (Assets.pages.isEmpty()) col.addView(emptyState("ic_atlas", "Belum ada atlas", "Impor gambar; atlas dibangun otomatis"))
            Assets.pages.forEachIndexed { i, pg -> val card = panel("panel", 8); card.addView(txt("atlas_$i  ${pg.bmp.width}×${pg.bmp.height}  (${pg.bmp.allocationByteCount / 1024} KB)", 13f, Theme.text, true))
                card.addView(object : View(this) { override fun onMeasure(w: Int, h: Int) { val s = MeasureSpec.getSize(w); setMeasuredDimension(s, (s.toFloat() * pg.bmp.height / pg.bmp.width).toInt().coerceAtMost(dp(220))) }
                    override fun onDraw(c: Canvas) { c.drawBitmap(pg.bmp, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), Paint().apply { isFilterBitmap = false }) } })
                col.addView(card, LinearLayout.LayoutParams(MATCH, WRAP).also { it.bottomMargin = dp(6) }) }
            col.addView(button("Bangun ulang atlas", "secondary", "ic_hotreload") { Assets.onReady = { refresh() }; Assets.rebuildAtlas(); toast("Membangun atlas…") }) }
        else -> { val items = p.assets.filter { it.kind == st.tab && (st.query.isBlank() || it.name.contains(st.query, true)) }
            if (items.isEmpty()) { col.addView(emptyState("ic_assets", "Belum ada aset", "Impor ${if (st.tab == "image") "PNG/JPG" else "WAV/OGG/MP3"} dari penyimpanan perangkat")); col.addView(button("Import", "primary", "ic_import") { importMenu(host) }) }
            else { val grid = GridLayout(this).apply { columnCount = 3 }
                for (a in items) { val cell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(4), dp(8), dp(4), dp(8)); isClickable = true; contentDescription = "${a.name}, ${a.format}"; background = stateBg("row_pressed".let { "iconbtn_pressed" }.let { "panel_inset" }) }
                    cell.addView(AssetThumb(this, a)); cell.addView(txt(a.name, 12f, Theme.text).also { it.maxLines = 1; it.ellipsize = android.text.TextUtils.TruncateAt.END; it.gravity = Gravity.CENTER })
                    cell.addView(txt(if (a.kind == "image") "${a.w}×${a.h}" else "${"%.1f".format(a.durationMs / 1000.0)} dtk", 12f, Theme.text2))
                    cell.setOnClickListener { assetDetail(a, host, refresh) }
                    grid.addView(cell, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f)).also { it.width = 0; it.setMargins(dp(3), dp(3), dp(3), dp(3)) }) }
                col.addView(grid) } }
    }
    col.addView(header("Memori")); col.addView(MemView(this))
    val body = FrameLayout(this).apply { addView(ScrollView(context).apply { addView(col) }, FrameLayout.LayoutParams(MATCH, MATCH))
        addView(FrameLayout(context).apply { background = stateBg("fab_normal", "fab_pressed"); isClickable = true; contentDescription = "Import aset"; addView(IconView(context, "ic_import", Theme.ink), FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER)); setOnClickListener { importMenu(host) } }, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).also { it.setMargins(0, 0, dp(16), dp(16)) }) }
    return page(pageTop("Asset Browser", host, iconBtn("ic_import", "Import") { importMenu(host) }), body)
}
private fun Context.importMenu(host: Host) = choose("Import aset", listOf("Pilih file (gambar/audio)…", "Pilih folder (SAF)…")) { host.pickAssets(it == 1) }
private fun Context.assetDetail(a: AssetMeta, host: Host, refresh: () -> Unit) {
    val st = Session.store!!; val p = Session.project!!
    val info = "Nama: ${a.name}\nFormat: ${a.format}\n" + (if (a.kind == "image") "Dimensi: ${a.w}×${a.h}\n" else "Durasi: ${"%.2f".format(a.durationMs / 1000.0)} dtk\n") + "Ukuran: ${a.sizeBytes / 1024} KB\nLokasi: ${a.file}\nID: ${a.id}\nStatus: ${if (a.valid) "valid" else "tidak valid"}"
    val opts = ArrayList<String>(); if (a.kind == "image") opts.add("Pakai pada entity terpilih"); if (a.kind == "audio") opts.add("Putar pratinjau"); opts.add("Ganti nama"); opts.add("Hapus")
    android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(a.name).setMessage(info).setItems(opts.toTypedArray()) { _, i ->
        when (opts[i]) {
            "Pakai pada entity terpilih" -> { val e = Session.selection.singleOrNull()?.let { Session.scene.entity(it) }; if (e == null) toast("Pilih satu entity di editor dulu") else Session.commit("Sprite ${e.name}") { e.sprite = a.name }.also { if (it) toast("Sprite ${e.name} = ${a.name}") } }
            "Putar pratinjau" -> host.playPreview(a)
            "Ganti nama" -> dialogInput("Nama baru", a.name) { n -> val iss = st.renameAsset(p, Session.hist!!, a, n); iss.firstOrNull { !it.warning }?.let { toast(it.message) }; Session.afterIr(); Assets.rebuildAtlas(); refresh() }
            "Hapus" -> { val users = st.deleteAsset(p, a); if (users.isNotEmpty()) toast("Masih dipakai: ${users.joinToString()}") else { Assets.rebuildAtlas(); Session.save(); Session.changed(); refresh() } }
        } }.setNegativeButton("Tutup", null).show()
}
/** Pertanyaan duplikat setelah impor: timpa / ganti nama. */
fun Context.resolveDuplicates(results: List<ImportResult>, uris: List<Uri>, redo: (List<Uri>, Boolean, Boolean) -> Unit) {
    val dupIdx = results.indices.filter { results[it].duplicate && !results[it].ok && results[it].message.startsWith("Nama duplikat") }; if (dupIdx.isEmpty()) return
    val ds = dupIdx.map { uris[it] }
    android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Nama duplikat").setMessage("${ds.size} file memiliki nama yang sudah ada. Ganti nama atau timpa?")
        .setPositiveButton("Ganti nama") { _, _ -> redo(ds, false, true) }.setNeutralButton("Timpa") { _, _ -> redo(ds, true, false) }.setNegativeButton("Lewati", null).show() }

// ======================================================================= VIRE EDITOR
class VireState { var text: String? = null; var dirty = false; var baseRev = -1; var errors: List<Issue> = emptyList() }
private val KW = Regex("\\b(entity|rule|when|every_frame|on_start|every|and|or|not|true|false|path|zone|detect|relation|for|speed|loop|around|radius|follows)\\b", RegexOption.IGNORE_CASE)
private val TY = Regex("\\b(num|bool|str|vec2)\\b"); private val NUMR = Regex("\\b\\d+(\\.\\d+)?\\b"); private val STRR = Regex("\"[^\"\\n]*\""); private val CMT = Regex("(#|//)[^\\n]*"); private val ATT = Regex("@[a-z]+")
fun highlight(e: Editable) { e.getSpans(0, e.length, ForegroundColorSpan::class.java).forEach { e.removeSpan(it) }
    fun mark(r: Regex, c: Int) { r.findAll(e).forEach { e.setSpan(ForegroundColorSpan(c), it.range.first, it.range.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE) } }
    mark(NUMR, Theme.tok("value")); mark(TY, Theme.tok("property")); mark(ATT, Theme.tok("action")); mark(KW, Theme.tok("condition")); mark(STRR, Theme.tok("operator")); mark(CMT, Theme.text2) }

fun Context.virePage(host: Host, st: VireState, refresh: () -> Unit): View {
    val sc = Session.scene
    if (!st.dirty && (st.text == null || st.baseRev != Session.rev)) { st.text = Vire.print(sc); st.baseRev = Session.rev; st.errors = emptyList() }
    val ed = EditText(this).apply { setText(st.text); typeface = Typeface.MONOSPACE; setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f); setTextColor(Theme.text); background = null; gravity = Gravity.TOP or Gravity.START
        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        setPadding(dp(4), dp(8), dp(8), dp(8)); contentDescription = "Editor kode Vire"; isVerticalScrollBarEnabled = false; highlight(text) }
    val gutter = txt("", 13f, Theme.textDis, mono = true).also { it.setPadding(dp(8), dp(8), dp(4), dp(8)); it.gravity = Gravity.END; it.minWidth = dp(36) }
    fun gut() { gutter.text = (1..maxOf(1, ed.text.count { it == '\n' } + 1)).joinToString("\n") }
    val errBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(4), dp(12), dp(4)) }
    val status = txt("", 12f, Theme.text2)
    fun showErrs() { errBox.removeAllViews(); val e = st.errors.filter { !it.warning }
        status.text = if (st.dirty) (if (e.isEmpty()) "Perubahan belum diterapkan — valid" else "${e.size} galat — belum bisa diterapkan") else "Tersinkron dengan IR"
        status.setTextColor(if (e.isEmpty()) Theme.text2 else Theme.danger)
        for (i in st.errors.take(6)) errBox.addView(row(hbar(IconView(this, if (i.warning) "ic_warning" else "ic_error", if (i.warning) Theme.warning else Theme.danger).also { it.layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)) }, txt((if (i.line > 0) "Baris ${i.line}: " else "") + i.message, 12f, Theme.text).also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) }), {
            if (i.line > 0) { val lines = ed.text.split("\n"); var off = 0; for (k in 0 until minOf(i.line - 1, lines.size)) off += lines[k].length + 1; ed.requestFocus(); ed.setSelection(minOf(off, ed.text.length)) } })) }
    val h = android.os.Handler(android.os.Looper.getMainLooper()); var chk: Runnable? = null
    ed.addTextChangedListener(object : TextWatcher { override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {} override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: Editable) { if (s.toString() == st.text && !st.dirty) return; st.text = s.toString(); st.dirty = true; gut(); chk?.let { h.removeCallbacks(it) }
            chk = Runnable { highlight(ed.text); st.errors = Vire.compile(st.text!!, Session.scene, Session.assetNames()).issues; showErrs() }; h.postDelayed(chk!!, 350) } })
    gut(); showErrs()
    val inner = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; addView(gutter, LinearLayout.LayoutParams(WRAP, MATCH)); addView(ed, LinearLayout.LayoutParams(0, WRAP, 1f)) }
    val scroll = ScrollView(this).apply { addView(inner); isFillViewport = true; setBackgroundColor(Theme.inset) }
    val sym = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; background = ColorDrawableOf(Theme.panel) }
    val symScroll = HorizontalScrollView(this).apply { addView(sym); isHorizontalScrollBarEnabled = false }
    for (s in listOf("(", ")", "{", "}", "[", "]", ".", ":", "=", ",", "\"", "+", "-", "*", "/", "<", ">", "vec2(", "  ")) sym.addView(button(s.trim().ifEmpty { "⇥" }, "secondary") { val a = ed.selectionStart.coerceAtLeast(0); ed.text.insert(a, s) }.also { it.minimumWidth = dp(48) }, LinearLayout.LayoutParams(WRAP, dp(48)).also { it.rightMargin = dp(4) })
    fun apply() { val c = Vire.compile(st.text ?: "", Session.scene, Session.assetNames()); st.errors = c.issues; if (c.scene == null) { showErrs(); toast("Ada galat — tidak ada perubahan yang diterapkan"); return }
        val ns = c.scene; val ok = Session.commit("Edit Vire") { Session.project!!.scenes[Session.project!!.active] = ns }
        if (ok) { st.dirty = false; st.baseRev = -1; st.text = null; refresh() } else showErrs() }
    val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f)); addView(status.also { it.setPadding(dp(12), dp(4), dp(12), 0) }); addView(ScrollView(context).apply { addView(errBox) }, LinearLayout.LayoutParams(MATCH, WRAP).also { }); addView(symScroll, LinearLayout.LayoutParams(MATCH, dp(52))) }
    return page(pageTop("${Session.scene.name} · gameplay.vire", host, button("Terapkan", "primary", "ic_check") { apply() }, iconBtn("ic_hotreload", "Muat ulang dari IR") { st.dirty = false; st.text = null; refresh() }), body)
}

// ======================================================================= PENGATURAN / VERSI / EKSPOR
fun Context.settingsPage(host: Host, refresh: () -> Unit): View {
    val p = Session.project!!; val store = Session.store!!; val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(4), dp(12), dp(24)) }
    col.addView(header("Tampilan")); col.addView(toggle("Tema High-Contrast", Session.hc) { Session.applyHc(it); refresh() }); col.addView(toggle("Kurangi gerak (animasi 0 ms)", Session.reduceMotion) { Session.setReduce(it) })
    col.addView(header("Memori")); col.addView(MemView(this))
    col.addView(row(hbar(txt("Budget memori: ${Session.memBudgetMb} MB", 14f).also { it.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) }, IconView(this, "ic_chevron_right")), { choose("Budget", listOf("128 MB", "256 MB", "512 MB", "1024 MB")) { i -> Session.memBudgetMb = listOf(128, 256, 512, 1024)[i]; Session.prefs.edit().putInt("budget", Session.memBudgetMb).apply(); refresh() } }))
    col.addView(header("Versi proyek (berbasis berkas)"))
    col.addView(button("Simpan versi", "secondary", "ic_save") { dialogInput("Label versi", "Versi ${store.versions().size + 1}") { n -> Session.save(); val v = store.snapshot(n.ifBlank { "Versi" }); toast("Tersimpan: ${v.changed.size} berkas berubah"); refresh() } })
    for (v in store.versions().reversed().take(8)) { val d = java.text.SimpleDateFormat("dd MMM HH:mm", java.util.Locale("id")).format(java.util.Date(v.id.toLong()))
        col.addView(row(vcol2(txt("${v.label}  ·  $d", 14f, Theme.text, true), txt("Berubah: " + (v.changed.joinToString { it.substringAfterLast('/') }.ifEmpty { "—" }.take(80)), 12f, Theme.text2)), { android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Pulihkan ${v.label}?").setMessage("Scene, rule, dan entity dikembalikan ke versi ini.")
            .setPositiveButton("Pulihkan") { _, _ -> val r = store.restore(v); Session.close(); Session.open(store.root.name); toast("Dipulihkan"); refresh() }.setNegativeButton("Batal", null).show() })) }
    col.addView(header("Ekspor APK / AAB"))
    val used = Exporter.usedAssets(p); col.addView(txt("Paket game memuat: runtime-IR proyek, scene, entity, script .vire, dan ${used.size} aset yang dipakai (aset tak terpakai tidak disertakan). APK/AAB dibangun oleh GitHub Actions memakai template workflow yang ikut dalam paket.", 13f, Theme.text2))
    col.addView(spacer(8)); col.addView(button("Ekspor paket game (.zip)", "primary", "ic_export") { Session.save(); host.saveExport() })
    col.addView(spacer(8)); col.addView(button("Lihat template GitHub Actions", "secondary", "ic_code") { android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("virelia-build.yml").setMessage(Exporter.WORKFLOW.replace("\${'$'}", "$")).setPositiveButton("Tutup", null).show() })
    col.addView(header("Tentang")); col.addView(txt("Virelia 1.1.0 — Mobile-First Game Engine & Visual Editor.\nCore engine: Kotlin murni (portabel; lihat README).", 12f, Theme.text2))
    return page(pageTop("Pengaturan & Ekspor", host), ScrollView(this).apply { addView(col) })
}
private fun Context.vcol2(vararg v: View) = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(6), dp(8), dp(6)); v.forEach { addView(it) } }
