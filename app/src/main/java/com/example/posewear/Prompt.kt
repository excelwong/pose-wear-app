package com.example.posewear

/**
 * 生成页共用文案。原来的 Qwen-Image 2.1 提示词构造已随 ComfyUI 工作流一并移除，
 * 现在所有出图都走 MiniMax-H3-Image（英文整段描述，见 H3Prompt）。
 */
object Prompt {
    /** 姿态库里「上半身单人」系列的系列名，用于半身构图提示词。 */
    const val UPPER_BODY_SYSTEM = "上半身单人"

    const val PLACEHOLDER =
        "# 请先在「② 服装库」「③ 姿态库」或「④ 发型库」中至少选择一项。\n" +
        "# 提示词为 MiniMax-H3-Image 的英文整图描述，切换素材会自动重建。\n" +
        "# 姿态参考图用 _metadata.csv 的「姿态描述_英文」列。"
}
