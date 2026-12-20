# 第三方许可

## 轻阅查看器 · Leaf viewer（sslongxx/qingyue）

Arke Android 的「轻阅版」PDF 阅读器（`app/src/main/java/com/arke/android/ui/preview/pdf/`）
移植并改写了 [sslongxx/qingyue](https://github.com/sslongxx/qingyue) 的 PDF 阅读实现
（PdfPageView、ZoomScrollView、PageOverviewView、PageOverviewGeometry、PageOverviewPainter、
ThumbCache、FastScrollGeometry、FastScrollPainter、NightFilter、RenderWindow、Bookmarks、QuickSteps 等）。

```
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

## Arke（Koimsurai/Arke）

本工程复用其 `arke-formats`、`arke-core` 等 Rust crate，采用 **AGPL-3.0**。

### 视觉素材与设计令牌

0.9.0 起，`app/src/main/res/drawable/ic_arke_*.xml` 中的彩色文件类型图标、琥珀色文件夹图标与单色线框界面图标，
以及 `ui/theme/Theme.kt` 里的配色、间距、圆角、字号与强调色预设，均由原版 Arke 桌面应用
（`crates/ui/assets`、`crates/ui/src/theme.rs`、`file_art.rs`、`crates/core/src/file_look.rs`）的素材与设计规范
转换而来（SVG 模板按 OKLCH 规则着色后转为 Android VectorDrawable；未复制其 Rust 源码）。
这些派生素材同样以 **AGPL-3.0** 分发，版权归 Koimsurai 及 Arke 贡献者所有。

轻阅版 PDF 阅读器的界面壳（`QingYuePdfReader.kt` 等）在 0.9.0 中做了配色与对话框风格改写，
使其跟随 Arke 主题与强调色；手势、渲染与阅读逻辑仍来自 sslongxx/qingyue（MIT）。
