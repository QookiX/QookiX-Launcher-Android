//! 云存档同步域（GitHub 私有仓库）。

use serde_json::Value;

use super::*;

pub(crate) const HANDLED: &[&str] = &[
    "cloud_sync_status",
    "cloud_sync_start_auth",
    "cloud_sync_poll_auth",
    "cloud_sync_set_token",
    "cloud_sync_disconnect",
    "cloud_sync_init_repo",
    "cloud_sync_world_info",
    "cloud_sync_upload",
    "cloud_sync_list_all",
    "cloud_sync_restore",
    "cloud_sync_delete",
    "cloud_sync_set_auto_sync",
    "cloud_sync_set_keep_per_world",
];

pub(crate) async fn dispatch(cmd: &str, p: &Value) -> Option<String> {
    if !HANDLED.contains(&cmd) {
        return None;
    }
    Some(run(cmd, p).await)
}

async fn run(cmd: &str, p: &Value) -> String {
    match cmd {
        "cloud_sync_status" => match crate::cloud_sync::status().await {
            Ok(v) => ok(v),
            Err(e) => err(e),
        },
        "cloud_sync_start_auth" => match crate::cloud_sync::start_auth().await {
            Ok(v) => ok(v),
            Err(e) => err(e),
        },
        "cloud_sync_poll_auth" => {
            let Some(code) = sarg(p, &["deviceCode", "device_code"]) else {
                return err("缺少 deviceCode");
            };
            match crate::cloud_sync::poll_auth(&code).await {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "cloud_sync_set_token" => {
            let Some(token) = sarg(p, &["token"]) else {
                return err("缺少 token");
            };
            match crate::cloud_sync::set_token(&token).await {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "cloud_sync_disconnect" => match crate::cloud_sync::disconnect().await {
            Ok(()) => ok(()),
            Err(e) => err(e),
        },
        "cloud_sync_init_repo" => match crate::cloud_sync::init_repo().await {
            Ok(v) => ok(v),
            Err(e) => err(e),
        },
        "cloud_sync_world_info" => {
            let (Some(id), Some(world)) = (
                sarg(p, &["instanceId", "instance_id", "id"]),
                sarg(p, &["world"]),
            ) else {
                return err("缺少 instanceId / world");
            };
            match crate::cloud_sync::world_info(&id, &world).await {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "cloud_sync_upload" => {
            let (Some(id), Some(world)) = (
                sarg(p, &["instanceId", "instance_id", "id"]),
                sarg(p, &["world"]),
            ) else {
                return err("缺少 instanceId / world");
            };
            let inst_name = sarg(p, &["instanceName", "instance_name"]).unwrap_or_else(|| id.clone());
            let world_name = sarg(p, &["worldName", "world_name"]).unwrap_or_else(|| world.clone());
            let game_ver = sarg(p, &["gameVersion", "game_version"]).unwrap_or_default();
            match crate::cloud_sync::upload(&id, &inst_name, &world, &world_name, &game_ver).await {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "cloud_sync_list_all" => match crate::cloud_sync::list_all().await {
            Ok(v) => ok(v),
            Err(e) => err(e),
        },
        "cloud_sync_restore" => {
            let (Some(id), Some(world)) = (
                sarg(p, &["instanceId", "instance_id", "id"]),
                sarg(p, &["world"]),
            ) else {
                return err("缺少 instanceId / world");
            };
            let Some(rid) = iarg(p, &["releaseId", "release_id"]).filter(|v| *v > 0) else {
                return err("缺少 releaseId");
            };
            let wid = sarg(p, &["worldId", "world_id"]);
            match crate::cloud_sync::restore(&id, &world, rid as u64, wid).await {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "cloud_sync_delete" => {
            let Some(rid) = iarg(p, &["releaseId", "release_id"]).filter(|v| *v > 0) else {
                return err("缺少 releaseId");
            };
            let tag = sarg(p, &["tag"]);
            match crate::cloud_sync::delete_snapshot(rid as u64, tag).await {
                Ok(()) => ok(()),
                Err(e) => err(e),
            }
        }
        "cloud_sync_set_auto_sync" => {
            let (Some(id), Some(world)) = (
                sarg(p, &["instanceId", "instance_id", "id"]),
                sarg(p, &["world"]),
            ) else {
                return err("缺少 instanceId / world");
            };
            let enabled = p.get("enabled").and_then(|v| v.as_bool()).unwrap_or(false);
            match crate::cloud_sync::set_auto_sync(&id, &world, enabled).await {
                Ok(()) => ok(()),
                Err(e) => err(e),
            }
        }
        "cloud_sync_set_keep_per_world" => {
            let Some(keep) = iarg(p, &["keep"]).filter(|v| *v > 0) else {
                return err("缺少 keep");
            };
            match crate::cloud_sync::set_keep_per_world(keep as u32).await {
                Ok(v) => ok(serde_json::json!({ "keepPerWorld": v })),
                Err(e) => err(e),
            }
        }
        _ => unreachable!("HANDLED 与 match 不一致：{cmd}"),
    }
}
