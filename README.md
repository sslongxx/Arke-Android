# Arke Android（毛坯 0.9.0）

[![License: AGPL-3.0](https://img.shields.io/badge/license-AGPL--3.0-c2410c)](LICENSE)

把 [Koimsurai/Arke](https://github.com/Koimsurai/Arke) 里**平台无关的 Rust 内核**复用到 Android 的起步工程。
不是完整版：先把“能直接复用的用上、不影响总体功能的先搭框架”，一步步把文件管理器的基本盘搭起来。

0.9.0 按原版 Arke 的视觉体系做了一次系统性外观对齐：**frame / paper / overlay 三层底色与 ink 透明度层级**、
**10 种随浅/深色校正对比度的强调色**、**跟随系统 / 浅色 / 深色三种主题模式**（设置页即时切换并持久化）、
**彩色文件类型图标（按扩展名着色与字母徽标）、琥珀色分层文件夹图标、单色线框界面图标**、
细边框 8dp 卡片与 12dp 圆角纸页、统一 12dp 圆角对话框与底部右对齐按钮、选中行强调色淡底、
等宽数字副标题；移植自轻阅的 **PDF 阅读器界面也改由 Arke 主题驱动**（顶栏/底栏胶囊、更多面板、跳页/书签对话框、
总览页描边与背景色都跟随主题与强调色）。功能上与 0.8.0 持平：**多标签页与双栏**（手机上下分栏、宽屏左右分栏，两栏各自独立浏览/搜索/多选，选区栏「复制到另栏 / 移到另栏」）、
**书签与最近位置**、**路径直接跳转**（绝对路径、`内部存储/…`、相对当前目录）、搜索关键词高亮 / 搜索历史 / 结果显示所在路径，
浏览整机存储、多选与常用文件操作（自建回收站、同卷秒移、字节进度、撤销、同名冲突询问、批量重命名、属性页 SHA-256）、
压缩包逐层浏览 / 直接预览内部文件 / 解压（带进度可取消）/ 选中压缩为 zip、相机 RAW 嵌入预览与 SVG 预览、
按格式分派的预览，**arke-core 的排序 / 当前目录筛选 / 递归搜索 / 全盘持久索引**（自然排序、类型排序、拼音与模糊匹配、
`ext:` `size:` `dm:` `type:` 等语法、`content:` 内容搜索），**列表 / 网格 / 照片三种视图、每文件夹记住视图与排序、
视频 / PDF / 文件夹缩略图**，以及 **移植自轻阅（sslongxx/qingyue，MIT）的 PDF 阅读器**（连续滚动、双指缩放、页面总览、
跳页、书签、右侧快速滚动条、三档夜间模式），可在设置里与 Arke 原生逐页预览切换。全盘索引把内部存储 / SD 卡的
文件名与元数据缓存在应用目录，重启后直接加载，在搜索页切到「全盘搜索」即可即输即搜。文本 / Office / 压缩包目录 /
图片信息由 Rust 内核渲染，其余走 Android 系统能力。

## 当前状态

| 能力 | 状态 | 说明 |
| --- | --- | --- |
| 存储位置首页 | 已接入 | 内部存储、可移除 SD 卡（Android 11+ 用 `StorageManager` 发现）、应用专属目录，带容量副标题 |
| 所有文件访问权限 | 已接入 | Android 11+ 走 `MANAGE_EXTERNAL_STORAGE` 系统设置页；Android 8–10 申请 `READ/WRITE_EXTERNAL_STORAGE`；返回应用自动刷新状态 |
| 目录浏览 | 已接入 | 本机目录与 SAF 授权目录统一在 `StorageNode`（`LocalNode` / `SafNode`）后面；路径副标题、回首页、隐藏文件 |
| 排序（`arke-core::sort`） | 已接入 | 复用 `SortSpec`：按名称（自然序，`file2` < `file10`）、修改时间、类型、大小；同列再点翻转升降序；可切换「文件夹与文件一起排序」；每列默认方向与桌面版一致 |
| 视图与缩略图 | 已接入 | 列表 / 网格 / 照片三种视图；照片视图按月分组、按原比例不裁切排列；缩略图覆盖图片（含 EXIF 方向）、视频首帧、PDF 首页、文件夹内图片四宫格拼图 |
| 每文件夹记忆 | 已接入 | 每个文件夹的视图与排序存入 SharedPreferences（JSON），未设过的文件夹沿上级继承（本机沿路径、SAF 沿授权树分段），「存储位置」页的设置作为默认 |
| 当前目录筛选（`arke-core::filter`） | 已接入 | 复用 `Query` 解析 + `filter_by_query`：支持 `ext:` `size:` `dm:` `type:` `file:` `folder:` 与 `*`/`?` 通配；名称按输入、拼音首字母、模糊回退三层匹配；界面显示命中数与近似匹配条数 |
| 递归搜索（`arke-core::search`） | 已接入 | 真实路径下走 `SearchService` + `RealFs`（模糊评分排序、拼音、`content:` 读取文件内容找首个匹配行、进度/取消）；SAF 目录由 Kotlin 逐层遍历并调用内核 `filter_by_query`（无 `content:`）。最多回传 500 条，SAF 最多扫描 20 万项。结果与当前目录筛选高亮命中关键词、显示所在位置；关键词记入最近搜索（最多 20 条） |
| 全盘文件名索引（`arke-core::index_service`） | 已接入 | 对内部存储 / 可移除卷（未授权时是应用专属目录）建立持久索引，缓存在应用私有目录 `files/index/index.bin`；首次后台遍历、之后启动直接 mmap 读取并做增量刷新；搜索页「全盘搜索」即输即搜，支持拼音 / 模糊与 `ext:` `size:` `dm:` `type:` 筛选；最多收录 30 万项、一次列 300 条；`content:` 不适用于全盘索引 |
| 多选与文件操作 | 已接入 | 长按多选/全选；新建文件夹、重命名、批量重命名（加序号/查找替换，带预览）、复制/移动（剪贴板 + 粘贴到此）、移入回收站、分享、打开方式、属性 |
| 操作可靠性 | 已接入 | 本机同卷删除/还原/移动直接 `renameTo` 秒完成（跨卷或 SAF 回退复制，并显示已复制字节/总大小/百分比）；删除、重命名、新建文件夹、粘贴/移动后提示条可点「撤销」；粘贴遇同名逐项询问 保留两者/覆盖/跳过（可全部应用，覆盖文件夹有警示）；属性页算 SHA-256、统计文件夹条目数与总大小；防把文件夹粘进自身、防删除回收站自身 |
| 自建回收站 | 已接入 | 删除先进 `Android/data/.../files/ArkeTrash`，记录原位置；同卷直接改名秒移；可逐项还原/永久删除/清空，支持删除后立即撤销还原 |
| 文本/Markdown/代码高亮 | 已接入 | 复用 `arke-formats::text`、`markdown`、`highlight`，Rust 产出整页 HTML → WebView（关闭 JS 与文件访问） |
| Office 预览 | 已接入 | 复用 `arke-formats::office`：docx/docm、xlsx/xlsm、pptx/pptm 等 OOXML 转 HTML（段落/标题/列表/表格、工作表、幻灯片）；`.doc/.xls/.ppt` 旧格式给出说明 |
| EPUB 预览 | 已接入 | 复用 `arke-formats::epub` 取封面图，可缩放查看；正文阅读未做 |
| 压缩包浏览 / 解压 / 压缩 | 已接入 | 复用 `arke-core::archive`：独立页面逐层进入压缩包内文件夹（本机按路径 `list_path`，不整包读入内存；最多 2 万项）；点内部文件取到缓存直接预览；「解压」解到同名文件夹（后台进度 + 取消，安全路径、不覆盖已有文件，最多同时一个任务）；多选底部「压缩」用 Kotlin 流式打 zip（可取消、删半成品）。zip / tar / tar.gz / 7z 可浏览与解压；tar.xz / bz2 / zst / rar 需外部工具（给出说明） |
| 图片预览与缩略图 | 已接入 | 系统采样解码 + EXIF 方向修正；列表缩略图（LRU 缓存）；预览页双指缩放/拖动/双击复位；尺寸、相机、镜头、曝光摘要来自 `arke-formats::photo_header` + `exif`；相机 RAW（CR2/NEF/ARW/DNG/ORF/RW2/RAF/CR3 等 20 种）读内嵌 JPEG 预览 + 方向 + 拍摄信息；SVG 用关闭脚本的 WebView 渲染 |
| PDF 阅读 | 已接入 | 设置里可选两套：**轻阅版**（移植自 `sslongxx/qingyue`，MIT：连续滚动、双指缩放 16%–400%、双击缩放、页面总览缩略图网格、跳页、书签、右侧快速滚动条、日间/智能反色/暗色三档夜间、适应宽度、锁定倍率、阅读常亮、按文档记住页码与倍率）；**Arke 原生**（系统 `PdfRenderer` 逐页渲染、上一页/下一页）。加密 PDF 与损坏页都有提示 |
| 音视频预览 | 已接入 | 系统 `VideoView`（带控制条、自动播放）与 `MediaPlayer`（播放/暂停、进度） |
| `arke-core` / `arke-formats` 其他能力 | 部分 | 已用：`entry` / `sort` / `filter` / `search` / `archive` / `index_service` / `index_query`，以及 `formats` 的 `text` / `markdown` / `highlight` / `office` / `epub` / `photo_header` / `exif` / `raw`；未用：分组与多列布局（`collate` / `compare`）、`thumbs` 缩略图管线（安卓走系统解码）、`content` 内容检索（PDF / Office 正文搜索） |
| `arke-remote`（SFTP / WebDAV / FTP） | 未做 | 后续作为“网络位置”入口 |
| 任务暂停/恢复、重做、暂存架、系统回收站 | 未做 | 撤销只保留最近一次操作；系统回收站仅支持媒体文件且需逐次系统确认，暂不接入 |
| 多标签页与双栏 | 已接入 | 顶部标签页条可新建 / 切换 / 关闭标签，每个标签页有自己的位置栈；右端开关双栏：手机上下分栏、宽度 ≥ 600dp 左右分栏。每栏独立路径 / 视图 / 选中 / 搜索，点栏标题切换活动栏；选区栏可「复制到另栏 / 移到另栏」；栏标题定位按钮直接跳转路径 |
| 书签与最近 / 路径跳转 | 已接入 | 菜单或顶栏书签入口打开「书签与最近」：收藏当前文件夹、从最近列表加书签/清空，点一下在活动栏打开；自动记录最近 30 个访问目录（去重）。顶栏标题或栏标题可输入路径跳转：绝对路径、`内部存储/…` / SD 卡名 / `应用专属目录/…`、相对当前目录的 `../文件夹`，跳转后返回键按完整上级链逐级返回 |
| 外观与主题（对齐原版 Arke） | 已接入 | 设置页（顶栏 ⋮ → 设置）可选 **主题模式**（跟随系统 / 浅色 / 深色）与 **10 种强调色**（Arke 橙、蓝、靛青、紫、粉、红、琥珀、绿、青、石墨），即时生效并写入 SharedPreferences；界面用 `ArkeColors` 语义色（ground / paper / overlay / card / ink / muted / subtle / line / wash / signal / danger 等）映射 Material3 配色，状态栏/导航栏图标深浅随主题切换。文件列表、网格、照片、压缩包、回收站、搜索、书签面板、属性/冲突/批量重命名对话框与轻阅版 PDF 阅读器全部换用该体系与 `ic_arke_*` 线框图标、彩色类型图标与琥珀色文件夹图标（241 个 VectorDrawable，无运行时解析） |

## 架构

```
app/                             Kotlin + Jetpack Compose
  ui/browser/BrowserScreen.kt    标签页 + 单/双栏宿主、顶栏与菜单、文件列表/网格/照片、选区栏、剪贴板栏、各类确认框
  ui/browser/PlacesUi.kt         标签页条、双栏栏标题、书签与最近底部面板、路径跳转对话框
  ui/browser/SearchUi.kt         搜索栏、筛选/递归/全盘结果视图、搜索历史、关键词高亮
  ui/browser/OperationDialogs.kt 同名冲突询问、批量重命名（预览）、属性页（SHA-256 / 文件夹统计）
  ui/browser/BrowserViewModel.kt 多标签页/双栏/每栏位置栈 + 列目录 + 排序/筛选/递归搜索 + 多选 + 文件操作（带进度、可取消、撤销、冲突挂起）+ 书签/最近/搜索历史
  ui/preview/PreviewScreen.kt    按扩展名分派：HTML / 图片 / RAW / SVG / EPUB / 视频 / 音频 / PDF（按设置选阅读器）/ 压缩包
  ui/preview/ArchiveScreen.kt    压缩包目录浏览（逐层进入）、内部文件取到缓存预览、解压进度对话框
  ui/preview/SpecialPreviews.kt  RAW 嵌入预览（采样解码 + 方向 + 拍摄信息）、SVG 预览
  ui/theme/Theme.kt              原版 Arke 配色语义（浅/深 Palette + 强调色）、ThemeMode、10 种 ArkeAccent、字体/圆角、M3 映射
  ui/theme/ArkeUi.kt             ArkeDialog / ArkePrimaryButton / ArkeSecondaryButton / ArkeTextButton / ArkeCard / ArkePaper / ArkeHairline
  ui/icons/ArkeFileIconRes.kt    扩展名/类型 → 生成的文件图标资源表（由脚本从上游图标模板生成）
  ui/icons/ArkeIcons.kt          ArkeEntryIcon / ArkeNameIcon / ArkeFileIcon / ArkeFolderIcon、扩展名映射与像素字母徽标
  ui/settings/SettingsScreen.kt  设置页：主题模式预览块、强调色色块、PDF 阅读器选择、关于
  ui/preview/pdf/                轻阅版 PDF 阅读器（移植自 sslongxx/qingyue，MIT；0.9.0 起界面配色改由 Arke 主题注入）
    QingYuePdfView.kt            PdfRenderer 分页渲染 + 位图缓存/淘汰 + 页面布局 + 三档夜间
    PdfZoomScrollView.kt         连续缩放、惯性滚动、双击、锁定倍率、右侧快速滚动条
    QingYuePdfOverviewView.kt    页面总览（缩略图网格、惯性、当前页高亮、点击跳页）
    PdfOverviewSupport.kt        总览几何/绘制/缩略图缓存
    PdfFastScroll.kt             滚动条几何/绘制、渲染窗口判定
    NightFilter.kt               智能反色（灰阶反色、彩色保留）
    PdfBookmarks.kt / QingYuePdfPrefs.kt  书签与本机阅读偏好（页码/倍率/夜间/常亮）
    QingYuePdfReader.kt          Compose 壳：悬浮顶栏、倍率滑块+页码胶囊、更多面板、对话框
  core/AppSettings.kt            应用设置（主题模式、强调色、PDF 阅读器：轻阅版 / Arke 原生，默认轻阅版；最近搜索历史）
  core/PlacesStore.kt            书签与最近访问（PlaceRef：本机路径 / SAF 授权树 + 分段，JSON 存 SharedPreferences）
  ui/trash/TrashScreen.kt        回收站列表、还原、永久删除、清空
  core/StorageNode.kt            StorageNode 统一接口：LocalNode（File）+ SafNode（DocumentFile）
  core/NodeIo.kt                 流式复制（可取消/清半成品）、同名加序号、文件名校验
  core/Storage.kt                Entry / Place / StorageRepository（列目录、存储卷、索引根目录、文件操作、冲突决策、批量重命名、撤销、位置引用/路径解析/上级链）
  core/BatchRename.kt            批量重命名规则（序号 / 查找替换）与冲突自动编号计划
  core/FileInspect.kt            属性页计算：流式 SHA-256、文件夹条目数与总大小
  core/ZipCreator.kt             把选中项流式压成 zip（跳过符号链接/防目录环、可取消、失败删半成品）
  core/Sorting.kt                SortColumn / SortOrder / sortEntries / filterEntries（调用 Rust，带纯 Kotlin 兜底）
  core/FolderPrefs.kt            ViewMode（列表/网格/照片）与每文件夹视图/排序记忆（含上级继承）
  core/Trash.kt                  TrashStore：同卷秒移入回收站、meta.json 原位置记录、批量还原（撤销）/清空
  core/AllFilesAccess.kt         所有文件访问权限判定与系统设置页跳转
  core/FileKinds.kt              按扩展名分类
  core/Thumbnails.kt             缩略图 LRU 缓存：图片采样解码 + EXIF 方向、视频帧、PDF 首页、文件夹拼图、宽高比
  nativebridge/ArkeNative.kt     JNI 入口（System.loadLibrary("arke_android")）+ JSON 快照解析
        │
        │ JNI（预览）：nativeVersion / nativePreviewMarkdown / nativePreviewOffice
        │              nativeArchiveList / nativePhotoInfo / nativeEpubCover
        │ JNI（目录与搜索）：nativeSortEntries / nativeFilterEntries
        │              nativeSearchStart / nativeSearchSetQuery / nativeSearchStop / nativeSearchPoll
        │ JNI（全盘索引）：nativeIndexStart / nativeIndexStatus / nativeIndexQuery / nativeIndexRebuild
        ▼
rust/arke-android-bridge          cdylib，只做参数搬运 + HTML/文本产出，不重新实现规则
        │ cargo git 依赖，固定 rev（见 rust/Cargo.toml）
        ▼
arke-formats @ Koimsurai/Arke    markdown · text · highlight · office · epub · exif · photo_header ...
arke-core    @ Koimsurai/Arke    entry/sort/filter/search（SortSpec·Query·filter_by_query·SearchService）
                                 index_service（IndexService·Index 持久化与查询）与 archive::list
```

搜索采用**快照轮询**：`SearchService` 在 Rust 后台线程遍历、匹配，结果写进一个 `Snapshot`；
Kotlin 每 120 ms 调一次 `nativeSearchPoll()` 拿 JSON（`generation` 用来丢弃过期结果），不在 JNI 回调线程里跨线程调 Java。
`nativeSearchStart` 只在根目录或“显示隐藏文件”变化时调用，改关键词走 `nativeSearchSetQuery` 复用已遍历的条目。

- 上游 Arke 固定在 commit `5336b7c2c0c8b4e9ecea9019e949df6c61feb747`（2026-12-19 的 main），
  升级时改 `rust/Cargo.toml` 里的 `rev`，重跑 `scripts/build-rust.sh` 并跑一遍 `cargo test`。
- 预编译的 `libarke_android.so` 已放在 `app/src/main/jniLibs/{arm64-v8a,x86_64}/`（各约 7 MB），
  不装 Rust/NDK 也能直接构建 APK；只有改 Rust 代码时才需要重新交叉编译。

## 目录结构

```
arke-android/
├── app/                          Android 应用模块
│   └── src/main/
│       ├── assets/samples/       首次启动写入的示例 Markdown
│       ├── java/com/arke/android/ Kotlin 源码
│       ├── jniLibs/              预编译的 Rust 动态库（arm64-v8a / x86_64）
│       └── res/xml/file_paths.xml FileProvider 暴露的路径
├── rust/
│   ├── Cargo.toml                workspace，固定 Arke 依赖版本
│   ├── rust-toolchain.toml       固定 Rust 1.100.0 与两个 Android target
│   └── arke-android-bridge/
│       ├── src/lib.rs            JNI 导出
│       ├── src/catalog.rs        排序 / 筛选 / SearchService 封装 + 单测
│       ├── src/index.rs          全盘持久索引（IndexService 启动/状态/查询）+ 单测
│       ├── src/preview.rs        Markdown / 文本 → HTML
│       ├── src/formats.rs        Office / EPUB 封面 / 压缩包目录 HTML / 图片信息 / RAW 预览
│       └── src/archive.rs        压缩包路径列目录、后台解压（进度/取消）、取单文件（+ 单测）
├── scripts/build-rust.sh         交叉编译 .so 到 jniLibs
└── gradle/                       Gradle Wrapper + 版本目录
```

## 构建

环境要求：JDK 17+、Android SDK（platform 36、build-tools 36.1.0）、
NDK 27.3.13750724（只有重编 Rust 才需要）、Rust 1.100.0（`rust-toolchain.toml` 会自动切换）。

```bash
# 1) Android APK（默认使用已提交的 .so）
./gradlew :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
# 本次构建的调试包已复制到 dist/arke-android-0.9.0-debug.apk（dist/ 已加入 .gitignore，发布时上传到 Releases）
# Releases 页面：https://github.com/sslongxx/Arke-Android/releases

# 2) 只在改了 Rust 桥接层或升级了 Arke 版本时重编 .so
export ANDROID_HOME=/path/to/android-sdk   # 或设置 ANDROID_NDK_HOME
./scripts/build-rust.sh                     # 缺省编译 arm64-v8a 与 x86_64

# 3) 也可以让 Gradle 调脚本后一起打包
./gradlew :app:buildRust :app:assembleDebug
```

Rust 侧自测（在电脑上跑，不依赖 Android）：

```bash
cd rust && cargo test
```

安装到设备：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## 毛坯里能点什么

**浏览与排序**
- 启动后进入「存储位置」页，列出内部存储、可移除 SD 卡（如有）与应用专属目录。
- 首次进入看到「需要所有文件访问权限」卡片：点「去授权」跳到系统设置页打开开关；
  返回应用后自动刷新。未授权时点内部存储 / SD 卡会再次引导授权，不会崩溃。
- 应用专属目录 `Android/data/com.arke.android/files/Arke` 不需要权限，预置了 `欢迎使用.md`。
- 右上角 ⋮ → 「打开授权文件夹…」：调起系统目录选择器（SAF），授权后可浏览任意文件夹（读 + 写）。
- 顶部标题显示当前位置名称和完整路径；左侧返回上级，房子图标回到「存储位置」。
- 顶栏视图按钮：在「列表 ⇄ 网格」之间切换（照片视图下点它回到列表）；⋮ 菜单的「视图」里可任选 列表 / 网格 / 照片。
  - 网格：自适应列数的方形缩略图块，文件夹显示内部前 4 张图片的拼图，视频显示首帧，PDF 显示首页。
  - 照片：两列瀑布流，按修改时间所属月份分组（新月份在前），图片与视频按实际宽高比完整显示、不裁切。
  - 每个文件夹分别记住自己的视图与排序；没设过的文件夹沿用上级目录的设置。
- 右上角 ⋮：新建文件夹、打开授权文件夹、视图、显示隐藏文件、排序、重建全盘索引、回收站、关于。
  - 「排序」下选名称 / 修改时间 / 类型 / 大小；再点当前列翻转 ↑/↓；「文件夹与文件一起排序」切换是否把文件夹单独成块。

**搜索与筛选**
- 顶栏放大镜进入搜索页，或从「存储位置」页的「全盘搜索」卡片 / 放大镜进入：
  输入即筛选当前目录（`arke-core::filter::filter_by_query`）；打开「包含子文件夹」则递归搜索
  （本地路径走 Rust `SearchService`，SAF 走逐层遍历 + 内核匹配）。
- 搜索框下方第一排：`全盘搜索`、`包含子文件夹`，再接图片、文档、视频、音频、代码、压缩包、文件夹；
  点标签会往搜索框里加/删 `type:image` 这类词，也可以手输：
  `ext:pdf`、`size:>10mb`、`dm:today`、`file:`、`folder:`、`*.*`、`content:关键词`、`'精确` 等。
- 名称匹配：先按输入内容，找不到时回退到字母顺序/拼音（如 `bg` 能搜到 `报告.docx`）；
  当前目录筛选结果上方会显示「其中 N 项为近似匹配」。
- 递归搜索页上方显示「正在搜索 / 搜索完成 · 已扫描 N 项 · 命中 M 项」，读取失败的目录数、截断提示也会列出；
  命中列表显示文件名与相对路径，`content:` 命中附带第一行匹配文本；点文件直接预览/打开，点文件夹进入该目录并退出搜索。
- `content:` 内容搜索只对真实路径生效，SAF 目录会提示不支持；关掉「包含子文件夹」时界面也会提醒 `content:` 需要打开它。

**全盘搜索（持久索引）**
- 首次启动（或刚授予「所有文件访问」权限）后，后台开始遍历内部存储 / SD 卡，状态行显示「正在建立索引 · 已扫描 N 项」；
  建好后缓存到 `files/index/index.bin`，下次打开应用直接读出，不必重新扫描。
- 在「存储位置」页点「全盘搜索」卡片或右上角放大镜，搜索页默认打开 `全盘搜索`；在文件夹里则默认只筛选当前目录，
  可随时点 `全盘搜索` 标签切换。关闭 `全盘搜索` 后回到当前目录筛选 / 递归搜索。
- 输入即出结果，支持拼音首字母（如 `bg` → `报告.docx`）、模糊匹配和 `ext:` `size:` `dm:` `type:` `file:` `folder:` 条件；
  结果显示文件名与所在位置（如「内部存储/DCIM/Camera」），点文件直接预览，点文件夹进入该目录并退出搜索。
- 状态行显示已索引条目数和覆盖范围；右上角「重建索引」按钮（以及 ⋮ 菜单里的「重建全盘索引」）可手动后台重建。
- `content:` 不适用于全盘索引：搜索框里含 `content:` 时会提示改用「包含子文件夹」在当前文件夹里搜；
  SAF 授权目录不进入索引，仍用递归搜索。

**多选与文件操作**
- 长按任意文件或文件夹进入多选；顶栏变为「已选 N 项」，可全选、点选增减，返回键退出。
- 底部操作栏：复制、移动、重命名（多选时为批量重命名）、删除、分享（文件夹不能分享）、压缩（打成 zip）、属性（仅单选）。
- **批量重命名**：选中多项点「重命名」，可选「加序号」（前缀 + 起始序号 + 位数，可保留原扩展名）或「查找替换」
  （只替换文件名主体，扩展名不动），对话框实时预览新名字；与未选中项重名时自动加 ` (1)`。
- **属性**：单选点「属性」查看名称、位置、类型、大小、修改时间；文件流式计算 SHA-256（有进度、可关闭取消），
  文件夹统计包含项数与合计大小；文本可长按选择复制。
- 复制/移动后底部出现剪贴板栏，进入目标文件夹点「粘贴到此」。
  - 遇到同名项会弹窗询问（第几项 / 共几项）：**保留两者（自动加序号）/ 覆盖已有项目 / 跳过这一项 / 取消剩余操作**，
    可勾选「后续冲突都这样处理」；覆盖的是文件夹时会有红色警示。在同一目录里复制会自动加序号，不打扰。
  - 本机同卷移动/复制完成后，提示条带「撤销」：移动的会搬回原处，复制的会删掉新副本；
    移动本机→本机若同卷直接改名（瞬间完成，不复制数据）。
  - 操作中弹出进度框可取消；单项失败不会中断其余项，结果里汇总成功/跳过/失败数量与首条原因。
- 删除先进回收站（应用专属目录 `ArkeTrash`，记录原位置）；本机同卷直接改名秒移，跨卷（如 SD 卡）或 SAF 才复制，
  进度框会显示已复制 / 总大小 / 百分比（跨卷复制 2GB 需要复制一遍数据，耗时取决于卡的读取速度，不是卡坏了）。
  删除后提示条带「撤销」可立即还原（长按提示条停留约 10 秒）；确认框会说明可撤销/可还原。
- **压缩为 zip**：选中若干文件/文件夹 → 底部「压缩」→ 在当前文件夹生成 `名字.zip`（重名自动加序号）；
  进度框显示字节进度，可取消；完成后提示条带「撤销」可删掉刚生成的 zip。
- 右上角 ⋮ → 回收站：查看条目、还原到原位置、永久删除、清空。
- 未识别的格式点一下会提示，并给「用其他应用打开」；多选里的「分享」走系统分享面板。

**预览**
- `.md` / `.markdown` / `.txt`：Rust 渲染 HTML（编码识别、Markdown、代码高亮）。
- `.docx` 等 OOXML：Rust 解析为 HTML（标题、段落、列表、表格；xlsx 显示首张工作表；pptx 显示各页文字）。
- `.epub`：Rust 提取封面图，缩放查看。
- `.zip` / `.7z` / `.tar` / `.tar.gz`：进入独立的压缩包页面（不再整包读进内存），逐层进入压缩包内文件夹，
  看到文件数/文件夹数/解压后大小；点内部文件会先取到缓存再打开预览（最多 128 MB，可预览嵌套压缩包）；
  - 右上角「解压」：解到压缩包旁边的同名文件夹（重名加序号），对话框显示已解压 / 总大小 / 百分比与已写出文件数，可取消；
    已解压的文件会保留，安全路径、不覆盖已有文件、跳过链接等规则沿用 `arke-core::archive`。
  - 加密压缩包暂不支持输入密码；`.rar` / `tar.xz` / `tar.bz2` / `tar.zst` 在 Android 上缺外部工具，会给出说明。
  - SAF 来源的压缩包：小于 64 MB 可浏览目录，不支持解压/取内部文件（请先复制到本机目录）。
- 相机 RAW（`.cr2 .cr3 .nef .arw .dng .orf .rw2 .raf` 等 20 种）：读取文件内嵌的 JPEG 预览（最大 32 MB），
  按 RAW 的 EXIF 方向旋转，左下角显示尺寸、相机、镜头、曝光参数；没有嵌入预览时给出提示。
- `.svg`：作为静态图片加载到关闭脚本的 WebView 中显示（最多 8 MB），可滚动/缩放。
- 图片、视频、PDF、文件夹：列表 / 网格 / 照片里显示缩略图（视频首帧、PDF 首页、文件夹图片拼图）；预览页图片黑底可缩放（双指缩放/拖动、双击复位），左下角显示尺寸与相机摘要。
- `.pdf`：默认用「轻阅版」阅读器（设置 → PDF 阅读器可切回「Arke 原生」逐页翻页）。
  - 轻阅版：连续滚动，双指捏合缩放（16%–400%，松手保持），双击放大/复位；右侧快速滚动条拖动时气泡显示页码；
    顶栏悬浮胶囊有返回、文件名、页面总览、夜间（日间 → 智能反色 → 暗色）、更多（⋮）；底部胶囊是倍率滑块（12 档）
    与页码胶囊（点开跳页）；单击内容区隐藏/显示两条胶囊。
  - 「更多」面板：页面总览、跳页、添加/移除书签、书签列表（点一条跳过去、长按或垃圾桶删除、可起名）、适应宽度、
    阅读时常亮、锁定倍率、关闭文档。总览打开时暂停正文渲染，点击缩略图跳页并关闭；点击右上角「关闭」退出。
  - 阅读进度：每份文档记住上次页码与倍率，书签跟文档地址走；全部存在应用私有 SharedPreferences。
  - 夜间三档：日间；智能反色（灰阶像素反色、彩色内容保留）；暗色（仅压暗不反色）。
- 视频：系统播放器控件，自动播放；音频：播放/暂停按钮、进度条与时间。

## 已验证 / 未验证

- 已验证：`cargo test` 19 项通过（预览 5 项、格式 5 项、catalog 8 项、index 1 项：真实目录建索引、
  拼音 / 递归 / 隐藏项过滤、`ext:` 筛选、缓存文件写出、重启后加载并查询）；
  `scripts/build-rust.sh` 产出 arm64-v8a 与 x86_64 两个 `.so`（16 个 JNI 符号齐全）；
  `./gradlew :app:assembleDebug` 构建通过；APK 内确认打包两个 ABI 的动态库、
  `MANAGE_EXTERNAL_STORAGE`、`READ/WRITE_EXTERNAL_STORAGE`（maxSdkVersion 29）与 FileProvider，并核对了 dex 中 16 个 native 方法描述符。
- 历史版本（0.0.1–0.1.0）已经由用户在自己的真机上运行过；0.2.0 的权限与基本浏览已确认正常；
  0.3.0 的全盘索引已在真机上确认（存储位置页显示「已索引 6914 项」，覆盖内部存储与存储卡）。
- 0.4.1 修复了 `Thumbnails.decode` 与 `imageRatio` 中 `inJustDecodeBounds` 的误判（该误判会让所有图片预览和缩略图
  直接报「无法解码」）；同时增加 Android 9+ 的 `ImageDecoder` 兜底（HEIC/AVIF 等 BitmapFactory 解不了的格式）。
- 0.4.0/0.4.1 新增的视图切换、照片分组、缩略图（视频/PDF/文件夹）与文件夹记忆**尚未实机走查**；
  如果缩略图缺失、卡顿、图片仍打不开或视图记忆不对，优先看 `adb logcat`。
- 0.5.4 的轻阅版 PDF 阅读器（含手势、总览、书签、夜间、设置切换）**尚未实机走查**；
  目前仅完成 Kotlin 编译与 APK 打包验证。移植时**未包含**轻阅的 PDF 内部链接解析跳页（`PdfObjects`/`PdfLinks`）。
- 0.5.4 重做了底部倍率胶囊：去掉 Material 默认滑块与刻度圆点，改为「− / 细轨道滑块 / ＋ / 百分比 / 分隔线 / 页码胶囊」，
  轨道与滑块只用强调色，点按和拖动都吸附到最近的倍率档位。
- 0.5.4 修复轻阅版 PDF 报「File descriptor not seekable」：根因是 `LaunchedEffect(docKey, pdfView)` 在
  `pdfView` 从 null 变成视图时重启，同一文档被打开两次，第二次 `resetDocument()` 关掉了第一次的 fd。
  现在同一视图只打开一次，每次打开任务使用 `dup` 出来的独立 fd 并校验代次，过期任务直接丢弃；
  SAF 文档仍先流式复制到缓存再打开（临时文件随机命名，避免并发覆盖）。准备期间显示「正在准备文档…」。
  同时去掉错误提示里重复的「无法打开 PDF：」前缀。用户真机确认已修复。
- 0.6.0 的操作可靠性（同卷秒移、撤销、冲突询问、批量重命名、属性页）**尚未实机走查**；目前仅完成 Kotlin 编译与 APK 打包验证。
- 0.7.0 的压缩包逐层浏览 / 内部文件预览 / 解压（后台进度与取消）/ 压缩为 zip、RAW 内嵌预览、SVG 预览**尚未实机走查**；
  Rust 侧 `cargo test` 21 项通过（新增压缩包按路径列目录、后台解压、取单文件 2 项），
  `scripts/build-rust.sh` 重新产出两个 ABI 的 `.so`（24 个 JNI 符号），Kotlin 编译与 APK 打包验证通过。
- 0.8.0 的标签页、双栏、书签与最近、路径跳转、搜索高亮/历史/结果显示路径**尚未实机走查**；
  本轮只改 Kotlin 层（Rust 未改），Kotlin 编译与 APK 打包验证通过。
- 0.9.0 的外观对齐（主题模式 / 10 种强调色 / 彩色文件图标 / 线框图标 / 对话框与卡片规范 / 轻阅阅读器主题适配）**尚未实机走查**；
  本轮只改 Kotlin 与资源层（Rust 未改），Kotlin 编译与 APK 打包验证通过，241 个图标资源随 APK 打包。
  图标由脚本（`gen_icons.py`，未纳入仓库）从上游 `crates/ui/assets` 的 SVG 模板按 OKLCH 规则生成，
  覆盖常用文件类型与界面图标，并非上游全部图标一一对应。

## 已知限制 / 后续里程碑

**已经承认的毛坯差距（0.8.0）**
- 全盘索引只覆盖本地卷（授权后的内部存储 / 可移除卷；未授权时只有应用专属目录），SAF 授权目录不进入索引；
  索引里只有名称、大小、修改时间和类型，不支持 `content:`，一次最多列 300 条，最多收录 30 万项，
  并跳过 `node_modules` / `.git` / `target` 这类构建目录。
- 索引更新依赖 arke-core 的目录监听（Android 上为 inotify）和每次启动时的后台增量刷新；如果外部改动没被监听到，
  可点「重建索引」。索引缓存位于应用私有目录，卸载应用会清空。
- 递归搜索：结果最多列出 500 条、扫描上限 20 万项；隐藏项是在结果里滤掉的（隐藏目录仍会被遍历）；
  SAF 目录没有模糊评分排序（按层级 BFS 顺序）、不支持 `content:`。
- 视图：只有列表 / 网格 / 照片三种，没有原版的图标大小调节、分栏视图、详细信息列自定义与多列排序；
  照片视图固定按月分组（按修改时间倒序），不跟随当前排序字段；缩略图只有内存缓存（进程退出后重新解码），
  文件夹拼图只取前 4 张图片；加密 PDF 或没有关键帧的视频只能显示占位图标。
- 每文件夹记忆只保存视图与排序，不保存“显示隐藏文件”等其它开关；SAF 目录按授权树分段继承。
- 标签页标题显示该标签第一栏的位置；同时打开很多标签时标签条横向滚动。双栏时两个栏共用顶部搜索/底部操作栏，操作对象是当前活动栏；
  两栏可以各自保留选中项，但底部选区栏只显示活动栏的选中。双栏的两个栏只在同一标签页内配对，不能跨标签页复制。
- 书签与最近只记录目录（不记录文件/存储位置页）；SAF 书签依赖持久授权，授权失效后提示位置已不存在；最近最多 30 条、搜索历史最多 20 条。
  路径跳转只支持本机真实路径与相对本机当前目录的路径，不支持直接输入 `content://` URI。
- 搜索高亮只按关键词字面子串（忽略大小写）标色，不覆盖拼音/模糊命中的位置；`ext:` 等条件词不做高亮。
- 轻阅版 PDF 阅读器：未移植内部链接跳页（目录/交叉引用点击跳转）；页位图缓存只在内存（进程退出后重新渲染），
  不支持 PDF 文本搜索/选择/复制，不支持横向翻页或双页模式；SAF 来源的 PDF 会复制一份到应用缓存再打开；
  书签与阅读进度按文档地址（本机路径 / SAF URI）保存，文件移动后会丢失。
- 当前目录筛选每次输入都重跑 `filter_by_query`，超大目录（十万级）可能有几十毫秒延迟；`content:` 只在递归搜索生效。
- 撤销只保留最近一次操作（新操作或提示条消失后清空），没有重做；批量重命名、回收站页内的还原/清空不可撤销；
  没有任务暂停/恢复与暂存架。未接入 MediaStore 系统回收站（仅媒体文件且每家 ROM 行为不同）。
- 属性页的 SHA-256 对大文件较慢（按 64 KB 流式读取，可关闭对话框取消）；文件夹统计会逐层遍历，大目录较慢。
  批量重命名的查找替换只作用于文件名主体，不支持正则与大小写选项。
- EPUB 只显示封面，正文阅读未做；`.rar` / `tar.xz` / `tar.bz2` / `tar.zst` 在 Android 上缺外部工具，不能浏览也不能解压；
  加密压缩包不能输入密码；压缩包内浏览最多列 2 万项，内部文件预览上限 128 MB；SAF 压缩包超过 64 MB 不能浏览、不能解压。
- 压缩只支持 zip，不支持 7z/加密/分卷；压缩中取消会删掉半成品；压缩包外没有「解压到…」自选目标文件夹（固定解到压缩包旁的同名文件夹）。
- 压缩包浏览是新的 Compose 列表，文本 / Office 仍是 WebView 渲染；大文件整页渲染上限 64 MB。
- 旧版 Office（.doc/.xls/.ppt）不读；RAW 只显示内嵌预览，不是解码原始数据；RAW 与 SVG 暂无缩略图；SVG 预览为白底、不支持交互与动画脚本。
- 相机 RAW 预览只支持本机路径（SAF 需先复制到本机目录）。
- 其他应用的 `Android/data`、`Android/obb` 受系统限制，即使有所有文件访问也读不到。
- 回收站放在应用专属目录，卸载应用即清空；还原要求原父目录仍存在（SAF 原目录被删会还原失败）。

0.9.0 外观相关限制：主题只提供浅色 / 深色与 10 种预设强调色，暂不支持自定义强调色或自定义字体；
图标按扩展名查表，未知扩展名用通用图标 + 扩展名字母徽标；PDF 阅读器的「夜间模式」仍只控制 PDF 页面滤镜，
界面配色会自动切到 Arke 深色语义色，但不会改写应用本身的主题模式；轻阅总览页与快速滚动条用原生 Canvas 绘制，
颜色通过主题参数注入而非 Compose 语义色。

**建议的后续顺序（0.10.0 起）**
1. **文本/代码编辑**：就地保存、编码检测与切换、撤销重做、查找替换、行号，复用 `arke-formats::highlight`。
2. **压缩包深度**：RAR / tar.xz / bz2 / zst、密码输入、解压到自选目录、zip 内增删改名。
3. **网络位置**：复用 `arke-remote` 接入 SFTP / WebDAV / FTP。
4. **预览与系统打磨**：EPUB 正文、旧版 Office、RAW 缩略图、SAF 目录纳入全盘索引、多语言/Kotlin 单测。

## 许可

- 上游 Arke 及其 crate 采用 **AGPL-3.0**；本工程复用了其代码，并从其界面素材与设计规范派生了图标与主题，
  整体以 **AGPL-3.0** 分发。许可证全文见根目录 [LICENSE](LICENSE)，原版与修改说明见 [NOTICE](NOTICE)。
- 轻阅版 PDF 阅读器移植自 [sslongxx/qingyue](https://github.com/sslongxx/qingyue)（**MIT**），
  保留其版权与许可声明，详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
- 应用内暂未内置第三方许可清单页，正式发布前需补上。
- `MANAGE_EXTERNAL_STORAGE` 权限较敏感：上架 Google Play 需提交用途说明并申请豁免；
  不打算上架或仅在侧载分发则不受该政策限制。
