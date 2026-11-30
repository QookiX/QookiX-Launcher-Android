//! 服务端玩家管理：OP / 白名单 / 封禁。
//!
//! # 为什么「读文件 + 发命令」两条腿都要
//!
//! - **读**：`ops.json` / `whitelist.json` / `banned-players.json` 是服务端自己写的
//!   权威状态，列表必须从这里读。靠日志解析在线名单只适合「当前在线」，管不了
//!   「谁是 OP / 谁在白名单里」。
//! - **写**：只能走控制台命令。直接改 JSON 会缺 UUID —— 在线模式（`online-mode=true`）
//!   的 UUID 由 Mojang 下发，我们编不出来；写个空 UUID 进去，服务端启动时会把整条
//!   当坏数据丢掉，用户看到的是「加了没生效」。
//!
//! 例外是 `white-list=true/false` 这个开关：它是 `server.properties` 里的一个值，
//! 停服时直接写文件即可，不需要把服务端拉起来。
//!
//! 也因此，所有「改玩家」的操作都要求服务器**正在运行**；没跑就明确报错，
//! 而不是静默失败或写坏 JSON。

use serde_json::{json, Value};
use std::path::Path;

/// 校验玩家名并返回干净的名字。
///
/// 两个作用：① Java 版账号名本来就只允许 1–16 位 `[A-Za-z0-9_]`；
/// ② **命令注入防线** —— 名字会被原样拼进 RCON 命令，放任空格/分号/换行
/// 等于把控制台开放给前端输入。
fn checked_name(raw: &str) -> Result<String, String> {
    let name = raw.trim();
    if name.is_empty() || name.len() > 16 {
        return Err("玩家名不合法（1–16 个字符）".into());
    }
    if !name.chars().all(|c| c.is_ascii_alphanumeric() || c == '_') {
        return Err("玩家名只能包含字母、数字和下划线".into());
    }
    Ok(name.to_string())
}

/// 封禁理由同样进命令，去掉控制字符并截断。
fn checked_reason(raw: Option<&str>) -> String {
    let text: String = raw
        .unwrap_or("")
        .chars()
        .filter(|c| !c.is_control())
        .collect();
    let text = text.trim();
    if text.is_empty() {
        "Banned by admin".to_string()
    } else {
        text.chars().take(64).collect()
    }
}

/// 读一个 JSON 数组文件；不存在 / 空 / 坏格式一律当空列表（不抛）。
fn read_list(dir: &Path, file: &str) -> Vec<Value> {
    let Ok(text) = std::fs::read_to_string(dir.join(file)) else {
        return Vec::new();
    };
    if text.trim().is_empty() {
        return Vec::new();
    }
    match serde_json::from_str::<Value>(&text) {
        Ok(Value::Array(items)) => items,
        _ => Vec::new(),
    }
}

fn entry_name(v: &Value) -> String {
    v["name"].as_str().unwrap_or("").trim().to_string()
}

/// 玩家域完整快照：三个列表 + 白名单开关 + 服务器是否在跑。
///
/// `running` 一起返回，界面才能直接决定「按钮能不能点」，不用再发一次
/// `hosted_server_runtime` 去猜。
pub fn list_players(id: &str) -> Result<Value, String> {
    let dir = crate::servers::server_dir(id)?;

    let ops: Vec<Value> = read_list(&dir, "ops.json")
        .iter()
        .filter_map(|v| {
            let name = entry_name(v);
            if name.is_empty() {
                return None;
            }
            Some(json!({
                "name": name,
                "uuid": v["uuid"].as_str().unwrap_or(""),
                "level": v["level"].as_u64().unwrap_or(4),
            }))
        })
        .collect();

    let whitelist: Vec<Value> = read_list(&dir, "whitelist.json")
        .iter()
        .filter_map(|v| {
            let name = entry_name(v);
            if name.is_empty() {
                return None;
            }
            Some(json!({ "name": name, "uuid": v["uuid"].as_str().unwrap_or("") }))
        })
        .collect();

    let banned: Vec<Value> = read_list(&dir, "banned-players.json")
        .iter()
        .filter_map(|v| {
            let name = entry_name(v);
            if name.is_empty() {
                return None;
            }
            Some(json!({
                "name": name,
                "reason": v["reason"].as_str().unwrap_or(""),
                "expires": v["expires"].as_str().unwrap_or("forever"),
            }))
        })
        .collect();

    let whitelist_on = crate::servers::read_server_property(id, "white-list")
        .map(|v| v.eq_ignore_ascii_case("true"))
        .unwrap_or(false);

    Ok(json!({
        "running": crate::servers::is_hosted_server_running(id.to_string()),
        "whitelistOn": whitelist_on,
        "ops": ops,
        "whitelist": whitelist,
        "banned": banned,
    }))
}

/// 发一条控制台命令（要求服务器在跑）。
fn console(id: &str, command: &str) -> Result<String, String> {
    if !crate::servers::is_hosted_server_running(id.to_string()) {
        return Err("服务器未运行：请先启动服务器，再管理玩家".into());
    }
    crate::servers::server_console_command(id.to_string(), command.to_string())
}

/// 改 `ops.json` 里某个 OP 的等级。
///
/// 原版 `/op` 不支持等级参数（新 OP 固定按 `op-permission-level` 授予），
/// 所以先发命令、再改文件里的 `level` 字段；服务端下次读权限时生效。
/// 找不到条目说明服务端还没回写，直接返回成功 —— 命令已经发出去了，
/// 这里再报错只会让用户以为失败。
fn set_op_level(id: &str, name: &str, level: u32) -> Result<(), String> {
    let dir = crate::servers::server_dir(id)?;
    let path = dir.join("ops.json");
    let Ok(text) = std::fs::read_to_string(&path) else {
        return Ok(());
    };
    let Ok(Value::Array(mut items)) = serde_json::from_str::<Value>(&text) else {
        return Ok(());
    };
    let mut hit = false;
    for item in items.iter_mut() {
        if entry_name(item).eq_ignore_ascii_case(name) {
            item["level"] = json!(level.clamp(1, 4));
            hit = true;
        }
    }
    if !hit {
        return Ok(());
    }
    let body = serde_json::to_string_pretty(&Value::Array(items)).map_err(|e| e.to_string())?;
    crate::fsutil::write_text_atomic(&path, &body).map_err(|e| e.to_string())
}

/// 一次玩家操作的入参。`kind` 决定具体命令。
pub fn player_action(
    id: &str,
    kind: &str,
    raw_name: &str,
    level: Option<u32>,
    reason: Option<&str>,
) -> Result<Value, String> {
    let name = checked_name(raw_name)?;
    match kind {
        "op" => {
            console(id, &format!("op {name}"))?;
            if let Some(lv) = level {
                set_op_level(id, &name, lv)?;
            }
        }
        "deop" => {
            console(id, &format!("deop {name}"))?;
        }
        "whitelist_add" => {
            console(id, &format!("whitelist add {name}"))?;
        }
        "whitelist_remove" => {
            console(id, &format!("whitelist remove {name}"))?;
        }
        "ban" => {
            console(id, &format!("ban {name} {}", checked_reason(reason)))?;
        }
        "pardon" => {
            console(id, &format!("pardon {name}"))?;
        }
        "kick" => {
            console(id, &format!("kick {name} {}", checked_reason(reason)))?;
        }
        other => return Err(format!("未知的玩家操作：{other}")),
    }
    list_players(id)
}

/// 运行中要发给服务端的 `/whitelist` 子命令。
///
/// ⚠️ 只认 `on` / `off`：原版（以及 Paper/Spigot）的 `/whitelist` 语法是
/// `on|off|list|add|remove|reload`，传 `true` / `false` 会被回
/// "Unknown or incomplete command"。而 `console()` 只把命令写进 stdin、
/// 不校验服务端回应，所以错写**不会报错**，紧接着 `list_players()` 重读
/// `white-list` 属性还是旧值 —— 现象就是「服务器运行中，白名单开关点了
/// 又弹回去，永远开不了 / 关不掉」。
fn whitelist_command(on: bool) -> &'static str {
    if on { "on" } else { "off" }
}

/// 开关白名单。
///
/// 运行中走命令（服务端立即生效并回写 `server.properties`）；
/// 停服时直接改属性文件 —— 为改一个布尔值把服务端拉起来太荒谬。
pub fn set_whitelist(id: &str, on: bool) -> Result<Value, String> {
    if crate::servers::is_hosted_server_running(id.to_string()) {
        console(id, &format!("whitelist {}", whitelist_command(on)))?;
    } else {
        // 属性文件是布尔值文本，这里必须是 `true` / `false`，不能复用控制台子命令。
        crate::servers::write_server_property(id, "white-list", if on { "true" } else { "false" })?;
    }
    list_players(id)
}

#[cfg(test)]
mod tests {
    use super::whitelist_command;

    /// 回归：曾经把 `true` / `false` 当子命令发出去，服务端拒绝（但不报错），
    /// 表现为「运行中白名单开关点了又弹回去」。
    #[test]
    fn whitelist_console_subcommand_is_on_off_not_boolean() {
        assert_eq!(whitelist_command(true), "on");
        assert_eq!(whitelist_command(false), "off");
    }
}
