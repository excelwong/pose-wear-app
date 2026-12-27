# 衣姿工坊 · 安卓版（PoseWear App）

把桌面版 `C:\Users\excel\WorkBuddy\Claw\PoseWearStudio` 移植到 Android 的原生 App。
手机负责选图、拼提示词、调 API、保存结果；**模型与推理跑在电脑的 Tela 服务上**（模型固定 `minimax_h3_image_pruned_int8_convrot`，默认 1235 端口）。

工程骨架参考同目录下的 `novel-studio-app`：原生 Kotlin、单 `Activity` + `TabLayout` + 常驻 `Fragment`（hide/show 不销毁视图）、`object Store` 全局状态 + `StateFlow`、原生 `HttpURLConnection`。

---

## 一、功能概览

| 桌面版（PyQt6） | 安卓版 |
| --- | --- |
| 左侧 4 个 tab：人物照片 / 服装 / 姿态 / 发型 | 4 个 tab：1.人物 / 2.服装 / 3.姿态 / 4.发型 |
| 右侧 tab「生成」 | 5.生成：比例、提示词、背景、结果、开始/中断、查看大图、另存为 |
| 右侧 tab「分辨率与参数」 | 6.参数：分辨率档位、步数、种子、超时 |
| `config.json`（项目内） | 7.设置：Tela 地址与手机素材库目录；其余在 6.参数；都存本机 `SharedPreferences`，启动自动装载 |
| `服装库/`、`姿态库/`、`发型库/` 项目内目录 | 手机本地存储目录（手填绝对路径或系统目录选择器），图片不打包进 APK；**发型库可选**，首次使用在「7.设置」指定手机目录（同服装库），不配置也不影响使用 |
| `output/` + 「另存为」 | 应用专属外部目录 `Pictures/PoseWear/` +「查看大图」+ SAF「另存为」 |
| `tela_url = http://127.0.0.1:1235` | 「7.设置」填电脑局域网 IP + 端口（默认 1235），「测试连接」请求 `/health` 显示 GPU / 可用显存 / 就绪状态 |

**输出文件命名**（两端一致）：`输入图片主文件名_日期时间.png`，日期时间为 12 位 `yyyyMMddHHmm`。
例：输入 `ABC.PNG`、当前时间 2026-12-01 18:04 → `ABC_202612011804.png`。选图时记下原始文件名并随设置持久化，重启后仍按原名命名；无原始名时回退为 `person_`。文件统一保存为 PNG。

### 7 个 TAB

1. **人物照片** —— 用**内置文件浏览器**（`FileBrowserActivity`）选正面照片：目录记忆（绝对路径）、缩略图、点图弹大图预览后确认使用、6 种排序（默认时间逆序）；转存为应用私有 PNG，重启仍在；图片下方显示原图分辨率与最接近的画幅比例；带成年人肖像免责声明。
2. **服装库** —— 网格浏览手机本地服装图，分类下拉 + 搜索 + 分页（每页 60）；顶部两个**等宽对齐**的互斥按钮「保持原服装」（不换装）「全裸 · 无服装」。**服装分类自动发现**：取 `_metadata.csv` 的「分类」列与服装库一级子目录名的并集，新增系列只要建好目录 / 写好 CSV 就会出现在下拉框。
3. **姿态库** —— 系统 / 分类 / 角度**三级级联筛选** + 搜索；按钮「保持原姿势」与「白虎」（全裸提示词不写阴毛描述）。选中或筛选到「上半身单人」系列时自动半身构图。
4. **发型库** —— 可选参考图。分类下拉 + 搜索 + 分页 + 「保持原发型」；选中后追加一张发型参考图并改写发型描述。未配置目录时不报错，页面提示去「7.设置」选择。
5. **生成** —— 9 种输出比例、随素材自动重建且可临时手改的提示词、背景下拉、结果预览、固定底栏「开始生成 / 中断当前任务」、查看大图、另存为 PNG。比例下方只显示最终宽高（如 `1344:1792`）。
6. **参数** —— 10 档数值预算（`H3：20MP` 到 `低显存：0.6MP`）、采样步数（1–60，默认 6）、种子（0=随机）、生成超时（默认 1200 秒）、请求超时（默认 20 秒）；不再有基模 / Text Encoder / VAE 下拉（模型固定）。
7. **设置** —— Tela IP / 端口（可填完整 URL）、三个素材库目录（手填绝对路径或点「选…目录」用系统目录选择器授权并持久化 URI 权限）、「重新扫描素材库」、「开启所有文件访问权限」、「后台运行设置」、「保存设置 / 恢复本页默认」、已装载素材数量与版本号。

### 「背景」下拉

| 选项 | 说明 |
| --- | --- |
| 保持原图背景（默认） | 提示词写明完整保留原图背景与光线，输出不透明 PNG |
| 纯白背景 | 提示词改为纯净均匀的纯白摄影棚背景，输出白底不透明 PNG |
| 浅色背景（便于抠图） | Tela 只出 PNG、没有抠图节点；提示词改为干净平涂的浅色棚拍背景，方便事后自行抠图 |

选择存进 `SharedPreferences` 的 `bgMode`，启动时由 `App.kt` 恢复；旧版本的 `keepBackground` 布尔值不再使用，缺省回落为「保持原图背景」。两个「保持原样」同时勾选时表示「什么都不换」（`Store.plainMode()`，1 张参考图），背景仍由下拉决定。

### 提示词与模式

- 参考图顺序固定 **人物 → 服装（可选）→ 姿态（可选）→ 发型（可选）**，Tela `refs` 以 `data:image/png;base64,...` 内联上传，提示词用 `<Picture N>` 编号；姿态部分用 `_metadata.csv` 的「姿态描述_英文」列（`LibItem.descriptionEn`），无须上传文件即可直连局域网 Tela。
- 至少选服装 / 姿态 / 发型之一，或勾选「全裸」/ 两个「保持原样」（原样保留，1 张参考图）。选项互斥只发生在同一页内（服装页：图片 / 保持原服装 / 全裸；姿态页：图片 / 保持原姿势；发型页：图片 / 保持原发型），跨页互不影响。
- **发型**：选发型追加 `<Subject N> supplies the exact hairstyle...` 与 `Hairstyle details: {关键词}`，保留句不再保留原发型；不选则不追加参考图。
- **半身构图**：选中姿态属于「上半身单人」系列，或未选姿态且未保持姿势 / 未全裸、姿态页筛选到该系列时，构图句改为半身取景、不要求腿部入画；生成页模式标签显示「· 半身构图」。
- 「保持原姿势」写入锁定原图大小、位置、姿势与表情的保留句。
- 提示词会在切换素材选择 / 背景 / 参数后自动重建；手工改过的提示词不会因切 tab 丢失（`Store.promptText` / `promptDirty`），换人物照片不重建提示词。
- 提交前 `H3Prompt.validate()` 校验 `<Picture N>` 不超过实际参考图张数。

---

## 二、折叠屏 / 宽屏适配

- **`layout/activity_main.xml`（折叠态 / 手机）**：顶部 `TabLayout`（可滚动）+ 单内容容器 + 底部状态栏，7 个 tab。
- **`layout-sw600dp/activity_main.xml`（展开态 / 平板）**：**左右双栏，两组 tab 完全同构**。左栏 4 个 tab（1.人物 / 2.服装 / 3.姿态 / 4.发型），右栏 3 个 tab（5.生成 / 6.参数 / 7.设置）；两组都默认选中第 0 个标签。`right_tab_layout` 设 `saveEnabled="false"`，配置变更后回到第 0 个标签。窄屏仍是单栏 7 个 tab。
- **紧凑标签**：两边 tab 文案统一缩短为 `1.人物 … 7.设置`（`values/strings.xml`），加 `tabMinWidth=0dp`、`tabPaddingStart/End=4dp`、`tabTextAppearance=@style/TabTextCompact`（12sp），一排放下无需横向滚动；页面内标题仍用完整名称（如「⑥ 模型与参数」「⑦ 设置」）。
- 断点资源：`values-sw600dp`（双栏 + 4 列网格）、`values-sw840dp`（5 列 + 加大间距 / 字号）、`values-sw1240dp`（6 列）。
- `AndroidManifest` 的 `configChanges="...|screenSize|smallestScreenSize|screenLayout|density"` + Fragment 常驻，**折叠 / 展开不重启 Activity、不中断生成、不丢输入内容**；edge-to-edge insets 手动处理系统栏与软键盘。

---

## 三、准备材料

### 1. 电脑端 Tela

```
桌面双击 start-tela-minimax-h3.bat
监听 0.0.0.0:1235，模型 minimax_h3_image_pruned_int8_convrot 就绪
```

- 手机与电脑必须在同一局域网（或同一 Tailscale 网络）；电脑防火墙放行 1235 端口；若手机连的是访客网络 / AP 隔离则无法访问。
- 只需 Tela（内置模型与推理链路），**不再需要 ComfyUI、GGUF 插件或 RMBG 权重**；模型文件、采样器与调度器由 Tela 服务端管理。
- 设置页「测试连接」请求 `GET /health`，显示「已连接 · GPU 名称 · 可用显存 GB · 就绪 / 权重加载中」。
- 手机端参考图以 data URI 内联在 `POST /v1/images/generations` 的 `refs` 中，不依赖 Tela 的本地路径访问。

### 2. 手机端素材库（服装库、姿态库、发型库存在手机本地存储）

把桌面版项目里的文件夹整个拷到手机，例如：

```
/storage/emulated/0/PoseWear/服装库/     ← 含 _metadata.csv 与 春装/ 夏装/ … 子目录
/storage/emulated/0/PoseWear/姿态库/     ← 含 _metadata.csv 与 全身单人-标准系/ 等子目录
/storage/emulated/0/PoseWear/发型库/     ← 可选；含 _metadata.csv 与 女士发型/ 等子目录
```

- 在「7.设置」点「选服装库目录 / 选姿态库目录 / 选发型库目录」用系统目录选择器授权（`ACTION_OPEN_DOCUMENT_TREE`，申请持久化 URI 权限，重启仍有效）；也可开「所有文件访问」后直接填绝对路径。**发型库目录可留空**。
- **人物照片使用内置文件浏览器**（`FileBrowserActivity`）：用 `java.io.File` 列出本机目录与图片，支持「↑ 上级」「内部存储根」导航、目录记忆、52dp 缩略图、点图大图预览、6 种排序（默认时间逆序）。Android 11 及以上需开启「所有文件访问权限」才能列出全部目录（首次启动会引导，也可在「7.设置」补开）。
- 支持 PNG / JPG / WEBP / BMP，递归扫描 8 层子目录。建议把目录指到具体的「服装库 / 姿态库 / 发型库」文件夹，不要把整个内部存储设为素材库目录，否则扫描会很慢。
- **CSV 元数据**：`_metadata.csv` 可选但强烈建议保留：
  - 服装库：`id,分类,关键词(提示词),原图`（关键词作素材标签与搜索；H3 提示词按参考图画面描述）
  - 姿态库：`id,系统,分类,姿态编号,姿态名,角度,提示词,原图,姿态描述_中文,姿态描述_英文`（H3 使用**英文**描述列；若手机上的 CSV 缺该列，设置页会提示重新拷贝，提示词降级为英文通用姿态句）
  - 发型库：`id,分类,关键词(提示词),原图`（关键词为英文发型描述，会写入 `Hairstyle details:`）
- 服装页分类自动发现仍列出 CSV 分类与一级子目录；姿态页按已加载条目的系列 / 分类 / 角度三级联动；发型页按分类筛选。

---

## 四、生成与后台运行

- **同步出图**：`POST /v1/images/generations`（`model=minimax_h3_image_pruned_int8_convrot`，`size=宽x高`，`steps`，`seed`，`response_format=b64_json`，`output_format=png`，`refs` 以 `size=0.5mp` 内联接本机图片）。Tela 没有取消端点，「中断」只是置本地 `AbortFlag` 并丢弃等待结果。
- **分辨率**：9 种比例 × 10 档像素预算，`w = a×32×u, h = b×32×u`（严格比例、32 倍数）；`Resolution.TIERS` 与桌面版逐字一致。
- **显存不足**：按 `Resolution.tierSteps()` 自动逐档降级重试，直到成功或用尽档位。
- **网络**：`TelaClient` 一律 `Proxy.NO_PROXY` 直连（等价于桌面版 `requests.Session(trust_env=False)`），避免系统代理拦截局域网 HTTP；`SocketTimeoutException` / `Software caused connection abort` 等转成中文引导提示。
- **后台持续生图**：任务跑在 `App.appScope`（应用级作用域），切 tab / 折叠屏 / 锁屏导致 Fragment 视图销毁也不中止；`GenerateService` 前台服务 + `PARTIAL_WAKE_LOCK` 保证 CPU 与网络不被 Doze 冻结；状态通过 `Store` StateFlow 在视图重建后恢复。首次启动与「7.设置」可申请通知权限与加入电池优化白名单（Android 13+）。
- **产物位置**：应用外部目录 `Android/data/com.example.posewear/files/Pictures/PoseWear/`；可「查看大图」或通过系统 SAF「另存为」导出到任意目录。

---

## 五、构建

标准 Gradle 工程（Groovy DSL），无 gradlew。需要 **JDK 17 + Gradle 8.9 + Android SDK（platform 35 / build-tools 34）**。

**已构建好的安装包**（版本号见「八、版本记录」）：

| 变体 | 路径 | 签名 |
|---|---|---|
| debug | `app/build/outputs/apk/debug/app-debug.apk` | Android 默认 debug 证书，v2 签名，可直接安装 |
| release | 项目根目录 `PoseWearApp-release.apk`（副本）<br>`app/build/outputs/apk/release/app-release.apk` | 自建 `release.keystore`，v2 签名，可直接安装；体积比 debug 小约 1 MB |

两个变体**签名证书不同，不能互相覆盖安装**。从 debug 换到 release 必须先卸载旧包（`adb uninstall com.example.posewear`）；卸载会清掉应用内设置，请先记下 Tela 地址等配置。

```bash
adb uninstall com.example.posewear   # 仅在已装 debug 版时需要
adb install -r PoseWearApp-release.apk
```

### 重新构建（本机已备好便携工具链）

```bash
cd C:/Users/excel/WorkBuddy/Claw/pose-wear-app

# 每次重新打包前先递增版本号（versionCode +1 / 修订号 +1）
python bump_version.py

export JAVA_HOME='C:/AI/android-toolchain/jdk/jdk-17'
export PATH="/c/AI/android-toolchain/jdk/jdk-17/bin:$PATH"
"/c/AI/android-toolchain/gradle-8.9/bin/gradle" assembleDebug assembleRelease --console=plain
```

工具链位置：`C:/AI/android-toolchain/`（`jdk/jdk-17`、`gradle-8.9`、`sdk`）。release 构建完成后把 `app/build/outputs/apk/release/app-release.apk` 复制为根目录 `PoseWearApp-release.apk`。

### release 签名配置

`app/build.gradle` 从项目根目录的 **`release-signing.properties`** 读取签名配置（`storeFile` / `storePassword` / `keyAlias` / `keyPassword`）；`release.keystore` 与 `release-signing.properties` 都在 `.gitignore` 里，**不会入库**，务必备份密钥。换机器若缺这两个文件，`assembleRelease` 退化为未签名包而不会报错。校验命令：`apksigner.bat verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk`。

### 源码结构

```
app/src/main/java/com/example/posewear/
  App.kt             启动自动装载设置
  MainActivity.kt    单 Activity + 常驻 Fragment + 双栏容器（窄屏 7 tab / 宽屏左 4 + 右 3）
  Store.kt           全局状态与 StateFlow
  Settings.kt        Cfg 数据类 + SharedPreferences 读写 + BgMode
  Resolution.kt      9 比例 / 10 档位 / 分辨率公式 / 原图最接近比例 / 降档序列
  Util.kt            表单构造器、toast、dp、AbortFlag
  Catalog.kt         本地目录 / SAF 目录树扫描 + _metadata.csv 解析（服装 / 姿态 / 发型）
  Images.kt          路径 / content-uri 统一解码、缩略图磁盘缓存
  StoragePick.kt     目录记忆与「所有文件访问权限」引导
  FileBrowserActivity.kt 内置文件浏览器（目录记忆 + 缩略图 + 大图预览 + 6 种排序）
  ThumbAdapter.kt    RecyclerView 图片网格
  Prompt.kt          提示词占位文案与常量
  H3Prompt.kt        H3 英文提示词（参考图标签 / 保留句 / 发型 / 全裸 / 背景 / 校验）
  TelaClient.kt      Tela HTTP 客户端（/health、/v1/images/generations）
  Generator.kt       后台出图协程 → 保存 PNG → OOM 降档
  GenerateService.kt / BackgroundRun.kt 前台服务 + WakeLock + 电池优化白名单
  PersonFragment.kt / LibraryFragment.kt / GenerateFragment.kt
  ParamsFragment.kt  「6.参数」页（档位 / 步数 / 种子 / 超时）
  SettingsFragment.kt「7.设置」页（Tela 地址与素材库目录）

app/src/main/res/layout/  activity_main / layout-sw600dp / fragment_generate / fragment_params /
                          fragment_settings / fragment_library / fragment_person 等
项目根目录/
  version.properties   APK 版本唯一来源（app/build.gradle 读取）
  bump_version.py      每次打包前递增版本号
```

---

## 六、使用流程

1. 首次启动确认「仅成年人本人 / 已授权肖像」提示。
2. 进「7.设置」：填电脑局域网 IP 与端口（默认 1235），点「测试连接」应显示 GPU 与显存；指定手机上的服装库、姿态库目录（发型库可选），点「重新扫描素材库」看到数量，点「保存设置」；可按需开启「后台运行设置」。
3. 进「6.参数」：按电脑显存选分辨率档位（默认 `标准：2.4MP`，24 GB 显存可到 `H3：16/18/20MP`），按需调整步数（默认 6）、种子与超时。
4. 「1.人物照片」选一张正面照。
5. 「2.服装库」「3.姿态库」「4.发型库」至少选一项（或点保持原服装 / 保持原姿势 / 全裸）；姿态页可按「系统 → 分类 → 角度」逐级筛选。服装页的「全裸 / 保持原服装」与姿态页的「保持原姿势」、发库页的「保持原发型」各自独立，这些选项会随设置保存。
6. 选输出比例，按需在顶部「背景」下拉选择三种背景之一（自动保存），点「开始生成」。进度显示在页面顶部与全局状态栏，结果保存在手机应用外部目录 `Pictures/PoseWear/`，可「查看大图」或「另存为」。

---

## 七、注意事项

- **合规**：仅可用于成年人本人或已获明确授权的照片，禁止上传未成年人照片；首次启动有确认提示。生成结果只保存在手机本地。
- 照片/参考图只发送到你设置的 Tela 地址，`AndroidManifest` 开启 `usesCleartextTraffic` 以支持局域网 http 明文。
- 高分辨率档位（16MP 以上）在 24 GB 显存的电脑上耗时较长，默认 `标准：2.4MP`、生成超时默认 1200 秒。
- **版本号**：每次交付新 APK 前必须运行 `python bump_version.py`，`versionCode` 必须严格大于上一版。设置页底部显示当前 `versionName · versionCode`。
- `Store.transparentBg()` / `H3Prompt.stripBackground()` 为旧抠图链路遗留函数，当前 Tela 路径不执行本地抠图（背景「浅色背景（便于抠图）」只影响提示词）。

---

## 八、版本记录与递增规则

版本号唯一来源是项目根目录的 `version.properties`，`app/build.gradle` 读取它写入 APK；**不要再直接改 `build.gradle` 里的 versionCode / versionName**。每次准备重新打包交付前执行：

```bash
python bump_version.py              # versionCode +1，versionName 修订号 +1（1.0.33 → 1.0.34）
python bump_version.py --minor      # 次版本递增（1.0.34 → 1.1.0）
python bump_version.py --name 2.0.0
```

`versionCode` 是 Android 判断能否覆盖安装的唯一依据，**必须严格递增**；`versionName` 只是给人看的。设置页最底部会显示已安装 APK 的 `versionName · versionCode`。

| 版本 | versionCode | 日期 | 内容 |
| --- | --- | --- | --- |
| 1.0.0 | 1 | 2026-11-09 ~ 11-10 | 初版；后续三个 bug 修复、三级联动与「上半身单人」半身构图当时未递增版本号 |
| 1.0.1 | 2 | 2026-11-10 | 修复「全裸」按钮选中态被姿态页清除；持久化选项卡状态；建立版本递增机制 |
| 1.0.2 | 3 | 2026-11-10 | 按手工修改后的源码重新打包 |
| 1.0.3 | 4 | 2026-11-10 | 同步桌面版模型配置 / 参数 / 分辨率档位 / 基模联动并新建参数 TAB |
| 1.0.4 | 5 | 2026-11-10 | 姿态角度脸部朝向约束（1.0.6 起被描述列取代） |
| 1.0.5 | 6 | 2026-11-11 | 修复服装库「分类」下拉选中后不刷新列表 |
| 1.0.6 | 7 | 2026-11-11 | 姿态参考句改由 `_metadata.csv`「姿态描述_中文」列驱动；新增 `LibItem.description` 与旧 CSV 缺列提示 |
| 1.0.7 | 8 | 2026-11-11 | 提示词正文删除「手清晰可见」并统一主语用词 |
| 1.0.8 ~ 1.0.32 | 9 ~ 33 | 2026-11 ~ 2026-12 | 中间迭代版本（含 H3 引擎接入、档位扩充、提示词重写等，逐版变更见当次交付记录） |
| 1.0.33 | 34 | 2026-12 | **全面迁移到 Tela**：移除 ComfyUI 客户端与工作流，图片固定 `minimax_h3_image_pruned_int8_convrot`；删除基模 / Text Encoder / VAE 模型下拉与 CFG，参考图改为 data URI 内联；背景第三档改为「浅色背景（便于抠图）」 |
| 1.0.34 | 35 | 2026-12 | 新增「4.发型库」可选参考图（设置页选手机目录、提示词追加发型句与关键词）；标签页顺延为 7 个（生成 / 参数 / 设置变为 5 / 6 / 7）；宽屏左 4 + 右 3 |
| 1.0.35 | 36 | 2026-12 | 修复发型库男女图片串图（扫描改按「分类/文件名」相对路径定位，男女同名 001.jpg 不再互相覆盖）与提示词性别主语（选男士发型自动改用 man/he/his） |

---

## 九、GitHub 同步说明（2026-12-27）

本次将本地 1.0.35 / versionCode 36 全量同步到 `excelwong/pose-wear-app`（上次推送 2026-12-03 为 ComfyUI 版），README 与 Kotlin 源码一并更新：

- 移除 `ComfyClient.kt`、`H3Workflow.kt`、`Workflow.kt`、`Models.kt`、`Prompt.kt` 等 ComfyUI 链路，改用 `TelaClient.kt` + `Generator.kt` + `H3Prompt.kt`，参考图以 data URI 内联上传。
- 新增「4.发型库」可选参考图与 7 个 TAB 布局（宽屏左 4 + 右 3）、服装分类自动发现、背景下拉与 `user_prefs` 等价的 `SharedPreferences` 持久化。
- 新增 `FileBrowserActivity.kt` 内置文件浏览器、`StoragePick.kt` 目录授权、前台服务与 WakeLock 后台持续生图。
- 签名密钥与本机配置由 `.gitignore` 排除，仓库不含 keystore、APK 与构建日志。
