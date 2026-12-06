package id.virelia.app

import android.content.Context
import android.graphics.*
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import id.virelia.core.*
import org.json.JSONObject
import java.io.File

class AtlasPage(val bmp: Bitmap)

/** Manajer aset: thumbnail, atlas packing otomatis, impor via Storage Access Framework. */
object Assets {
    private var store: ProjectStore? = null; private var project: Project? = null
    var pages: List<AtlasPage> = emptyList(); private set
    private val region = HashMap<String, Pair<Int, Rect>>()
    private val thumbs = object : android.util.LruCache<String, Bitmap>(48) {}
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var building = false; private var again = false
    var onReady: (() -> Unit)? = null

    fun attach(s: ProjectStore, p: Project) { store = s; project = p; thumbs.evictAll() }
    fun release() { pages = emptyList(); region.clear(); thumbs.evictAll(); store = null; project = null }
    fun sprite(name: String?): Pair<Bitmap, Rect>? { val r = region[name ?: return null] ?: return null; return pages.getOrNull(r.first)?.let { it.bmp to r.second } }
    fun textureBytes() = pages.sumOf { it.bmp.allocationByteCount.toLong() } + Atlas.bytes()
    fun thumbBytes() = thumbs.snapshot().values.sumOf { it.allocationByteCount.toLong() }
    fun assetBytes() = project?.assets?.sumOf { it.sizeBytes } ?: 0L
    fun audioBytes() = project?.assets?.filter { it.kind == "audio" }?.sumOf { it.sizeBytes } ?: 0L

    fun thumb(a: AssetMeta, px: Int): Bitmap? {
        if (a.kind != "image") return null
        thumbs.get(a.id + px)?.let { return it }
        val f = File(store?.root ?: return null, a.file); if (!f.exists()) return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(f.path, o)
        var ss = 1; while (o.outWidth / (ss * 2) >= px && o.outHeight / (ss * 2) >= px) ss *= 2
        val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = ss }) ?: return null
        thumbs.put(a.id + px, b); return b
    }

    /** Atlas packing otomatis: referensi sprite per nama aset tetap; region/UV disimpan di assets/atlases. */
    fun rebuildAtlas() {
        val st = store ?: return; val p = project ?: return; if (building) { again = true; return }; building = true
        val imgs = p.assets.filter { it.kind == "image" && it.valid }.toList()
        Thread {
            try {
                val bitmaps = HashMap<String, Bitmap>()
                for (a in imgs) BitmapFactory.decodeFile(File(st.root, a.file).path)?.let { bitmaps[a.name] = it }
                val layout = AtlasPacker.pack(bitmaps.map { Triple(it.key, it.value.width, it.value.height) })
                val out = ArrayList<AtlasPage>(); val reg = HashMap<String, Pair<Int, Rect>>(); val meta = JSONObject()
                File(st.atlasDir(), "").listFiles()?.forEach { it.delete() }
                layout.forEachIndexed { i, pg ->
                    val bmp = Bitmap.createBitmap(pg.w, pg.h, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); val pt = Paint().apply { isFilterBitmap = false }
                    val regions = JSONObject()
                    for ((n, r) in pg.rects) { c.drawBitmap(bitmaps[n]!!, r.x.toFloat(), r.y.toFloat(), pt); reg[n] = i to Rect(r.x, r.y, r.x + r.w, r.y + r.h)
                        regions.put(n, JSONObject().put("x", r.x).put("y", r.y).put("w", r.w).put("h", r.h).put("u0", r.x.toDouble() / pg.w).put("v0", r.y.toDouble() / pg.h)
                            .put("u1", (r.x + r.w).toDouble() / pg.w).put("v1", (r.y + r.h).toDouble() / pg.h).put("asset", p.asset(n)?.id)) }
                    File(st.atlasDir(), "atlas_$i.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    meta.put("atlas_$i", JSONObject().put("w", pg.w).put("h", pg.h).put("regions", regions)); out.add(AtlasPage(bmp)) }
                File(st.atlasDir(), "atlas.json").writeText(meta.toString(1))
                bitmaps.values.forEach { it.recycle() }
                main.post { pages = out; region.clear(); region.putAll(reg); building = false; Session.changed(); onReady?.invoke(); if (again) { again = false; rebuildAtlas() } }
            } catch (e: Throwable) { main.post { building = false } }
        }.start()
    }

    // ---------------------------------------------------------- impor (SAF)
    class Picked(val name: String, val bytes: ByteArray?)
    fun read(ctx: Context, uri: Uri): Picked {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "aset"
        try { ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) name = it.getString(0) } } catch (_: Exception) {}
        val bytes = try { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } } catch (e: SecurityException) { null } catch (e: Exception) { null }
        return Picked(name, bytes)
    }
    /** Enumerasi file didukung dari folder yang dipilih (ACTION_OPEN_DOCUMENT_TREE). */
    fun listTree(ctx: Context, tree: Uri): List<Uri> {
        val out = ArrayList<Uri>(); val rootId = DocumentsContract.getTreeDocumentId(tree)
        fun walk(id: String, depth: Int) {
            val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
            try { ctx.contentResolver.query(kids, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)?.use { c ->
                while (c.moveToNext()) { val cid = c.getString(0); val nm = c.getString(1) ?: ""; val mime = c.getString(2) ?: ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) { if (depth < 3) walk(cid, depth + 1) } else if (Probe.ext(nm) in Probe.IMAGE || Probe.ext(nm) in Probe.AUDIO) out.add(DocumentsContract.buildDocumentUriUsingTree(tree, cid)) } } } catch (_: Exception) {}
        }
        walk(rootId, 0); return out
    }
    fun importAll(ctx: Context, uris: List<Uri>, overwrite: Boolean = false, rename: Boolean = false, done: (List<ImportResult>) -> Unit) {
        val st = store ?: return; val p = project ?: return
        Thread {
            val res = ArrayList<ImportResult>()
            for (u in uris) { val pk = read(ctx, u); res.add(try { st.importAsset(p, pk.name, pk.bytes, overwrite, rename) } catch (e: Exception) { ImportResult(pk.name, false, "File rusak atau tidak bisa dibaca") }) }
            // durasi audio: pakai MediaMetadataRetriever bila header tidak memberi durasi
            main.post { st.save(p); rebuildAtlas(); Session.changed(); done(res) }
        }.start()
    }
}

/** Audio: SFX pendek via SoundPool, musik panjang di-stream via MediaPlayer. */
object Audio {
    private var pool: SoundPool? = null; private val ids = HashMap<String, Int>(); private val pending = HashSet<Int>(); private var mp: MediaPlayer? = null
    private fun pool(): SoundPool = pool ?: SoundPool.Builder().setMaxStreams(8).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build().also { p ->
        p.setOnLoadCompleteListener { sp, id, st -> if (st == 0 && pending.remove(id)) sp.play(id, 1f, 1f, 1, 0, 1f) }; pool = p }
    fun play(name: String) {
        val st = Session.store ?: return; val a = Session.project?.asset(name) ?: return; if (a.kind != "audio") return
        val f = File(st.root, a.file); if (!f.exists()) return
        try {
            if (a.durationMs > 8000 || a.sizeBytes > 512 * 1024) { mp?.release(); mp = MediaPlayer().apply { setDataSource(f.path); isLooping = true; prepare(); start() } }
            else { val p = pool(); val id = ids[name]; if (id != null) p.play(id, 1f, 1f, 1, 0, 1f) else { val nid = p.load(f.path, 1); ids[name] = nid; pending.add(nid) } }
        } catch (_: Exception) {}
    }
    fun stopAll() { try { mp?.release() } catch (_: Exception) {}; mp = null; pool?.release(); pool = null; ids.clear(); pending.clear() }
}
