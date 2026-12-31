package app.jobprep

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.ColorStateList
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.provider.OpenableColumns
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.CountDownTimer
import android.os.ParcelFileDescriptor
import android.view.Gravity
import android.view.View
import android.widget.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class MainActivity : Activity() {
    private lateinit var db: JSONObject
    private val store by lazy { File(filesDir, "data.json") }
    private var back: (() -> Unit)? = null
    private var timer: CountDownTimer? = null
    private var target = ""
    private var written = false
    private var useAi = false
    private var useExternal = false
    private val colors = listOf("#1e3a8a" to "#3b66d9", "#4c2a9e" to "#7c55d9", "#9d2459" to "#d6456f",
        "#115e70" to "#1c93a8", "#1c6b48" to "#2f9e6b", "#9a4a16" to "#cc7a2b")

    private val icons = mapOf("c2" to R.drawable.ic_scale, "c3" to R.drawable.ic_bank, "c4" to R.drawable.ic_bank,
        "c5" to R.drawable.ic_book, "c7" to R.drawable.ic_chart, "c8" to R.drawable.ic_gear, "c9" to R.drawable.ic_folder)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        PDFBoxResourceLoader.init(applicationContext)
        db = if (store.exists()) JSONObject(store.readText()) else JSONObject().put("cats", JSONArray()).put("sets", JSONArray()).also { d ->
            listOf("বিসিএস", "পিএসসি নন-ক্যাডার", "বিজেএস", "সরকারি ব্যাংক", "প্রাইভেট ব্যাংক", "প্রাইমারী", "নিবন্ধন", "আইবিএ বেসড", "বুয়েট বেসড", "অন্যান্য")
                .forEachIndexed { i, n -> d.getJSONArray("cats").put(JSONObject().put("id", "c$i").put("name", n).put("parent", "")) }
        }
        home("")
    }

    private fun save() = store.writeText(db.toString())
    private fun list(k: String) = db.getJSONArray(k).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun screen(title: String, prev: (() -> Unit)?): LinearLayout {
        timer?.cancel(); back = prev
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(14), dp(14), dp(30)) }
        window.statusBarColor = Color.parseColor("#0b1020")
        setContentView(ScrollView(this).apply { setBackgroundColor(Color.parseColor("#0b1020")); addView(box) })
        box.alpha = 0f; box.translationY = dp(16).toFloat()
        box.animate().alpha(1f).translationY(0f).setDuration(250).start()
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(16), dp(14), dp(16))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.parseColor("#4f46e5"), Color.parseColor("#0ea5a4"))).apply { cornerRadius = dp(22).toFloat() } }
        head.addView(ImageView(this).apply { setImageResource(R.mipmap.ic_launcher) }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(10) })
        head.text(title, 21f).typeface = android.graphics.Typeface.DEFAULT_BOLD
        box.addView(head, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        return box
    }

    private fun LinearLayout.panel() = LinearLayout(context).also {
        it.orientation = LinearLayout.VERTICAL; it.setPadding(dp(10), dp(8), dp(10), dp(8))
        it.background = GradientDrawable().apply { setColor(Color.parseColor("#171e36")); cornerRadius = dp(16).toFloat() }
        addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
    }

    private fun LinearLayout.text(s: String, size: Float = 16f, color: Int = Color.WHITE) =
        TextView(context).also { it.text = s; it.textSize = size; it.setTextColor(color); it.setPadding(dp(4), dp(6), dp(4), dp(6)); addView(it) }

    private fun card(s: String, c: Int, click: () -> Unit) = TextView(this).apply {
        text = s; textSize = 15f; typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL); setTextColor(Color.WHITE); gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(13), dp(16), dp(13))
        val p = colors[c % colors.size]
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.parseColor(p.first), Color.parseColor(p.second))).apply { cornerRadius = dp(18).toFloat() }
        setOnClickListener { click() }
        foreground = RippleDrawable(ColorStateList.valueOf(0x55ffffff), null, GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(18).toFloat() })
        elevation = dp(3).toFloat()
    }

    private fun LinearLayout.button(s: String, c: Int = 0, icon: Int = 0, click: () -> Unit) =
        card(s, c, click).also { it.setCompoundDrawablesWithIntrinsicBounds(icon, 0, 0, 0); it.compoundDrawablePadding = dp(12)
            addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }) }

    private fun ask(title: String, value: String, done: (String) -> Unit) {
        val e = EditText(this).apply { setText(value) }
        AlertDialog.Builder(this).setTitle(title).setView(e)
            .setPositiveButton("সেভ") { _, _ -> if (e.text.isNotBlank()) done(e.text.toString().trim()) }.show()
    }

    private fun manage(o: JSONObject, key: String, refresh: () -> Unit): Boolean {
        AlertDialog.Builder(this).setItems(arrayOf("নাম বদলান", "মুছুন")) { _, i ->
            if (i == 0) ask("নতুন নাম", o.getString("name")) { o.put("name", it); save(); refresh() }
            else if (key == "cats" && (list("cats").any { it.getString("parent") == o.getString("id") } || list("sets").any { it.getString("cat") == o.getString("id") }))
                Toast.makeText(this, "আগে ভেতরের জিনিস মুছুন", Toast.LENGTH_SHORT).show()
            else AlertDialog.Builder(this).setMessage("${o.getString("name")} মুছবেন?").setPositiveButton("হ্যাঁ") { _, _ ->
                val a = db.getJSONArray(key)
                for (j in a.length() - 1 downTo 0) if (a.getJSONObject(j) === o) a.remove(j)
                save(); refresh()
            }.show()
        }.show()
        return true
    }

    private fun home(id: String) {
        val cat = list("cats").find { it.getString("id") == id }
        val box = screen(cat?.getString("name") ?: "আমার জব সল্যুশন", cat?.let { c -> { home(c.getString("parent")) } })
        val grid = GridLayout(this).apply { columnCount = 3 }
        box.addView(grid)
        list("cats").filter { it.getString("parent") == id }.forEachIndexed { i, c ->
            val v = card(c.getString("name"), i) { home(c.getString("id")) }.apply {
                gravity = Gravity.CENTER; textSize = 13f; maxLines = 2; setPadding(dp(6), dp(10), dp(6), dp(8))
                compoundDrawablePadding = dp(6); setCompoundDrawablesWithIntrinsicBounds(0, if (id.isNotEmpty()) R.drawable.ic_folder else icons[c.getString("id")] ?: R.drawable.ic_cap, 0, 0)
            }
            v.setOnLongClickListener { manage(c, "cats") { home(id) } }
            grid.addView(v, GridLayout.LayoutParams().apply { width = (resources.displayMetrics.widthPixels - dp(28)) / 3 - dp(8); height = dp(96); setMargins(dp(4), dp(4), dp(4), dp(4)) })
        }
        box.button("নতুন ক্যাটেগরি / সাব-ক্যাটেগরি", 3, R.drawable.ic_add) {
            ask("ক্যাটেগরির নাম", "") { db.getJSONArray("cats").put(JSONObject().put("id", "c${System.currentTimeMillis()}").put("name", it).put("parent", id)); save(); home(id) }
        }
        if (id.isEmpty()) {
            box.button("AI সেটিংস: ${names[providers.indexOf(provider)]}", 1) { settings { home(id) } }
            return
        }
        box.button("MCQ PDF আপলোড", 4, R.drawable.ic_upload) {
            AlertDialog.Builder(this).setTitle("কোন মোডে পড়বেন?")
                .setItems(arrayOf("অফলাইন (AI ছাড়া, ফ্রি)", "AI মোড (ইন্টারনেট লাগবে)", "ChatGPT/অন্য AI অ্যাপ থেকে আনুন (key লাগে না)")) { _, i ->
                    useExternal = i == 2
                    if (i == 1) withKey { useAi = true; pick(id, false) } else { useAi = false; pick(id, false) }
                }.show()
        }
        box.button("লিখিত PDF আপলোড", 5, R.drawable.ic_upload) { pick(id, true) }
        list("sets").filter { it.getString("cat") == id }.forEach { s ->
            val w = s.getBoolean("written")
            val v = box.button(s.getString("name") + if (w) "\nলিখিত" else "\n${s.getJSONArray("qs").length()} প্রশ্ন", if (w) 1 else 0, R.drawable.ic_doc) { if (w) openPdf(s) else modes(s) }
            v.setOnLongClickListener { manage(s, "sets") { home(id) } }
        }
    }

    private fun pick(cat: String, w: Boolean) {
        target = cat; written = w
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE), 1)
    }

    override fun onActivityResult(r: Int, res: Int, data: Intent?) {
        val uri = data?.data ?: return
        val file = File(filesDir, "${System.currentTimeMillis()}.pdf")
        val cat = target; val w = written
        if (w) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "লিখিত প্রশ্ন"
            ask("নাম দিন", name.removeSuffix(".pdf")) {
                db.getJSONArray("sets").put(JSONObject().put("cat", cat).put("name", it).put("written", true).put("uri", uri.toString()).put("qs", JSONArray())); save(); home(cat)
            }
            return
        }
        if (useExternal) {
            useExternal = false
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            ask("পরীক্ষার নাম দিন", "নতুন পরীক্ষা") {
                val set = JSONObject().put("cat", cat).put("name", it).put("written", false).put("source", uri.toString()).put("qs", JSONArray())
                db.getJSONArray("sets").put(set); save(); modes(set); send(set)
            }
            return
        }
        val wantAi = useAi
        val wait = AlertDialog.Builder(this).setMessage("পড়া হচ্ছে…").setCancelable(false).show()
        Thread {
            val result = runCatching {
                contentResolver.openInputStream(uri)!!.use { i -> file.outputStream().use { i.copyTo(it) } }
                if (wantAi) JSONArray() else {
                    val typed = runCatching { Parser.parse(file) }.getOrDefault(JSONArray())
                    if (typed.length() > 0) typed else Ocr.parse(applicationContext, file) { m -> runOnUiThread { wait.setMessage(m) } }
                }
            }
            runOnUiThread {
                wait.dismiss()
                val qs = result.getOrNull()
                if (wantAi && qs != null) ai(file, cat)
                else if (qs != null && qs.length() > 0) finishImport(file, cat, qs)
                else AlertDialog.Builder(this).setMessage("অফলাইনে প্রশ্ন পাওয়া যায়নি। " + (result.exceptionOrNull()?.message ?: ""))
                    .setPositiveButton("AI দিয়ে চেষ্টা") { _, _ -> withKey { ai(file, cat) } }
                    .setNegativeButton("বাতিল") { _, _ -> file.delete() }.setCancelable(false).show()
            }
        }.start()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    private val prefs by lazy { getSharedPreferences("ai", MODE_PRIVATE) }

    private val providers = listOf("gemini", "openrouter")
    private val names = arrayOf("Gemini", "OpenRouter (ফ্রি)")
    private val provider get() = prefs.getString("provider", "gemini")!!.takeIf { it in providers } ?: "gemini"
    private fun keyName(p: String) = if (p == "gemini") "key" else "key_$p"
    private fun modelName(p: String) = if (p == "gemini") "model" else "model_$p"
    private fun model(p: String) = prefs.getString(modelName(p), mapOf("gemini" to "gemini-flash-latest", "openrouter" to "openrouter/free")[p])!!

    private fun settings(done: () -> Unit) {
        AlertDialog.Builder(this).setTitle("কোন AI ব্যবহার করবেন?")
            .setSingleChoiceItems(names, providers.indexOf(provider)) { d, i ->
                d.dismiss()
                val p = providers[i]
                ask("${names[i]} API key", prefs.getString(keyName(p), "")!!) { k ->
                    ask("মডেলের নাম", model(p)) { m ->
                        prefs.edit().putString("provider", p).putString(keyName(p), k.trim()).putString(modelName(p), m.trim()).apply()
                        done()
                    }
                }
            }.show()
    }

    private fun withKey(done: () -> Unit) {
        if (prefs.getString(keyName(provider), "")!!.isNotEmpty()) done() else settings(done)
    }

    private fun ai(file: File, cat: String) {
        ask("পরীক্ষার নাম দিন", "নতুন পরীক্ষা") {
            val set = JSONObject().put("cat", cat).put("name", it).put("written", false).put("file", file.name)
                .put("qs", JSONArray()).put("next", 0).put("total", 0)
            db.getJSONArray("sets").put(set); save(); home(cat)
            aiStep(set)
        }
    }

    private fun aiStep(s: JSONObject) {
        val wait = AlertDialog.Builder(this).setMessage("AI দিয়ে পড়া হচ্ছে…").setCancelable(false).show()
        val from = s.getInt("next")
        Thread {
            val result = runCatching {
                Gemini.parse(File(filesDir, s.getString("file")), provider, prefs.getString(keyName(provider), "")!!, model(provider), from) { m -> runOnUiThread { wait.setMessage(m) } }
            }
            runOnUiThread {
                wait.dismiss()
                val batch = result.getOrNull()
                val dialog = AlertDialog.Builder(this).setCancelable(false)
                    .setNegativeButton("পরে") { _, _ -> modes(s) }
                if (batch == null) {
                    dialog.setMessage("এই ধাপ পড়া যায়নি। আগের ${s.getJSONArray("qs").length()}টি প্রশ্ন সেভ আছে।\n${result.exceptionOrNull()?.message ?: ""}")
                        .setPositiveButton("আবার চেষ্টা") { _, _ -> withKey { aiStep(s) } }
                } else {
                    for (i in 0 until batch.questions.length()) s.getJSONArray("qs").put(batch.questions.getJSONObject(i))
                    s.put("next", batch.next).put("total", batch.total); save()
                    dialog.setMessage("${batch.next} / ${batch.total} পৃষ্ঠা শেষ। এ ধাপে ${batch.questions.length()}টি, মোট ${s.getJSONArray("qs").length()}টি প্রশ্ন সেভ হয়েছে।")
                    if (batch.next < batch.total) dialog.setPositiveButton("পরের ধাপ পড়ুন") { _, _ -> withKey { aiStep(s) } }
                    else dialog.setNegativeButton("ঠিক আছে") { _, _ -> modes(s) }
                }
                dialog.show()
            }
        }.start()
    }

    private fun finishImport(file: File, cat: String, qs: JSONArray) {
        val missing = (0 until qs.length()).count { qs.getJSONObject(it).getInt("a") < 0 }
        ask("${qs.length()}টি প্রশ্ন পাওয়া গেছে" + (if (missing > 0) " (${missing}টির উত্তর নেই)" else "") + "। নাম দিন", "নতুন পরীক্ষা") {
            db.getJSONArray("sets").put(JSONObject().put("cat", cat).put("name", it).put("written", false).put("file", file.name).put("qs", qs)); save(); home(cat)
        }
    }

    private fun openPdf(s: JSONObject) {
        if (!s.has("uri")) return viewPdf(s)
        val uri = Uri.parse(s.getString("uri"))
        runCatching {
            contentResolver.openFileDescriptor(uri, "r")!!.close()
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(view, "কোন রিডারে পড়বেন?"))
        }.onFailure { toast("ফাইলটি খোলা গেল না। সরানো/মোছা হলে আবার যোগ করুন।") }
    }

    private fun edit(q: JSONObject, done: () -> Unit) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), 0, dp(20), 0) }
        val g = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        for (k in 0..3) g.addView(RadioButton(this).apply { id = k + 1; text = "${"কখগঘ"[k]}  " })
        if (q.getInt("a") >= 0) g.check(q.getInt("a") + 1)
        val e = EditText(this).apply { hint = "ব্যাখ্যা লিখুন"; setText(q.getString("e")); minLines = 3 }
        fun field(value: String, h: String) = EditText(this).apply { setText(value); hint = h; box.addView(this) }
        val question = field(q.getString("q"), "প্রশ্ন")
        val options = (0..3).map { field(q.getJSONArray("o").getString(it), "অপশন ${"কখগঘ"[it]}") }
        box.text("সঠিক উত্তর"); box.addView(g); box.addView(e)
        AlertDialog.Builder(this).setTitle("সম্পাদনা").setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("সেভ") { _, _ -> q.put("q", question.text.toString().trim()).put("o", JSONArray(options.map { it.text.toString().trim() })); q.put("a", g.checkedRadioButtonId.let { if (it > 0) it - 1 else -1 }).put("e", e.text.toString().trim()); save(); done() }
            .setNegativeButton("বাতিল", null).show()
    }

    private fun questions(s: JSONObject) = s.getJSONArray("qs").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }

    /** নির্দেশনা ক্লিপবোর্ডে কপি করে PDF অন্য অ্যাপে শেয়ার করে */
    private fun send(s: JSONObject) {
        val prompt = Gemini.PROMPT + "\nPut the JSON array in one code block. Do only 2 pages per reply, starting with pages 1-2; when I write next, do the following 2 pages."
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("prompt", prompt))
        toast("নির্দেশনা কপি হয়েছে। AI অ্যাপে পেস্ট করে পাঠান।")
        runCatching {
            val uri = Uri.parse(s.getString("source"))
            contentResolver.openFileDescriptor(uri, "r")!!.close()
            val share = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_TEXT, prompt).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            share.clipData = ClipData.newRawUri("pdf", uri)
            startActivity(Intent.createChooser(share, "কোন অ্যাপে পাঠাবেন?"))
        }.onFailure { toast("PDF পাঠানো গেল না। AI অ্যাপে নিজে আপলোড করুন।") }
    }

    private fun paste(s: JSONObject) {
        val input = EditText(this).apply { hint = "AI-এর পুরো উত্তর এখানে পেস্ট করুন"; minLines = 5; maxLines = 10; gravity = Gravity.TOP }
        val clip = (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.text?.toString() ?: ""
        if ("\"o\"" in clip && !clip.startsWith("Ignore")) input.setText(clip)
        AlertDialog.Builder(this).setTitle("উত্তর আনুন").setView(input)
            .setPositiveButton("যোগ করুন") { _, _ -> addReply(s, input.text.toString()) }
            .setNegativeButton("বাতিল", null).show()
    }

    private fun addReply(s: JSONObject, text: String) {
        val found = runCatching { JSONArray(text.substring(text.indexOf('['), text.lastIndexOf(']') + 1)) }.getOrNull()
            ?: return toast("প্রশ্নের তালিকা পড়া গেল না। পুরো উত্তরটি কপি করুন।")
        val qs = s.getJSONArray("qs")
        val seen = (0 until qs.length()).map { qs.getJSONObject(it).getString("q") }.toMutableSet()
        var added = 0
        for (i in 0 until found.length()) {
            val q = found.optJSONObject(i) ?: continue
            val o = q.optJSONArray("o")
            val question = q.optString("q").trim()
            if (o?.length() != 4 || question.isEmpty() || !seen.add(question)) continue
            qs.put(JSONObject().put("q", question).put("o", o).put("a", q.optInt("a", -1).takeIf { it in 0..3 } ?: -1)
                .put("e", q.optString("e")).put("t", q.optString("t", "অন্যান্য")))
            added++
        }
        save(); modes(s)
        toast("${added}টি নতুন প্রশ্ন যোগ হয়েছে, মোট ${qs.length()}টি")
    }

    private fun modes(s: JSONObject) {
        val box = screen(s.getString("name"), { home(s.getString("cat")) })
        if (s.has("next") && (s.getInt("total") == 0 || s.getInt("next") < s.getInt("total")))
            box.button("বাকি পাতা AI দিয়ে পড়ুন (${s.getInt("next")}/${if (s.getInt("total") == 0) "?" else s.getInt("total").toString()} শেষ)", 4, R.drawable.ic_upload) { withKey { aiStep(s) } }
        if (s.has("source")) {
            box.button("AI-এর উত্তর পেস্ট করুন", 4, R.drawable.ic_add) { paste(s) }
            box.button("PDF ও নির্দেশনা AI অ্যাপে পাঠান", 1, R.drawable.ic_upload) { send(s) }
        }
        box.button("রিডিং মোড", 0, R.drawable.ic_doc) { read(s, questions(s), { modes(s) }) }
        box.button("পরীক্ষা দিন (শাফল, নেগেটিভ ০.৫)", 2, R.drawable.ic_timer) { exam(s) }
    }

    private fun read(s: JSONObject, qs: List<JSONObject>, prev: () -> Unit, picked: Map<JSONObject, Int> = emptyMap()) {
        val box = screen(s.getString("name"), prev)
        qs.forEachIndexed { n, q ->
            val item = box.panel()
            fun draw() {
                item.removeAllViews()
                item.text("${n + 1}. ${q.getString("q")}", 17f)
                val o = q.getJSONArray("o"); val a = q.getInt("a")
                for (k in 0..3) item.text("${"কখগঘ"[k]}. ${o.getString(k)}" + (if (k == a) "  ✓" else if (k == picked[q]) "  ✗ আপনার উত্তর" else ""),
                    color = if (k == a) Color.parseColor("#4ade80") else if (k == picked[q]) Color.parseColor("#f87171") else Color.LTGRAY)
                if (q.getString("e").isNotEmpty()) {
                    val link = item.text("💡 ব্যাখ্যা দেখুন ▾", color = Color.CYAN)
                    link.setOnClickListener { link.text = q.getString("e"); link.setTextColor(Color.LTGRAY) }
                }
                item.text("✎ প্রশ্ন / উত্তর / ব্যাখ্যা সম্পাদনা", 14f, Color.parseColor("#a5b4fc")).setOnClickListener { edit(q) { draw() } }
            }
            draw()
        }
    }

    private fun exam(s: JSONObject) {
        val qs = questions(s).filter { it.getInt("a") >= 0 }.shuffled()
        if (qs.isEmpty()) return toast("আগে রিডিং মোডে সঠিক উত্তর দিন")
        val picked = mutableMapOf<JSONObject, Int>()
        val box = screen(s.getString("name"), { AlertDialog.Builder(this).setMessage("পরীক্ষা বাতিল করবেন?").setPositiveButton("হ্যাঁ") { _, _ -> modes(s) }.show() })
        val clock = box.text("", 20f, Color.YELLOW)
        qs.forEachIndexed { n, q ->
            val item = box.panel()
            item.text("${n + 1}. ${q.getString("q")}", 17f)
            val g = RadioGroup(this)
            for (k in 0..3) g.addView(RadioButton(this).apply {
                id = View.generateViewId(); text = q.getJSONArray("o").getString(k); setTextColor(Color.WHITE); textSize = 16f
                setOnClickListener { picked[q] = k }
            })
            item.addView(g)
        }
        box.button("Finish Exam", 5) { result(s, qs, picked) }
        timer = object : CountDownTimer(qs.size * 36_000L, 1000) {
            override fun onTick(ms: Long) { clock.text = "সময় বাকি %d:%02d".format(ms / 60000, ms / 1000 % 60) }
            override fun onFinish() = result(s, qs, picked)
        }.start()
    }

    private fun result(s: JSONObject, qs: List<JSONObject>, picked: Map<JSONObject, Int>) {
        val right = qs.filter { picked[it] == it.getInt("a") }
        val wrong = qs.filter { it in picked && picked[it] != it.getInt("a") }
        val skip = qs.filter { it !in picked }
        val box = screen("ফলাফল", { modes(s) })
        box.text("নম্বর: ${right.size - wrong.size * 0.5} / ${qs.size}", 24f, Color.YELLOW)
        fun open(l: List<JSONObject>) = read(s, l, { result(s, qs, picked) }, picked)
        box.button("✓ সঠিক: ${right.size}", 4) { open(right) }
        box.button("✗ ভুল: ${wrong.size}", 2) { open(wrong) }
        box.button("বাদ দেওয়া: ${skip.size}", 1) { open(skip) }
        box.text("বিষয় অনুযায়ী ভুল", 18f)
        wrong.groupBy { it.getString("t") }.forEach { (t, l) -> box.button("$t: ${l.size}", 3) { open(l) } }
    }

    private fun viewPdf(s: JSONObject) {
        val box = screen(s.getString("name"), { home(s.getString("cat")) })
        val pdf = PdfRenderer(ParcelFileDescriptor.open(File(filesDir, s.getString("file")), ParcelFileDescriptor.MODE_READ_ONLY))
        val w = resources.displayMetrics.widthPixels
        for (i in 0 until pdf.pageCount) pdf.openPage(i).use { p ->
            val bmp = Bitmap.createBitmap(w, w * p.height / p.width, Bitmap.Config.RGB_565)
            bmp.eraseColor(Color.WHITE)
            p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            box.addView(ImageView(this).apply { setImageBitmap(bmp); adjustViewBounds = true })
        }
        pdf.close()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { back?.invoke() ?: super.onBackPressed() }
}
