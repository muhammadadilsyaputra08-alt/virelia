package id.virelia.app

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import id.virelia.core.*
import java.io.File

class MainActivity : Activity(), Host {
    private lateinit var container: FrameLayout
    private var editor: EditorScreen? = null
    private val pages = ArrayList<() -> View>()     // tumpukan halaman penuh di atas editor
    private var pageView: View? = null
    private val assetState = AssetBrowserState(); private val vireState = VireState()
    private var homeShown = true; private var playerMode = false
    private var lastUris: List<Uri> = emptyList()
    private val insets = android.graphics.Rect()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); Session.init(this)
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        @Suppress("DEPRECATION") window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        container = FrameLayout(this).apply { setBackgroundColor(Theme.bg); setOnApplyWindowInsetsListener { _, w ->
            @Suppress("DEPRECATION") run { insets.set(w.systemWindowInsetLeft, w.systemWindowInsetTop, w.systemWindowInsetRight, w.systemWindowInsetBottom) }
            if (Build.VERSION.SDK_INT >= 28) w.displayCutout?.let { insets.set(maxOf(insets.left, it.safeInsetLeft), maxOf(insets.top, it.safeInsetTop), maxOf(insets.right, it.safeInsetRight), maxOf(insets.bottom, it.safeInsetBottom)) }
            pageView?.setPadding(insets.left, insets.top, insets.right, insets.bottom); w } }
        setContentView(container)
        if (!tryPlayerMode()) showHome()
    }

    // ------------------------------------------------------------ mode player (APK hasil ekspor)
    private fun tryPlayerMode(): Boolean {
        val has = try { assets.list("game")?.contains("project.json") == true } catch (_: Exception) { false }; if (!has) return false
        val dir = File(filesDir, "player_game"); val mark = File(dir, ".v${packageManager.getPackageInfo(packageName, 0).let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong() }}")
        if (!mark.exists()) { dir.deleteRecursively(); copyAssets("game", dir); mark.writeText("ok") }
        playerMode = true; Session.openDir(dir); Session.startPlay()
        val sv = SceneView(this); sv.setBackgroundColor(Theme.bg); container.removeAllViews(); container.addView(sv, ViewGroup.LayoutParams(-1, -1)); return true
    }
    private fun copyAssets(path: String, to: File) { val l = assets.list(path) ?: return
        if (l.isEmpty()) { to.parentFile?.mkdirs(); assets.open(path).use { i -> to.outputStream().use { o -> i.copyTo(o) } } } else { to.mkdirs(); for (n in l) copyAssets("$path/$n", File(to, n)) } }

    // ------------------------------------------------------------ navigasi
    private fun showHome() { homeShown = true; editor = null; pages.clear(); pageView = null; Session.close(); container.removeAllViews()
        container.addView(homePage(this) { showHome() }.also { it.setPadding(insets.left, insets.top, insets.right, insets.bottom); pageView = it }) }
    override fun openProject(name: String) { if (Session.project?.name != name) Session.open(name); homeShown = false; container.removeAllViews(); val e = EditorScreen(this, this); editor = e; container.addView(e.shell, ViewGroup.LayoutParams(-1, -1)); e.shell.requestApplyInsets() }
    private fun push(f: () -> View) { pages.add(f); renderPage() }
    private fun renderPage() { pageView?.let { container.removeView(it) }; pageView = null
        val f = pages.lastOrNull() ?: return; val v = f(); v.setPadding(insets.left, insets.top, insets.right, insets.bottom); v.setBackgroundColor(Theme.bg); pageView = v; container.addView(v, ViewGroup.LayoutParams(-1, -1)) }
    override fun back() { if (pages.isNotEmpty()) { pages.removeAt(pages.size - 1); renderPage(); if (pages.isEmpty()) editor?.refresh() } else if (!homeShown && !playerMode) showHome() else finish() }
    override fun onBackPressed() { when { playerMode -> finish(); pages.isNotEmpty() -> back(); homeShown -> finish(); editor?.onBack() == true -> {}; else -> back() } }
    override fun openVire() { vireState.dirty = false; push { virePage(this, vireState) { renderPage() } } }
    override fun openAssets() { push { assetBrowserPage(this, assetState) { renderPage() } } }
    override fun openSettings() { push { settingsPage(this) { renderPage() } } }
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); editor?.onConfig(); container.requestApplyInsets() }

    // ------------------------------------------------------------ SAF
    override fun pickAssets(tree: Boolean) {
        if (tree) startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), 2)
        else startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/png", "image/jpeg", "audio/wav", "audio/x-wav", "audio/ogg", "audio/mpeg", "application/ogg")).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 1)
    }
    override fun saveExport() { startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE, "${Session.project?.name ?: "game"}.virelia.zip"), 3) }
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data); if (res != RESULT_OK || data == null) return
        when (req) {
            1 -> { val l = ArrayList<Uri>(); data.clipData?.let { c -> for (i in 0 until c.itemCount) l.add(c.getItemAt(i).uri) } ?: data.data?.let { l.add(it) }; runImport(l) }
            2 -> data.data?.let { t -> runImport(Assets.listTree(this, t)) }
            3 -> data.data?.let { u -> try { val p = Session.project!!; val inc = contentResolver.openOutputStream(u)!!.use { Exporter.export(p, Session.store!!, it) }; toast("Paket diekspor (${inc.size} aset disertakan)") } catch (e: Exception) { toast("Ekspor gagal: ${e.message}") } }
        }
    }
    private fun runImport(uris: List<Uri>, overwrite: Boolean = false, rename: Boolean = false) {
        if (uris.isEmpty()) { toast("Tidak ada file yang didukung"); return }; lastUris = uris
        Assets.importAll(this, uris, overwrite, rename) { res -> assetState.results = res; resolveDuplicates(res, uris) { ds, ow, rn -> runImport(ds, ow, rn) }; if (pageView != null && pages.isNotEmpty()) renderPage() }
    }
    override fun playPreview(a: AssetMeta) { val f = File(Session.store!!.root, a.file); try { MediaPlayer().apply { setDataSource(f.path); prepare(); setOnCompletionListener { release() }; start() } } catch (_: Exception) { toast("Tidak bisa memutar") } }
    override fun onPause() { super.onPause(); if (!playerMode) Session.save() }
    override fun onDestroy() { super.onDestroy(); Audio.stopAll() }
}
