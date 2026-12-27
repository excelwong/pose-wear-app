package com.example.posewear

import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton

/**
 * 「5.模型与参数」TAB（Tela 版）。
 * 模型固定为 minimax_h3_image_pruned_int8_convrot，不再有基模 / text encoder / VAE 三件套下拉；
 * 这里只保留分辨率档位、步数、种子与两个超时。
 */
class ParamsFragment : Fragment(R.layout.fragment_params) {

    private lateinit var spTier: Spinner
    private lateinit var etSteps: EditText
    private lateinit var etSeed: EditText
    private lateinit var etGenTimeout: EditText
    private lateinit var etReqTimeout: EditText
    private lateinit var tvTierDetail: TextView

    private var suppressLinkage = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        val fTier = view.findViewById<LinearLayout>(R.id.form_tier)
        val fParams = view.findViewById<LinearLayout>(R.id.form_params)
        tvTierDetail = view.findViewById(R.id.tv_tier_detail)

        spTier = Form.spinner(ctx, fTier, "档位", Resolution.TIERS.keys.toList(), 0)
        etSteps = Form.edit(ctx, fParams, "steps", "采样步数", "", "1–60（H3 推荐 6）", numeric = true)
        etSeed = Form.edit(ctx, fParams, "seed", "种子(0=随机)", "", "0 = 随机", numeric = true)
        etGenTimeout = Form.edit(ctx, fParams, "gentimeout", "生成超时(秒)", "", "1200", numeric = true)
        etReqTimeout = Form.edit(ctx, fParams, "reqtimeout", "请求超时(秒)", "", "20", numeric = true)

        fill(Store.cfg)
        spTier.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (suppressLinkage) return
                refreshTierDetail()
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }

        view.findViewById<MaterialButton>(R.id.btn_save).setOnClickListener { save(showToast = true) }
        view.findViewById<MaterialButton>(R.id.btn_reset).setOnClickListener { resetParams() }
    }

    private fun fill(c: Cfg) {
        suppressLinkage = true
        spTier.setSelection(Resolution.tierIndex(c.megapixels))
        etSteps.setText(c.steps.toString())
        etSeed.setText(c.seed.toString())
        etGenTimeout.setText(c.generationTimeout.toString())
        etReqTimeout.setText(c.requestTimeout.toString())
        suppressLinkage = false
        refreshTierDetail()
    }

    private fun refreshTierDetail() {
        if (!::tvTierDetail.isInitialized) return
        val mp = Resolution.tierValue(spTier.selectedItem?.toString() ?: "")
            ?: Store.cfg.megapixels
        tvTierDetail.text = "当前：${Resolution.tierDetail(Store.ratio, mp)} · ${Resolution.engineHint(mp)}"
    }

    private fun collect(): Cfg {
        val c = Store.cfg.copy()
        c.megapixels = Resolution.tierValue(spTier.selectedItem?.toString() ?: "") ?: c.megapixels
        c.steps = strInt(etSteps.text.toString(), c.steps).coerceIn(1, 60)
        c.seed = strLong(etSeed.text.toString(), c.seed).coerceIn(0L, 2147483647L)
        c.generationTimeout = strInt(etGenTimeout.text.toString(), c.generationTimeout)
            .coerceIn(60, 7200)
        c.requestTimeout = strInt(etReqTimeout.text.toString(), c.requestTimeout)
            .coerceIn(5, 300)
        return c
    }

    private fun save(showToast: Boolean) {
        if (!::spTier.isInitialized || !isAdded) return
        Store.cfg = collect()
        Store.syncToCfg()
        Settings.save(requireContext().applicationContext, Store.cfg)
        Store.bumpConfig()
        if (showToast) {
            toast("模型与参数已保存")
            Store.setStatus("模型与参数已保存到本机，下次打开自动装载。")
        }
    }

    /** 只恢复本页字段；Tela 地址、端口、素材库目录保持不动。 */
    private fun resetParams() {
        val d = Settings.defaults()
        val c = Store.cfg.copy(
            megapixels = d.megapixels, steps = d.steps,
            seed = d.seed,
            generationTimeout = d.generationTimeout, requestTimeout = d.requestTimeout
        )
        Store.cfg = c
        Store.syncToCfg()
        Settings.save(requireContext().applicationContext, c)
        fill(c)
        Store.bumpConfig()
        toast("模型与参数已恢复默认")
        Store.setStatus("模型与参数已恢复默认。")
    }

    /** 常驻 Fragment hide/show：切走自动保存，切回来同步全局配置。 */
    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!::spTier.isInitialized || !isAdded) return
        if (hidden) save(showToast = false) else fill(Store.cfg)
    }
}
