//! 文本编辑器用的语法高亮：把 `arke-formats::highlight` 的分词结果转成 Kotlin 能直接
//! 套到 `Spannable` 上的下标（UTF-16 码元，和 Java/Kotlin 字符串一致）。
//!
//! 高亮规则、语言表全部来自上游 `arke-formats`，这里只做偏移换算与数量上限保护。

use arke_formats::highlight::{Token, highlight, lang_for};

pub const KIND_COMMENT: i32 = 0;
pub const KIND_STRING: i32 = 1;
pub const KIND_NUMBER: i32 = 2;
pub const KIND_KEYWORD: i32 = 3;

/// 单次最多返回的分词数：避免超长文本把 JNI 数组和界面拖垮，超过后后面的代码不上色。
const MAX_TOKENS: usize = 4_000;

/// 返回扁平的三元组 `[start, end, kind, ...]`，`start` / `end` 按 UTF-16 码元计。
/// 文件没有对应语言（扩展名不认识）时返回空数组。
#[must_use]
pub fn highlight_spans(name: &str, text: &str) -> Vec<i32> {
    if text.is_empty() {
        return Vec::new();
    }
    let ext = name.rsplit_once('.').map_or(name, |(_, ext)| ext);
    let Some(lang) = lang_for(ext) else {
        return Vec::new();
    };
    let tokens = highlight(text, lang);
    let mut out = Vec::with_capacity(tokens.len().min(MAX_TOKENS) * 3);
    // 分词按字节偏移给出的，且有序、不重叠；顺着扫一遍就能线性换算成 UTF-16 偏移。
    let mut byte_pos = 0usize;
    let mut utf16_pos = 0usize;
    for (range, token) in tokens.into_iter().take(MAX_TOKENS) {
        if range.start < byte_pos {
            continue;
        }
        utf16_pos += text[byte_pos..range.start].encode_utf16().count();
        byte_pos = range.start;
        let start = utf16_pos;
        utf16_pos += text[byte_pos..range.end].encode_utf16().count();
        byte_pos = range.end;
        if utf16_pos == start {
            continue;
        }
        out.push(start as i32);
        out.push(utf16_pos as i32);
        out.push(match token {
            Token::Comment => KIND_COMMENT,
            Token::String => KIND_STRING,
            Token::Number => KIND_NUMBER,
            Token::Keyword => KIND_KEYWORD,
        });
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn slice_utf16(text: &str, start: usize, end: usize) -> String {
        let units: Vec<u16> = text.encode_utf16().skip(start).take(end - start).collect();
        String::from_utf16(&units).unwrap()
    }

    fn spans(name: &str, text: &str) -> Vec<(String, i32)> {
        let raw = highlight_spans(name, text);
        assert_eq!(raw.len() % 3, 0);
        raw.chunks_exact(3)
            .map(|t| (slice_utf16(text, t[0] as usize, t[1] as usize), t[2]))
            .collect()
    }

    #[test]
    fn highlights_rust_tokens() {
        let text = "fn main() {\n    let x = 1; // 注释\n    let s = \"hi\";\n}\n";
        let out = spans("main.rs", text);
        assert!(out.iter().any(|(s, k)| s == "fn" && *k == KIND_KEYWORD));
        assert!(out.iter().any(|(s, k)| s == "let" && *k == KIND_KEYWORD));
        assert!(out.iter().any(|(s, k)| s == "1" && *k == KIND_NUMBER));
        assert!(out.iter().any(|(s, k)| s == "\"hi\"" && *k == KIND_STRING));
        assert!(out.iter().any(|(s, k)| s == "// 注释" && *k == KIND_COMMENT));
    }

    #[test]
    fn offsets_are_utf16_not_bytes() {
        // 注释里的 emoji 占 4 个 UTF-8 字节、2 个 UTF-16 码元；后面的 fn 必须仍然对得上。
        let text = "// 😀\nfn f() {}\n";
        let out = spans("a.rs", text);
        assert!(out.iter().any(|(s, k)| s == "fn" && *k == KIND_KEYWORD), "{out:?}");
        let raw = highlight_spans("a.rs", text);
        let fn_start = raw.chunks_exact(3).find(|t| slice_utf16(text, t[0] as usize, t[1] as usize) == "fn").unwrap()[0];
        assert_eq!(fn_start, 6, "emoji 之后 fn 的 UTF-16 偏移");
    }

    #[test]
    fn returns_empty_for_unknown_extension() {
        assert!(highlight_spans("x.unknown", "fn main() {}").is_empty());
        assert!(highlight_spans("a.rs", "").is_empty());
    }

    #[test]
    fn handles_config_and_markup() {
        let json = "{\"key\": 1, \"ok\": true}";
        let out = spans("data.json", json);
        assert!(out.iter().any(|(s, k)| s == "\"key\"" && *k == KIND_STRING));
        assert!(out.iter().any(|(s, k)| s == "true" && *k == KIND_KEYWORD));
        let html = "<!-- 注释 --><div class=\"x\">text</div>";
        let markup = spans("index.html", html);
        assert!(markup.iter().any(|(s, k)| s == "<!-- 注释 -->" && *k == KIND_COMMENT), "{markup:?}");
        assert!(markup.iter().any(|(s, k)| s == "\"x\"" && *k == KIND_STRING), "{markup:?}");
    }
}
