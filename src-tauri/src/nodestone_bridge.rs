//! NodeStone 多源下载引擎可选插件桥接（纯 C ABI 0 动态加载）。
//!
//! - 不随主 APK 打包：通过现有 `plugins/` 清单按需下载（`kind: "downloader"`, `recommended: false`）。
//! - 仅在插件已安装且启用时，以 `libloading`（`dlopen`）装载 `libtorrent-rasterbar.so` 与 `libnodestone.so`。
//! - 绝不影响主启动器 `java.library.path` 与默认 HTTP 下载链；插件缺失或加载失败时调用方应自动回退内置下载器。
//! - 移动端默认**关闭做种与上传**（`enable_seeding = false`）。

use std::path::{Path, PathBuf};

use serde::Serialize;

/// 远程 `plugins/manifest.json` 中对应的插件 ID。
pub const PLUGIN_ID: &str = "qookix-downloader-nodestone";
/// 当前桥接兼容的 NodeStone C ABI 主版本。
pub const EXPECTED_ABI_VERSION: u32 = 0;

/// 插件运行期探测结果（供设置页/诊断展示）。
#[derive(Debug, Clone, Serialize)]
pub struct NodeStoneStatus {
    pub installed: bool,
    pub loaded: bool,
    pub abi_version: Option<u32>,
    pub sdk_version: Option<String>,
    pub libtorrent_version: Option<String>,
    pub libs_dir: Option<String>,
    pub error: Option<String>,
}

impl NodeStoneStatus {
    fn not_installed() -> Self {
        Self {
            installed: false,
            loaded: false,
            abi_version: None,
            sdk_version: None,
            libtorrent_version: None,
            libs_dir: None,
            error: None,
        }
    }
}

/// 定位已安装且已启用的 NodeStone 插件 `libs` 目录。
pub fn libs_dir(data_dir: &str) -> Option<PathBuf> {
    crate::plugin::downloader_libs_dir(data_dir, PLUGIN_ID)
        .filter(|d| d.join("libnodestone.so").exists())
}

/// 判断插件是否已安装并启用。
pub fn is_installed(data_dir: &str) -> bool {
    libs_dir(data_dir).is_some()
}

/// 官方 Compass 端点与 minisign 公钥（与 NodeStoneSDK `config.rs` 一致）。
pub const DEFAULT_COMPASS_URL: &str = "https://compass.nodest.one";
pub const DEFAULT_COMPASS_KEY: &str = "RWSDsxUzF3dwx5sVM6sxlIE1S2HzTJtaOtEOSKQiX6ArWc7u3hcDcaTk";

/// 构造 NodeStone `nodestone_client_open` 的最小配置 JSON（严格对齐 `nodestone.h`）。
///
/// 移动端默认**关闭下载期间上传与计费网络做种**；若传入 `ca_bundle_path`（Android 需导出系统 CA），
/// 会写入 `options.tls.extra_root_certificates`。
pub fn build_client_config_json(
    cache_dir: &Path,
    download_dir: &Path,
    allow_upload: bool,
    ca_bundle_path: Option<&Path>,
) -> String {
    let mut options = serde_json::json!({
        "enable_peers": true,
        "enable_web_seeds": true,
        "upload_policy": {
            "seed_on_metered": allow_upload,
            "upload_while_downloading": allow_upload,
            "detect_network_cost": true,
        },
    });
    if let Some(ca) = ca_bundle_path {
        options["tls"] = serde_json::json!({
            "extra_root_certificates": [ca.to_string_lossy()],
        });
    }
    serde_json::json!({
        "cache_dir": cache_dir.to_string_lossy(),
        "download_dir": download_dir.to_string_lossy(),
        "providers": [
            {
                "namespace": "minecraft",
                "urls": [DEFAULT_COMPASS_URL],
                "keys": [DEFAULT_COMPASS_KEY],
            }
        ],
        "options": options,
    })
    .to_string()
}

/// 构造 `nodestone_client_call` 的文件下载操作 JSON（严格对齐 `nodestone.h` 的 `download_files`）。
pub fn build_download_op_json(url: &str, dest_path: &Path) -> String {
    serde_json::json!({
        "op": "download_files",
        "args": {
            "requests": [
                {
                    "nsfid_or_url": url,
                    "target_path": dest_path.to_string_lossy(),
                }
            ]
        }
    })
    .to_string()
}

#[cfg(target_os = "android")]
mod abi {
    use std::ffi::{c_char, c_void, CStr, CString};
    use std::path::{Path, PathBuf};
    use std::ptr;

    use super::{build_client_config_json, build_download_op_json};

    use libloading::{Library, Symbol};

    use super::{NodeStoneStatus, EXPECTED_ABI_VERSION};

    #[repr(C)]
    pub struct NodestoneClient {
        _private: [u8; 0],
    }

    #[repr(C)]
    pub struct NodestoneCancel {
        _private: [u8; 0],
    }

    pub type ProgressCb = Option<unsafe extern "C" fn(*mut c_void, *const c_char)>;
    pub type LogCb = Option<unsafe extern "C" fn(*mut c_void, *const c_char)>;

    pub struct LoadedNodeStone {
        _dep_libtorrent: Option<Library>,
        lib: Library,
    }

    impl LoadedNodeStone {
        /// 按依赖顺序加载 `libtorrent-rasterbar.so`（若存在）与 `libnodestone.so`。
        pub fn load_from(dir: &Path) -> Result<Self, String> {
            let lt_path = dir.join("libtorrent-rasterbar.so");
            let dep_libtorrent = if lt_path.exists() {
                Some(
                    unsafe { Library::new(&lt_path) }
                        .map_err(|e| format!("加载 libtorrent-rasterbar.so 失败：{e}"))?,
                )
            } else {
                None
            };
            let core_path = dir.join("libnodestone.so");
            let lib = unsafe { Library::new(&core_path) }
                .map_err(|e| format!("加载 libnodestone.so 失败：{e}"))?;
            let loaded = Self {
                _dep_libtorrent: dep_libtorrent,
                lib,
            };
            let abi = loaded.abi_version()?;
            if abi != EXPECTED_ABI_VERSION {
                return Err(format!(
                    "NodeStone ABI 不兼容：插件={abi}，启动器期望={EXPECTED_ABI_VERSION}"
                ));
            }
            Ok(loaded)
        }

        pub fn abi_version(&self) -> Result<u32, String> {
            let f: Symbol<unsafe extern "C" fn() -> u32> = unsafe {
                self.lib
                    .get(b"nodestone_abi_version\0")
                    .map_err(|e| format!("缺少符号 nodestone_abi_version：{e}"))?
            };
            Ok(unsafe { f() })
        }

        fn static_str(&self, sym: &[u8]) -> Option<String> {
            let f: Symbol<unsafe extern "C" fn() -> *const c_char> =
                unsafe { self.lib.get(sym).ok()? };
            let ptr = unsafe { f() };
            if ptr.is_null() {
                return None;
            }
            Some(unsafe { CStr::from_ptr(ptr) }.to_string_lossy().into_owned())
        }

        pub fn sdk_version(&self) -> Option<String> {
            self.static_str(b"nodestone_version\0")
        }

        pub fn libtorrent_version(&self) -> Option<String> {
            self.static_str(b"nodestone_libtorrent_version\0")
        }

        pub fn free_string(&self, ptr: *mut c_char) {
            if ptr.is_null() {
                return;
            }
            if let Ok(f) = unsafe {
                self.lib
                    .get::<unsafe extern "C" fn(*mut c_char)>(b"nodestone_string_free\0")
            } {
                unsafe { f(ptr) };
            }
        }

        /// 打开一个客户端句柄；调用完需交给 `close_client`。
        pub fn open_client(&self, config_json: &str) -> Result<*mut NodestoneClient, String> {
            let c_cfg = CString::new(config_json).map_err(|_| "config_json 含空字节")?;
            let open_fn: Symbol<
                unsafe extern "C" fn(*const c_char, *mut *mut c_char) -> *mut NodestoneClient,
            > = unsafe {
                self.lib
                    .get(b"nodestone_client_open\0")
                    .map_err(|e| format!("缺少符号 nodestone_client_open：{e}"))?
            };
            let mut err_ptr: *mut c_char = ptr::null_mut();
            let handle = unsafe { open_fn(c_cfg.as_ptr(), &mut err_ptr) };
            if handle.is_null() {
                let msg = if !err_ptr.is_null() {
                    let s = unsafe { CStr::from_ptr(err_ptr) }.to_string_lossy().into_owned();
                    self.free_string(err_ptr);
                    s
                } else {
                    "nodestone_client_open 返回空句柄".to_string()
                };
                return Err(msg);
            }
            if !err_ptr.is_null() {
                self.free_string(err_ptr);
            }
            Ok(handle)
        }

        pub fn close_client(&self, handle: *mut NodestoneClient) {
            if handle.is_null() {
                return;
            }
            if let Ok(f) = unsafe {
                self.lib
                    .get::<unsafe extern "C" fn(*mut NodestoneClient)>(b"nodestone_client_close\0")
            } {
                unsafe { f(handle) };
            }
        }

        pub fn call(
            &self,
            handle: *mut NodestoneClient,
            op_json: &str,
            progress_cb: ProgressCb,
            log_cb: LogCb,
            user: *mut c_void,
            cancel: *mut NodestoneCancel,
        ) -> Result<String, String> {
            let c_op = CString::new(op_json).map_err(|_| "op_json 含空字节")?;
            let call_fn: Symbol<
                unsafe extern "C" fn(
                    *mut NodestoneClient,
                    *const c_char,
                    ProgressCb,
                    LogCb,
                    *mut c_void,
                    *mut NodestoneCancel,
                    *mut *mut c_char,
                ) -> i32,
            > = unsafe {
                self.lib
                    .get(b"nodestone_client_call\0")
                    .map_err(|e| format!("缺少符号 nodestone_client_call：{e}"))?
            };
            let mut out_ptr: *mut c_char = ptr::null_mut();
            let rc = unsafe {
                call_fn(
                    handle,
                    c_op.as_ptr(),
                    progress_cb,
                    log_cb,
                    user,
                    cancel,
                    &mut out_ptr,
                )
            };
            let out_str = if !out_ptr.is_null() {
                let s = unsafe { CStr::from_ptr(out_ptr) }.to_string_lossy().into_owned();
                self.free_string(out_ptr);
                s
            } else {
                String::new()
            };
            if rc != 0 {
                return Err(if out_str.is_empty() {
                    format!("NodeStone 调用失败（code={rc}）")
                } else {
                    out_str
                });
            }
            Ok(out_str)
        }
    }

    pub fn probe_dir(dir: &Path) -> NodeStoneStatus {
        match LoadedNodeStone::load_from(dir) {
            Ok(loaded) => NodeStoneStatus {
                installed: true,
                loaded: true,
                abi_version: loaded.abi_version().ok(),
                sdk_version: loaded.sdk_version(),
                libtorrent_version: loaded.libtorrent_version(),
                libs_dir: Some(dir.to_string_lossy().into_owned()),
                error: None,
            },
            Err(e) => NodeStoneStatus {
                installed: true,
                loaded: false,
                abi_version: None,
                sdk_version: None,
                libtorrent_version: None,
                libs_dir: Some(dir.to_string_lossy().into_owned()),
                error: Some(e),
            },
        }
    }

    struct ClientSession {
        libs_dir: PathBuf,
        allow_upload: bool,
        lib: LoadedNodeStone,
        handle: *mut NodestoneClient,
    }

    // 所有访问均在 `SESSION` 互斥锁保护下串行执行。
    unsafe impl Send for ClientSession {}

    impl Drop for ClientSession {
        fn drop(&mut self) {
            self.lib.close_client(self.handle);
        }
    }

    static SESSION: std::sync::Mutex<Option<ClientSession>> = std::sync::Mutex::new(None);

    /// 将 Android 系统根证书合并为单个 PEM 文件（仅在不存在或为空时生成）。
    fn ensure_ca_bundle(cache_dir: &Path) -> Option<PathBuf> {
        let out_path = cache_dir.join("ca-bundle.pem");
        if std::fs::metadata(&out_path).map(|m| m.len() > 0).unwrap_or(false) {
            return Some(out_path);
        }
        let Ok(entries) = std::fs::read_dir("/system/etc/security/cacerts") else {
            return None;
        };
        let mut pem = Vec::new();
        for entry in entries.flatten() {
            let p = entry.path();
            if let Ok(bytes) = std::fs::read(&p) {
                if bytes.windows(11).any(|w| w == b"-----BEGIN ") {
                    pem.extend_from_slice(&bytes);
                    if !bytes.ends_with(b"\n") {
                        pem.push(b'\n');
                    }
                }
            }
        }
        if pem.is_empty() {
            return None;
        }
        let _ = std::fs::create_dir_all(cache_dir);
        let tmp = cache_dir.join("ca-bundle.pem.tmp");
        if std::fs::write(&tmp, &pem).is_ok() && std::fs::rename(&tmp, &out_path).is_ok() {
            Some(out_path)
        } else {
            let _ = std::fs::remove_file(&tmp);
            None
        }
    }

    pub fn download_blocking(
        libs_dir: &Path,
        data_dir: &Path,
        url: &str,
        temp_dest: &Path,
        allow_upload: bool,
    ) -> Result<(), String> {
        let cache_dir = data_dir.join("nodestone").join("cache");
        let dl_dir = temp_dest.parent().unwrap_or(data_dir);
        std::fs::create_dir_all(&cache_dir).map_err(|e| format!("创建 NodeStone 缓存目录失败：{e}"))?;
        std::fs::create_dir_all(dl_dir).map_err(|e| format!("创建下载目录失败：{e}"))?;

        let abs_temp = if temp_dest.is_absolute() {
            temp_dest.to_path_buf()
        } else {
            std::env::current_dir()
                .map_err(|e| format!("获取当前目录失败：{e}"))?
                .join(temp_dest)
        };

        let mut guard = SESSION
            .lock()
            .map_err(|_| "NodeStone 会话锁已损坏".to_string())?;
        let need_reopen = match guard.as_ref() {
            Some(s) => s.libs_dir != libs_dir || s.allow_upload != allow_upload,
            None => true,
        };
        if need_reopen {
            // 先释放旧句柄再创建新会话
            *guard = None;
            let lib = LoadedNodeStone::load_from(libs_dir)?;
            let ca = ensure_ca_bundle(&cache_dir);
            let cfg = build_client_config_json(&cache_dir, dl_dir, allow_upload, ca.as_deref());
            let handle = lib.open_client(&cfg)?;
            *guard = Some(ClientSession {
                libs_dir: libs_dir.to_path_buf(),
                allow_upload,
                lib,
                handle,
            });
        }
        let session = guard.as_ref().ok_or("NodeStone 会话未初始化")?;
        let op = build_download_op_json(url, &abs_temp);
        let _ = session.lib.call(session.handle, &op, None, None, ptr::null_mut(), ptr::null_mut())?;
        if !abs_temp.is_file() {
            return Err("NodeStone 调用完成但未产出目标文件".to_string());
        }
        Ok(())
    }
}

/// 尝试使用可选 NodeStone 插件下载单个文件。
///
/// 返回值：
/// - `Ok(None)`：插件未安装/未启用，或当前平台不支持（调用方静默走 HTTP）
/// - `Ok(Some(bytes))`：下载并校验成功，已原子落盘到 `dest`
/// - `Err(msg)`：NodeStone 执行失败（调用方应记录日志并回退 HTTP）
pub async fn try_download_file(
    data_dir: &str,
    url: &str,
    dest: &Path,
    expected_sha1: Option<&str>,
    allow_upload: bool,
) -> Result<Option<u64>, String> {
    let Some(dir) = libs_dir(data_dir) else {
        return Ok(None);
    };
    #[cfg(target_os = "android")]
    {
        if let Some(parent) = dest.parent() {
            let _ = tokio::fs::create_dir_all(parent).await;
        }
        let temp = crate::download_publish::temp_path_for(dest);
        let data_dir_p = PathBuf::from(data_dir);
        let url_s = url.to_string();
        let temp_c = temp.clone();
        let res = tokio::task::spawn_blocking(move || {
            abi::download_blocking(&dir, &data_dir_p, &url_s, &temp_c, allow_upload)
        })
        .await
        .map_err(|e| format!("NodeStone 线程异常：{e}"))?;
        if let Err(e) = res {
            crate::download_publish::cleanup_temp(&temp);
            return Err(e);
        }
        let expected_opt = expected_sha1.map(|s| s.to_string());
        let dest_p = dest.to_path_buf();
        let temp_p = temp.clone();
        tokio::task::spawn_blocking(move || {
            crate::download_publish::publish_temp(&temp_p, &dest_p, None, expected_opt.as_deref())
                .map_err(|e| e.to_string())
        })
        .await
        .map_err(|e| format!("NodeStone 发布线程异常：{e}"))??;
        let bytes = std::fs::metadata(dest).map(|m| m.len()).unwrap_or(0);
        Ok(Some(bytes))
    }
    #[cfg(not(target_os = "android"))]
    {
        let _ = (dir, url, dest, expected_sha1, allow_upload);
        Ok(None)
    }
}

/// 探测 NodeStone 插件可用性（实际做一次 `dlopen` 与 ABI 校验）。
pub fn probe(data_dir: &str) -> NodeStoneStatus {
    let Some(dir) = libs_dir(data_dir) else {
        return NodeStoneStatus::not_installed();
    };
    #[cfg(target_os = "android")]
    {
        abi::probe_dir(&dir)
    }
    #[cfg(not(target_os = "android"))]
    {
        NodeStoneStatus {
            installed: true,
            loaded: false,
            abi_version: None,
            sdk_version: None,
            libtorrent_version: None,
            libs_dir: Some(dir.to_string_lossy().into_owned()),
            error: Some("仅 Android arm64-v8a 支持动态装载 NodeStone 插件".to_string()),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn client_config_disables_seeding_by_default() {
        let cfg = build_client_config_json(
            Path::new("/tmp/ns-cache"),
            Path::new("/tmp/ns-dl"),
            false,
            Some(Path::new("/tmp/ca.pem")),
        );
        let v: serde_json::Value = serde_json::from_str(&cfg).unwrap();
        assert_eq!(v["providers"][0]["namespace"], "minecraft");
        assert_eq!(v["providers"][0]["urls"][0], DEFAULT_COMPASS_URL);
        assert_eq!(v["providers"][0]["keys"][0], DEFAULT_COMPASS_KEY);
        assert_eq!(v["options"]["enable_peers"], true);
        assert_eq!(v["options"]["enable_web_seeds"], true);
        assert_eq!(v["options"]["upload_policy"]["seed_on_metered"], false);
        assert_eq!(v["options"]["upload_policy"]["upload_while_downloading"], false);
        assert_eq!(v["options"]["tls"]["extra_root_certificates"][0], "/tmp/ca.pem");
    }

    #[test]
    fn client_config_allows_upload_when_opted_in() {
        let cfg = build_client_config_json(
            Path::new("/tmp/ns-cache"),
            Path::new("/tmp/ns-dl"),
            true,
            None,
        );
        let v: serde_json::Value = serde_json::from_str(&cfg).unwrap();
        assert_eq!(v["options"]["upload_policy"]["seed_on_metered"], true);
        assert_eq!(v["options"]["upload_policy"]["upload_while_downloading"], true);
        assert!(v["options"].get("tls").is_none());
    }

    #[test]
    fn download_op_uses_download_files_schema() {
        let op = build_download_op_json(
            "https://piston-meta.mojang.com/test.jar",
            Path::new("/tmp/test.jar"),
        );
        let v: serde_json::Value = serde_json::from_str(&op).unwrap();
        assert_eq!(v["op"], "download_files");
        assert_eq!(v["args"]["requests"][0]["nsfid_or_url"], "https://piston-meta.mojang.com/test.jar");
        assert_eq!(v["args"]["requests"][0]["target_path"], "/tmp/test.jar");
    }
}
