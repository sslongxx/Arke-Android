//! 全盘持久索引：复用 arke-core 的 `IndexService`。
//!
//! - 根目录由 Kotlin 传入（授权后是内部存储 / 可移除卷；未授权时是应用专属目录），
//!   索引缓存写到应用私有目录里的一个文件，重启应用时直接 mmap 读回来，不必重新遍历。
//! - `IndexService` 自己在后台线程遍历、增量刷新、监听变化并定期保存；
//!   桥接层只负责启动 / 停止、读取状态和把查询结果转成 JSON。
//! - 索引里只有名称与元数据，`content:` 不在这里处理（仍由 `catalog` 的 SearchService 负责）。

use std::path::PathBuf;
use std::sync::atomic::AtomicBool;
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use arke_core::fs::{Fs, RealFs};
use arke_core::index_query::{Clock, NameMatch};
use arke_core::index_service::{IndexOptions, IndexService};

/// 距离上次整盘遍历超过这个时间，下一次启动会重新走一遍（平时只做增量刷新）。
const REFRESH_AFTER: Duration = Duration::from_secs(12 * 60 * 60);
/// 同时遍历目录的线程数上限：手机上给系统留点余量。
const THREADS_MAX: usize = 4;

struct Runtime {
    service: Arc<IndexService>,
    roots: Vec<String>,
    cache: String,
}

fn hub() -> &'static Mutex<Option<Runtime>> {
    static HUB: OnceLock<Mutex<Option<Runtime>>> = OnceLock::new();
    HUB.get_or_init(|| Mutex::new(None))
}

fn clock_of(now_sec: i64, tz_offset_sec: i32) -> Clock {
    Clock {
        now: now_sec,
        utc_offset: i64::from(tz_offset_sec),
    }
}

fn millis_from_system_time(time: Option<SystemTime>) -> i64 {
    time.and_then(|t| t.duration_since(UNIX_EPOCH).ok())
        .and_then(|d| i64::try_from(d.as_millis()).ok())
        .unwrap_or(-1)
}

/// 路径里只要有一段以 `.` 开头就算隐藏项（与文件列表的规则一致）。
fn has_hidden_segment(path: &str) -> bool {
    path.split(['/', '\\'])
        .any(|segment| segment.starts_with('.') && segment != "." && segment != "..")
}

fn normalize_roots(roots: &[String]) -> Vec<String> {
    let mut out: Vec<String> = roots
        .iter()
        .map(|root| root.trim().trim_end_matches('/').to_string())
        .filter(|root| !root.is_empty())
        .collect();
    out.dedup();
    out
}

/// 启动（或复用）全盘索引服务；根目录或缓存路径变了会重启服务。
pub(crate) fn index_start(cache_path: &str, roots: &[String], max_items: u32) -> bool {
    let cache_path = cache_path.trim().to_string();
    if cache_path.is_empty() {
        return false;
    }
    let roots = normalize_roots(roots);
    if roots.is_empty() {
        return false;
    }
    let mut guard = hub().lock().unwrap_or_else(|e| e.into_inner());
    if let Some(runtime) = guard.as_ref() {
        if runtime.roots == roots && runtime.cache == cache_path {
            return true;
        }
    }
    // 根目录/缓存变化：先丢掉旧服务（它的后台线程会因 stopped 退出）。
    let old = guard.take();
    drop(old);

    let options = IndexOptions {
        roots: roots.iter().map(PathBuf::from).collect(),
        drives: Vec::new(),
        cache: Some(PathBuf::from(&cache_path)),
        threads: std::thread::available_parallelism()
            .map_or(2, std::num::NonZero::get)
            .clamp(1, THREADS_MAX),
        // Android 上不额外调低 I/O 优先级，交给系统调度。
        thread_init: Arc::new(|| {}),
        refresh_after: REFRESH_AFTER,
        journal: None,
        can_build: Arc::new(|| true),
        // 跳过 node_modules / .git / target 这类构建目录，手机上能少扫很多文件。
        skip_build_dirs: true,
        passive: false,
        excluded: Vec::new(),
        max_items: (max_items > 0).then_some(max_items as usize),
        incremental: true,
    };
    let fs: Arc<dyn Fs> = Arc::new(RealFs);
    let service = Arc::new(IndexService::start(fs, options, || {}));
    *guard = Some(Runtime {
        service,
        roots,
        cache: cache_path,
    });
    true
}

/// 停掉索引服务（测试用；正常退出应用不必调用，缓存已经落盘）。
#[cfg(test)]
pub(crate) fn index_stop() {
    let mut guard = hub().lock().unwrap_or_else(|e| e.into_inner());
    let old = guard.take();
    drop(old);
}

/// 请求重建（走完整遍历；界面上的“重建索引”按钮）。
pub(crate) fn index_rebuild() -> bool {
    let service = {
        let guard = hub().lock().unwrap_or_else(|e| e.into_inner());
        guard.as_ref().map(|runtime| Arc::clone(&runtime.service))
    };
    match service {
        Some(service) => {
            service.rebuild();
            true
        }
        None => false,
    }
}

/// 当前索引状态（JSON）：`active` / `ready` / `count` / `scanning`（null 或已扫描数）/
/// `live` / `waiting` / `partial`。
pub(crate) fn index_status_json() -> String {
    let service = {
        let guard = hub().lock().unwrap_or_else(|e| e.into_inner());
        guard.as_ref().map(|runtime| Arc::clone(&runtime.service))
    };
    let Some(service) = service else {
        return "{\"active\":false,\"ready\":false,\"count\":0,\"scanning\":null,\"live\":false,\"waiting\":false,\"partial\":false}".to_owned();
    };
    let status = service.status();
    let mut out = String::with_capacity(160);
    out.push_str("{\"active\":true,\"ready\":");
    out.push_str(if status.count.is_some() { "true" } else { "false" });
    out.push_str(",\"count\":");
    out.push_str(&status.count.unwrap_or(0).to_string());
    out.push_str(",\"scanning\":");
    match status.scanning {
        Some(scanned) => out.push_str(&scanned.to_string()),
        None => out.push_str("null"),
    }
    out.push_str(",\"live\":");
    out.push_str(if status.live { "true" } else { "false" });
    out.push_str(",\"waiting\":");
    out.push_str(if status.waiting { "true" } else { "false" });
    out.push_str(",\"partial\":");
    out.push_str(if status.partial { "true" } else { "false" });
    out.push('}');
    out
}

/// 在索引里查询，返回 JSON：`{hits:[{name,path,isDir,size,modified}], truncated}`。
/// `modified` 是毫秒时间戳，未知为 -1；`truncated` 表示还有更多命中没列出。
pub(crate) fn index_query_json(
    input: &str,
    limit: usize,
    show_hidden: bool,
    now_sec: i64,
    tz_offset_sec: i32,
) -> String {
    let limit = limit.clamp(1, 1000);
    let service = {
        let guard = hub().lock().unwrap_or_else(|e| e.into_inner());
        guard.as_ref().map(|runtime| Arc::clone(&runtime.service))
    };
    let Some(service) = service else {
        return "{\"hits\":[],\"truncated\":false}".to_owned();
    };
    let text = input.trim();
    if text.is_empty() {
        return "{\"hits\":[],\"truncated\":false}".to_owned();
    }
    // 隐藏项是在结果里过滤的，所以让内核多给一些候选。
    let ask = limit.saturating_mul(2).saturating_add(32).min(2000);
    let cancel = AtomicBool::new(false);
    let raw = service
        .search_until(
            text,
            clock_of(now_sec, tz_offset_sec),
            NameMatch::Any,
            ask,
            show_hidden,
            &cancel,
        )
        .unwrap_or_default();

    let mut hits = Vec::new();
    let mut truncated = raw.len() >= ask;
    for hit in &raw {
        let path = hit.path.to_string_lossy().into_owned();
        if !show_hidden && has_hidden_segment(&path) {
            continue;
        }
        if hits.len() >= limit {
            truncated = true;
            break;
        }
        hits.push((hit, path));
    }

    let mut out = String::with_capacity(128 + hits.len() * 128);
    out.push_str("{\"hits\":[");
    for (i, (hit, path)) in hits.iter().enumerate() {
        if i > 0 {
            out.push(',');
        }
        let name = hit
            .path
            .file_name()
            .map(|n| n.to_string_lossy().into_owned())
            .unwrap_or_default();
        out.push_str("{\"name\":\"");
        crate::catalog::push_json_escaped(&mut out, &name);
        out.push_str("\",\"path\":\"");
        crate::catalog::push_json_escaped(&mut out, path);
        out.push_str("\",\"isDir\":");
        out.push_str(if hit.is_dir { "true" } else { "false" });
        out.push_str(",\"size\":");
        out.push_str(&(hit.size as i64).to_string());
        out.push_str(",\"modified\":");
        out.push_str(&millis_from_system_time(hit.modified).to_string());
        out.push('}');
    }
    out.push_str("],\"truncated\":");
    out.push_str(if truncated { "true" } else { "false" });
    out.push('}');
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 轮询直到索引建完（不再扫描）；返回是否成功。
    fn wait_ready(service_check: impl Fn() -> String, timeout: Duration) -> bool {
        let started = std::time::Instant::now();
        while started.elapsed() < timeout {
            let json = service_check();
            if json.contains("\"ready\":true") && json.contains("\"scanning\":null") {
                return true;
            }
            std::thread::sleep(Duration::from_millis(30));
        }
        false
    }

    #[test]
    fn builds_queries_and_persists() {
        let base = std::env::temp_dir().join(format!("arke-index-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&base);
        let root = base.join("root");
        let cache_dir = base.join("cache");
        std::fs::create_dir_all(root.join("sub")).unwrap();
        std::fs::create_dir_all(&cache_dir).unwrap();
        std::fs::write(root.join("file2.txt"), "a").unwrap();
        std::fs::write(root.join("file10.txt"), "b").unwrap();
        std::fs::write(root.join("报告.docx"), "c").unwrap();
        std::fs::write(root.join("sub/beta_report.md"), "d").unwrap();
        std::fs::write(root.join(".hidden_report.txt"), "e").unwrap();

        let cache = cache_dir.join("index.bin").to_string_lossy().into_owned();
        let roots = vec![root.to_string_lossy().into_owned()];
        let now = 1_700_000_000i64;

        assert!(index_start(&cache, &roots, 0));
        assert!(index_start(&cache, &roots, 0), "相同根目录应复用已启动的服务");
        assert!(
            wait_ready(index_status_json, Duration::from_secs(20)),
            "索引没有在预期时间内建完：{}",
            index_status_json()
        );

        // 名称：递归命中子目录
        let report = index_query_json("report", 20, false, now, 0);
        assert!(report.contains("beta_report.md"), "{report}");
        assert!(!report.contains(".hidden_report.txt"), "隐藏项不应出现：{report}");

        // 拼音首字母
        let pinyin = index_query_json("bg", 20, false, now, 0);
        assert!(pinyin.contains("报告.docx"), "拼音应命中 报告.docx：{pinyin}");

        // 打开显示隐藏后才列出隐藏项
        let hidden = index_query_json(".hidden", 20, true, now, 0);
        assert!(hidden.contains(".hidden_report.txt"), "{hidden}");

        // 条件筛选：ext: 只留 .txt
        let txt = index_query_json("ext:txt", 20, false, now, 0);
        assert!(txt.contains("file2.txt") && txt.contains("file10.txt"), "{txt}");
        assert!(!txt.contains("报告.docx"), "{txt}");

        // 空查询没有结果
        assert!(index_query_json("   ", 20, false, now, 0).contains("\"hits\":[]"));

        // 持久化：缓存文件已经写出来，停掉再启动仍能查（并且很快 ready）
        let meta = std::fs::metadata(&cache).expect("应写出索引缓存文件");
        assert!(meta.len() > 0, "索引缓存不应为空");

        index_stop();
        assert!(index_start(&cache, &roots, 0));
        assert!(
            wait_ready(index_status_json, Duration::from_secs(20)),
            "重启后索引没有就绪：{}",
            index_status_json()
        );
        let again = index_query_json("report", 20, false, now, 0);
        assert!(again.contains("beta_report.md"), "重启后应仍可查询：{again}");

        index_stop();
        let _ = std::fs::remove_dir_all(&base);
    }
}
