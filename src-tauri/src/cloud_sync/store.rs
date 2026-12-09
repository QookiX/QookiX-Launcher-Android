//! 云同步本地状态：GitHub 凭据、仓库信息、世界映射与自动同步设置。
//! 存放于 `<data_dir>/cloud_sync/state.json`。

use serde::{Deserialize, Serialize};
use std::path::PathBuf;
use std::sync::{Mutex, OnceLock};

#[derive(Serialize, Deserialize, Clone, Default, PartialEq)]
#[serde(default)]
pub struct WorldLink {
    pub instance_id: String,
    pub world_dir: String,
    pub world_id: String,
    pub auto_sync: bool,
}

#[derive(Serialize, Deserialize, Clone, Default, PartialEq)]
#[serde(default)]
pub struct CloudState {
    pub session_id: String,
    pub access_token: String,
    pub refresh_token: String,
    pub expires_at: u64,
    pub account: String,
    pub repo_name: String,
    pub repository_id: String,
    pub keep_per_world: u32,
    pub worlds: Vec<WorldLink>,
}

impl CloudState {
    pub fn connected(&self) -> bool {
        !self.account.is_empty() && !self.access_token.is_empty()
    }

    pub fn check_session(&self, expected: &Self) -> Result<(), String> {
        let same = if !expected.session_id.is_empty() {
            self.session_id == expected.session_id
        } else {
            self.session_id.is_empty()
                && self.account == expected.account
                && self.access_token == expected.access_token
                && self.refresh_token == expected.refresh_token
        };
        same.then_some(()).ok_or_else(|| "GitHub 授权已变化，请重试".into())
    }
}

static STATE_LOCK: OnceLock<Mutex<()>> = OnceLock::new();

fn state_lock() -> &'static Mutex<()> {
    STATE_LOCK.get_or_init(|| Mutex::new(()))
}

fn state_path(data_dir: &str) -> PathBuf {
    PathBuf::from(data_dir).join("cloud_sync").join("state.json")
}

pub fn load(data_dir: &str) -> CloudState {
    let path = state_path(data_dir);
    let Ok(raw) = std::fs::read_to_string(&path) else {
        return CloudState::default();
    };
    serde_json::from_str(&raw).unwrap_or_default()
}

pub fn save(data_dir: &str, cs: &CloudState) -> Result<(), String> {
    let path = state_path(data_dir);
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent).map_err(|e| format!("创建云同步目录失败: {e}"))?;
    }
    let tmp = path.with_extension("tmp");
    let json = serde_json::to_string_pretty(cs).map_err(|e| format!("序列化云同步状态失败: {e}"))?;
    std::fs::write(&tmp, json).map_err(|e| format!("写入云同步状态失败: {e}"))?;
    std::fs::rename(&tmp, &path).map_err(|e| format!("保存云同步状态失败: {e}"))?;
    Ok(())
}

pub fn edit<T>(
    data_dir: &str,
    f: impl FnOnce(&mut CloudState) -> Result<T, String>,
) -> Result<T, String> {
    let _guard = crate::util::lock_recover(state_lock());
    let mut cs = load(data_dir);
    let out = f(&mut cs)?;
    save(data_dir, &cs)?;
    Ok(out)
}
