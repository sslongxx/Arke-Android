//! 网络位置（SFTP / WebDAV / FTP）：复用上游 `arke-remote`。
//!
//! - SFTP：`russh`（纯 Rust，ring 后端）+ 主机指纹校验（`known_hosts` 存在应用私有目录）；
//! - WebDAV：`arke-remote::dav` + 这里的 `ureq` 传输（rustls + Mozilla 根证书，纯 Rust）；
//! - FTP：明文协议，连接前需要用户确认允许明文传输。
//!
//! 连接与密码只保存在进程内存里（`Remotes` 的会话表），持久化由 Kotlin 侧负责（密码用
//! Android Keystore 加密）。所有错误统一映射为中文提示与稳定 `code`，供界面决定弹密码框、
//! 确认主机指纹、确认明文连接还是直接报错。

use std::io::{self, Read, Write};
use std::path::{Path, PathBuf};
use std::sync::{Arc, OnceLock};
use std::time::Duration;

use arke_core::remote::RemoteUrl;
use arke_core::{Entry, EntryKind};
use arke_remote::creds::NoSecrets;
use arke_remote::dav::{Body, Progress, Request, Transport};
use arke_remote::mtp::NoDevices;
use arke_remote::redirect::Hop;
use arke_remote::{HostKey, NoProgress, RemoteError, RemoteResult, Remotes, RemotesConfig};
use serde_json::{Value, json};

const CHUNK: usize = 256 * 1024;
const MAX_REDIRECTS: usize = 5;

// ───────────────────────── HTTP 传输（WebDAV，ureq + rustls） ─────────────────────────

fn same_server_redirect(from: &str, location: &str) -> Option<String> {
    use ureq::http::Uri;
    let origin: Uri = from.parse().ok()?;
    let scheme = origin.scheme_str()?;
    let authority = origin.authority()?;
    let location = location.trim();
    let target = if location.starts_with("https://") || location.starts_with("http://") {
        location.to_owned()
    } else if let Some(rest) = location.strip_prefix("//") {
        format!("{scheme}://{rest}")
    } else if location.starts_with('/') {
        format!("{scheme}://{authority}{location}")
    } else {
        return None;
    };
    let next: Uri = target.parse().ok()?;
    let port = |uri: &Uri| {
        uri.port_u16().or_else(|| match uri.scheme_str() {
            Some("https") => Some(443),
            Some("http") => Some(80),
            _ => None,
        })
    };
    let same = next.scheme_str() == Some(scheme)
        && next
            .host()
            .zip(origin.host())
            .is_some_and(|(a, b)| a.eq_ignore_ascii_case(b))
        && port(&next).is_some()
        && port(&next) == port(&origin);
    same.then_some(target)
}

fn host_of(url: &str) -> &str {
    let rest = url.split("://").nth(1).unwrap_or(url);
    let auth = rest.split('/').next().unwrap_or(rest);
    let host_port = auth.rsplit('@').next().unwrap_or(auth);
    if let Some(v6) = host_port.strip_prefix('[') {
        v6.split(']').next().unwrap_or(host_port)
    } else {
        host_port.split(':').next().unwrap_or(host_port)
    }
}

fn error_text(error: &ureq::Error) -> String {
    match error {
        ureq::Error::Timeout(_) => "服务器没有及时响应".to_owned(),
        ureq::Error::HostNotFound => "找不到服务器".to_owned(),
        ureq::Error::Io(io) => io_text(io),
        other => other.to_string(),
    }
}

fn io_text(error: &io::Error) -> String {
    match error
        .get_ref()
        .and_then(|inner| inner.downcast_ref::<ureq::Error>())
    {
        Some(inner) => error_text(inner),
        None => error.to_string(),
    }
}

fn is_certificate_text(text: &str) -> bool {
    let text = text.to_ascii_lowercase();
    text.contains("peer certificate") || text.contains("invalid certificate") || text.contains("certificate")
}

fn describe(error: &ureq::Error, host: &str) -> RemoteError {
    match error {
        ureq::Error::HostNotFound => RemoteError::NoSuchHost(host.to_owned()),
        ureq::Error::ConnectionFailed => RemoteError::Unreachable(host.to_owned()),
        ureq::Error::Timeout(_) => RemoteError::Timeout,
        ureq::Error::Io(io) => describe_io(io, host),
        other if is_certificate_text(&other.to_string()) => RemoteError::Certificate,
        other => RemoteError::Server(error_text(other)),
    }
}

fn describe_io(error: &io::Error, host: &str) -> RemoteError {
    use io::ErrorKind::{
        BrokenPipe, ConnectionAborted, ConnectionRefused, ConnectionReset, HostUnreachable,
        NetworkUnreachable, TimedOut, UnexpectedEof,
    };
    if let Some(inner) = error
        .get_ref()
        .and_then(|inner| inner.downcast_ref::<ureq::Error>())
    {
        return describe(inner, host);
    }
    match error.kind() {
        ConnectionRefused | ConnectionReset | ConnectionAborted | BrokenPipe | UnexpectedEof => {
            RemoteError::Unreachable(host.to_owned())
        }
        TimedOut => RemoteError::Timeout,
        HostUnreachable | NetworkUnreachable => RemoteError::Unreachable(host.to_owned()),
        _ => RemoteError::Local(io::Error::new(error.kind(), error.to_string())),
    }
}

/// HTTP 传输：WebDAV 用，一个客户端（与其连接池）用整个进程生命周期。
struct UreqTransport {
    agent: ureq::Agent,
}

impl UreqTransport {
    fn new() -> RemoteResult<Self> {
        let tls = ureq::tls::TlsConfig::builder()
            .root_certs(ureq::tls::RootCerts::WebPki)
            .build();
        let config = ureq::Agent::config_builder()
            .tls_config(tls)
            .user_agent("Arke-Android")
            .http_status_as_error(false)
            .allow_non_standard_methods(true)
            .https_only(false)
            .max_redirects(0)
            .redirect_auth_headers(ureq::config::RedirectAuthHeaders::Never)
            .timeout_resolve(Some(Duration::from_secs(10)))
            .timeout_connect(Some(Duration::from_secs(10)))
            .timeout_send_request(Some(Duration::from_secs(30)))
            .timeout_recv_response(Some(Duration::from_secs(30)))
            .timeout_per_read(Some(Duration::from_secs(30)))
            .timeout_per_write(Some(Duration::from_secs(30)))
            .build();
        Ok(Self {
            agent: ureq::Agent::new_with_config(config),
        })
    }

    fn run(
        &self,
        builder: ureq::http::request::Builder,
        body: ureq::SendBody<'_>,
    ) -> Result<ureq::http::Response<ureq::Body>, ureq::Error> {
        let request = builder.body(body)?;
        self.agent.run(request)
    }

    fn once(
        &self,
        method: &'static str,
        url: &str,
        headers: &[(&'static str, String)],
        body: &mut Body<'_>,
        out: &mut dyn Write,
        progress: Progress<'_>,
    ) -> RemoteResult<(u16, Option<String>)> {
        let host = host_of(url).to_owned();
        let mut builder = ureq::http::Request::builder().method(method).uri(url);
        for (name, value) in headers {
            builder = builder.header(*name, value.as_str());
        }
        let (sent, stopped) = match body {
            Body::Empty => (self.run(builder, ureq::SendBody::none()), None),
            Body::Bytes(bytes) => {
                let mut rest: &[u8] = bytes;
                builder = builder.header("Content-Length", bytes.len());
                (self.run(builder, ureq::SendBody::from_reader(&mut rest)), None)
            }
            Body::Stream { reader, len } => {
                builder = builder.header("Content-Length", *len);
                let mut upload = Upload {
                    reader: &mut **reader,
                    left: *len,
                    sent: 0,
                    progress: &mut *progress,
                    stopped: None,
                };
                let sent = self.run(builder, ureq::SendBody::from_reader(&mut upload));
                (sent, upload.stopped.take())
            }
        };
        let mut response = match sent {
            Ok(response) => response,
            Err(err) => return Err(stopped.unwrap_or_else(|| describe(&err, &host))),
        };
        let status = response.status().as_u16();
        if (300..400).contains(&status) {
            let location = response
                .headers()
                .get("location")
                .and_then(|v| v.to_str().ok())
                .map(str::to_owned);
            return Ok((status, location));
        }
        if !(200..300).contains(&status) {
            return Ok((status, None));
        }
        let mut reader = response.body_mut().as_reader();
        let mut buf = vec![0u8; CHUNK];
        let mut done = 0u64;
        loop {
            let read = match reader.read(&mut buf) {
                Ok(0) => break,
                Ok(read) => read,
                Err(err) if err.kind() == io::ErrorKind::Interrupted => continue,
                Err(err) => return Err(describe_io(&err, &host)),
            };
            out.write_all(&buf[..read])?;
            done += read as u64;
            if !progress(done) {
                return Err(RemoteError::Cancelled);
            }
        }
        Ok((status, None))
    }
}

struct Upload<'a> {
    reader: &'a mut dyn Read,
    left: u64,
    sent: u64,
    progress: &'a mut dyn FnMut(u64) -> bool,
    stopped: Option<RemoteError>,
}

impl Read for Upload<'_> {
    fn read(&mut self, buf: &mut [u8]) -> io::Result<usize> {
        if self.left == 0 {
            return Ok(0);
        }
        let want = usize::try_from(self.left).map_or(buf.len(), |left| left.min(buf.len()));
        let read = match self.reader.read(&mut buf[..want]) {
            Ok(0) => {
                self.stopped = Some(RemoteError::Lost);
                return Err(io::ErrorKind::UnexpectedEof.into());
            }
            Ok(read) => read,
            Err(err) => {
                self.stopped = Some(RemoteError::Local(io::Error::new(
                    err.kind(),
                    err.to_string(),
                )));
                return Err(err);
            }
        };
        self.left -= read as u64;
        self.sent += read as u64;
        if (self.progress)(self.sent) {
            Ok(read)
        } else {
            self.stopped = Some(RemoteError::Cancelled);
            Err(io::Error::other("cancelled"))
        }
    }
}

impl Transport for UreqTransport {
    fn send(
        &self,
        request: Request<'_>,
        out: &mut dyn Write,
        progress: Progress<'_>,
    ) -> RemoteResult<u16> {
        let Request {
            method,
            mut url,
            mut headers,
            mut body,
            elsewhere,
        } = request;
        let mut redirects = 0;
        loop {
            let (status, location) =
                self.once(method, &url, &headers, &mut body, out, &mut *progress)?;
            let again = !matches!(body, Body::Stream { .. }) && redirects < MAX_REDIRECTS;
            let same = location
                .as_deref()
                .filter(|_| again && (300..400).contains(&status))
                .and_then(|location| same_server_redirect(&url, location));
            if let Some(next) = same {
                url = next;
                redirects += 1;
                continue;
            }
            match arke_remote::redirect::next_hop(
                status,
                location.as_deref(),
                &url,
                again,
                &elsewhere,
            ) {
                Hop::Follow {
                    url: next,
                    sign_in: false,
                } => {
                    headers.retain(|(name, _)| !name.eq_ignore_ascii_case("authorization"));
                    url = next;
                    redirects += 1;
                }
                Hop::Ask(server) => return Err(RemoteError::Elsewhere(server)),
                Hop::Follow { .. } | Hop::Stop => return Ok(status),
            }
        }
    }
}

// ───────────────────────── 连接池与错误映射 ─────────────────────────

struct Paths {
    known_hosts: PathBuf,
    cache_dir: PathBuf,
}

static PATHS: OnceLock<Paths> = OnceLock::new();
static REMOTES: OnceLock<Arc<Remotes>> = OnceLock::new();

struct Failure {
    message: String,
    code: &'static str,
    host_key: Option<HostKey>,
}

impl Failure {
    fn new(message: impl Into<String>, code: &'static str) -> Self {
        Self {
            message: message.into(),
            code,
            host_key: None,
        }
    }
}

fn ok_json() -> String {
    r#"{"ok":true}"#.to_owned()
}

fn failure_json(failure: &Failure) -> String {
    let host_key = failure.host_key.as_ref().map(|key| {
        json!({
            "host": key.host,
            "algorithm": key.algorithm,
            "fingerprint": key.fingerprint,
            "key": key.key,
        })
    });
    json!({
        "ok": false,
        "error": failure.message,
        "code": failure.code,
        "hostKey": host_key,
    })
    .to_string()
}

fn map_error(err: &RemoteError) -> Failure {
    match err {
        RemoteError::NoSuchHost(host) => Failure::new(format!("找不到服务器：{host}"), "no_host"),
        RemoteError::Unreachable(host) => {
            Failure::new(format!("无法连接到服务器：{host}"), "unreachable")
        }
        RemoteError::Timeout => Failure::new("连接超时，服务器没有及时响应", "timeout"),
        RemoteError::Lost => Failure::new("连接中断，请重试", "lost"),
        RemoteError::NeedsLogin => {
            Failure::new("需要登录：请检查用户名和密码", "needs_login")
        }
        RemoteError::LoginFailed => Failure::new("登录失败：用户名或密码不正确", "login_failed"),
        RemoteError::NoAgentKey | RemoteError::AgentRefused => Failure::new(
            "服务器拒绝了密钥认证（当前版本请使用密码登录）",
            "login_failed",
        ),
        RemoteError::HostKeyUnknown(key) => Failure {
            message: format!("首次连接到该服务器，请确认主机指纹：{}", key.fingerprint),
            code: "host_unknown",
            host_key: Some(key.clone()),
        },
        RemoteError::HostKeyChanged(key) => Failure {
            message: format!(
                "服务器的主机指纹与之前不同（{}），可能存在中间人攻击",
                key.fingerprint
            ),
            code: "host_changed",
            host_key: Some(key.clone()),
        },
        RemoteError::Insecure => Failure::new(
            "该连接不加密（FTP / 纯 HTTP），密码会以明文传输；请先确认允许明文连接",
            "insecure",
        ),
        RemoteError::Certificate => Failure::new(
            "HTTPS 证书不受信任；请确认服务器地址与证书，或改用受信任的证书",
            "certificate",
        ),
        RemoteError::Elsewhere(host) => Failure::new(
            format!("服务器把请求重定向到了其他地址：{host}"),
            "server",
        ),
        RemoteError::BadKey(reason) => Failure::new(format!("私钥无法读取或不支持：{reason}"), "other"),
        RemoteError::NotFound => Failure::new("找不到文件或文件夹", "not_found"),
        RemoteError::Denied => Failure::new("没有权限", "denied"),
        RemoteError::Exists => Failure::new("已存在同名项目", "exists"),
        RemoteError::TooLarge => Failure::new("文件太大", "too_large"),
        RemoteError::Cancelled => Failure::new("操作已取消", "cancelled"),
        RemoteError::ReadOnly => Failure::new("该位置只读，不能修改", "read_only"),
        RemoteError::Unsupported => Failure::new("服务器不支持这个操作", "unsupported"),
        RemoteError::NoSpace => Failure::new("服务器空间不足", "no_space"),
        RemoteError::Incomplete => Failure::new("传输不完整，文件已删除", "other"),
        RemoteError::LeftBehind(name) => {
            Failure::new(format!("部分文件未能清理：{name}"), "other")
        }
        RemoteError::Locked => Failure::new("设备已锁定，无法访问", "other"),
        RemoteError::DeviceGone => Failure::new("设备已断开", "other"),
        RemoteError::DeviceSilent => Failure::new("设备没有响应", "other"),
        RemoteError::Server(reason) => Failure::new(format!("服务器返回错误：{reason}"), "server"),
        RemoteError::Local(err) => Failure::new(format!("本地读写失败：{err}"), "other"),
    }
}

fn remotes() -> Result<Arc<Remotes>, Failure> {
    if let Some(existing) = REMOTES.get() {
        return Ok(Arc::clone(existing));
    }
    let Some(paths) = PATHS.get() else {
        return Err(Failure::new("网络模块尚未初始化", "other"));
    };
    if let Some(dir) = paths.known_hosts.parent() {
        std::fs::create_dir_all(dir)
            .map_err(|err| Failure::new(format!("无法创建配置目录：{err}"), "other"))?;
    }
    std::fs::create_dir_all(&paths.cache_dir)
        .map_err(|err| Failure::new(format!("无法创建缓存目录：{err}"), "other"))?;
    let transport = UreqTransport::new().map_err(|err| {
        let failure = map_error(&err);
        Failure::new(format!("无法初始化 HTTPS：{}", failure.message), "other")
    })?;
    let created = Remotes::new(RemotesConfig {
        known_hosts: Some(paths.known_hosts.clone()),
        cache_dir: paths.cache_dir.clone(),
        secrets: Arc::new(NoSecrets),
        transport: Arc::new(transport),
        portable: Arc::new(NoDevices),
    });
    match REMOTES.set(Arc::clone(&created)) {
        Ok(()) => Ok(created),
        Err(_) => Ok(Arc::clone(REMOTES.get().expect("remotes set above"))),
    }
}

fn parse_url(raw: &str) -> Result<RemoteUrl, Failure> {
    RemoteUrl::from_path(Path::new(raw.trim()))
        .ok_or_else(|| Failure::new(format!("网络位置地址格式不正确：{raw}"), "format"))
}

fn entry_json(entry: &Entry) -> Value {
    let modified = entry
        .modified
        .and_then(|time| time.duration_since(std::time::UNIX_EPOCH).ok())
        .map(|duration| duration.as_millis() as u64)
        .unwrap_or(0);
    json!({
        "name": &*entry.name,
        "dir": entry.kind == EntryKind::Dir,
        "link": matches!(entry.kind, EntryKind::Link { .. }),
        "size": entry.size,
        "modified": modified,
    })
}

// ───────────────────────── 对外入口（由 JNI 调用） ─────────────────────────

/// 初始化：保存 known_hosts 与缓存目录（不访问网络）。
#[must_use]
pub fn init(known_hosts: &str, cache_dir: &str) -> String {
    let _ = PATHS.set(Paths {
        known_hosts: PathBuf::from(known_hosts),
        cache_dir: PathBuf::from(cache_dir),
    });
    match remotes() {
        Ok(_) => ok_json(),
        Err(failure) => failure_json(&failure),
    }
}

/// 登录 / 验证连接；`allow_insecure` 为 true 时允许 FTP / 纯 HTTP 明文连接。
#[must_use]
pub fn connect(url: &str, password: Option<&str>, allow_insecure: bool) -> String {
    let remotes = match remotes() {
        Ok(remotes) => remotes,
        Err(failure) => return failure_json(&failure),
    };
    let url = match parse_url(url) {
        Ok(url) => url,
        Err(failure) => return failure_json(&failure),
    };
    if allow_insecure && url.scheme.is_unencrypted() {
        remotes.set_insecure_allowed(&url, true);
    }
    let secret = Some(password.unwrap_or_default().to_owned());
    match remotes.sign_in(&url, secret, false) {
        Ok(entry) => json!({"ok": true, "entry": entry_json(&entry)}).to_string(),
        Err(err) => failure_json(&map_error(&err)),
    }
}

/// 信任服务器的主机指纹（用户确认后调用）。
#[must_use]
pub fn trust_host_key(host: &str, algorithm: &str, fingerprint: &str, key: &str) -> String {
    let remotes = match remotes() {
        Ok(remotes) => remotes,
        Err(failure) => return failure_json(&failure),
    };
    let host_key = HostKey {
        host: host.to_owned(),
        algorithm: algorithm.to_owned(),
        fingerprint: fingerprint.to_owned(),
        key: key.to_owned(),
    };
    match remotes.trust(&host_key) {
        Ok(()) => ok_json(),
        Err(err) => failure_json(&Failure::new(format!("无法保存主机指纹：{err}"), "other")),
    }
}

/// 断开某个服务器的连接（密码修改或移除连接时调用）。
#[must_use]
pub fn disconnect(url: &str) -> String {
    let remotes = match remotes() {
        Ok(remotes) => remotes,
        Err(failure) => return failure_json(&failure),
    };
    let url = match parse_url(url) {
        Ok(url) => url,
        Err(failure) => return failure_json(&failure),
    };
    remotes.disconnect(&url);
    ok_json()
}

#[must_use]
pub fn list(url: &str) -> String {
    let remotes = match remotes() {
        Ok(remotes) => remotes,
        Err(failure) => return failure_json(&failure),
    };
    let url = match parse_url(url) {
        Ok(url) => url,
        Err(failure) => return failure_json(&failure),
    };
    match remotes.list(&url) {
        Ok(entries) => {
            let items: Vec<Value> = entries.iter().map(entry_json).collect();
            json!({"ok": true, "items": items}).to_string()
        }
        Err(err) => failure_json(&map_error(&err)),
    }
}

#[must_use]
pub fn stat(url: &str) -> String {
    let remotes = match remotes() {
        Ok(remotes) => remotes,
        Err(failure) => return failure_json(&failure),
    };
    let url = match parse_url(url) {
        Ok(url) => url,
        Err(failure) => return failure_json(&failure),
    };
    match remotes.stat(&url) {
        Ok(entry) => {
            let mut value = entry_json(&entry);
            if let Some(obj) = value.as_object_mut() {
                obj.insert("ok".to_owned(), Value::Bool(true));
            }
            value.to_string()
        }
        Err(err) => failure_json(&map_error(&err)),
    }
}

#[must_use]
pub fn mkdir(url: &str) -> String {
    let remotes = match remotes() {
        Ok(remotes) => remotes,
        Err(failure) => return failure_json(&failure),
    };
    let url = match parse_url(url) {
        Ok(url) => url,
        Err(failure) => return failure_json(&failure),
    };
    match remotes.mkdir(&url) {
        Ok(()) => ok_json(),
        Err(err) => failure_json(&map_error(&err)),
    }
}

#[must_use]
pub fn create_empty(url: &str) -> String {
    let remotes = match remotes() {
        Ok(remotes) => remotes,
        Err(failure) => return failure_json(&failure),
    };
    let url = match parse_url(url) {
        Ok(url) => url,
        Err(failure) => return failure_json(&failure),
    };
    match remotes.create_empty(&url) {
        Ok(()) => ok_json(),
        Err(err) => failure_json(&map_error(&err)),
    }
}

#[must_use]
pub fn rename(from_url: &str, to_url: &str) -> String {
    let remotes = match remotes() {
        Ok(remotes) => remotes,
        Err(failure) => return failure_json(&failure),
    };
    let from = match parse_url(from_url) {
        Ok(url) => url,
        Err(failure) => return failure_json(&failure),
    };
    let to = match parse_url(to_url) {
        Ok(url) => url,
        Err(failure) => return failure_json(&failure),
    };
    match remotes.rename(&from, &to) {
        Ok(()) => ok_json(),
        Err(err) => failure_json(&map_error(&err)),
    }
}

#[must_use]
pub fn delete(url: &str) -> String {
    let remotes = match remotes() {
        Ok(remotes) => remotes,
        Err(failure) => return failure_json(&failure),
    };
    let url = match parse_url(url) {
        Ok(url) => url,
        Err(failure) => return failure_json(&failure),
    };
    match remotes.delete(&url, &NoProgress) {
        Ok(()) => ok_json(),
        Err(err) => failure_json(&map_error(&err)),
    }
}

/// 取远程文件到本地缓存（按修改时间 / 大小复用），返回本地路径。
#[must_use]
pub fn fetch(url: &str) -> String {
    let remotes = match remotes() {
        Ok(remotes) => remotes,
        Err(failure) => return failure_json(&failure),
    };
    let url = match parse_url(url) {
        Ok(url) => url,
        Err(failure) => return failure_json(&failure),
    };
    match remotes.fetch(&url, u64::MAX) {
        Ok(path) => json!({"ok": true, "file": path.to_string_lossy()}).to_string(),
        Err(err) => failure_json(&map_error(&err)),
    }
}

/// 下载远程文件到本机路径（覆盖已有文件；失败清理临时文件）。
#[must_use]
pub fn download(url: &str, local_path: &str) -> String {
    let remotes = match remotes() {
        Ok(remotes) => remotes,
        Err(failure) => return failure_json(&failure),
    };
    let url = match parse_url(url) {
        Ok(url) => url,
        Err(failure) => return failure_json(&failure),
    };
    match remotes.download_file(&url, Path::new(local_path), &NoProgress) {
        Ok(()) => ok_json(),
        Err(err) => failure_json(&map_error(&err)),
    }
}

/// 上传本机文件到远程路径（覆盖同名文件；大文件传输中取消暂不支持）。
#[must_use]
pub fn upload(url: &str, local_path: &str) -> String {
    let remotes = match remotes() {
        Ok(remotes) => remotes,
        Err(failure) => return failure_json(&failure),
    };
    let url = match parse_url(url) {
        Ok(url) => url,
        Err(failure) => return failure_json(&failure),
    };
    let mut file = match std::fs::File::open(local_path) {
        Ok(file) => file,
        Err(err) => {
            return failure_json(&Failure::new(format!("无法读取本地文件：{err}"), "other"));
        }
    };
    let len = file.metadata().map(|meta| meta.len()).unwrap_or(0);
    match remotes.upload_file(Path::new(local_path), &url, &mut file, len, &NoProgress) {
        Ok(()) => ok_json(),
        Err(err) => failure_json(&map_error(&err)),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn maps_errors_to_stable_codes() {
        assert_eq!(map_error(&RemoteError::Timeout).code, "timeout");
        assert_eq!(map_error(&RemoteError::LoginFailed).code, "login_failed");
        assert_eq!(map_error(&RemoteError::Insecure).code, "insecure");
        assert_eq!(map_error(&RemoteError::NotFound).code, "not_found");
        let failure = map_error(&RemoteError::HostKeyUnknown(HostKey {
            host: "nas".to_owned(),
            algorithm: "ssh-ed25519".to_owned(),
            fingerprint: "SHA256:abc".to_owned(),
            key: "AAAA".to_owned(),
        }));
        assert_eq!(failure.code, "host_unknown");
        let json: Value = serde_json::from_str(&failure_json(&failure)).unwrap();
        assert_eq!(json["ok"], false);
        assert_eq!(json["hostKey"]["fingerprint"], "SHA256:abc");
    }

    #[test]
    fn parses_redirects_only_on_the_same_server() {
        assert_eq!(
            same_server_redirect("https://nas.example.com/dav/a/", "/dav/b/"),
            Some("https://nas.example.com/dav/b/".to_owned())
        );
        assert_eq!(
            same_server_redirect("https://nas.example.com/dav/", "https://evil.example.com/x"),
            None
        );
        assert_eq!(host_of("https://alice@nas.example.com:8443/a"), "nas.example.com");
    }
}
