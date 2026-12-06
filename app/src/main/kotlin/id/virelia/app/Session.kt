package id.virelia.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import id.virelia.core.*
import java.io.File

/** State aplikasi tunggal: proyek terbuka, seleksi, alat, mode (edit/demo/play). IR tetap satu-satunya sumber kebenaran. */
object Session {
    lateinit var app: Context
    var project: Project? = null; var store: ProjectStore? = null; var hist: History? = null
    val scene get() = project!!.scene
    var rev = 0; private set
    val selection = LinkedHashSet<String>(); var selConstraint: String? = null
    var tool = "select"          // select move pan path zone relation demo
    var debugPaused = false
    var mode = "edit"            // edit | demo | play
    var demo: DemoSession? = null; var world: World? = null; var debug = false
    var hc = false; var reduceMotion = false; var memBudgetMb = 256
    val listeners = ArrayList<() -> Unit>()
    private val h = Handler(Looper.getMainLooper())
    private val saver = Runnable { save() }
    val prefs get() = app.getSharedPreferences("virelia", Context.MODE_PRIVATE)
    val root get() = File(app.filesDir, "projects").also { it.mkdirs() }

    fun init(ctx: Context) { app = ctx.applicationContext; Theme.ctx = app; hc = prefs.getBoolean("hc", false); reduceMotion = prefs.getBoolean("reduce", false); memBudgetMb = prefs.getInt("budget", 256); Atlas.init(app, hc) }
    fun applyHc(v: Boolean) { hc = v; prefs.edit().putBoolean("hc", v).apply(); Atlas.setTheme(app, v); changed() }
    fun setReduce(v: Boolean) { reduceMotion = v; prefs.edit().putBoolean("reduce", v).apply() }
    fun ms(d: Int) = if (reduceMotion) 0 else d

    fun changed() { rev++; for (l in listeners.toList()) l() }
    fun on(l: () -> Unit) { listeners.add(l) }

    fun projects(): List<String> = root.listFiles()?.filter { File(it, "project.json").exists() }?.sortedByDescending { File(it, "project.json").lastModified() }?.map { it.name } ?: emptyList()
    fun safe(n: String) = n.replace(Regex("[^A-Za-z0-9_\\- ]"), "_").trim().ifEmpty { "Proyek" }

    fun create(name: String, template: String): Project {
        val n = safe(name); var dir = File(root, n); var i = 2; while (dir.exists()) { dir = File(root, "${n}_$i"); i++ }
        val p = Project(dir.name); p.scenes.add(Templates.scene("Main", template)); val st = ProjectStore(dir); st.save(p); open(dir.name); return project!!
    }
    fun open(name: String) = openDir(File(root, name))
    fun openDir(dir: File) {
        close(); val st = ProjectStore(dir); val p = st.load(); project = p; store = st; hist = History(p)
        selection.clear(); selConstraint = null; mode = "edit"; tool = "select"; Assets.attach(st, p); Assets.rebuildAtlas(); changed()
    }
    fun close() { if (project != null) save(); stopPlay(); listeners.clear(); demo = null; Assets.release(); project = null; store = null; hist = null }
    fun delete(name: String) { File(root, name).deleteRecursively() }
    fun save() { val p = project ?: return; try { store?.save(p) } catch (e: Exception) { app.toast("Gagal menyimpan: ${e.message}") } }
    private fun autosave() { h.removeCallbacks(saver); h.postDelayed(saver, 800) }

    private fun prune() { selection.retainAll(scene.entities.map { it.name }.toSet()); if (selConstraint != null && scene.constraint(selConstraint!!) == null) selConstraint = null }
    fun assetNames(): Set<String> = project!!.assets.filter { it.valid }.map { it.name }.toSet()

    /** Semua perubahan IR lewat sini: tervalidasi, atomik, bisa di-undo. */
    fun commit(label: String, mutate: () -> Unit): Boolean {
        val iss = hist!!.commit(label, assetNames(), mutate)
        val err = iss.firstOrNull { !it.warning }
        if (err != null) { app.toast((if (err.line > 0) "Baris ${err.line}: " else "") + err.message); return false }
        afterIr(); return true
    }
    fun afterIr() { prune(); world?.let { w -> world = w.hotReload(scene.deepCopy()) }; autosave(); changed() }
    fun undo() { val l = hist?.undo(); if (l != null) { afterIr(); app.toast("Undo: $l") } }
    fun redo() { val l = hist?.redo(); if (l != null) { afterIr(); app.toast("Redo: $l") } }

    // ---- Play-in-Place (state runtime terpisah dari data desain)
    fun startPlay() { if (project == null) return; selection.clear(); world = World(scene.deepCopy()); mode = "play"; changed() }
    fun stopPlay() { world = null; Audio.stopAll(); if (mode == "play") mode = "edit"; changed() }
    fun startDemo(entity: String) { demo = DemoSession(scene, entity); mode = "demo"; tool = "demo"; changed() }
    fun endDemo() { demo = null; mode = "edit"; tool = "select"; changed() }
}
