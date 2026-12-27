package com.example.posewear

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File

/** 素材库条目。locator 是绝对路径或 content:// document uri。
 *  description 是 _metadata.csv「姿态描述_中文」列（Qwen 引擎用）。
 *  descriptionEn 是「姿态描述_英文」列（H3 引擎的提示词直接用该列）。 */
data class LibItem(
    val id: String,
    val name: String,
    val keywords: String,
    val category: String,
    val group: String = "",
    val angle: String = "",
    val locator: String = "",
    val description: String = "",
    val descriptionEn: String = ""
)

private data class Collected(
    val csv: String?,
    val files: LinkedHashMap<String, String>,   // 相对库根路径(含子目录, / 分隔) → locator
    val dirs: Set<String> = emptySet(),         // 一级子目录名（服装库即「分类」）
    val error: String = ""
)

object Catalog {
    const val COSTUME = "costume"
    const val POSE = "pose"
    const val HAIR = "hair"
    /** 子目录递归上限：允许素材库放在较深的目录里（旧版 3 层会漏掉深层图片）。 */
    private const val MAX_SCAN_DEPTH = 8

    @Volatile var costumes: List<LibItem> = emptyList()
    @Volatile var poses: List<LibItem> = emptyList()
    @Volatile var hairs: List<LibItem> = emptyList()
    @Volatile var costumeError: String = ""
    @Volatile var poseError: String = ""
    @Volatile var hairError: String = ""
    /** 自动发现的服装分类：_metadata.csv「分类」列 ∪ 服装库一级子目录名。 */
    @Volatile var costumeCategories: List<String> = emptyList()

    fun list(kind: String): List<LibItem> = when (kind) {
        COSTUME -> costumes
        POSE -> poses
        else -> hairs
    }

    /**
     * 服装分类不再依赖「图片是否匹配成功」：新增系列只要写好 CSV 或建好目录，
     * 下拉里就会出现。姿态库仍按已加载条目推导（系统 / 分类 / 角度）。
     */
    fun categories(kind: String): List<String> = if (kind == COSTUME) {
        costumeCategories
    } else {
        list(kind).map { it.category }.filter { it.isNotBlank() }.distinct().sorted()
    }

    fun groups(kind: String): List<String> =
        list(kind).map { it.group }.filter { it.isNotBlank() }.distinct().sorted()

    fun angles(kind: String): List<String> =
        list(kind).map { it.angle }.filter { it.isNotBlank() }.distinct().sorted()

    fun find(kind: String, id: String): LibItem? =
        if (id.isBlank()) null else list(kind).firstOrNull { it.id == id }

    /** 扫描三个素材库（发型库可选：未配置目录时不报错）。可在设置页或启动时触发。 */
    fun scan(ctx: Context, cfg: Cfg): Triple<Int, Int, Int> {
        val c = collect(ctx, cfg.costumeDir)
        val p = collect(ctx, cfg.poseDir)
        val h = if (cfg.hairDir.isBlank()) Collected(null, LinkedHashMap()) else collect(ctx, cfg.hairDir)
        costumes = buildItems(COSTUME, c)
        poses = buildItems(POSE, p)
        hairs = buildItems(HAIR, h)
        costumeCategories = buildCostumeCategories(c)
        costumeError = c.error
        poseError = p.error
        hairError = h.error
        // 手机上仍可能是旧版 CSV（缺列）：明确提示用户重新拷贝
        if (poses.isNotEmpty() && poses.all { it.description.isBlank() }) {
            val hint = "姿态库 _metadata.csv 缺少「姿态描述_中文」列，请把电脑端更新后的 CSV 重新拷到手机；当前提示词会降级为「姿态名 + 角度视角」。"
            poseError = listOf(poseError, hint).filter { it.isNotBlank() }.joinToString("\n")
        }
        if (poses.isNotEmpty() && poses.all { it.descriptionEn.isBlank() }) {
            val hint = "姿态库 _metadata.csv 缺少「姿态描述_英文」列，选 H3 档位的提示词会降级为英文通用句；请把电脑端更新后的 CSV 重新拷到手机。"
            poseError = listOf(poseError, hint).filter { it.isNotBlank() }.joinToString("\n")
        }
        // 恢复选择：优先保留用户当前已选，其次才是上次保存的 id
        val keepC = Store.costume?.id ?: cfg.costumeId
        val keepP = Store.pose?.id ?: cfg.poseId
        val keepH = Store.hair?.id ?: cfg.hairId
        Store.costume = find(COSTUME, keepC)
        Store.pose = find(POSE, keepP)
        Store.hair = find(HAIR, keepH)
        // 从设置恢复的旧 id 不能覆盖当前生效的「全裸 / 保持原服装 / 保持原姿势」
        Store.normalizeModes()
        Store.bumpCatalog()
        Store.bumpSelection()
        return Triple(costumes.size, poses.size, hairs.size)
    }

    // ---------- 目录枚举 ----------

    private fun collect(ctx: Context, root: String): Collected {
        if (root.isBlank()) return Collected(null, LinkedHashMap(), error = "未设置目录，请到「7.设置」指定。")
        return try {
            if (root.startsWith("content://", true)) collectSaf(ctx, root) else collectFile(root)
        } catch (e: Exception) {
            Collected(null, LinkedHashMap(), error = "读取目录失败：${e.message}")
        }
    }

    private fun collectFile(root: String): Collected {
        val base = File(root)
        if (!base.isDirectory) return Collected(null, LinkedHashMap(), error = "目录不存在或不是文件夹：${root}")
        val files = LinkedHashMap<String, String>()
        walkFile(base, base, files, 0)
        // 一级子目录名即服装「分类」：新建系列目录后无需改代码即可出现
        val dirs = (base.listFiles() ?: emptyArray())
            .filter { it.isDirectory }
            .map { it.name }
            .toSet()
        val csv = File(base, "_metadata.csv").takeIf { it.isFile }?.readText(Charsets.UTF_8)
        var err = ""
        if (files.isEmpty()) err = "目录里没有找到图片：${root}"
        return Collected(csv, files, dirs, err)
    }

    private fun walkFile(base: File, dir: File, out: LinkedHashMap<String, String>, depth: Int) {
        if (depth > MAX_SCAN_DEPTH) return
        val list = dir.listFiles() ?: return
        for (f in list) {
            if (f.isDirectory) walkFile(base, f, out, depth + 1)
            else if (Images.isImage(f.name)) out.putIfAbsent(f.relativeTo(base).path.replace('\\', '/'), f.absolutePath)
        }
    }

    private fun collectSaf(ctx: Context, root: String): Collected {
        val tree = Uri.parse(root)
        val files = LinkedHashMap<String, String>()
        val dirs = LinkedHashSet<String>()
        var csvText: String? = null
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        walkSaf(ctx, tree, rootId, "", files, 0, { name, uri ->
            if (name.equals("_metadata.csv", true) && csvText == null) {
                csvText = try {
                    ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                } catch (e: Exception) { null }
            }
        }, { name -> dirs.add(name) })
        var err = ""
        if (files.isEmpty()) err = "所选目录里没有找到图片（如果是外置 SD 卡，请确认已授权）。"
        return Collected(csvText, files, dirs, err)
    }

    private fun walkSaf(
        ctx: Context, tree: Uri, docId: String, rel: String,
        out: LinkedHashMap<String, String>, depth: Int,
        onCsv: (String, Uri) -> Unit,
        onDir: (String) -> Unit = { _ -> }
    ) {
        if (depth > MAX_SCAN_DEPTH) return
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val proj = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val cursor = try {
            ctx.contentResolver.query(children, proj, null, null, null)
        } catch (e: Exception) { null } ?: return
        cursor.use { c ->
            val iId = c.getColumnIndex(proj[0])
            val iName = c.getColumnIndex(proj[1])
            val iMime = c.getColumnIndex(proj[2])
            while (c.moveToNext()) {
                val id = if (iId >= 0) c.getString(iId) ?: continue else continue
                val name = if (iName >= 0) c.getString(iName) ?: "" else ""
                val mime = if (iMime >= 0) c.getString(iMime) ?: "" else ""
                val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    if (depth == 0) onDir(name)
                    walkSaf(ctx, tree, id, if (rel.isEmpty()) name else "$rel/$name", out, depth + 1, onCsv, onDir)
                } else if (name.equals("_metadata.csv", true)) {
                    onCsv(name, uri)
                } else if (Images.isImage(name)) {
                    out.putIfAbsent(if (rel.isEmpty()) name else "$rel/$name", uri.toString())
                }
            }
        }
    }

    // ---------- CSV ----------

    private fun parseCsv(text: String): List<Map<String, String>> {
        val lines = text.trimStart('\uFEFF').split(Regex("\\r?\\n")).filter { it.isNotBlank() }
        if (lines.isEmpty()) return emptyList()
        val head = csvLine(lines[0])
        val out = ArrayList<Map<String, String>>()
        for (i in 1 until lines.size) {
            val cells = csvLine(lines[i])
            val m = LinkedHashMap<String, String>()
            head.forEachIndexed { idx, h -> m[h.trim()] = cells.getOrElse(idx) { "" }.trim() }
            out += m
        }
        return out
    }

    private fun csvLine(line: String): List<String> {
        val r = ArrayList<String>()
        val sb = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (quoted && i + 1 < line.length && line[i + 1] == '"') { sb.append('"'); i++ }
                    else quoted = !quoted
                }
                ch == ',' && !quoted -> { r += sb.toString(); sb.setLength(0) }
                else -> sb.append(ch)
            }
            i++
        }
        r += sb.toString()
        return r
    }

    /** 服装分类 = CSV「分类」列 ∪ 服装库一级子目录名；不再依赖图片是否匹配成功。 */
    private fun buildCostumeCategories(c: Collected): List<String> {
        val fromCsv = (c.csv?.let { parseCsv(it) } ?: emptyList())
            .mapNotNull { it["分类"]?.trim()?.takeIf { v -> v.isNotBlank() } }
        return (fromCsv + c.dirs).distinct().sorted()
    }

    
    /** CSV 的「原图」列在男女发型里会重名（都是 001.jpg），
     *  必须用「分类/文件名」相对路径定位，否则男士条目会指向女士图片。 */
    private fun Collected.findLocator(category: String, raw: String): String? {
        val fn = raw.replace('\\', '/').trimStart('/')
        if (fn.contains('/')) files[fn]?.let { return it }
        val cat = category.replace('\\', '/').trim('/')
        if (cat.isNotBlank()) files["$cat/$fn"]?.let { return it }
        files[fn]?.let { return it }
        return null
    }

private fun buildItems(kind: String, c: Collected): List<LibItem> {
        val rows = c.csv?.let { parseCsv(it) } ?: emptyList()
        val out = ArrayList<LibItem>()
        if (rows.isNotEmpty()) {
            for (m in rows) {
                val fn = m["原图"] ?: continue
                val loc = c.findLocator(m["分类"] ?: "", fn) ?: continue
                if (kind == COSTUME || kind == HAIR) {
                    out += LibItem(
                        id = m["id"] ?: fn,
                        name = m["id"] ?: fn,
                        keywords = m["关键词(提示词)"] ?: "",
                        category = m["分类"] ?: "",
                        locator = loc
                    )
                } else {
                    out += LibItem(
                        id = m["id"] ?: fn,
                        name = m["姿态名"] ?: (m["id"] ?: fn),
                        keywords = m["提示词"] ?: "",
                        category = m["分类"] ?: "",
                        group = m["系统"] ?: "",
                        angle = m["角度"] ?: "",
                        locator = loc,
                        description = m["姿态描述_中文"] ?: "",
                        descriptionEn = m["姿态描述_英文"] ?: ""
                    )
                }
            }
        }
        if (out.isEmpty() && c.files.isNotEmpty()) {
            // 没有 CSV 也能用：按文件名/父目录名生成条目
            for ((rel, loc) in c.files) {
                val fn = rel.substringAfterLast('/')
                val parent = if ('/' in rel) rel.substringBeforeLast('/') else ""
                out += LibItem(
                    id = rel.substringBeforeLast('.').replace('/', '_'),
                    name = fn.substringBeforeLast('.'),
                    keywords = "",
                    category = parent,
                    group = "",
                    angle = "",
                    locator = loc
                )
            }
        }
        return out.sortedBy { it.id }
    }
}
