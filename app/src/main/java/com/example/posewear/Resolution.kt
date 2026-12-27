package com.example.posewear

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt
import java.util.Locale

/** 与桌面版 resolution.py 完全一致：w = a*32*u, h = b*32*u；档位「名称：数值MP」。 */
object Resolution {
    val RATIOS: LinkedHashMap<String, Pair<Int, Int>> = linkedMapOf(
        "1:1" to (1 to 1),
        "2:3" to (2 to 3),
        "3:4" to (3 to 4),
        "4:5" to (4 to 5),
        "9:16" to (9 to 16),
        "4:3" to (4 to 3),
        "3:2" to (3 to 2),
        "16:9" to (16 to 9),
        "21:9" to (21 to 9)
    )

    const val UNIT = 32

    // 只剩 MiniMax-H3-Image 一条出图路径；高档位面向 24 GB 显存，显存不足会自动逐档降级。
    val TIERS: LinkedHashMap<String, Double> = linkedMapOf(
        "H3：20MP" to 20.0,
        "H3：18MP" to 18.0,
        "H3：16MP" to 16.0,
        "极限：9.4MP(4K)" to 9.4,
        "超清：7.2MP" to 7.2,
        "高清：5.3MP" to 5.3,
        "标准：2.4MP" to 2.4,
        "快速：1.5MP" to 1.5,
        "低显存：1MP" to 1.0,
        "低显存：0.6MP" to 0.6
    )

    /** 引擎名固定为 h3（保留函数是为了兼容旧调用点与界面文案）。 */
    fun engineFor(megapixels: Double): String = "h3"

    fun engineForTier(name: String): String = "h3"

    fun calc(ratioKey: String, megapixels: Double): Pair<Int, Int> {
        val ab = RATIOS[ratioKey] ?: RATIOS["2:3"]!!
        val a = ab.first.toDouble()
        val b = ab.second.toDouble()
        var u = sqrt(megapixels * 1_000_000.0 / (a * b * UNIT * UNIT)).roundToInt()
        if (u < 1) u = 1
        return Pair((a * UNIT * u).toInt(), (b * UNIT * u).toInt())
    }

    /** 当前档位（含）逐档降到底，用于显存不足自动重试。 */
    fun tierSteps(megapixels: Double, engine: String? = null): List<Double> {
        val list = TIERS.values.filter { it <= megapixels + 1e-6 }
        return list.ifEmpty { listOf(megapixels) }
    }

    fun tierIndex(megapixels: Double): Int {
        var idx = 0
        TIERS.values.forEachIndexed { i, v ->
            if (abs(v - megapixels) < 1e-6) idx = i
        }
        return idx
    }

    fun tierName(megapixels: Double): String =
        TIERS.entries.firstOrNull { abs(it.value - megapixels) < 1e-6 }?.key
            ?: TIERS.keys.first()

    fun tierValue(name: String): Double? = TIERS[name]

    /** 与桌面版 _update_res_label() 一致：备注只显示最终宽高，如 1280:1920。 */
    fun resolutionText(ratioKey: String, megapixels: Double): String {
        val (w, h) = calc(ratioKey, megapixels)
        return "$w:$h"
    }

    /** 参数页用：把档位名与当前比例下的尺寸一起说清楚。 */
    fun tierDetail(ratioKey: String, megapixels: Double): String =
        "${tierName(megapixels)} · 当前 $ratioKey → ${resolutionText(ratioKey, megapixels)}"

    /** 档位切换时的提示文案。 */
    fun engineHint(megapixels: Double): String = "MiniMax-H3-Image（6–8 步 / CFG 1）"

    /** 最接近的画幅比例：返回 (比例键, 相对偏差%)；宽高非法时返回 null。
     *  与桌面版 resolution.nearest_ratio 一致：距离取 |ln(r / t)|，横竖幅对称。 */
    fun nearestRatio(w: Int, h: Int): Pair<String, Double>? {
        if (w <= 0 || h <= 0) return null
        val r = w.toDouble() / h
        var bestKey: String? = null
        var bestDist = Double.POSITIVE_INFINITY
        for ((key, ab) in RATIOS) {
            val t = ab.first.toDouble() / ab.second
            val d = abs(ln(r / t))
            if (d < bestDist - 1e-12) {
                bestKey = key
                bestDist = d
            }
        }
        val k = bestKey ?: return null
        val ab = RATIOS[k]!!
        val dev = abs(r / (ab.first.toDouble() / ab.second) - 1.0) * 100.0
        return Pair(k, dev)
    }

    /** 人物照片下方的两行说明，与桌面版 resolution.photo_info_text 逐字一致。 */
    fun photoInfoText(w: Int, h: Int): String {
        val near = nearestRatio(w, h)
            ?: return "分辨率读取失败，无法显示画幅比例。"
        val (key, dev) = near
        val mp = w.toDouble() * h / 1_000_000.0
        val r = w.toDouble() / h
        return String.format(
            Locale.ROOT,
            "分辨率 %d × %d（%.1f MP）· 宽高比 %.3f\n最接近画幅比例 %s（偏差 %.1f%%）· 建议把输出画幅比例设为 %s",
            w, h, mp, r, key, dev, key
        )
    }
}
