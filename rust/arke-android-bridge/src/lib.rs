//! Android 端 JNI 桥。
//!
//! 调用上游 Rust 内核做预览渲染（`arke-formats` 的 Markdown / Office / EPUB 封面 / 图片信息，
//! `arke-core::archive` 的压缩包目录），以及目录排序、筛选与递归搜索
//! （`arke-core` 的 `SortSpec` / `Query` / `filter` / `SearchService`）。
//! 目录浏览、SAF、回收站、文件操作等平台能力都在 Android 侧，不塞进这里。

mod archive;
mod catalog;
mod editor;
mod formats;
mod index;
mod preview;
mod remote;

use std::panic::AssertUnwindSafe;

use jni::JNIEnv;
use jni::objects::{JByteArray, JIntArray, JLongArray, JObject, JObjectArray, JString};
use jni::sys::{jboolean, jbyteArray, jint, jintArray, jlong, jstring};

const BRIDGE_VERSION: &str = env!("CARGO_PKG_VERSION");
/// 与 `rust/Cargo.toml` 中固定的 Arke 提交保持一致，方便界面上展示。
const ARKE_REV: &str = "5336b7c2c0c8b4e9ecea9019e949df6c61feb747";

fn new_jstring(env: &mut JNIEnv, text: String) -> jstring {
    match env.new_string(text) {
        Ok(out) => out.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

fn new_jbyte_array(env: &mut JNIEnv, data: &[u8]) -> jbyteArray {
    match env.byte_array_from_slice(data) {
        Ok(out) => out.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

fn string_from(env: &mut JNIEnv, value: &JString) -> String {
    env.get_string(value)
        .map(|s| s.into())
        .unwrap_or_else(|_| "未命名".to_owned())
}

fn string_or_empty(env: &mut JNIEnv, value: &JString) -> String {
    env.get_string(value).map(|s| s.into()).unwrap_or_default()
}

fn optional_string(env: &mut JNIEnv, value: &JString) -> Option<String> {
    if value.as_raw().is_null() {
        return None;
    }
    env.get_string(value)
        .ok()
        .map(Into::into)
        .filter(|text: &String| !text.is_empty())
}

fn read_int_array(env: &JNIEnv, array: &JIntArray) -> Vec<jint> {
    let len = env.get_array_length(array).unwrap_or(0).max(0) as usize;
    let mut buf = vec![0; len];
    if len > 0 && env.get_int_array_region(array, 0, &mut buf).is_err() {
        return Vec::new();
    }
    buf
}

fn read_long_array(env: &JNIEnv, array: &JLongArray) -> Vec<jlong> {
    let len = env.get_array_length(array).unwrap_or(0).max(0) as usize;
    let mut buf = vec![0; len];
    if len > 0 && env.get_long_array_region(array, 0, &mut buf).is_err() {
        return Vec::new();
    }
    buf
}

fn read_string_array(env: &mut JNIEnv, array: &JObjectArray) -> Vec<String> {
    let len = env.get_array_length(array).unwrap_or(0).max(0) as usize;
    let mut out = Vec::with_capacity(len);
    for i in 0..len {
        let text = env
            .get_object_array_element(array, i as jint)
            .ok()
            .map(|obj| {
                let s: JString = obj.into();
                match env.get_string(&s) {
                    Ok(value) => value.into(),
                    Err(_) => String::new(),
                }
            })
            .unwrap_or_default();
        out.push(text);
    }
    out
}

fn new_int_array(env: &mut JNIEnv, data: &[jint]) -> jintArray {
    match env.new_int_array(data.len() as jint) {
        Ok(array) => {
            if !data.is_empty() && env.set_int_array_region(&array, 0, data).is_err() {
                return std::ptr::null_mut();
            }
            array.into_raw() as jintArray
        }
        Err(_) => std::ptr::null_mut(),
    }
}

/// `ArkeNative.nativeVersion(): String`
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeVersion<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
) -> jstring {
    let rev = ARKE_REV.get(..8).unwrap_or(ARKE_REV);
    new_jstring(
        &mut env,
        format!("Arke Android 毛坯 {BRIDGE_VERSION} · arke-formats @ {rev}"),
    )
}

/// `ArkeNative.nativePreviewMarkdown(name: String, bytes: ByteArray): String`
///
/// 文本预览入口：Markdown 走块解析，其余代码 / 纯文本保留换行并高亮；返回一整页 HTML，
/// 任何失败都返回可读的错误页，不抛 Java 异常。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativePreviewMarkdown<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    name: JString<'local>,
    bytes: JByteArray<'local>,
) -> jstring {
    let name = string_from(&mut env, &name);
    let bytes = match env.convert_byte_array(&bytes) {
        Ok(bytes) => bytes,
        Err(err) => {
            return new_jstring(
                &mut env,
                preview::error_html(&format!("读取文件字节失败：{err}")),
            );
        }
    };

    let html = std::panic::catch_unwind(AssertUnwindSafe(|| {
        preview::text_to_html(&name, &bytes)
    }))
    .unwrap_or_else(|_| preview::error_html("预览渲染时发生内部错误"));

    new_jstring(&mut env, html)
}

/// `ArkeNative.nativeHighlightTokens(name: String, text: String): IntArray`
///
/// 按扩展名选语言，把文本语法高亮结果返回成扁平的 `[start, end, kind, ...]`
/// （UTF-16 下标；kind：0 注释 / 1 字符串 / 2 数字 / 3 关键字）。不支持的语言返回空数组。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeHighlightTokens<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    name: JString<'local>,
    text: JString<'local>,
) -> jintArray {
    let name = string_from(&mut env, &name);
    let text = string_or_empty(&mut env, &text);
    let spans = std::panic::catch_unwind(AssertUnwindSafe(|| editor::highlight_spans(&name, &text)))
        .unwrap_or_default();
    new_int_array(&mut env, &spans)
}

/// `ArkeNative.nativePreviewOffice(name: String, bytes: ByteArray): String`
///
/// docx / xlsx / pptx 转成一整页 HTML；不支持或损坏的文件返回说明页。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativePreviewOffice<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    name: JString<'local>,
    bytes: JByteArray<'local>,
) -> jstring {
    let name = string_from(&mut env, &name);
    let bytes = match env.convert_byte_array(&bytes) {
        Ok(bytes) => bytes,
        Err(err) => {
            return new_jstring(
                &mut env,
                preview::error_html(&format!("读取文件字节失败：{err}")),
            );
        }
    };

    let html = std::panic::catch_unwind(AssertUnwindSafe(|| {
        formats::office_to_html(&name, &bytes)
    }))
    .unwrap_or_else(|_| preview::error_html("预览渲染时发生内部错误"));

    new_jstring(&mut env, html)
}

/// `ArkeNative.nativeArchiveList(name: String, bytes: ByteArray): String`
///
/// zip / tar / tar.gz / 7z 的目录预览（HTML）。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeArchiveList<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    name: JString<'local>,
    bytes: JByteArray<'local>,
) -> jstring {
    let name = string_from(&mut env, &name);
    let bytes = match env.convert_byte_array(&bytes) {
        Ok(bytes) => bytes,
        Err(err) => {
            return new_jstring(
                &mut env,
                preview::error_html(&format!("读取文件字节失败：{err}")),
            );
        }
    };

    let html = std::panic::catch_unwind(AssertUnwindSafe(|| {
        formats::archive_to_html(&name, &bytes)
    }))
    .unwrap_or_else(|_| preview::error_html("读取压缩包时发生内部错误"));

    new_jstring(&mut env, html)
}

/// `ArkeNative.nativePhotoInfo(head: ByteArray): String`
///
/// 从文件头读尺寸与 EXIF 摘要，每行一条「键：值」；读不到返回空串。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativePhotoInfo<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    head: JByteArray<'local>,
) -> jstring {
    let text = match env.convert_byte_array(&head) {
        Ok(bytes) => std::panic::catch_unwind(AssertUnwindSafe(|| formats::photo_info_text(&bytes)))
            .unwrap_or_default(),
        Err(_) => String::new(),
    };
    new_jstring(&mut env, text)
}

/// `ArkeNative.nativeEpubCover(bytes: ByteArray): ByteArray?`
///
/// 返回 EPUB 封面图片的原始字节；没有封面或不是 EPUB 时返回 null。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeEpubCover<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    bytes: JByteArray<'local>,
) -> jbyteArray {
    let Ok(bytes) = env.convert_byte_array(&bytes) else {
        return std::ptr::null_mut();
    };
    let cover = std::panic::catch_unwind(AssertUnwindSafe(|| formats::epub_cover(&bytes)))
        .ok()
        .flatten();
    match cover {
        Some(data) if !data.is_empty() => new_jbyte_array(&mut env, &data),
        _ => std::ptr::null_mut(),
    }
}

// ───────────────────────── 目录模型：排序 / 筛选 / 搜索 ─────────────────────────

/// `ArkeNative.nativeSortEntries(names, kinds, sizes, modified, options): IntArray?`
///
/// 按 `arke-core::sort::SortSpec` 排好的原始下标；失败返回 null。
/// `options = [主列, 主列升序, 混合, 次列或 -1, 次列升序]`，列：0 名称 1 修改时间 2 类型 3 大小。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeSortEntries<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    names: JObjectArray<'local>,
    kinds: JIntArray<'local>,
    sizes: JLongArray<'local>,
    modified: JLongArray<'local>,
    options: JIntArray<'local>,
) -> jintArray {
    let names = read_string_array(&mut env, &names);
    let kinds = read_int_array(&env, &kinds);
    let sizes = read_long_array(&env, &sizes);
    let modified = read_long_array(&env, &modified);
    let options = read_int_array(&env, &options);
    let order = std::panic::catch_unwind(AssertUnwindSafe(|| {
        catalog::sort_indices(&names, &kinds, &sizes, &modified, &options)
    }));
    match order {
        Ok(order) => new_int_array(&mut env, &order),
        Err(_) => std::ptr::null_mut(),
    }
}

/// `ArkeNative.nativeFilterEntries(names, kinds, sizes, modified, query, nowSec, tzOffsetSec, similar): IntArray?`
///
/// 返回 `[similarCount, idx0, idx1, ...]`，走 `arke-core::filter::filter_by_query`；失败返回 null。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeFilterEntries<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    names: JObjectArray<'local>,
    kinds: JIntArray<'local>,
    sizes: JLongArray<'local>,
    modified: JLongArray<'local>,
    query: JString<'local>,
    now_sec: jlong,
    tz_offset_sec: jint,
    similar: jboolean,
) -> jintArray {
    let names = read_string_array(&mut env, &names);
    let kinds = read_int_array(&env, &kinds);
    let sizes = read_long_array(&env, &sizes);
    let modified = read_long_array(&env, &modified);
    let query = string_or_empty(&mut env, &query);
    let result = std::panic::catch_unwind(AssertUnwindSafe(|| {
        catalog::filter_indices(
            &names,
            &kinds,
            &sizes,
            &modified,
            &query,
            now_sec,
            tz_offset_sec,
            similar != 0,
        )
    }));
    let Ok(hits) = result else {
        return std::ptr::null_mut();
    };
    let mut out = Vec::with_capacity(hits.indices.len() + 1);
    out.push(hits.similar);
    out.extend_from_slice(&hits.indices);
    new_int_array(&mut env, &out)
}

/// `ArkeNative.nativeSearchStart(root, showHidden, query, nowSec, tzOffsetSec): Long`
///
/// 在 `root` 下启动（或重新启动）arke-core 的递归搜索，返回 generation；失败返回 -1。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeSearchStart<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    root: JString<'local>,
    show_hidden: jboolean,
    query: JString<'local>,
    now_sec: jlong,
    tz_offset_sec: jint,
) -> jlong {
    let root = string_or_empty(&mut env, &root);
    let query = string_or_empty(&mut env, &query);
    std::panic::catch_unwind(AssertUnwindSafe(|| {
        catalog::search_start(&root, show_hidden != 0, &query, now_sec, tz_offset_sec) as jlong
    }))
    .unwrap_or(-1)
}

/// `ArkeNative.nativeSearchSetQuery(query, nowSec, tzOffsetSec): Long`
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeSearchSetQuery<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    query: JString<'local>,
    now_sec: jlong,
    tz_offset_sec: jint,
) -> jlong {
    let query = string_or_empty(&mut env, &query);
    std::panic::catch_unwind(AssertUnwindSafe(|| {
        catalog::search_set_query(&query, now_sec, tz_offset_sec) as jlong
    }))
    .unwrap_or(-1)
}

/// `ArkeNative.nativeSearchStop()`
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeSearchStop<'local>(
    _env: JNIEnv<'local>,
    _this: JObject<'local>,
) {
    let _ = std::panic::catch_unwind(AssertUnwindSafe(catalog::search_stop));
}

/// `ArkeNative.nativeSearchPoll(): String`
///
/// 当前搜索快照（JSON）；由 Kotlin 侧定时轮询，不在 JNI 回调线程里跨线程调 Java。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeSearchPoll<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
) -> jstring {
    let json = std::panic::catch_unwind(AssertUnwindSafe(catalog::search_poll_json))
        .unwrap_or_else(|_| "{\"generation\":0,\"searching\":false,\"hits\":[]}".to_owned());
    new_jstring(&mut env, json)
}

// ───────────────────────── 全盘持久索引（IndexService） ─────────────────────────

/// `ArkeNative.nativeIndexStart(cachePath, roots, maxItems): Boolean`
///
/// 启动或复用全盘索引服务；根目录或缓存路径变化时会重启。失败返回 false。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeIndexStart<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    cache_path: JString<'local>,
    roots: JObjectArray<'local>,
    max_items: jint,
) -> jboolean {
    let cache_path = string_or_empty(&mut env, &cache_path);
    let roots = read_string_array(&mut env, &roots);
    let max_items = max_items.max(0) as u32;
    let ok = std::panic::catch_unwind(AssertUnwindSafe(|| {
        index::index_start(&cache_path, &roots, max_items)
    }))
    .unwrap_or(false);
    if ok { 1 } else { 0 }
}

/// `ArkeNative.nativeIndexStatus(): String` —— 索引状态 JSON。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeIndexStatus<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
) -> jstring {
    let json = std::panic::catch_unwind(AssertUnwindSafe(index::index_status_json))
        .unwrap_or_else(|_| "{\"active\":false}".to_owned());
    new_jstring(&mut env, json)
}

/// `ArkeNative.nativeIndexQuery(query, limit, showHidden, nowSec, tzOffsetSec): String`
///
/// 在索引里查询（不读文件内容），返回命中 JSON；失败返回空结果。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeIndexQuery<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    query: JString<'local>,
    limit: jint,
    show_hidden: jboolean,
    now_sec: jlong,
    tz_offset_sec: jint,
) -> jstring {
    let query = string_or_empty(&mut env, &query);
    let limit = limit.max(1) as usize;
    let json = std::panic::catch_unwind(AssertUnwindSafe(|| {
        index::index_query_json(
            &query,
            limit,
            show_hidden != 0,
            now_sec,
            tz_offset_sec,
        )
    }))
    .unwrap_or_else(|_| "{\"hits\":[],\"truncated\":false}".to_owned());
    new_jstring(&mut env, json)
}

/// `ArkeNative.nativeIndexRebuild()` —— 请求后台重建全盘索引。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeIndexRebuild<'local>(
    _env: JNIEnv<'local>,
    _this: JObject<'local>,
) -> jboolean {
    let ok = std::panic::catch_unwind(AssertUnwindSafe(index::index_rebuild)).unwrap_or(false);
    if ok { 1 } else { 0 }
}

// ───────────────────────── 压缩包（路径 / 密码 / 解压 / 单文件 / 包内修改） ─────────────────────────

/// `ArkeNative.nativeArchiveEntriesPath(path: String, max: Int, password: String?): String`
///
/// 按真实路径列压缩包目录（不整包读入内存），返回 JSON；`code` 为 `encrypted` / `wrong_password` 等。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeArchiveEntriesPath<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    path: JString<'local>,
    max: jint,
    password: JString<'local>,
) -> jstring {
    let path = string_or_empty(&mut env, &path);
    let password = optional_string(&mut env, &password);
    let max = max.max(1) as usize;
    let json = std::panic::catch_unwind(AssertUnwindSafe(|| {
        archive::entries_path_json(&path, max, password.as_deref())
    }))
    .unwrap_or_else(|_| "{\"ok\":false,\"error\":\"读取压缩包时发生内部错误\",\"code\":\"other\"}".to_owned());
    new_jstring(&mut env, json)
}

/// `ArkeNative.nativeArchiveExtractStart(archivePath: String, destPath: String, password: String?): String`
///
/// 启动后台解压；返回 `{"ok":true}` 或错误 JSON。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeArchiveExtractStart<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    archive_path: JString<'local>,
    dest_path: JString<'local>,
    password: JString<'local>,
) -> jstring {
    let archive_path = string_or_empty(&mut env, &archive_path);
    let dest_path = string_or_empty(&mut env, &dest_path);
    let password = optional_string(&mut env, &password);
    let json = std::panic::catch_unwind(AssertUnwindSafe(|| {
        archive::extract_start(&archive_path, &dest_path, password.as_deref())
    }))
    .unwrap_or_else(|_| "{\"ok\":false,\"error\":\"启动解压时发生内部错误\"}".to_owned());
    new_jstring(&mut env, json)
}

/// `ArkeNative.nativeArchiveExtractStatus(): String` —— 解压进度 JSON。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeArchiveExtractStatus<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
) -> jstring {
    let json = std::panic::catch_unwind(AssertUnwindSafe(archive::extract_status_json))
        .unwrap_or_else(|_| "{\"started\":false}".to_owned());
    new_jstring(&mut env, json)
}

/// `ArkeNative.nativeArchiveExtractCancel()` —— 请求取消正在进行的解压。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeArchiveExtractCancel<'local>(
    _env: JNIEnv<'local>,
    _this: JObject<'local>,
) {
    archive::extract_cancel();
}

/// `ArkeNative.nativeArchiveExtractOne(archivePath, entryPath, destDir, password): String`
///
/// 把压缩包里的单个文件取到缓存目录，返回 `{"ok":true,"file":"..."}` 或错误 JSON。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeArchiveExtractOne<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    archive_path: JString<'local>,
    entry_path: JString<'local>,
    dest_dir: JString<'local>,
    password: JString<'local>,
) -> jstring {
    let archive_path = string_or_empty(&mut env, &archive_path);
    let entry_path = string_or_empty(&mut env, &entry_path);
    let dest_dir = string_or_empty(&mut env, &dest_dir);
    let password = optional_string(&mut env, &password);
    let json = std::panic::catch_unwind(AssertUnwindSafe(|| {
        archive::extract_one_json(&archive_path, &entry_path, &dest_dir, password.as_deref())
    }))
    .unwrap_or_else(|_| "{\"ok\":false,\"error\":\"提取文件时发生内部错误\"}".to_owned());
    new_jstring(&mut env, json)
}

/// `ArkeNative.nativeArchiveChange(archivePath, opsJson, password): String`
///
/// 修改 zip 内容（添加 / 删除 / 改名移动 / 新建文件夹），返回结果 JSON。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeArchiveChange<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    archive_path: JString<'local>,
    ops_json: JString<'local>,
    password: JString<'local>,
) -> jstring {
    let archive_path = string_or_empty(&mut env, &archive_path);
    let ops_json = string_or_empty(&mut env, &ops_json);
    let password = optional_string(&mut env, &password);
    let json = std::panic::catch_unwind(AssertUnwindSafe(|| {
        archive::change_json(&archive_path, &ops_json, password.as_deref())
    }))
    .unwrap_or_else(|_| "{\"ok\":false,\"error\":\"修改压缩包时发生内部错误\",\"code\":\"other\"}".to_owned());
    new_jstring(&mut env, json)
}

// ───────────────────────── 网络位置（SFTP / WebDAV / FTP） ─────────────────────────

/// `ArkeNative.nativeRemoteInit(knownHostsPath, cacheDir): String`
///
/// 设置 known_hosts 文件与下载缓存目录（不访问网络）。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeRemoteInit<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    known_hosts_path: JString<'local>,
    cache_dir: JString<'local>,
) -> jstring {
    let known_hosts_path = string_or_empty(&mut env, &known_hosts_path);
    let cache_dir = string_or_empty(&mut env, &cache_dir);
    let json = std::panic::catch_unwind(AssertUnwindSafe(|| {
        remote::init(&known_hosts_path, &cache_dir)
    }))
    .unwrap_or_else(|_| "{\"ok\":false,\"error\":\"初始化网络模块时发生内部错误\",\"code\":\"other\"}".to_owned());
    new_jstring(&mut env, json)
}

/// `ArkeNative.nativeRemoteConnect(url, password, allowInsecure): String`
///
/// 登录 / 验证网络位置；错误 JSON 里带 `code`，主机指纹问题还带 `hostKey`。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeRemoteConnect<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    url: JString<'local>,
    password: JString<'local>,
    allow_insecure: jboolean,
) -> jstring {
    let url = string_or_empty(&mut env, &url);
    let password = optional_string(&mut env, &password);
    let allow_insecure = allow_insecure != 0;
    let json = std::panic::catch_unwind(AssertUnwindSafe(|| {
        remote::connect(&url, password.as_deref(), allow_insecure)
    }))
    .unwrap_or_else(|_| "{\"ok\":false,\"error\":\"连接网络位置时发生内部错误\",\"code\":\"other\"}".to_owned());
    new_jstring(&mut env, json)
}

/// `ArkeNative.nativeRemoteTrustHostKey(host, algorithm, fingerprint, key): String`
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeRemoteTrustHostKey<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    host: JString<'local>,
    algorithm: JString<'local>,
    fingerprint: JString<'local>,
    key: JString<'local>,
) -> jstring {
    let host = string_or_empty(&mut env, &host);
    let algorithm = string_or_empty(&mut env, &algorithm);
    let fingerprint = string_or_empty(&mut env, &fingerprint);
    let key = string_or_empty(&mut env, &key);
    let json = std::panic::catch_unwind(AssertUnwindSafe(|| {
        remote::trust_host_key(&host, &algorithm, &fingerprint, &key)
    }))
    .unwrap_or_else(|_| "{\"ok\":false,\"error\":\"保存主机指纹时发生内部错误\",\"code\":\"other\"}".to_owned());
    new_jstring(&mut env, json)
}

/// `ArkeNative.nativeRemoteDisconnect(url): String`
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeRemoteDisconnect<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    url: JString<'local>,
) -> jstring {
    let url = string_or_empty(&mut env, &url);
    let json = std::panic::catch_unwind(AssertUnwindSafe(|| remote::disconnect(&url)))
        .unwrap_or_else(|_| "{\"ok\":false,\"error\":\"断开连接时发生内部错误\",\"code\":\"other\"}".to_owned());
    new_jstring(&mut env, json)
}

/// `ArkeNative.nativeRemoteList(url): String`
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeRemoteList<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    url: JString<'local>,
) -> jstring {
    let url = string_or_empty(&mut env, &url);
    let json = std::panic::catch_unwind(AssertUnwindSafe(|| remote::list(&url)))
        .unwrap_or_else(|_| "{\"ok\":false,\"error\":\"读取目录时发生内部错误\",\"code\":\"other\"}".to_owned());
    new_jstring(&mut env, json)
}

/// `ArkeNative.nativeRemoteStat(url): String`
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeRemoteStat<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    url: JString<'local>,
) -> jstring {
    let url = string_or_empty(&mut env, &url);
    let json = std::panic::catch_unwind(AssertUnwindSafe(|| remote::stat(&url)))
        .unwrap_or_else(|_| "{\"ok\":false,\"error\":\"读取属性时发生内部错误\",\"code\":\"other\"}".to_owned());
    new_jstring(&mut env, json)
}

/// `ArkeNative.nativeRemoteMkdir(url): String`
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeRemoteMkdir<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    url: JString<'local>,
) -> jstring {
    let url = string_or_empty(&mut env, &url);
    let json = std::panic::catch_unwind(AssertUnwindSafe(|| remote::mkdir(&url)))
        .unwrap_or_else(|_| "{\"ok\":false,\"error\":\"新建文件夹时发生内部错误\",\"code\":\"other\"}".to_owned());
    new_jstring(&mut env, json)
}

/// `ArkeNative.nativeRemoteCreateEmpty(url): String`
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeRemoteCreateEmpty<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    url: JString<'local>,
) -> jstring {
    let url = string_or_empty(&mut env, &url);
    let json = std::panic::catch_unwind(AssertUnwindSafe(|| remote::create_empty(&url)))
        .unwrap_or_else(|_| "{\"ok\":false,\"error\":\"新建文件时发生内部错误\",\"code\":\"other\"}".to_owned());
    new_jstring(&mut env, json)
}

/// `ArkeNative.nativeRemoteRename(fromUrl, toUrl): String`
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeRemoteRename<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    from_url: JString<'local>,
    to_url: JString<'local>,
) -> jstring {
    let from_url = string_or_empty(&mut env, &from_url);
    let to_url = string_or_empty(&mut env, &to_url);
    let json = std::panic::catch_unwind(AssertUnwindSafe(|| remote::rename(&from_url, &to_url)))
        .unwrap_or_else(|_| "{\"ok\":false,\"error\":\"重命名时发生内部错误\",\"code\":\"other\"}".to_owned());
    new_jstring(&mut env, json)
}

/// `ArkeNative.nativeRemoteDelete(url): String`
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeRemoteDelete<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    url: JString<'local>,
) -> jstring {
    let url = string_or_empty(&mut env, &url);
    let json = std::panic::catch_unwind(AssertUnwindSafe(|| remote::delete(&url)))
        .unwrap_or_else(|_| "{\"ok\":false,\"error\":\"删除时发生内部错误\",\"code\":\"other\"}".to_owned());
    new_jstring(&mut env, json)
}

/// `ArkeNative.nativeRemoteFetch(url): String`
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeRemoteFetch<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    url: JString<'local>,
) -> jstring {
    let url = string_or_empty(&mut env, &url);
    let json = std::panic::catch_unwind(AssertUnwindSafe(|| remote::fetch(&url)))
        .unwrap_or_else(|_| "{\"ok\":false,\"error\":\"下载文件时发生内部错误\",\"code\":\"other\"}".to_owned());
    new_jstring(&mut env, json)
}

/// `ArkeNative.nativeRemoteDownload(url, localPath): String`
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeRemoteDownload<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    url: JString<'local>,
    local_path: JString<'local>,
) -> jstring {
    let url = string_or_empty(&mut env, &url);
    let local_path = string_or_empty(&mut env, &local_path);
    let json = std::panic::catch_unwind(AssertUnwindSafe(|| remote::download(&url, &local_path)))
        .unwrap_or_else(|_| "{\"ok\":false,\"error\":\"下载文件时发生内部错误\",\"code\":\"other\"}".to_owned());
    new_jstring(&mut env, json)
}

/// `ArkeNative.nativeRemoteUpload(url, localPath): String`
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeRemoteUpload<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    url: JString<'local>,
    local_path: JString<'local>,
) -> jstring {
    let url = string_or_empty(&mut env, &url);
    let local_path = string_or_empty(&mut env, &local_path);
    let json = std::panic::catch_unwind(AssertUnwindSafe(|| remote::upload(&url, &local_path)))
        .unwrap_or_else(|_| "{\"ok\":false,\"error\":\"上传文件时发生内部错误\",\"code\":\"other\"}".to_owned());
    new_jstring(&mut env, json)
}

// ───────────────────────── 相机 RAW 嵌入预览 ─────────────────────────

/// `ArkeNative.nativeRawPreview(path: String): ByteArray?`
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeRawPreview<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    path: JString<'local>,
) -> jbyteArray {
    let path = string_or_empty(&mut env, &path);
    let preview = std::panic::catch_unwind(AssertUnwindSafe(|| formats::raw_preview(&path)))
        .ok()
        .flatten();
    match preview {
        Some(data) if !data.is_empty() => new_jbyte_array(&mut env, &data),
        _ => std::ptr::null_mut(),
    }
}

/// `ArkeNative.nativeRawInfo(path: String): String` —— RAW 方向与拍摄信息 JSON。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_arke_android_nativebridge_ArkeNative_nativeRawInfo<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    path: JString<'local>,
) -> jstring {
    let path = string_or_empty(&mut env, &path);
    let json = std::panic::catch_unwind(AssertUnwindSafe(|| formats::raw_meta_json(&path)))
        .unwrap_or_else(|_| "{\"ok\":false,\"error\":\"读取 RAW 信息时发生内部错误\"}".to_owned());
    new_jstring(&mut env, json)
}
