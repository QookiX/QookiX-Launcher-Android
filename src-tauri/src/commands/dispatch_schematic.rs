//! 投影文件预览（固定视角 + 方块用量）。
//!
//! 解析与本体的会话管理都在 `crate::schematic` 里，这里只做「命令 → 参数 →
//! 调用 → 信封」的路由。拆法与其他 `dispatch_*` 一致：`HANDLED` 表 + `run`，
//! arm 里的 `return err(...)` 早退语义保持原样。

use serde_json::Value;

use super::*;

pub(crate) const HANDLED: &[&str] = &[
    "schematic_open",
    "schematic_voxels",
    "schematic_close",
    // 首次调用会解客户端 jar（几十秒），之后只读缓存
    "schematic_resources",
];

pub(crate) async fn dispatch(cmd: &str, p: &Value) -> Option<String> {
    if !HANDLED.contains(&cmd) {
        return None;
    }
    Some(run(cmd, p).await)
}

async fn run(cmd: &str, p: &Value) -> String {
    match cmd {
        // 打开投影：payload 形如
        //   { "source": { "kind": "instance", "instanceId": "...", "relativePath": "x.litematic" } }
        // 或
        //   { "source": { "kind": "external", "path": "/abs/x.litematic" } }
        "schematic_open" => {
            let Some(raw) = p.get("source") else {
                return err("缺少 source");
            };
            let source: crate::schematic::SchematicSource =
                match serde_json::from_value(raw.clone()) {
                    Ok(v) => v,
                    Err(e) => return err(format!("投影来源参数有误：{e}")),
                };
            match crate::schematic::open(source).await {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        // 取固定视角渲染用的降采样体素。
        "schematic_voxels" => {
            let Some(id) = sarg(p, &["sessionId", "session_id"]) else {
                return err("缺少 sessionId");
            };
            let max_axis = iarg(p, &["maxAxis", "max_axis"])
                .unwrap_or(64)
                .clamp(8, 128) as u32;
            match crate::schematic::voxels(id, max_axis) {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        "schematic_close" => {
            let Some(id) = sarg(p, &["sessionId", "session_id"]) else {
                return err("缺少 sessionId");
            };
            match crate::schematic::close(id) {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        // 确保材质资源就绪，返回缓存目录与三个文件路径（Kotlin 直接读文件，
        // 不走桥传图集二进制）。
        "schematic_resources" => {
            let data_dir = match crate::settings::get_data_dir().await {
                Ok(d) => d,
                Err(e) => return err(e),
            };
            match crate::schematic_resources::ensure(&data_dir).await {
                Ok(v) => ok(v),
                Err(e) => err(e),
            }
        }
        _ => err("未知命令"),
    }
}
