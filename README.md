# 衣姿工坊 · 安卓版（PoseWear App）

把桌面版 `C:\Users\excel\WorkBuddy\Claw\PoseWearStudio` 移植到 Android 的原生 App。
手机只负责选图、拼提示词、调 API、保存结果；**模型与推理仍然跑在电脑的 ComfyUI 上**。

工程骨架参考同目录下的 `novel-studio-app`：原生 Kotlin、单 `Activity` + `TabLayout` + 常驻 `Fragment`（hide/show 不销毁视图）、`object Store` 全局状态 + `StateFlow`、原生 `HttpURLConnection`。
本项目在它基础上补齐了参考项目没有的两块能力：**图片/本地目录浏览** 和 **真正的折叠屏宽屏双栏布局**。

---

## 一、与桌面版的功能对照

| 桌面版（PyQt6） | 安卓版 |
| --- | --- |
| 左侧 3 个 tab：人物照片 / 服装 / 姿态 | 3 个 tab：1.人物照片 / 2.服装库 / 3.姿态库 |
| tab 后固定「背景」下拉（三选一，默认保持原图背景，选择持久化） | 4.生成 页顶部固定条的下拉框 |
| 右侧 tab「生成」 | 4.生成：比例、提示词、结果、开始/中断、查看大图、另存为 |
| 右侧 tab「分辨率与参数」 | **5.模型与参数** TAB（独立页，见下节） |
| 生成参数里的 3 个模型下拉 | 5.模型与参数 页的 基模 / Text Encoder / VAE 下拉，清单与桌面逐字一致 |
| `config.json`（项目内） | **6.设置**（服务地址与素材库目录）+ **5.模型与参数**（其余），都存本机 `SharedPreferences`，启动自动装载 |
| `服装库/`、`姿态库/` 项目内目录 | 手机本地存储目录（手填绝对路径或系统目录选择器），图片不打包进 APK |
| `output/` + `os.startfile` + `另存为` | 应用专属 `Pictures/PoseWear/` + `ACTION_VIEW` 大图 + SAF「另存为」 |
| `comfy_url = http://127.0.0.1:8188` | 6.设置 页填电脑的局域网 IP + 端口 |

**输出文件命名**（两端一致）：`输入图片主文件名_日期时间.png`，日期时间为 12 位 `yyyyMMddHHmm`。
例：输入 `ABC.PNG`、当前时间 2026-12-01 18:04 → `ABC_202612011804.png`。选图时记下原始文件名并随设置持久化，重启后仍按原名命名；无原始名时回退为 `person_`。文件统一保存为 PNG。

### 6 个 TAB（窄屏）

1. **人物照片** —— 从手机相册/文件选择正面照片，统一转存为应用私有目录下的 PNG，下次启动仍在；图片下方显示原图分辨率与最接近的画幅比例；带成年人肖像免责声明。
2. **服装库** —— 网格浏览手机本地服装图，分类下拉 + 搜索 + 分页（每页 60）；顶部两个**等宽对齐**的互斥按钮「保持原服装」（即不换装）「全裸 · 无服装」。**服装分类自动发现**：取 `_metadata.csv` 的「分类」列与服装库一级子目录名的并集，新增系列只要建好目录 / 写好 CSV 就会出现在下拉框，无需改代码；即使图片还没拷齐也能先看到分类。
3. **姿态库** —— 同上，系统 / 分类 / 角度**三级级联筛选** + 搜索；选项「保持原姿势」（即不换姿势）。选择「系统」后「分类」只列出该系统下的分类、「角度」只列出该系统下可用的角度；失效的旧选择自动回到「全部…」。
4. **生成** —— 9 种输出比例、**随素材自动重建**且可临时手改的提示词、背景下拉（保持原图背景 / 纯白背景 / 透明背景，选择自动保存）、结果预览、固定底栏「开始生成 / 中断当前任务」，以及查看大图、另存为。比例下方备注只显示最终宽高（如 `1280:1920`），与桌面版一致。
5. **模型与参数** —— 见下节，本次新增。
6. **设置** —— 见下节，本次瘦身为只管服务地址与素材库目录。

### 「5.模型与参数」TAB（不常改的配置）

| 分组 | 内容 |
| --- | --- |
| 生成分辨率 | **7 档**下拉：`极限：9.4MP(4K)` / `超清：7.2MP` / `高清：5.3MP` / `标准：2.4MP` / `快速：1.5MP` / `低显存：1MP` / `低显存：0.6MP`；下方显示当前比例对应尺寸 |
| 生成参数 | 采样步数、CFG、种子(0=随机)、参考图边长、生成超时、请求超时 |
| 模型 | 基模（3 项）、Text Encoder（3 项）、VAE（1 项，唯一值）三个下拉；清单外的自定义名字会作为额外项保留 |
| 联动说明 | 页面内直接列出三组推荐组合 |
| 操作 | 「保存模型与参数（下次启动自动装载）」「恢复本页默认（不影响 ComfyUI 地址与素材库目录）」 |

**模型清单**（`Models.kt`，与桌面版 `config.py` 的 `UNET_MODELS / CLIP_MODELS / VAE_MODELS` 逐字一致；下拉显示纯文件名，传给 ComfyUI 时 text encoder 自动带 `qwen_image_2.1\` 子目录前缀）：

| 类别 | 可选值 |
| --- | --- |
| 基模 | `qwen-image-2.1-UC-int8_convrot.safetensors`、`qwen-image-2.1-UC-Q4_K_M.gguf`、`qwen-image-2.1-turbo-Q4_K_M.gguf` |
| Text Encoder | `qwen3-vl-8b-heretic-1.3.0-int8convrot.safetensors`、`qwen3vl_8b_int8_convrot.safetensors`、`qwen3vl_8b_w4a8.safetensors` |
| VAE | `qwen_image_2.1_vae_bf16.safetensors`（唯一值） |

**切换基模自动套用推荐组合**（`Models.DEFAULTS`，与桌面版 `UNET_DEFAULTS` 逐字一致）：

| 基模 | 生成分辨率 | Text Encoder 默认 | 步数 |
| --- | --- | --- | --- |
| `qwen-image-2.1-UC-int8_convrot.safetensors` | `标准：2.4MP` | heretic int8convrot | 25 |
| `qwen-image-2.1-UC-Q4_K_M.gguf` | `低显存：1MP` | `qwen3vl_8b_int8_convrot` | 25 |
| `qwen-image-2.1-turbo-Q4_K_M.gguf` | `低显存：0.6MP` | `qwen3vl_8b_w4a8` | 8 |

> 只在**用户切换基模那一刻**套用一次，之后手工改的 encoder / 步数 / 档位不会被覆盖；清单外的自定义基模不联动。
> 这一点与桌面版略有差异：桌面版在启动时也会按当前基模套用一次（会覆盖 `config.json` 的 `megapixels`）；
> 安卓版为保证「保存本机、下次自动装载」的承诺，启动时不覆盖已保存的值。

`*.gguf` 基模会自动把工作流节点 `1` 从 `UNETLoader`（带 `weight_dtype`）换成插件节点 **`UnetLoaderGGUF`**（只收 `unet_name`），其余 11 个节点完全一致；此时电脑端必须安装 [ComfyUI-GGUF](https://github.com/city96/ComfyUI-GGUF)。

### 「6.设置」TAB

| 分组 | 内容 |
| --- | --- |
| 远程 ComfyUI 服务 | IP 地址 / 端口（也可直接填完整 `http://` URL）、「测试连接」（`GET /system_stats`，显示显卡与可用显存） |
| 手机本地素材库目录 | 服装库目录、姿态库目录（**手填绝对路径** 或点「选…目录」用系统 `ACTION_OPEN_DOCUMENT_TREE` 从上次打开的目录选择）、「重新扫描素材库」、「开启所有文件访问权限」 |
| 操作 | 「保存设置（下次启动自动装载）」「恢复本页默认（不影响模型与参数）」 |

**自动装载与同步**：`App.onCreate()` 调用 `Settings.load()` 从 `SharedPreferences` 读出全部字段填进 `Store.cfg`；`MainActivity.autoLoad()` 自动扫描已配置的素材库目录，恢复人物照片、选中的服装/姿态、比例、保持背景状态与上一次的生成结果。服装/姿态的筛选下拉与搜索词、姿态页「白虎」（`halfBody`）也一并持久化，重启后原样恢复。

- **选中的素材自动定位（1.0.28 起）**：冷启动扫描完成后，服装库 / 姿态库列表会自动翻到上次选中图片所在的页并把该项滚到可见位置（高亮边框不变），不用再手动翻页找。目录重扫后同样会重新定位一次。
- **换人物照片不重建提示词（1.0.28 起）**：只更换输入照片、服装/姿态/背景等其它选择未变时，保留当前提示词（含手工修改），不再无条件重建。提示词内容只由素材选择与背景决定，与具体人物图无关；换素材、切引擎、改背景仍会正常重建。
两个配置页在**切走时自动保存**、切回来时从 `Store.cfg` 重新填充；每次保存 / 恢复默认 / 基模联动都会 `Store.bumpConfig()`，生成页订阅 `configVersion` 后立即刷新分辨率备注。两页的「恢复默认」都只恢复本页字段，互不干扰。

---

## 二、折叠屏 / 宽屏适配

参考项目只做了 `values-w900dp` / `values-w1240dp` 的尺寸微调，本项目做了实质的布局重构：

- **`layout/activity_main.xml`（折叠态 / 手机）**：顶部 `TabLayout`（可滚动）+ 单内容容器 + 底部状态栏，6 个 tab。
- **`layout-sw600dp/activity_main.xml`（展开态 / 平板）**：**左右双栏，两组 tab 完全同构**。左栏 3 个 tab（1.人物 / 2.服装 / 3.姿态），右栏 3 个 tab（4.生成 / 5.参数 / 6.设置）；**默认都选中第 0 个标签**，其余标签为未选中状态。右栏默认显示「4.生成」页（比例、提示词、结果、开始/中断），点「5.参数」「6.设置」切换右栏内容。`right_tab_layout` 设 `saveEnabled="false"`，配置变更后回到第 0 个标签的默认态，与重建后的 Fragment 一致。窄屏仍是单栏 6 个 tab。
- **紧凑标签（1.0.24 起）**：两边 tab 文案统一缩短为 `1.人物 … 6.设置`（`values/strings.xml`），并加 `tabMinWidth=0dp`、`tabPaddingStart/End=4dp`、`tabTextAppearance=@style/TabTextCompact`（12sp）、`tabIndicatorHeight=2dp`，一排即可放下、无需横向滚动。页面内的说明文字仍用完整名称（如「1.人物照片」「5.模型与参数」）。
- 断点资源：`values-sw600dp`（双栏 + 4 列网格）、`values-sw840dp`（5 列 + 加大间距/字号）、`values-sw1240dp`（6 列，针对 vivo X Fold3 Pro 一类 2480px 展开屏）。
- 网格列数 `R.integer.grid_columns`、比例按钮的 `GridLayout.columnCount`、各处 padding/字号都随断点变化。
- `AndroidManifest` 的 `configChanges="...|screenSize|smallestScreenSize|screenLayout|density"` + Fragment 常驻，**折叠/展开不重启 Activity、不中断生成、不丢输入内容**；edge-to-edge insets 手动处理系统栏与软键盘。

---

## 三、准备材料

### 1. 手机端素材库（服装库、姿态库存在手机本地存储）

把桌面版项目里的两个文件夹整个拷到手机，例如：

```
/storage/emulated/0/PoseWear/服装库/     ← 含 _metadata.csv 与 春装/ 夏装/ … 子目录
/storage/emulated/0/PoseWear/姿态库/     ← 含 _metadata.csv 与 全身单人-标准系/ 等子目录
```

- 推荐在「6.设置」点「选服装库目录 / 选姿态库目录」用系统目录选择器授权（会申请持久化 URI 权限，重启后仍有效）。
- 也可以给 App 开「所有文件访问」后直接填绝对路径。
- **人物照片改用内置文件浏览器**（唯一入口，`FileBrowserActivity`）：直接用 `java.io.File` 列出本机所有目录与图片，支持「↑ 上级」「内部存储根」导航与目录记忆；不依赖系统 DocumentsUI，各 ROM 行为一致。Android 11 及以上需开启「所有文件访问权限」才能列出全部目录（首次启动会引导，也可在「6.设置」补开）；未开启时浏览器会给出提示。
- **图片预览（1.0.19 起）**：列表项左侧显示 52dp 缩略图，用 `Images.fileThumb()` 直接 `decodeFile` 采样（不把整图读进 `byte[]`）、复用磁盘缓存、协程异步加载并随 ViewHolder 回收取消任务；点图片弹出大图预览对话框（`BitmapFactory.decodeFile` 按 1600 最长边采样，避免整图进内存），显示文件名、像素尺寸、体积，点「使用这张照片」才返回绝对路径。目录项仍显示「目录」文字块，点击直接进入。
- **原图分辨率与画幅比例（1.0.20 起）**：选图后图片下方显示原图 `宽 × 高`、MP、宽高比，以及 9 种输出画幅比例中最接近的一个（附偏差 %）与比例建议。算法在 `Resolution.nearestRatio()`，与桌面版 `resolution.nearest_ratio()` 一致：距离取 `|ln(原图宽高比 / 候选比例)|`，横竖幅互为倒数时判定对称。原图尺寸存进 `SharedPreferences`（`personW` / `personH`），重启后仍显示；1.0.19 及更早版本的记录会从已转存 PNG 自动补读一次。
- 1.0.19 起人物页**已移除「系统文件选择器」按钮**及整条 SAF 选图链路（`imageIntent` / `rememberFilePick` / `MediaStore` 反查等死代码一并清理）；只在 `StoragePick` 保留旧 SAF 记录的迁移读取，保证 1.0.17 及更早版本存的目录不丢。「6.设置」里的「选服装库 / 姿态库目录」仍用 `ACTION_OPEN_DOCUMENT_TREE`，与人物页无关。
- **记住上次打开的目录（1.0.18 起）**：记忆改由 App 自己掌控，写入 `SharedPreferences` 的 `last_browse_dir`（**绝对路径**）。进入浏览器时先读它；浏览到哪个目录就立即写入哪个目录（即使中途取消也生效），选中图片后再确认一次记下图片所在目录；下次打开直接落在该目录。目录被删或不可读时自动回退内部存储根，并兼容 1.0.17 及更早版本只写了 SAF document URI 的旧记录。
- **文件列表排序**：浏览器顶部「排序」下拉提供 6 种规则——按文件名顺序 / 逆序、按大小顺序 / 逆序、按时间顺序 / 逆序（对应 `sortMode` 0..5），**默认「按时间逆序」**（最新在前）。文件夹恒定置顶，图片按所选规则排；切换时只对已扫描列表重排、不重新读磁盘，选择会写入 `SharedPreferences` 的 `file_browser_sort`，下次打开沿用。
- 1.0.18 之前只靠 `ACTION_OPEN_DOCUMENT` 的 `EXTRA_INITIAL_URI` 记忆：多数国产 ROM 会直接忽略这个 extra，而且从「图片」聚合视图选到的 `media provider` uri（docId 形如 `image:12345`）推不出真实目录，写入的是无效 URI —— 这正是当时「选完图没有记住位置」的根因。
- 人物页常驻显示「下次默认打开：…」，选中成功后状态栏提示目录名；另提供「清除目录记忆 · 回到内部存储根」按钮。
- `_metadata.csv` 可选但**强烈建议保留**：有它才能读出服装关键词、姿态名与角度（会写进提示词）；没有 CSV 时 App 会退化为按文件名/父目录名浏览。
- 支持 PNG / JPG / WEBP / BMP，递归扫描 8 层子目录。建议把目录指到具体的「服装库 / 姿态库」文件夹，不要把整个内部存储设为素材库目录，否则扫描会很慢。

### 2. 电脑端 ComfyUI

```
ComfyUI ≥ v0.37.0（本机 0.42.5）
启动参数： main.py --listen 0.0.0.0 --port 8188
```

手机与电脑必须在同一局域网。**默认 safetensors 基模不需要任何第三方插件**；选 `*.gguf` 基模时需要 [ComfyUI-GGUF](https://github.com/city96/ComfyUI-GGUF)。不需要导入工作流文件——12 个节点由 `Workflow.kt` 每次动态生成（API 格式）。

必需模型（放在电脑 ComfyUI 的 `models/` 下，与桌面版 `config.py` / `config.json` 一致；按所选基模与 encoder 组合备齐即可）：

| 用途 | 文件 | 目录 |
| --- | --- | --- |
| 扩散模型 · 默认 | `qwen-image-2.1-UC-int8_convrot.safetensors` | `models/diffusion_models/` |
| 扩散模型 · GGUF | `qwen-image-2.1-UC-Q4_K_M.gguf`、`qwen-image-2.1-turbo-Q4_K_M.gguf` | `models/diffusion_models/`（需 GGUF 插件） |
| 文本编码器（3 选 1） | `qwen3-vl-8b-heretic-1.3.0-int8convrot.safetensors`、`qwen3vl_8b_int8_convrot.safetensors`、`qwen3vl_8b_w4a8.safetensors` | `models/text_encoders/qwen_image_2.1/` |
| VAE（**必须 2.1 版**） | `qwen_image_2.1_vae_bf16.safetensors` | `models/vae/` |

官方版本见 `https://huggingface.co/Comfy-Org/Qwen-Image-2.1`（镜像 `hf-mirror.com`）。换成官方模型或自定义权重时，在「5.模型与参数」里选即可；清单外的文件名仍可从旧设置里保留，但需在电脑端确实存在。

> 注意：部分社区的 Turbo GGUF 文件头部缺 `general.architecture` 元数据，会让 `UnetLoaderGGUF` 报
> `Unknown model architecture!`。桌面版项目里提供了 `fix_gguf_metadata.py` 做头部修复，详见桌面版 README 第 8.1 节。

### 3. 工作流（与桌面版 `workflow.py.build()` 逐字一致）

```
UNETLoader / UnetLoaderGGUF(1) → QwenImage21Cache(2) ───┐
CLIPLoader(3) ────────────────┐                        │
VAELoader(4) ─────────┬───────┤                        │
LoadImage(10/11/12) ──┤       │                        │
                       ▼       ▼                        ▼
              TextEncodeQwenImage21(20)      KSampler(30) ← EmptyLatentImage(21)
                       │  positive/negative        │
                       └───────────────────────────┘
                                                  ▼
                                    VAEDecode(31) → SaveImage(32)
```

- 参考图顺序固定 **人物 → 服装（可选）→ 姿态（可选）**，只上传实际存在的图。
- `images.image_N` 与提示词里的 `<imageN>` 一一对应；`Prompt.validatePrompt()` 会在提交前拦截越界引用。
- 分辨率公式 `w = a×32×u, h = b×32×u`（严格比例、32 倍数），9 种比例 × **7 档**像素；`低显存：1MP` / `低显存：0.6MP` 在 2:3 下分别是 `832:1248` / `640:960`，面向 6 GB 显存的电脑。
- 显存不足时按 `tierSteps()` 自动降档重试；「中断」会同时置取消标志并 `POST /interrupt`。
- 客户端一律 `Proxy.NO_PROXY` 直连（等价于桌面版 `requests.Session(trust_env=False)`），避免系统代理拦截局域网 HTTP。
- **网络健壮性（Tailscale 场景）**：上传 / 取图超时 120 秒、提交 60 秒（对齐桌面版，取「请求超时」设置与基线的较大值）；上传 / 提交 / 取图各带 3 次指数退避重试；`SocketTimeoutException` / `Software caused connection abort` 等转成中文引导提示。设置页「测试连接」仍用「请求超时」的小请求超时。
- **后台持续生图**：生成任务跑在 `App.appScope`（应用级作用域），折叠屏 / 切 tab / 锁屏导致 Fragment 视图销毁时不再中止；`GenerateService` 前台服务（`dataSync` 类型）+ `PARTIAL_WAKE_LOCK` 保证 CPU 与网络不被 Doze 冻结；状态通过 `Store` 的 StateFlow 在视图重建后自动恢复。首次与「6.设置」页可申请加入电池优化白名单 + 通知权限（Android 13+），否则部分 ROM 仍会限制后台。中断只由用户点「中断」按钮触发。

---

## 四、构建

与 `novel-studio-app` 一样是标准 Gradle 工程（Groovy DSL），无 gradlew。需要 **JDK 17 + Gradle 8.9 + Android SDK（platform 35 / build-tools 34）**。

**已构建好的安装包**（版本号见下方「八、版本记录」）：

| 变体 | 路径 | 签名 |
|---|---|---|
| debug | `app/build/outputs/apk/debug/app-debug.apk` | Android 默认 debug 证书，v2 签名，可直接安装 |
| release | 项目根目录 `PoseWearApp-release.apk`（副本）<br>`app/build/outputs/apk/release/app-release.apk` | 自建 `release.keystore`，v2 签名，可直接安装；体积比 debug 小约 1 MB |

两个变体**签名证书不同，不能互相覆盖安装**。从 debug 换到 release 必须先卸载旧包
（`adb uninstall com.example.posewear`）；卸载会清掉应用内设置，请先记下 ComfyUI 地址等配置。

```bash
# 安装 release（手机需开启 USB 调试）
adb uninstall com.example.posewear   # 仅在已装 debug 版时需要
adb install -r PoseWearApp-release.apk
```

### 重新构建（本机已备好便携工具链）

```bash
cd C:/Users/excel/WorkBuddy/Claw/pose-wear-app

# 每次重新打包前先递增版本号（versionCode +1 / 修订号 +1）
python bump_version.py

export JAVA_HOME='C:\AI\android-toolchain\jdk\jdk-17'
export PATH="/c/AI/android-toolchain/jdk/jdk-17/bin:$PATH"
# 若 Gradle 需要走本机代理才能下载 Maven 依赖：
export GRADLE_OPTS="-Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=5065 -Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=5065"
"/c/AI/android-toolchain/gradle-8.9/bin/gradle.bat" assembleDebug assembleRelease --no-daemon
```

工具链位置：`C:\AI\android-toolchain\`（`jdk/jdk-17`、`gradle-8.9`、`sdk`）。本机原来的 `nas-browser/toolchain` 已不存在，这套是本项目首次构建时下载的便携版，不污染系统环境。

也可以直接用 **Android Studio** 打开本目录（它自带 JDK 与 SDK），`Build → Generate APK` 即可；`local.properties` 会自动重建。

构建验证结果：`BUILD SUCCESSFUL`；APK 内含 `res/layout-sw600dp-v13/activity_main.xml`（宽屏双栏）、`sw600dp / sw840dp / sw1240dp` 尺寸断点、`night` 夜间配色，`apksigner verify` 通过（v2 签名）。
release 包额外确认：`aapt dump badging` 显示 versionCode / versionName 与 `version.properties` 一致，
且不带 `application-debuggable`（不可调试）、资源经 `optimizeReleaseResources` 压缩。

### release 签名配置

`assembleRelease` 原先只产出 `app-release-unsigned.apk`（**装不上**）。现在
`app/build.gradle` 会从项目根目录的 **`release-signing.properties`** 读取签名配置：

```
storeFile=release.keystore
storePassword=<口令>
keyAlias=posewear
keyPassword=<口令>
```

- `release.keystore` 与 `release-signing.properties` 都已在 `.gitignore` 里，**不会入库**；
  本机密钥用 `keytool -genkeypair ... -storetype PKCS12 -alias posewear -keyalg RSA
  -keysize 2048 -validity 10000` 生成，证书 DN 为 `CN=PoseWear Studio`，口令见本地 properties 文件。
- 换机器构建时若这两个文件不存在，`assembleRelease` 会退化为未签名包（旧行为），不会报错。
- **务必备份 `release.keystore`**：以后所有 release 包都要用同一把密钥签名，否则同样无法覆盖升级。
- 校验命令：`apksigner.bat verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk`
  （应显示 `Verifies`、`v2 scheme: true`）。

### 源码结构

```
app/src/main/java/com/example/posewear/
  App.kt             启动自动装载设置
  MainActivity.kt    单 Activity + 常驻 Fragment + 双栏容器（窄屏 6 tab / 宽屏左 3 tab + 右 3 tab，两组均默认选中第 0 个），按当前布局统一重建 Fragment
  Store.kt           全局状态与 StateFlow（含 configVersion）
  Settings.kt        Cfg 数据类 + SharedPreferences 读写
  Models.kt          ★ 模型清单（3/3/1）+ 三组推荐联动 + GGUF 判定，与桌面 config.py 逐字一致
  Resolution.kt      9 比例 / 7 档位 / 分辨率公式 / w:h 备注 / 原图最接近比例
  Util.kt            表单构造器、toast、dp、AbortFlag
  Catalog.kt         本地目录 / SAF 目录树扫描 + _metadata.csv 解析
  Images.kt          路径/content-uri 统一解码、缩略图磁盘缓存、PNG 上传字节
  StoragePick.kt     ★ 目录记忆（绝对路径 / 素材库 tree URI）与「所有文件访问权限」引导
  FileBrowserActivity.kt ★ 内置文件浏览器：记住目录 + 缩略图 + 大图预览 + 6 种列表排序
  ThumbAdapter.kt    RecyclerView 图片网格（协程异步加载）
  Prompt.kt          ★ 提示词常量、三种背景文案（bgSceneTail / plainPrompt）、引用校验
  Workflow.kt        ComfyUI API 格式 12 节点工作流（按 .gguf 切 loader）
  ComfyClient.kt     7 个 HTTP 接口 + multipart + 轮询 + 中断
  Generator.kt       上传 → 排队 → 轮询 → 取图 → 落盘 → OOM 降档
  PersonFragment.kt / LibraryFragment.kt / GenerateFragment.kt
  ParamsFragment.kt  ★「5.模型与参数」页：三个下拉 + 7 档位 + 联动 + 自动保存
  SettingsFragment.kt「6.设置」页：服务地址与素材库目录

app/src/main/res/layout/
  fragment_params.xml ★ 新页面；fragment_settings.xml 已瘦身；activity_main.xml / layout-sw600dp/…
  fragment_generate.xml ★ 顶部固定条改为「背景」Spinner（sp_bg_mode）
  item_spinner.xml   背景下拉的选中项 / 下拉项 TextView

项目根目录/
  version.properties   APK 版本唯一来源（app/build.gradle 读取）
  bump_version.py      每次打包前递增版本号
```

---

## 五、使用流程

1. 首次启动确认「仅成年人本人/已授权肖像」提示。
2. 进「6.设置」：填电脑局域网 IP 与端口（默认 `192.168.1.100:8188`），点「测试连接」应显示显卡与显存；指定手机上的服装库、姿态库目录，点「重新扫描素材库」看到数量，点「保存设置」。
3. 进「5.模型与参数」：按电脑显存与已下载的模型选基模（切基模会自动带出 text encoder、步数、分辨率档位），按需微调，点保存或直接切走本页。
4. 「1.人物照片」选一张正面照。
5. 「2.服装库」「3.姿态库」至少选一项（或点保持原服装 / 保持原姿势 / 全裸）；姿态页可按「系统 → 分类 → 角度」逐级收窄筛选。「4.生成」里提示词会随每次选择自动重建，也可临时手改。服装页的「全裸 / 保持原服装」与姿态页的「保持原姿势」各自独立，这三个选项也会随设置保存到本机。
6. 选输出比例，按需在顶部「背景」下拉选择三种背景之一（选择自动保存，下次启动沿用），点「开始生成」。进度文字显示在页面顶部与全局状态栏，结果保存在手机 `Pictures/PoseWear/`，可「查看大图」或「另存为」到任意目录。

### 「背景」下拉

| 选项 | 说明 |
| --- | --- |
| 保持原图背景 | **默认**。提示词写明完整保留原图背景与光线，输出不透明 PNG |
| 纯白背景 | 提示词改为纯净均匀的纯白摄影棚背景，负面词抑制背景杂物与阴影，输出白底不透明 PNG |
| 透明背景 | 提示词把背景压成纯净平涂色，生成图经 `BiRefNetRMBG` 抠成 **RGBA 透明 PNG**（需 ComfyUI 服务端装有 RMBG 权重） |

- 三种背景对所有生成模式都生效，与素材选项不再互斥；选择存进 `SharedPreferences` 的
  `bgMode`（`Settings.kt` 的 `BgMode` / `Store.kt`），启动时由 `App.kt` 恢复。
  旧版本的 `keepBackground` 布尔值不再使用，缺省一律回落为默认「保持原图背景」。
- 两个「保持原样」同时勾选时只表示「什么都不换」（1 张参考图，`Store.plainMode()`），
  背景仍由下拉决定；想要透明 PNG 就把下拉选成「透明背景」。

---

## 六、注意事项

- **合规**：仅可用于成年人本人或已获明确授权的照片，禁止上传未成年人照片；首次启动有强制确认。生成结果只保存在手机本地。
- 照片只上传到你自己在设置页填写的 ComfyUI 地址，`AndroidManifest` 开启 `usesCleartextTraffic` 以支持局域网 http 明文。
- 电脑端防火墙需放行 8188 端口；若手机连的是访客网络/AP 隔离，无法访问电脑。
- 高分辨率档位（9.4 MP）在 24GB 显存的电脑上约需 3 分钟，默认 `标准：2.4MP`；生成超时默认 1200 秒。
- **低显存组合**：6 GB 显存的电脑建议 `qwen-image-2.1-turbo-Q4_K_M.gguf` + `qwen3vl_8b_w4a8` + `低显存：0.6MP` + 8 步；更看重画质可选 `qwen-image-2.1-UC-Q4_K_M.gguf` + `qwen3vl_8b_int8_convrot` + `低显存：1MP` + 25 步。
- **半身构图**：姿态库筛选到「上半身单人」系列，或选中该系列的姿态图时，提示词中的「人物完整入画、不裁切头脚」自动换成「半身取景，头部与上半身完整入画、不裁切头部与肩膀，腿部不必入画」；全裸模式、选择「保持原图背景」时同样生效（保持背景时仍保留半身约束）。生成页模式标签会显示「· 半身构图」。
- **姿态描述驱动的参考句**：姿态参考句统一前缀为 `让她的身体姿势、四肢位置、脸部朝向、身体朝向与镜头角度完全参照 <imageN>：`，冒号后的内容**全部来自** `姿态库/_metadata.csv` 的「姿态描述_中文」列——每段已含画幅、躯体姿势、手臂手掌手指、腿部与脚、脸部朝向、镜头方向，且同一姿态的 5 个角度各有独立描述。`Catalog.kt` 把该列读进 `LibItem.description`，`Prompt.kt` 的 `poseReferenceLine()` 生成整句（与桌面版 `workflow.py` 逐字对应）。已**移除**按「角度」列追加的 `XX视角` 与 `脸部朝下` 等短句。若手机上的 CSV 是旧版（缺该列），设置页会提示重新从电脑拷贝，提示词临时降级为「姿态名 + 角度视角」。
- 模型许可：Qwen-Image 2.1 使用 Qwen Research License Agreement，社区量化权重请自行评估合规风险。
- **选项互斥范围**：互斥只发生在同一页内部（服装页：图片 / 保持原服装 / 全裸；姿态页：图片 / 保持原姿势）。「全裸 + 换姿势」是合法组合，切 tab 不会被清掉。
- **版本号**：每次交付新 APK 前必须运行 `python bump_version.py`，`versionCode` 必须严格大于上一版。设置页底部显示当前版本，可装机后核对。

---

## 七、修复记录（2026-11-09 ~ 11-11）

| 问题 | 修复 |
| --- | --- |
| 服装库两个按钮没对齐 | 两个按钮改为对称 `3dp` 外边距的等宽布局，统一 `inset*/minHeight/maxLines/gravity`；文案缩短为「保持原服装 / 全裸 · 无服装」 |
| 手改提示词后再选服装/姿态，提示词不更新 | 初始化 `setText` 不再误置 `promptDirty`；`selection` 版本号真正变化时无条件重建提示词；首次订阅与切 tab 重放不覆盖已有文本 |
| 姿态库三级子类不联动 | 系统 → 分类 → 角度级联：上级变化即重算下级选项并重置失效选择，网格按三级 AND 过滤 |
| 选「上半身单人」系列仍写着「不裁切头脚」 | `Prompt.kt` 把构图句常量化并新增半身版本；`Store.poseSystem` 记录当前筛选系列；`makePrompt / nudePrompt / applyKeepBackground` 全分支覆盖 |
| 服装页选「全裸」后，去姿态库选一张姿态，回来按钮选中态消失 | 互斥只在本页内生效，`toggleNude()` 加页面守卫 |
| 三个选项卡状态重启后丢失 | `Cfg` / `Settings` 新增三个布尔字段并随 `syncToCfg()` 落盘；`App.onCreate()` 自动装载 |
| 每次出包版本号没递增 | 版本改为 `version.properties` 单一来源，新增 `bump_version.py`，设置页显示当前版本 |
| 桌面版新增了模型下拉 / 7 档分辨率 / 联动，安卓版仍旧 | 新建 `Models.kt` + `ParamsFragment` 与「5.模型与参数」TAB；设置页拆成只管服务与目录；`Resolution.kt` 改 7 档新命名；`Workflow.kt` 按 `.gguf` 切 `UnetLoaderGGUF`；`Store.configVersion` 让生成页刷新备注；全局 tab 编号改为 6 个 |
| 出图袖口空荡、缺手 | 1.0.3 曾在 `FRAME_FULL` 加「手清晰可见」；1.0.7 起按需求移除该短语，`FRAME_FULL` 为「人物完整入画、不裁切头脚」 |
| 选了带角度的姿态，脸却仍看着镜头 | 1.0.4 曾用 `FACE_DIRECTION` 补脸部朝向句；1.0.6 起改由 `_metadata.csv` 的「姿态描述_中文」列提供完整描述（已含脸部朝向与镜头方向），双端删除按角度追加的短句 |
| **服装库「分类」下拉选了没反应** | 根因：`LibraryFragment.setupSpinners()` 把服装页一级下拉也绑到 `onPrimaryChanged()`，而该函数第一行 `|| isCostume` 直接 return，从不调用 `applyFilter()`。改为服装页一级下拉单独绑定 `applyFilter()`，姿态页仍走三级级联；`onPrimaryChanged()` 的 `isCostume` 守卫保留作防御 |
| **内置浏览器看不到图片长什么样** | 1.0.19 起列表项加缩略图（`Images.fileThumb` 文件采样 + 磁盘缓存 + 协程异步加载），点图片弹大图预览对话框，确认「使用这张照片」后才选中返回 |
| **选完图片没记住目录，下次打开还是根目录** | 根因：系统 DocumentsUI 普遍忽略 `ACTION_OPEN_DOCUMENT` 的 `EXTRA_INITIAL_URI`；且从「图片」聚合视图选到的 `media provider` uri 推不出目录，写入的是无效 document URI。1.0.18 起主入口改为内置 `FileBrowserActivity`，目录记忆改为 SharedPreferences 里的绝对路径（浏览即记录），SAF 侧用 `MediaStore` 反查真实路径作兼容 |

---

## 八、版本记录与递增规则

版本号唯一来源是项目根目录的 `version.properties`，`app/build.gradle` 读取它写入 APK；
**不要再直接改 `build.gradle` 里的 versionCode / versionName**。每次准备重新打包交付前执行：

```bash
python bump_version.py              # versionCode +1，versionName 修订号 +1（1.0.2 → 1.0.3）
python bump_version.py --minor      # 次版本递增（1.0.3 → 1.1.0）
python bump_version.py --name 2.0.0
```

`versionCode` 是 Android 判断能否覆盖安装的唯一依据，**必须严格递增**；`versionName` 只是给人看的。
设置页最底部会显示已安装 APK 的 `versionName · versionCode`，装好后可据此确认是否装到新版。

| 版本 | versionCode | 日期 | 内容 |
| --- | --- | --- | --- |
| 1.0.0 | 1 | 2026-11-09 ~ 11-10 | 初版；后续的三个 bug 修复、三级联动与「上半身单人」半身构图当时**未递增版本号**，交付的 APK 都仍是 1 |
| 1.0.1 | 2 | 2026-11-10 | 修复「全裸」按钮选中态被姿态页清除；持久化三个选项卡状态；建立版本递增机制并在设置页显示版本 |
| 1.0.2 | 3 | 2026-11-10 | 按用户手工修改后的源码重新打包；未改动源码逻辑 |
| 1.0.3 | 4 | 2026-11-10 | 同步桌面版模型配置 / 生成参数 / 7 档分辨率 / 基模联动并新建「5.模型与参数」TAB；设置页改为「6.设置」；GGUF loader；全身构图提示词加「手清晰可见」 |
| 1.0.4 | 5 | 2026-11-10 | 姿态角度脸部朝向约束：俯视→脸部朝下、斜侧→脸部45度朝侧面、侧面→脸部90度朝侧面、仰视→脸部朝上、正面→脸部朝正前方（`Prompt.kt` 与桌面版同步；1.0.6 起被描述列取代） |
| 1.0.5 | 6 | 2026-11-11 | 修复服装库「分类」下拉选中后不刷新列表（一级下拉误绑姿态页级联、被 `isCostume` 守卫吞掉） |
| 1.0.6 | 7 | 2026-11-11 | 姿态参考句改由 `_metadata.csv`「姿态描述_中文」列驱动；双端统一前缀并删除按视角追加的脸部朝向 / `XX视角` 短句；新增 `LibItem.description` 与旧 CSV 缺列提示；桌面版同步 |
| 1.0.7 | 8 | 2026-11-11 | 提示词正文删除「手清晰可见、」并把「成年女性」改为「女性」（双端同步，含三份 API 工作流样例） |
