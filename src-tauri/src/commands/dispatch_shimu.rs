//! 拾木空间投影资源：命令 → 参数 → Rust → 信封。
//!
//! 与 `dispatch_schematic.rs` 同一套模式：`HANDLED` 表 + `run`，
//! 每个 arm 用 `return err(...)` 早退，避免错误被后续逻辑吞掉。

use serde_json::Value;
use std::path::Path;

use super::*;

pub(crate) const HANDLED: &[&str] = &[
    "shimu_config",
    "shimu_set_credentials",
    "shimu_oauth_start",
    "shimu_oauth_complete",
    "shimu_status",
    "shimu_user_info",
    "shimu_logout",
    "shimu_list_posts",
    "shimu_categories",
    "shimu_post_detail",
    "shimu_hot_posts",
    "shimu_featured_posts",
    "shimu_my_collects",
    "shimu_check_entitlement",
    "shimu_purchase_download",
    "shimu_my_orders",
    "shimu_download_file",
    "copy_file_to_instance_schematics",
];

pub(crate) async fn dispatch(cmd: &str, p: &Value) -> Option<String> {
    if !HANDLED.contains(&cmd) {
        return None;
    }
    Some(run(cmd, p).await)
}

async fn run(cmd: &str, p: &Value) -> String {
    // 所有拾木命令共用一份进程级状态（登录态、HTTP 客户端）。
    let state = match crate::shimu::context().await {
        Ok(s) => s,
        Err(e) => return err(e),
    };
    match cmd {
        "shimu_config" => ok(crate::shimu::shimu_config(state)),
        "shimu_set_credentials" => {
            let id = sarg(p, &["clientId", "client_id"]).unwrap_or_default();
            let secret = sarg(p, &["clientSecret", "client_secret"]);
            match crate::shimu::shimu_set_credentials(state, id, secret) {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "shimu_oauth_start" => match crate::shimu::shimu_oauth_start(state) {
            Ok(v) => ok(v),
            Err(e) => err(e),
        },
        "shimu_oauth_complete" => {
            let code = sarg(p, &["code"]).unwrap_or_default();
            let callback_state = sarg(p, &["state"]).unwrap_or_default();
            match crate::shimu::shimu_oauth_complete(state, code, callback_state).await {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "shimu_status" => ok(crate::shimu::shimu_status(state)),
        "shimu_user_info" => match crate::shimu::shimu_user_info(state).await {
            Ok(v) => ok(v),
            Err(e) => err(e),
        },
        "shimu_logout" => match crate::shimu::shimu_logout(state) {
            Ok(v) => ok(v),
            Err(e) => err(e),
        },
        "shimu_list_posts" => {
            let query = match p.get("query") {
                Some(v) => match serde_json::from_value::<crate::shimu::ShimuPostQuery>(v.clone()) {
                    Ok(q) => q,
                    Err(e) => return err(format!("查询参数有误：{e}")),
                },
                None => crate::shimu::ShimuPostQuery::default(),
            };
            match crate::shimu::shimu_list_posts(state, Some(query)).await {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "shimu_categories" => match crate::shimu::shimu_categories(state).await {
            Ok(v) => ok(v),
            Err(e) => err(e),
        },
        "shimu_post_detail" => {
            let post_id = iarg(p, &["postId", "post_id"]).unwrap_or(0);
            match crate::shimu::shimu_post_detail(state, post_id).await {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "shimu_hot_posts" => {
            let limit = iarg(p, &["limit"]).map(|v| v as u32);
            match crate::shimu::shimu_hot_posts(state, limit).await {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "shimu_featured_posts" => match crate::shimu::shimu_featured_posts(state).await {
            Ok(v) => ok(v),
            Err(e) => err(e),
        },
        "shimu_my_collects" => {
            let page = iarg(p, &["pageNum", "page_num"]).map(|v| v as u32);
            let size = iarg(p, &["pageSize", "page_size"]).map(|v| v as u32);
            match crate::shimu::shimu_my_collects(state, page, size).await {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "shimu_check_entitlement" => {
            let biz = sarg(p, &["bizType", "biz_type"]).unwrap_or_else(|| "POST".into());
            let biz_id = iarg(p, &["bizId", "biz_id"]).unwrap_or(0);
            match crate::shimu::shimu_check_entitlement(state, biz, biz_id).await {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "shimu_purchase_download" => {
            let file_id = iarg(p, &["fileId", "file_id"]).unwrap_or(0);
            match crate::shimu::shimu_purchase_download(state, file_id).await {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "shimu_my_orders" => {
            let biz = sarg(p, &["bizType", "biz_type"]);
            let page = iarg(p, &["pageNum", "page_num"]).map(|v| v as u32);
            let size = iarg(p, &["pageSize", "page_size"]).map(|v| v as u32);
            match crate::shimu::shimu_my_orders(state, biz, page, size).await {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "shimu_download_file" => {
            let url = sarg(p, &["url"]).unwrap_or_default();
            let name = sarg(p, &["fileName", "file_name"]);
            let file_id = iarg(p, &["fileId", "file_id"]);
            match crate::shimu::shimu_download_file(state, url, name, file_id).await {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "copy_file_to_instance_schematics" => {
            let source_text = sarg(p, &["sourcePath", "source_path"]).unwrap_or_default();
            let source = Path::new(&source_text);
            let instance_id = sarg(p, &["instanceId", "instance_id"]).unwrap_or_default();
            let filename = sarg(p, &["filename"]);
            copy_to_instance(&state.root, source, &instance_id, filename)
        }
        _ => err("未知命令"),
    }
}

/// 把投影文件复制进实例的 `schematics` 目录，重名自动加 ` (n)`。
/// 桌面端对应实现在 `commands/schematic.rs`，这里按安卓端数据目录重写。
fn copy_to_instance(root: &Path, src: &Path, instance_id: &str, filename: Option<String>) -> String {
    if instance_id.is_empty()
        || !instance_id
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_')
    {
        return err("实例 ID 非法");
    }
    if !src.is_file() {
        return err(format!("源文件不存在: {}", src.display()));
    }
    let dir = root.join("instances").join(instance_id).join("schematics");
    if let Err(e) = std::fs::create_dir_all(&dir) {
        return err(format!("创建目录失败: {e}"));
    }
    let raw = filename
        .filter(|s| !s.trim().is_empty())
        .map(|s| s.trim().to_string())
        .or_else(|| src.file_name().map(|f| f.to_string_lossy().to_string()))
        .unwrap_or_else(|| "schematic".to_string());
    if !crate::util::is_safe_filename(&raw) {
        return err("非法文件名");
    }
    let mut dest = dir.join(&raw);
    if dest.exists() {
        let stem = Path::new(&raw)
            .file_stem()
            .map(|s| s.to_string_lossy().to_string())
            .unwrap_or_else(|| raw.clone());
        let ext = Path::new(&raw)
            .extension()
            .map(|s| format!(".{}", s.to_string_lossy()))
            .unwrap_or_default();
        let mut found = false;
        for i in 1..1000 {
            let candidate = dir.join(format!("{stem} ({i}){ext}"));
            if !candidate.exists() {
                dest = candidate;
                found = true;
                break;
            }
        }
        if !found {
            return err("同名文件过多，请改名后重试");
        }
    }
    match std::fs::copy(src, &dest) {
        Ok(_) => ok(dest.to_string_lossy().to_string()),
        Err(e) => err(format!("复制失败: {e}")),
    }
}
