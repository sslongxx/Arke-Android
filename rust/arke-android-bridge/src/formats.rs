//! 预览相关的第二批格式：Office Open XML、EPUB 封面、压缩包目录、图片信息。
//!
//! 解析全部交给上游 crate（`arke-formats` / `arke-core::archive`），
//! 这里只负责把结果转成 WebView 能显示的整页 HTML 或纯文本。

use std::fmt::Write as _;
use std::io::Cursor;

use arke_formats::office::{self, Block, Cell, Document, OfficeKind, Presentation, Span, Workbook};

use crate::preview::{esc, page};

/// 压缩包最多列出的条目数，避免超大压缩包把 HTML 撑爆。
const MAX_ARCHIVE_ITEMS: usize = 1500;

// ───────────────────────── Office ─────────────────────────

/// 渲染 Office Open XML 文档 / 工作簿 / 演示文稿；不认识或读取失败时返回说明页。
#[must_use]
pub fn office_to_html(name: &str, bytes: &[u8]) -> String {
    let Some(kind) = office::office_kind(name) else {
        return page(
            name,
            Some("Office"),
            "<div class=\"notice\">这个文件不是受支持的 Office Open XML 格式（.doc/.xls/.ppt 旧格式暂不支持）。</div>",
        );
    };
    let label = match kind {
        OfficeKind::Document => "Word 文档",
        OfficeKind::Workbook => "Excel 工作簿",
        OfficeKind::Presentation => "PowerPoint 演示文稿",
    };
    let reader = Cursor::new(bytes);
    match kind {
        OfficeKind::Document => match office::read_document(reader) {
            Ok(doc) => page(name, Some(label), &render_document(&doc)),
            Err(err) => failure(name, label, &err),
        },
        OfficeKind::Workbook => match office::read_workbook(reader, 0) {
            Ok(book) => page(name, Some(label), &render_workbook(&book)),
            Err(err) => failure(name, label, &err),
        },
        OfficeKind::Presentation => match office::read_presentation(reader) {
            Ok(deck) => page(name, Some(label), &render_presentation(&deck)),
            Err(err) => failure(name, label, &err),
        },
    }
}

fn failure(name: &str, label: &str, err: &office::OfficeError) -> String {
    page(
        name,
        Some(label),
        &format!(
            "<div class=\"notice\">无法读取这个文件：{}</div>",
            esc(&err.to_string())
        ),
    )
}

fn spans_html(spans: &[Span]) -> String {
    let mut out = String::new();
    for span in spans {
        let mut piece = esc(&span.text).replace('\n', "<br>");
        if span.italic {
            piece = format!("<em>{piece}</em>");
        }
        if span.bold {
            piece = format!("<strong>{piece}</strong>");
        }
        out.push_str(&piece);
    }
    out
}

fn render_document(doc: &Document) -> String {
    let mut out = String::new();
    for block in &doc.blocks {
        match block {
            Block::Heading { level, spans } => {
                let level = (*level).clamp(1, 6);
                let _ = write!(out, "<h{level}>{}</h{level}>", spans_html(spans));
            }
            Block::Paragraph(spans) => {
                if spans.is_empty() {
                    out.push_str("<p>&nbsp;</p>");
                } else {
                    let _ = write!(out, "<p>{}</p>", spans_html(spans));
                }
            }
            Block::ListItem { depth, spans } => {
                let indent = usize::from(*depth) * 18;
                let _ = write!(
                    out,
                    "<div class=\"li\" style=\"margin-left:{indent}px\">• {}</div>",
                    spans_html(spans)
                );
            }
            Block::Table(rows) => {
                out.push_str("<div class=\"table\"><table><tbody>");
                for row in rows {
                    out.push_str("<tr>");
                    for cell in row {
                        let _ = write!(out, "<td>{}</td>", esc(cell).replace('\n', "<br>"));
                    }
                    out.push_str("</tr>");
                }
                out.push_str("</tbody></table></div>");
            }
            Block::PageBreak => out.push_str("<hr class=\"pagebreak\">"),
            Block::Image => out.push_str("<div class=\"img-alt\">［图片］</div>"),
        }
    }
    if doc.blocks.is_empty() {
        out.push_str("<div class=\"notice\">文档里没有可显示的文字。</div>");
    }
    if doc.truncated {
        out.push_str("<p class=\"meta\">内容较长，仅显示预览部分。</p>");
    }
    out
}

fn render_workbook(book: &Workbook) -> String {
    let mut out = String::new();
    let sheet_name = book
        .names
        .get(book.index)
        .cloned()
        .unwrap_or_else(|| format!("工作表 {}", book.index + 1));
    let sheet_total = book.names.len().max(1);
    let _ = write!(
        out,
        "<h2>{}<span class=\"meta\">（{}/{}）</span></h2>",
        esc(&sheet_name),
        book.index + 1,
        sheet_total
    );
    out.push_str("<div class=\"table\"><table><tbody>");
    for row in &book.sheet.rows {
        out.push_str("<tr>");
        for cell in row {
            cell_html(&mut out, cell);
        }
        out.push_str("</tr>");
    }
    out.push_str("</tbody></table></div>");
    if book.sheet.rows.is_empty() {
        out.push_str("<div class=\"notice\">这张工作表是空的。</div>");
    }
    if book.sheet.truncated || book.sheet.more_rows || book.sheet.more_cols {
        out.push_str("<p class=\"meta\">表格较大，仅显示左上角的部分单元格。</p>");
    }
    out
}

fn cell_html(out: &mut String, cell: &Cell) {
    let class = if cell.numeric { " class=\"num\"" } else { "" };
    let text = esc(&cell.text).replace('\n', "<br>");
    let _ = write!(out, "<td{class}>{text}</td>");
}

fn render_presentation(deck: &Presentation) -> String {
    let mut out = String::new();
    let _ = write!(out, "<p class=\"meta\">共 {} 张幻灯片</p>", deck.count);
    for (index, slide) in deck.slides.iter().enumerate() {
        let _ = write!(
            out,
            "<section class=\"slide\"><div class=\"meta\">第 {} 张</div>",
            index + 1
        );
        if !slide.title.is_empty() {
            let _ = write!(out, "<h2>{}</h2>", esc(&slide.title));
        }
        for (depth, line) in &slide.lines {
            let indent = usize::from(*depth) * 16;
            let _ = write!(
                out,
                "<p style=\"margin-left:{indent}px\">{}</p>",
                esc(line).replace('\n', "<br>")
            );
        }
        if slide.title.is_empty() && slide.lines.is_empty() {
            out.push_str("<p class=\"meta\">（这张幻灯片没有文字）</p>");
        }
        out.push_str("</section>");
    }
    if deck.slides.is_empty() {
        out.push_str("<div class=\"notice\">演示文稿里没有可显示的幻灯片。</div>");
    }
    if deck.truncated {
        out.push_str("<p class=\"meta\">演示文稿较大，仅显示前面的部分幻灯片。</p>");
    }
    out
}

// ───────────────────────── EPUB ─────────────────────────

/// EPUB 的封面图（JPEG / PNG / GIF / WebP 原始字节）；没有封面返回 `None`。
#[must_use]
pub fn epub_cover(bytes: &[u8]) -> Option<Vec<u8>> {
    arke_formats::epub::epub_cover(Cursor::new(bytes)).map(|cover| cover.jpeg)
}

// ───────────────────────── 压缩包 ─────────────────────────

/// 列出压缩包内容（zip / tar / tar.gz / 7z 等）；需要外部工具的格式给出说明。
#[must_use]
pub fn archive_to_html(name: &str, bytes: &[u8]) -> String {
    use arke_core::archive;

    let Some(kind) = archive::archive_kind(name) else {
        return page(
            name,
            Some("压缩包"),
            "<div class=\"notice\">不认识的压缩包格式。</div>",
        );
    };
    if kind.needs_path() {
        return page(
            name,
            Some(kind.label()),
            &format!(
                "<div class=\"notice\">{} 需要外部解压工具（桌面版用系统自带的 tar/bsdtar），Android 上暂不支持预览列表，可以先分享给其他应用打开。</div>",
                esc(kind.label())
            ),
        );
    }
    let reader = Cursor::new(bytes.to_vec());
    let decode = |raw: &[u8]| String::from_utf8_lossy(raw).into_owned();
    match archive::list(kind, reader, MAX_ARCHIVE_ITEMS, &decode) {
        Ok(listing) => page(name, Some(kind.label()), &render_archive(listing)),
        Err(err) => page(
            name,
            Some(kind.label()),
            &format!(
                "<div class=\"notice\">读取压缩包失败：{}</div>",
                esc(&err.to_string())
            ),
        ),
    }
}

fn render_archive(listing: arke_core::archive::ArchiveListing) -> String {
    let files = listing.files;
    let dirs = listing.dirs;
    let total = listing.size;
    let complete = listing.complete;
    let listing = listing.into_tree_order();
    let shown = listing.items.len();

    let mut out = String::new();
    let _ = write!(
        out,
        "<p class=\"meta\">{} 个文件 · {} 个文件夹 · 解压后约 {}{}</p>",
        files,
        dirs,
        human_size(total),
        if complete { "" } else { "（未读完全部内容）" }
    );
    out.push_str("<div class=\"table\"><table><tbody>");
    for item in listing.items.iter().take(MAX_ARCHIVE_ITEMS) {
        let base = item.path.rsplit('/').next().unwrap_or(&item.path);
        let depth = item.path.matches('/').count();
        let indent = depth * 14;
        let mark = if item.is_dir { "▸ " } else { "" };
        let size = if item.is_dir {
            "—".to_owned()
        } else {
            human_size(item.size)
        };
        let _ = write!(
            out,
            "<tr><td class=\"arc-path\" style=\"padding-left:{}px\">{}{}</td><td class=\"num\">{}</td></tr>",
            indent,
            mark,
            esc(base),
            size
        );
    }
    out.push_str("</tbody></table></div>");
    if shown >= MAX_ARCHIVE_ITEMS || !complete {
        out.push_str("<p class=\"meta\">仅列出前面的部分条目。</p>");
    }
    out
}

fn human_size(bytes: u64) -> String {
    const UNITS: [&str; 4] = ["B", "KB", "MB", "GB"];
    let mut value = bytes as f64;
    let mut unit = 0usize;
    while value >= 1024.0 && unit + 1 < UNITS.len() {
        value /= 1024.0;
        unit += 1;
    }
    if unit == 0 {
        format!("{bytes} B")
    } else {
        format!("{value:.1} {}", UNITS[unit])
    }
}

// ───────────────────────── 相机 RAW 嵌入预览 ─────────────────────────

/// 读取相机 RAW（CR2/NEF/ARW/DNG/ORF/RW2/RAF/CR3 等）内嵌的 JPEG 预览；没有返回 None。
#[must_use]
pub fn raw_preview(path: &str) -> Option<Vec<u8>> {
    let mut file = std::fs::File::open(path).ok()?;
    arke_formats::raw::embedded_preview(&mut file).map(|preview| preview.jpeg)
}

/// RAW 预览的方向与拍摄信息 JSON：`{"ok":true,"orientation":1,"width":6000,"height":4000,"lines":["..."]}`。
#[must_use]
pub fn raw_meta_json(path: &str) -> String {
    let mut file = match std::fs::File::open(path) {
        Ok(file) => file,
        Err(err) => {
            return format!(
                "{{\"ok\":false,\"error\":\"{}\"}}",
                crate::catalog::push_json_escaped_owned(&err.to_string())
            );
        }
    };
    let Some(preview) = arke_formats::raw::embedded_preview(&mut file) else {
        return "{\"ok\":false,\"error\":\"这个 RAW 文件里没有可显示的嵌入预览\"}".to_owned();
    };
    let mut out = String::from("{\"ok\":true,\"orientation\":");
    out.push_str(&preview.orientation.unwrap_or(1).to_string());
    out.push_str(",\"width\":");
    match preview.size {
        Some((w, h)) => out.push_str(&format!("{w},\"height\":{h}")),
        None => out.push_str("0,\"height\":0"),
    }
    out.push_str(",\"lines\":[");
    let mut lines: Vec<String> = Vec::new();
    if let Some((w, h)) = preview.size {
        lines.push(format!("尺寸：{w} × {h}"));
    }
    if let Some(info) = &preview.info {
        if let Some(taken) = &info.taken {
            lines.push(format!("拍摄：{taken}"));
        }
        if let Some(camera) = &info.camera {
            lines.push(format!("相机：{camera}"));
        }
        if let Some(lens) = &info.lens {
            lines.push(format!("镜头：{lens}"));
        }
        if let Some(exposure) = &info.exposure {
            lines.push(format!("参数：{exposure}"));
        }
    }
    for (i, line) in lines.iter().enumerate() {
        if i > 0 {
            out.push(',');
        }
        out.push('"');
        crate::catalog::push_json_escaped(&mut out, line);
        out.push('"');
    }
    out.push_str("]}");
    out
}

// ───────────────────────── 图片信息 ─────────────────────────

/// 从文件头读取尺寸与相机信息，每行一条「键：值」；读不到返回空串。
#[must_use]
pub fn photo_info_text(head: &[u8]) -> String {
    let mut lines: Vec<String> = Vec::new();
    let mut cursor = Cursor::new(head);
    if let Some(header) = arke_formats::photo_header::read(&mut cursor) {
        lines.push(format!("尺寸：{} × {}", header.width, header.height));
    }
    if let Some(block) = exif_block(head)
        && let Some(info) = arke_formats::exif::parse(block)
    {
        if let Some(taken) = info.taken {
            lines.push(format!("拍摄：{taken}"));
        }
        if let Some(camera) = info.camera {
            lines.push(format!("相机：{camera}"));
        }
        if let Some(lens) = info.lens {
            lines.push(format!("镜头：{lens}"));
        }
        if let Some(exposure) = info.exposure {
            lines.push(format!("参数：{exposure}"));
        }
    }
    lines.join("\n")
}

/// 找到 EXIF 的 TIFF 块：JPEG 走 APP1，TIFF/RAW 文件本身就是。
fn exif_block(head: &[u8]) -> Option<&[u8]> {
    if head.starts_with(b"II*\0") || head.starts_with(b"MM\0*") {
        return Some(head);
    }
    if !head.starts_with(&[0xFF, 0xD8]) {
        return None;
    }
    let mut i = 2usize;
    while i + 4 <= head.len() {
        if head[i] != 0xFF {
            i += 1;
            continue;
        }
        let mut marker = *head.get(i + 1)?;
        while marker == 0xFF {
            i += 1;
            marker = *head.get(i + 1)?;
        }
        if marker == 0xD8 || marker == 0x01 || (0xD0..=0xD7).contains(&marker) {
            i += 2;
            continue;
        }
        if marker == 0xDA || marker == 0xD9 {
            break;
        }
        let len = usize::from(u16::from_be_bytes([*head.get(i + 2)?, *head.get(i + 3)?]));
        if len < 2 {
            break;
        }
        let end = (i + 2 + len).min(head.len());
        let payload = head.get(i + 4..end)?;
        if marker == 0xE1 && payload.starts_with(b"Exif\0\0") {
            return payload.get(6..);
        }
        i += 2 + len;
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write as _;

    #[test]
    fn rejects_unknown_office_names() {
        let html = office_to_html("a.txt", b"hello");
        assert!(html.contains("不是受支持的 Office"));
    }

    #[test]
    fn reads_simple_docx() {
        // 最小 docx：只含 word/document.xml
        let mut buf = Cursor::new(Vec::new());
        {
            let mut zip = zip::ZipWriter::new(&mut buf);
            let options = zip::write::SimpleFileOptions::default();
            zip.start_file("word/document.xml", options).unwrap();
            let xml = "<?xml version=\"1.0\"?><w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body><w:p><w:r><w:t>你好 Arke</w:t></w:r></w:p></w:body></w:document>";
            zip.write_all(xml.as_bytes())
            .unwrap();
            zip.finish().unwrap();
        }
        let html = office_to_html("测试.docx", buf.get_ref());
        assert!(html.contains("Word 文档"), "{html}");
        assert!(html.contains("你好 Arke"), "{html}");
    }

    #[test]
    fn lists_simple_zip() {
        let mut buf = Cursor::new(Vec::new());
        {
            let mut zip = zip::ZipWriter::new(&mut buf);
            let options = zip::write::SimpleFileOptions::default();
            zip.start_file("docs/readme.txt", options).unwrap();
            zip.write_all(b"hi").unwrap();
            zip.finish().unwrap();
        }
        let html = archive_to_html("demo.zip", buf.get_ref());
        assert!(html.contains("readme.txt"), "{html}");
        assert!(html.contains("docs"), "{html}");
    }

    #[test]
    fn photo_info_reads_jpeg_size() {
        // 手工拼一个只有 SOF0 的 JPEG 头：宽 2 高 3
        let mut jpeg = vec![0xFF, 0xD8];
        jpeg.extend_from_slice(&[0xFF, 0xC0, 0x00, 0x11, 0x08, 0x00, 0x03, 0x00, 0x02]);
        jpeg.extend_from_slice(&[0x03, 0x01, 0x11, 0x00, 0x02, 0x11, 0x00, 0x03, 0x11, 0x00]);
        jpeg.extend_from_slice(&[0xFF, 0xD9]);
        let text = photo_info_text(&jpeg);
        assert!(text.contains("2 × 3") || text.contains("3 × 2"), "{text}");
    }

    #[test]
    fn human_sizes() {
        assert_eq!(human_size(512), "512 B");
        assert_eq!(human_size(2048), "2.0 KB");
    }
}
