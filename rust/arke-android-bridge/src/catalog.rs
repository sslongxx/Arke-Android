//! 目录模型与搜索：直接用 arke-core 的 `Entry`、`SortSpec`、`Query`、`filter` 和 `SearchService`，
//! 桥接层只负责参数搬运，不重新实现排序/匹配规则。
//!
//! - 排序：Kotlin 传来名称、是否目录、大小、修改时间，返回按 `SortSpec` 排好的原始下标。
//! - 当前目录筛选：`filter_by_query`，支持 `ext:` `size:` `dm:` `type:` 语法和拼音/模糊匹配。
//! - 递归搜索：`SearchService` + `RealFs`，只在真实路径（内部存储、SD 卡）下工作；
//!   SAF 目录由 Kotlin 侧自行遍历，再按目录调用上面的筛选。

use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use arke_core::entry::{Entry, EntryKind};
use arke_core::filter::filter_by_query;
use arke_core::fs::{Fs, RealFs};
use arke_core::index_query::{Clock, Query};
use arke_core::search::{SearchResults, SearchService, SearchSink};
use arke_core::sort::{SortColumn, SortKey, SortSpec, TypeKeys};

/// 递归搜索最多回传多少条命中给界面；`matched` 仍是内核统计的总数。
const UI_HITS: usize = 500;

fn column_of(code: i32) -> SortColumn {
    match code {
        1 => SortColumn::Modified,
        2 => SortColumn::Type,
        3 => SortColumn::Size,
        _ => SortColumn::Name,
    }
}

fn system_time_from_millis(ms: i64) -> Option<SystemTime> {
    if ms < 0 {
        return None;
    }
    UNIX_EPOCH.checked_add(Duration::from_millis(ms as u64))
}

pub(crate) fn millis_from_system_time(time: Option<SystemTime>) -> i64 {
    time.and_then(|t| t.duration_since(UNIX_EPOCH).ok())
        .and_then(|d| i64::try_from(d.as_millis()).ok())
        .unwrap_or(-1)
}

/// 用界面传来的平行数组构造 core 的 `Entry` 列表。
fn build_entries(names: &[String], kinds: &[i32], sizes: &[i64], modified: &[i64]) -> Vec<Entry> {
    names
        .iter()
        .enumerate()
        .map(|(i, name)| {
            let is_dir = kinds.get(i).copied().unwrap_or(0) != 0;
            let kind = if is_dir { EntryKind::Dir } else { EntryKind::File };
            let size = if is_dir {
                0
            } else {
                sizes.get(i).copied().unwrap_or(0).max(0) as u64
            };
            let modified = modified.get(i).copied().and_then(system_time_from_millis);
            Entry::new(name.as_str(), kind, size, modified, 0)
        })
        .collect()
}

/// `options = [主列, 主列升序(1/0), 混合(1/0), 次列或 -1, 次列升序(1/0)]`
pub(crate) fn sort_indices(
    names: &[String],
    kinds: &[i32],
    sizes: &[i64],
    modified: &[i64],
    options: &[i32],
) -> Vec<i32> {
    let column = column_of(options.first().copied().unwrap_or(0));
    let ascending = options.get(1).copied().unwrap_or(1) != 0;
    let mixed = options.get(2).copied().unwrap_or(0) != 0;
    let mut spec = SortSpec::by(column, ascending, mixed).with_always_first(true);
    let then = options.get(3).copied().unwrap_or(-1);
    if then >= 0 {
        spec.then[0] = Some(SortKey {
            column: column_of(then),
            ascending: options.get(4).copied().unwrap_or(1) != 0,
        });
    }

    let entries = build_entries(names, kinds, sizes, modified);
    let types = TypeKeys::for_entries(&spec, &entries);
    let mut order: Vec<usize> = (0..entries.len()).collect();
    order.sort_by(|&a, &b| spec.compare_with(&entries[a], &entries[b], &types));
    order.into_iter().map(|i| i as i32).collect()
}

pub(crate) struct FilterHits {
    pub(crate) similar: i32,
    pub(crate) indices: Vec<i32>,
}

/// 当前目录筛选。`content:` 在这里不生效（内容搜索由递归搜索负责），其余筛选和
/// 名称匹配（含拼音、模糊回退）都走 `arke-core::filter::filter_by_query`。
pub(crate) fn filter_indices(
    names: &[String],
    kinds: &[i32],
    sizes: &[i64],
    modified: &[i64],
    query: &str,
    now_sec: i64,
    tz_offset_sec: i32,
    similar_wanted: bool,
) -> FilterHits {
    let entries = build_entries(names, kinds, sizes, modified);
    let all = || (0..entries.len() as i32).collect::<Vec<_>>();
    let clock = Clock {
        now: now_sec,
        utc_offset: i64::from(tz_offset_sec),
    };
    let mut parsed = Query::parse(query, clock);
    parsed.content = None;
    if parsed.is_empty() {
        return FilterHits {
            similar: 0,
            indices: all(),
        };
    }
    let Some(hits) = filter_by_query(&entries, &parsed, similar_wanted) else {
        return FilterHits {
            similar: 0,
            indices: all(),
        };
    };
    // filter_by_query 返回的是 Entry 克隆；同一目录里名称唯一，按名称映射回原始下标。
    let mut slot: HashMap<&str, usize> = HashMap::with_capacity(entries.len());
    for (i, entry) in entries.iter().enumerate() {
        slot.entry(entry.name.as_ref()).or_insert(i);
    }
    let indices = hits
        .entries
        .iter()
        .filter_map(|entry| slot.get(entry.name.as_ref()).map(|&i| i as i32))
        .collect();
    FilterHits {
        similar: i32::try_from(hits.similar).unwrap_or(i32::MAX),
        indices,
    }
}

// ───────────────────────── 递归搜索（SearchService） ─────────────────────────

#[derive(Default)]
struct Snapshot {
    generation: u64,
    matched: u64,
    scanned: u64,
    errors: u32,
    searching: bool,
    truncated: bool,
    contents: bool,
    read: u64,
    similar: u32,
    hits: Vec<Hit>,
}

struct Hit {
    rel: String,
    name: String,
    is_dir: bool,
    size: i64,
    modified_ms: i64,
    snippet: Option<String>,
}

struct Hub {
    service: SearchService,
    snapshot: Arc<Mutex<Snapshot>>,
    show_hidden: Arc<AtomicBool>,
}

fn make_sink(snapshot: Arc<Mutex<Snapshot>>, show_hidden: Arc<AtomicBool>) -> SearchSink {
    Arc::new(move |results: SearchResults| {
        let show_hidden = show_hidden.load(Ordering::Relaxed);
        let mut dropped = 0u64;
        let mut hits = Vec::new();
        for hit in results.hits.iter() {
            // core 在非 Windows 上不把点开头的名字当隐藏；Android 的隐藏规则和桌面一致，
            // 所以这里按路径分段把隐藏项滤掉（目录本身仍会被遍历，只是结果不列出）。
            if !show_hidden
                && hit
                    .rel
                    .split(['/', '\\'])
                    .any(|segment| segment.starts_with('.'))
            {
                dropped += 1;
                continue;
            }
            if hits.len() >= UI_HITS {
                break;
            }
            hits.push(Hit {
                rel: hit.rel.to_string(),
                name: hit.entry.name.to_string(),
                is_dir: hit.entry.is_dir_like(),
                size: hit.entry.size as i64,
                modified_ms: millis_from_system_time(hit.entry.modified),
                snippet: hit.snippet.as_ref().map(|s| s.to_string()),
            });
        }
        let matched = (results.matched as u64)
            .saturating_sub(dropped)
            .max(hits.len() as u64);
        let mut guard = snapshot.lock().unwrap_or_else(|e| e.into_inner());
        *guard = Snapshot {
            generation: results.generation,
            matched,
            scanned: results.scanned,
            errors: results.errors,
            searching: results.searching,
            truncated: results.truncated,
            contents: results.contents,
            read: results.read,
            similar: results.similar as u32,
            hits,
        };
    })
}

fn hub() -> &'static Hub {
    static HUB: OnceLock<Hub> = OnceLock::new();
    HUB.get_or_init(|| {
        let snapshot = Arc::new(Mutex::new(Snapshot::default()));
        let show_hidden = Arc::new(AtomicBool::new(false));
        let sink = make_sink(Arc::clone(&snapshot), Arc::clone(&show_hidden));
        let fs: Arc<dyn Fs> = Arc::new(RealFs);
        let service = SearchService::new(fs, sink);
        Hub {
            service,
            snapshot,
            show_hidden,
        }
    })
}

fn clock_of(now_sec: i64, tz_offset_sec: i32) -> Clock {
    Clock {
        now: now_sec,
        utc_offset: i64::from(tz_offset_sec),
    }
}

fn reset_for(hub: &Hub, generation: u64) {
    let mut guard = hub.snapshot.lock().unwrap_or_else(|e| e.into_inner());
    if guard.generation != generation {
        *guard = Snapshot {
            generation,
            searching: true,
            ..Snapshot::default()
        };
    }
}

pub(crate) fn search_start(
    root: &str,
    show_hidden: bool,
    query: &str,
    now_sec: i64,
    tz_offset_sec: i32,
) -> u64 {
    let hub = hub();
    hub.show_hidden.store(show_hidden, Ordering::Relaxed);
    let generation = hub.service.start(
        PathBuf::from(root),
        show_hidden,
        query,
        clock_of(now_sec, tz_offset_sec),
    );
    reset_for(hub, generation);
    generation
}

pub(crate) fn search_set_query(query: &str, now_sec: i64, tz_offset_sec: i32) -> u64 {
    let hub = hub();
    let generation = hub
        .service
        .set_query(query, clock_of(now_sec, tz_offset_sec));
    reset_for(hub, generation);
    generation
}

pub(crate) fn search_stop() {
    let hub = hub();
    hub.service.stop();
    let mut guard = hub.snapshot.lock().unwrap_or_else(|e| e.into_inner());
    guard.searching = false;
}

pub(crate) fn push_json_escaped(out: &mut String, text: &str) {
    for ch in text.chars() {
        match ch {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\t' => out.push_str("\\t"),
            c if (c as u32) < 0x20 => {
                out.push_str(&format!("\\u{:04x}", c as u32));
            }
            c => out.push(c),
        }
    }
}

/// 和 [`push_json_escaped`] 一样，但直接返回转义后的字符串（方便拼小段 JSON）。
pub(crate) fn push_json_escaped_owned(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    push_json_escaped(&mut out, text);
    out
}

pub(crate) fn search_poll_json() -> String {
    let hub = hub();
    let guard = hub.snapshot.lock().unwrap_or_else(|e| e.into_inner());
    let mut out = String::with_capacity(256 + guard.hits.len() * 96);
    out.push_str("{\"generation\":");
    out.push_str(&guard.generation.to_string());
    out.push_str(",\"matched\":");
    out.push_str(&guard.matched.to_string());
    out.push_str(",\"scanned\":");
    out.push_str(&guard.scanned.to_string());
    out.push_str(",\"errors\":");
    out.push_str(&guard.errors.to_string());
    out.push_str(",\"searching\":");
    out.push_str(if guard.searching { "true" } else { "false" });
    out.push_str(",\"truncated\":");
    out.push_str(if guard.truncated { "true" } else { "false" });
    out.push_str(",\"contents\":");
    out.push_str(if guard.contents { "true" } else { "false" });
    out.push_str(",\"read\":");
    out.push_str(&guard.read.to_string());
    out.push_str(",\"similar\":");
    out.push_str(&guard.similar.to_string());
    out.push_str(",\"hits\":[");
    for (i, hit) in guard.hits.iter().enumerate() {
        if i > 0 {
            out.push(',');
        }
        out.push_str("{\"rel\":\"");
        push_json_escaped(&mut out, &hit.rel);
        out.push_str("\",\"name\":\"");
        push_json_escaped(&mut out, &hit.name);
        out.push_str("\",\"isDir\":");
        out.push_str(if hit.is_dir { "true" } else { "false" });
        out.push_str(",\"size\":");
        out.push_str(&hit.size.to_string());
        out.push_str(",\"modified\":");
        out.push_str(&hit.modified_ms.to_string());
        if let Some(snippet) = &hit.snippet {
            out.push_str(",\"snippet\":\"");
            push_json_escaped(&mut out, snippet);
            out.push('"');
        }
        out.push('}');
    }
    out.push_str("]}");
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample() -> (Vec<String>, Vec<i32>, Vec<i64>, Vec<i64>) {
        let names = vec![
            "file10.txt".to_string(),
            "file2.txt".to_string(),
            "Docs".to_string(),
            "报告.docx".to_string(),
            "photo.JPG".to_string(),
            "archive.zip".to_string(),
        ];
        let kinds = vec![0, 0, 1, 0, 0, 0];
        let sizes = vec![10, 10, 0, 2048, 4096, 1024];
        let modified = vec![1_000, 3_000, 500, 2_000, 4_000, 1_500];
        (names, kinds, sizes, modified)
    }

    #[test]
    fn sorts_naturally_with_folders_first() {
        let (n, k, s, m) = sample();
        let order = sort_indices(&n, &k, &s, &m, &[0, 1, 0]);
        let sorted: Vec<&str> = order.iter().map(|&i| n[i as usize].as_str()).collect();
        assert_eq!(
            sorted,
            ["Docs", "archive.zip", "file2.txt", "file10.txt", "photo.JPG", "报告.docx"]
        );
    }

    #[test]
    fn sorts_by_size_descending_and_mixed() {
        let (n, k, s, m) = sample();
        let order = sort_indices(&n, &k, &s, &m, &[3, 0, 1]);
        let sorted: Vec<&str> = order.iter().map(|&i| n[i as usize].as_str()).collect();
        assert_eq!(sorted[0], "photo.JPG");
        assert_eq!(sorted[1], "报告.docx");
        // mixed：文件夹不单独成块，大小 0 的排最后
        assert_eq!(sorted.last().copied(), Some("Docs"));
    }

    #[test]
    fn sorts_by_modified_descending() {
        let (n, k, s, m) = sample();
        let order = sort_indices(&n, &k, &s, &m, &[1, 0, 0]);
        let sorted: Vec<&str> = order.iter().map(|&i| n[i as usize].as_str()).collect();
        assert_eq!(
            sorted,
            ["Docs", "photo.JPG", "file2.txt", "报告.docx", "archive.zip", "file10.txt"]
        );
    }

    #[test]
    fn sorts_by_type_uses_core_type_labels() {
        let (n, k, s, m) = sample();
        let order = sort_indices(&n, &k, &s, &m, &[2, 1, 0]);
        let sorted: Vec<&str> = order.iter().map(|&i| n[i as usize].as_str()).collect();
        assert_eq!(
            sorted,
            ["Docs", "photo.JPG", "file2.txt", "file10.txt", "报告.docx", "archive.zip"]
        );
    }

    #[test]
    fn filters_by_extension_and_type() {
        let (n, k, s, m) = sample();
        let hits = filter_indices(&n, &k, &s, &m, "ext:jpg", 0, 0, true);
        assert_eq!(hits.similar, 0);
        assert_eq!(hits.indices, vec![4]);

        let hits = filter_indices(&n, &k, &s, &m, "type:archive", 0, 0, true);
        assert_eq!(hits.indices, vec![5]);

        let hits = filter_indices(&n, &k, &s, &m, "folder:", 0, 0, true);
        assert_eq!(hits.indices, vec![2]);

        let hits = filter_indices(&n, &k, &s, &m, "size:>1000", 0, 0, true);
        assert_eq!(hits.indices, vec![3, 4, 5]);
    }

    #[test]
    fn filters_names_by_typing_pinyin_and_fuzzy() {
        let (n, k, s, m) = sample();
        // 拼音首字母：bg → 报告.docx
        let hits = filter_indices(&n, &k, &s, &m, "bg", 0, 0, true);
        assert_eq!(hits.indices, vec![3]);

        // 直接输入
        let hits = filter_indices(&n, &k, &s, &m, "file2", 0, 0, true);
        assert_eq!(hits.indices, vec![1]);

        // 只按字母顺序相似的匹配：计数 > 0
        let hits = filter_indices(&n, &k, &s, &m, "fl2", 0, 0, true);
        assert!(hits.similar >= 1);
        assert!(hits.indices.contains(&1));
    }

    #[test]
    fn blank_query_returns_everything() {
        let (n, k, s, m) = sample();
        let hits = filter_indices(&n, &k, &s, &m, "   ", 0, 0, true);
        assert_eq!(hits.indices, vec![0, 1, 2, 3, 4, 5]);
        assert_eq!(hits.similar, 0);
    }

    #[test]
    fn recursive_search_finds_and_filters_hidden() {
        let root = std::env::temp_dir().join(format!("arke-android-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&root);
        std::fs::create_dir_all(root.join("sub")).unwrap();
        std::fs::write(root.join("alpha_report.txt"), "hello").unwrap();
        std::fs::write(root.join("sub/beta_report.md"), "world").unwrap();
        std::fs::write(root.join(".hidden_report.txt"), "secret").unwrap();

        let now = 1_700_000_000i64;
        let first = search_start(root.to_str().unwrap(), false, "report", now, 0);
        let mut done = false;
        for _ in 0..300 {
            let json = search_poll_json();
            if json.contains(&format!("\"generation\":{first}")) && json.contains("\"searching\":false") {
                assert!(json.contains("alpha_report.txt"));
                assert!(json.contains("sub/beta_report.md"));
                assert!(!json.contains(".hidden_report.txt"), "隐藏项不应出现：{json}");
                done = true;
                break;
            }
            std::thread::sleep(Duration::from_millis(20));
        }
        assert!(done, "搜索没有在预期时间内结束");

        // 换关键词复用遍历，只留下 beta
        let gen2 = search_set_query("beta", now, 0);
        let mut done = false;
        for _ in 0..300 {
            let json = search_poll_json();
            if json.contains(&format!("\"generation\":{gen2}")) && json.contains("\"searching\":false") {
                assert!(json.contains("beta_report.md"));
                assert!(!json.contains("alpha_report.txt"));
                done = true;
                break;
            }
            std::thread::sleep(Duration::from_millis(20));
        }
        assert!(done, "set_query 没有在预期时间内结束");

        search_stop();
        let _ = std::fs::remove_dir_all(&root);
    }
}
