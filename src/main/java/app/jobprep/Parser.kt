package app.jobprep

import android.graphics.RectF
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripperByArea
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object Parser {
    private val topics = linkedMapOf(
        "Database" to "database|sql|normal form|transaction|ddl",
        "Networking" to "network|ethernet|protocol|ip address|proxy|wi-fi|http|server|dns",
        "Security" to "security|attack|firewall|signature|eavesdrop|intrusion",
        "Software Engineering" to "software|testing|sdlc|maintenance|requirement|design pattern",
        "Programming/DSA" to "java|c\\+\\+|class|inheritance|algorithm|heap|array|postfix|bst",
        "OS" to "scheduling|deadlock|starvation|process|hypervisor|raid",
        "AI" to "\\bai\\b|model|learning|activation",
        "Math" to "price|interest|probability|age|digits|population|tank|find|cube")

    fun topic(q: String) = topics.entries.firstOrNull { Regex("\\b(${it.value})", RegexOption.IGNORE_CASE).containsMatchIn(q) }?.key ?: "অন্যান্য"

    fun parse(file: File): JSONArray {
        val text = StringBuilder()
        PDDocument.load(file).use { doc ->
            for (page in doc.pages) {
                val w = page.cropBox.width; val h = page.cropBox.height
                val s = PDFTextStripperByArea()
                s.sortByPosition = true
                s.addRegion("l", RectF(0f, 50f, w / 2, h - 50))
                s.addRegion("r", RectF(w / 2, 50f, w, h - 50))
                s.extractRegions(page)
                text.append(s.getTextForRegion("l")).append('\n').append(s.getTextForRegion("r")).append('\n')
            }
        }
        val t = text.toString()
        val marks = mutableListOf<MatchResult>()
        var pos = 0
        for (n in 1..500) {
            val m = Regex("(?m)^\\s*$n\\.(?!\\d)").find(t, pos) ?: break
            marks.add(m); pos = m.range.last + 1
        }
        val out = JSONArray()
        marks.forEachIndexed { i, m ->
            val block = t.substring(m.range.last + 1, marks.getOrNull(i + 1)?.range?.first ?: t.length)
            val ans = Regex("Correct\\s*Ans\\s*:\\s*([A-D])").find(block) ?: return@forEachIndexed
            val head = block.substring(0, ans.range.first)
            val at = mutableListOf<MatchResult>()
            var p = 0
            for (l in "ABCD") {
                val o = Regex("(?<![A-Za-z])$l\\.").find(head, p) ?: return@forEachIndexed
                at.add(o); p = o.range.last + 1
            }
            fun clean(x: String) = x.replace(Regex("\\s+"), " ").trim()
            val q = clean(head.substring(0, at[0].range.first).replace(Regex("\\[[^\\]]*]"), ""))
            val opts = JSONArray()
            at.forEachIndexed { k, o -> opts.put(clean(head.substring(o.range.last + 1, at.getOrNull(k + 1)?.range?.first ?: head.length))) }
            val ex = block.substring(ans.range.last + 1).substringAfter('\n', "").substringBefore("Generated on")
            out.put(JSONObject().put("q", q).put("o", opts).put("a", "ABCD".indexOf(ans.groupValues[1])).put("e", clean(ex)).put("t", topic(q)))
        }
        return out
    }
}
