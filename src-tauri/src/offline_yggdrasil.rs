//! 离线账号本地 Yggdrasil 皮肤服务（Loopback HTTP + `authlib-injector`）。
//!
//! 仅当离线账号在 `<data>/skins/offline/<uuid>.png` 设置了自定义皮肤时才启用；
//! 服务绑定 `127.0.0.1:0`，进程内复用同一个监听端口，每次启动前刷新内存快照。
//! 若 `authlib-injector` 下载失败（例如完全断网且本地无缓存），静默回退到普通离线启动，
//! 不阻塞用户进入游戏。

use std::collections::HashMap;
use std::path::Path;
use std::sync::{Arc, OnceLock};
use std::time::Duration;

use base64::{engine::general_purpose::STANDARD, Engine};
use serde_json::{json, Value};
use sha2::{Digest, Sha256};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::{Mutex, RwLock};

const MAX_REQUEST_BYTES: usize = 16 * 1024;
const REQ_TIMEOUT: Duration = Duration::from_secs(5);

#[derive(Clone)]
struct SkinRecord {
    uuid_simple: String,
    username: String,
    variant: String, // "slim" | "classic"
    texture_hash: String,
    png_bytes: Vec<u8>,
}

#[derive(Default)]
struct Store {
    by_uuid: HashMap<String, SkinRecord>,
    by_name: HashMap<String, String>,
    textures: HashMap<String, Vec<u8>>,
}

struct ServerHandle {
    port: u16,
    store: Arc<RwLock<Store>>,
}

static SERVER: OnceLock<Mutex<Option<ServerHandle>>> = OnceLock::new();

fn server_cell() -> &'static Mutex<Option<ServerHandle>> {
    SERVER.get_or_init(|| Mutex::new(None))
}

fn normalize_uuid(raw: &str) -> String {
    raw.trim().replace('-', "").to_ascii_lowercase()
}

fn is_png(bytes: &[u8]) -> bool {
    bytes.len() >= 8 && &bytes[0..8] == b"\x89PNG\r\n\x1a\n"
}

fn sha256_hex(bytes: &[u8]) -> String {
    format!("{:x}", Sha256::digest(bytes))
}

fn metadata_json() -> Value {
    json!({
        "meta": {
            "serverName": "QookiX Offline",
            "implementationName": "qookix-offline-yggdrasil",
            "implementationVersion": "1.0"
        },
        "skinDomains": ["127.0.0.1", "localhost"]
    })
}

fn build_profile_json(rec: &SkinRecord, port: u16) -> Value {
    let mut skin_obj = json!({
        "url": format!("http://127.0.0.1:{port}/textures/{}", rec.texture_hash)
    });
    if rec.variant == "slim" {
        skin_obj["metadata"] = json!({ "model": "slim" });
    }
    let textures = json!({
        "timestamp": chrono::Utc::now().timestamp_millis(),
        "profileId": rec.uuid_simple,
        "profileName": rec.username,
        "textures": {
            "SKIN": skin_obj
        }
    });
    let value_b64 = STANDARD.encode(textures.to_string().as_bytes());
    json!({
        "id": rec.uuid_simple,
        "name": rec.username,
        "properties": [
            {
                "name": "textures",
                "value": value_b64
            }
        ]
    })
}

fn read_offline_skin_record(data_dir: &Path, uuid: &str, username: &str) -> Option<SkinRecord> {
    if crate::fsutil::validate_id(uuid, "UUID").is_err() {
        return None;
    }
    let dir = data_dir.join("skins").join("offline");
    let png_path = dir.join(format!("{uuid}.png"));
    if !png_path.is_file() {
        return None;
    }
    let png_bytes = std::fs::read(&png_path).ok()?;
    if !is_png(&png_bytes) {
        return None;
    }
    let variant = std::fs::read_to_string(dir.join(format!("{uuid}.json")))
        .ok()
        .and_then(|t| serde_json::from_str::<Value>(&t).ok())
        .and_then(|v| v.get("variant").and_then(|s| s.as_str()).map(String::from))
        .filter(|v| v == "slim")
        .unwrap_or_else(|| "classic".to_string());
    let texture_hash = sha256_hex(&png_bytes);
    Some(SkinRecord {
        uuid_simple: normalize_uuid(uuid),
        username: username.to_string(),
        variant,
        texture_hash,
        png_bytes,
    })
}

async fn ensure_server() -> anyhow::Result<(u16, Arc<RwLock<Store>>)> {
    let mut guard = server_cell().lock().await;
    if let Some(handle) = guard.as_ref() {
        return Ok((handle.port, Arc::clone(&handle.store)));
    }
    let listener = TcpListener::bind("127.0.0.1:0").await?;
    let port = listener.local_addr()?.port();
    let store = Arc::new(RwLock::new(Store::default()));
    let store_bg = Arc::clone(&store);
    tokio::spawn(async move {
        loop {
            match listener.accept().await {
                Ok((stream, _)) => {
                    let s = Arc::clone(&store_bg);
                    tokio::spawn(async move {
                        let _ = tokio::time::timeout(REQ_TIMEOUT, handle_conn(stream, s, port)).await;
                    });
                }
                Err(e) => {
                    tracing::warn!("[offline-yggdrasil] accept 失败: {e}");
                    tokio::time::sleep(Duration::from_millis(200)).await;
                }
            }
        }
    });
    *guard = Some(ServerHandle {
        port,
        store: Arc::clone(&store),
    });
    Ok((port, store))
}

/// 为账号按需准备离线本地 Yggdrasil JVM 参数（非离线账号或无皮肤时返回空）。
pub(crate) async fn prepare_for_account(
    acc: &crate::models::Account,
    data_dir: &Path,
) -> Vec<String> {
    if acc.account_type != crate::models::AccountType::Offline {
        return Vec::new();
    }
    prepare_launch_args(&acc.uuid, &acc.username, data_dir)
        .await
        .map(|a| a.to_vec())
        .unwrap_or_default()
}

/// 若离线账号已设置本地皮肤，启动/更新本地 Yggdrasil 服务并返回需追加的 JVM 参数。
/// 未设置皮肤或 `authlib-injector` 暂不可用时返回 `None`（不影响正常离线启动）。
pub(crate) async fn prepare_launch_args(
    uuid: &str,
    username: &str,
    data_dir: &Path,
) -> Option<[String; 2]> {
    let rec = read_offline_skin_record(data_dir, uuid, username)?;
    let jar = match crate::yggdrasil::ensure_injector(data_dir).await {
        Ok(p) => p,
        Err(e) => {
            crate::util::log_line(&format!(
                "[offline-yggdrasil] 跳过离线皮肤注入（authlib-injector 不可用）：{e}"
            ));
            return None;
        }
    };
    let (port, store) = match ensure_server().await {
        Ok(v) => v,
        Err(e) => {
            crate::util::log_line(&format!(
                "[offline-yggdrasil] 启动本地皮肤服务失败，回退普通离线启动：{e}"
            ));
            return None;
        }
    };
    {
        let mut st = store.write().await;
        st.textures.insert(rec.texture_hash.clone(), rec.png_bytes.clone());
        st.by_name.insert(rec.username.to_ascii_lowercase(), rec.uuid_simple.clone());
        st.by_uuid.insert(rec.uuid_simple.clone(), rec);
    }
    let root = format!("http://127.0.0.1:{port}");
    let prefetched = STANDARD.encode(serde_json::to_vec(&metadata_json()).ok()?);
    crate::util::log_line(&format!(
        "[offline-yggdrasil] 已启用本地皮肤服务：{root}（玩家 {username}）"
    ));
    Some([
        format!("-javaagent:{}={root}", jar.display()),
        format!("-Dauthlibinjector.yggdrasil.prefetched={prefetched}"),
    ])
}

async fn write_response(
    stream: &mut TcpStream,
    status: &str,
    content_type: &str,
    body: &[u8],
    head_only: bool,
) -> std::io::Result<()> {
    let header = format!(
        "HTTP/1.1 {status}\r\nContent-Type: {content_type}\r\nContent-Length: {}\r\nCache-Control: no-cache\r\nConnection: close\r\n\r\n",
        body.len()
    );
    stream.write_all(header.as_bytes()).await?;
    if !head_only && !body.is_empty() {
        stream.write_all(body).await?;
    }
    stream.flush().await
}

fn query_param<'a>(query: &'a str, key: &str) -> Option<&'a str> {
    query.split('&').find_map(|pair| {
        let (k, v) = pair.split_once('=')?;
        if k == key { Some(v) } else { None }
    })
}

async fn handle_conn(mut stream: TcpStream, store: Arc<RwLock<Store>>, port: u16) -> std::io::Result<()> {
    let mut buf = vec![0u8; MAX_REQUEST_BYTES];
    let mut filled = 0usize;
    let header_end = loop {
        if filled >= buf.len() {
            return write_response(&mut stream, "413 Payload Too Large", "text/plain", b"", false).await;
        }
        let n = stream.read(&mut buf[filled..]).await?;
        if n == 0 {
            return Ok(());
        }
        filled += n;
        if let Some(pos) = buf[..filled].windows(4).position(|w| w == b"\r\n\r\n") {
            break pos + 4;
        }
    };

    let head = String::from_utf8_lossy(&buf[..header_end]).into_owned();
    let mut lines = head.lines();
    let Some(req_line) = lines.next() else { return Ok(()) };
    let mut parts = req_line.split_whitespace();
    let (Some(method), Some(target)) = (parts.next(), parts.next()) else { return Ok(()) };
    let head_only = method.eq_ignore_ascii_case("HEAD");

    let (path, query) = target.split_once('?').unwrap_or((target, ""));

    // 读取可选请求体（仅用于 POST /api/profiles/minecraft 等小 JSON）
    let mut content_len = 0usize;
    for line in lines {
        if let Some((k, v)) = line.split_once(':') {
            if k.trim().eq_ignore_ascii_case("content-length") {
                content_len = v.trim().parse::<usize>().unwrap_or(0).min(MAX_REQUEST_BYTES);
            }
        }
    }
    let mut body = Vec::new();
    if content_len > 0 {
        let already = filled.saturating_sub(header_end).min(content_len);
        body.extend_from_slice(&buf[header_end..header_end + already]);
        while body.len() < content_len {
            let need = (content_len - body.len()).min(buf.len());
            let n = stream.read(&mut buf[..need]).await?;
            if n == 0 {
                break;
            }
            body.extend_from_slice(&buf[..n]);
        }
    }

    if path == "/" || path.is_empty() {
        let json_bytes = serde_json::to_vec(&metadata_json()).unwrap_or_default();
        return write_response(&mut stream, "200 OK", "application/json; charset=utf-8", &json_bytes, head_only).await;
    }

    if let Some(raw_uuid) = path.strip_prefix("/sessionserver/session/minecraft/profile/") {
        let key = normalize_uuid(raw_uuid);
        let st = store.read().await;
        if let Some(rec) = st.by_uuid.get(&key) {
            let json_bytes = serde_json::to_vec(&build_profile_json(rec, port)).unwrap_or_default();
            return write_response(&mut stream, "200 OK", "application/json; charset=utf-8", &json_bytes, head_only).await;
        }
        return write_response(&mut stream, "204 No Content", "application/json", b"", head_only).await;
    }

    if path == "/sessionserver/session/minecraft/hasJoined" {
        if let Some(name) = query_param(query, "username") {
            let st = store.read().await;
            if let Some(uuid) = st.by_name.get(&name.to_ascii_lowercase()) {
                if let Some(rec) = st.by_uuid.get(uuid) {
                    let json_bytes = serde_json::to_vec(&build_profile_json(rec, port)).unwrap_or_default();
                    return write_response(&mut stream, "200 OK", "application/json; charset=utf-8", &json_bytes, head_only).await;
                }
            }
        }
        return write_response(&mut stream, "204 No Content", "application/json", b"", head_only).await;
    }

    if let Some(name) = path.strip_prefix("/api/users/profiles/minecraft/") {
        let st = store.read().await;
        if let Some(uuid) = st.by_name.get(&name.to_ascii_lowercase()) {
            if let Some(rec) = st.by_uuid.get(uuid) {
                let json_bytes = serde_json::to_vec(&json!({ "id": rec.uuid_simple, "name": rec.username })).unwrap_or_default();
                return write_response(&mut stream, "200 OK", "application/json; charset=utf-8", &json_bytes, head_only).await;
            }
        }
        return write_response(&mut stream, "204 No Content", "application/json", b"", head_only).await;
    }

    if path == "/api/profiles/minecraft" && method.eq_ignore_ascii_case("POST") {
        let names: Vec<String> = serde_json::from_slice(&body).unwrap_or_default();
        let st = store.read().await;
        let out: Vec<Value> = names
            .iter()
            .filter_map(|n| st.by_name.get(&n.to_ascii_lowercase()))
            .filter_map(|u| st.by_uuid.get(u))
            .map(|rec| json!({ "id": rec.uuid_simple, "name": rec.username }))
            .collect();
        let json_bytes = serde_json::to_vec(&out).unwrap_or_default();
        return write_response(&mut stream, "200 OK", "application/json; charset=utf-8", &json_bytes, head_only).await;
    }

    if let Some(hash) = path.strip_prefix("/textures/") {
        let st = store.read().await;
        if let Some(png) = st.textures.get(hash) {
            return write_response(&mut stream, "200 OK", "image/png", png, head_only).await;
        }
        return write_response(&mut stream, "404 Not Found", "text/plain", b"not found", head_only).await;
    }

    if path == "/authserver/validate" {
        return write_response(&mut stream, "204 No Content", "application/json", b"", head_only).await;
    }

    write_response(&mut stream, "404 Not Found", "application/json", br#"{"error":"NotFound"}"#, head_only).await
}

#[cfg(test)]
mod tests {
    use super::*;

    async fn http_get(port: u16, path: &str) -> (String, Vec<u8>) {
        let mut stream = TcpStream::connect(("127.0.0.1", port)).await.unwrap();
        let req = format!("GET {path} HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n");
        stream.write_all(req.as_bytes()).await.unwrap();
        let mut resp = Vec::new();
        stream.read_to_end(&mut resp).await.unwrap();
        let pos = resp.windows(4).position(|w| w == b"\r\n\r\n").unwrap();
        let header = String::from_utf8_lossy(&resp[..pos]).to_string();
        let body = resp[pos + 4..].to_vec();
        (header, body)
    }

    #[tokio::test]
    async fn serves_metadata_profile_and_texture() {
        let (port, store) = ensure_server().await.unwrap();
        let png = b"\x89PNG\r\n\x1a\ntest-skin-data".to_vec();
        let hash = sha256_hex(&png);
        {
            let mut st = store.write().await;
            st.textures.insert(hash.clone(), png.clone());
            st.by_name.insert("steve_test".into(), "0123456789abcdef0123456789abcdef".into());
            st.by_uuid.insert(
                "0123456789abcdef0123456789abcdef".into(),
                SkinRecord {
                    uuid_simple: "0123456789abcdef0123456789abcdef".into(),
                    username: "Steve_Test".into(),
                    variant: "slim".into(),
                    texture_hash: hash.clone(),
                    png_bytes: png.clone(),
                },
            );
        }

        let (hdr, body) = http_get(port, "/").await;
        assert!(hdr.starts_with("HTTP/1.1 200 OK"));
        let meta: Value = serde_json::from_slice(&body).unwrap();
        assert_eq!(meta["meta"]["serverName"], "QookiX Offline");

        let (hdr, body) = http_get(
            port,
            "/sessionserver/session/minecraft/profile/01234567-89ab-cdef-0123-456789abcdef",
        )
        .await;
        assert!(hdr.starts_with("HTTP/1.1 200 OK"));
        let prof: Value = serde_json::from_slice(&body).unwrap();
        assert_eq!(prof["name"], "Steve_Test");
        let tex_b64 = prof["properties"][0]["value"].as_str().unwrap();
        let tex: Value = serde_json::from_slice(&STANDARD.decode(tex_b64).unwrap()).unwrap();
        assert_eq!(tex["textures"]["SKIN"]["metadata"]["model"], "slim");
        assert_eq!(
            tex["textures"]["SKIN"]["url"],
            format!("http://127.0.0.1:{port}/textures/{hash}")
        );

        let (hdr, body) = http_get(port, &format!("/textures/{hash}")).await;
        assert!(hdr.starts_with("HTTP/1.1 200 OK"));
        assert_eq!(body, png);

        let (hdr, _) = http_get(port, "/textures/missing").await;
        assert!(hdr.starts_with("HTTP/1.1 404 Not Found"));
    }
}
