package id.virelia.core

import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object Templates {
    const val PLATFORMER = """entity Player {
  pos: vec2 = vec2(120, 300)
  vel: vec2
  on_ground: bool
  @size vec2(40, 40)
  @color "#58B6EC"
  @layer 1
}

entity Ground {
  pos: vec2 = vec2(180, 560)
  @size vec2(360, 40)
  @color "#34CBA6"
  @solid true
}

rule when Player.touches(Ground) {
  Player.on_ground = true
  Player.vel.y = 0
}

rule when input.tap(Player) and Player.on_ground {
  Player.vel.y = -12
  Player.on_ground = false
}

rule every_frame {
  Player.vel.y += 0.4
  Player.pos += Player.vel
}
"""
    const val EMPTY = ""
    fun scene(name: String, vire: String): Scene { val b = Scene(name); val c = Vire.compile(vire, b); return c.scene ?: b }
}

object Hash { fun sha1(b: ByteArray): String = MessageDigest.getInstance("SHA-1").digest(b).joinToString("") { "%02x".format(it) } }

class ImportResult(val fileName: String, val ok: Boolean, val message: String, val meta: AssetMeta? = null, val duplicate: Boolean = false)

/** Pemeriksaan format + integritas + metadata (tanpa Android) untuk impor aset. */
object Probe {
    val IMAGE = setOf("png", "jpg", "jpeg"); val AUDIO = setOf("wav", "ogg", "mp3")
    class Info(val format: String, val w: Int, val h: Int, val durationMs: Long)
    fun ext(n: String) = n.substringAfterLast('.', "").lowercase()
    private fun be32(b: ByteArray, o: Int) = ((b[o].toInt() and 255) shl 24) or ((b[o + 1].toInt() and 255) shl 16) or ((b[o + 2].toInt() and 255) shl 8) or (b[o + 3].toInt() and 255)
    private fun le32(b: ByteArray, o: Int) = (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8) or ((b[o + 2].toInt() and 255) shl 16) or ((b[o + 3].toInt() and 255) shl 24)
    private fun le16(b: ByteArray, o: Int) = (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8)

    /** Mengembalikan Info atau melempar IllegalArgumentException dengan pesan yang ramah pengguna. */
    fun probe(name: String, b: ByteArray): Info {
        val e = ext(name)
        if (e !in IMAGE && e !in AUDIO) throw IllegalArgumentException("Format tidak didukung (.${e.ifEmpty { "?" }}). Didukung: PNG, JPG, WAV, OGG, MP3")
        if (b.isEmpty()) throw IllegalArgumentException("File rusak atau tidak bisa dibaca (kosong)")
        return when (e) { "png" -> png(b); "jpg", "jpeg" -> jpg(b); "wav" -> wav(b); "ogg" -> ogg(b); else -> mp3(b) }
    }
    private fun png(b: ByteArray): Info {
        val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        if (b.size < 33 || !b.copyOf(8).contentEquals(sig)) throw IllegalArgumentException("File rusak atau tidak bisa dibaca (bukan PNG valid)")
        val w = be32(b, 16); val h = be32(b, 20); if (w <= 0 || h <= 0 || w > 8192 || h > 8192) throw IllegalArgumentException("Dimensi PNG tidak valid ($w x $h; maks 8192)")
        var i = 8; var iend = false
        while (i + 12 <= b.size) { val len = be32(b, i); val type = String(b, i + 4, 4, Charsets.ISO_8859_1); if (len < 0 || i + 12 + len > b.size) break; if (type == "IEND") { iend = true; break }; i += 12 + len }
        if (!iend) throw IllegalArgumentException("File rusak atau tidak bisa dibaca (PNG terpotong)")
        return Info("PNG", w, h, 0)
    }
    private fun jpg(b: ByteArray): Info {
        if (b.size < 4 || (b[0].toInt() and 255) != 0xFF || (b[1].toInt() and 255) != 0xD8) throw IllegalArgumentException("File rusak atau tidak bisa dibaca (bukan JPEG valid)")
        var i = 2; var w = 0; var h = 0
        while (i + 9 < b.size) { if ((b[i].toInt() and 255) != 0xFF) { i++; continue }; val m = b[i + 1].toInt() and 255
            if (m == 0xFF) { i++; continue }; if (m == 0xD8 || m == 0x01 || m in 0xD0..0xD7) { i += 2; continue }
            val len = (((b[i + 2].toInt() and 255) shl 8) or (b[i + 3].toInt() and 255))
            if (m in 0xC0..0xCF && m != 0xC4 && m != 0xC8 && m != 0xCC) { h = ((b[i + 5].toInt() and 255) shl 8) or (b[i + 6].toInt() and 255); w = ((b[i + 7].toInt() and 255) shl 8) or (b[i + 8].toInt() and 255); break }
            i += 2 + len }
        if (w <= 0 || h <= 0) throw IllegalArgumentException("File rusak atau tidak bisa dibaca (JPEG tanpa header ukuran)")
        if (w > 8192 || h > 8192) throw IllegalArgumentException("Dimensi JPEG terlalu besar ($w x $h; maks 8192)")
        if (!((b[b.size - 2].toInt() and 255) == 0xFF && (b[b.size - 1].toInt() and 255) == 0xD9)) throw IllegalArgumentException("File rusak atau tidak bisa dibaca (JPEG terpotong)")
        return Info("JPEG", w, h, 0)
    }
    private fun wav(b: ByteArray): Info {
        if (b.size < 44 || String(b, 0, 4) != "RIFF" || String(b, 8, 4) != "WAVE") throw IllegalArgumentException("File rusak atau tidak bisa dibaca (bukan WAV valid)")
        var i = 12; var byteRate = 0; var data = -1
        while (i + 8 <= b.size) { val id = String(b, i, 4, Charsets.ISO_8859_1); val len = le32(b, i + 4)
            if (id == "fmt " && i + 20 <= b.size) byteRate = le32(b, i + 16)
            if (id == "data") { data = if (len < 0 || i + 8 + len > b.size) b.size - i - 8 else len; break }
            if (len < 0) break; i += 8 + len + (len and 1) }
        if (byteRate <= 0 || data < 0) throw IllegalArgumentException("File rusak atau tidak bisa dibaca (WAV tidak lengkap)")
        return Info("WAV", 0, 0, data * 1000L / byteRate)
    }
    private fun ogg(b: ByteArray): Info {
        if (b.size < 64 || String(b, 0, 4) != "OggS") throw IllegalArgumentException("File rusak atau tidak bisa dibaca (bukan OGG valid)")
        var rate = 0; if (b.size > 40 && b[28].toInt() == 1 && String(b, 29, 6) == "vorbis") rate = le32(b, 40)
        var last = -1L; var i = b.size - 14
        while (i >= 0) { if (b[i] == 'O'.code.toByte() && b[i + 1] == 'g'.code.toByte() && b[i + 2] == 'g'.code.toByte() && b[i + 3] == 'S'.code.toByte()) { last = (0..7).fold(0L) { a, k -> a or ((b[i + 6 + k].toLong() and 255) shl (8 * k)) }; break }; i-- }
        if (rate <= 0 && String(b, 28, 8, Charsets.ISO_8859_1).startsWith("OpusHead")) rate = 48000
        return Info("OGG", 0, 0, if (rate > 0 && last > 0) last * 1000L / rate else 0)
    }
    private val BR = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)
    private fun mp3(b: ByteArray): Info {
        var i = 0; if (b.size > 10 && String(b, 0, 3) == "ID3") i = 10 + (((b[6].toInt() and 127) shl 21) or ((b[7].toInt() and 127) shl 14) or ((b[8].toInt() and 127) shl 7) or (b[9].toInt() and 127))
        while (i + 4 < b.size) { if ((b[i].toInt() and 255) == 0xFF && (b[i + 1].toInt() and 0xE0) == 0xE0) { val ver = (b[i + 1].toInt() shr 3) and 3; val lay = (b[i + 1].toInt() shr 1) and 3; val bi = (b[i + 2].toInt() shr 4) and 15
            if (ver == 3 && lay == 1 && BR[bi] > 0) return Info("MP3", 0, 0, (b.size - i) * 8L / BR[bi])
            if (ver != 1 && lay != 0) return Info("MP3", 0, 0, 0) }; i++ }
        throw IllegalArgumentException("File rusak atau tidak bisa dibaca (bukan MP3 valid)")
    }
}

/** Packing atlas: shelf packing deterministik; region tersimpan per ID aset sehingga referensi sprite tidak rusak. */
object AtlasPacker {
    class Rect(val x: Int, val y: Int, val w: Int, val h: Int)
    class Page(val w: Int, val h: Int, val rects: Map<String, Rect>)
    fun pack(items: List<Triple<String, Int, Int>>, max: Int = 2048, pad: Int = 1): List<Page> {
        val sorted = items.filter { it.second + pad * 2 <= max && it.third + pad * 2 <= max }.sortedWith(compareByDescending<Triple<String, Int, Int>> { it.third }.thenBy { it.first })
        val pages = ArrayList<Page>(); var cur = LinkedHashMap<String, Rect>(); var x = 0; var y = 0; var rowH = 0; var maxX = 0
        fun flush() { if (cur.isEmpty()) return; var w = 1; while (w < maxX) w *= 2; var h = 1; while (h < y + rowH) h *= 2; pages.add(Page(w, h, cur)); cur = LinkedHashMap(); x = 0; y = 0; rowH = 0; maxX = 0 }
        for ((id, iw, ih) in sorted) {
            val w = iw + pad * 2; val h = ih + pad * 2
            if (x + w > max) { x = 0; y += rowH; rowH = 0 }
            if (y + h > max) { flush() }
            cur[id] = Rect(x + pad, y + pad, iw, ih); x += w; rowH = maxOf(rowH, h); maxX = maxOf(maxX, x)
        }
        flush(); return pages
    }
}

/** Penyimpanan proyek modular: project.json, scenes/, entities/, assets/, scripts/, rules/ + versioning berbasis berkas. */
class ProjectStore(val root: File) {
    val assetsDir get() = File(root, "assets")
    fun imageDir() = File(assetsDir, "images").also { it.mkdirs() }; fun audioDir() = File(assetsDir, "audio").also { it.mkdirs() }; fun atlasDir() = File(assetsDir, "atlases").also { it.mkdirs() }
    fun assetFile(a: AssetMeta) = File(root, a.file)
    private fun safe(n: String) = n.replace(Regex("[^A-Za-z0-9_\\-]"), "_")

    fun save(p: Project) {
        root.mkdirs(); listOf("scenes", "entities", "scripts", "rules").forEach { File(root, it).mkdirs() }
        // bersihkan berkas turunan yang usang, lalu tulis ulang
        listOf("scenes", "entities", "rules").forEach { d -> File(root, d).listFiles()?.forEach { it.delete() } }
        for (s in p.scenes) {
            File(root, "scenes/${safe(s.name)}.scene").writeText(Json.write(linkedMapOf("name" to s.name, "width" to s.w, "height" to s.h, "joystick" to s.joystick, "vire" to Vire.print(s))))
            if (s === p.scene) for (e in s.entities) File(root, "entities/${safe(e.name)}.entity").writeText(Vire.print(e) + "\n")
        }
        File(root, "scripts/gameplay.vire").writeText(Vire.print(p.scene))
        for ((n, r) in p.library) File(root, "rules/${safe(n)}.rule").writeText(Vire.print(r) + "\n")
        val meta = linkedMapOf<String, Any?>("format" to 1, "name" to p.name, "active" to p.active, "scenes" to p.scenes.map { it.name },
            "assets" to p.assets.map { linkedMapOf("id" to it.id, "name" to it.name, "kind" to it.kind, "format" to it.format, "w" to it.w, "h" to it.h, "durationMs" to it.durationMs, "size" to it.sizeBytes, "file" to it.file, "valid" to it.valid) },
            "library" to p.library.map { it.first })
        File(root, "project.json").writeText(Json.write(meta))
    }

    @Suppress("UNCHECKED_CAST")
    fun load(): Project {
        val m = Json.parse(File(root, "project.json").readText()) as Map<String, Any?>
        val p = Project(m["name"] as String)
        for (a in (m["assets"] as List<Map<String, Any?>>)) p.assets.add(AssetMeta(a["id"] as String, a["name"] as String, a["kind"] as String, a["format"] as String, (a["w"] as Double).toInt(), (a["h"] as Double).toInt(),
            (a["durationMs"] as Double).toLong(), (a["size"] as Double).toLong(), a["file"] as String, a["valid"] as Boolean).also { it.valid = it.valid && File(root, it.file).exists() })
        for (n in (m["scenes"] as List<String>)) {
            val sm = Json.parse(File(root, "scenes/${safe(n)}.scene").readText()) as Map<String, Any?>
            val b = Scene(sm["name"] as String); b.w = sm["width"] as Double; b.h = sm["height"] as Double; b.joystick = sm["joystick"] as Boolean
            val c = Vire.compile(sm["vire"] as String, b); p.scenes.add(c.scene ?: throw IllegalStateException("Scene '$n' rusak: " + c.issues.firstOrNull()?.message))
        }
        p.active = (m["active"] as Double).toInt().coerceIn(0, p.scenes.size - 1)
        for (n in (m["library"] as List<String>)) { val f = File(root, "rules/${safe(n)}.rule"); if (f.exists()) p.library.add(n to Vire.parseRule(f.readText())) }
        return p
    }

    /** Impor satu file: validasi akses, format, integritas, metadata, duplikat, lalu salin ke penyimpanan proyek. Gagal = tidak ada entri. */
    fun importAsset(p: Project, fileName: String, bytes: ByteArray?, overwrite: Boolean = false, rename: Boolean = false): ImportResult {
        if (bytes == null) return ImportResult(fileName, false, "Izin akses ditolak atau file tidak dapat dibuka")
        val clean = fileName.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._\\- ]"), "_").replace(' ', '_')
        val info = try { Probe.probe(clean, bytes) } catch (e: IllegalArgumentException) { return ImportResult(fileName, false, e.message ?: "File rusak") }
        val kind = if (Probe.ext(clean) in Probe.IMAGE) "image" else "audio"
        var name = clean.substringBeforeLast('.'); val ex = Probe.ext(clean)
        val id = "a_" + Hash.sha1(bytes).take(10)
        p.assets.firstOrNull { it.id == id }?.let { if (!overwrite) return ImportResult(fileName, false, "Duplikat: isi file sama dengan aset '${it.name}'", duplicate = true) }
        val clash = p.assets.firstOrNull { it.name == name && it.id != id }
        if (clash != null) { if (rename) { var i = 2; while (p.assets.any { it.name == "${name}_$i" }) i++; name = "${name}_$i" } else if (!overwrite) return ImportResult(fileName, false, "Nama duplikat: ganti nama atau timpa?", duplicate = true) }
        val dir = if (kind == "image") imageDir() else audioDir()
        val rel = "assets/${if (kind == "image") "images" else "audio"}/$name.$ex"
        File(root, rel).writeBytes(bytes)
        val old = p.assets.firstOrNull { it.name == name || it.id == id }
        val meta = AssetMeta(id, name, kind, info.format, info.w, info.h, info.durationMs, bytes.size.toLong(), rel)
        if (old != null) { if (old.file != rel) File(root, old.file).delete(); p.assets.remove(old) }
        p.assets.add(meta); dir.hashCode()
        return ImportResult(fileName, true, "Berhasil diimpor (${info.format}${if (kind == "image") " ${info.w}×${info.h}" else if (info.durationMs > 0) " ${info.durationMs / 1000.0}s" else ""})", meta)
    }

    fun renameAsset(p: Project, h: History, a: AssetMeta, newName: String): List<Issue> {
        if (!Regex("[A-Za-z_][A-Za-z0-9_]*").matches(newName)) return listOf(Issue("Nama aset hanya huruf, angka, garis bawah"))
        if (p.assets.any { it.name == newName && it !== a }) return listOf(Issue("Nama '$newName' sudah dipakai"))
        val old = a.name; val oldFile = File(root, a.file); val newRel = a.file.substringBeforeLast('/') + "/" + newName + "." + Probe.ext(a.file)
        val iss = h.commit("Ganti nama aset") { p.scenes.forEach { s -> s.entities.forEach { if (it.sprite == old) it.sprite = newName } } }
        if (iss.none { !it.warning }) { oldFile.renameTo(File(root, newRel)); p.assets.replaceAll { if (it === a) AssetMeta(a.id, newName, a.kind, a.format, a.w, a.h, a.durationMs, a.sizeBytes, newRel, a.valid) else it } }
        return iss
    }
    fun deleteAsset(p: Project, a: AssetMeta): List<String> {
        val users = p.scenes.flatMap { s -> s.entities.filter { it.sprite == a.name }.map { "${s.name}/${it.name}" } }
        if (users.isNotEmpty()) return users
        File(root, a.file).delete(); p.assets.remove(a); return emptyList()
    }

    // ---------------------------------------------------------- versioning sederhana berbasis berkas
    class Version(val id: String, val label: String, val changed: List<String>)
    private fun tree() = root.walkTopDown().filter { it.isFile && !it.path.contains("/.versions/") && !it.path.contains("\\.versions\\") }.toList()
    private fun rel(f: File) = f.relativeTo(root).path.replace('\\', '/')
    fun snapshot(label: String): Version {
        val prev = versions().lastOrNull()?.let { File(root, ".versions/${it.id}") }
        var id = System.currentTimeMillis(); while (File(root, ".versions/$id").exists()) id++
        val d = File(root, ".versions/$id"); d.mkdirs()
        val changed = ArrayList<String>()
        for (f in tree()) { if (rel(f).startsWith("assets/")) continue; val r = rel(f); val t = File(d, r); t.parentFile.mkdirs(); f.copyTo(t, true)
            val pf = prev?.let { File(it, r) }; if (pf == null || !pf.exists() || pf.readText() != f.readText()) changed.add(r) }
        File(d, "_meta.txt").writeText(label + "\n" + changed.joinToString("\n")); return Version(id.toString(), label, changed)
    }
    fun versions(): List<Version> = File(root, ".versions").listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }?.map { d ->
        val l = File(d, "_meta.txt").takeIf { it.exists() }?.readLines() ?: listOf(""); Version(d.name, l.firstOrNull() ?: "", l.drop(1).filter { it.isNotBlank() }) } ?: emptyList()
    fun restore(v: Version): Project { val d = File(root, ".versions/${v.id}"); d.walkTopDown().filter { it.isFile && it.name != "_meta.txt" }.forEach { f -> val t = File(root, f.relativeTo(d).path); t.parentFile.mkdirs(); f.copyTo(t, true) }; return load() }
}

/** Ekspor paket game untuk build APK/AAB lewat GitHub Actions (aset yang tidak dipakai tidak disertakan). */
object Exporter {
    fun usedAssets(p: Project): Set<String> { val used = HashSet<String>()
        for (s in p.scenes) { s.entities.forEach { e -> e.sprite?.let { used.add(it) } }
            fun walk(e: Expr) { when (e) { is Expr.Lit -> (e.v as? Value.Str)?.let { used.add(it.v) }; is Expr.Bin -> { walk(e.l); walk(e.r) }; is Expr.Un -> walk(e.e); is Expr.Call -> e.args.forEach { walk(it) }; else -> {} } }
            s.rules.forEach { r -> (r.trigger as? Trigger.When)?.let { walk(it.cond) }; r.actions.forEach { a -> when (a) { is Stmt.Assign -> walk(a.value); is Stmt.Act -> a.args.forEach { walk(it) } } } } }
        return p.assets.filter { it.name in used }.map { it.name }.toSet() }

    fun export(p: Project, store: ProjectStore, out: OutputStream, appId: String = "id.virelia.game", appName: String = p.name): List<String> {
        store.save(p); val used = usedAssets(p); val included = ArrayList<String>()
        ZipOutputStream(out).use { z ->
            fun put(path: String, data: ByteArray) { z.putNextEntry(ZipEntry(path)); z.write(data); z.closeEntry() }
            for (f in store.root.walkTopDown().filter { it.isFile }) { val r = f.relativeTo(store.root).path.replace('\\', '/')
                if (r.startsWith(".versions/")) continue
                if (r.startsWith("assets/images/") || r.startsWith("assets/audio/")) { val a = p.assets.firstOrNull { it.file == r }; if (a == null || a.name !in used) continue; included.add(r) }
                if (r.startsWith("assets/atlases/")) continue
                put("game/$r", f.readBytes()) }
            put("game/export.json", Json.write(linkedMapOf("appId" to appId, "appName" to appName, "assets" to included)).toByteArray())
            put(".github/workflows/virelia-build.yml", WORKFLOW.toByteArray())
            put("README_EXPORT.md", README.replace("{{name}}", appName).toByteArray())
        }
        return included
    }
    const val README = """# {{name}} — paket ekspor Virelia

1. Salin folder `game/` ke `app/src/main/assets/game/` pada repositori Virelia (proyek Android ini).
2. Salin `.github/workflows/virelia-build.yml` ke repositori yang sama, lalu push.
3. GitHub Actions menghasilkan **APK** (artifact `apk`) dan **AAB** (artifact `aab`).
4. Saat `app/src/main/assets/game/project.json` ada, aplikasi berjalan sebagai *player* (langsung memainkan game, tanpa editor).

Penandatanganan rilis: isi secret `KEYSTORE_B64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` di repositori.
"""
    const val WORKFLOW = """name: Virelia Build
on:
  push:
    branches: [ main ]
  workflow_dispatch:
jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with: { distribution: temurin, java-version: 17 }
      - name: Siapkan Android SDK (bawaan runner)
        run: |
          export ANDROID_HOME="${'$'}{ANDROID_HOME:-${'$'}ANDROID_SDK_ROOT}"
          yes | "${'$'}ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --licenses > /dev/null || true
          "${'$'}ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" "platforms;android-35" "build-tools;35.0.0" > /dev/null
      - uses: gradle/actions/setup-gradle@v4
        with: { gradle-version: 8.14.3 }
      - name: Build APK (debug, siap pasang)
        run: gradle --no-daemon assembleDebug
      - name: Build AAB (release)
        run: gradle --no-daemon bundleRelease
        env:
          KEYSTORE_B64: ${'$'}{{ secrets.KEYSTORE_B64 }}
          KEYSTORE_PASSWORD: ${'$'}{{ secrets.KEYSTORE_PASSWORD }}
          KEY_ALIAS: ${'$'}{{ secrets.KEY_ALIAS }}
          KEY_PASSWORD: ${'$'}{{ secrets.KEY_PASSWORD }}
      - uses: actions/upload-artifact@v4
        with: { name: apk, path: app/build/outputs/apk/debug/*.apk }
      - uses: actions/upload-artifact@v4
        with: { name: aab, path: app/build/outputs/bundle/release/*.aab }
"""
}

/** Perhitungan Memory Budget (nilai aktual disuplai UI/OS; fungsi ini hanya menyusun dan menandai peringatan). */
class MemRow(val key: String, val label: String, val bytes: Long)
object Mem { fun warn(rows: List<MemRow>, budget: Long) = rows.sumOf { it.bytes } > budget * 0.85 }
