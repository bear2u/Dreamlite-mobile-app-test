package dev.dreamlite.studio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer
import java.util.regex.Pattern

/** Qwen 계열 BPE. 조각의 번호가 합치기 순위와 같아서 어휘 파일 하나로 충분하다. */
class Tokenizer(vocab: ByteArray) {
    constructor(file: File) : this(file.readBytes())

    private val rank: HashMap<String, Int>

    init {
        val b = ByteBuffer.wrap(vocab).order(ByteOrder.LITTLE_ENDIAN)
        val n = b.int
        rank = HashMap(n * 4 / 3 + 1)
        for (i in 0 until n) {
            val len = b.short.toInt() and 0xffff
            if (len > 0) rank[String(vocab, b.position(), len, Charsets.ISO_8859_1)] = i
            b.position(b.position() + len)
        }
    }

    fun encode(text: String): IntArray {
        val out = ArrayList<Int>()
        val m = PATTERN.matcher(Normalizer.normalize(text, Normalizer.Form.NFC))
        while (m.find()) {
            val raw = String(m.group().toByteArray(Charsets.UTF_8), Charsets.ISO_8859_1)
            val parts = raw.mapTo(ArrayList()) { it.toString() }
            while (parts.size > 1) {
                var best = Int.MAX_VALUE
                var at = -1
                for (i in 0 until parts.size - 1) {
                    val r = rank[parts[i] + parts[i + 1]] ?: continue
                    if (r < best) { best = r; at = i }
                }
                if (at < 0) break
                parts[at] = parts[at] + parts[at + 1]
                parts.removeAt(at + 1)
            }
            parts.forEach { out += rank.getValue(it) }
        }
        return out.toIntArray()
    }

    private companion object {
        val PATTERN: Pattern = Pattern.compile(
            "(?i:'s|'t|'re|'ve|'m|'ll|'d)|[^\\r\\n\\p{L}\\p{N}]?[\\p{L}\\p{M}]+|\\p{N}| ?[^\\s\\p{L}\\p{M}\\p{N}]+[\\r\\n]*|\\s*[\\r\\n]+|\\s+(?!\\S)|\\s+"
        )
    }
}
