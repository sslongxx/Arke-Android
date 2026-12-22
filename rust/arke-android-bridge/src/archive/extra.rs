//! Android 上补齐上游在非 Windows 平台没有的压缩包格式：
//! - tar.xz / tar.bz2 / tar.zst：纯 Rust 流式解码（lzma-rust2 / bzip2 / ruzstd），边解边解析 tar；
//! - RAR：`rar-codec`（Apache-2.0，纯 Rust，RAR4/RAR5 存储与 LZ/Huffman/PPMd 解码，支持自解压
//!   以外的固实包与 RAR5 分卷），整卷 mmap 进地址空间，不额外复制一份到堆。
//!
//! 路径安全、不覆盖已有文件、跳过链接的规则与 `arke-core::archive` 保持一致
//! （复用 `archive::safe_relative_path`）。加密的 RAR / 不支持的特性给出明确中文错误。

use std::fs::{self, File, OpenOptions};
use std::io::{self, BufReader, Read, Write};
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};

use arke_core::archive::{self, ArchiveKind, ExtractProgress, ExtractSummary};
use memmap2::MmapOptions;
use rar_codec::EntryKind;

use super::decode_legacy;

pub struct ExtraError {
    pub message: String,
    pub code: &'static str,
}

impl ExtraError {
    fn new(message: impl Into<String>, code: &'static str) -> Self {
        Self {
            message: message.into(),
            code,
        }
    }

    fn other(message: impl Into<String>) -> Self {
        Self::new(message, "other")
    }
}

pub struct Item {
    pub path: String,
    pub size: u64,
    pub is_dir: bool,
    pub encrypted: bool,
}

pub struct Listing {
    pub items: Vec<Item>,
    pub files: u64,
    pub dirs: u64,
    pub size: u64,
    pub complete: bool,
    pub encrypted: bool,
}

impl Default for Listing {
    fn default() -> Self {
        Self {
            items: Vec::new(),
            files: 0,
            dirs: 0,
            size: 0,
            complete: true,
            encrypted: false,
        }
    }
}

pub fn is_extra(kind: ArchiveKind) -> bool {
    matches!(
        kind,
        ArchiveKind::TarXz | ArchiveKind::TarBz2 | ArchiveKind::TarZst | ArchiveKind::Rar
    )
}

/// 解压时的拷贝缓冲区，与上游 `copy_entry` 一致（256 KB）；比 64 KB 少一半以上的
/// read / write 调用，闪存上顺序写大块也更快。
const COPY_BUF: usize = 256 * 1024;

/// 读 tar 条目或解码文件头出错时的统一提示。
fn corrupt(kind: ArchiveKind, err: impl std::fmt::Display) -> ExtraError {
    ExtraError::new(format!("无法读取 {}：{err}", kind.label()), "corrupt")
}

// ───────────────────────── tar.xz / tar.bz2 / tar.zst ─────────────────────────

struct CountingReader<R> {
    inner: R,
    counter: Arc<AtomicU64>,
}

impl<R: Read> Read for CountingReader<R> {
    fn read(&mut self, buf: &mut [u8]) -> io::Result<usize> {
        let n = self.inner.read(buf)?;
        self.counter.fetch_add(n as u64, Ordering::Relaxed);
        Ok(n)
    }
}

fn open_tar_decoder<R: Read + 'static>(
    kind: ArchiveKind,
    file: R,
) -> Result<Box<dyn Read>, ExtraError> {
    match kind {
        ArchiveKind::TarXz => Ok(Box::new(lzma_rust2::XzReader::new(file, true))),
        ArchiveKind::TarBz2 => Ok(Box::new(bzip2::read::MultiBzDecoder::new(file))),
        ArchiveKind::TarZst => {
            let decoder = ruzstd::decoding::StreamingDecoder::new(file)
                .map_err(|err| ExtraError::new(format!("无法读取 tar.zst：{err}"), "format"))?;
            Ok(Box::new(decoder))
        }
        _ => Err(ExtraError::other("内部错误：不是压缩 tar 格式")),
    }
}

/// 解压后的 tar 数据流、已读压缩字节计数、压缩包总字节数。
type TarSource = (Box<dyn Read>, Arc<AtomicU64>, u64);

fn open_tar(kind: ArchiveKind, path: &Path) -> Result<TarSource, ExtraError> {
    let file =
        File::open(path).map_err(|err| ExtraError::other(format!("无法打开压缩包：{err}")))?;
    let total = file.metadata().map(|m| m.len()).unwrap_or(0);
    // 压缩解码器逐小段向底层要数据，套一层缓冲区减少读系统调用。
    let file = BufReader::with_capacity(64 * 1024, file);
    let counter = Arc::new(AtomicU64::new(0));
    let source = CountingReader {
        inner: file,
        counter: Arc::clone(&counter),
    };
    let decoder = open_tar_decoder(kind, source)?;
    Ok((decoder, counter, total))
}

fn safe_tar_path(raw: &[u8]) -> Option<PathBuf> {
    archive::safe_relative_path(raw, &decode_legacy)
}

fn tar_list(kind: ArchiveKind, path: &Path, max: usize) -> Result<Listing, ExtraError> {
    let (reader, _counter, _total) = open_tar(kind, path)?;
    let mut tar = tar::Archive::new(reader);
    let entries = tar.entries().map_err(|err| corrupt(kind, err))?;
    let mut listing = Listing::default();
    for entry in entries {
        let entry = entry.map_err(|err| corrupt(kind, err))?;
        let raw = entry.path_bytes().into_owned();
        let Some(rel) = safe_tar_path(&raw) else {
            continue;
        };
        let rel_path = rel.to_string_lossy().replace('\\', "/");
        let kind_entry = entry.header().entry_type();
        let (is_dir, size) = if kind_entry.is_dir() {
            (true, 0)
        } else if kind_entry.is_file() {
            (false, entry.header().size().unwrap_or(0))
        } else {
            // 链接 / 设备文件：与上游一致，不列出也不解压
            continue;
        };
        if listing.items.len() >= max {
            listing.complete = false;
            break;
        }
        if is_dir {
            listing.dirs += 1;
        } else {
            listing.files += 1;
            listing.size = listing.size.saturating_add(size);
        }
        listing.items.push(Item {
            path: rel_path,
            size,
            is_dir,
            encrypted: false,
        });
    }
    Ok(listing)
}

fn tar_extract(
    kind: ArchiveKind,
    path: &Path,
    dest: &Path,
    cancel: &AtomicBool,
    on_progress: &dyn Fn(ExtractProgress),
) -> Result<ExtractSummary, ExtraError> {
    fs::create_dir_all(dest)
        .map_err(|err| ExtraError::other(format!("无法创建解压目录：{err}")))?;
    let (reader, counter, total) = open_tar(kind, path)?;
    let mut tar = tar::Archive::new(reader);
    let entries = tar.entries().map_err(|err| corrupt(kind, err))?;
    let mut summary = ExtractSummary::default();
    let mut buf = vec![0u8; COPY_BUF];
    for entry in entries {
        if cancel.load(Ordering::Relaxed) {
            summary.cancelled = true;
            break;
        }
        let mut entry = entry.map_err(|err| corrupt(kind, err))?;
        let raw = entry.path_bytes().into_owned();
        let Some(rel) = safe_tar_path(&raw) else {
            summary.skipped_unsafe += 1;
            continue;
        };
        let target = dest.join(&rel);
        let kind_entry = entry.header().entry_type();
        if kind_entry.is_dir() {
            if let Err(err) = fs::create_dir_all(&target) {
                return Err(ExtraError::other(format!("无法写入：{err}")));
            }
            summary.dirs += 1;
            continue;
        }
        if !kind_entry.is_file() {
            summary.skipped_unsafe += 1;
            continue;
        }
        if target.symlink_metadata().is_ok() {
            summary.skipped_existing += 1;
            continue;
        }
        if let Some(parent) = target.parent()
            && let Err(err) = fs::create_dir_all(parent)
        {
            return Err(ExtraError::other(format!("无法写入：{err}")));
        }
        let mut out = match OpenOptions::new()
            .write(true)
            .create_new(true)
            .open(&target)
        {
            Ok(file) => file,
            Err(err) if err.kind() == io::ErrorKind::AlreadyExists => {
                summary.skipped_existing += 1;
                continue;
            }
            Err(err) => return Err(ExtraError::other(format!("无法写入：{err}"))),
        };
        let mut cancelled = false;
        loop {
            if cancel.load(Ordering::Relaxed) {
                cancelled = true;
                break;
            }
            let read = match entry.read(&mut buf) {
                Ok(0) => break,
                Ok(n) => n,
                Err(err) => {
                    let _ = fs::remove_file(&target);
                    return Err(ExtraError::new(
                        format!("解压失败，压缩包可能已损坏：{err}"),
                        "corrupt",
                    ));
                }
            };
            if let Err(err) = out.write_all(&buf[..read]) {
                let _ = fs::remove_file(&target);
                return Err(ExtraError::other(format!("写入失败：{err}")));
            }
            on_progress(ExtractProgress {
                done: counter.load(Ordering::Relaxed).min(total),
                total,
                files: summary.files,
            });
        }
        if cancelled {
            drop(out);
            let _ = fs::remove_file(&target);
            summary.cancelled = true;
            break;
        }
        summary.files += 1;
        on_progress(ExtractProgress {
            done: counter.load(Ordering::Relaxed).min(total),
            total,
            files: summary.files,
        });
    }
    Ok(summary)
}

fn tar_extract_one(
    kind: ArchiveKind,
    path: &Path,
    entry_path: &str,
    dest_dir: &Path,
) -> Result<PathBuf, ExtraError> {
    let (reader, _counter, _total) = open_tar(kind, path)?;
    let mut tar = tar::Archive::new(reader);
    let entries = tar.entries().map_err(|err| corrupt(kind, err))?;
    let wanted = entry_path.trim_matches('/');
    for entry in entries {
        let mut entry = entry.map_err(|err| corrupt(kind, err))?;
        let raw = entry.path_bytes().into_owned();
        let Some(rel) = safe_tar_path(&raw) else {
            continue;
        };
        if rel.to_string_lossy().replace('\\', "/") != wanted {
            continue;
        }
        let kind_entry = entry.header().entry_type();
        if kind_entry.is_dir() {
            return Err(ExtraError::other("这是一个文件夹"));
        }
        if !kind_entry.is_file() {
            return Err(ExtraError::other("无法读取压缩包里的这个文件"));
        }
        fs::create_dir_all(dest_dir)
            .map_err(|err| ExtraError::other(format!("无法创建缓存目录：{err}")))?;
        let name = rel
            .file_name()
            .map(|n| n.to_string_lossy().into_owned())
            .unwrap_or_else(|| "file".to_owned());
        let target = dest_dir.join(name);
        let mut out = File::create(&target)
            .map_err(|err| ExtraError::other(format!("无法写入缓存文件：{err}")))?;
        let mut buf = vec![0u8; COPY_BUF];
        loop {
            let read = entry.read(&mut buf).map_err(|err| {
                ExtraError::new(format!("解压失败，压缩包可能已损坏：{err}"), "corrupt")
            })?;
            if read == 0 {
                break;
            }
            out.write_all(&buf[..read])
                .map_err(|err| ExtraError::other(format!("无法写入缓存文件：{err}")))?;
        }
        out.flush()
            .map_err(|err| ExtraError::other(format!("无法写入缓存文件：{err}")))?;
        return Ok(target);
    }
    Err(ExtraError::other(
        "压缩包里找不到这个文件（可能列表未读全）",
    ))
}

// ───────────────────────── RAR（rar-codec） ─────────────────────────

fn map_rar_error(err: rar_codec::Error) -> ExtraError {
    use rar_codec::Error as E;
    match err {
        E::BadMagic => ExtraError::new("不是有效的 RAR 压缩包", "format"),
        E::Truncated => ExtraError::new("RAR 压缩包不完整或被截断", "corrupt"),
        E::Malformed(what) => ExtraError::new(format!("RAR 结构损坏：{what}"), "corrupt"),
        E::BadCrc(what) => ExtraError::new(
            format!("RAR 数据校验失败（{what}），压缩包可能已损坏"),
            "corrupt",
        ),
        E::Unsupported(what) if what.contains("encrypt") => ExtraError::new(
            "加密的 RAR 暂不支持（内置解码器未含 RAR 加密）",
            "unsupported",
        ),
        E::Unsupported(what) => ExtraError::new(
            format!("这个 RAR 使用了暂不支持的特性：{what}"),
            "unsupported",
        ),
    }
}

/// 找到同一组分卷（`.part1.rar` 起，或 `.rar` + `.r00` 起）；从中间卷打开会提示。
fn rar_volumes(path: &Path) -> Result<Vec<PathBuf>, ExtraError> {
    let name = path
        .file_name()
        .map(|n| n.to_string_lossy().into_owned())
        .unwrap_or_default();
    let lower = name.to_ascii_lowercase();
    if lower.ends_with(".rar") && name.is_ascii() {
        if let Some(idx) = lower.rfind(".part") {
            let digits = &name[idx + 5..name.len() - 4];
            if !digits.is_empty() && digits.bytes().all(|b| b.is_ascii_digit()) {
                let number: u32 = digits.parse().unwrap_or(0);
                if number > 1 {
                    return Err(ExtraError::other("请从分卷第 1 卷（.part1.rar）打开"));
                }
                let prefix = &name[..idx];
                let width = digits.len();
                let mut parts = Vec::new();
                for i in 1..=9999u32 {
                    let candidate = path.with_file_name(format!("{prefix}.part{i:0width$}.rar"));
                    if !candidate.is_file() {
                        break;
                    }
                    parts.push(candidate);
                }
                if !parts.is_empty() {
                    return Ok(parts);
                }
            }
        }
        let stem = &name[..name.len() - 4];
        let mut parts = vec![path.to_path_buf()];
        for i in 0..9900u32 {
            let candidate = path.with_file_name(format!("{stem}.r{i:02}"));
            if candidate.is_file() {
                parts.push(candidate);
            } else {
                break;
            }
        }
        return Ok(parts);
    }
    Ok(vec![path.to_path_buf()])
}

fn with_rar<R>(
    path: &Path,
    f: impl FnOnce(&rar_codec::Archive<'_>) -> Result<R, ExtraError>,
) -> Result<R, ExtraError> {
    let volume_paths = rar_volumes(path)?;
    let mut _files = Vec::with_capacity(volume_paths.len());
    let mut maps = Vec::with_capacity(volume_paths.len());
    for volume in &volume_paths {
        let file = File::open(volume).map_err(|err| {
            let name = volume
                .file_name()
                .map(|n| n.to_string_lossy().into_owned())
                .unwrap_or_default();
            ExtraError::other(format!("无法打开分卷「{name}」：{err}"))
        })?;
        // SAFETY: 只读映射；映射在 `maps` 中一直存活到归档用完，期间我们不修改该文件。
        let map = unsafe { MmapOptions::new().map(&file) }
            .map_err(|err| ExtraError::other(format!("无法读取压缩包：{err}")))?;
        _files.push(file);
        maps.push(map);
    }
    let slices: Vec<&[u8]> = maps.iter().map(|m| m.as_ref()).collect();
    let archive = if slices.len() > 1 {
        rar_codec::Archive::open_multi(&slices).map_err(map_rar_error)?
    } else {
        rar_codec::Archive::open(slices[0]).map_err(map_rar_error)?
    };
    if archive.encrypted {
        return Err(ExtraError::new(
            "这个 RAR 的头部已加密，暂不支持打开",
            "unsupported",
        ));
    }
    f(&archive)
}

fn rar_rel_path(name: &str) -> Option<(PathBuf, String)> {
    let unified = name.replace('\\', "/");
    let raw = unified.as_bytes();
    let rel = archive::safe_relative_path(raw, &decode_legacy)?;
    let text = rel.to_string_lossy().replace('\\', "/");
    Some((rel, text))
}

fn rar_list(path: &Path, max: usize) -> Result<Listing, ExtraError> {
    with_rar(path, |archive| {
        let mut listing = Listing::default();
        for entry in archive.entries() {
            if !matches!(entry.kind, EntryKind::File | EntryKind::Directory) {
                continue;
            }
            let Some((_, text)) = rar_rel_path(&entry.name) else {
                continue;
            };
            let is_dir = matches!(entry.kind, EntryKind::Directory);
            let size = if is_dir || entry.size_unknown {
                0
            } else {
                entry.unpacked_size
            };
            if listing.items.len() >= max {
                listing.complete = false;
                break;
            }
            if is_dir {
                listing.dirs += 1;
            } else {
                listing.files += 1;
                listing.size = listing.size.saturating_add(size);
                listing.encrypted |= entry.encrypted;
            }
            listing.items.push(Item {
                path: text,
                size,
                is_dir,
                encrypted: entry.encrypted,
            });
        }
        Ok(listing)
    })
}

fn rar_extract(
    path: &Path,
    dest: &Path,
    cancel: &AtomicBool,
    on_progress: &dyn Fn(ExtractProgress),
) -> Result<ExtractSummary, ExtraError> {
    fs::create_dir_all(dest)
        .map_err(|err| ExtraError::other(format!("无法创建解压目录：{err}")))?;
    with_rar(path, |archive| {
        let entries = archive.entries();
        if entries
            .iter()
            .any(|e| matches!(e.kind, EntryKind::File) && e.encrypted)
        {
            return Err(ExtraError::new(
                "加密的 RAR 暂不支持解压（内置解码器未含 RAR 加密）",
                "unsupported",
            ));
        }
        let mut summary = ExtractSummary::default();
        let mut targets: Vec<Option<PathBuf>> = Vec::with_capacity(entries.len());
        let mut total: u64 = 0;
        for entry in entries {
            match entry.kind {
                EntryKind::Directory => {
                    if let Some((rel, _)) = rar_rel_path(&entry.name) {
                        let target = dest.join(&rel);
                        if let Err(err) = fs::create_dir_all(&target) {
                            return Err(ExtraError::other(format!("无法写入：{err}")));
                        }
                        summary.dirs += 1;
                        targets.push(None);
                    } else {
                        summary.skipped_unsafe += 1;
                        targets.push(None);
                    }
                }
                EntryKind::File => {
                    let size = if entry.size_unknown {
                        0
                    } else {
                        entry.unpacked_size
                    };
                    total = total.saturating_add(size);
                    if let Some((rel, _)) = rar_rel_path(&entry.name) {
                        targets.push(Some(dest.join(rel)));
                    } else {
                        targets.push(None);
                    }
                }
                EntryKind::Service => {
                    targets.push(None);
                }
                _ => {
                    summary.skipped_unsafe += 1;
                    targets.push(None);
                }
            }
        }
        let mut done: u64 = 0;
        let mut write_error: Option<ExtraError> = None;
        let mut cancelled = false;
        let stream_result = archive.extract_all_stream(|idx, data| {
            if cancel.load(Ordering::Relaxed) {
                cancelled = true;
                return false;
            }
            let Some(entry) = entries.get(idx) else {
                return true;
            };
            if !matches!(entry.kind, EntryKind::File) {
                return true;
            }
            let Some(target) = targets.get(idx).and_then(|t| t.as_ref()) else {
                summary.skipped_unsafe += 1;
                return true;
            };
            if target.symlink_metadata().is_ok() {
                summary.skipped_existing += 1;
                done = done.saturating_add(data.len() as u64);
                on_progress(ExtractProgress {
                    done: done.min(total),
                    total,
                    files: summary.files,
                });
                return true;
            }
            if let Some(parent) = target.parent()
                && let Err(err) = fs::create_dir_all(parent)
            {
                write_error = Some(ExtraError::other(format!("无法写入：{err}")));
                return false;
            }
            match OpenOptions::new().write(true).create_new(true).open(target) {
                Ok(mut out) => {
                    if let Err(err) = out.write_all(&data) {
                        drop(out);
                        let _ = fs::remove_file(target);
                        write_error = Some(ExtraError::other(format!("写入失败：{err}")));
                        return false;
                    }
                    summary.files += 1;
                }
                Err(err) if err.kind() == io::ErrorKind::AlreadyExists => {
                    summary.skipped_existing += 1;
                }
                Err(err) => {
                    write_error = Some(ExtraError::other(format!("无法写入：{err}")));
                    return false;
                }
            }
            done = done.saturating_add(data.len() as u64);
            on_progress(ExtractProgress {
                done: done.min(total),
                total,
                files: summary.files,
            });
            true
        });
        if let Some(err) = write_error {
            return Err(err);
        }
        stream_result.map_err(map_rar_error)?;
        if cancelled || cancel.load(Ordering::Relaxed) {
            summary.cancelled = true;
        }
        Ok(summary)
    })
}

fn rar_extract_one(path: &Path, entry_path: &str, dest_dir: &Path) -> Result<PathBuf, ExtraError> {
    with_rar(path, |archive| {
        let wanted = entry_path.trim_matches('/');
        let mut found: Option<usize> = None;
        for (idx, entry) in archive.entries().iter().enumerate() {
            if !matches!(entry.kind, EntryKind::File | EntryKind::Directory) {
                continue;
            }
            let Some((_, text)) = rar_rel_path(&entry.name) else {
                continue;
            };
            if text == wanted {
                if matches!(entry.kind, EntryKind::Directory) {
                    return Err(ExtraError::other("这是一个文件夹"));
                }
                found = Some(idx);
                break;
            }
        }
        let Some(idx) = found else {
            return Err(ExtraError::other(
                "压缩包里找不到这个文件（可能列表未读全）",
            ));
        };
        let entry = archive
            .entries()
            .get(idx)
            .ok_or_else(|| ExtraError::other("压缩包里找不到这个文件"))?;
        if entry.encrypted {
            return Err(ExtraError::new(
                "加密的 RAR 暂不支持取出文件",
                "unsupported",
            ));
        }
        let data = archive.extract_index_taking(idx).map_err(map_rar_error)?;
        fs::create_dir_all(dest_dir)
            .map_err(|err| ExtraError::other(format!("无法创建缓存目录：{err}")))?;
        let name = entry_path
            .trim_matches('/')
            .rsplit('/')
            .next()
            .unwrap_or("file")
            .to_owned();
        let target = dest_dir.join(name);
        fs::write(&target, &data)
            .map_err(|err| ExtraError::other(format!("无法写入缓存文件：{err}")))?;
        Ok(target)
    })
}

// ───────────────────────── 统一入口 ─────────────────────────

pub fn list(kind: ArchiveKind, path: &Path, max: usize) -> Result<Listing, ExtraError> {
    match kind {
        ArchiveKind::Rar => rar_list(path, max),
        _ => tar_list(kind, path, max),
    }
}

pub fn extract(
    kind: ArchiveKind,
    path: &Path,
    dest: &Path,
    cancel: &AtomicBool,
    on_progress: &dyn Fn(ExtractProgress),
) -> Result<ExtractSummary, ExtraError> {
    match kind {
        ArchiveKind::Rar => rar_extract(path, dest, cancel, on_progress),
        _ => tar_extract(kind, path, dest, cancel, on_progress),
    }
}

pub fn extract_one(
    kind: ArchiveKind,
    path: &Path,
    entry_path: &str,
    dest_dir: &Path,
) -> Result<PathBuf, ExtraError> {
    match kind {
        ArchiveKind::Rar => rar_extract_one(path, entry_path, dest_dir),
        _ => tar_extract_one(kind, path, entry_path, dest_dir),
    }
}
