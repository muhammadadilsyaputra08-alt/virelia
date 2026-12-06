package id.virelia.core

/** Undo/Redo berbasis IR: snapshot kanonik (teks Vire + metadata scene). Operasi multi-bagian = satu commit atomik. */
class History(private val project: Project, private val cap: Int = 200) {
    private class SceneSnap(val name: String, val w: Double, val h: Double, val joy: Boolean, val vire: String)
    private class Snap(val active: Int, val scenes: List<SceneSnap>, val lib: List<Pair<String, String>>, val label: String)
    private val undoS = ArrayList<Snap>(); private val redoS = ArrayList<Snap>()
    val canUndo get() = undoS.isNotEmpty(); val canRedo get() = redoS.isNotEmpty()
    var version = 0; private set

    private fun take(label: String) = Snap(project.active, project.scenes.map { SceneSnap(it.name, it.w, it.h, it.joystick, Vire.print(it)) },
        project.library.map { it.first to Vire.print(it.second) }, label)
    private fun restore(s: Snap) {
        project.scenes.clear()
        for (x in s.scenes) { val b = Scene(x.name); b.w = x.w; b.h = x.h; b.joystick = x.joy; project.scenes.add(Vire.parse(x.vire, b).scene ?: b) }
        project.active = s.active.coerceIn(0, project.scenes.size - 1)
        project.library.clear(); for ((n, t) in s.lib) project.library.add(n to Vire.parseRule(t))
    }
    /** Jalankan mutasi; bila IR hasil tidak valid, semuanya dibatalkan (tidak ada perubahan sebagian). */
    fun commit(label: String, assets: Set<String>? = null, mutate: () -> Unit): List<Issue> {
        val before = take(label)
        try { mutate() } catch (e: Exception) { restore(before); return listOf(Issue(e.message ?: "Operasi gagal")) }
        val issues = project.scenes.flatMap { Check.validate(it, assets) }
        if (issues.any { !it.warning }) { restore(before); return issues }
        if (Vire.print(project.scene) == before.scenes[before.active.coerceIn(0, before.scenes.size - 1)].vire && project.scenes.size == before.scenes.size &&
            project.scenes.indices.all { i -> val b = before.scenes[i]; val s = project.scenes[i]; b.name == s.name && b.w == s.w && b.h == s.h && b.joy == s.joystick && b.vire == Vire.print(s) } &&
            project.active == before.active && project.library.map { it.first to Vire.print(it.second) } == before.lib) return issues
        undoS.add(before); if (undoS.size > cap) undoS.removeAt(0); redoS.clear(); version++
        return issues
    }
    fun undo(): String? { val s = undoS.removeLastOrNull() ?: return null; redoS.add(take(s.label)); restore(s); version++; return s.label }
    fun redo(): String? { val s = redoS.removeLastOrNull() ?: return null; undoS.add(take(s.label)); restore(s); version++; return s.label }
    fun clear() { undoS.clear(); redoS.clear() }
}
