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
    let status = wait_extract_finished();
    assert!(status["error"].is_null(), "{status}");
    assert_eq!(
        std::fs::read(dest.join("docs/readme.txt")).unwrap(),
        b"hello archive"
    );

    let one_dir = dir.join("one");
    let one = extract_one_json(
        zip.to_str().unwrap(),
        "docs/readme.txt",
        one_dir.to_str().unwrap(),
        None,
    );
    assert!(one.contains("\"ok\":true"), "{one}");
    assert_eq!(
        std::fs::read(one_dir.join("readme.txt")).unwrap(),
        b"hello archive"
    );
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
    let dir = temp_dir("tarx");
    let mut tar_bytes = Vec::new();
    {
        let mut builder = tar::Builder::new(&mut tar_bytes);
        let data = b"compressed tar hello";
        let mut header = tar::Header::new_gnu();
        header.set_size(data.len() as u64);
        header.set_mode(0o644);
        header.set_cksum();
        builder
            .append_data(&mut header, "inner/hello.txt", &data[..])
            .unwrap();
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
    let status = wait_extract_finished();
    assert!(status["error"].is_null(), "{status}");
    assert_eq!(
        std::fs::read(out.join("inner/hello.txt")).unwrap(),
        b"compressed tar hello"
    );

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
    let one = extract_one_json(
        bz_path.to_str().unwrap(),
        "inner/hello.txt",
        dir.join("one-bz").to_str().unwrap(),
        None,
    );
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
    builder
        .add_stored("docs/inside.txt", b"rar payload")
        .unwrap();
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
    let status = wait_extract_finished();
    assert!(status["error"].is_null(), "{status}");
    assert_eq!(
        std::fs::read(out.join("docs/inside.txt")).unwrap(),
        b"rar payload"
    );
    let one = extract_one_json(
        path.to_str().unwrap(),
        "docs/inside.txt",
        dir.join("one-rar").to_str().unwrap(),
        None,
    );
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
    let status = wait_extract_finished();
    assert!(
        status["error"].as_str().unwrap_or("").contains("密码"),
        "{status}"
    );

    let out_ok = dir.join("out-ok");
    let started = extract_start(
        path.to_str().unwrap(),
        out_ok.to_str().unwrap(),
        Some("pw123"),
    );
    assert!(started.contains("\"ok\":true"), "{started}");
    let status = wait_extract_finished();
    assert!(status["error"].is_null(), "{status}");
    assert_eq!(
        std::fs::read(out_ok.join("secret.txt")).unwrap(),
        b"top secret"
    );
    let _ = std::fs::remove_dir_all(&dir);
}

/// 写一个含 `count` 个小文件的 zip，用于并行解压与缓存测试。
fn many_files_zip(dir: &Path, name: &str, count: usize) -> PathBuf {
    let path = dir.join(name);
    let file = std::fs::File::create(&path).unwrap();
    let mut zip = zip::ZipWriter::new(file);
    let options = zip::write::SimpleFileOptions::default();
    for i in 0..count {
        zip.start_file(format!("d{}/f{i}.txt", i % 5), options)
            .unwrap();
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
    let one = extract_one_json(
        zip.to_str().unwrap(),
        "docs/readme.txt",
        one_dir.to_str().unwrap(),
        None,
    );
    assert!(one.contains("\"ok\":true"), "{one}");
    assert!(Arc::ptr_eq(
        &first,
        &tree_for(path, ArchiveKind::Zip, None).unwrap()
    ));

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
    let listing: Value =
        serde_json::from_str(&entries_path_json(zip.to_str().unwrap(), 100, None)).unwrap();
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
    assert!(
        cache
            .entries
            .iter()
            .any(|c| c.path == paths[paths.len() - 1])
    );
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
