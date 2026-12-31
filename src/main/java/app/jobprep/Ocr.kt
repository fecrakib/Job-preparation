package app.jobprep

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.googlecode.tesseract.android.TessBaseAPI
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** অফলাইন মোড: PDF পাতা -> ছবি -> Tesseract OCR -> প্রশ্ন */
object Ocr {
    fun parse(context: Context, file: File, progress: (String) -> Unit): JSONArray {
        val dir = File(context.filesDir, "tessdata").apply { mkdirs() }
        for (l in listOf("ben", "eng")) {
            val out = File(dir, "$l.traineddata")
            if (!out.exists()) {
                val tmp = File(dir, "$l.tmp")
                context.assets.open("tessdata/$l.traineddata").use { i -> tmp.outputStream().use { i.copyTo(it) } }
                tmp.renameTo(out)
            }
        }
        fun engine(lang: String) = TessBaseAPI().apply {
            check(init(context.filesDir.absolutePath, lang)) { "OCR চালু হয়নি" }
            setPageSegMode(TessBaseAPI.PageSegMode.PSM_SINGLE_COLUMN)
        }
        val mixed = engine("ben+eng")
        val english = engine("eng")
        val text = StringBuilder()
        try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { pdf ->
                    for (n in 0 until pdf.pageCount) {
                        progress("অফলাইনে পড়া হচ্ছে: পৃষ্ঠা ${n + 1} / ${pdf.pageCount}\nঅ্যাপ খোলা রাখুন।")
                        val page = pdf.openPage(n).use { p ->
                            val w = 2000
                            val b = Bitmap.createBitmap(w, w * p.height / p.width, Bitmap.Config.ARGB_8888)
                            b.eraseColor(Color.WHITE)
                            p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            b
                        }
                        for (column in columns(page)) text.append(read(mixed, english, column))
                    }
                }
            }
        } finally { mixed.recycle(); english.recycle() }
        return split(text.toString())
    }

    /** হালকা জলছাপ মুছে সাদা-কালো করে, দুই কলাম থাকলে ভাগ করে */
    private fun columns(b: Bitmap): List<Bitmap> {
        val w = b.width; val h = b.height
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        for (i in px.indices) {
            val c = px[i]
            px[i] = if ((Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000 < 140) Color.BLACK else Color.WHITE
        }
        b.setPixels(px, 0, w, 0, 0, w, h)
        fun dark(x: Int) = (h / 4 until h * 3 / 4).count { px[it * w + x] == Color.BLACK } / (h / 2f)
        val band = (w * 45 / 100)..(w * 55 / 100)
        val cut = band.firstOrNull { dark(it) > 0.6f } ?: band.firstOrNull { x -> (x - 5..x + 5).all { dark(it) < 0.003f } }
            ?: return listOf(b)
        return listOf(Bitmap.createBitmap(b, 0, 0, cut, h), Bitmap.createBitmap(b, cut, 0, w - cut, h))
    }

    private class Word(val text: String, val box: Rect, val conf: Float, val newLine: Boolean)

    private fun words(t: TessBaseAPI, b: Bitmap): List<Word> {
        t.setImage(b)
        t.getUTF8Text()
        val out = mutableListOf<Word>()
        val it = t.resultIterator ?: return out
        val level = TessBaseAPI.PageIteratorLevel.RIL_WORD
        it.begin()
        do {
            val s = it.getUTF8Text(level) ?: continue
            out.add(Word(s, it.getBoundingRect(level), it.confidence(level), it.isAtBeginningOf(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE)))
        } while (it.next(level))
        it.delete()
        return out
    }

    /** বাংলা পাসে ইংরেজি শব্দ ভুল হলে ইংরেজি পাসের শব্দ বসানো হয় */
    private fun read(mixed: TessBaseAPI, english: TessBaseAPI, b: Bitmap): String {
        val en = words(english, b)
        val out = StringBuilder()
        for (w in words(mixed, b)) {
            val e = en.firstOrNull { it.box.contains(w.box.centerX(), w.box.centerY()) && Math.abs(it.box.width() - w.box.width()) < w.box.width() * 0.3 }
            val use = if (e != null && e.conf > maxOf(w.conf, 60f) && e.text.all { it.code < 128 }) e.text else w.text
            out.append(if (w.newLine) "\n" else " ").append(use)
        }
        return out.append('\n').toString()
    }

    private const val B = "(?<![\\u0980-\\u09FFA-Za-z])"
    private val answer = Regex("$B(?:উত্তর|উ)[ \\t]*[.:ঃ,][ \\t]*([কখগঘ])")
    private val labels = "কখগঘ".map { Regex("$B$it[ \\t]*[.)]") }
    private val reference = Regex("^\\s*(?:পৃষ্|ব্যাখ্যা)[^\\n]*(\\n[^\\n]*(Math|Edition|সংস্করণ)[^\\n]*)?")
    private val junk = Regex("Recent Job|বিসিএস ও ব্যাংক|শতভাগ কমন|লাইব্রেরি|সংস্করণ|Edition\\)|www\\.|prebd|পৃষ্ঠা\\s*[:ঃ]")
    private fun clean(s: String) = s.lines().filterNot { junk.containsMatchIn(it) }.joinToString("\n")

    private val number = Regex("(?m)^[ \\t]*\\S{0,3}[0-9০-৯]+[ \\t]*[.।]")

    /** প্রতিটি "ক." থেকে একটি প্রশ্ন ধরা হয়, তাই প্রশ্ন নম্বর ভুল পড়লেও সমস্যা হয় না */
    private fun split(t: String): JSONArray {
        val starts = labels[0].findAll(t).map { it.range.first }.toList()
        val out = JSONArray()
        var prev = 0
        starts.forEachIndexed { i, start ->
            val end = starts.getOrElse(i + 1) { t.length }
            val block = t.substring(start, end)
            var stem = t.substring(minOf(prev, start), start)
            val ans = answer.find(block)
            val head = clean(if (ans != null) block.substring(0, ans.range.first) else block.substringBefore("পৃষ্"))
            var cut = ans?.range?.last?.plus(1) ?: head.length
            val ref = reference.find(block.substring(cut))?.value ?: ""
            cut += ref.length
            prev = start + cut

            var from = 0
            val at = labels.mapNotNull { r -> r.find(head, from)?.also { from = it.range.last + 1 } }
            if (at.size < 2) return@forEachIndexed
            val opts = MutableList(4) { "" }
            at.forEachIndexed { k, m ->
                val letter = "কখগঘ".indexOf(m.value[0])
                opts[letter] = head.substring(m.range.last + 1, at.getOrNull(k + 1)?.range?.first ?: head.length).replace(Regex("\\s+"), " ").trim()
            }
            number.findAll(stem).lastOrNull()?.let { stem = stem.substring(it.range.first) }
            stem = clean(stem).replace("\n", " ")
                .replace(Regex("^\\s*[^\\s.।]{0,5}[.।]\\s*"), "").replace(Regex("\\s+"), " ").trim()
            if (stem.isEmpty()) stem = "সঠিক উত্তরটি বেছে নিন"
            out.put(JSONObject().put("q", stem).put("o", JSONArray(opts))
                .put("a", ans?.let { "কখগঘ".indexOf(it.groupValues[1]) } ?: -1)
                .put("e", ref.trim().takeIf { it.startsWith("ব্যাখ্যা") } ?: "").put("t", Parser.topic(stem)))
        }
        return out
    }
}
