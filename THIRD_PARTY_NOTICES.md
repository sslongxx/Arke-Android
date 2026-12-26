# 第三方组件与开源许可声明

AAA奶蛙管理器以 **AGPL-3.0-only** 分发，完整许可文本见仓库根目录 [LICENSE](LICENSE)。本文件列出项目使用、移植或派生的第三方作品及其许可条件。应用内暂未提供许可清单页面。

## 1. Arke（Koimsurai/Arke）

- 上游：<https://github.com/Koimsurai/Arke>
- 版权：Copyright (C) 2026 Koimsurai 及 Arke 贡献者
- 固定提交：`5336b7c2c0c8b4e9ecea9019e949df6c61feb747`（见 `rust/Cargo.toml`）
- 许可：GNU Affero General Public License, version 3 only

复用方式：

1. **Rust 内核**：通过 cargo git 依赖直接使用 `arke-core`、`arke-formats`、`arke-remote` 等 crate。`rust/arke-android-bridge` 只负责 JNI 参数搬运与结果封装，未修改上游源码。修改说明见 [NOTICE](NOTICE)。
2. **视觉素材与设计令牌（派生作品）**：`app/src/main/res/drawable/ic_arke_*.xml` 中的彩色文件类型图标、琥珀色分层文件夹图标和单色线框界面图标（共 244 个），以及 `app/src/main/java/com/lx/manager/ui/theme/` 下的配色、文件夹色层、字体、圆角与强调色预设，均由原版桌面应用的设计规范与 SVG 模板转换而来，涉及上游 `crates/ui/assets`、`crates/ui/src/theme.rs`、`file_art.rs`、`crates/core/src/file_look.rs` 等。图标按原版 OKLCH 规则着色后转换为 Android VectorDrawable，未复制上游 Rust 源码。这些派生作品同样以 **AGPL-3.0-only** 分发。

AGPL-3.0 要求分发修改版本时保留版权声明、注明修改并附完整许可文本。本仓库通过 [NOTICE](NOTICE) 与 [LICENSE](LICENSE) 满足上述要求。

## 2. 轻阅查看器 / Leaf viewer（sslongxx/qingyue）

- 上游：<https://github.com/sslongxx/qingyue>
- 版权：Copyright (c) 2026 sslongxx
- 许可：MIT
- 涉及文件：`app/src/main/java/com/arke/android/ui/preview/pdf/` 下的 `QingYuePdfView.kt`、`PdfZoomScrollView.kt`、`QingYuePdfOverviewView.kt`、`PdfOverviewSupport.kt`、`PdfFastScroll.kt`、`NightFilter.kt`、`PdfBookmarks.kt`、`QingYuePdfPrefs.kt`、`QingYuePdfReader.kt`

AAA奶蛙管理器的「轻阅版」PDF 阅读器移植并改写了轻阅的阅读实现，涉及 `PdfPageView`、`ZoomScrollView`、`PageOverviewView`、`PageOverviewGeometry`、`PageOverviewPainter`、`ThumbCache`、`FastScrollGeometry`、`FastScrollPainter`、`NightFilter`、`RenderWindow`、`Bookmarks` 与 `QuickSteps` 等模块。自 0.9.0 起，Compose 界面外壳与原生绘制配色已改写为跟随 Arke 主题与强调色；手势、渲染和阅读逻辑仍来自轻阅。

```text
MIT License

Copyright (c) 2026 sslongxx

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## 3. Android Jetpack、Compose 与 Material

版本见 `gradle/libs.versions.toml`。以下组件以 Apache License 2.0 分发：

| 组件 | 用途 |
| --- | --- |
| `androidx.core:core-ktx` | Kotlin 核心扩展 |
| `androidx.activity:activity-compose` | Compose 入口 Activity |
| `androidx.lifecycle:lifecycle-runtime-ktx`、`lifecycle-viewmodel-compose` | 生命周期与 ViewModel |
| `androidx.documentfile:documentfile` | SAF 目录访问 |
| `androidx.exifinterface:exifinterface` | EXIF 方向读取 |
| `androidx.work:work-runtime-ktx` | 后台索引调度 |
| `androidx.compose:compose-bom` 及 `ui`、`ui-graphics`、`material3`、`material-icons-extended` | Jetpack Compose 与 Material 3 界面 |
| `androidx.core:core`（FileProvider 等传递依赖） | 文件共享 |

Apache-2.0 全文：<https://www.apache.org/licenses/LICENSE-2.0>

## 4. Kotlin 与协程

- Kotlin 标准库与编译器插件（`org.jetbrains.kotlin`）：Copyright JetBrains s.r.o.，Apache-2.0
- `kotlinx.coroutines`（经 Compose 与 Lifecycle 传递引入）：Copyright JetBrains s.r.o.，Apache-2.0

## 5. Rust 桥接层依赖

- `jni` crate（<https://github.com/jni-rs/jni-rs>）：MIT OR Apache-2.0
- `arke-core`、`arke-formats`、`arke-remote` 及其传递依赖：来自 Koimsurai/Arke，AGPL-3.0-only
- 压缩包解码（0.12.0 新增，均为纯 Rust 实现，不依赖外部命令行工具）：

| crate | 版本 | 用途 | 许可 |
| --- | --- | --- | --- |
| `rar-codec` | 0.7.0 | RAR4 / RAR5 解码（存储、LZ、Huffman、PPMd、固实包、RAR5 分卷） | Apache-2.0 |
| `lzma-rust2` | 0.26.x | tar.xz 的 XZ 解码 | Apache-2.0 |
| `bzip2`（默认后端 `libbz2-rs-sys`） | 0.6.x / 0.2.x | tar.bz2 的 bzip2 解码 | MIT OR Apache-2.0；`libbz2-rs-sys` 采用 bzip2-1.0.6 许可 |
| `ruzstd` | 0.9.x | tar.zst 的 zstd 解码 | MIT |
| `tar` | 0.4.x | tar 流式解析 | MIT OR Apache-2.0 |
| `memmap2` | 0.9.x | RAR 分卷只读内存映射 | MIT OR Apache-2.0 |
| `serde`、`serde_json` | 1.x | 包内修改指令与 JSON 结果序列化 | MIT OR Apache-2.0 |

- 网络位置（0.13.0 新增；SFTP 使用 `russh` 与 `ring`，WebDAV / FTP 使用 `ureq` 与 `rustls`）：

| crate | 版本 | 用途 | 许可 |
| --- | --- | --- | --- |
| `arke-remote` | 上游固定提交 | SFTP / WebDAV / FTP 连接、目录读写、上传下载 | AGPL-3.0-only |
| `russh` | 0.65.4 | SSH / SFTP 客户端（`ring` 加密后端） | Apache-2.0 |
| `russh-sftp` | 3.0.1 | SFTP 协议编解码 | Apache-2.0 |
| `russh-cryptovec`、`russh-util` | 0.62.0 / 0.52.0 | SSH 缓冲区与运行时工具 | Apache-2.0 |
| `ring` | 0.17.14 | SSH 使用的密码学原语（含少量汇编） | Apache-2.0 AND ISC |
| `ureq`、`ureq-proto` | 3.6.0 / 0.7.2 | HTTP、HTTPS、WebDAV 客户端 | MIT OR Apache-2.0 |
| `rustls` | 0.23.49 | TLS 实现，默认加密提供者为 `aws-lc-rs` | Apache-2.0 OR ISC OR MIT |
| `rustls-webpki` | 0.103.17 | 证书路径校验 | ISC |
| `webpki-roots` | 1.0.12 | 内置 Mozilla 根证书 | CDLA-Permissive-2.0 |
| `aws-lc-rs` | 1.20.0 | `rustls` 的加密提供者（含 C 与汇编代码，构建时编译） | ISC AND (Apache-2.0 OR ISC) |
| `tokio` | 1.55.0 | SSH 异步运行时 | MIT |
| `roxmltree` | 0.21.3 | WebDAV XML（PROPFIND / multistatus）解析 | MIT OR Apache-2.0 |
| `parking_lot` | 0.12.5 | 同步原语 | MIT OR Apache-2.0 |
| `rust-i18n` | 4.2.4 | 上游错误文案 | MIT |
| `md5` | 0.8.1 | 明文 FTP 与 WebDAV 摘要 | Apache-2.0 OR MIT |
| `data-encoding`、`utf8-zero` | 2.11.1 / 0.8.1 | Base64 编码与字符串处理 | MIT；MIT OR Apache-2.0 |
| `flume` | 0.12.0 | 通道 | Apache-2.0 OR MIT |
| `ssh-key` | 0.7.0-rc.12 | SSH 公钥与指纹 | Apache-2.0 OR MIT |
| `curve25519-dalek`、`ed25519-dalek`、`subtle` | 5.1.0 / 3.0.0 / 2.6.1 | SSH 密钥交换、签名与常量时间比较 | BSD-3-Clause |
| `sha2`、`hmac`、`aead`、`aes`、`aes-gcm`、`chacha20`、`poly1305`、`des`、`p256`、`p384`、`p521`、`zeroize` 等 | 随 `russh`、`rustls` 传递引入 | 密码学原语 | MIT OR Apache-2.0（部分为 Apache-2.0 OR MIT） |

完整的 crate 依赖树与许可字段可通过 `cd rust && cargo tree` 或 `cargo metadata` 查看。各 crate 的许可全文随其源码分发，也可从 crates.io 对应版本页面获取。

## 6. 打包产物说明

- `app/src/main/jniLibs/{arm64-v8a,x86_64}/libarke_android.so` 由 `rust/arke-android-bridge` 交叉编译得到，包含上述 Arke crate 的代码，受 AGPL-3.0-only 约束。
- `app/src/main/res/drawable/ic_arke_*.xml` 为从上游设计规范转换得到的派生图标；应用启动图标（`drawable-nodpi/ic_launcher_foreground.png`）与内置默认背景图（`drawable-nodpi/wallpaper_default.webp`）为本项目自备图片，不来自上游；其余界面图标、颜色与字体定义由本项目自制，未引入第三方商业字体或付费素材。
- Release APK 使用项目维护者保管的签名密钥签名，密钥库与口令不纳入版本控制。

## 联系

如对许可或归属有疑问，请通过 GitHub Issue 联系维护者：<https://github.com/sslongxx/LxManager/issues>
