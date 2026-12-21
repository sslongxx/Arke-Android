//! 把文本文件渲染成可放进 Android WebView 的 HTML。
//!
//! 解析完全交给 `arke-formats`（Markdown 块树、文本编码识别、代码块高亮），
//! 这里只做两件它不做的事：把块树转成 HTML，以及套一层阅读样式。

use std::fmt::Write as _;
use std::ops::Range;

use arke_formats::highlight::{self, Token, lang_for};
use arke_formats::markdown::{self, Align, Block, Inline, Item};
use arke_formats::text::decode_text;

const BRIDGE_LABEL: &str = concat!("Arke Android 毛坯 ", env!("CARGO_PKG_VERSION"));

/// arke-formats 不认识系统旧代码页；Android 上先按 UTF-8 有损解码兜底。
fn legacy_decode(bytes: &[u8]) -> String {
    String::from_utf8_lossy(bytes).into_owned()
}

/// 渲染入口：文件名只用于页头展示，字节内容交给 arke-formats 识别编码并解析。
#[must_use]
pub fn markdown_to_html(name: &str, bytes: &[u8]) -> String {
    let (body, encoding) = match decode_text(bytes, &legacy_decode) {
        Some((text, encoding)) => {
            let doc = markdown::parse(&text);
            let mut blocks = String::new();
            render_blocks(&doc.blocks, &mut blocks);
            (blocks, Some(encoding.label()))
        }
        None => (
            "<div class=\"notice\">这个文件看起来是二进制内容，当前毛坯版只预览文本。</div>"
                .to_owned(),
            None,
        ),
    };
    page(name, encoding, &body)
}

/// 代码 / 纯文本预览时的最高亮字节数：再长的文本直接转义输出，避免高亮拖慢预览。
const MAX_HIGHLIGHT_BYTES: usize = 256 * 1024;

/// 纯文本 / 代码预览：保留换行，按扩展名做高亮；不认识的语言只做转义。
#[must_use]
pub fn code_to_html(name: &str, bytes: &[u8]) -> String {
    let (body, encoding) = match decode_text(bytes, &legacy_decode) {
        Some((text, encoding)) => {
            let ext = name.rsplit_once('.').map_or(name, |(_, ext)| ext);
            let html = match lang_for(ext) {
                Some(lang) if text.len() <= MAX_HIGHLIGHT_BYTES => {
                    let marks = highlight::highlight(&text, lang);
                    format!("<pre><code>{}</code></pre>", code_html(&text, &marks))
                }
                _ => format!("<pre><code>{}</code></pre>", esc(&text)),
            };
            (html, Some(encoding.label()))
        }
        None => (
            "<div class=\"notice\">这个文件看起来是二进制内容，当前毛坯版只预览文本。</div>"
                .to_owned(),
            None,
        ),
    };
    page(name, encoding, &body)
}

/// 文本预览入口：Markdown 走块解析渲染，其余文本 / 代码按原样保留换行并高亮。
#[must_use]
pub fn text_to_html(name: &str, bytes: &[u8]) -> String {
    let ext = name.rsplit_once('.').map_or("", |(_, ext)| ext).to_ascii_lowercase();
    if ext == "md" || ext == "markdown" {
        markdown_to_html(name, bytes)
    } else {
        code_to_html(name, bytes)
    }
}

/// 预览失败时给 WebView 的最小错误页。
#[must_use]
pub fn error_html(message: &str) -> String {
    page(
        "预览失败",
        None,
        &format!("<div class=\"notice\">{}</div>", esc(message)),
    )
}

pub(crate) fn page(name: &str, encoding: Option<&str>, body: &str) -> String {
    let meta = match encoding {
        Some(enc) => format!("{enc} · {BRIDGE_LABEL}"),
        None => BRIDGE_LABEL.to_owned(),
    };
    format!(
        "<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">\
         <meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\
         <style>{CSS}</style></head><body>\
         <header><div class=\"name\">{}</div><div class=\"meta\">{}</div></header>\
         <main>{body}</main></body></html>",
        esc(name),
        esc(&meta),
    )
}

fn render_blocks(blocks: &[Block], out: &mut String) {
    for block in blocks {
        match block {
            Block::Heading { level, text } => {
                let level = (*level).clamp(1, 6);
                let _ = write!(out, "<h{level}>{}</h{level}>", inline_html(text));
            }
            Block::Paragraph(text) => {
                let _ = write!(out, "<p>{}</p>", inline_html(text));
            }
            Block::Quote(inner) => {
                out.push_str("<blockquote>");
                render_blocks(inner, out);
                out.push_str("</blockquote>");
            }
            Block::List { start, items } => {
                match start {
                    Some(n) => {
                        let _ = write!(out, "<ol start=\"{n}\">");
                    }
                    None => out.push_str("<ul>"),
                }
                for item in items {
                    render_item(item, out);
                }
                out.push_str(if start.is_some() { "</ol>" } else { "</ul>" });
            }
            Block::Code { lang, text, marks } => {
                let class = if lang.is_empty() {
                    String::new()
                } else {
                    format!(" class=\"language-{}\"", esc_attr(lang))
                };
                let _ = write!(
                    out,
                    "<pre><code{class}>{}</code></pre>",
                    code_html(text, marks)
                );
            }
            Block::Rule => out.push_str("<hr>"),
            Block::Table {
                aligns,
                head,
                rows,
            } => {
                out.push_str("<div class=\"table\"><table><thead><tr>");
                for (ix, cell) in head.iter().enumerate() {
                    let align = aligns.get(ix).map_or("", |a| align_style(*a));
                    let _ = write!(out, "<th{align}>{}</th>", inline_html(cell));
                }
                out.push_str("</tr></thead><tbody>");
                for row in rows {
                    out.push_str("<tr>");
                    for (ix, cell) in row.iter().enumerate() {
                        let align = aligns.get(ix).map_or("", |a| align_style(*a));
                        let _ = write!(out, "<td{align}>{}</td>", inline_html(cell));
                    }
                    out.push_str("</tr>");
                }
                out.push_str("</tbody></table></div>");
            }
        }
    }
}

fn render_item(item: &Item, out: &mut String) {
    out.push_str("<li>");
    match item.task {
        Some(true) => out.push_str("<span class=\"task\">☑</span> "),
        Some(false) => out.push_str("<span class=\"task\">☐</span> "),
        None => {}
    }
    render_blocks(&item.blocks, out);
    out.push_str("</li>");
}

fn inline_html(inline: &Inline) -> String {
    let mut out = String::new();
    let mut at = 0usize;
    for run in &inline.runs {
        let end = at.saturating_add(run.len).min(inline.text.len());
        let Some(piece) = inline.text.get(at..end) else {
            at = end;
            continue;
        };
        let mut html = esc(piece);
        let style = run.style;
        if style.code {
            html = format!("<code>{html}</code>");
        }
        if style.strike {
            html = format!("<del>{html}</del>");
        }
        if style.emph {
            html = format!("<em>{html}</em>");
        }
        if style.strong {
            html = format!("<strong>{html}</strong>");
        }
        if style.image {
            html = format!("<span class=\"img-alt\">{html}</span>");
        }
        if let Some(ix) = style.link
            && let Some(href) = inline.links.get(ix).and_then(|url| safe_href(url))
        {
            html = format!("<a href=\"{href}\">{html}</a>");
        }
        out.push_str(&html);
        at = end;
    }
    out
}

fn code_html(text: &str, marks: &[(Range<usize>, Token)]) -> String {
    let mut out = String::new();
    let mut at = 0usize;
    for (range, token) in marks {
        let start = range.start.max(at).min(text.len());
        let end = range.end.max(start).min(text.len());
        if at < start && let Some(plain) = text.get(at..start) {
            out.push_str(&esc(plain));
        }
        if let Some(piece) = text.get(start..end) {
            let _ = write!(
                out,
                "<span class=\"{}\">{}</span>",
                token_class(*token),
                esc(piece)
            );
        }
        at = end;
    }
    if let Some(rest) = text.get(at..) {
        out.push_str(&esc(rest));
    }
    out
}

fn token_class(token: Token) -> &'static str {
    match token {
        Token::Comment => "tok-comment",
        Token::String => "tok-string",
        Token::Number => "tok-number",
        Token::Keyword => "tok-keyword",
    }
}

fn align_style(align: Align) -> &'static str {
    match align {
        Align::None => "",
        Align::Left => " style=\"text-align:left\"",
        Align::Center => " style=\"text-align:center\"",
        Align::Right => " style=\"text-align:right\"",
    }
}

/// 只放行常见的安全链接协议，其余只保留文字。
fn safe_href(url: &str) -> Option<String> {
    let trimmed = url.trim();
    let lower = trimmed.to_ascii_lowercase();
    if lower.starts_with("https://") || lower.starts_with("http://") || lower.starts_with("mailto:")
    {
        Some(esc_attr(trimmed))
    } else {
        None
    }
}

pub(crate) fn esc(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    for ch in text.chars() {
        match ch {
            '&' => out.push_str("&amp;"),
            '<' => out.push_str("&lt;"),
            '>' => out.push_str("&gt;"),
            '"' => out.push_str("&quot;"),
            '\'' => out.push_str("&#39;"),
            _ => out.push(ch),
        }
    }
    out
}

pub(crate) fn esc_attr(text: &str) -> String {
    esc(text)
}

const CSS: &str = r#"
:root { color-scheme: light dark; }
* { box-sizing: border-box; }
body {
  margin: 0; padding: 18px 18px 40px;
  font-family: system-ui, -apple-system, "Segoe UI", Roboto, "Noto Sans CJK SC", sans-serif;
  font-size: 15px; line-height: 1.75;
  color: #1c1917; background: #fffdfb;
  word-wrap: break-word;
}
header { padding-bottom: 10px; margin-bottom: 14px; border-bottom: 1px solid #e7e5e4; }
header .name { font-size: 17px; font-weight: 650; color: #c2410c; }
header .meta { margin-top: 2px; font-size: 12px; color: #78716c; }
h1, h2, h3, h4, h5, h6 { line-height: 1.35; margin: 1.35em 0 0.55em; }
h1 { font-size: 1.55em; } h2 { font-size: 1.35em; } h3 { font-size: 1.15em; }
p { margin: 0.7em 0; }
a { color: #c2410c; text-decoration: underline; text-underline-offset: 2px; }
code {
  font-family: ui-monospace, "Roboto Mono", "Noto Sans Mono", monospace;
  font-size: 0.9em; padding: 0.12em 0.35em; border-radius: 4px;
  background: #f5f0eb; color: #9a3412;
}
pre {
  margin: 0.9em 0; padding: 12px 14px; overflow-x: auto;
  border-radius: 10px; background: #f7f3ef; border: 1px solid #eee7e1;
}
pre code { padding: 0; background: none; color: inherit; font-size: 0.88em; white-space: pre; }
blockquote {
  margin: 0.9em 0; padding: 0.15em 0.95em; color: #57534e;
  border-left: 3px solid #f0b58e; background: #fdf7f2; border-radius: 0 6px 6px 0;
}
blockquote p { margin: 0.4em 0; }
ul, ol { padding-left: 1.45em; margin: 0.7em 0; }
li { margin: 0.22em 0; }
li > p { margin: 0.2em 0; }
li > ul, li > ol { margin: 0.2em 0; }
.task { color: #c2410c; }
hr { border: none; border-top: 1px solid #e7e5e4; margin: 1.4em 0; }
.table { overflow-x: auto; margin: 0.9em 0; }
table { border-collapse: collapse; font-size: 0.92em; }
th, td { padding: 6px 11px; border: 1px solid #e0d9d2; }
th { background: #f8f3ee; font-weight: 600; }
.notice {
  padding: 14px 16px; border-radius: 10px;
  background: #fdf3ec; border: 1px solid #f3d3bd; color: #9a3412;
}
.img-alt { color: #78716c; font-style: italic; }
.tok-comment { color: #78716c; font-style: italic; }
.tok-string { color: #15803d; }
.tok-number { color: #b45309; }
.tok-keyword { color: #c2410c; font-weight: 600; }
@media (prefers-color-scheme: dark) {
  body { color: #ece8e4; background: #171412; }
  header { border-color: #332c27; }
  header .meta { color: #a8a29e; }
  a { color: #fb923c; }
  code { background: #2a221d; color: #fdba74; }
  pre { background: #201a16; border-color: #352b24; }
  blockquote { color: #c7c0ba; background: #211a16; border-left-color: #9a4a1f; }
  th, td { border-color: #3a312b; }
  th { background: #241d18; }
  hr { border-top-color: #332c27; }
  .notice { background: #2c1c12; border-color: #5a3319; color: #fdba74; }
  .tok-comment { color: #a8a29e; }
  .tok-string { color: #86efac; }
  .tok-number { color: #fdba74; }
  .tok-keyword { color: #fb923c; }
}
"#;

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn renders_markdown_blocks() {
        let md = "# 标题\n\n**粗体** 和 *斜体* 和 `代码` 和 ~~删除~~ 和 [链接](https://example.com)\n\n\
                  - 项目一\n- [x] 已完成\n\n| 左 | 右 |\n|:--|--:|\n| 1 | 2 |\n\n\
                  ```rust\nfn main() { let x = 1; }\n```\n\n> 引用\n\n---\n";
        let html = markdown_to_html("演示.md", md.as_bytes());
        assert!(html.contains("<h1>标题</h1>"));
        assert!(html.contains("<strong>粗体</strong>"));
        assert!(html.contains("<em>斜体</em>"));
        assert!(html.contains("<code>代码</code>"));
        assert!(html.contains("<del>删除</del>"));
        assert!(html.contains("<a href=\"https://example.com\">链接</a>"));
        assert!(html.contains("<li><p>项目一</p></li>"));
        assert!(html.contains("☑"));
        assert!(html.contains("<th style=\"text-align:left\">左</th>"));
        assert!(html.contains("<td style=\"text-align:right\">2</td>"));
        assert!(html.contains("<pre><code class=\"language-rust\">"));
        assert!(html.contains("<blockquote>"));
        assert!(html.contains("<hr>"));
        assert!(html.contains("UTF-8 · Arke Android 毛坯"));
    }

    #[test]
    fn renders_code_preview_with_line_breaks() {
        let html = text_to_html("main.rs", b"fn main() {\n    let x = 1;\n}");
        assert!(html.contains("<pre><code>"), "{html}");
        assert!(html.contains("<span class=\"tok-keyword\">fn</span>"), "{html}");
        assert!(html.contains("\n    "), "换行需要保留");
        // Markdown 仍然走块解析
        let md = text_to_html("notes.md", "# 标题\n\n正文".as_bytes());
        assert!(md.contains("<h1>标题</h1>"));
    }

    #[test]
    fn escapes_code_and_handles_unknown_language() {
        let html = text_to_html("x.txt", b"a < b & c\nsecond line");
        assert!(html.contains("a &lt; b &amp; c\nsecond line"), "{html}");
        assert!(!html.contains("<span"));
    }

    #[test]
    fn escapes_html_in_text() {
        let html = markdown_to_html("x.md", b"1 < 2 & 3 > 2 **a<b**");
        assert!(html.contains("1 &lt; 2 &amp; 3 &gt; 2"));
        assert!(html.contains("<strong>a&lt;b</strong>"));
        let raw = markdown_to_html("x.md", b"<script>alert(1)</script>");
        assert!(!raw.contains("<script>"));
    }

    #[test]
    fn drops_unsafe_links() {
        let html = markdown_to_html("x.md", b"[click](javascript:alert(1))");
        assert!(!html.contains("javascript:"));
        assert!(html.contains("click"));
        assert!(!html.contains("<a "));
    }

    #[test]
    fn reports_binary_content() {
        let html = markdown_to_html("x.bin", &[0u8, 1, 2, 3, 0xFF]);
        assert!(html.contains("二进制内容"));
        assert!(html.contains("x.bin"));
    }

    #[test]
    fn decodes_utf16_with_bom() {
        let bytes: Vec<u8> = [0xFF, 0xFE]
            .into_iter()
            .chain("# 你好".encode_utf16().flat_map(u16::to_le_bytes))
            .collect();
        let html = markdown_to_html("u16.md", &bytes);
        assert!(html.contains("<h1>你好</h1>"));
        assert!(html.contains("UTF-16 LE"));
    }
}
