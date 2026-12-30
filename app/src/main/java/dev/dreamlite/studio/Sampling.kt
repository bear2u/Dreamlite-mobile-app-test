package dev.dreamlite.studio

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

data class Tile(val start: Int, val end: Int, val padStart: Int, val padEnd: Int)

object Sampling {
    const val STEPS = 4

    /** 원본 파이프라인의 시간 이동 공식. 마지막에 0을 붙인다. */
    fun sigmas(w: Int, h: Int): FloatArray {
        val seq = (w / 16) * (h / 16)
        val slope = (1.15 - 0.5) / (4096 - 256)
        val e = exp(seq * slope + 0.5 - slope * 256)
        return FloatArray(STEPS + 1) { i -> if (i == STEPS) 0f else { val s = 1.0 - i.toDouble() / STEPS; (e / (e + (1 / s - 1))).toFloat() } }
    }

    /** 비율(가로/세로)에 가장 가까우면서 넓이가 base x base 안팎인 32의 배수 크기. */
    fun size(ratio: Double, base: Int): Pair<Int, Int> {
        val r = ratio.coerceIn(0.25, 4.0)
        var best = base to base
        var bestCost = Double.MAX_VALUE
        val ideal = sqrt(base.toDouble() * base * r)
        for (w in 32..base * 3 step 32) {
            if (abs(w - ideal) > 96) continue
            for (h in 32..base * 3 step 32) {
                val area = w.toDouble() * h / (base.toDouble() * base)
                if (area > 1.1 || area < 0.8) continue
                val cost = abs(ln(w.toDouble() / h / r)) + 0.35 * abs(ln(area))
                if (cost < bestCost) { bestCost = cost; best = w to h }
            }
        }
        return best
    }

    /** 길이 len을 겹치는 여백 pad가 있는 조각으로 나눈다. 여백은 이음매를 없애려고 함께 계산했다가 버린다. */
    fun tiles(len: Int, maxCore: Int, pad: Int): List<Tile> {
        val n = (len + maxCore - 1) / maxCore
        return (0 until n).map { i ->
            val a = len * i / n
            val b = len * (i + 1) / n
            Tile(a, b, maxOf(0, a - pad), minOf(len, b + pad))
        }
    }
}
