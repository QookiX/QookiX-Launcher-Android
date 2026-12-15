//! GitHub 私有仓库云存档同步（与桌面端 `Qookix-Saves` 协议互通）。

pub mod auth;
pub mod github;
pub mod release;
pub mod repo;
pub mod saves;
pub mod store;

use serde_json::{json, Value};

fn emit_progress(payload: Value) {
    crate::progress::push("cloud_sync://progress", payload);
}

async fn ctx() -> Result<(String, String, store::CloudState), String> {
    let data_dir = crate::settings::get_data_dir()
        .await
        .map_err(|e| e.to_string())?;
    let (token, cs) = auth::ensure_context(&data_dir).await?;
    if cs.repo_name.is_empty() {
        return Err("尚未初始化云存档仓库，请先完成 GitHub 授权".into());
    }
    Ok((data_dir, token, cs))
}

pub async fn status() -> Result<Value, String> {
    let data_dir = crate::settings::get_data_dir()
        .await
        .map_err(|e| e.to_string())?;
    let cs = store::load(&data_dir);
    Ok(json!({
        "connected": cs.connected(),
        "account": cs.account,
        "repoName": cs.repo_name,
        "keepPerWorld": release::keep_per_world(&data_dir),
    }))
}

pub async fn start_auth() -> Result<Value, String> {
    auth::start_device_flow().await
}

pub async fn poll_auth(device_code: &str) -> Result<Value, String> {
    let data_dir = crate::settings::get_data_dir()
        .await
        .map_err(|e| e.to_string())?;
    auth::poll_device_flow(&data_dir, device_code).await
}

/// 用细粒度 PAT 连接（只授权单个仓库时使用）。
pub async fn set_token(token: &str) -> Result<Value, String> {
    let data_dir = crate::settings::get_data_dir()
        .await
        .map_err(|e| e.to_string())?;
    auth::set_personal_token(&data_dir, token).await
}

pub async fn disconnect() -> Result<(), String> {
    let data_dir = crate::settings::get_data_dir()
        .await
        .map_err(|e| e.to_string())?;
    auth::disconnect(&data_dir)
}

pub async fn init_repo() -> Result<Value, String> {
    let data_dir = crate::settings::get_data_dir()
        .await
        .map_err(|e| e.to_string())?;
    repo::ensure(&data_dir).await
}

pub async fn world_info(instance_id: &str, world: &str) -> Result<Value, String> {
    crate::fsutil::validate_id(instance_id, "实例")?;
    crate::fsutil::validate_name(world)?;
    let data_dir = crate::settings::get_data_dir()
        .await
        .map_err(|e| e.to_string())?;
    let cs = store::load(&data_dir);
    if !cs.connected() {
        let link = saves::world_link(&data_dir, &cs, instance_id, world)?;
        return Ok(json!({
            "worldId": link.world_id,
            "autoSync": link.auto_sync,
            "connected": false,
            "repoReady": false,
            "snapshots": []
        }));
    }
    let (token, cs) = auth::ensure_context(&data_dir).await?;
    let link = saves::world_link(&data_dir, &cs, instance_id, world)?;
    let repo_ready = !cs.repo_name.is_empty();
    let snapshots = if repo_ready {
        release::list(&token, &cs.repo_name, &cs.account).await?
    } else {
        Vec::new()
    };
    let mine: Vec<Value> = snapshots
        .into_iter()
        .filter(|s| s.get("worldId").and_then(|v| v.as_str()) == Some(link.world_id.as_str()))
        .collect();
    Ok(json!({
        "worldId": link.world_id,
        "autoSync": link.auto_sync,
        "connected": true,
        "repoReady": repo_ready,
        "snapshots": mine
    }))
}

pub async fn upload(
    instance_id: &str,
    instance_name: &str,
    world: &str,
    world_name: &str,
    game_version: &str,
) -> Result<Value, String> {
    crate::fsutil::validate_id(instance_id, "实例")?;
    crate::fsutil::validate_name(world)?;
    let (data_dir, token, cs) = ctx().await?;
    let inst_dir = crate::settings::instance_dir(instance_id)
        .await
        .map_err(|e| e.to_string())?;
    let world_id = saves::world_link(&data_dir, &cs, instance_id, world)?.world_id;

    emit_progress(json!({ "kind": "upload", "step": "pack", "sent": 0u64, "total": 0u64, "msg": "正在打包世界存档…" }));
    let dd = data_dir.clone();
    let id_dir = inst_dir.clone();
    let iid = instance_id.to_string();
    let wld = world.to_string();
    let packed = tokio::task::spawn_blocking(move || {
        saves::pack_world(&dd, &id_dir, &iid, &wld, &|done, total| {
            emit_progress(json!({ "kind": "upload", "step": "pack", "sent": done, "total": total }));
        })
    })
    .await
    .map_err(|e| format!("打包任务失败: {e}"))??;

    let size = packed.size;
    let now_unix = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0);
    let meta = json!({
        "world_id": world_id,
        "world_name": world_name,
        "instance_id": instance_id,
        "instance_name": instance_name,
        "game_version": game_version,
        "created_at": now_unix,
        "size_bytes": size,
    });

    emit_progress(json!({ "kind": "upload", "step": "upload", "sent": 0u64, "total": size, "msg": "正在上传快照…" }));
    let release_id = release::create_and_upload(
        &token,
        &cs.account,
        &cs.repo_name,
        &world_id,
        &meta,
        &packed.parts,
        move |sent, total| {
            emit_progress(json!({ "kind": "upload", "step": "upload", "sent": sent, "total": total }));
        },
    )
    .await?;
    drop(packed);

    emit_progress(json!({ "kind": "upload", "step": "cleanup", "msg": "正在清理旧快照…" }));
    let keep = release::keep_per_world(&data_dir);
    let all = release::list(&token, &cs.repo_name, &cs.account)
        .await
        .unwrap_or_default();
    let cleaned = release::cleanup_quota(&token, &cs.account, &cs.repo_name, &world_id, &all, keep)
        .await
        .unwrap_or(0);

    Ok(json!({ "releaseId": release_id, "sizeBytes": size, "cleaned": cleaned }))
}

pub async fn list_all() -> Result<Value, String> {
    let (_data_dir, token, cs) = ctx().await?;
    let list = release::list(&token, &cs.repo_name, &cs.account).await?;
    Ok(json!({ "snapshots": list }))
}

pub async fn restore(
    instance_id: &str,
    world: &str,
    release_id: u64,
    world_id: Option<String>,
) -> Result<Value, String> {
    crate::fsutil::validate_id(instance_id, "实例")?;
    crate::fsutil::validate_name(world)?;
    let (data_dir, token, cs) = ctx().await?;
    let inst_dir = crate::settings::instance_dir(instance_id)
        .await
        .map_err(|e| e.to_string())?;

    emit_progress(json!({ "kind": "restore", "step": "download", "sent": 0u64, "total": 0u64, "msg": "正在获取快照清单…" }));
    let vols = release::restore_volumes(&token, &cs.account, &cs.repo_name, release_id).await?;
    let grand_total: u64 = vols.iter().map(|v| v.size).sum();
    let tmp = saves::TempWorkDir::new(&data_dir)?;
    let mut zip_paths = Vec::with_capacity(vols.len());
    let mut base_done = 0u64;

    for v in &vols {
        let dest = tmp.path().join(&v.name);
        release::download_asset(
            &token,
            &cs.account,
            &cs.repo_name,
            v.asset_id,
            &dest,
            v.sha256.as_deref(),
            |part_done| {
                emit_progress(json!({
                    "kind": "restore",
                    "step": "download",
                    "sent": base_done + part_done,
                    "total": grand_total,
                    "msg": "正在下载云存档…"
                }));
            },
        )
        .await?;
        base_done += v.size;
        zip_paths.push(dest);
    }

    emit_progress(json!({ "kind": "restore", "step": "unpack", "msg": "正在备份本地存档并解压…" }));
    let wld = world.to_string();
    let backup = tokio::task::spawn_blocking(move || saves::restore_world_parts(&inst_dir, &wld, &zip_paths))
        .await
        .map_err(|e| format!("恢复任务失败: {e}"))??;

    if let Some(wid) = world_id.filter(|s| !s.trim().is_empty()) {
        let _ = store::edit(&data_dir, |cur| {
            cur.check_session(&cs)?;
            if let Some(link) = cur
                .worlds
                .iter_mut()
                .find(|w| w.instance_id == instance_id && w.world_dir == world)
            {
                link.world_id = wid;
            } else {
                cur.worlds.push(store::WorldLink {
                    instance_id: instance_id.to_string(),
                    world_dir: world.to_string(),
                    world_id: wid,
                    auto_sync: false,
                });
            }
            Ok(())
        });
    }

    Ok(json!({ "restored": true, "backup": backup }))
}

pub async fn delete_snapshot(release_id: u64, tag: Option<String>) -> Result<(), String> {
    let (_data_dir, token, cs) = ctx().await?;
    release::delete(&token, &cs.account, &cs.repo_name, release_id, tag.as_deref()).await
}

pub async fn set_auto_sync(instance_id: &str, world: &str, enabled: bool) -> Result<(), String> {
    let data_dir = crate::settings::get_data_dir()
        .await
        .map_err(|e| e.to_string())?;
    saves::set_auto_sync(&data_dir, instance_id, world, enabled)
}

pub async fn set_keep_per_world(keep: u32) -> Result<u32, String> {
    let data_dir = crate::settings::get_data_dir()
        .await
        .map_err(|e| e.to_string())?;
    release::set_keep_per_world(&data_dir, keep)
}
