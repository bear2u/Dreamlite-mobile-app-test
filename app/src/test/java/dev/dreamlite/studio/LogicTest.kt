package dev.dreamlite.studio

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class LogicTest {
    private fun res(n: String) = javaClass.classLoader!!.getResourceAsStream(n)!!.readBytes()

    @Test fun tokenizerMatchesOriginal() {
        val tok = Tokenizer(res("vocab.bin"))
        val g = JSONArray(String(res("golden.json")))
        for (i in 0 until g.length()) {
            val o = g.getJSONObject(i)
            val ids = o.getJSONArray("ids")
            assertArrayEquals(o.getString("t"), IntArray(ids.length()) { ids.getInt(it) }, tok.encode(o.getString("t")))
        }
    }

    @Test fun sigmasMatchPipeline() { // 1024x1024, 4단계: exp(1.15) 이동
        val s = Sampling.sigmas(1024, 1024)
        assertEquals(5, s.size); assertEquals(1f, s[0], 1e-6f); assertEquals(0f, s[4], 0f)
        assertEquals(0.90453, s[1].toDouble(), 1e-4); assertEquals(0.75951, s[2].toDouble(), 1e-4); assertEquals(0.51283, s[3].toDouble(), 1e-4)
    }

    @Test fun sizesAreMultiplesOf32AndKeepRatio() {
        for (base in listOf(512, 768, 1024)) for (r in listOf(1.0, 3 / 4.0, 4 / 3.0, 9 / 16.0, 16 / 9.0, 0.2, 5.0)) {
            val (w, h) = Sampling.size(r, base)
            assertEquals(0, w % 32); assertEquals(0, h % 32)
            assertTrue("$w x $h", w * h <= base * base * 1.1 && w * h >= base * base * 0.8)
            if (r in 0.5..2.0) assertEquals(r, w.toDouble() / h, r * 0.09)
        }
        assertEquals(1024 to 1024, Sampling.size(1.0, 1024))
    }

    @Test fun tilesCoverEverythingOnce() {
        for (len in listOf(128, 192, 256, 456)) for (maxCore in listOf(64, 96, 200)) {
            var next = 0
            for (t in Sampling.tiles(len, maxCore, 16)) {
                assertEquals(next, t.start); next = t.end
                assertTrue(t.padStart <= t.start && t.padEnd >= t.end && t.padStart >= 0 && t.padEnd <= len)
                assertTrue(t.padStart == 0 || t.start - t.padStart == 16); assertTrue(t.padEnd == len || t.padEnd - t.end == 16)
            }
            assertEquals(len, next)
        }
    }
}
