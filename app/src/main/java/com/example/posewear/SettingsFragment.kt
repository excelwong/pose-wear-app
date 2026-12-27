package com.example.posewear

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「7.设置」TAB：只管远程 Tela 服务的 IP/端口与手机本地素材库目录（含发型库）。
 * 分辨率档位与采样参数在「5.模型与参数」TAB（ParamsFragment）。
 * 所有字段保存在本机 SharedPreferences，启动时自动装载；切走本页时自动保存。
 */
class SettingsFragment : Fragment(R.layout.fragment_settings) {

    private lateinit var etHost: EditText
    private lateinit var etPort: EditText
    private lateinit var etCostumeDir: EditText
    private lateinit var etPoseDir: EditText
    private lateinit var etHairDir: EditText
    private lateinit var tvConn: TextView
    private lateinit var tvCatalog: TextView
    private lateinit var tvBackground: TextView

    private val pickCostume = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> if (uri != null) onDirPicked(uri, Catalog.COSTUME) }

    private val pickPose = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> if (uri != null) onDirPicked(uri, Catalog.POSE) }

    private val pickHair = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> if (uri != null) onDirPicked(uri, Catalog.HAIR) }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        val fService = view.findViewById<LinearLayout>(R.id.form_service)
        val fDirs = view.findViewById<LinearLayout>(R.id.form_dirs)
        tvConn = view.findViewById(R.id.tv_conn)
        tvCatalog = view.findViewById(R.id.tv_catalog)

        // 显示当前已安装 APK 的版本，便于核对每次交付是否递增
        val pkgInfo = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        val code = androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(pkgInfo)
        view.findViewById<TextView>(R.id.tv_version).text =
            "应用版本 ${pkgInfo.versionName} · versionCode ${code}"

        val c = Store.cfg

        etHost = Form.edit(ctx, fService, "host", "IP 地址", c.host, "如 192.168.1.100 或 http://…")
        etPort = Form.edit(ctx, fService, "port", "端口", c.port.toString(), "1235", numeric = true)

        etCostumeDir = Form.edit(ctx, fDirs, "costumeDir", "服装库目录", c.costumeDir,
            "绝对路径或点下方按钮选目录", multiLine = true)
        etPoseDir = Form.edit(ctx, fDirs, "poseDir", "姿态库目录", c.poseDir,
            "绝对路径或点下方按钮选目录", multiLine = true)
        etHairDir = Form.edit(ctx, fDirs, "hairDir", "发型库目录（可选）", c.hairDir,
            "绝对路径或点下方按钮选目录（不配置 = 不使用发型库）", multiLine = true)

        view.findViewById<MaterialButton>(R.id.btn_save).setOnClickListener { save(true) }

        view.findViewById<MaterialButton>(R.id.btn_reset).setOnClickListener {
            // 只恢复本页字段，不动「模型与参数」页的配置
            val d = Settings.defaults()
            val n = Store.cfg.copy(host = d.host, port = d.port,
                costumeDir = d.costumeDir, poseDir = d.poseDir, hairDir = d.hairDir)
            Store.cfg = n
            Settings.save(ctx, n)
            fill(n)
            Store.bumpConfig()
            Store.setStatus("设置页已恢复默认。")
            toast("已恢复默认")
        }

        view.findViewById<MaterialButton>(R.id.btn_test).setOnClickListener {
            val cfg = collect()
            tvConn.text = "正在连接 ${cfg.baseUrl()} …"
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val s = TelaClient.health(cfg.baseUrl(), cfg.requestTimeout)
                    val free = s.optLong("vram_free_mb", 0L) / 1024.0
                    val name = s.optString("gpu", "GPU")
                    val ready = if (s.optBoolean("ready", false)) "就绪" else "权重加载中"
                    val text = "已连接 · ${name} · 可用显存 ${"%.1f".format(free)} GB · ${ready}"
                    withContext(Dispatchers.Main) { if (isAdded) tvConn.text = text }
                } catch (e: Exception) {
                    val msg = "连接失败：${e.message}"
                    withContext(Dispatchers.Main) { if (isAdded) tvConn.text = msg }
                }
            }
        }

        // 目录选择器默认打开上次选过的目录，可定位到本机任意目录
        view.findViewById<MaterialButton>(R.id.btn_pick_costume).setOnClickListener {
            pickCostume.launch(StoragePick.initialTreeDir(ctx))
        }
        view.findViewById<MaterialButton>(R.id.btn_pick_pose).setOnClickListener {
            pickPose.launch(StoragePick.initialTreeDir(ctx))
        }
        view.findViewById<MaterialButton>(R.id.btn_pick_hair).setOnClickListener {
            pickHair.launch(StoragePick.initialTreeDir(ctx))
        }
        view.findViewById<MaterialButton>(R.id.btn_scan).setOnClickListener {
            val cfg = collect()
            Store.cfg = cfg
            Store.syncToCfg()
            Settings.save(ctx, Store.cfg)
            tvCatalog.text = "正在扫描…"
            lifecycleScope.launch {
                val (n1, n2, n3) = withContext(Dispatchers.IO) { Catalog.scan(ctx, cfg) }
                updateCatalog(n1, n2, n3)
                Store.setStatus("素材库扫描完成：服装 ${n1} 件 / 姿态 ${n2} 张 / 发型 ${n3} 款")
            }
        }
        val btnPermission = view.findViewById<MaterialButton>(R.id.btn_permission)
        btnPermission.setOnClickListener { askAllFiles() }
        refreshPermissionButton(btnPermission)

        // 后台运行：加入电池优化白名单，锁屏后生图不被冻结
        tvBackground = view.findViewById(R.id.tv_background)
        view.findViewById<MaterialButton>(R.id.btn_background).setOnClickListener {
            BackgroundRun.requestIgnoreBatteryOptimizations(ctx)
        }
        refreshBackgroundStatus()

        updateCatalog(Catalog.costumes.size, Catalog.poses.size, Catalog.hairs.size)
    }

    private fun updateCatalog(n1: Int, n2: Int, n3: Int) {
        if (!isAdded) return
        val err = listOf(Catalog.costumeError, Catalog.poseError, Catalog.hairError)
            .filter { it.isNotBlank() }
        tvCatalog.text = if (err.isEmpty())
            "已装载：服装 ${n1} 件 / 姿态 ${n2} 张 / 发型 ${n3} 款"
        else "服装 ${n1} 件 / 姿态 ${n2} 张 / 发型 ${n3} 款\n${err.joinToString("；")}"
    }

    private fun onDirPicked(uri: Uri, kind: String) {
        val ctx = requireContext()
        try {
            ctx.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (e: Exception) { /* 某些 provider 不支持持久化 */ }
        val s = uri.toString()
        when (kind) {
            Catalog.COSTUME -> etCostumeDir.setText(s)
            Catalog.POSE -> etPoseDir.setText(s)
            else -> etHairDir.setText(s)
        }
        save(false)
        val label = StoragePick.rememberTreePick(ctx, uri)
        toast("目录已选择（已记住「${label}」，下次默认从这里打开），请点「重新扫描素材库」")
    }

    private fun askAllFiles() {
        if (StoragePick.hasAllFilesAccess()) {
            toast("已开启「所有文件访问权限」，可从本机任意目录选择照片和素材库目录。")
        } else {
            toast("开启后即可浏览本机所有目录（不只是相机 / Pictures）。")
            StoragePick.openAllFilesSettings(requireContext())
        }
    }

    private fun refreshPermissionButton(btn: MaterialButton) {
        btn.text = if (StoragePick.hasAllFilesAccess())
            "所有文件权限：已开启" else "开启所有文件访问权限"
    }

    private fun refreshBackgroundStatus() {
        if (!::tvBackground.isInitialized || !isAdded) return
        tvBackground.text = BackgroundRun.batteryHint(requireContext())
    }

    /** 从系统权限设置返回后刷新按钮状态。 */
    override fun onResume() {
        super.onResume()
        if (isAdded) {
            view?.findViewById<MaterialButton>(R.id.btn_permission)
                ?.let { refreshPermissionButton(it) }
            refreshBackgroundStatus()
        }
    }

    private fun fill(c: Cfg) {
        etHost.setText(c.host)
        etPort.setText(c.port.toString())
        etCostumeDir.setText(c.costumeDir)
        etPoseDir.setText(c.poseDir)
        etHairDir.setText(c.hairDir)
    }

    /** 只读取本页字段，其余配置从 Store.cfg 原样继承，避免覆盖另一页的修改。 */
    private fun collect(): Cfg {
        val c = Store.cfg.copy()
        c.host = etHost.text.toString().trim()
        c.port = strInt(etPort.text.toString(), 1235).coerceIn(1, 65535)
        c.costumeDir = etCostumeDir.text.toString().trim()
        c.poseDir = etPoseDir.text.toString().trim()
        c.hairDir = etHairDir.text.toString().trim()
        return c
    }

    private fun save(showToast: Boolean) {
        if (!::etHost.isInitialized || !isAdded) return
        Store.cfg = collect()
        Store.syncToCfg()
        Settings.save(requireContext().applicationContext, Store.cfg)
        Store.bumpConfig()
        if (showToast) {
            Store.setStatus("设置已保存到本机，下次打开自动装载。")
            toast("设置已保存")
        }
    }

    /** 常驻 Fragment hide/show：切走本页时自动保存。 */
    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!::etHost.isInitialized || !isAdded) return
        if (hidden) save(showToast = false)
        else fill(Store.cfg)
    }
}
