package id.virelia.app

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.roundToInt

class Sprite(val name: String, val x: Int, val y: Int, val w: Int, val h: Int, val tint: Boolean, val nine: IntArray?, val tile: Boolean, val hitDp: Int)

/** Renderer atlas UI: skala integer (1 art px = 2dp), filter nearest, nine-slice (tile/stretch), tint multiplicative. */
object Atlas {
    val sprites = HashMap<String, Sprite>()
    lateinit var bmp: Bitmap
    var S = 4; private set
    var hc = false; private set
    private val base = Paint().apply { isFilterBitmap = false; isAntiAlias = false; isDither = false }
    private val tints = HashMap<Int, Paint>()
    private val shaderCache = HashMap<String, BitmapShader>()

    fun init(ctx: Context, hcTheme: Boolean) {
        if (sprites.isEmpty()) {
            val j = JSONObject(ctx.assets.open("atlas/ui_atlas.json").bufferedReader().readText()).getJSONObject("sprites")
            for (k in j.keys()) { val o = j.getJSONObject(k); val n = o.optJSONObject("nine_slice")
                sprites[k] = Sprite(k, o.getInt("x"), o.getInt("y"), o.getInt("w"), o.getInt("h"), o.getBoolean("tint"),
                    n?.let { intArrayOf(it.getInt("l"), it.getInt("t"), it.getInt("r"), it.getInt("b")) }, n?.optString("center") == "tile", o.optInt("hit_dp", 0)) }
        }
        S = max(1, (2f * ctx.resources.displayMetrics.density).roundToInt())
        setTheme(ctx, hcTheme)
    }
    fun setTheme(ctx: Context, hcTheme: Boolean) {
        hc = hcTheme; shaderCache.clear()
        val o = BitmapFactory.Options().apply { inScaled = false; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        bmp = ctx.assets.open(if (hcTheme) "atlas/ui_atlas_hc.png" else "atlas/ui_atlas_dark.png").use { BitmapFactory.decodeStream(it, null, o)!! }
        Theme.hc = hcTheme
    }
    fun bytes() = bmp.allocationByteCount.toLong()
    private fun paint(tint: Int?): Paint = if (tint == null) base else tints.getOrPut(tint) { Paint(base).apply { colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.MULTIPLY) } }

    fun size(name: String): Pair<Int, Int> { val s = sprites[name] ?: return 0 to 0; return s.w * S to s.h * S }

    /** Gambar sprite pada rect [l,t,r,b] (px). Non-nine-slice: terpusat pada skala integer. */
    fun draw(c: Canvas, name: String, l: Int, t: Int, r: Int, b: Int, tint: Int? = null, flipX: Boolean = false) {
        val s = sprites[name] ?: return; val p = paint(if (s.tint) (tint ?: Theme.text) else null)
        val n = s.nine
        if (n == null) { val w = s.w * S; val h = s.h * S; val x = (l + r - w) / 2; val y = (t + b - h) / 2
            c.drawBitmap(bmp, Rect(s.x, s.y, s.x + s.w, s.y + s.h), Rect(x, y, x + w, y + h), p); return }
        val vert = n[1] > 0 || n[3] > 0
        var dl = l; var dr = r; var dt = t; var db = b
        if (!vert) { val h = s.h * S; dt = (t + b - h) / 2; db = dt + h }
        val sl = n[0]; val st = n[1]; val sr = n[2]; val sb = n[3]
        val cw = s.w - sl - sr; val ch = s.h - st - sb
        val xs = intArrayOf(dl, dl + sl * S, max(dl + sl * S, dr - sr * S), dr); val ys = intArrayOf(dt, dt + st * S, max(dt + st * S, db - sb * S), db)
        val sxs = intArrayOf(s.x, s.x + sl, s.x + sl + cw, s.x + s.w); val sys = intArrayOf(s.y, s.y + st, s.y + st + ch, s.y + s.h)
        for (iy in 0..2) for (ix in 0..2) {
            if (sxs[ix + 1] <= sxs[ix] || sys[iy + 1] <= sys[iy]) continue
            val dst = Rect(xs[ix], ys[iy], xs[ix + 1], ys[iy + 1]); if (dst.width() <= 0 || dst.height() <= 0) continue
            val src = Rect(sxs[ix], sys[iy], sxs[ix + 1], sys[iy + 1])
            if (ix == 1 && s.tile && cw > 0) { c.save(); c.clipRect(dst)
                val per = minOf(cw, 4); var x = dst.left; while (x < dst.right) { c.drawBitmap(bmp, Rect(src.left, src.top, src.left + per, src.bottom), Rect(x, dst.top, x + per * S, dst.bottom), p); x += per * S }
                c.restore() } else c.drawBitmap(bmp, src, dst, p)
        }
    }
    fun drawAt(c: Canvas, name: String, cx: Float, cy: Float, tint: Int? = null) { val (w, h) = size(name); draw(c, name, (cx - w / 2f).roundToInt(), (cy - h / 2f).roundToInt(), (cx + w / 2f).roundToInt(), (cy + h / 2f).roundToInt(), tint) }

    /** Pola berulang (zona, grid) sebagai shader nearest. */
    fun shader(name: String): BitmapShader = shaderCache.getOrPut(name + S) {
        val s = sprites[name]!!; val b = Bitmap.createBitmap(bmp, s.x, s.y, s.w, s.h)
        val big = Bitmap.createScaledBitmap(b, s.w * S, s.h * S, false); BitmapShader(big, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
    fun sub(name: String): Bitmap { val s = sprites[name]!!; return Bitmap.createBitmap(bmp, s.x, s.y, s.w, s.h) }
}

/** Warna tema (Dark default / High-Contrast) dari resource colors_virelia_*.xml. */
object Theme {
    var hc = false
    lateinit var ctx: Context
    private fun c(n: String): Int { val pre = if (hc) "virelia_hc_" else "virelia_"; var id = ctx.resources.getIdentifier(pre + n, "color", ctx.packageName)
        if (id == 0) id = ctx.resources.getIdentifier("virelia_$n", "color", ctx.packageName); return ctx.getColor(id) }
    val bg get() = c("bg_canvas"); val panel get() = c("bg_panel"); val raised get() = c("bg_raised"); val inset get() = c("bg_inset")
    val border get() = c("border"); val text get() = c("text_primary"); val text2 get() = c("text_secondary"); val textDis get() = c("text_disabled")
    val accent get() = c("accent"); val accentHi get() = c("accent_hi"); val ink get() = c("ink"); val danger get() = c("danger"); val warning get() = c("warning")
    val success get() = c("success"); val info get() = c("info"); val relation get() = c("relation")
    fun tok(kind: String) = c("tok_${kind}_base")
}

class AtlasDrawable(private val name: String, private val tint: Int? = null) : Drawable() {
    override fun draw(c: Canvas) { val b = bounds; Atlas.draw(c, name, b.left, b.top, b.right, b.bottom, tint) }
    override fun setAlpha(a: Int) {}; override fun setColorFilter(f: ColorFilter?) {}
    @Suppress("DEPRECATION") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
fun stateBg(normal: String, pressed: String? = null, disabled: String? = null, selected: String? = null): Drawable = StateListDrawable().apply {
    if (disabled != null) addState(intArrayOf(-android.R.attr.state_enabled), AtlasDrawable(disabled))
    if (pressed != null) addState(intArrayOf(android.R.attr.state_pressed), AtlasDrawable(pressed))
    if (selected != null) addState(intArrayOf(android.R.attr.state_selected), AtlasDrawable(selected))
    addState(intArrayOf(), AtlasDrawable(normal)) }
