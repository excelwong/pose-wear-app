package com.example.posewear

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets

/** Tela 引擎返回的错误（业务失败，不重试）。 */
class TelaException(msg: String) : Exception(msg)

/** 显存不足：由 Generator 捕获后逐档降低分辨率重试。 */
class OomException(msg: String) : Exception(msg)

/**
 * Tela 0.5.x 的 OpenAI 兼容媒体接口（取代原 ComfyUI 客户端）。
 *
 * 只保留两条生成路径：
 *  - 图片：POST /v1/images/generations，模型 minimax_h3_image_pruned_int8_convrot（8 步内出图，同步返回）
 *  - 连接自检：GET /health
 *
 * 参考图直接以 data URI 内联上传（Tela 的 refs 支持 data:image/...;base64），
 * 不再需要 ComfyUI 的 /upload/image 预上传。
 */
object TelaClient {
    /** 图片模型 id（Tela models 目录下的 minimax_h3_image_pruned_int8_convrot 别名）。 */
    const val IMAGE_MODEL = "minimax_h3_image_pruned_int8_convrot"

    /** 参考图统一缩到 0.5MP，控制显存与请求体大小。 */
    const val REF_SIZE = "0.5mp"

    private const val CONNECT_TIMEOUT_MS = 15000

    private fun open(url: String, readMs: Int): HttpURLConnection {
        val c = URL(url).openConnection(Proxy.NO_PROXY) as HttpURLConnection
        c.connectTimeout = CONNECT_TIMEOUT_MS
        c.readTimeout = readMs
        return c
    }

    private fun readAll(c: HttpURLConnection): String = try {
        c.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
    } catch (e: Exception) {
        ""
    }

    private fun readError(c: HttpURLConnection): String = try {
        c.errorStream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
    } catch (e: Exception) {
        ""
    }

    /** 把底层网络异常翻译成中文提示。 */
    private fun friendly(e: Exception): TelaException {
        val msg = e.message ?: ""
        return when {
            e is SocketTimeoutException ->
                TelaException("请求超时（${msg}）。Tela 首次加载权重或长视频任务较慢，可在「5.模型与参数」调大生成超时。")
            e is ConnectException ->
                TelaException("无法连接到 Tela（${msg}）。请确认电脑上已双击 start-tela-minimax-h3.bat，地址端口与设置页一致。")
            e is SocketException && msg.contains("abort", true) ->
                TelaException("网络连接被中断（Software caused connection abort）。请保持屏幕亮起并开启后台运行权限后重试。")
            e is UnknownHostException ->
                TelaException("无法解析主机地址（${msg}）。请检查 IP 是否填对。")
            e is IOException ->
                TelaException("网络读写失败（${e.javaClass.simpleName}: ${msg}）。")
            else -> TelaException("${e.javaClass.simpleName}: ${msg}")
        }
    }

    /** 从 Tela 的 OpenAI 风格错误体里取出可读信息。 */
    private fun errorText(raw: String): String = try {
        val j = JSONObject(raw)
        val e = j.optJSONObject("error")
        e?.optString("message")?.takeIf { it.isNotBlank() } ?: raw
    } catch (e: Exception) {
        raw
    }

    private fun isOom(s: String): Boolean {
        val l = s.lowercase()
        return l.contains("out of memory") || l.contains("cuda oom") ||
            l.contains("allocation on device") || l.contains("vram")
    }

    /** GET /health —— 设置页「测试连接」。 */
    fun health(base: String, timeoutSec: Int): JSONObject {
        val ms = timeoutSec.coerceIn(3, 120) * 1000
        val c = open("${base}/health", ms)
        c.requestMethod = "GET"
        try {
            val code = c.responseCode
            if (code !in 200..299) throw TelaException("HTTP ${code} ${errorText(readError(c))}")
            return JSONObject(readAll(c))
        } catch (e: TelaException) {
            throw e
        } catch (e: Exception) {
            throw friendly(e)
        } finally {
            c.disconnect()
        }
    }

    /**
     * POST /v1/images/generations —— 同步出图，返回 PNG 字节。
     * refs 顺序即提示词里的 <Picture 1..N> 顺序（人物 → 服装 → 姿态）。
     */
    fun image(
        base: String,
        prompt: String,
        width: Int,
        height: Int,
        steps: Int,
        seed: Long,
        refs: List<ByteArray>,
        timeoutSec: Int
    ): ByteArray {
        val body = JSONObject()
            .put("model", IMAGE_MODEL)
            .put("prompt", prompt)
            .put("size", "${width}x${height}")
            .put("steps", steps)
            .put("seed", seed)
            .put("response_format", "b64_json")
            .put("output_format", "png")
        if (refs.isNotEmpty()) {
            val arr = JSONArray()
            refs.forEach { png ->
                arr.put(
                    JSONObject()
                        .put("data", "data:image/png;base64," + Base64.encodeToString(png, Base64.NO_WRAP))
                        .put("size", REF_SIZE)
                )
            }
            body.put("refs", arr)
        }
        val payload = body.toString().toByteArray(StandardCharsets.UTF_8)

        val c = open("${base}/v1/images/generations", timeoutSec.coerceIn(30, 7200) * 1000)
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setFixedLengthStreamingMode(payload.size)
        try {
            c.outputStream.use { it.write(payload) }
            val code = c.responseCode
            val text = if (code in 200..299) readAll(c) else errorText(readError(c))
            if (code !in 200..299) {
                if (isOom(text)) throw OomException("显存不足：${text.take(300)}")
                throw TelaException("生成失败 (HTTP ${code})：${text.take(600)}")
            }
            val data = JSONObject(text).optJSONArray("data")
            val item = data?.optJSONObject(0)
                ?: throw TelaException("Tela 未返回图片数据")
            val b64 = item.optString("b64_json")
            if (b64.isBlank()) {
                val url = item.optString("url")
                if (url.isBlank()) throw TelaException("Tela 未返回图片数据")
                return fetchBytes(url, timeoutSec)
            }
            return Base64.decode(b64, Base64.DEFAULT)
        } catch (e: TelaException) {
            throw e
        } catch (e: OomException) {
            throw e
        } catch (e: Exception) {
            throw friendly(e)
        } finally {
            c.disconnect()
        }
    }

    /** response_format=url 时的兜底下载。 */
    private fun fetchBytes(url: String, timeoutSec: Int): ByteArray {
        val c = open(url, timeoutSec.coerceIn(30, 7200) * 1000)
        c.requestMethod = "GET"
        try {
            if (c.responseCode !in 200..299) throw TelaException("下载图片失败 HTTP ${c.responseCode}")
            val bos = ByteArrayOutputStream()
            c.inputStream.use { it.copyTo(bos) }
            return bos.toByteArray()
        } finally {
            c.disconnect()
        }
    }
}
