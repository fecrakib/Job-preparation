package app.jobprep

import android.util.Base64
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.ByteArrayOutputStream
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object Gemini {
    private const val PROMPT = "Ignore everything that is not part of a question: page headers and footers, exam title, date, marks, advertisements and book promotions (often a boxed or italic block at the bottom of a column), watermarks, website addresses, and page/book references such as পৃষ্ঠা: ... (… সংস্করণ). Extract every MCQ from these PDF pages in order (two columns: left first). The pages may be scanned Bengali; read them visually. Never translate. Option labels ক খ গ ঘ (or A B C D) mean 0 1 2 3, and a printed \"উ. গ\" means the answer is 2. Copy the text exactly, keep the original language. Return only a JSON array of objects: q (question without number), o (exactly 4 option strings without labels), a (0-3 index of the answer printed in the PDF; -1 if none is printed, never solve it yourself), e (only a real printed ব্যাখ্যা/explanation; never a page or book reference, else empty), t (one of: বাংলা, English, গণিত, সাধারণ জ্ঞান, কম্পিউটার, অন্যান্য)."

    class Batch(val questions: JSONArray, val next: Int, val total: Int)

    /** from পৃষ্ঠা থেকে মাত্র ২ পৃষ্ঠা পড়ে */
    fun parse(file: File, provider: String, key: String, model: String, from: Int, progress: (String) -> Unit): Batch {
        val out = JSONArray()
        val part = File(file.path + ".part")
        var end = 0
        var total = 0
        try {
            PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                total = doc.numberOfPages
                end = minOf(from + if (provider == "openrouter") 1 else 2, total)
                PDDocument().use { d -> for (i in from until end) d.importPage(doc.getPage(i)); d.save(part) }
            }
            progress("পৃষ্ঠা ${from + 1}-$end / $total পড়া হচ্ছে… অ্যাপ খোলা রাখুন।")
            val qs = try {
                ask(part, provider, key, model)
            } catch (e: Exception) {
                if (listOf("AI 429", "AI 502", "AI 503").none { e.message?.startsWith(it) == true }) throw e
                progress("সার্ভার ব্যস্ত, ৩০ সেকেন্ড পর আর একবার চেষ্টা…")
                Thread.sleep(30000L)
                ask(part, provider, key, model)
            }
            for (i in 0 until qs.length()) {
                val q = qs.getJSONObject(i)
                if (q.optJSONArray("o")?.length() != 4 || q.optString("q").isEmpty()) continue
                if (!q.has("a") || q.optInt("a", -1) !in 0..3) q.put("a", -1)
                out.put(q.put("e", q.optString("e")).put("t", q.optString("t", "অন্যান্য")))
            }
        } finally { part.delete() }
        return Batch(out, end, total)
    }

    /** এক পৃষ্ঠার PDF থেকে JPEG ছবি (OpenRouter-এর ফ্রি মডেলের জন্য) */
    private fun picture(file: File): String =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { pdf ->
                pdf.openPage(0).use { p ->
                    val w = 1600
                    val b = Bitmap.createBitmap(w, w * p.height / p.width, Bitmap.Config.ARGB_8888)
                    b.eraseColor(Color.WHITE)
                    p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                    val out = ByteArrayOutputStream()
                    b.compress(Bitmap.CompressFormat.JPEG, 85, out)
                    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                }
            }
        }

    private fun ask(file: File, provider: String, key: String, model: String): JSONArray {
        require(file.length() < 14_000_000) { "২ পৃষ্ঠা মিলে 14 MB-র বেশি, PDF কম্প্রেস করে দিন" }
        val data = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
        fun obj(vararg p: Pair<String, Any>) = JSONObject().apply { p.forEach { put(it.first, it.second) } }
        fun arr(vararg v: Any) = JSONArray().apply { v.forEach { put(it) } }
        fun texts(a: JSONArray) = (0 until a.length()).joinToString("") { a.getJSONObject(it).optString("text") }
        val text = when (provider) {
            "openrouter" -> {
                val content = arr(obj("type" to "text", "text" to PROMPT),
                    obj("type" to "image_url", "image_url" to obj("url" to "data:image/jpeg;base64,${picture(file)}")))
                val reply = post("https://openrouter.ai/api/v1/chat/completions", mapOf("Authorization" to "Bearer $key"),
                    obj("model" to model, "messages" to arr(obj("role" to "user", "content" to content))))
                check(reply.has("choices")) { "OpenRouter: " + reply.optJSONObject("error")?.optString("message") }
                reply.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content")
            }
            else -> {
                val parts = arr(obj("inline_data" to obj("mime_type" to "application/pdf", "data" to data)), obj("text" to PROMPT))
                val reply = post("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent", mapOf("x-goog-api-key" to key),
                    obj("contents" to arr(obj("parts" to parts)), "generationConfig" to obj("responseMimeType" to "application/json")))
                texts(reply.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts"))
            }
        }
        val from = text.indexOf('[')
        val to = text.lastIndexOf(']')
        check(from >= 0 && to > from) { "AI থেকে প্রশ্নের তালিকা আসেনি" }
        return JSONArray(text.substring(from, to + 1))
    }

    private fun post(url: String, headers: Map<String, String>, body: JSONObject): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 30000
        c.readTimeout = 300000
        c.setRequestProperty("Content-Type", "application/json")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        if (c.responseCode != 200) error("AI ${c.responseCode}: " + c.errorStream?.bufferedReader()?.readText()?.take(300))
        return JSONObject(c.inputStream.bufferedReader().readText())
    }
}
