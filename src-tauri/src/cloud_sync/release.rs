//! 云存档快照（GitHub Release）：列表、上传、下载分卷、删除与配额清理。

use super::github;
use super::store;
use bytes::Bytes;
use futures::StreamExt;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use sha2::{Digest, Sha256};
use std::path::Path;
use tokio::io::{AsyncReadExt, AsyncWriteExt};

#[derive(Clone, Deserialize, Serialize)]
pub struct SnapshotVolume {
    pub name: String,
    pub size: u64,
    pub sha256: Option<String>,
}

pub struct RestoreVolume {
    pub asset_id: u64,
    pub name: String,
    pub size: u64,
    pub sha256: Option<String>,
}

pub fn keep_per_world(data_dir: &str) -> u32 {
    let k = store::load(data_dir).keep_per_world;
    if k == 0 {
        5
    } else {
        k.clamp(1, 50)
    }
}

pub fn set_keep_per_world(data_dir: &str, keep: u32) -> Result<u32, String> {
    let clamped = keep.clamp(1, 50);
    store::edit(data_dir, |cs| {
        cs.keep_per_world = clamped;
        Ok(())
    })?;
    Ok(clamped)
}

fn parse_meta(release: &Value) -> Option<Value> {
    let body = release.get("body").and_then(|b| b.as_str())?;
    let meta: Value = serde_json::from_str(body.trim()).ok()?;
    if meta.get("world_id").is_some() || meta.get("instance_id").is_some() {
        Some(meta)
    } else {
        None
    }
}

fn is_world_snapshot(meta: &Value) -> bool {
    meta.get("world_id").and_then(Value::as_str).is_some()
        && meta.get("type").and_then(Value::as_str) != Some("timemachine")
        && meta.get("shots").is_none()
}

fn parse_assets(release: &Value) -> Vec<(u64, u64, String)> {
    let Some(arr) = release.get("assets").and_then(Value::as_array) else {
        return Vec::new();
    };
    let mut out: Vec<(u64, u64, String)> = arr
        .iter()
        .filter_map(|a| {
            let id = a.get("id")?.as_u64()?;
            let size = a.get("size")?.as_u64()?;
            let name = a.get("name")?.as_str()?.to_string();
            Some((id, size, name))
        })
        .collect();
    out.sort_by(|a, b| a.2.cmp(&b.2));
    out
}

async fn list_assets(
    token: &str,
    account: &str,
    repo_name: &str,
    release_id: u64,
) -> Result<Vec<(u64, u64, String)>, String> {
    let url = format!(
        "{}/repos/{account}/{repo_name}/releases/{release_id}/assets",
        github::API
    );
    let Some(arr) = github::get_collection(&url, token).await? else {
        return Ok(Vec::new());
    };
    let mut out: Vec<(u64, u64, String)> = arr
        .iter()
        .filter_map(|a| {
            Some((
                a.get("id")?.as_u64()?,
                a.get("size")?.as_u64()?,
                a.get("name")?.as_str()?.to_string(),
            ))
        })
        .collect();
    out.sort_by(|a, b| a.2.cmp(&b.2));
    Ok(out)
}

fn world_volumes(meta: &Value, assets: &[(u64, u64, String)]) -> Result<Vec<RestoreVolume>, String> {
    if !is_world_snapshot(meta) {
        return Err("该快照不是世界存档".into());
    }
    let declared = meta.get("part_count").and_then(Value::as_u64).unwrap_or(1);
    if assets.is_empty() || declared != assets.len() as u64 {
        return Err("云快照分卷数量不完整".into());
    }
    let list: Vec<SnapshotVolume> = if let Some(parts) = meta.get("volumes") {
        let volumes: Vec<SnapshotVolume> = serde_json::from_value(parts.clone())
            .map_err(|e| format!("无效的云快照分卷清单: {e}"))?;
        if volumes.len() != assets.len() {
            return Err("云快照分卷清单不完整".into());
        }
        volumes
    } else {
        (1..=declared)
            .map(|index| {
                let name = if declared == 1 {
                    "save.zip".to_string()
                } else {
                    format!("save-part{index}.zip")
                };
                SnapshotVolume {
                    name,
                    size: 0,
                    sha256: if index == 1 {
                        meta.get("sha256").and_then(Value::as_str).map(str::to_owned)
                    } else {
                        None
                    },
                }
            })
            .collect()
    };

    let mut remaining = assets.to_vec();
    let mut result = Vec::with_capacity(list.len());
    let mut total = 0u64;
    for volume in list {
        let at = remaining
            .iter()
            .position(|(_, _, name)| *name == volume.name)
            .ok_or_else(|| format!("云快照缺少分卷 {}", volume.name))?;
        let (asset_id, size, name) = remaining.swap_remove(at);
        if asset_id == 0 || size == 0 || size > super::saves::MAX_ASSET_BYTES {
            return Err(format!("云快照分卷 {} 无效", volume.name));
        }
        total = total.checked_add(size).ok_or("云快照总大小超出限制")?;
        result.push(RestoreVolume {
            asset_id,
            name,
            size,
            sha256: volume.sha256,
        });
    }
    if !remaining.is_empty() || meta.get("size_bytes").and_then(Value::as_u64) != Some(total) {
        return Err("云快照附件总大小与清单不符".into());
    }
    Ok(result)
}

pub async fn list(token: &str, repo_name: &str, account: &str) -> Result<Vec<Value>, String> {
    let url = format!("{}/repos/{account}/{repo_name}/releases", github::API);
    let Some(releases) = github::get_collection(&url, token).await? else {
        return Ok(Vec::new());
    };
    let mut out = Vec::new();
    for rel in releases {
        if rel.get("draft").and_then(Value::as_bool).unwrap_or(false) {
            continue;
        }
        let Some(meta) = parse_meta(&rel) else {
            continue;
        };
        if !is_world_snapshot(&meta) {
            continue;
        }
        let release_id = rel.get("id").and_then(|x| x.as_u64()).unwrap_or(0);
        let tag = rel.get("tag_name").and_then(|x| x.as_str()).unwrap_or("");
        let created = rel
            .get("created_at")
            .and_then(|x| x.as_str())
            .unwrap_or("")
            .to_string();
        let mut assets = parse_assets(&rel);
        let declared = meta.get("part_count").and_then(Value::as_u64).unwrap_or(1);
        if declared > assets.len() as u64 {
            assets = list_assets(token, account, repo_name, release_id).await?;
        }
        if world_volumes(&meta, &assets).is_err() {
            continue;
        }
        let asset_ids: Vec<u64> = assets.iter().map(|a| a.0).collect();
        let asset_size: u64 = assets.iter().map(|a| a.1).sum();
        out.push(json!({
            "releaseId": release_id,
            "tag": tag,
            "createdAt": created,
            "createdAtUnix": meta.get("created_at").cloned().unwrap_or(Value::Null),
            "assetId": asset_ids.first().copied().unwrap_or(0),
            "assetIds": asset_ids,
            "assetNames": assets.iter().map(|a| a.2.clone()).collect::<Vec<_>>(),
            "assetSize": asset_size,
            "partCount": declared,
            "worldId": meta.get("world_id").cloned().unwrap_or(Value::Null),
            "worldName": meta.get("world_name").cloned().unwrap_or(Value::Null),
            "instanceId": meta.get("instance_id").cloned().unwrap_or(Value::Null),
            "instanceName": meta.get("instance_name").cloned().unwrap_or(Value::Null),
            "gameVersion": meta.get("game_version").cloned().unwrap_or(Value::Null),
            "sha256": meta.get("sha256").cloned().unwrap_or(Value::Null),
        }));
    }
    Ok(out)
}

pub async fn create_and_upload(
    token: &str,
    account: &str,
    repo_name: &str,
    world_id: &str,
    meta: &Value,
    parts: &[super::saves::PackedPart],
    progress: impl Fn(u64, u64) + Send + Sync + 'static,
) -> Result<u64, String> {
    if parts.is_empty() {
        return Err("没有可上传的快照附件".into());
    }
    let stamp = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0);
    let tag = format!("world-{world_id}-{stamp}-{}", uuid::Uuid::new_v4().simple());

    let paths = parts
        .iter()
        .map(|p| (p.path.clone(), p.asset_name.clone(), p.size))
        .collect::<Vec<_>>();
    let volumes = tokio::task::spawn_blocking(move || {
        paths
            .into_iter()
            .map(|(path, name, size)| {
                super::saves::sha256_file(&path).map(|sha256| SnapshotVolume {
                    name,
                    size,
                    sha256: Some(sha256),
                })
            })
            .collect::<Result<Vec<_>, String>>()
    })
    .await
    .map_err(|e| e.to_string())??;

    let mut meta_obj = meta.clone();
    meta_obj["part_count"] = json!(parts.len());
    meta_obj["sha256"] = json!(volumes[0].sha256);
    meta_obj["volumes"] = json!(volumes);

    let body = serde_json::to_string(&meta_obj).map_err(|e| e.to_string())?;
    let create_url = format!("{}/repos/{account}/{repo_name}/releases", github::API);
    let rel = github::send_json(
        reqwest::Method::POST,
        &create_url,
        token,
        Some(&json!({ "tag_name": tag, "name": tag, "body": body, "draft": true })),
    )
    .await
    .map_err(|e| format!("创建 Release 失败: {e}"))?;
    let release_id = rel.get("id").and_then(|x| x.as_u64()).unwrap_or(0);
    if release_id == 0 {
        return Err("创建 Release 失败：响应缺少 id".into());
    }

    let progress: std::sync::Arc<dyn Fn(u64, u64) + Send + Sync> = std::sync::Arc::new(progress);
    let upload_res: Result<(), String> = async {
        let grand_total: u64 = parts.iter().map(|p| p.size).sum();
        let mut grand_sent = 0u64;
        for part in parts {
            progress(grand_sent, grand_total);
            let upload_url = format!(
                "{}/repos/{account}/{repo_name}/releases/{release_id}/assets?name={}",
                github::UPLOADS,
                urlencoding::encode(&part.asset_name)
            );
            // 流式上传：单卷最大接近 2 GiB，整卷 tokio::fs::read 进内存会在手机上直接 OOM。
            let actual_size = tokio::fs::metadata(&part.path)
                .await
                .map_err(|e| format!("读取压缩包信息失败: {e}"))?
                .len();
            if actual_size != part.size {
                return Err(format!(
                    "压缩包 {} 大小在打包后发生变化（清单 {}，实际 {}），已中止上传",
                    part.asset_name, part.size, actual_size
                ));
            }
            let file = tokio::fs::File::open(&part.path)
                .await
                .map_err(|e| format!("打开压缩包失败: {e}"))?;
            let reader = tokio::io::BufReader::with_capacity(256 * 1024, file);
            let progress_stream = std::sync::Arc::clone(&progress);
            let stream = futures_util::stream::unfold(
                (reader, grand_sent, 0u64),
                move |(mut reader, base_sent, mut uploaded)| {
                    let progress = std::sync::Arc::clone(&progress_stream);
                    async move {
                        let mut buf = vec![0u8; 256 * 1024];
                        match reader.read(&mut buf).await {
                            Ok(0) => None,
                            Ok(n) => {
                                buf.truncate(n);
                                uploaded += n as u64;
                                progress(base_sent + uploaded, grand_total);
                                Some((
                                    Ok::<Bytes, std::io::Error>(Bytes::from(buf)),
                                    (reader, base_sent, uploaded),
                                ))
                            }
                            Err(e) => Some((Err(e), (reader, base_sent, uploaded))),
                        }
                    }
                },
            );
            let resp = github::client()
                .post(&upload_url)
                .header("User-Agent", github::UA)
                .header("Accept", "application/vnd.github+json")
                .header("Content-Type", "application/zip")
                .header(reqwest::header::CONTENT_LENGTH, part.size)
                .bearer_auth(token)
                .body(reqwest::Body::wrap_stream(stream))
                .send()
                .await
                .map_err(|e| format!("上传附件失败: {e}"))?;
            if !resp.status().is_success() {
                return Err(format!(
                    "上传附件失败 HTTP {}: {}",
                    resp.status().as_u16(),
                    github::short_body(resp).await
                ));
            }
            grand_sent += part.size;
            progress(grand_sent, grand_total);
        }

        // 发布正式 Release（解除 draft）
        let patch_url = format!("{}/repos/{account}/{repo_name}/releases/{release_id}", github::API);
        github::send_json(
            reqwest::Method::PATCH,
            &patch_url,
            token,
            Some(&json!({ "draft": false })),
        )
        .await
        .map_err(|e| format!("发布快照失败: {e}"))?;
        Ok(())
    }
    .await;

    if let Err(e) = upload_res {
        let _ = delete(token, account, repo_name, release_id, Some(&tag)).await;
        return Err(e);
    }

    Ok(release_id)
}

pub async fn restore_volumes(
    token: &str,
    account: &str,
    repo_name: &str,
    release_id: u64,
) -> Result<Vec<RestoreVolume>, String> {
    let url = format!("{}/repos/{account}/{repo_name}/releases/{release_id}", github::API);
    let release = github::get(&url, token)
        .await?
        .ok_or("快照不存在或已被删除")?;
    if release.get("draft").and_then(Value::as_bool).unwrap_or(false) {
        return Err("快照尚未上传完成".into());
    }
    let meta = parse_meta(&release).ok_or("快照缺少存档元数据")?;
    let assets = list_assets(token, account, repo_name, release_id).await?;
    world_volumes(&meta, &assets)
}

pub async fn download_asset(
    token: &str,
    account: &str,
    repo_name: &str,
    asset_id: u64,
    dest: &Path,
    expected_sha256: Option<&str>,
    mut progress: impl FnMut(u64),
) -> Result<(), String> {
    let url = format!(
        "{}/repos/{account}/{repo_name}/releases/assets/{asset_id}",
        github::API
    );
    let resp = github::client()
        .get(&url)
        .header("User-Agent", github::UA)
        .header("Accept", "application/octet-stream")
        .bearer_auth(token)
        .send()
        .await
        .map_err(|e| format!("下载快照失败: {e}"))?;
    if !resp.status().is_success() {
        return Err(format!(
            "下载快照失败 HTTP {}: {}",
            resp.status().as_u16(),
            github::short_body(resp).await
        ));
    }

    let mut file = tokio::fs::File::create(dest)
        .await
        .map_err(|e| format!("创建临时分卷失败: {e}"))?;
    let mut hasher = Sha256::new();
    let mut stream = resp.bytes_stream();
    let mut downloaded = 0u64;
    while let Some(chunk) = stream.next().await {
        let data = chunk.map_err(|e| format!("接收快照数据失败: {e}"))?;
        hasher.update(&data);
        file.write_all(&data)
            .await
            .map_err(|e| format!("写入分卷失败: {e}"))?;
        downloaded += data.len() as u64;
        progress(downloaded);
    }
    file.flush().await.map_err(|e| format!("刷新分卷失败: {e}"))?;

    if let Some(expected) = expected_sha256 {
        let actual = format!("{:x}", hasher.finalize());
        if !actual.eq_ignore_ascii_case(expected) {
            return Err("快照分卷 SHA256 校验失败，文件可能已损坏".into());
        }
    }
    Ok(())
}

pub async fn delete(
    token: &str,
    account: &str,
    repo_name: &str,
    release_id: u64,
    tag: Option<&str>,
) -> Result<(), String> {
    let del_url = format!("{}/repos/{account}/{repo_name}/releases/{release_id}", github::API);
    github::send_json(reqwest::Method::DELETE, &del_url, token, None).await?;
    if let Some(t) = tag.filter(|s| !s.is_empty()) {
        let ref_url = format!(
            "{}/repos/{account}/{repo_name}/git/refs/tags/{}",
            github::API,
            urlencoding::encode(t)
        );
        let _ = github::send_json(reqwest::Method::DELETE, &ref_url, token, None).await;
    }
    Ok(())
}

pub async fn cleanup_quota(
    token: &str,
    account: &str,
    repo_name: &str,
    world_id: &str,
    all: &[Value],
    keep: u32,
) -> Result<u32, String> {
    let mut mine: Vec<(u64, String, u64)> = all
        .iter()
        .filter(|s| s.get("worldId").and_then(Value::as_str) == Some(world_id))
        .filter_map(|s| {
            let rid = s.get("releaseId")?.as_u64()?;
            let tag = s.get("tag").and_then(Value::as_str).unwrap_or("").to_string();
            let ts = s.get("createdAtUnix").and_then(Value::as_u64).unwrap_or(0);
            Some((rid, tag, ts))
        })
        .collect();
    mine.sort_by(|a, b| b.2.cmp(&a.2).then_with(|| b.0.cmp(&a.0)));
    let mut removed = 0u32;
    for (rid, tag, _) in mine.into_iter().skip(keep as usize) {
        if delete(token, account, repo_name, rid, Some(&tag)).await.is_ok() {
            removed += 1;
        }
    }
    Ok(removed)
}
