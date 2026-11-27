package dev.il2cpp.dumper

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

class MainActivity : Activity() {

    private lateinit var logView: TextView
    private lateinit var scroll: ScrollView
    private lateinit var selLabel: TextView
    private lateinit var dumpBtn: Button

    private var selectedPkg: String? = null
    private var selectedUri: Uri? = null

    private val pool = Executors.newSingleThreadExecutor()
    private val ansi = Regex("\u001B\\[[;?\\d]*[A-Za-z]")
    private val reqApk = 11

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0F1C"))
            setPadding(dp(16), dp(40), dp(16), dp(16))
        }

        root.addView(TextView(this).apply {
            text = "IL2CPP DUMPER"
            textSize = 26f
            setTextColor(Color.parseColor("#22D3EE"))
            typeface = Typeface.DEFAULT_BOLD
        })

        selLabel = TextView(this).apply {
            text = "ما اخترت شي"
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(12), 0, dp(12))
        }
        root.addView(selLabel)

        root.addView(button("اختر لعبة منصّبة") { pickInstalled() })
        root.addView(button("اختر ملف APK") { pickApk() })
        dumpBtn = button("DUMP") { runDump() }
        root.addView(dumpBtn)

        logView = TextView(this).apply {
            setTextColor(Color.parseColor("#A7F3D0"))
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#05080F"))
            addView(logView)
        }
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply { topMargin = dp(12) })

        setContentView(root)
        log("جاهز. اختر اللعبة ثم اضغط DUMP.")
    }

    private fun button(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.parseColor("#1E3A5F"))
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) }
    }

    private fun log(msg: String) {
        runOnUiThread {
            logView.append(msg + "\n")
            scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private fun pickInstalled() {
        val apps = packageManager.getInstalledApplications(0)
            .filter { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 }
            .sortedBy { packageManager.getApplicationLabel(it).toString().lowercase() }
        val labels = apps.map { packageManager.getApplicationLabel(it).toString() }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("اختر اللعبة")
            .setItems(labels) { _, i ->
                selectedPkg = apps[i].packageName
                selectedUri = null
                selLabel.text = "اللعبة: ${labels[i]} (${apps[i].packageName})"
            }
            .show()
    }

    private fun pickApk() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(i, reqApk)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == reqApk && res == RESULT_OK && data?.data != null) {
            selectedUri = data.data
            selectedPkg = null
            selLabel.text = "APK: ${selectedUri?.lastPathSegment}"
        }
    }

    private fun runDump() {
        dumpBtn.isEnabled = false
        logView.text = ""
        pool.execute {
            try {
                doDump()
            } catch (e: Throwable) {
                log("[ERR] ${e.javaClass.simpleName}: ${e.message}")
            } finally {
                runOnUiThread { dumpBtn.isEnabled = true }
            }
        }
    }

    private fun copyEntry(z: ZipFile, e: ZipEntry, dst: File) {
        z.getInputStream(e).use { i -> dst.outputStream().use { o -> i.copyTo(o) } }
    }

    private fun doDump() {
        val work = File(cacheDir, "work")
        work.deleteRecursively()
        work.mkdirs()

        val sources = mutableListOf<File>()
        var nativeDir: String? = null

        val pkg = selectedPkg
        val uri = selectedUri
        if (pkg != null) {
            val ai = packageManager.getApplicationInfo(pkg, 0)
            sources += File(ai.sourceDir)
            ai.splitSourceDirs?.forEach { sources += File(it) }
            nativeDir = ai.nativeLibraryDir
        } else if (uri != null) {
            val f = File(work, "picked.apk")
            contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
            sources += f
        } else {
            log("اختر لعبة أو APK أولاً.")
            return
        }

        val lib = File(work, "libil2cpp.so")
        val meta = File(work, "global-metadata.dat")

        log("[..] أبحث عن الملفات داخل ${sources.size} ملف APK...")
        for (src in sources) {
            ZipFile(src).use { z ->
                val entries = z.entries().toList()
                if (!lib.exists()) {
                    entries.firstOrNull { it.name == "lib/arm64-v8a/libil2cpp.so" }
                        ?.let { copyEntry(z, it, lib) }
                }
                if (!meta.exists()) {
                    entries.firstOrNull { it.name.endsWith("global-metadata.dat") }
                        ?.let { copyEntry(z, it, meta) }
                }
            }
        }
        if (!lib.exists() && nativeDir != null) {
            val n = File(nativeDir, "libil2cpp.so")
            if (n.canRead()) n.copyTo(lib)
        }

        if (!lib.exists()) { log("[ERR] ما لقيت libil2cpp.so (arm64)."); return }
        if (!meta.exists()) { log("[ERR] ما لقيت global-metadata.dat."); return }
        log("[OK] libil2cpp.so = ${lib.length() / 1048576} MB | metadata = ${meta.length() / 1048576} MB")

        val bin = File(applicationInfo.nativeLibraryDir, "libil2cppdumper.so")
        if (!bin.exists()) { log("[ERR] المحرك (il2cpp_dumper) مو موجود داخل التطبيق."); return }

        val out = File(work, "out")
        out.mkdirs()

        log("[..] تشغيل المحرك...")
        val p = ProcessBuilder(bin.absolutePath, lib.absolutePath, meta.absolutePath, out.absolutePath)
            .directory(work)
            .redirectErrorStream(true)
            .start()
        p.outputStream.close() // ما فيه إدخال، عشان ما يعلق لو طلب شي

        p.inputStream.bufferedReader().forEachLine { line ->
            val clean = ansi.replace(line, "").trim()
            if (clean.isNotEmpty()) log(clean)
        }
        val code = p.waitFor()
        log("[..] انتهى المحرك برمز $code")

        val dumpCs = out.walkTopDown().firstOrNull { it.name == "dump.cs" }
        if (dumpCs == null) { log("[ERR] ما طلع dump.cs."); return }

        val n = export(dumpCs.parentFile!!)
        log("[OK] نسخت $n ملف إلى Download/Dumper")
    }

    private fun export(dir: File): Int {
        var n = 0
        dir.listFiles()?.filter { it.isFile }?.forEach { f ->
            val v = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, f.name)
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, "Download/Dumper")
            }
            val u = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
                ?: return@forEach
            contentResolver.openOutputStream(u)?.use { o -> f.inputStream().use { it.copyTo(o) } }
            n++
        }
        return n
    }
}
