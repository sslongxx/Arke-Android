# AAA奶蛙管理器

[![License: AGPL-3.0-only](https://img.shields.io/badge/license-AGPL--3.0--only-c2410c)](LICENSE)
[![Latest release](https://img.shields.io/github/v/release/sslongxx/LxManager)](https://github.com/sslongxx/LxManager/releases)
[![CI](https://github.com/sslongxx/LxManager/actions/workflows/ci.yml/badge.svg)](https://github.com/sslongxx/LxManager/actions/workflows/ci.yml)
[![Android](https://img.shields.io/badge/Android-8.0%2B-3ddc84)](https://developer.android.com)

简体中文 | [English](README.en.md)

AAA奶蛙管理器（仓库 `LxManager`，曾用名「LX管理器」）是桌面文件管理器 [Arke](https://github.com/Koimsurai/Arke) 的非官方 Android 移植版本。界面使用 Kotlin 与 Jetpack Compose 重写；排序、筛选、搜索、持久索引、压缩包处理、文本渲染、远程访问等核心能力复用上游 Rust crate（`arke-core`、`arke-formats`、`arke-remote`），由 `rust/arke-android-bridge` 以 JNI 形式链接到应用中。

- 当前版本：**0.18.3**（versionCode 36）
- 系统要求：Android 8.0（API 26）及以上
- 处理器架构：arm64-v8a、x86_64
- 安装包：[Releases](https://github.com/sslongxx/LxManager/releases)
- 许可协议：AGPL-3.0-only

本项目与 Arke 官方无关，是社区维护的非官方移植项目。

## 目录

- [功能](#功能)
- [技术架构](#技术架构)
- [构建](#构建)
- [兼容性与权限](#兼容性与权限)
- [已知限制](#已知限制)
- [路线图](#路线图)
- [相关文档](#相关文档)
- [许可与致谢](#许可与致谢)

## 功能

### 浏览与组织

- 存储位置首页列出内部存储、可移除 SD 卡 / U 盘、应用专属目录和已保存的网络位置；支持通过 SAF 打开已授权的文件夹。
- 本机路径、SAF 文档与网络位置统一封装在 `StorageNode` 抽象之后，浏览、搜索、预览和文件操作使用同一套入口。
- 支持多标签页与双栏浏览。窄屏上下分栏，宽度 600dp 及以上左右分栏；两栏可独立导航、搜索和多选，并支持复制或移动到另一栏。双栏时每一栏左上角都有返回键，点击任意一栏的空白、栏头或滑动列表都会切换到该栏。平板可在设置开启「平板默认双栏」（默认关闭），手动切换后由会话记住。
- 多选支持长按进入、单击切换与左滑范围选择：选择状态下在列表 / 网格 / 照片视图的条目上向左滑动，会从上次选中的条目一路多选到当前条目。
- 收藏置顶：多选后点「置顶」，或在「更多」菜单里收藏当前文件夹；置顶项始终排在列表最前并带图钉（照片视图单独成组），「存储位置」首页显示「收藏置顶」快捷条，可一键打开或取消置顶。
- 暂存架：跨目录收集待处理的文件与文件夹，不移动原文件；多选后点「暂存」，在「更多 → 暂存架」或工具栏里打开底部面板，可「复制到此 / 移动到此」、逐项移除或清空，点条目可直接定位。
- 提供列表、网格、照片三种视图。照片视图按月分组并保持原始比例；列表和网格默认显示缩略图，可在设置关闭。
- 每个文件夹独立记忆视图模式与排序方式，未单独设置的文件夹继承上级设置。
- 支持书签、最近访问（最多 30 条）、隐藏文件开关与路径跳转。路径跳转接受绝对路径、`内部存储/…`、卷名、相对路径，以及 `sftp://`、`https://`、`http://`、`ftp://` 地址。
- 标签页、每栏位置栈、选中项、双栏状态和隐藏文件开关会持续保存，进程被系统回收后可恢复。
- 检测 SD 卡 / U 盘的插入与移除（Android 11+ 使用 `StorageManager` 卷回调，低版本使用广播），自动刷新位置页，并安全退出已失效的目录或预览。
- 回到前台时检查存储权限；权限被收回后，受影响的位置自动退回到存储位置首页，并清理失效的剪贴板与预览状态。

### 界面与设置

- 顶栏为 48dp 紧凑布局：单栏时左上角是「返回上一级」箭头（多选时变为关闭），中间是文件夹名称与路径两行小字，右侧是工具栏与「更多」；双栏时每栏头部自带返回键与名称路径，顶栏收为 40dp 只留工具栏。标签条与双栏标题条同步收紧高度。
- 配色、字体规则、圆角与界面图标沿用原版 Arke：frame / paper / overlay 三层底色、强调色选中淡底、彩色文件类型图标与线框界面图标；设置内可选浅色 / 深色 / 深灰 / 跟随系统主题与 10 种强调色。应用启动图标与内置默认背景图为自备图片。
- 背景图：默认使用内置背景图；也可在设置 → 外观里换成自己的图片（复制到应用私有目录，不上传），铺在文件列表区域并叠加纸色遮罩；遮罩分明显 / 适中 / 柔和三档，可随时更换或恢复默认。
- 界面字号提供小（85%）、标准（100%）、大（115%）、特大（130%）四档，只缩放文字并叠加在系统字体大小之上；列表密度提供紧凑 / 标准 / 舒适三档，调整列表行高、图标大小与网格列宽；列表与网格的缩略图可关闭，默认视图可选列表 / 网格 / 照片。
- 顶栏工具栏可自定义：在设置 → 浏览 → 顶栏工具栏里勾选最多 4 个按钮（默认搜索、书签与最近、回到存储位置、刷新；可选新建文件夹、跳转路径、双栏模式、隐藏文件、排序、任务、回收站、设置）；「更多」始终保留，菜单包含新建标签页、新建文件夹、跳转路径、回到存储位置、添加书签、固定到桌面、刷新、双栏模式、关闭当前标签页、视图、显示隐藏文件、排序，以及任务 / 回收站 / 设置。
- 默认视图、缩略图开关、平板默认双栏、工具栏按钮、全盘索引重建、授权文件夹（SAF）、网络位置管理与关于 / 更新说明收进设置页；显示隐藏文件在菜单与设置页两处都可切换。
- 宽屏（≥ 720dp，如平板横屏与折叠屏展开）的设置页采用左侧分组导航（外观 / 浏览 / 工具 / 关于）+ 右侧内容；窄屏保持单列滚动。

### 搜索与筛选

- 当前目录筛选复用 `arke-core::filter`，支持 `ext:`、`size:`、`dm:`、`type:`、`file:`、`folder:` 条件以及 `*`、`?` 通配符；名称匹配依次尝试字面、拼音首字母与模糊匹配。
- 本机目录使用 `SearchService` 递归搜索，支持按 `content:` 搜索文件内容；SAF 目录与网络位置逐层遍历后按名称匹配。
- 内部存储与可移除卷可建立持久索引，索引保存在应用私有目录，启动后通过 mmap 读取并增量刷新。搜索页支持即输即搜，并可手动重建索引。
- 后台索引由 WorkManager 调度：开始扫描时启动一次性保活任务，另有每 12 小时一次的定期刷新。
- 搜索结果支持关键词高亮、最近搜索（最多 20 条）和类型筛选。

### 文件操作

- 支持新建文件夹、重命名、批量重命名（序号 / 查找替换，实时预览）、复制、移动、移入回收站、分享、用其他应用打开、属性查看（SHA-256、文件夹统计）以及压缩为 zip。
- 自建回收站支持还原、永久删除和清空。删除、重命名、新建、粘贴和压缩操作可撤销最近一次。
- 复制、移动、删除、压缩和解压统一进入应用级串行任务队列，由 `dataSync` 前台服务保活；通知栏显示进度并支持取消，任务面板可查看进行中和最近的任务。
- 遇到同名文件时逐项询问保留两者、覆盖或跳过，可勾选应用到后续所有冲突。
- 跨目录粘贴前会检查目标是否位于源文件夹内部，避免将文件夹粘贴到自身。
- 网络位置支持新建文件夹、重命名、永久删除、同服务器改名、跨位置复制与移动、压缩上传和文本保存。远程删除不进入回收站，删除前会单独确认。

### 文本与代码编辑

- 文本、Markdown、配置、网页和常见源码（`FileKind.TEXT`，覆盖 80 余种扩展名及无扩展名文件）可直接进入编辑模式。
- 本机文件先写入同目录临时文件再替换原文件；SAF 文件通过输出流覆盖；网络位置在关闭输出流时整份上传。
- 自动识别 UTF-8、UTF-8 BOM、UTF-16 LE / BE（含无 BOM）与 GB18030，可在顶栏切换保存编码并保留 BOM 设置。二进制文件会被拒绝编辑。
- 编辑器提供行号、等宽字体、语法高亮（注释、字符串、数字、关键字四类）、光标行列、已修改标记和未保存退出确认；可切换自动换行（偏好持久保存），关闭时按逻辑行换行并显示逻辑行号。
- 支持撤销 / 重做与查找 / 替换：连续输入、连续退格和前向删除在 800 ms 内合并为一步，最多保留 100 步、40 万字符；查找支持区分大小写、纯文本或正则（`.*` 开关）、上一处 / 下一处、替换当前和全部替换；正则替换支持 `$1` 分组引用，非法正则、错误分组引用或匹配超时都会提示；全部替换在后台计算并检测文本是否变化。
- 支持自动缩进（回车继承当前行缩进，`{`、`(`、`[` 后自动加一级，右侧已有对应右括号时把右括号放到下一行）、括号与引号配对（输入右括号 / 引号时跳过已有配对，选中文本后输入左括号会包裹选区）、Tab 插入一级缩进，多行选区按行缩进。
- 只读文件以只读模式打开，可选中复制但不能修改。超过 4 MB 的文件不进入编辑器；超过 12 万字符或 4000 个分词时关闭语法高亮，仍可编辑。

### 预览与阅读

| 类型 | 说明 |
| --- | --- |
| 文本 / Markdown / 代码 | Markdown 按块解析；其余文本保留换行并按扩展名高亮，由 Rust 渲染为 HTML 后在禁用脚本与文件访问的 WebView 中显示 |
| Office（OOXML） | docx / docm、xlsx / xlsm、pptx / pptm 转换为 HTML 预览；旧版二进制格式只显示说明 |
| EPUB | 读取并缩放显示封面图 |
| 图片 | 采样解码并处理 EXIF 方向，支持双指缩放、拖动和双击复位，底部显示尺寸与相机信息 |
| RAW | 支持 CR2、CR3、NEF、ARW、DNG、ORF、RW2、RAF 等 20 种格式，显示内嵌 JPEG 预览与拍摄信息 |
| SVG | 在禁用脚本的 WebView 中静态渲染 |
| 音频 / 视频 | 系统 `VideoView` 自动播放；`MediaPlayer` 支持播放、暂停与进度控制 |
| 压缩包 | 支持逐层浏览、预览内部文件、整包解压与 zip 包内编辑，详见下文 |
| PDF | 内置「轻阅版」阅读器（移植自 [sslongxx/qingyue](https://github.com/sslongxx/qingyue)，MIT），支持连续滚动、16%–400% 双指缩放、双击缩放、页面总览、跳页、书签、快速滚动条、三档夜间模式、适应宽度、锁定倍率与阅读常亮；可在设置中切回 Arke 原生逐页预览 |
| 网络位置 | 远程文件按需下载到本机缓存（按大小与修改时间复用），再交给对应预览器；音视频、分享和「用其他应用打开」使用缓存副本的 FileProvider 地址 |

### 压缩包

- 支持浏览与解压 zip、7z、tar、tar.gz、tar.xz、tar.bz2、tar.zst、RAR4 / RAR5，以及 zip、7z、RAR 分卷。分卷会在同目录自动补齐（`.zip.001`、`.part1.rar`、`.rar + .r00` 等），并从解压文件夹名中去掉分卷编号。
- 格式识别先检查文件头，再回退到扩展名。
- 加密 zip（ZipCrypto / AES）和 7z（含头部加密）在需要时弹出密码框，输错可重试；密码仅保存在当前压缩包页面，不落盘。加密 RAR 与 RAR7 新压缩算法暂不支持，会给出明确提示。
- 解压默认在压缩包所在目录创建同名文件夹；「解压到…」可通过应用内文件夹选择器指定其他本机目录，并在该目录下创建同名子文件夹。解压任务支持后台运行、进度通知与取消。
- zip 包内可新建文件夹、添加文件（支持多选）、重命名和删除。修改采用整包原子重写：未改动条目按原始字节拷贝，写入临时文件并读回校验后替换原包，失败或取消不会损坏原包。
- 性能与上游对齐并针对手机收紧：zip 解压按设备可用核心数并行（并发安全由 `arke-core` 判定）；最近列过目录的压缩包目录树在内存中缓存 3 份（合计上限 30 万条，按路径、大小与修改时间识别，包内修改后失效），再次预览或取包内文件不重读压缩包；解压与取单文件使用 256 KB 缓冲，读取压缩 tar 时再套一层 64 KB 缓冲。
- 压缩 zip 时先按扩展名跳过已压缩格式，其余文件取开头 64 KB 用最快档试压，节省不足 5% 时直接存储；输出缓冲 128 KB，进度每 512 KB 汇报一次。
- 浏览上限为 20,000 项；内部文件预览上限为 128 MB；SAF 压缩包不超过 64 MB 时以 256 KB 缓冲流式复制到缓存后只读浏览（不把整包读进内存）；网络位置上的压缩包同样先取到本机缓存只读浏览。
- 所有解码器均为纯 Rust 实现，不依赖外部命令行工具或其他应用。

### 网络位置

- 支持 SFTP（密码登录）、WebDAV（HTTPS / HTTP）和 FTP。连接配置包含名称、协议、主机、端口、用户名、密码和起始文件夹。
- 可在「设置 → 工具 → 网络位置」中添加、编辑和删除连接；存储位置首页同样列出已保存的连接与「添加网络位置」入口。
- 首次连接 SFTP 时确认主机指纹；指纹发生变化时以危险提示要求再次确认，写入后将记录保存在 `files/remote/known_hosts`。
- FTP 与 WebDAV HTTP 为明文传输，首次连接前需要二次确认，确认后该连接不再重复提示。
- 勾选「记住密码」时，密码使用 Android Keystore 中的 AES-256-GCM 密钥加密保存；不勾选则只在本次会话内保留。
- 应用仅在用户主动打开网络位置时访问网络，没有后台上传或其他联网行为。

### 系统集成

- 其他应用分享文件、多文件或纯文本时可以选择 Arke，内容保存到 `下载/Arke`（未获得存储权限时保存到应用专属目录），并由任务中心处理。
- 可设为系统「打开方式」：支持预览的类型直接打开；不支持的类型中，`content://` 会保存到接收目录，`file://` 会定位到所在文件夹。
- 可将本机文件夹固定为桌面快捷方式，点击后直接进入对应目录。

## 技术架构

```
app/src/main/java/com/arke/android/
  MainActivity.kt            单 Activity：Intent 路由、权限复查、会话保存
  ui/                        界面层（Jetpack Compose）
    browser/                 浏览页：标签 / 双栏、导航、选择、菜单、搜索、网络位置流程
    preview/                 预览分派与文档、图片、音视频、RAW / SVG、压缩包预览
    preview/pdf/             轻阅版 PDF 阅读器
    editor/                  文本 / 代码编辑器、行号、语法高亮、查找替换
    settings/ theme/ icons/  trash/ tasks/
  core/
    storage/                 StorageNode（本地 / SAF / RemoteNode）、卷枚举与热插拔、回收站
    remote/                  网络位置 URL 工具、连接存储与 Keystore 加密、原生调用封装
    files/                   文件名与类型、搜索词解析、批量重命名、ZipCreator、
                             文本编解码、语法分词、查找替换、撤销重做
    prefs/                   设置、每文件夹视图记忆、书签、最近访问、会话
    index/ media/ intent/ task/  后台索引、缩略图、系统入口、任务中心
  nativebridge/              ArkeNative（JNI 封装与 JSON 解析）、NativeModels

rust/arke-android-bridge/
  src/lib.rs                 JNI 导出（共 38 个符号）
  src/catalog.rs             排序、筛选、搜索
  src/index.rs               全盘持久索引
  src/preview.rs             文本 / 代码预览 HTML
  src/editor.rs              编辑器语法高亮分词（UTF-16 下标）
  src/formats.rs             Office / EPUB 封面 / 压缩包目录 HTML / 图片信息 / RAW
  src/archive.rs             压缩包列目录、解压、单文件读取、zip 包内修改
  src/archive/extra.rs       tar.xz / bz2 / zst 与 RAR4 / RAR5 解码、分卷
  src/remote.rs              网络位置会话、WebDAV / FTP 传输、known_hosts、错误码

上游依赖（cargo git，固定 rev 5336b7c2c0c8b4e9ecea9019e949df6c61feb747）：
  arke-core、arke-formats、arke-remote
```

- Kotlin 与 Rust 之间通过 38 个 JNI 函数通信，返回 JSON 字符串；错误以稳定错误码和中文文案区分。
- 搜索采用快照轮询：Rust 后台线程遍历目录并写入快照，Kotlin 每 120 ms 读取一次，通过 `generation` 丢弃过期结果，避免在 JNI 回调线程中跨线程调用 Java。
- 主题与图标依据上游 `crates/ui/assets`、`crates/ui/src/theme.rs`、`file_art.rs`、`crates/core/src/file_look.rs` 的设计规范转换而来（SVG 转为 Android VectorDrawable），未复制上游 Rust 界面源码。
- 两个 ABI 的预编译库 `libarke_android.so` 已提交在 `app/src/main/jniLibs/`，仅构建 APK 时不需要安装 Rust 与 NDK。

## 构建

### 环境要求

- JDK 17 及以上
- Android SDK：platform 36、build-tools 36.1.0
- 仅重新编译 Rust 时需要：Android NDK 27.3.13750724、Rust 1.100.0（`rust/rust-toolchain.toml` 会自动切换）

### 构建调试包

```bash
./gradlew :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

### 构建正式签名包

正式签名配置从仓库根目录的 `keystore.properties` 读取（该文件与密钥库均不纳入版本控制），也可以通过环境变量提供：

```properties
storeFile=keystore/arke-release.p12
storePassword=...
keyAlias=Arke Android Key
keyPassword=...
```

对应的环境变量为 `ARKE_KEYSTORE_FILE`、`ARKE_KEYSTORE_PASSWORD`、`ARKE_KEY_ALIAS`、`ARKE_KEY_PASSWORD`，优先级高于 `keystore.properties`。

```bash
./gradlew :app:assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
```

没有提供签名配置时，`assembleRelease` 仍然可以完成编译，但产物为未签名包。正式密钥由项目维护者保管，当前密钥库使用 PKCS12、RSA 4096 位、别名 `Arke Android Key`，同一张证书同时输出 v1（JAR）+ v2 + v3 签名。调试签名与正式签名不同，已安装调试版的设备需要先卸载才能安装正式签名包。

### 重新编译 Rust 桥接层

```bash
export ANDROID_HOME=/path/to/android-sdk
export ANDROID_NDK_HOME=/path/to/android-ndk
./scripts/build-rust.sh              # 默认编译 arm64-v8a 与 x86_64
# 或通过 Gradle 调用：
./gradlew :app:buildRust :app:assembleDebug
```

编译产物会覆盖 `app/src/main/jniLibs/{arm64-v8a,x86_64}/libarke_android.so`。

### 单元测试

```bash
./gradlew :app:testDebugUnitTest     # Kotlin 117 项
cd rust && cargo test                # Rust 36 项（不依赖 Android）
```

### 安装到设备

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
```

### 升级上游 Arke

修改 `rust/Cargo.toml` 中的 `rev`，执行 `./scripts/build-rust.sh` 重新交叉编译；`cd rust && cargo test` 通过后再构建 APK。若上游修改了公开接口，需要同步调整 `rust/arke-android-bridge` 中的封装。

## 兼容性与权限

| 项目 | 值 |
| --- | --- |
| 最低系统版本 | Android 8.0（API 26） |
| 目标系统版本 | Android 16（API 36） |
| 应用包名 | `com.lx.manager` |
| 当前版本 | 0.18.3（versionCode 36） |
| 旧版升级 | 0.17.0 起包名改为 `com.lx.manager`，需先卸载 0.16.1 及更早版本；0.17.0 / 0.18.0 可直接覆盖安装 |
| 支持架构 | arm64-v8a、x86_64 |

- **升级说明**：0.17.0 起应用名曾改为「LX管理器」，0.18.1 起改为「AAA奶蛙管理器」（仓库名 `LxManager` 与包名 `com.lx.manager` 保持不变，0.17.0 / 0.18.0 可直接覆盖安装）；0.16.1 及更早版本使用旧包名 `com.arke.android`，与当前版本不是同一个应用，需先卸载再安装（旧数据、设置与回收站不会迁移）。
- **存储权限**：Android 11 及以上使用「所有文件访问」权限（`MANAGE_EXTERNAL_STORAGE`），由用户在系统设置页开启；Android 8–10 申请 `READ_EXTERNAL_STORAGE` 与 `WRITE_EXTERNAL_STORAGE`。未授予时仍可使用应用专属目录，或通过 SAF 授权单个文件夹。
- **网络权限**：0.13.0 起声明 `INTERNET`，仅在用户添加并打开 SFTP / WebDAV / FTP 连接时使用。本机与 SAF 的浏览、预览、压缩和后台任务不访问网络。WorkManager 的清单合并会附带 `ACCESS_NETWORK_STATE`、`WAKE_LOCK` 和 `RECEIVE_BOOT_COMPLETED`。
- **前台服务与通知**：复制、移动、删除、压缩、解压等长任务使用 `dataSync` 前台服务，并在通知栏显示进度；Android 13 及以上需要通知权限。
- **数据存储**：设置、书签、最近访问、搜索历史、会话、索引、缩略图缓存和回收站均保存在应用私有目录，卸载后清除。网络位置连接配置保存在 SharedPreferences `arke_remotes`，记住的密码经 Android Keystore 加密后保存在 `arke_remote_secrets`，主机指纹保存在 `files/remote/known_hosts`，下载缓存在 `cache/remote`。

## 已知限制

### 界面与显示

- 界面字号只缩放文字，图标与列表间距保持不变；在特大（130%）下少数固定高度的栏位文字会以省略号截断。
- 列表密度与界面字号不影响预览页中的图片、PDF 与视频显示尺寸。

### 网络位置

- 仅支持 SFTP（密码登录）、WebDAV（HTTPS / HTTP）和 FTP；不支持 SMB、FTPS、SFTP 密钥登录和云盘。
- 目录与文件操作逐项同步调用原生层，大目录或大文件耗时较长；单文件上传 / 下载期间不能取消，任务进度只按文件粒度汇报，不支持断点续传。
- 远程删除为永久删除，不进入回收站；远程压缩包只读，解压或修改前需先下载到本机；远程文本保存为整份上传；远程搜索按名称匹配。
- 下载缓存位于 `cache/remote`，目前没有界面清理入口。

### 搜索与索引

- 全盘索引仅覆盖本地卷，SAF 目录与网络位置不进入索引；索引保存名称、大小、时间和类型，不支持 `content:` 内容搜索。
- 单次索引最多收录 30 万项，并跳过常见构建目录；递归搜索最多返回 500 条，扫描上限 20 万项。
- 目录筛选在十万级目录下可能有延迟；SAF 与网络位置没有模糊排序和内容搜索。

### 文本编辑

- 查找替换不做全文命中高亮；正则单次匹配超过 600 ms 会中止，最多返回 2000 条命中。
- 不支持多标签编辑和十六进制编辑。
- 撤销 / 重做仅在当前编辑页面内有效（最多 100 步、40 万字符），关闭页面即清空。
- 超过 4 MB 的文件不进入编辑器；超过 12 万字符或 4000 个分词时关闭语法高亮。
- 不支持 Big5、Shift-JIS 等旧代码页，这类文件会被判定为无法识别；编辑内容不参与会话恢复，进程被回收时未保存的修改会丢失。
- 本机保存依赖同目录临时文件替换，个别只读挂载点会退化为直接写回；SAF 不具备原子替换能力。

### 预览

- EPUB 仅显示封面；旧版 Office（.doc / .xls / .ppt）不解析；RAW 仅显示内嵌预览；SVG 不支持交互与动画。
- 轻阅版 PDF 阅读器未移植内部链接跳页，不支持文本搜索、选择和复制；页位图仅做内存缓存；SAF 文档会先复制到缓存；书签与阅读进度按文档地址保存，移动文件后失效。
- 大文件整页渲染上限为 64 MB。

### 压缩包

- 创建压缩包仅支持 zip：按扩展名与样本试压自动选择存储或默认级别 DEFLATE，不能手动选择压缩级别，不支持加密与分卷创建；不支持 7z 与 tar 系列创建。
- 不支持加密 RAR、RAR7 新压缩算法和部分 RAR4 VM 过滤器。
- 包内编辑仅支持 zip，且为整包重写，大包耗时与临时空间翻倍；不支持 7z / tar / RAR 修改、包内文件编辑回写、任意路径移动、增量更新和编辑撤销。
- 不支持压缩包内搜索、图片缩略图和勾选部分解压；解压遇到同名文件统一跳过，不提供覆盖或重命名选项。
- 流式压缩包（tar 系列、RAR）仍在读完目录后才显示列表，没有边读边显示；RAR 取单个文件时解码库会先把整条目解到内存，超大条目预览可能占用较多内存。
- SAF 压缩包超过 64 MB 时不能直接浏览或解压；网络位置上的压缩包不能直接解压或修改。

### 任务与系统集成

- 界面暂不支持新建空白文件（底层节点接口已具备创建能力）。
- 后台任务串行执行；应用被强制结束或系统杀进程后不会续跑，下次启动只提示中断的任务。
- 等待同名冲突回答期间，任务会一直占用队列。
- 卷监听仅在应用进程存活时有效；Android 8–10 上可移除卷统一显示为「可移除存储」。
- 仅支持将本机文件夹固定到桌面，SAF 文件夹不支持；桌面是否弹出确认框取决于启动器。
- 「用 Arke 打开」只直接预览内置支持的类型；外部目录 URI（`vnd.android.document/directory`）暂不支持直接打开。
- 会话只恢复标签页、路径、选中项、双栏和隐藏文件开关，不恢复搜索状态、弹窗和预览页。
- 权限回收在回到前台或重新打开时检查；如果系统直接结束进程，以重启后的状态为准。
- 后台索引受省电模式和 Doze 影响可能延后。
- `Android/data` 与 `Android/obb` 受系统分区存储限制，即使授予所有文件访问权限也无法读取。
- 属性页计算 SHA-256 与文件夹统计时，大目录耗时较长。

## 路线图

0.10 至 0.15 已依次完成安卓底座（任务中心、系统集成、热插拔、权限回收、会话恢复、后台索引）、文本与代码编辑、压缩包深化、网络位置、编辑器深度、压缩包性能对齐与界面 / 平板适配。按照先补齐功能面、再统一打磨的节奏，后续工作分为：

1. 编辑器继续增强：多标签与十六进制编辑、旧代码页编码、超大文件处理，以及大目录性能优化。
2. 压缩包按需深化：流式目录边读边显示、7z / tar 创建、加密与分卷创建、zip 条目增量更新、RAR 加密与包内搜索、缩略图、部分解压。
3. 网络位置细节：SMB、SFTP 密钥登录、传输进度与取消、断点续传、缓存清理。
4. 其他打磨项：EPUB 正文、旧版 Office、RAW 缩略图、SAF 纳入索引、多语言、应用内许可页。

完整历史见 [CHANGELOG.md](CHANGELOG.md)。

## 相关文档

| 文档 | 内容 |
| --- | --- |
| [CHANGELOG.md](CHANGELOG.md) | 各版本新增、变更与限制 |
| [NOTICE](NOTICE) | 上游 Arke 版权声明与修改说明 |
| [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) | 第三方组件与开源许可清单 |
| [docs/mt-comparison.md](docs/mt-comparison.md) | 与 MT 管理器的功能对照、差距与排期 |
| [docs/ui-parity.md](docs/ui-parity.md) | 与原版 Arke 桌面界面的布局对照、设备差异与移植缺口 |
| [docs/archive-comparison.md](docs/archive-comparison.md) | 与 MT 管理器、WinRAR 的压缩包能力对照 |
| [README.en.md](README.en.md) | English README |

## 许可与致谢

- 本项目整体以 **AGPL-3.0-only** 分发，完整许可见 [LICENSE](LICENSE)。分发修改版本时需保留版权声明与修改说明。
- 上游 [Koimsurai/Arke](https://github.com/Koimsurai/Arke)（AGPL-3.0）提供 `arke-core`、`arke-formats`、`arke-remote` 内核，以及界面所依据的设计规范与图标素材。修改说明见 [NOTICE](NOTICE)。
- 「轻阅版」PDF 阅读器移植并改写了 [sslongxx/qingyue](https://github.com/sslongxx/qingyue)（MIT）。
- 其余第三方组件与许可信息见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
