//! 压缩包：列目录、后台解压（进度 / 取消）、取单个文件到缓存、zip 包内增删改名，以及密码输入。
//!
//! zip / tar / tar.gz / 7z 复用 `arke-core::archive`（`read_tree` / `extract` / `change_zip`），
//! 路径安全、不覆盖已有文件、跳过链接等规则与桌面版一致；
//! tar.xz / tar.bz2 / tar.zst 与 RAR 由 `archive/extra.rs` 用纯 Rust 解码器补上（Android 没有
//! Windows 自带的 libarchive）。错误统一映射成中文提示与稳定的 `code`，供界面决定弹密码框还是报错。
//!
//! 性能上对齐桌面版：zip 解压按可用核心并行（`arke-core` 负责命名冲突与取消）；最近读过的
//! 目录树在内存里缓存 3 份 / 30 万条，列完目录再取包内文件时不重读压缩包；上限比桌面版收紧，
//! 适配手机内存。

mod extra;

use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, SystemTime};

use arke_core::archive::{
    self, ArchiveError, ArchiveKind, ArchiveTree, ExtractOptions, ExtractProgress, ExtractSummary,
    NodeId, TreeOptions, Unchangeable, ZipChange, change_zip, read_tree,
};
use serde::Deserialize;
use serde_json::{Value, json};

const MAX_ITEMS_CAP: usize = 50_000;

fn decode_legacy(raw: &[u8]) -> String {
    String::from_utf8_lossy(raw).into_owned()
}

fn error_json(message: &str, code: &str) -> String {
    json!({"ok": false, "error": message, "code": code}).to_string()
}

fn unchangeable_message(reason: Unchangeable) -> &'static str {
    match reason {
        Unchangeable::Format => "只有 zip 压缩包支持包内修改",
        Unchangeable::Split => "分卷压缩包不支持包内修改",
        Unchangeable::Program => "这是带自解压外壳的压缩包，不支持包内修改",
        Unchangeable::Signed => "这个压缩包带有签名，不支持包内修改",
        Unchangeable::Unknown => "这个压缩包含有无法原样保留的内容，不支持包内修改",
        Unchangeable::Passwords => "压缩包内的文件使用多种密码加密，不支持往里面添加文件",
        Unchangeable::Nested => "嵌套在其他压缩包里的压缩包不支持直接修改，请先解压",
    }
}

/// 把上游错误映射成（中文提示，稳定错误码）。
fn map_archive_error(err: &ArchiveError) -> (String, &'static str) {
    match err {
        ArchiveError::Encrypted => ("这个压缩包有密码保护，请输入密码".to_owned(), "encrypted"),
        ArchiveError::WrongPassword => ("密码不正确，或压缩包已损坏".to_owned(), "wrong_password"),
        ArchiveError::UnsupportedMethod { method } => (
            format!("压缩包使用了暂不支持的压缩方法：{method}"),
            "unsupported",
        ),
        ArchiveError::Unchangeable { reason } => {
            (unchangeable_message(*reason).to_owned(), "unchangeable")
        }
        ArchiveError::ItemExists { name } => {
            (format!("压缩包里已经有同名项目：{name}"), "exists")
        }
        ArchiveError::IntoItself { name } => {
            (format!("不能把文件夹移动到它自己里面：{name}"), "other")
        }
        ArchiveError::Changed { .. } => ("压缩包在操作过程中被其他程序修改，请重试".to_owned(), "other"),
        ArchiveError::MissingPart { path } => {
            let name = path
                .file_name()
                .map(|n| n.to_string_lossy().into_owned())
                .unwrap_or_default();
            (format!("分卷不完整，缺少：{name}"), "other")
        }
        ArchiveError::Exists { .. } => ("目标位置已存在同名文件".to_owned(), "exists"),
        ArchiveError::BadName { source } => (format!("名称不合法：{source}"), "other"),
        ArchiveError::NotZip { .. } => ("不是有效的 zip 压缩包".to_owned(), "format"),
        ArchiveError::NotTar { .. } => ("不是有效的 tar 压缩包".to_owned(), "format"),
        ArchiveError::NotSevenZip { .. } => ("不是有效的 7z 压缩包".to_owned(), "format"),
        ArchiveError::CorruptSevenZip { .. } => ("7z 压缩包数据已损坏".to_owned(), "corrupt"),
        ArchiveError::CorruptZip { .. } => ("zip 压缩包数据已损坏".to_owned(), "corrupt"),
        ArchiveError::CorruptTar { .. } => ("tar 压缩包数据已损坏".to_owned(), "corrupt"),
        other => (other.to_string(), "other"),
    }
}

/// 按文件头判断格式，读不到再按扩展名。
fn detect_kind(path: &str, name: &str) -> Result<ArchiveKind, String> {
    use std::io::Read as _;
    if let Ok(mut file) = std::fs::File::open(path) {
        let mut head = [0u8; archive::HEAD_LEN];
        let mut len = 0;
        while len < head.len() {
            match file.read(&mut head[len..]) {
                Ok(0) => break,
                Ok(n) => len += n,
                Err(_) => break,
            }
        }
        if let Some(kind) = archive::kind_by_head(&head[..len]) {
            return Ok(kind);
        }
    }
    archive::archive_kind(name).ok_or_else(|| "不认识的压缩包格式".to_owned())
}

fn file_name_of(path: &str) -> String {
    Path::new(path)
        .file_name()
        .map(|n| n.to_string_lossy().into_owned())
        .unwrap_or_default()
}

fn password_supported(kind: ArchiveKind) -> bool {
    matches!(kind, ArchiveKind::Zip | ArchiveKind::SevenZip)
}

/// 解压线程数。上游只在固态盘上并行解压 zip（每个线程至少 8 个文件，内部上限 8 个线程）；
/// Android 设备的存储基本都是闪存，直接按可用核心数交给 arke-core 判定，其余格式保持单线程。
fn extract_workers(kind: ArchiveKind) -> usize {
    if matches!(kind, ArchiveKind::Zip) {
        std::thread::available_parallelism().map_or(1, |n| n.get())
    } else {
        1
    }
}

// ───────────────────────── 目录树缓存 ─────────────────────────

/// 缓存的压缩包目录树个数上限（上游桌面版为 4）。
const KEEP_TREES: usize = 3;
/// 缓存的条目总数上限（上游桌面版为 100 万；Android 内存更紧，收到 30 万）。
const KEEP_TREE_ITEMS: usize = 300_000;

struct CachedTree {
    path: PathBuf,
    len: u64,
    modified: Option<SystemTime>,
    tree: Arc<ArchiveTree>,
    items: usize,
}

#[derive(Default)]
struct TreeCache {
    /// 按最近使用排序，末尾最新。
    entries: Vec<CachedTree>,
}

impl TreeCache {
    fn lookup(&mut self, path: &Path, len: u64, modified: Option<SystemTime>) -> Option<Arc<ArchiveTree>> {
        let at = self
            .entries
            .iter()
            .position(|c| c.path == path && c.len == len && c.modified == modified)?;
        let hit = self.entries.remove(at);
        let tree = Arc::clone(&hit.tree);
        self.entries.push(hit);
        Some(tree)
    }

    fn insert(
        &mut self,
        path: PathBuf,
        len: u64,
        modified: Option<SystemTime>,
        tree: Arc<ArchiveTree>,
    ) {
        self.entries
            .retain(|c| !(c.path == path && c.len == len && c.modified == modified));
        let items = tree.len();
        // Android 上内存比桌面紧：单个就超过总上限的大目录树不留在缓存里（宁可下次再读，
        // 也不让一个几十万条目的目录树常驻）；其余情况超数量或总条数时从最久未用的开始丢。
        if items > KEEP_TREE_ITEMS {
            return;
        }
        self.entries.push(CachedTree {
            path,
            len,
            modified,
            tree,
            items,
        });
        loop {
            let total: usize = self.entries.iter().map(|c| c.items).sum();
            if self.entries.len() <= KEEP_TREES && total <= KEEP_TREE_ITEMS {
                break;
            }
            self.entries.remove(0);
        }
    }

    fn invalidate(&mut self, path: &Path) {
        self.entries.retain(|c| c.path != path);
    }
}

static TREE_CACHE: OnceLock<Mutex<TreeCache>> = OnceLock::new();

fn tree_cache() -> &'static Mutex<TreeCache> {
    TREE_CACHE.get_or_init(|| Mutex::new(TreeCache::default()))
}

fn file_stamp(path: &Path) -> Option<(u64, Option<SystemTime>)> {
    let meta = std::fs::metadata(path).ok()?;
    Some((meta.len(), meta.modified().ok()))
}

/// 读压缩包目录树；同一份文件（大小与修改时间不变）在最近列过目录或取过包内文件时直接复用。
/// 压缩 tar 这类只能从头解到尾的格式，没有缓存时每取一个包内文件都要先完整读一遍。
fn tree_for(
    path: &Path,
    kind: ArchiveKind,
    password: Option<&str>,
) -> Result<Arc<ArchiveTree>, ArchiveError> {
    let stamp = file_stamp(path);
    if let Some((len, modified)) = stamp
        && let Some(tree) = tree_cache()
            .lock()
            .unwrap_or_else(|e| e.into_inner())
            .lookup(path, len, modified)
    {
        return Ok(tree);
    }
    let cancel = AtomicBool::new(false);
    let opts = TreeOptions {
        cancel: &cancel,
        progress: &|_| {},
        partial: &|_| {},
        partial_every: Duration::from_millis(250),
        decode_legacy: &decode_legacy,
        local_time: &|_| None,
        password,
    };
    let tree = Arc::new(read_tree(path, kind, &opts)?);
    if let Some((len, modified)) = stamp {
        tree_cache()
            .lock()
            .unwrap_or_else(|e| e.into_inner())
            .insert(path.to_path_buf(), len, modified, Arc::clone(&tree));
    }
    Ok(tree)
}

// ───────────────────────── 列目录 ─────────────────────────

fn item_json(path: &str, size: u64, is_dir: bool, encrypted: bool) -> Value {
    json!({"path": path, "size": size, "dir": is_dir, "encrypted": encrypted})
}

fn collect_items(
    tree: &arke_core::archive::ArchiveTree,
    id: NodeId,
    prefix: &str,
    max: usize,
    items: &mut Vec<Value>,
    truncated: &mut bool,
) {
    if *truncated {
        return;
    }
    for child in tree.children(id) {
        let node = tree.node(child);
        let path = if prefix.is_empty() {
            node.name.to_owned()
        } else {
            format!("{prefix}/{}", node.name)
        };
        if items.len() < max {
            items.push(item_json(&path, node.size, node.is_dir, node.encrypted));
        } else {
            *truncated = true;
            return;
        }
        if node.is_dir {
            collect_items(tree, child, &path, max, items, truncated);
        }
    }
}

/// 整棵树里是否有加密条目；顺便返回条目总数（不构造路径，快）。
fn any_encrypted(tree: &arke_core::archive::ArchiveTree) -> bool {
    let mut stack = vec![NodeId::ROOT];
    while let Some(id) = stack.pop() {
        for child in tree.children(id) {
            let node = tree.node(child);
            if node.encrypted {
                return true;
            }
            if node.is_dir {
                stack.push(child);
            }
        }
    }
    false
}

fn tree_listing_json(
    kind: ArchiveKind,
    tree: &arke_core::archive::ArchiveTree,
    max: usize,
) -> String {
    let totals = tree.totals(NodeId::ROOT);
    let mut items = Vec::new();
    let mut truncated = false;
    collect_items(tree, NodeId::ROOT, "", max, &mut items, &mut truncated);
    let (changeable, change_error) = match tree.changeable() {
        Ok(()) => (true, Value::Null),
        Err(reason) => (false, Value::String(unchangeable_message(reason).to_owned())),
    };
    let encrypted = any_encrypted(tree);
    json!({
        "ok": true,
        "kind": kind.label(),
        "files": totals.files,
        "dirs": totals.dirs,
        "size": totals.size,
        "complete": tree.is_complete() && !truncated,
        "changeable": changeable,
        "changeError": change_error,
        "encrypted": encrypted,
        "passwordSupported": password_supported(kind),
        "items": items,
    })
    .to_string()
}

fn extra_listing_json(
    kind: ArchiveKind,
    listing: extra::Listing,
    changeable: bool,
    change_error: &str,
) -> String {
    let items: Vec<Value> = listing
        .items
        .into_iter()
        .map(|i| item_json(&i.path, i.size, i.is_dir, i.encrypted))
        .collect();
    json!({
        "ok": true,
        "kind": kind.label(),
        "files": listing.files,
        "dirs": listing.dirs,
        "size": listing.size,
        "complete": listing.complete,
        "changeable": changeable,
        "changeError": change_error,
        "encrypted": listing.encrypted,
        "passwordSupported": password_supported(kind),
        "items": items,
    })
    .to_string()
}

/// 本机路径列目录（支持密码：7z 头部加密需要，zip 列表本身不需要）。
#[must_use]
pub fn entries_path_json(path: &str, max: usize, password: Option<&str>) -> String {
    let max = max.clamp(1, MAX_ITEMS_CAP);
    if !Path::new(path).is_file() {
        return error_json("找不到压缩包文件", "other");
    }
    let name = file_name_of(path);
    let kind = match detect_kind(path, &name) {
        Ok(kind) => kind,
        Err(message) => return error_json(&message, "format"),
    };
    if extra::is_extra(kind) {
        return match extra::list(kind, Path::new(path), max) {
            Ok(listing) => extra_listing_json(
                kind,
                listing,
                false,
                unchangeable_message(Unchangeable::Format),
            ),
            Err(err) => error_json(&err.message, err.code),
        };
    }
    match tree_for(Path::new(path), kind, password) {
        Ok(tree) => tree_listing_json(kind, &tree, max),
        Err(err) => {
            let (message, code) = map_archive_error(&err);
            error_json(&message, code)
        }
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

fn record_progress(p: ExtractProgress) {
    let mut state = state_lock().lock().unwrap_or_else(|e| e.into_inner());
    state.done = p.done;
    state.total = p.total;
    state.files = p.files;
}

/// 启动后台解压；同一时间只允许一个任务。返回 `{"ok":true}` 或错误 JSON。
#[must_use]
pub fn extract_start(archive_path: &str, dest_path: &str, password: Option<&str>) -> String {
    let name = file_name_of(archive_path);
    let kind = match detect_kind(archive_path, &name) {
        Ok(kind) => kind,
        Err(message) => return error_json(&message, "format"),
    };
    if !Path::new(archive_path).is_file() {
        return error_json("找不到压缩包文件", "other");
    }
    {
        let mut state = state_lock().lock().unwrap_or_else(|e| e.into_inner());
        if state.running {
            return error_json("已经有一个解压任务在运行", "other");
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
    let password_owned = password.map(str::to_owned);
    let spawned = std::thread::Builder::new()
        .name("arke-archive-extract".to_owned())
        .spawn(move || {
            let result: Result<ExtractSummary, (String, &'static str)> = if extra::is_extra(kind) {
                extra::extract(
                    kind,
                    Path::new(&archive_owned),
                    Path::new(&dest_owned),
                    &EXTRACT_CANCEL,
                    &|p: ExtractProgress| record_progress(p),
                )
                .map_err(|err| (err.message, err.code))
            } else {
                let opts = ExtractOptions {
                    cancel: &EXTRACT_CANCEL,
                    progress: &record_progress,
                    decode_legacy: &decode_legacy,
                    local_time: &|_| None,
                    password: password_owned.as_deref(),
                    workers: extract_workers(kind),
                };
                archive::extract(Path::new(&archive_owned), Path::new(&dest_owned), kind, &opts)
                    .map_err(|err| map_archive_error(&err))
            };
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
                Err((message, _)) => {
                    state.error = Some(message);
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
    let started = state.finished || state.running;
    json!({
        "started": started,
        "running": state.running,
        "finished": state.finished,
        "done": state.done,
        "total": state.total,
        "files": state.files,
        "dirs": state.dirs,
        "skippedExisting": state.skipped_existing,
        "skippedUnsafe": state.skipped_unsafe,
        "cancelled": state.cancelled,
        "error": state.error,
        "dest": state.dest,
    })
    .to_string()
}

/// 请求取消正在进行的解压。
pub fn extract_cancel() {
    EXTRACT_CANCEL.store(true, Ordering::SeqCst);
}

/// 把压缩包里的单个文件取到 `dest_dir`（用于点开预览）；返回 JSON `{"ok":true,"file":"..."}`。
#[must_use]
pub fn extract_one_json(
    archive_path: &str,
    entry_path: &str,
    dest_dir: &str,
    password: Option<&str>,
) -> String {
    let name = file_name_of(archive_path);
    let kind = match detect_kind(archive_path, &name) {
        Ok(kind) => kind,
        Err(message) => return error_json(&message, "format"),
    };
    if extra::is_extra(kind) {
        return match extra::extract_one(kind, Path::new(archive_path), entry_path, Path::new(dest_dir)) {
            Ok(file) => json!({"ok": true, "file": file.to_string_lossy()}).to_string(),
            Err(err) => error_json(&err.message, err.code),
        };
    }
    let archive_path = Path::new(archive_path);
    let cancel = AtomicBool::new(false);
    let tree = match tree_for(archive_path, kind, password) {
        Ok(tree) => tree,
        Err(err) => {
            let (message, code) = map_archive_error(&err);
            return error_json(&message, code);
        }
    };
    let Some(node_id) = tree.find(entry_path) else {
        return error_json("压缩包里找不到这个文件（可能列表未读全）", "other");
    };
    if tree.node(node_id).is_dir {
        return error_json("这是一个文件夹", "other");
    }
    let opts = ExtractOptions {
        cancel: &cancel,
        progress: &|_| {},
        decode_legacy: &decode_legacy,
        local_time: &|_| None,
        password,
        workers: 1,
    };
    let dest = PathBuf::from(dest_dir);
    if let Err(err) = std::fs::create_dir_all(&dest) {
        return error_json(&format!("无法创建缓存目录：{err}"), "other");
    }
    match archive::extract_items(archive_path, tree.as_ref(), &[node_id], &dest, &opts) {
        Ok(summary) => {
            let file_path = std::fs::read_dir(&dest).ok().and_then(|entries| {
                entries
                    .flatten()
                    .map(|entry| entry.path())
                    .find(|path| path.is_file())
            });
            let Some(file_path) = file_path else {
                return error_json("无法读取压缩包里的这个文件", "other");
            };
            if summary.files == 0 {
                return error_json("无法读取压缩包里的这个文件", "other");
            }
            json!({"ok": true, "file": file_path.to_string_lossy()}).to_string()
        }
        Err(err) => {
            let (message, code) = map_archive_error(&err);
            error_json(&message, code)
        }
    }
}

// ───────────────────────── zip 包内修改 ─────────────────────────

#[derive(Deserialize, Default, Clone, Copy)]
#[serde(rename_all = "lowercase")]
enum ClashArg {
    #[default]
    Fail,
    Skip,
    Replace,
}

impl From<ClashArg> for archive::Clash {
    fn from(value: ClashArg) -> Self {
        match value {
            ClashArg::Fail => Self::Fail,
            ClashArg::Skip => Self::Skip,
            ClashArg::Replace => Self::Replace,
        }
    }
}

#[derive(Deserialize)]
#[serde(tag = "op", rename_all = "lowercase")]
enum ChangeOp {
    Add {
        from: String,
        to: String,
        #[serde(default)]
        clash: ClashArg,
    },
    Move {
        from: String,
        to: String,
        #[serde(default)]
        clash: ClashArg,
    },
    Mkdir {
        path: String,
    },
    Delete {
        path: String,
    },
}

/// 修改 zip：增（从本机路径）/ 删 / 改名移动 / 新建文件夹，一次原子重写。
#[must_use]
pub fn change_json(archive_path: &str, ops_json: &str, password: Option<&str>) -> String {
    let name = file_name_of(archive_path);
    let kind = match detect_kind(archive_path, &name) {
        Ok(kind) => kind,
        Err(message) => return error_json(&message, "format"),
    };
    if kind != ArchiveKind::Zip {
        return error_json(unchangeable_message(Unchangeable::Format), "unchangeable");
    }
    let ops: Vec<ChangeOp> = match serde_json::from_str(ops_json) {
        Ok(ops) => ops,
        Err(err) => return error_json(&format!("修改指令格式错误：{err}"), "other"),
    };
    if ops.is_empty() {
        return json!({"ok": true, "files": 0, "dirs": 0, "moved": 0, "deleted": 0})
            .to_string();
    }
    let tree = match tree_for(Path::new(archive_path), kind, None) {
        Ok(tree) => tree,
        Err(err) => {
            let (message, code) = map_archive_error(&err);
            return error_json(&message, code);
        }
    };
    if let Err(reason) = tree.changeable() {
        return error_json(unchangeable_message(reason), "unchangeable");
    }
    let changes: Vec<ZipChange> = ops
        .into_iter()
        .map(|op| match op {
            ChangeOp::Add { from, to, clash } => ZipChange::Add {
                from: PathBuf::from(from),
                to,
                clash: clash.into(),
            },
            ChangeOp::Move { from, to, clash } => ZipChange::Move {
                from,
                to,
                clash: clash.into(),
            },
            ChangeOp::Mkdir { path } => ZipChange::NewFolder { path },
            ChangeOp::Delete { path } => ZipChange::Delete { path },
        })
        .collect();
    let cancel = AtomicBool::new(false);
    let opts = archive::ChangeOptions {
        cancel: &cancel,
        progress: &|_| {},
        decode_legacy: &decode_legacy,
        local_time: &|_| None,
        password,
    };
    match change_zip(Path::new(archive_path), tree.stamp(), &changes, &opts) {
        Ok(summary) => {
            tree_cache()
                .lock()
                .unwrap_or_else(|e| e.into_inner())
                .invalidate(Path::new(archive_path));
            json!({
            "ok": true,
            "files": summary.files,
            "dirs": summary.dirs,
            "moved": summary.moved,
            "deleted": summary.deleted,
            "kept": summary.kept.len(),
            "skipped": summary.skipped.len(),
            "cancelled": summary.cancelled,
            "undo": summary.undo.is_some(),
            })
            .to_string()
        }
        Err(err) => {
            let (message, code) = map_archive_error(&err);
            error_json(&message, code)
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write as _;
    use std::sync::Mutex;
    use std::time::{Duration, Instant};

    /// 后台解压状态是进程级单例，涉及解压的测试串行跑。
    static TEST_EXTRACT_LOCK: Mutex<()> = Mutex::new(());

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
        let json = entries_path_json(zip.to_str().unwrap(), 100, None);
        let root: Value = serde_json::from_str(&json).unwrap();
        assert_eq!(root["ok"], true, "{json}");
        assert_eq!(root["files"], 2, "{json}");
        assert_eq!(root["changeable"], true, "{json}");
        assert_eq!(root["passwordSupported"], true, "{json}");
        let paths: Vec<&str> = root["items"]
            .as_array()
            .unwrap()
            .iter()
            .map(|i| i["path"].as_str().unwrap())
            .collect();
        assert!(paths.contains(&"docs/readme.txt"), "{paths:?}");
        assert!(paths.contains(&"top.txt"), "{paths:?}");
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn extracts_and_reads_one() {
        let _guard = TEST_EXTRACT_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let dir = temp_dir("extract");
        let zip = sample_zip(&dir);
        let dest = dir.join("out");
        let started = extract_start(zip.to_str().unwrap(), dest.to_str().unwrap(), None);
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
            None,
        );
        assert!(one.contains("\"ok\":true"), "{one}");
        assert_eq!(std::fs::read(one_dir.join("readme.txt")).unwrap(), b"hello archive");
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn changes_zip_add_move_mkdir_delete() {
        let dir = temp_dir("change");
        let zip = sample_zip(&dir);
        let extra_file = dir.join("new.txt");
        std::fs::write(&extra_file, b"brand new").unwrap();
        let ops = serde_json::json!([
            {"op": "mkdir", "path": "fresh"},
            {"op": "add", "from": extra_file.to_string_lossy(), "to": "fresh/new.txt", "clash": "fail"},
            {"op": "move", "from": "top.txt", "to": "fresh/top-renamed.txt", "clash": "fail"},
            {"op": "delete", "path": "docs/readme.txt"}
        ])
        .to_string();
        let json = change_json(zip.to_str().unwrap(), &ops, None);
        let root: Value = serde_json::from_str(&json).unwrap();
        assert_eq!(root["ok"], true, "{json}");
        assert_eq!(root["files"], 1, "{json}");
        assert_eq!(root["moved"], 1, "{json}");
        assert_eq!(root["deleted"], 1, "{json}");

        let listing = entries_path_json(zip.to_str().unwrap(), 100, None);
        let listing: Value = serde_json::from_str(&listing).unwrap();
        let paths: Vec<&str> = listing["items"]
            .as_array()
            .unwrap()
            .iter()
            .map(|i| i["path"].as_str().unwrap())
            .collect();
        assert!(paths.contains(&"fresh/new.txt"), "{paths:?}");
        assert!(paths.contains(&"fresh/top-renamed.txt"), "{paths:?}");
        assert!(!paths.contains(&"top.txt"), "{paths:?}");
        assert!(!paths.contains(&"docs/readme.txt"), "{paths:?}");

        // 同名再添加：按 fail 策略应报 exists
        let ops = serde_json::json!([
            {"op": "add", "from": extra_file.to_string_lossy(), "to": "fresh/new.txt", "clash": "fail"}
        ])
        .to_string();
        let json = change_json(zip.to_str().unwrap(), &ops, None);
        let root: Value = serde_json::from_str(&json).unwrap();
        assert_eq!(root["ok"], false, "{json}");
        assert_eq!(root["code"], "exists", "{json}");
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn tar_compressed_formats_roundtrip() {
        let _guard = TEST_EXTRACT_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        use std::io::Write as _;
        let dir = temp_dir("tarx");
        let mut tar_bytes = Vec::new();
        {
            let mut builder = tar::Builder::new(&mut tar_bytes);
            let data = b"compressed tar hello";
            let mut header = tar::Header::new_gnu();
            header.set_size(data.len() as u64);
            header.set_mode(0o644);
            header.set_cksum();
            builder.append_data(&mut header, "inner/hello.txt", &data[..]).unwrap();
            builder.finish().unwrap();
        }

        // xz
        let xz_path = dir.join("sample.tar.xz");
        {
            let file = std::fs::File::create(&xz_path).unwrap();
            let mut writer = lzma_rust2::XzWriter::new(file, lzma_rust2::XzOptions::default()).unwrap();
            writer.write_all(&tar_bytes).unwrap();
            writer.finish().unwrap();
        }
        let json = entries_path_json(xz_path.to_str().unwrap(), 100, None);
        let root: Value = serde_json::from_str(&json).unwrap();
        assert_eq!(root["ok"], true, "{json}");
        assert_eq!(root["files"], 1, "{json}");
        assert_eq!(root["items"][0]["path"], "inner/hello.txt", "{json}");
        let out = dir.join("out-xz");
        let started = extract_start(xz_path.to_str().unwrap(), out.to_str().unwrap(), None);
        assert!(started.contains("\"ok\":true"), "{started}");
        let deadline = Instant::now() + Duration::from_secs(10);
        loop {
            let status = extract_status_json();
            if status.contains("\"finished\":true") {
                assert!(!status.contains("\"error\":\""), "{status}");
                break;
            }
            assert!(Instant::now() < deadline, "extract timed out: {status}");
            std::thread::sleep(Duration::from_millis(20));
        }
        assert_eq!(std::fs::read(out.join("inner/hello.txt")).unwrap(), b"compressed tar hello");

        // bzip2
        let bz_path = dir.join("sample.tar.bz2");
        {
            let file = std::fs::File::create(&bz_path).unwrap();
            let mut writer = bzip2::write::BzEncoder::new(file, bzip2::Compression::default());
            writer.write_all(&tar_bytes).unwrap();
            writer.finish().unwrap();
        }
        let json = entries_path_json(bz_path.to_str().unwrap(), 100, None);
        let root: Value = serde_json::from_str(&json).unwrap();
        assert_eq!(root["ok"], true, "{json}");
        let one = extract_one_json(bz_path.to_str().unwrap(), "inner/hello.txt", dir.join("one-bz").to_str().unwrap(), None);
        assert!(one.contains("\"ok\":true"), "{one}");

        // zstd
        let zst_path = dir.join("sample.tar.zst");
        {
            let encoded = ruzstd::encoding::compress_to_vec(
                &tar_bytes[..],
                ruzstd::encoding::CompressionLevel::Fastest,
            );
            std::fs::write(&zst_path, encoded).unwrap();
        }
        let json = entries_path_json(zst_path.to_str().unwrap(), 100, None);
        let root: Value = serde_json::from_str(&json).unwrap();
        assert_eq!(root["ok"], true, "{json}");
        assert_eq!(root["files"], 1, "{json}");
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn rar5_store_lists_and_extracts() {
        let _guard = TEST_EXTRACT_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let dir = temp_dir("rar");
        let path = dir.join("demo.rar");
        let mut builder = rar_codec::ArchiveBuilder::new();
        builder.add_stored("docs/inside.txt", b"rar payload").unwrap();
        std::fs::write(&path, builder.finish()).unwrap();
        let json = entries_path_json(path.to_str().unwrap(), 100, None);
        let root: Value = serde_json::from_str(&json).unwrap();
        assert_eq!(root["ok"], true, "{json}");
        assert_eq!(root["files"], 1, "{json}");
        assert_eq!(root["changeable"], false, "{json}");
        assert_eq!(root["items"][0]["path"], "docs/inside.txt", "{json}");

        let out = dir.join("out-rar");
        let started = extract_start(path.to_str().unwrap(), out.to_str().unwrap(), None);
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
        assert_eq!(std::fs::read(out.join("docs/inside.txt")).unwrap(), b"rar payload");
        let one = extract_one_json(path.to_str().unwrap(), "docs/inside.txt", dir.join("one-rar").to_str().unwrap(), None);
        assert!(one.contains("\"ok\":true"), "{one}");
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn encrypted_zip_asks_for_password() {
        let _guard = TEST_EXTRACT_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let dir = temp_dir("enc");
        let path = dir.join("secret.zip");
        {
            let file = std::fs::File::create(&path).unwrap();
            let mut zip = zip::ZipWriter::new(file);
            let options = zip::write::SimpleFileOptions::default()
                .with_aes_encryption(zip::AesMode::Aes256, "pw123");
            zip.start_file("secret.txt", options).unwrap();
            zip.write_all(b"top secret").unwrap();
            zip.finish().unwrap();
        }
        let json = entries_path_json(path.to_str().unwrap(), 100, None);
        let root: Value = serde_json::from_str(&json).unwrap();
        assert_eq!(root["ok"], true, "{json}");
        assert_eq!(root["encrypted"], true, "{json}");

        let out = dir.join("out-none");
        let started = extract_start(path.to_str().unwrap(), out.to_str().unwrap(), None);
        assert!(started.contains("\"ok\":true"), "{started}");
        let deadline = Instant::now() + Duration::from_secs(5);
        loop {
            let status: Value = serde_json::from_str(&extract_status_json()).unwrap();
            if status["finished"] == true {
                assert!(status["error"].as_str().unwrap_or("").contains("密码"), "{status}");
                break;
            }
            assert!(Instant::now() < deadline, "extract timed out: {status}");
            std::thread::sleep(Duration::from_millis(20));
        }

        let out_ok = dir.join("out-ok");
        let started = extract_start(path.to_str().unwrap(), out_ok.to_str().unwrap(), Some("pw123"));
        assert!(started.contains("\"ok\":true"), "{started}");
        let deadline = Instant::now() + Duration::from_secs(5);
        loop {
            let status: Value = serde_json::from_str(&extract_status_json()).unwrap();
            if status["finished"] == true {
                assert!(status["error"].is_null(), "{status}");
                break;
            }
            assert!(Instant::now() < deadline, "extract timed out: {status}");
            std::thread::sleep(Duration::from_millis(20));
        }
        assert_eq!(std::fs::read(out_ok.join("secret.txt")).unwrap(), b"top secret");
        let _ = std::fs::remove_dir_all(&dir);
    }

    /// 写一个含 `count` 个小文件的 zip，用于并行解压与缓存测试。
    fn many_files_zip(dir: &Path, name: &str, count: usize) -> PathBuf {
        let path = dir.join(name);
        let file = std::fs::File::create(&path).unwrap();
        let mut zip = zip::ZipWriter::new(file);
        let options = zip::write::SimpleFileOptions::default();
        for i in 0..count {
            zip.start_file(format!("d{}/f{i}.txt", i % 5), options).unwrap();
            zip.write_all(format!("content-{i}").as_bytes()).unwrap();
        }
        zip.finish().unwrap();
        path
    }

    fn wait_extract_finished() -> Value {
        let deadline = Instant::now() + Duration::from_secs(15);
        loop {
            let status: Value = serde_json::from_str(&extract_status_json()).unwrap();
            if status["finished"] == true {
                return status;
            }
            assert!(Instant::now() < deadline, "extract timed out: {status}");
            std::thread::sleep(Duration::from_millis(20));
        }
    }

    #[test]
    fn cache_reuses_tree_and_invalidates_on_change() {
        let dir = temp_dir("cache");
        let zip = sample_zip(&dir);
        let path = Path::new(&zip);
        let first = tree_for(path, ArchiveKind::Zip, None).unwrap();
        let second = tree_for(path, ArchiveKind::Zip, None).unwrap();
        assert!(Arc::ptr_eq(&first, &second));
        // 列目录后取包内单文件，用的是同一棵树，不再重读压缩包
        let _ = entries_path_json(zip.to_str().unwrap(), 100, None);
        let one_dir = dir.join("one");
        let one = extract_one_json(zip.to_str().unwrap(), "docs/readme.txt", one_dir.to_str().unwrap(), None);
        assert!(one.contains("\"ok\":true"), "{one}");
        assert!(Arc::ptr_eq(&first, &tree_for(path, ArchiveKind::Zip, None).unwrap()));

        let extra = dir.join("n.txt");
        std::fs::write(&extra, b"new").unwrap();
        let ops = serde_json::json!([
            {"op": "add", "from": extra.to_string_lossy(), "to": "new.txt", "clash": "fail"}
        ])
        .to_string();
        let changed = change_json(zip.to_str().unwrap(), &ops, None);
        assert!(changed.contains("\"ok\":true"), "{changed}");
        // 修改成功后旧树被清掉，下次重新读
        let third = tree_for(path, ArchiveKind::Zip, None).unwrap();
        assert!(!Arc::ptr_eq(&first, &third));
        let listing: Value = serde_json::from_str(&entries_path_json(zip.to_str().unwrap(), 100, None)).unwrap();
        let paths: Vec<&str> = listing["items"]
            .as_array()
            .unwrap()
            .iter()
            .map(|i| i["path"].as_str().unwrap())
            .collect();
        assert!(paths.contains(&"new.txt"), "{paths:?}");
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn cache_keeps_most_recent_trees_within_limit() {
        let dir = temp_dir("cache-limit");
        let paths: Vec<PathBuf> = (0..KEEP_TREES + 2)
            .map(|i| many_files_zip(&dir, &format!("many-{i}.zip"), 3))
            .collect();
        for path in &paths {
            let _ = tree_for(path, ArchiveKind::Zip, None).unwrap();
        }
        let cache = tree_cache().lock().unwrap_or_else(|e| e.into_inner());
        assert_eq!(cache.entries.len(), KEEP_TREES);
        assert!(cache.entries.iter().any(|c| c.path == paths[paths.len() - 1]));
        assert!(!cache.entries.iter().any(|c| c.path == paths[0]));
        drop(cache);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn extracts_many_zip_files_with_workers() {
        let _guard = TEST_EXTRACT_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let dir = temp_dir("parallel");
        let zip = many_files_zip(&dir, "many.zip", 72);
        let dest = dir.join("out");
        let started = extract_start(zip.to_str().unwrap(), dest.to_str().unwrap(), None);
        assert!(started.contains("\"ok\":true"), "{started}");
        let status = wait_extract_finished();
        assert!(status["error"].is_null(), "{status}");
        assert_eq!(status["files"], 72, "{status}");
        for i in 0..72 {
            let got = std::fs::read(dest.join(format!("d{}/f{i}.txt", i % 5))).unwrap();
            assert_eq!(got, format!("content-{i}").as_bytes());
        }
        let _ = std::fs::remove_dir_all(&dir);
    }
}
