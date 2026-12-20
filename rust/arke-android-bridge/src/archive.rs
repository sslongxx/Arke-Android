//! 压缩包：按真实路径列目录、后台解压（进度 / 取消）、取单个文件到缓存。
//!
//! 全部复用 `arke-core::archive`：路径安全、不覆盖已有文件、跳过链接等规则与桌面版一致。
//! Android 上用不了的外部工具格式（RAR、tar.xz/bz2/zst）在这里给出明确错误。

use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Mutex, OnceLock};
use std::time::Duration;

use arke_core::archive::{
    self, ArchiveError, ArchiveKind, ExtractOptions, ExtractProgress, TreeOptions,
};

const MAX_ITEMS_CAP: usize = 50_000;

fn escape(out: &mut String, text: &str) {
    crate::catalog::push_json_escaped(out, text);
}

fn kind_of(name: &str) -> Result<ArchiveKind, String> {
    archive::archive_kind(name).ok_or_else(|| "不认识的压缩包格式".to_owned())
}

fn check_kind(kind: ArchiveKind) -> Result<(), String> {
    if kind.needs_path() {
        // 非 Windows 平台没有 libarchive：RAR / tar.xz / tar.bz2 / tar.zst 无法解压。
        return Err(format!(
            "{} 在 Android 上暂不支持（需要外部解压工具）",
            kind.label()
        ));
    }
    Ok(())
}

fn listing_json(kind: ArchiveKind, listing: archive::ArchiveListing) -> String {
    let mut listing = listing;
    listing = listing.into_tree_order();
    let mut out = String::with_capacity(256 + listing.items.len() * 96);
    out.push_str("{\"ok\":true,\"kind\":\"");
    escape(&mut out, kind.label());
    out.push_str("\",\"files\":");
    out.push_str(&listing.files.to_string());
    out.push_str(",\"dirs\":");
    out.push_str(&listing.dirs.to_string());
    out.push_str(",\"size\":");
    out.push_str(&listing.size.to_string());
    out.push_str(",\"complete\":");
    out.push_str(if listing.complete { "true" } else { "false" });
    out.push_str(",\"items\":[");
    for (i, item) in listing.items.iter().enumerate() {
        if i > 0 {
            out.push(',');
        }
        out.push_str("{\"path\":\"");
        escape(&mut out, &item.path);
        out.push_str("\",\"size\":");
        out.push_str(&item.size.to_string());
        out.push_str(",\"dir\":");
        out.push_str(if item.is_dir { "true" } else { "false" });
        out.push('}');
    }
    out.push_str("]}");
    out
}

fn error_json(message: &str) -> String {
    let mut out = String::from("{\"ok\":false,\"error\":\"");
    escape(&mut out, message);
    out.push_str("\"}");
    out
}

fn decode_legacy(raw: &[u8]) -> String {
    String::from_utf8_lossy(raw).into_owned()
}

/// 本机路径列目录（不用把整个压缩包读进内存）。
#[must_use]
pub fn entries_path_json(path: &str, max: usize) -> String {
    let max = max.clamp(1, MAX_ITEMS_CAP);
    let name = Path::new(path)
        .file_name()
        .map(|n| n.to_string_lossy().into_owned())
        .unwrap_or_default();
    let kind = match kind_of(&name) {
        Ok(kind) => kind,
        Err(message) => return error_json(&message),
    };
    if let Err(message) = check_kind(kind) {
        return error_json(&message);
    }
    match archive::list_path(kind, Path::new(path), max, &decode_legacy) {
        Ok(listing) => listing_json(kind, listing),
        Err(err) => error_json(&err.to_string()),
    }
}

/// 内存字节列目录（SAF 来源把内容读进来后用）。
#[must_use]
pub fn entries_bytes_json(name: &str, bytes: &[u8], max: usize) -> String {
    let max = max.clamp(1, MAX_ITEMS_CAP);
    let kind = match kind_of(name) {
        Ok(kind) => kind,
        Err(message) => return error_json(&message),
    };
    if let Err(message) = check_kind(kind) {
        return error_json(&message);
    }
    let reader = std::io::Cursor::new(bytes.to_vec());
    match archive::list(kind, reader, max, &decode_legacy) {
        Ok(listing) => listing_json(kind, listing),
        Err(err) => error_json(&err.to_string()),
    }
}

// ───────────────────────── 后台解压（进度 / 取消） ─────────────────────────

struct ExtractState {
    running: bool,
    finished: bool,
    done: u64,
    total: u64,
    files: u64,
    dirs: u64,
    skipped_existing: u64,
    skipped_unsafe: u64,
    cancelled: bool,
    error: Option<String>,
    dest: String,
}

impl Default for ExtractState {
    fn default() -> Self {
        Self {
            running: false,
            finished: false,
            done: 0,
            total: 0,
            files: 0,
            dirs: 0,
            skipped_existing: 0,
            skipped_unsafe: 0,
            cancelled: false,
            error: None,
            dest: String::new(),
        }
    }
}

static EXTRACT_STATE: OnceLock<Mutex<ExtractState>> = OnceLock::new();
static EXTRACT_CANCEL: AtomicBool = AtomicBool::new(false);

fn state_lock() -> &'static Mutex<ExtractState> {
    EXTRACT_STATE.get_or_init(|| Mutex::new(ExtractState::default()))
}

fn executable_error(err: ArchiveError) -> String {
    match err {
        ArchiveError::Encrypted | ArchiveError::WrongPassword => {
            "这个压缩包有密码保护，暂不支持输入密码解压".to_owned()
        }
        other => other.to_string(),
    }
}

/// 启动后台解压；同一时间只允许一个任务。返回 `{"ok":true}` 或错误 JSON。
#[must_use]
pub fn extract_start(archive_path: &str, dest_path: &str) -> String {
    let name = Path::new(archive_path)
        .file_name()
        .map(|n| n.to_string_lossy().into_owned())
        .unwrap_or_default();
    let kind = match kind_of(&name) {
        Ok(kind) => kind,
        Err(message) => return error_json(&message),
    };
    if let Err(message) = check_kind(kind) {
        return error_json(&message);
    }
    if !Path::new(archive_path).is_file() {
        return error_json("找不到压缩包文件");
    }
    {
        let mut state = state_lock().lock().unwrap_or_else(|e| e.into_inner());
        if state.running {
            return error_json("已经有一个解压任务在运行");
        }
        *state = ExtractState {
            running: true,
            dest: dest_path.to_owned(),
            ..ExtractState::default()
        };
    }
    EXTRACT_CANCEL.store(false, Ordering::SeqCst);
    let archive_owned = archive_path.to_owned();
    let dest_owned = dest_path.to_owned();
    let spawned = std::thread::Builder::new()
        .name("arke-archive-extract".to_owned())
        .spawn(move || {
            let opts = ExtractOptions {
                cancel: &EXTRACT_CANCEL,
                progress: &|p: ExtractProgress| {
                    let mut state = state_lock().lock().unwrap_or_else(|e| e.into_inner());
                    state.done = p.done;
                    state.total = p.total;
                    state.files = p.files;
                },
                decode_legacy: &decode_legacy,
                local_time: &|_| None,
                password: None,
                workers: 1,
            };
            let result = archive::extract(
                Path::new(&archive_owned),
                Path::new(&dest_owned),
                kind,
                &opts,
            );
            let mut state = state_lock().lock().unwrap_or_else(|e| e.into_inner());
            state.running = false;
            state.finished = true;
            match result {
                Ok(summary) => {
                    state.files = summary.files;
                    state.dirs = summary.dirs;
                    state.skipped_existing = summary.skipped_existing;
                    state.skipped_unsafe = summary.skipped_unsafe;
                    state.cancelled = summary.cancelled;
                }
                Err(err) => {
                    state.error = Some(executable_error(err));
                }
            }
        });
    if let Err(err) = spawned {
        let mut state = state_lock().lock().unwrap_or_else(|e| e.into_inner());
        state.running = false;
        state.finished = true;
        state.error = Some(format!("无法启动解压线程：{err}"));
    }
    "{\"ok\":true}".to_owned()
}

/// 解压进度 JSON；还没开始时 `started=false`。
#[must_use]
pub fn extract_status_json() -> String {
    let state = state_lock().lock().unwrap_or_else(|e| e.into_inner());
    let mut out = String::from("{\"started\":");
    let started = state.finished || state.running;
    out.push_str(if started { "true" } else { "false" });
    out.push_str(",\"running\":");
    out.push_str(if state.running { "true" } else { "false" });
    out.push_str(",\"finished\":");
    out.push_str(if state.finished { "true" } else { "false" });
    out.push_str(",\"done\":");
    out.push_str(&state.done.to_string());
    out.push_str(",\"total\":");
    out.push_str(&state.total.to_string());
    out.push_str(",\"files\":");
    out.push_str(&state.files.to_string());
    out.push_str(",\"dirs\":");
    out.push_str(&state.dirs.to_string());
    out.push_str(",\"skippedExisting\":");
    out.push_str(&state.skipped_existing.to_string());
    out.push_str(",\"skippedUnsafe\":");
    out.push_str(&state.skipped_unsafe.to_string());
    out.push_str(",\"cancelled\":");
    out.push_str(if state.cancelled { "true" } else { "false" });
    out.push_str(",\"error\":");
    match &state.error {
        Some(err) => {
            out.push('"');
            escape(&mut out, err);
            out.push('"');
        }
        None => out.push_str("null"),
    }
    out.push_str(",\"dest\":\"");
    escape(&mut out, &state.dest);
    out.push_str("\"}");
    out
}

/// 请求取消正在进行的解压。
pub fn extract_cancel() {
    EXTRACT_CANCEL.store(true, Ordering::SeqCst);
}

/// 把压缩包里的单个文件取到 `dest_dir`（用于点开预览）；返回 JSON `{"ok":true,"file":"..."}`。
#[must_use]
pub fn extract_one_json(archive_path: &str, entry_path: &str, dest_dir: &str) -> String {
    let name = Path::new(archive_path)
        .file_name()
        .map(|n| n.to_string_lossy().into_owned())
        .unwrap_or_default();
    let kind = match kind_of(&name) {
        Ok(kind) => kind,
        Err(message) => return error_json(&message),
    };
    if let Err(message) = check_kind(kind) {
        return error_json(&message);
    }
    let archive = Path::new(archive_path);
    let cancel = AtomicBool::new(false);
    let tree_opts = TreeOptions {
        cancel: &cancel,
        progress: &|_| {},
        partial: &|_| {},
        partial_every: Duration::from_millis(250),
        decode_legacy: &decode_legacy,
        local_time: &|_| None,
        password: None,
    };
    let tree = match archive::read_tree(archive, kind, &tree_opts) {
        Ok(tree) => tree,
        Err(err) => return error_json(&executable_error(err)),
    };
    let Some(node_id) = tree.find(entry_path) else {
        return error_json("压缩包里找不到这个文件（可能列表未读全）");
    };
    if tree.node(node_id).is_dir {
        return error_json("这是一个文件夹");
    }
    let opts = ExtractOptions {
        cancel: &cancel,
        progress: &|_| {},
        decode_legacy: &decode_legacy,
        local_time: &|_| None,
        password: None,
        workers: 1,
    };
    let dest = PathBuf::from(dest_dir);
    if let Err(err) = std::fs::create_dir_all(&dest) {
        return error_json(&format!("无法创建缓存目录：{err}"));
    }
    match archive::extract_items(archive, &tree, &[node_id], &dest, &opts) {
        Ok(summary) => {
            let file_path = std::fs::read_dir(&dest)
                .ok()
                .and_then(|entries| {
                    entries
                        .flatten()
                        .map(|entry| entry.path())
                        .find(|path| path.is_file())
                });
            let Some(file_path) = file_path else {
                return error_json("无法读取压缩包里的这个文件");
            };
            if summary.files == 0 {
                return error_json("无法读取压缩包里的这个文件");
            }
            let mut out = String::from("{\"ok\":true,\"file\":\"");
            escape(&mut out, &file_path.to_string_lossy());
            out.push_str("\"}");
            out
        }
        Err(err) => error_json(&executable_error(err)),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write as _;
    use std::time::{Duration, Instant};

    fn temp_dir(tag: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!(
            "arke-archive-test-{tag}-{}-{}",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .map(|d| d.as_nanos())
                .unwrap_or(0)
        ));
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    fn sample_zip(dir: &Path) -> PathBuf {
        let path = dir.join("demo.zip");
        let file = std::fs::File::create(&path).unwrap();
        let mut zip = zip::ZipWriter::new(file);
        let options = zip::write::SimpleFileOptions::default();
        zip.start_file("docs/readme.txt", options).unwrap();
        zip.write_all(b"hello archive").unwrap();
        zip.start_file("top.txt", options).unwrap();
        zip.write_all(b"top").unwrap();
        zip.finish().unwrap();
        path
    }

    #[test]
    fn lists_zip_by_path() {
        let dir = temp_dir("list");
        let zip = sample_zip(&dir);
        let json = entries_path_json(zip.to_str().unwrap(), 100);
        assert!(json.contains("\"ok\":true"), "{json}");
        assert!(json.contains("docs/readme.txt"), "{json}");
        assert!(json.contains("top.txt"), "{json}");
        assert!(json.contains("\"files\":2"), "{json}");
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn extracts_and_reads_one() {
        let dir = temp_dir("extract");
        let zip = sample_zip(&dir);
        let dest = dir.join("out");
        let started = extract_start(zip.to_str().unwrap(), dest.to_str().unwrap());
        assert!(started.contains("\"ok\":true"), "{started}");
        let deadline = Instant::now() + Duration::from_secs(5);
        loop {
            let status = extract_status_json();
            if status.contains("\"finished\":true") {
                assert!(!status.contains("\"error\":\""), "{status}");
                break;
            }
            assert!(Instant::now() < deadline, "extract timed out: {status}");
            std::thread::sleep(Duration::from_millis(20));
        }
        assert_eq!(std::fs::read(dest.join("docs/readme.txt")).unwrap(), b"hello archive");

        let one_dir = dir.join("one");
        let one = extract_one_json(
            zip.to_str().unwrap(),
            "docs/readme.txt",
            one_dir.to_str().unwrap(),
        );
        assert!(one.contains("\"ok\":true"), "{one}");
        assert_eq!(std::fs::read(one_dir.join("readme.txt")).unwrap(), b"hello archive");
        let _ = std::fs::remove_dir_all(&dir);
    }
}
