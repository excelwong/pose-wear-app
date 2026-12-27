package com.example.posewear

import android.content.Context
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/** 一张参考图：locator = 本机绝对路径或 SAF content:// uri。 */
data class RefSpec(val kind: String, val locator: String, val uploadName: String)

data class GenSpec(
    val refs: List<RefSpec>,          // 顺序：人物 → 服装（可选）→ 姿态（可选）→ 发型（可选）
    val prompt: String,
    val ratioKey: String,
    val megapixels: Double,
    val seed: Long,
    val steps: Int,
    val cfg: Cfg,
    val personBaseName: String = ""   // 输入图片主文件名，用于输出命名
)

data class GenInfo(
    val path: String,
    val width: Int,
    val height: Int,
    val seconds: Long,
    val downgraded: Int,
    val promptId: String,
    val mode: String
)

/**
 * 生成流程（Tela 版）：参考图就地转 PNG → POST /v1/images/generations → b64 解码落盘。
 * 原来的 ComfyUI 上传 / 排队 / 轮询 / 取图四步全部省掉；显存不足仍逐档降分辨率重试。
 */
object Generator {
    private fun stage(msg: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).post { Store.setStatus(msg) }
    }

    private fun tick(msg: String) = stage(msg)

    fun outputDir(ctx: Context): File {
        val base = ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: ctx.filesDir
        return File(base, "PoseWear").apply { if (!exists()) mkdirs() }
    }

    suspend fun run(ctx: Context, spec: GenSpec, abort: AbortFlag): GenInfo =
        withContext(Dispatchers.IO) {
            require(spec.refs.isNotEmpty()) { "缺少人物照片，请先在「1.人物照片」中选择图片。" }
            val cfg = spec.cfg
            val base = cfg.baseUrl()
            val tag = SimpleDateFormat("HHmmss", Locale.US).format(Date())
            val mode = if (spec.refs.size > 1)
                spec.refs.drop(1).joinToString(" + ") { it.kind } else "仅人物原图"
            stage("生成模式：${mode}（${spec.refs.size} 张参考图 · MiniMax-H3-Image）")

            // 参考图只在最外层读一次，降档重试复用同一份 PNG
            if (abort.aborted) throw TelaException("已取消")
            stage("读取参考图…")
            val pngs = ArrayList<ByteArray>()
            for (r in spec.refs) {
                if (abort.aborted) throw TelaException("已取消")
                pngs += Images.pngBytes(ctx, r.locator)
            }

            val tiers = Resolution.tierSteps(spec.megapixels)
            var lastErr: String? = null
            for ((idx, mp) in tiers.withIndex()) {
                if (abort.aborted) throw TelaException("已取消")
                val (w, h) = Resolution.calc(spec.ratioKey, mp)
                stage(
                    if (idx > 0) "显存不足，自动降至 ${w}×${h} 重试（${idx + 1}/${tiers.size}）"
                    else "目标 ${w}×${h} · ${"%.2f".format(w * h / 1_000_000.0)} MP"
                )

                try {
                    val seed = if (spec.seed <= 0L) Random.nextInt(1, Int.MAX_VALUE).toLong() else spec.seed
                    val t0 = System.currentTimeMillis()
                    stage("已提交，正在生成…")
                    val bytes = TelaClient.image(
                        base = base,
                        prompt = spec.prompt,
                        width = w, height = h,
                        steps = spec.steps,
                        seed = seed,
                        refs = pngs,
                        timeoutSec = cfg.generationTimeout
                    )
                    val stamp = SimpleDateFormat("yyyyMMddHHmm", Locale.US).format(Date())
                    val stem = spec.personBaseName.ifBlank { "person" }
                    val file = File(outputDir(ctx), "${stem}_${stamp}.png")
                    file.writeBytes(bytes)
                    return@withContext GenInfo(
                        path = file.absolutePath, width = w, height = h,
                        seconds = (System.currentTimeMillis() - t0) / 1000,
                        downgraded = idx, promptId = tag, mode = mode
                    )
                } catch (e: TelaException) {
                    if (abort.aborted) throw e
                    if (isOomText(e.message ?: "")) {
                        lastErr = e.message; tick("显存不足，尝试降低分辨率…"); continue
                    }
                    throw e
                } catch (e: OomException) {
                    if (abort.aborted) throw TelaException("已取消")
                    lastErr = e.message; tick("显存不足，尝试降低分辨率…"); continue
                } catch (e: Exception) {
                    if (abort.aborted) throw TelaException("已取消")
                    if (isOomText(e.message ?: "")) {
                        lastErr = e.message; tick("显存不足，尝试降低分辨率…"); continue
                    }
                    throw e
                }
            }
            throw TelaException("显存不足，已尝试全部档位仍失败。${lastErr ?: ""}")
        }

    private fun isOomText(s: String): Boolean {
        val l = s.lowercase()
        return l.contains("out of memory") || l.contains("cuda oom") ||
            l.contains("allocation on device") || l.contains("vram")
    }
}
