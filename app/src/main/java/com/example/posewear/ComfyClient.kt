package com.example.posewear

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
import java.net.URLEncoder
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import java.util.UUID

class ComfyException(msg: String) : Exception(msg)
class OomException(msg: String) : Exception(msg)

/**
 * 桌面版 comfy_client.py 的 Android 移植：7 个 HTTP 接口。
 * 强制 Proxy.NO_PROXY，等价于桌面版 requests.Session(trust_env=False)，避免系统代理拦截局域网请求。
 *
 * 网络健壮性（对齐桌面版 + Tailscale 慢速隧道场景）：
 *  1. 大操作超时独立设置：上传 / 取图 120 秒、提交 60 秒（桌面版同值），
 *     不再复用「请求超时」（设置页那个值只留给 GET /system_stats 测试连接）。
 *  2. 写操作与取图带重试：默认 3 次，指数退避 0.6s / 1.2s，应对隧道瞬时抖动。
 *     轮询 /history 本身就有循环，仍保留吞掉单次网络异常继续轮询的做法。
 *  3. 网络异常转成中文提示：超时 / 连接被重置（Software caused connection abort）
 *     统一给出「Tailscale 网络较慢或被中断」的引导，而不是抛原始英文异常。
 */
object ComfyClient {
    val clientId: String = UUID.randomUUID().toString()

    // 大操作超时基线，与桌面版 comfy_client.py 一致
    private const val UPLOAD_TIMEOUT_SEC = 120
    private const val QUEUE_TIMEOUT_SEC = 60
    private const val FETCH_TIMEOUT_SEC = 120
    private const val HISTORY_TIMEOUT_MS = 8000
    private const val RETRY_TIMES = 3
    private const val RETRY_BASE_DELAY_MS = 600L

    private fun open(url: String, connectMs: Int, readMs: Int): HttpURLConnection {
        val c = URL(url).openConnection(Proxy.NO_PROXY) as HttpURLConnection
        c.connectTimeout = connectMs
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

    /** 把底层网络异常翻译成用户能看懂的中文提示。 */
    private fun friendly(e: Exception): ComfyException {
        val msg = e.message ?: ""
        return when {
            e is SocketTimeoutException ->
                ComfyException("网络连接超时（${msg}）。Tailscale 等隧道较慢时，请确认隧道稳定，或把「5.模型与参数 → 请求超时」调大后再试。")
            e is ConnectException ->
                ComfyException("无法连接到 ComfyUI（${msg}）。请检查电脑端地址 / 端口与 Tailscale 是否在线。")
            e is SocketException && msg.contains("abort", true) ->
                ComfyException("网络连接被中断（Software caused connection abort）。这是隧道或系统回收连接导致，请开启后台运行权限并保持屏幕亮起；若持续失败请检查 Tailscale 稳定性。")
            e is UnknownHostException ->
                ComfyException("无法解析主机地址（${msg}）。请检查 IP 是否填对，或改用 Tailscale 的 100.x.y.z 地址。")
            e is IOException ->
                ComfyException("网络读写失败（${e.javaClass.simpleName}: ${msg}）。请检查网络与隧道连接后重试。")
            else -> ComfyException("${e.javaClass.simpleName}: ${msg}")
        }
    }

    /** 带重试与指数退避地执行一次网络操作；业务异常（ComfyException / OomException）不重试。 */
    private fun <T> withRetry(times: Int = RETRY_TIMES, block: () -> T): T {
        var last: Exception? = null
        repeat(times) { attempt ->
            try {
                return block()
            } catch (e: ComfyException) {
                throw e
            } catch (e: OomException) {
                throw e
            } catch (e: Exception) {
                last = e
                if (attempt < times - 1) Thread.sleep(RETRY_BASE_DELAY_MS * (1L shl attempt))
            }
        }
        throw friendly(last ?: IOException("网络请求失败"))
    }

    /** GET /system_stats —— 设置页「测试连接」用。小请求，沿用设置页的请求超时。 */
    fun systemStats(base: String, timeoutSec: Int): JSONObject {
        val c = open("${base}/system_stats", timeoutSec * 1000, timeoutSec * 1000)
        c.requestMethod = "GET"
        try {
            val code = c.responseCode
            if (code !in 200..299) throw ComfyException("HTTP ${code} ${readError(c)}")
            return JSONObject(readAll(c))
        } finally { c.disconnect() }
    }

    /** POST /upload/image (multipart/form-data) —— 返回 ComfyUI input 目录里的文件名。 */
    fun upload(base: String, png: ByteArray, name: String, timeoutSec: Int = UPLOAD_TIMEOUT_SEC): String =
        withRetry {
            val boundary = "----PWS${System.currentTimeMillis()}"
            val bos = ByteArrayOutputStream()
            fun textPart(field: String, value: String) {
                bos.write("--${boundary}\r\n".toByteArray(StandardCharsets.UTF_8))
                bos.write("Content-Disposition: form-data; name=\"${field}\"\r\n\r\n".toByteArray(StandardCharsets.UTF_8))
                bos.write(value.toByteArray(StandardCharsets.UTF_8))
                bos.write("\r\n".toByteArray(StandardCharsets.UTF_8))
            }
            bos.write("--${boundary}\r\n".toByteArray(StandardCharsets.UTF_8))
            bos.write("Content-Disposition: form-data; name=\"image\"; filename=\"${name}\"\r\n".toByteArray(StandardCharsets.UTF_8))
            bos.write("Content-Type: image/png\r\n\r\n".toByteArray(StandardCharsets.UTF_8))
            bos.write(png)
            bos.write("\r\n".toByteArray(StandardCharsets.UTF_8))
            textPart("overwrite", "true")
            textPart("type", "input")
            bos.write("--${boundary}--\r\n".toByteArray(StandardCharsets.UTF_8))
            val body = bos.toByteArray()

            val c = open("${base}/upload/image", timeoutSec * 1000, timeoutSec * 1000)
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=${boundary}")
            c.setFixedLengthStreamingMode(body.size)
            try {
                c.outputStream.use { it.write(body) }
                val code = c.responseCode
                if (code !in 200..299) throw ComfyException("上传失败 HTTP ${code} ${readError(c)}")
                val info = JSONObject(readAll(c))
                return@withRetry info.optString("name", name)
            } finally { c.disconnect() }
        }

    /** POST /prompt —— 返回 prompt_id。 */
    fun queue(base: String, flow: JSONObject, timeoutSec: Int = QUEUE_TIMEOUT_SEC): String =
        withRetry {
            val body = JSONObject()
                .put("prompt", flow)
                .put("client_id", clientId)
                .toString().toByteArray(StandardCharsets.UTF_8)
            val c = open("${base}/prompt", timeoutSec * 1000, timeoutSec * 1000)
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setFixedLengthStreamingMode(body.size)
            try {
                c.outputStream.use { it.write(body) }
                val code = c.responseCode
                val text = if (code in 200..299) readAll(c) else readError(c)
                if (code !in 200..299) throw ComfyException("工作流提交失败 (HTTP ${code}): ${text.take(2000)}")
                val data = JSONObject(text)
                if (data.has("node_errors") && data.getJSONObject("node_errors").length() > 0)
                    throw ComfyException("节点校验失败: ${data.getJSONObject("node_errors")}")
                return@withRetry data.optString("prompt_id")
            } finally { c.disconnect() }
        }

    /** 轮询 GET /history/{prompt_id}。本身是循环，单次网络异常吞掉继续轮询即可。 */
    fun waitHistory(
        base: String, promptId: String, timeoutSec: Int,
        abort: AbortFlag, onTick: (Long) -> Unit
    ): JSONObject {
        val start = System.currentTimeMillis()
        val deadline = start + timeoutSec * 1000L
        while (true) {
            if (abort.aborted) throw ComfyException("已取消")
            if (System.currentTimeMillis() > deadline) throw ComfyException("生成超时（${timeoutSec} 秒）")
            var text = ""
            try {
                val c = open("${base}/history/${URLEncoder.encode(promptId, "UTF-8")}", HISTORY_TIMEOUT_MS, HISTORY_TIMEOUT_MS)
                c.requestMethod = "GET"
                try {
                    if (c.responseCode in 200..299) text = readAll(c)
                } finally { c.disconnect() }
            } catch (e: ComfyException) { throw e }
              catch (e: Exception) { /* 网络抖动继续轮询 */ }
            if (text.isNotBlank()) {
                try {
                    val h = JSONObject(text)
                    if (h.has(promptId)) {
                        val entry = h.getJSONObject(promptId)
                        val status = entry.optJSONObject("status")
                        val completed = status?.optBoolean("completed") ?: false
                        val statusStr = status?.optString("status_str") ?: ""
                        val outputs = entry.optJSONObject("outputs")
                        if (completed || statusStr == "error" || (outputs != null && outputs.length() > 0)) {
                            checkError(entry)
                            if (outputs != null && outputs.length() > 0) return entry
                        }
                    }
                } catch (e: ComfyException) { throw e }
                  catch (e: OomException) { throw e }
                  catch (e: Exception) { /* JSON 尚未写完，继续等 */ }
            }
            onTick((System.currentTimeMillis() - start) / 1000)
            Thread.sleep(800)
        }
    }

    private fun checkError(entry: JSONObject) {
        val status = entry.optJSONObject("status") ?: return
        val msgs = status.optJSONArray("messages") ?: return
        val buf = StringBuilder()
        for (i in 0 until msgs.length()) {
            val item = msgs.optJSONArray(i) ?: continue
            buf.append(item.toString()).append('\n')
            if (item.length() >= 2 && item.optString(0) == "execution_error") {
                val detail = item.optJSONObject(1) ?: JSONObject()
                val ex = detail.optString("exception_message")
                val tb = detail.optString("traceback")
                val all = "${ex} ${tb} ${buf}"
                if (isOom(all)) throw OomException(ex)
                throw ComfyException("节点执行失败: ${ex}")
            }
        }
        if (status.optString("status_str") == "error") {
            if (isOom(buf.toString())) throw OomException("显存不足")
            throw ComfyException("生成失败: ${buf.toString().take(1500)}")
        }
    }

    private fun isOom(s: String): Boolean {
        val l = s.lowercase()
        return l.contains("out of memory") || l.contains("cuda oom") || l.contains("allocation on device")
    }

    fun images(entry: JSONObject, outputNodeId: String = "32"): JSONObject? {
        val outs = entry.optJSONObject("outputs") ?: return null
        val node = outs.optJSONObject(outputNodeId) ?: return null
        val arr: JSONArray = node.optJSONArray("images") ?: return null
        if (arr.length() == 0) return null
        return arr.optJSONObject(0)
    }

    /** GET /view —— 返回 PNG 字节。 */
    fun fetchImage(base: String, info: JSONObject, timeoutSec: Int = FETCH_TIMEOUT_SEC): ByteArray =
        withRetry {
            val q = listOf(
                "filename" to info.optString("filename"),
                "subfolder" to info.optString("subfolder"),
                "type" to (if (info.optString("type").isBlank()) "output" else info.optString("type"))
            ).joinToString("&") { (k, v) -> "${k}=${URLEncoder.encode(v, "UTF-8")}" }
            val c = open("${base}/view?${q}", timeoutSec * 1000, timeoutSec * 1000)
            c.requestMethod = "GET"
            try {
                val code = c.responseCode
                if (code !in 200..299) throw ComfyException("取图失败 HTTP ${code} ${readError(c)}")
                return@withRetry c.inputStream.use { it.readBytes() }
            } finally { c.disconnect() }
        }

    /** POST /interrupt —— 立即中断当前任务。 */
    fun interrupt(base: String) {
        try {
            val c = open("${base}/interrupt", 5000, 5000)
            c.requestMethod = "POST"
            c.doOutput = true
            try { c.outputStream.use { it.write(ByteArray(0)) }; c.responseCode } finally { c.disconnect() }
        } catch (e: Exception) { /* 忽略 */ }
    }
}
