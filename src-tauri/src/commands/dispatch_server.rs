//! 服务器域（托管服务器的配置 / 启停 / 控制台 / 插件）（从 `commands.rs` 的 `native_invoke` 拆出）。
//!
//! 开服相关的命令。注意「陶瓦联机」不在这里（在 player 域之后单独拆）。
//!
//! 拆法见 `instance.rs` 的模块注释：`dispatch` 只路由，命中后进 `run`，
//! 这样 arm 里的 `return err(...)` 早退语义与原来一致。

use serde_json::Value;

use super::*;

pub(crate) const HANDLED: &[&str] = &[
    "list_hosted_servers",
    "get_hosted_server",
    "create_hosted_server",
    "update_hosted_server",
    "delete_hosted_server",
    "suggest_server_memory",
    "list_paper_versions",
    "list_fabric_server_versions",
    "install_hosted_server_core",
    "start_hosted_server",
    "stop_hosted_server",
    "is_hosted_server_running",
    "read_hosted_server_log",
    "server_console_command",
    "hosted_server_runtime",
    "hosted_server_log",
    "hosted_server_address",
    "hosted_server_addresses",
    "get_hosted_server_properties",
    "set_hosted_server_properties",
    "hosted_server_core_installed",
    "inspect_server_core_manifest",
    "install_server_content",
    "install_server_plugin",
    "list_server_plugins",
    "delete_server_plugin",
    "hangar_search_plugins",
    // ── 玩家 / 备份 / 崩溃报告（2026-11-29 补，原来只有控制台手敲命令）──
    "list_server_players",
    "server_player_action",
    "set_server_whitelist",
    "list_server_backups",
    "create_server_backup",
    "restore_server_backup",
    "delete_server_backup",
    "list_server_crash_reports",
    "read_server_crash_report",
    "toggle_server_plugin",
];

pub(crate) async fn dispatch(cmd: &str, p: &Value) -> Option<String> {
    if !HANDLED.contains(&cmd) {
        return None;
    }
    Some(run(cmd, p).await)
}

async fn run(cmd: &str, p: &Value) -> String {
    match cmd {
        "install_server_content" => {
            let (Some(sid), Some(provider), Some(pid), Some(vid), Some(kind)) = (
                sarg(p, &["serverId", "server_id"]),
                sarg(p, &["provider"]),
                sarg(p, &["projectId", "project_id"]),
                sarg(p, &["versionId", "version_id"]),
                sarg(p, &["kind"]),
            ) else {
                return err("缺少 serverId / provider / projectId / versionId / kind");
            };
            match install_server_content(sid, provider, pid, vid, kind).await {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "install_server_plugin" => {
            let (Some(sid), Some(slug), Some(pname)) = (
                sarg(p, &["serverId", "server_id"]),
                sarg(p, &["slug"]),
                sarg(p, &["projectName", "project_name"]),
            ) else {
                return err("缺少 serverId / slug / projectName");
            };
            match install_server_plugin(sid, slug, pname).await {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "hangar_search_plugins" => {
            let Some(query) = sarg(p, &["query"]) else {
                return err("缺少 query");
            };
            let page = iarg(p, &["page"]).unwrap_or(0) as u32;
            let size = iarg(p, &["pageSize", "page_size"]).unwrap_or(20) as u32;
            match hangar_search_plugins(query, Some(page), Some(size)).await {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "list_server_plugins" => {
            let Some(sid) = sarg(p, &["serverId", "server_id"]) else {
                return err("缺少 serverId");
            };
            match list_server_plugins(sid) {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "delete_server_plugin" => {
            let (Some(sid), Some(fname)) = (
                sarg(p, &["serverId", "server_id"]),
                sarg(p, &["fileName", "file_name", "filename"]),
            ) else {
                return err("缺少 serverId / fileName");
            };
            match delete_server_plugin(sid, fname) {
                Ok(()) => ok(()),
                Err(e) => err(e),
            }
        }
        // ⚠️ 不能用 ok(...) 包住：list_hosted_servers 现在会报错（读不到目录 /
        // server.json 全坏），包成 ok 就又变回「成功 + 空列表」了。
        "list_hosted_servers" => match crate::servers::list_hosted_servers() {
            Ok(v) => ok(v),
            Err(e) => err(e),
        },
        "get_hosted_server" => {
            let Some(id) = sarg(p, &["id"]) else {
                return err("缺少 id");
            };
            match crate::servers::get_hosted_server(id) {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "create_hosted_server" => {
            let (Some(name), Some(core), Some(mc)) = (
                sarg(p, &["name"]),
                sarg(p, &["core"]),
                sarg(p, &["mcVersion", "mc_version"]),
            ) else {
                return err("缺少 name / core / mcVersion");
            };
            match crate::servers::create_hosted_server(name, core, mc) {
                Ok(v) => {
                    crate::app_state::mark_servers_dirty();
                    ok(v)
                }
                Err(e) => err(e),
            }
        }
        "update_hosted_server" => {
            let patch = p.get("patch").cloned().unwrap_or_else(|| p.clone());
            match crate::servers::update_hosted_server(patch) {
                Ok(v) => {
                    // 改名 / 改端口后要让服务器列表刷新（审查 A-P2-7：原来漏发 dirty）
                    crate::app_state::mark_servers_dirty();
                    ok(v)
                }
                Err(e) => err(e),
            }
        }
        "delete_hosted_server" => {
            let Some(id) = sarg(p, &["id"]) else {
                return err("缺少 id");
            };
            match crate::servers::delete_hosted_server(id) {
                Ok(()) => {
                    crate::app_state::mark_servers_dirty();
                    ok(())
                }
                Err(e) => err(e),
            }
        }
        "suggest_server_memory" => ok(crate::servers::suggest_server_memory()),
        "list_fabric_server_versions" => match crate::servers::list_fabric_server_versions().await {
            Ok(v) => ok(v),
            Err(e) => err(e),
        },
        "list_paper_versions" => match crate::servers::list_paper_versions().await {
            Ok(v) => ok(v),
            Err(e) => err(e),
        },
        // 下面几条返回 Result<String,_>，按 Tauri 形状再包一层字符串 ✓
        "install_hosted_server_core" => {
            let Some(id) = sarg(p, &["id"]) else {
                return err("缺少 id");
            };
            match crate::servers::install_hosted_server_core(id).await {
                Ok(v) => ok(serde_json::Value::String(v)),
                Err(e) => err(e),
            }
        }
        "start_hosted_server" => {
            let Some(id) = sarg(p, &["id"]) else {
                return err("缺少 id");
            };
            let stage_id = id.clone();
            match crate::servers::start_hosted_server(id).await {
                Ok(v) => {
                    // 启停会改 "running" 字段，列表要跟着变
                    crate::app_state::mark_servers_dirty();
                    // 起来了 → 收掉「正在启动…」（异常退出时由 server_process 那边清）
                    crate::progress::emit_server_stage(&stage_id, "");
                    ok(v)
                }
                Err(e) => {
                    // 失败也要收尾，否则界面永远停在「正在启动服务端进程…」
                    crate::progress::emit_server_stage(&stage_id, "");
                    err(e)
                }
            }
        }
        "stop_hosted_server" => {
            let Some(id) = sarg(p, &["id"]) else {
                return err("缺少 id");
            };
            match crate::servers::stop_hosted_server(id).await {
                Ok(v) => {
                    crate::app_state::mark_servers_dirty();
                    ok(serde_json::Value::String(v))
                }
                Err(e) => err(e),
            }
        }
        "is_hosted_server_running" => {
            let Some(id) = sarg(p, &["id"]) else {
                return err("缺少 id");
            };
            ok(crate::servers::is_hosted_server_running(id))
        }
        "read_hosted_server_log" => {
            let Some(id) = sarg(p, &["id"]) else {
                return err("缺少 id");
            };
            match crate::servers::read_hosted_server_log(id) {
                Ok(lines) => ok(lines),
                Err(e) => err(e),
            }
        }
        "server_console_command" => {
            let (Some(id), Some(command)) = (sarg(p, &["id"]), sarg(p, &["command"]))
            else {
                return err("缺少 id / command");
            };
            match crate::servers::server_console_command(id, command) {
                Ok(v) => ok(serde_json::Value::String(v)),
                Err(e) => err(e),
            }
        }
        "hosted_server_runtime" => {
            let Some(id) = sarg(p, &["id"]) else {
                return err("缺少 id");
            };
            ok(crate::servers::hosted_server_runtime(id))
        }
        "hosted_server_log" => {
            let Some(id) = sarg(p, &["id"]) else {
                return err("缺少 id");
            };
            let lines = iarg(p, &["lines"]).map(|n| n as usize);
            match crate::servers::hosted_server_log(id, lines) {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "hosted_server_address" => {
            let Some(id) = sarg(p, &["id"]) else {
                return err("缺少 id");
            };
            ok(crate::servers::hosted_server_address(id))
        }
        "hosted_server_addresses" => ok(crate::servers::hosted_server_addresses()),
        "get_hosted_server_properties" => {
            let Some(id) = sarg(p, &["id"]) else {
                return err("缺少 id");
            };
            match crate::servers::get_hosted_server_properties(id) {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "set_hosted_server_properties" => {
            let Some(id) = sarg(p, &["id"]) else {
                return err("缺少 id");
            };
            let patch = p.get("patch").cloned().unwrap_or_else(|| p.clone());
            match crate::servers::set_hosted_server_properties(id, patch) {
                Ok(v) => {
                    // 改端口 / MOTD 等属性后同样要刷新列表（审查 A-P2-7）
                    crate::app_state::mark_servers_dirty();
                    ok(v)
                }
                Err(e) => err(e),
            }
        }
        "hosted_server_core_installed" => {
            let Some(id) = sarg(p, &["id"]) else {
                return err("缺少 id");
            };
            ok(crate::servers::hosted_server_core_installed(id))
        }
        "inspect_server_core_manifest" => {
            let Some(id) = sarg(p, &["id"]) else {
                return err("缺少 id");
            };
            ok(serde_json::Value::String(
                crate::server_process::inspect_server_core_manifest(id),
            ))
        }
        // ── 玩家管理 ────────────────────────────────────────────────────
        "list_server_players" => {
            let Some(id) = sarg(p, &["id", "serverId", "server_id"]) else {
                return err("缺少 id");
            };
            match crate::server_players::list_players(&id) {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "server_player_action" => {
            let (Some(id), Some(kind), Some(name)) = (
                sarg(p, &["id", "serverId", "server_id"]),
                sarg(p, &["kind"]),
                sarg(p, &["name"]),
            ) else {
                return err("缺少 id / kind / name");
            };
            let level = iarg(p, &["level"]).map(|v| v as u32);
            let reason = sarg(p, &["reason"]);
            match crate::server_players::player_action(&id, &kind, &name, level, reason.as_deref()) {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "set_server_whitelist" => {
            let Some(id) = sarg(p, &["id", "serverId", "server_id"]) else {
                return err("缺少 id");
            };
            let Some(on) = p.get("on").and_then(|v| v.as_bool()) else {
                return err("缺少布尔参数 on");
            };
            match crate::server_players::set_whitelist(&id, on) {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        // ── 整服备份 ────────────────────────────────────────────────────
        "list_server_backups" => {
            let Some(id) = sarg(p, &["id", "serverId", "server_id"]) else {
                return err("缺少 id");
            };
            match crate::server_backup::list_backups(&id) {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "create_server_backup" => {
            let Some(id) = sarg(p, &["id", "serverId", "server_id"]) else {
                return err("缺少 id");
            };
            let label = sarg(p, &["label"]);
            let keep = iarg(p, &["keep"]).map(|v| v.clamp(0, 99) as u32);
            match crate::server_backup::create_backup(id, label, keep).await {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "restore_server_backup" => {
            let (Some(id), Some(fname)) = (
                sarg(p, &["id", "serverId", "server_id"]),
                sarg(p, &["fileName", "file_name", "filename"]),
            ) else {
                return err("缺少 id / fileName");
            };
            match crate::server_backup::restore_backup(id, fname).await {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "delete_server_backup" => {
            let (Some(id), Some(fname)) = (
                sarg(p, &["id", "serverId", "server_id"]),
                sarg(p, &["fileName", "file_name", "filename"]),
            ) else {
                return err("缺少 id / fileName");
            };
            match crate::server_backup::delete_backup(&id, &fname) {
                Ok(()) => ok(()),
                Err(e) => err(e),
            }
        }
        // ── 崩溃报告 ────────────────────────────────────────────────────
        "list_server_crash_reports" => {
            let Some(id) = sarg(p, &["id", "serverId", "server_id"]) else {
                return err("缺少 id");
            };
            match crate::server_crash::list_reports(&id) {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "read_server_crash_report" => {
            let (Some(id), Some(fname)) = (
                sarg(p, &["id", "serverId", "server_id"]),
                sarg(p, &["fileName", "file_name", "filename"]),
            ) else {
                return err("缺少 id / fileName");
            };
            match crate::server_crash::read_report(&id, &fname) {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        // ── 插件启停 ────────────────────────────────────────────────────
        "toggle_server_plugin" => {
            let (Some(sid), Some(fname)) = (
                sarg(p, &["serverId", "server_id", "id"]),
                sarg(p, &["fileName", "file_name", "filename"]),
            ) else {
                return err("缺少 serverId / fileName");
            };
            match crate::hangar::toggle_plugin(&sid, &fname) {
                Ok(new_name) => ok(serde_json::Value::String(new_name)),
                Err(e) => err(e),
            }
        }
        _ => unreachable!("HANDLED 与 match 不一致：{cmd}"),
    }
}
