# Arke Android

[![License: AGPL-3.0-only](https://img.shields.io/badge/license-AGPL--3.0--only-c2410c)](LICENSE)
[![Latest release](https://img.shields.io/github/v/release/sslongxx/Arke-Android)](https://github.com/sslongxx/Arke-Android/releases)
[![Android](https://img.shields.io/badge/Android-8.0%2B-3ddc84)](https://developer.android.com)

把 [Koimsurai/Arke](https://github.com/Koimsurai/Arke) 的 **Rust 内核与视觉体系**搬到 Android 的非官方移植项目。
桌面版 Arke 用 Rust 写核心、用 GPUI 写界面；本项目复用它的 `arke-core` / `arke-formats` / `arke-remote`（排序、筛选、搜索、索引、
压缩包、文本/Office/EPUB/图片信息、SFTP / WebDAV / FTP 等），在 Android 上用 Kotlin + Jetpack Compose 重新实现文件管理器界面，
并按原版 Arke 的设计规范（三层底色、语义色、强调色、图标与字体圆角）重做了整套外观。

当前版本：**0.13.0**（毛坯阶段，功能可用但仍在快速迭代）。
下载：[Releases](https://github.com/sslongxx/Arke-Android/releases)（debug 签名 APK）。

---

## 0.13.0 亮点（网络位置）

- **SFTP / WebDAV / FTP**：复用上游 `arke-remote`——SFTP 基于 `russh`（ring 后端）并用 `known_hosts` 校验主机指纹；
  WebDAV 走 `arke-remote::dav` + 自实现的 `ureq` 传输（rustls + Mozilla 根证书）；FTP 为上游内置实现。
- **连接管理**：右上角「更多 → 网络位置…」可添加 / 编辑 / 删除连接（名称、协议、主机、端口、用户名、起始文件夹）；
  已保存的连接直接出现在「存储位置」页，另有一个「添加网络位置」入口。勾选「记住密码」时用 Android Keystore
  的 AES-256-GCM 加密保存，不勾选则不落盘；首次连接确认主机指纹（变化时给出中间人攻击警示），
  FTP / 纯 HTTP 明文协议连接前二次确认。
- **浏览与操作**：远程目录放进统一的 `StorageNode`（`RemoteNode`），可浏览、路径跳转（`sftp://…`、`https://…` 等）、
  书签 / 最近 / 会话恢复、双栏、筛选与按名称递归搜索；支持新建文件夹、重命名 / 批量重命名、永久删除（不进回收站）、
  复制 / 移动（本机 ↔ 远程、远程 ↔ 远程，同一服务器内移动直接改名）、压缩为 zip 上传、属性（SHA-256 与目录统计）。
- **预览与编辑**：文本 / Office / 图片 / RAW / SVG / EPUB / 音视频 / PDF（系统与轻阅）/ 压缩包只读浏览都可用，
  远程文件先取到本机缓存（按修改时间 / 大小复用）再走原有预览管线；文本编辑保存为整份上传；
  分享与「用其他应用打开」使用缓存副本的 FileProvider 地址。
- **隐私**：0.13.0 起声明 `INTERNET` 权限，仅在你主动打开远程连接时访问网络；连接配置存应用私有 SharedPreferences，
  `known_hosts` 与下载缓存在应用私有目录，应用不做任何后台联网。
- **测试与许可**：Rust 单测 31 → 33 项（错误码映射、WebDAV 同服务器重定向）；Kotlin 单测 88 → 94 项（URL 拼接 / 解析 / 连接配置）；
  新增依赖 `arke-remote`（AGPL-3.0，同一固定 rev）、`ureq` 3.6（rustls）及其传递依赖，许可见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## 0.12.0 亮点（压缩包深化）

- **更多格式**：新增 **RAR4 / RAR5**（纯 Rust 解码，存储 / LZ / Huffman / PPMd、固实包、RAR5 分卷）与
  **tar.xz / tar.bz2 / tar.zst**；加上原有 zip / 7z / tar / tar.gz，常见压缩格式都能浏览、预览、解压；
  zip / 7z / RAR 分卷在同目录自动找齐（`.zip.001`、`.part1.rar` 等），解压文件夹名自动去掉分卷编号。
- **密码输入**：加密 zip（ZipCrypto / AES）与 7z（含头部加密）弹密码框，输错提示重试；
  加密 RAR 与 RAR7 新压缩算法给出明确说明（内置解码器暂不支持）；密码只在当前压缩包页内有效，不落盘。
- **解压到自选目录**：压缩包页菜单「解压到…」打开应用内文件夹选择器（压缩包所在目录 / 内部存储 / 下载快捷入口），
  在所选本机文件夹下新建同名子文件夹再解压；任务中心、进度通知与取消照旧。
- **zip 包内编辑**：压缩包页可「新建文件夹」「添加文件…」（一次多选）、行内「重命名」「删除」；
  整包原子重写（未改动条目按原始字节拷贝、写临时文件 + 读回校验 + 替换），失败或取消不损坏原包；
  加密 zip 修改时带密码。非 zip（7z / tar / RAR）与分卷、签名、多密码等包会明确说明不支持修改。
- **浏览改进**：按路径列目录、目录归并与隐藏目录补全、顶部统计（格式 / 文件数 / 文件夹数 / 解压后大小 / 是否加密 /
  是否可编辑）、加密条目点开再输密码；SAF 压缩包 ≤ 64 MB 复制到缓存后同样可浏览、预览（只读）。
- **许可与实现**：全部纯 Rust 内置（`rar-codec` Apache-2.0、`lzma-rust2`、`bzip2`、`ruzstd`、`tar`），
  不依赖外部命令行或其它 App；0.12.0 时应用不声明 `INTERNET` 权限（0.13.0 起为网络位置新增）。
- **测试**：Rust 单测 27 → 31 项，Kotlin 单测 80 → 88 项（新增压缩包目录归并、分卷命名等）。

## 0.11.1 亮点（编辑体验）

- **撤销 / 重做**：编辑页工具栏按钮；连续输入与连续退格合并成一步，最多 100 步，超出预算丢弃最旧记录；整篇替换记为单独一步。
- **查找 / 替换**：纯文本查找（可切换区分大小写）、上一个 / 下一个、替换当前与全部替换；只读文件也能查找；
  查询停顿后在后台计算，最多 2000 条命中；在正文里打字时不会被查找结果抢走光标。
- **配置原则**：0.13 之前以功能面补齐为主、实现保持简洁；正则查找、自动缩进、括号配对、自动换行开关、多标签编辑、
  十六进制与性能对齐放到 0.13 之后统一处理。

## 0.11.0 亮点（文本 / 代码编辑）

- **进入编辑**：文本、Markdown、配置、网页与常见源码（80 余种扩展名与无扩展名文件）现在可直接预览，
  预览页顶栏点「编辑」进入编辑器；文本 / 代码预览改为保留换行并按语言高亮，不再当 Markdown 折行。
- **就地保存**：本机先写同目录临时文件再替换原文件（写失败不损坏原文件），SAF 走输出流覆盖；
  无写权限或 SAF 只读文档进入只读模式（可选中复制、不弹键盘、隐藏保存）。
- **编码识别与切换**：自动识别 UTF-8 / UTF-8 BOM / UTF-16 LE·BE（含无 BOM）/ GB18030（GBK 超集），
  二进制文件拒绝编辑；顶栏可切换保存编码并保留 BOM 设置。
- **编辑器**：左侧行号（随行数加宽）、等宽字体、随深浅色切换的语法高亮（复用 `arke-formats::highlight`，
  原生按 UTF-16 下标返回注释 / 字符串 / 数字 / 关键字区间）、光标行列、已修改标记、未保存返回确认；
  超过 4 MB 不进编辑器，超长文本自动关闭高亮但仍可编辑。

## 0.10.3 亮点（存储与生命周期）

- **权限回收检测**：回到前台时统一检查「所有文件访问」权限；被系统回收后，停留在受保护卷上的标签页 / 栏自动退回「存储位置」，
  清掉失效的剪贴板与预览并给出提示；重新授权后自动刷新并重启索引。
- **会话恢复**：标签页、每栏位置栈、选中项、双栏与隐藏文件开关持续落盘（离开界面时再保存一次），
  进程被系统回收后重新打开会恢复现场；已失效的目录 / 卷自动跳过，非当前标签页切到时再加载。
- **索引后台化**：新增 WorkManager 依赖——一次性任务在应用内开始索引后守到扫描完成（切后台 / 锁屏也写完缓存），
  另有 12 小时一次的定期刷新（电量与存储不低时运行）。
- **宽屏 / 折叠屏 / 横屏走查**：`configChanges` 增加 `smallestScreenSize`（折叠展开 / 多窗口尺寸变化不重建 Activity）；
  照片视图改为自适应列数（手机竖屏仍 2 列，横屏 / 平板自动加列）；对话框、任务面板、选择栏与双栏布局复核无溢出。

## 0.10.2 亮点（SD 卡 / U 盘热插拔）

- **自动发现与提示**：插入或拔出 SD 卡 / U 盘时自动识别（Android 11+ 走 `StorageManager` 卷回调，全版本叠加动态广播兜底，
  300 ms 防抖 + 快照比对去重），提示「已挂载 / 已移除「SD 卡」」；停在「存储位置」页的标签页和栏自动刷新。
- **安全退回**：正在浏览被拔出的卷上的目录时，自动退回该卷外的上一位置（没有则回「存储位置」）；
  正在预览该卷上的文件时自动关闭预览；其他标签页 / 双栏不受影响。
- **索引联动**：已授权「所有文件访问」时，卷变化后按新的卷列表重启全盘索引，刚插入的卡马上能搜到。

## 0.10.1 亮点（系统集成）

- **分享给 Arke**：其他应用「分享」文件 / 多文件 / 纯文本时可选 Arke，保存到 `下载/Arke`（未授权时存到应用专属目录），
  走任务中心：通知看进度、可取消，重名自动加序号。
- **设为打开方式**：在系统文件管理器或其他应用的「打开方式」里选择 Arke——能预览的类型直接打开（不复制文件）；
  不支持的类型，`content://` 保存到接收目录、`file://` 定位到所在文件夹。
- **固定文件夹到桌面**：更多菜单「固定当前文件夹到桌面」，桌面生成快捷方式，点击直达该目录。
- **结构整理**：`core/` 按 `storage/files/prefs/media/task/intent` 分包；主屏拆成界面、条目视图、选择栏、对话框四个文件。

## 0.10.0 亮点（任务中心）

- **后台任务中心**：复制 / 移动 / 删除 / 压缩 / 解压统一进入应用级串行队列，由 `dataSync` 前台服务保活——
  切到后台、锁屏也继续跑；通知栏显示进度与「取消」，完成后发结果通知，点击回到任务面板。
- **任务面板**：顶栏菜单「任务」与活动任务条；查看进行中 / 最近任务，可取消、清除已完成。
- **同名冲突**：冲突时任务挂起，对话框在任何页面弹出，同时发高优先级通知；回答后继续，可勾选后续沿用。
- **中断提示**：应用在任务完成前被关闭时，下次启动提示哪些任务被中断。
- **工程化**：GitHub Actions（Kotlin 编译与单测 + Rust `cargo test`）与首批 21 项 Kotlin 单元测试（0.10.3 增至 39 项，结构整理后 48 项，0.11.0 增至 65 项，0.11.1 增至 80 项，0.12.0 增至 88 项，0.13.0 增至 94 项）。

## 0.9.1 修复（真机测试反馈）

- **PDF 内存回退**：页面位图缓存淘汰/关闭时显式 `recycle()`（原先只丢引用，GC 不启动导致 native 内存常驻），
  缓存预算收紧到 64 MB（192 MB heap 设备）；总览页过期缩略图同步回收。
- **目录加载**：`LocalNode` 一次 `stat` 读出全部属性，2 万项目录从最多 4 次 stat/项降为 1 次。
- **回收站副标题**改用真实包名；**索引状态**在文件夹未被实时监听（`partial`）时提示可手动重建索引。

完整修复说明见 [CHANGELOG.md](CHANGELOG.md#091--2026-12-21)。

## 0.9.0 亮点

- **外观对齐原版 Arke**：frame / paper / overlay 三层底色与 ink 透明度层级、10 种随浅/深色校正对比度的强调色、
  跟随系统 / 浅色 / 深色三种主题模式，设置页即时切换并持久化。
- **图标体系**：244 个随包打包的矢量图标——彩色文件类型图标（按扩展名着色 + 字母徽标）、琥珀色分层文件夹图标、
  单色线框界面图标（由上游 SVG 模板按 OKLCH 规则转换，运行时不解析 SVG）。
- **细节规范**：8dp 卡片细边框、12dp 圆角纸页、12dp 圆角对话框与底部右对齐按钮、选中行强调色淡底、`tnum` 等宽数字。
- **轻阅 PDF 阅读器主题适配**：从轻阅移植来的阅读界面改为由 Arke 主题驱动——顶/底胶囊、更多面板、
  跳页/书签对话框、总览页背景与当前页描边都跟随主题与强调色。

完整版本记录见 [CHANGELOG.md](CHANGELOG.md)。

---

## 功能特性

### 浏览与组织
- **存储位置首页**：内部存储、可移除 SD 卡 / U 盘（Android 11+ 用 `StorageManager` 发现，支持热插拔自动增删与提示）、应用专属目录、
  已保存的网络位置连接（SFTP / WebDAV / FTP）与「添加网络位置」入口，带容量或协议副标题。
- **目录浏览**：本机路径（`File`）、SAF 授权目录与网络位置统一在 `StorageNode` 后面；路径副标题、回首页、隐藏文件开关。
- **多标签页与双栏**：标签条可新建 / 切换 / 关闭；手机上下分栏、宽屏（≥ 600dp）左右分栏；
  两栏各自独立浏览 / 搜索 / 多选，支持「复制到另栏 / 移到另栏」，点栏标题切换活动栏。
- **三种视图**：列表 / 网格 / 照片。照片视图按月分组、按原比例不裁切；列表行与网格块显示缩略图。
- **每文件夹记忆**：每个文件夹记住自己的视图与排序；未设过的文件夹沿上级继承。
- **书签与最近**：收藏当前文件夹；自动记录最近 30 个访问目录；底部面板一键打开。
- **路径跳转**：输入绝对路径、`内部存储/…`、SD 卡名、`应用专属目录/…`、相对当前目录的 `../文件夹`，
  或远程地址（`sftp://用户@主机/路径`、`https://…`、`http://…`、`ftp://…`）直接跳转。
- **会话恢复**：标签页 / 位置栈 / 选中项 / 双栏 / 隐藏文件开关随操作落盘，进程被回收后重开自动恢复。
- **权限回收检测**：权限在后台被收回时，受保护卷上的页面退回「存储位置」，失效的剪贴板与预览一并清理。

### 搜索与索引
- **当前目录筛选**：复用 `arke-core::filter`，支持 `ext:` `size:` `dm:` `type:` `file:` `folder:` 与 `*`/`?` 通配；
  名称匹配依次尝试字面、拼音首字母、模糊回退，并显示命中和近似匹配数。
- **递归搜索**：本机路径走 `SearchService` + `RealFs`；SAF 目录与网络位置逐层遍历后调用内核匹配（远程按名称，不支持 `content:`）；
  本机路径支持 `content:` 内容搜索。
- **全盘持久索引**：内部存储 / 可移除卷建立后台索引，缓存到应用私有目录，启动后 mmap 读取并增量刷新；
  搜索页「全盘搜索」即输即搜，结果带所在路径；菜单可手动重建索引。索引由 WorkManager 后台维护
  （开始扫描后的一次性保活任务 + 12 小时定期刷新）。
- **搜索体验**：关键词高亮、最近搜索（最多 20 条）、类型筛选标签、结果点文件夹直接进入。

### 文件操作
- 新建文件夹、重命名、批量重命名（加序号 / 查找替换，实时预览）、复制 / 移动（剪贴板 + 粘贴到此）、
  移入回收站（自建回收站，支持还原 / 永久删除 / 清空）、分享、打开方式、属性（SHA-256、文件夹统计）。
- **网络位置操作**：远程连接可新建文件夹、重命名、永久删除（危险确认，不进回收站）、复制 / 移动（跨本机 / 远程与同服务器改名）、
  压缩为 zip 上传、文本编辑保存（整份上传）；单文件上传 / 下载期间暂不能取消，任务进度按文件粒度汇报。
- **后台任务**：复制 / 移动 / 删除 / 压缩 / 解压走任务中心（前台服务 + 通知 + 任务面板），切后台或锁屏不中断，
  可取消；解压离开压缩包页面也会继续。
- **可靠性**：同卷删除 / 还原 / 移动直接 `renameTo` 秒完成；删除、重命名、新建、粘贴后可「撤销」；
  同名冲突逐项询问（保留两者 / 覆盖 / 跳过，可全部应用）；防把文件夹粘进自身。
- **压缩**：选中项流式压成 zip（默认压缩级别，可取消、失败删半成品、完成后可撤销）；暂不支持 7z / tar 创建、加密与分卷创建。
- **系统集成**：分享接收（文件 / 多文件 / 纯文本）、系统「打开方式」、文件夹固定到桌面快捷方式；
  更多菜单可固定当前文件夹，桌面点击直达。

### 文本 / 代码编辑
- **编辑入口**：文本 / Markdown / 配置 / 网页 / 常见源码（`FileKind.TEXT`，80 余种扩展名与无扩展名文件）预览页顶栏「编辑」。
- **保存与编码**：本机临时文件替换、SAF 覆盖写入、网络位置整份上传（关闭输出流时上传，失败会报错）；
  自动识别 UTF-8 / UTF-8 BOM / UTF-16 LE·BE（含无 BOM）/ GB18030，
  顶栏切换保存编码；只读文件进入只读模式；超过 4 MB 或二进制文件给出说明。
- **编辑体验**：行号、等宽字体、语法高亮（注释 / 字符串 / 数字 / 关键字）、光标行列、已修改标记、
  未保存返回确认；撤销 / 重做（连续输入合并、最多 100 步）；纯文本查找 / 替换（区分大小写、替换当前 / 全部）；
  关闭自动换行（无开关）；超长文本（12 万字符 / 4000 分词以上）自动关闭高亮。
- **编辑保护**：卷被拔出、权限被收回时自动关闭对应编辑页。

### 预览与阅读
- **文本 / Markdown / 代码**：Markdown 走块解析；其他文本 / 代码保留换行并按扩展名高亮，Rust 渲染 HTML → 关闭脚本与文件访问的 WebView。
- **Office（OOXML）**：docx/docm、xlsx/xlsm、pptx/pptm 转 HTML 预览；旧版二进制格式给出说明。
- **EPUB**：提取封面图缩放查看（正文阅读待做）。
- **图片**：采样解码 + EXIF 方向，双指缩放 / 拖动 / 双击复位；底部显示尺寸与相机摘要。
- **RAW**：CR2 / CR3 / NEF / ARW / DNG / ORF / RW2 / RAF 等 20 种，读取内嵌 JPEG 预览与拍摄信息。
- **SVG**：关闭脚本的 WebView 静态渲染。
- **音视频**：系统 `VideoView` 自动播放；`MediaPlayer` 播放 / 暂停与进度。
- **压缩包**：支持 zip / 7z / tar / tar.gz / tar.xz / tar.bz2 / tar.zst / RAR4·RAR5 与 zip / 7z / RAR 分卷；
  逐层进入目录、取内部文件到缓存用内置预览器打开（单文件上限 128 MB）、整包解压到同名文件夹或自选本机目录
  （后台任务、进度通知、可取消）；加密 zip / 7z 弹密码框；zip 包内可新建文件夹、添加文件、重命名、删除
  （整包原子重写）；SAF 压缩包 ≤ 64 MB 复制到缓存后只读浏览；网络位置上的压缩包先取到本机缓存只读浏览
  （解压与包内修改请先下载到本机）。
- **网络位置预览**：远程文件按需取到本机缓存（按修改时间 / 大小复用，Rust 侧管理）；视频 / 音频 / 「用其他应用打开」/ 分享
  使用缓存副本的 FileProvider 地址。
- **PDF**：内置「轻阅版」阅读器（移植自 [sslongxx/qingyue](https://github.com/sslongxx/qingyue)，MIT）：
  连续滚动、16%–400% 双指缩放、双击缩放、页面总览、跳页、书签、右侧快速滚动条、三档夜间、
  适应宽度、锁定倍率、阅读常亮、按文档记住页码与倍率；设置里可切回 Arke 原生逐页预览。

### 外观与设置
- **设置页**：主题模式（跟随系统 / 浅色 / 深色）、10 种强调色（Arke 橙、蓝、靛青、紫、粉、红、琥珀、绿、青、石墨）、
  PDF 阅读器选择、关于。
- **主题体系**：`ArkeColors` 语义色（ground / paper / overlay / card / ink / muted / subtle / disabled /
  line / wash / signal / signalWash / danger …）映射到 Material3 ColorScheme；字体与圆角按原版规范；
  状态栏 / 导航栏图标深浅随主题切换。

---

## 技术架构

```
app/                             Kotlin + Jetpack Compose
  MainActivity.kt                单 Activity：系统 Intent 路由、权限回收复查、会话落盘
  ui/ArkeApp.kt                  应用根：主题、设置页 / 预览页 / 回收站 / 浏览页路由
  ui/theme/                      Arke 主题（Theme.kt）与通用控件（ArkeControls.kt）
  ui/icons/                      文件类型图标映射、扩展名解析、像素字母徽标、文件夹图标
  ui/settings/SettingsScreen.kt  设置页
  ui/browser/                    浏览页：界面编排、栏宿主、状态机与按职责拆分的扩展、菜单、搜索
    BrowserScreen.kt / PaneHost.kt / BrowserMenu.kt
    BrowserViewModel.kt          状态机主体：标签/双栏、导航、书签、排序视图、选择、刷新
    BrowserState.kt              界面状态模型（PaneUiState / BrowserUiState / SystemUiEvent / PaneRuntime）
    BrowserSession.kt            会话恢复与保存；BrowserSearch.kt 筛选/递归/全盘搜索
    BrowserFiles.kt              文件操作、剪贴板、任务联动、撤销、忙碌状态
    BrowserVolumes.kt            权限回收与可移除卷热插拔；BrowserIndex.kt 索引生命周期
    BrowserSystemBridge.kt       分享接收 / 用 Arke 打开 / 固定到桌面 / 路径跳转
    BrowserChrome.kt             标签条、栏标题、位置面板、跳转对话框
    BrowserRemote.kt             网络位置连接流程（登录 / 主机指纹 / 明文确认）与连接管理
    RemoteDialogs.kt             网络位置管理 / 编辑 / 密码 / 主机指纹 / 明文确认对话框
    EntryViews.kt / SelectionBar.kt / BrowserDialogs.kt / OperationDialogs.kt
    SearchBars.kt / SearchResults.kt / SearchHighlight.kt
  ui/preview/                    预览分派与文档类（PreviewScreen）、图片（ImagePreview）、
                                 音视频（MediaPreviews）、系统 PDF（PdfPreview）、
                                 RAW/SVG（SpecialPreviews）、压缩包（ArchiveScreen / ArchiveDialogs）
  ui/preview/pdf/                轻阅版 PDF 阅读器（渲染、手势、总览、书签、夜间滤镜、界面壳）
  ui/editor/                     文本 / 代码编辑器：EditText 承载输入 + 行号侧栏 + 语法高亮（CodeEditorView）、
                                 编辑页（EditorScreen）、查找 / 替换面板（FindReplacePanel）
  ui/trash/                      回收站页面
  ui/tasks/                      任务面板与活动任务条
  core/storage/                  StorageModels（Entry / Place / 结果模型）、StorageRepository、StorageNode（含 RemoteNode）、
                                 StorageVolumes（卷枚举与热插拔监听）、VolumeRoots（卷根/路径解析纯函数）、
                                 NodeIo、Trash、AllFilesAccess
  core/remote/                   网络位置协议 / URL 工具（RemoteModels）、连接存储与 Keystore 加密（RemoteStore）、
                                 原生调用封装与进程级初始化（RemoteClient / RemoteSession）
  core/files/                    文件名/类型/排序筛选、搜索词解析（SearchQuery）、批量重命名、属性检查、ZipCreator、
                                 压缩包目录归并（ArchiveListing）、文本编解码（TextCodec）、语法分词解析（SyntaxTokens）、
                                 文本读写（TextFileStore）、查找替换（TextSearch）、撤销重做栈（TextEditHistory）
  core/prefs/                    应用设置、每文件夹视图记忆、书签与最近、会话状态（SessionStore）
  core/index/                    后台索引任务（WorkManager CoroutineWorker）
  core/media/                    缩略图解码与缓存
  core/intent/                   系统入口：Intent 解析、接收目录、桌面快捷方式
  core/task/                     任务中心：TaskManager、前台 TaskService、通知、解压/接收任务（+ 并发/队列管理）
  nativebridge/                  ArkeNative（JNI 入口 + JSON 快照解析）+ NativeModels（数据类）
        │
        │ JNI（38 个导出符号）
        ▼
rust/arke-android-bridge          cdylib，只做参数搬运与 HTML/JSON 产出
  src/lib.rs                     JNI 导出
  src/catalog.rs                 排序 / 筛选 / SearchService 封装（+ 单测）
  src/index.rs                   全盘持久索引（+ 单测）
  src/preview.rs                 Markdown / 代码文本 → HTML（+ 单测）
  src/editor.rs                  编辑器语法高亮分词 → UTF-16 下标（+ 单测）
  src/formats.rs                 Office / EPUB 封面 / 压缩包目录 HTML / 图片信息 / RAW 预览（+ 单测）
  src/archive.rs                 压缩包按路径列目录、后台解压、取单文件、zip 包内增删改名、密码与错误码（+ 单测）
  src/archive/extra.rs           tar.xz / bz2 / zst 与 RAR4 / RAR5 的纯 Rust 解码、分卷续卷、解压（+ 单测）
  src/remote.rs                  网络位置：arke-remote 会话、ureq WebDAV 传输、known_hosts、错误码映射（+ 单测）
        │ cargo git 依赖，固定 rev
        ▼
arke-formats / arke-core / arke-remote @ Koimsurai/Arke（5336b7c2c0c8b4e9ecea9019e949df6c61feb747）
```

- 搜索采用**快照轮询**：Rust 后台线程遍历并写 `Snapshot`，Kotlin 每 120 ms 调 `nativeSearchPoll()` 取 JSON，
  用 `generation` 丢弃过期结果，避免在 JNI 回调线程里跨线程调 Java。
- 图标与主题由上游 `crates/ui/assets`、`crates/ui/src/theme.rs`、`file_art.rs`、`crates/core/src/file_look.rs`
  的设计规范转换而来（SVG → Android VectorDrawable），未复制其 Rust 源码。
- 预编译的 `libarke_android.so`（arm64-v8a / x86_64）已放在 `app/src/main/jniLibs/`，不装 Rust/NDK 也能直接构建 APK。

---

## 构建

### 环境要求
- JDK 17+
- Android SDK：platform 36、build-tools 36.1.0
- （仅重编 Rust 时需要）NDK 27.3.13750724、Rust 1.100.0（`rust-toolchain.toml` 会自动切换）

### 构建 APK（默认使用已提交的 `.so`）

```bash
./gradlew :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

本次发布的调试包在 `dist/arke-android-0.13.0-debug.apk`（`dist/` 不入库，发布时附在 Releases）。

### 重新编译 Rust 桥接层

```bash
export ANDROID_HOME=/path/to/android-sdk
export ANDROID_NDK_HOME=/path/to/android-ndk
./scripts/build-rust.sh            # 缺省编译 arm64-v8a 与 x86_64
# 或让 Gradle 串起来：
./gradlew :app:buildRust :app:assembleDebug
```

### 单元测试

```bash
./gradlew :app:testDebugUnitTest   # Kotlin 94 项
cd rust && cargo test              # Rust 33 项（不依赖 Android）
```

### 安装到设备

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### 升级上游 Arke

修改 `rust/Cargo.toml` 里的 `rev` → 重跑 `scripts/build-rust.sh` → `cd rust && cargo test` → 构建 APK。

---

## 兼容性与权限

| 项目 | 值 |
| --- | --- |
| 最低系统 | Android 8.0（API 26） |
| 目标系统 | Android 16（API 36） |
| ABI | arm64-v8a、x86_64 |
| 应用包名 | `com.arke.android` |
| 当前版本 | 0.13.0（versionCode 25） |

- **所有文件访问权限**：Android 11+ 使用 `MANAGE_EXTERNAL_STORAGE`（跳转系统设置页开启）；Android 8–10 申请
  `READ/WRITE_EXTERNAL_STORAGE`。未授权时可先使用应用专属目录，或通过 SAF 授权单个文件夹。
- **网络**：0.13.0 起声明 `INTERNET` 权限，仅在你添加并打开 SFTP / WebDAV / FTP 网络位置时访问网络；
  本机与 SAF 的浏览、预览、压缩与后台任务都不联网，也没有后台上传；WorkManager 合并清单另带入
  `ACCESS_NETWORK_STATE`（查询网络状态）、`WAKE_LOCK` 与 `RECEIVE_BOOT_COMPLETED`。
- **数据**：设置、书签、最近位置、搜索历史、会话状态、索引、缩略图缓存、回收站都保存在应用私有目录，卸载即清空；
  网络位置的连接配置存 SharedPreferences（`arke_remotes`），记住的密码用 Android Keystore 的 AES-256-GCM 密钥加密后另存
  （`arke_remote_secrets`），`known_hosts` 存 `files/remote/known_hosts`，下载缓存在 `cache/remote`。

---

## 使用速览

- 启动进入「存储位置」页；未授权时顶部显示授权卡片，点「去授权」。
- 顶栏：返回上级 / 位置标题与路径（可点开路径跳转）/ 视图切换 / 搜索 / 书签 / 更多菜单。
- 长按文件或文件夹进入多选；底栏提供复制、移动、重命名、删除、分享、压缩、属性；
  双栏时还提供「复制到另栏 / 移到另栏」。
- 右上角 ⋮ 菜单：新建文件夹、打开授权文件夹（SAF）、网络位置（管理 SFTP / WebDAV / FTP 连接）、双栏模式、关闭当前标签页、视图、显示隐藏文件、
  重建全盘索引、排序、任务、回收站、设置、关于；在文件夹内还有「添加书签」「固定当前文件夹到桌面」。有任务运行时顶栏下方会出现活动任务条。
- 网络位置：在「存储位置」页点已保存的连接（首次连接按需输入密码、确认主机指纹 / 明文传输），或点「添加网络位置」/ 菜单「网络位置…」
  新增连接；输入 `sftp://用户@主机/目录` 之类的地址也可在「跳转路径」里直接打开。远程文件可预览、复制 / 移动、重命名、压缩；
  删除是永久的，不进回收站。
- 系统入口：其他应用分享文件 / 文本给 Arke → 保存到 `下载/Arke`；在「打开方式」里选 Arke 可直接预览文件；
  桌面文件夹快捷方式点击后直接进入该目录。
- 预览页顶栏返回，正文区按文件类型自动分派；文本 / 代码预览页顶栏点「编辑」进入编辑器，可切换编码并保存；压缩包页可逐层进入、预览内部文件、「解压」或菜单里「解压到…」，可编辑的 zip 还可在菜单里新建文件夹 / 添加文件、行内重命名 / 删除；设置页可切换主题与强调色。

---

## 已验证 / 未验证

- **已验证（构建与自测）**：`cargo test` 33 项通过；Kotlin 单元测试 94 项通过；`scripts/build-rust.sh` 产出两个 ABI 的 `.so`（38 个 JNI 符号，其中 13 个 `nativeRemote*`）；
  `:app:compileDebugKotlin` 与 `:app:assembleDebug` 通过；APK 内确认两个 ABI 的 `.so`、244 个 `ic_arke_*` 资源、
  `INTERNET`、`MANAGE_EXTERNAL_STORAGE`、`FOREGROUND_SERVICE_DATA_SYNC`、`POST_NOTIFICATIONS` 等权限、任务服务与 FileProvider，
  以及 `MainActivity` 的 VIEW（content/file）、SEND、SEND_MULTIPLE 意图过滤器、`singleTask` 与 WorkManager 的合并清单组件。
- **真机确认**：0.2.0 权限与基本浏览、0.3.0 全盘索引（6914 项）、0.5.4 轻阅 PDF 修复；
  0.9.0 于 2026-12-21 在 Android 9 设备（iFLYTEK CB-C6-STU，192 MB heap）完成首轮真机测试：
  20,000 文件目录加载 1.4–1.6 s、筛选 159 ms、整文件夹回收站 163 ms、四个 2.6–686 MB PDF 可打开与翻页、
  大目录滚动加权约 57 fps、APK 无 INTERNET 权限（0.12.0 及以前；0.13.0 起为网络位置新增 `INTERNET`）；测试报告指出 PDF 退出后内存回退不足、目录项 stat 偏多，已在 0.9.1 修复。
- **尚未实机走查**：0.4.0 起的视图/缩略图/文件夹记忆、0.5.x 轻阅阅读器其余功能、0.6.0 操作可靠性、
  0.7.0 压缩包/RAW/SVG 预览、0.8.0 标签页/双栏/书签/路径跳转、0.9.1 的修复效果、0.10.0 的后台任务与通知、
  0.10.1 的分享接收 / 打开方式 / 桌面快捷方式、0.10.2 的 SD 卡 / U 盘热插拔（需要可移除存储设备）、
  0.10.3 的权限回收 / 会话恢复 / 后台索引 / 横屏与折叠屏布局、0.11.0 的文本 / 代码编辑（输入、编码切换、保存、只读与大文件提示）、0.11.1 的撤销 / 重做与查找替换、0.12.0 的 RAR / tar 压缩格式、加密包密码、解压到自选目录与 zip 包内编辑、
  0.13.0 的网络位置（SFTP / WebDAV / FTP 连接、主机指纹与明文确认、远程浏览 / 预览 / 复制移动 / 编辑保存 / 压缩上传）。
  如遇异常，优先看 `adb logcat`。

---

## 已知限制

- **网络位置**：支持 SFTP、WebDAV（HTTPS / HTTP）与明文 FTP；不支持 SMB / WebDAV 之外的云盘与 FTPS；SFTP 目前只支持密码登录
  （不支持密钥文件与 ssh-agent，尚无界面），WebDAV 走基本认证。主机指纹首次连接需确认，变化时警示，确认后写入 `known_hosts`；
  FTP / 纯 HTTP 明文传输需二次确认。远程目录的列目录 / 复制 / 移动逐项同步调用原生层，大目录或大文件较慢；
  单文件上传 / 下载期间不能取消，任务进度只在文件之间汇报。远程删除是永久删除、不进回收站；
  远程压缩包只读浏览（解压与包内修改需先下载到本机）；远程文本编辑保存为整份上传；远程搜索按名称逐层遍历、不做内容搜索；
  下载缓存位于 `cache/remote`，由 Rust 按最近使用时间复用，暂未在界面提供清理入口。
- **搜索与索引**：全盘索引只覆盖本地卷，SAF 与网络位置不进入索引；只索引名称/大小/时间/类型，不支持 `content:`，
  一次最多列 300 条、最多收录 30 万项，跳过常见构建目录；递归搜索最多 500 条、扫描上限 20 万项，
  SAF 无模糊排序与 `content:`。索引更新依赖目录监听 + 启动增量刷新，可手动重建。
- **外观**：只支持浅色 / 深色与 10 种预设强调色，不支持自定义强调色或字体；图标按扩展名查表，
  未知扩展名使用通用图标 + 扩展名字母徽标；并非上游全部图标一一对应。
- **预览**：EPUB 只有封面；旧版 Office（.doc/.xls/.ppt）不读；RAW 只显示内嵌预览；SVG 无交互与动画；
  大文件整页渲染上限 64 MB。
- **压缩包**：zip / 7z / tar / tar.gz / tar.xz / tar.bz2 / tar.zst / RAR4·RAR5 与 zip / 7z / RAR 分卷可浏览与解压；
  加密 zip / 7z 可输入密码，**加密 RAR、RAR7 新压缩算法与部分 RAR4 VM 过滤器暂不支持**；
  压缩创建仍仅 zip（无加密、无分卷、无 7z / tar 创建）；包内编辑仅 zip 且为整包重写（大包耗时与临时空间翻倍），
  不支持 7z / tar / RAR 修改、包内文件编辑回写、任意路径移动与增量更新；
  浏览最多 2 万项、内部预览上限 128 MB；无包内搜索、图片缩略图与勾选部分解压；
  SAF 压缩包 ≤ 64 MB 复制到缓存后只读浏览，超过 64 MB 或需要解压 / 修改时请先复制到本机；
  解压遇到同名文件统一跳过，不提供覆盖 / 重命名选项。
- **PDF**：轻阅版未移植内部链接跳页，无文本搜索/选择/复制，无横向翻页或双页；页位图只做内存缓存；
  SAF 文档会复制到缓存再打开；书签与进度按文档地址保存，移动文件后会丢失。
- **文件操作**：撤销只保留最近一次；没有重做、任务暂停/恢复、校验、暂存架；批量重命名内还原/清空不可撤销；
  压缩只支持 zip；解压默认新建同名文件夹，也可选择本机其它目录（仍在该目录下新建同名子文件夹），SAF 压缩包不能直接解压；回收站在应用私有目录，卸载即清空。
- **后台任务**：任务串行执行；应用被强制结束（划掉最近任务 / 系统杀进程）后不会续跑，下次启动只提示中断；
  等待同名冲突时会一直占用队列直到回答或取消。
- **热插拔**：卷监听只在应用进程存活时生效；SAF 授权的目录不跟踪物理卷，书签 / 最近里指向已拔出卷的路径不会自动清理
  （点开会提示位置不存在）；Android 8–10 上卷名统一显示为「可移除存储」；复制 / 移动 / 解压进行中拔卡会按项失败并在任务面板报告，不会自动重试。
- **系统集成**：只支持把本机文件夹固定到桌面，SAF 授权文件夹不支持；桌面是否弹确认框取决于 launcher；
  「用 Arke 打开」只直接预览内置支持的类型（其余保存到接收目录或定位到文件夹）；外部文件夹 URI（`vnd.android.document/directory`）
  暂不支持直接打开；不支持的类型不会转交给其他应用，需要先在 Arke 中「用其他应用打开」。
- **生命周期**：会话只恢复标签页 / 路径 / 选中项 / 双栏 / 隐藏文件开关，不恢复搜索状态、弹窗与预览；
  权限回收靠回到前台或重新打开时检查（系统收回权限时可能直接杀进程，此时以重启后的状态为准）；
  后台索引由 WorkManager 调度，省电模式 / Doze 下可能延后，且合并清单会带入 WorkManager 的 `WAKE_LOCK` / `RECEIVE_BOOT_COMPLETED` / `ACCESS_NETWORK_STATE`。
- **文本编辑**：查找替换只支持纯文本字面匹配、不支持正则，只选中当前命中、不做全文高亮底色；暂不支持自动缩进、括号配对、
  自动换行开关、多标签编辑与十六进制编辑（0.13 之后统一打磨）；撤销 / 重做只在本次编辑页内有效（最多 100 步、40 万字符预算，
  关闭即清空），撤销回到原文后「已修改」标记仍保留；编辑内容不参与会话恢复，
  编辑中进程被回收会丢失未保存修改；超过 4 MB 不进编辑器，超过 12 万字符或 4000 个分词关闭语法高亮；
  本机保存依赖同目录临时文件替换（个别只读挂载点会失败并直接写回），SAF 不具备原子替换；非 UTF-8 / UTF-16 / GB18030 的旧代码页
  （Big5、Shift-JIS 等）会被判为无法识别而拒绝编辑。
- **其他**：`Android/data`、`Android/obb` 受系统限制即使有权限也读不到；当前目录筛选对十万级目录可能有延迟；
  属性页 SHA-256 与文件夹统计对大目录较慢。

---

## 路线图

「安卓底座」已交付：0.10.0 任务中心 + 前台服务 + 测试/CI，0.10.1 分享 / 打开方式 / 桌面固定文件夹 + 结构整理，
0.10.2 SD 卡 / U 盘热插拔，0.10.3 权限回收检测 / 会话恢复 / WorkManager 后台索引 / 宽屏与横屏走查。
0.11.0 交付文本 / 代码编辑骨架（就地保存、编码识别与切换、行号、语法高亮），0.11.1 补上精简版编辑体验
（撤销 / 重做、纯文本查找替换），0.12.0 交付压缩包深化（RAR 与 tar.xz / bz2 / zst、加密包密码、解压到自选目录、
zip 包内增删改名），0.13.0 交付网络位置（SFTP / WebDAV / FTP 连接管理与浏览、预览、复制移动、编辑保存）。
按「先补齐功能面、0.13 之后再做性能与深度对齐」的节奏，后续：

1. **压缩包继续深化（按需）**：7z / tar 创建、加密与分卷创建、zip 条目更新回写与增量更新、RAR 加密与新算法、
   包内搜索 / 缩略图 / 部分解压、常用密码库（对比见 [docs/archive-comparison.md](docs/archive-comparison.md)）。
2. **0.13 之后统一打磨**：正则查找、自动缩进、括号配对、自动换行开关、多标签 / 十六进制、性能与体验对齐原版；
   EPUB 正文、旧版 Office、RAW 缩略图、SAF 纳入索引、网络位置细节（传输进度 / 取消、SFTP 密钥登录、SMB、缓存清理）、
   多语言、应用内许可页、Kotlin 测试继续补齐。

---

## 开源许可与致谢

- 本项目整体以 **AGPL-3.0-only** 分发，完整许可见 [LICENSE](LICENSE)。
- 上游 [Koimsurai/Arke](https://github.com/Koimsurai/Arke)（AGPL-3.0）提供了 `arke-core` / `arke-formats` / `arke-remote` 内核，
  以及本项目外观所依据的设计规范与图标素材；修改说明见 [NOTICE](NOTICE)。
- 「轻阅版」PDF 阅读器移植并改写了 [sslongxx/qingyue](https://github.com/sslongxx/qingyue)（MIT）；
  其余第三方依赖与许可全文见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
- 版本变更记录见 [CHANGELOG.md](CHANGELOG.md)。
- 与 MT 管理器的能力对照、差距与排期见 [docs/mt-comparison.md](docs/mt-comparison.md)；
  压缩包与 MT / WinRAR 的三方对照见 [docs/archive-comparison.md](docs/archive-comparison.md)。

本项目与 Koimsurai/Arke 官方无关，是社区的非官方 Android 移植尝试。
