package id.virelia.core

import kotlin.math.abs

/** Tipe data Vire (strongly typed). ENT = referensi entity/zona, ANY = wildcard internal untuk validasi token. */
enum class VT(val label: String) {
    NUM("num"), BOOL("bool"), STR("str"), VEC2("vec2"), ENT("entity"), ANY("any"), VOID("void");
    companion object { fun parse(s: String): VT? = when (s.lowercase()) { "num" -> NUM; "bool" -> BOOL; "str" -> STR; "vec2" -> VEC2; else -> null } }
}

sealed class Value {
    abstract val type: VT
    data class Num(val v: Double) : Value() { override val type get() = VT.NUM }
    data class Bool(val v: Boolean) : Value() { override val type get() = VT.BOOL }
    data class Str(val v: String) : Value() { override val type get() = VT.STR }
    data class Vec(val x: Double, val y: Double) : Value() { override val type get() = VT.VEC2 }
    companion object {
        fun default(t: VT): Value = when (t) { VT.NUM -> Num(0.0); VT.BOOL -> Bool(false); VT.STR -> Str(""); VT.VEC2 -> Vec(0.0, 0.0); else -> Num(0.0) }
    }
    fun show(): String = when (this) {
        is Num -> fmt(v); is Bool -> v.toString(); is Str -> "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        is Vec -> "vec2(${fmt(x)}, ${fmt(y)})"
    }
}

fun fmt(d: Double): String {
    if (d.isNaN() || d.isInfinite()) return "0"
    if (abs(d - Math.rint(d)) < 1e-9) return Math.rint(d).toLong().toString()
    var s = String.format(java.util.Locale.US, "%.4f", d)
    s = s.trimEnd('0').trimEnd('.')
    return if (s == "-0") "0" else s
}

// ---------- Expressions / statements / rules ----------
sealed class Expr {
    data class Lit(val v: Value) : Expr()
    /** entity kosong path = referensi entity/zona; input/time = pseudo-entity read-only */
    data class Ref(val entity: String, val path: List<String> = emptyList()) : Expr()
    data class Bin(val op: String, val l: Expr, val r: Expr) : Expr()
    data class Un(val op: String, val e: Expr) : Expr()
    data class Call(val fn: String, val args: List<Expr>) : Expr()
}

sealed class Stmt { var line = 0
    class Assign(val target: Expr.Ref, val op: String, val value: Expr) : Stmt()
    class Act(val fn: String, val args: List<Expr>) : Stmt()
}

sealed class Trigger {
    data class When(val cond: Expr) : Trigger()
    object EveryFrame : Trigger()
    object OnStart : Trigger()
    data class Every(val seconds: Double) : Trigger()
}

class Rule(var trigger: Trigger, val actions: MutableList<Stmt> = mutableListOf(), var enabled: Boolean = true) {
    var line = 0
    var origin = "text" // demo | token | gesture | text
}

// ---------- Entities ----------
class PropDef(val type: VT, var default: Value)

class EntityDef(var name: String) {
    val props = LinkedHashMap<String, PropDef>()
    var sprite: String? = null          // nama aset gambar (ID internal proyek)
    var size = Value.Vec(48.0, 48.0)
    var color = "#58B6EC"
    var parent: String? = null
    var solid = false
    var layer = 0
    var line = 0
    init { ensureBuiltins() }
    fun ensureBuiltins() {
        props.getOrPut("pos") { PropDef(VT.VEC2, Value.Vec(180.0, 320.0)) }
        props.getOrPut("rot") { PropDef(VT.NUM, Value.Num(0.0)) }
        props.getOrPut("scale") { PropDef(VT.VEC2, Value.Vec(1.0, 1.0)) }
        props.getOrPut("visible") { PropDef(VT.BOOL, Value.Bool(true)) }
    }
    fun copy(): EntityDef { val e = EntityDef(name); e.props.clear(); props.forEach { (k, v) -> e.props[k] = PropDef(v.type, v.default) }
        e.sprite = sprite; e.size = size; e.color = color; e.parent = parent; e.solid = solid; e.layer = layer; return e }
}

sealed class Constraint { abstract var name: String; var line = 0
    class PathC(override var name: String, var entity: String, var pts: MutableList<Value.Vec>, var speed: Double = 2.0, var loop: Boolean = false) : Constraint()
    class ZoneC(override var name: String, var kind: String, var pts: MutableList<Value.Vec>) : Constraint()   // safe|hazard|trigger
    class DetectC(override var name: String, var entity: String, var radius: Double) : Constraint()
    class RelationC(override var name: String, var from: String, var to: String, var speed: Double = 1.5) : Constraint()
}

class Scene(var name: String) {
    var w = 360.0; var h = 640.0; var joystick = false
    val entities = mutableListOf<EntityDef>()
    val rules = mutableListOf<Rule>()
    val constraints = mutableListOf<Constraint>()
    fun entity(n: String) = entities.firstOrNull { it.name == n }
    fun constraint(n: String) = constraints.firstOrNull { it.name == n }
    fun uniqueName(base: String): String { var i = 1; var n = base
        while (entity(n) != null || constraint(n) != null) { i++; n = base + i }; return n }
    /** salinan dalam via representasi Vire kanonik (satu sumber kebenaran) */
    fun deepCopy(): Scene { val r = Vire.parse(Vire.print(this), this); val s = r.scene ?: Scene(name); return s }
}

class AssetMeta(val id: String, var name: String, val kind: String, val format: String, val w: Int, val h: Int,
                val durationMs: Long, val sizeBytes: Long, val file: String, var valid: Boolean = true)

class Project(var name: String) {
    val scenes = mutableListOf<Scene>()
    var active = 0
    val assets = mutableListOf<AssetMeta>()
    val library = mutableListOf<Pair<String, Rule>>()   // Custom Rule Library (nama, rule typed)
    val scene get() = scenes[active]
    fun asset(nameOrId: String?) = assets.firstOrNull { it.id == nameOrId || it.name == nameOrId }
}

data class Issue(val message: String, val line: Int = 0, val warning: Boolean = false)
