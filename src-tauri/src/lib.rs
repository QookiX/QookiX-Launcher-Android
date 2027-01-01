// 本仓库有不少「能力已实现、但还没接到界面/流程上」的入口：JRE 安装器（`java.rs::install_jre`
// 等着开服时自动补 Java）、旧平台 API 客户端（`modpack.rs` 里自己那套 Modrinth/CurseForge，
// 现在实际走 `browse.rs`）、描述 Mojang 版本清单 schema 的结构体（`models.rs`）、
// 以及一些留作兜底的错误枚举变体。
//
// 它们是**有意保留**的（不是忘了删），所以这里统一放开 dead_code ——
// 之前每次编译 30 多条「never used / never read」纯属噪声，真正的编译错误反而被埋掉了。
// 哪个能力接上线了，就把对应项的 `#[allow(dead_code)]` 去掉（文件内已逐处标注）。
// 未使用的 import / 变量仍然照常报警 —— 那类是真该清掉的。
#![allow(dead_code)]

mod commands;
mod models;
mod settings;
mod instances;
mod version;
mod launch;
mod launch_compat;
mod launch_gen;
mod log_export;
mod mclogs;
mod mcping_srv;
/// GL_VENDOR 品牌串覆盖（F3 里那行 `Display: … (厂商串)`）。
///
/// 只对安卓有效：靠 `dlopen`/`dlsym` 拿渲染器里的 `glGetString`，
/// 桌面端（以及宿主上的单测）没有这条链，整块不参与编译。
#[cfg(target_os = "android")]
mod gl_brand;
mod download;
/// 下载落盘的最后一步：同目录临时文件 + 校验 + 原子替换（H7 修复，单测在文件内）。
mod download_publish;
mod java;
mod accounts;
mod yggdrasil;
mod offline_yggdrasil;
mod mod_meta;
mod offline_uuid;
mod native_cleanup;
mod modpack;
mod modpack_install;
/// ZIP 解压预算（zip bomb 防护，审计 B13）。
mod zip_guard;
mod hangar;
/// 服务端插件/内容的「核心兼容 + 版本选择」纯函数（Hangar/browse 共用，带单测）。
mod server_install_guard;
mod frp;
mod servers;
/// 服务器根目录定位与列表读取（从 `servers` 拆出，Q2 体量棘轮）。
mod server_list;
/// 服务器空闲休眠与唤醒（无人时停服省电，有人连接自动拉起）。
mod sleep;
mod server_process;
mod server_state;
mod server_exit_record;
mod server_files;
/// 服务端玩家管理（OP / 白名单 / 封禁，读 JSON + 走 RCON 改）。
mod server_players;
/// 服务端整目录备份（zip 打到 `backups/`，可恢复、可按份数清理）。
mod server_backup;
/// 服务端崩溃报告汇总（`crash-reports/` + `hs_err_pid*.log`）。
mod server_crash;
mod instance_files;
mod rcon;
mod crash;
mod diagnostics;
/// 投影文件（.litematic / .schem）解析与固定视角体素导出。
mod schematic;
/// 投影预览会话池（最多保留 2 份，按 session_id 取用）。
mod preview_sessions;
/// 从客户端 jar 提取投影材质（图集 + 方块面纹理索引），按版本缓存。
mod schematic_resources;
mod cloud_sync;
mod renderer_health;
mod renderer_probe;
/// 按 MC 版本挑默认渲染器（1.21.x 的 GL4ES 崩溃判断）。
mod renderer_pick;
mod storage;
/// 游戏目录设置（内部 / 应用专属外部 / 自定义）。
mod game_dir;
mod natives;
mod jvm_launcher;
mod loader_install;
mod loader_classpath;
mod terracotta;
mod render_bridge;
// input_bridge 已删除（2026-10-26 审查 B-P1-3）：那 521 行是「Rust 版输入桥」，
// 生产链路一处没接（init/set_ready/pump 全零调用），真实输入走 C 层
// input_bridge_v3.c。留着只会让人以为改了它就能生效。
mod browse;
mod curseforge;
mod mc_import;
mod translate;
mod pins;
mod groups;
mod mirror;
mod mcping;
mod util;
mod launch_log;
mod skins;
mod world_backup;
mod playtime;
mod fsutil;
mod progress;
/// 进程级「状态已变」信号（A2 第一步）。不是状态容器，只是失效通知。
mod app_state;
/// 错误的稳定分类与失败信封（A2 错误契约）。`code` 的定义只在这里。
mod error_code;
/// 插件系统（v1 组件插件；渲染器/驱动/下载器沿用同一套机制）。
mod plugin;
mod plugin_guard;
mod nodestone_bridge;
mod mg_config;
mod version_modify;
mod external_renderer;
mod external_plugins;
mod options_defaults;
mod optifine;
/// 启动器自更新（查 GitHub Release → 下 APK → 交给系统安装器）。
mod updater;
mod updater_version;
/// 控制布局里「按键透传」的读取与修改。
mod controls;
mod control_import;
mod jre_bundled;
/// 按候选链下载（JRE / 更新包 / 插件共用，含镜像冷却与摘要校验）。
mod netdl;
/// 局域网直传同步：安卓端 HTTP 客户端（连桌面端起的 HTTP 服务拉实例）。
mod lan_sync;
mod lan_sync_upload;
/// 拾木空间投影资源（OAuth 授权 + 开放 API），从桌面端移植。
mod shimu;

#[cfg(target_os = "android")]
mod jni_bridge;
mod android_bridge;
mod android_env;
mod log_session;

// 只在 `run()` 里用到，而 `run()` 是 `#[cfg(not(test))]` —— 不加同样的 cfg，
// 编译测试目标时这里会报「unused import」。
// ⚠️ 阶段 4（2026-10-25）：不再启动 Tauri 运行时（App 已无 WebView）。
// 命令走 `TauriBridge.nativeInvoke`，事件走 `onCoreEvent`，
// 进程级初始化在 `jni_bridge::nativeAttach`。
#[cfg(not(test))]
pub fn run() {}

#[cfg(test)]
pub fn run() {}
