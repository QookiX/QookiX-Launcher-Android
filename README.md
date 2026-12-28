<div align="center">

<img src="public/app-icon.png" alt="QookiX Launcher Android" width="112" />

# QookiX Launcher Android

在手机上运行 Minecraft: Java Edition，[QookiX Launcher](https://github.com/weimosheng/QookiX-Launcher) 的安卓端。

[![Build](https://github.com/QookiX/QookiX-Launcher-Android/actions/workflows/release.yml/badge.svg)](https://github.com/QookiX/QookiX-Launcher-Android/actions/workflows/release.yml)
[![Downloads](https://img.shields.io/github/downloads/QookiX/QookiX-Launcher-Android/total)](https://github.com/QookiX/QookiX-Launcher-Android/releases)
[![Stars](https://img.shields.io/github/stars/QookiX/QookiX-Launcher-Android)](https://github.com/QookiX/QookiX-Launcher-Android)
[![License](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/Platform-Android%207.0%2B%20arm64%20%7C%20x86__64-3ddc84.svg)](#下载与安装)

[Releases](https://github.com/QookiX/QookiX-Launcher-Android/releases) · [桌面端](https://github.com/weimosheng/QookiX-Launcher) · [官网](https://www.qookix.cn/)

</div>

目前还是 **Beta** 阶段。建实例、装加载器、进游戏、联机和本地开服这些主流程在真机上已经跑通，遇到问题请在 [Issues](https://github.com/QookiX/QookiX-Launcher-Android/issues) 按[模板](.github/ISSUE_TEMPLATE/bug_report.yml)附上机型、系统版本、渲染器和日志。

## 下载与安装

去 [Releases](https://github.com/QookiX/QookiX-Launcher-Android/releases) 下对应架构的 APK（手机一般选 `arm64`，模拟器可选 `x86_64`），页面附带 `SHA256SUMS.txt` 用来核对文件完整性。

- **系统要求**：Android 7.0（API 24）及以上，支持 `arm64-v8a` 与 `x86_64`
- **运行时与下载**：安装包内置 Java 21 运行时，不用首次进游戏现下 JRE；游戏文件支持 BMCLAPI、MCIM 等镜像，后续可以在应用内直接检查更新

## 能做什么

- **多实例与加载器**：支持原版、Forge、Fabric、Quilt、NeoForge；每个实例可独立覆盖内存、JVM 参数和画面设置，带日志查看与崩溃诊断导出。
- **账号与跨端联动**：支持微软正版（设备码登录，令牌只存本机）、离线账号、外置皮肤站（内置 LittleSkin 预设，也支持自定义 HTTPS 皮肤站），以及 QookiX 账号（两步验证、好友联机房间、桌面端收藏同步）；支持扫码与桌面端局域网同步实例，也可以导入桌面端的 `home.json` 自定义首页。
- **内容与存档管理**：内置 Modrinth 和 CurseForge 搜索安装模组、整合包、光影和资源包（CurseForge 需要在「设置 → 内容服务」里填自己的 API Key）；支持收藏、简介翻译、实例文件管理和世界备份恢复。
- **触控与按键布局**：自带可视化按键编辑器，支持控件组、对齐辅助线、逐角圆角和共享样式表；支持导入 FCL 与 Zalith Launcher 2（ZL2）的布局；游玩与菜单界面自动切层，外接键鼠或手柄时可按设备隐藏触控键，功能键跟随游戏内改键；另外有可拖动抽屉悬浮球和陀螺仪视角。
- **联机与本地开服**：集成陶瓦联机（Terracotta）与 FRP 穿透，支持创建和加入联机房间；可以直接在手机本地开服，带控制台、玩家管理、插件启停、备份和文件编辑。
- **多渲染器切换**：默认 GL4ES，另外提供 MobileGlues 和 Mesa（OSMesa + Zink + Turnip），按机型和游戏版本在设置里切换。

## 从源码构建与发版

界面用 Jetpack Compose + Material 3（Kotlin 2.0.21，Compose BOM 2025.04.01），核心逻辑是 Rust + JNI（`libqookix_lib.so`），游戏内执行层基于 PojavLauncher 改造为独立动态库 `libpojavexec.so`，皮肤页 3D 预览由独立的离屏 WebView 渲染。

本地构建需要 Rust（含 `aarch64-linux-android` / `x86_64-linux-android` target）、Android SDK（compileSdk 36）、Android NDK、JDK 17 和 Node.js 20+。仓库自带 [`scripts/build-android.mjs`](scripts/build-android.mjs)，会自动找 NDK、配置 linker 与 16KB 页对齐参数、编译 Rust、准备并校验内置 Java 21 运行时（来自 `java.rs` 的同一份清单）、同步 `.so` 到 `jniLibs` 再走 Gradle 打包：

```bash
# 编译 arm64 debug APK（离线调试可额外加 --skip-jre）
node scripts/build-android.mjs

# 编译并装到设备
node scripts/build-android.mjs arm64 --install

# 编译 release 包或 x86_64 包
node scripts/build-android.mjs arm64 --release          # 需正式签名；本地验证加 --allow-debug-signing
node scripts/build-android.mjs x86_64
```

`--release` 默认要求提供正式签名环境变量 `QOOKIX_KEYSTORE` / `QOOKIX_KEYSTORE_PASSWORD` / `QOOKIX_KEY_ALIAS` / `QOOKIX_KEY_PASSWORD`；仅本地验证时须显式加 `--allow-debug-signing`（debug 签名 release 包无法覆盖已安装的正式版）。

跑本地测试：

```bash
cd src-tauri && cargo test --lib
cd android && ./gradlew :app:testArm64DebugUnitTest
```

发版时更新 [`CHANGELOG.md`](CHANGELOG.md)，用 `npm run version -- X.Y.Z` 同步版本号，打 `v*` 标签推送即可触发 [GitHub Actions](.github/workflows/release.yml) 构建并发布 `arm64` / `x86_64` APK 与 `SHA256SUMS.txt`。标签发布必须在仓库 Secrets 配好正式签名密钥，缺密钥会直接失败；只有手动触发 `workflow_dispatch` 做构建验证时才会退回 debug 签名。

## 致谢与开源声明

感谢这些同类项目和上游组件提供的参考与基础能力：

- **同类启动器**：[PojavLauncher](https://github.com/PojavLauncherTeam/PojavLauncher)、[Zalith Launcher 2](https://github.com/ZalithLauncher/ZalithLauncher2)、[Fold Craft Launcher](https://github.com/FCL-Team/FoldCraftLauncher)、[PCL2](https://github.com/Hex-Dragon/PCL2)、[HMCL](https://github.com/HMCL-dev/HMCL)、[Axolotl Launcher](https://github.com/Mystic-Stars/Axolotl)、[Minexa](https://github.com/lovehutaocute/Minexa)
- **许可与组件**：本项目主体以 **GPL-3.0** 发布（见 [`LICENSE`](LICENSE)）。来自 PojavLauncher 的部分与 `libpojavexec.so` 遵循 **LGPL-3.0**（见 [`LICENSE-LGPL-3.0.txt`](LICENSE-LGPL-3.0.txt)），以独立动态库形式分发，支持自行替换后重打包；MobileGlues 修改版遵循 **LGPL-2.1**；陶瓦联机（[Terracotta](https://github.com/burningtnt/Terracotta)）与 frpc 均作为独立程序调用。完整组件与逐文件来源见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)。
- **合规说明**：本项目为独立第三方开源软件，与 Mojang、Microsoft、Modrinth、CurseForge 等无隶属关系。启动器不托管任何游戏文件，也不提供绕过正版验证的功能（离线与外置皮肤站登录仅适用于单机、局域网或允许非正版登录的服务器）；微软与外置皮肤站账号令牌仅保存在本机，无广告、无行为埋点/遥测，软件按「原样」提供。

## 联网行为与隐私说明

除游戏下载、版本清单与 Modrinth / CurseForge 等常规只读请求外，仅在用户主动触发对应功能时向外部或 QookiX 服务发送数据：

| 功能 | 上传内容 | 存储位置 | 如何删除 |
|---|---|---|---|
| QookiX 账号与云同步 | 账号信息、用户主动同步的设置/收藏/存档包 | `service.qookix.cn` | 在账号设置退出或联系站方注销/删除 |
| 布局市场投稿与 AI 初审 | 布局 JSON、名称/描述/分类、可选机型与分辨率、绑定的 GitHub 账号 | 投稿记录与审核结果存 `service.qookix.cn`；审核通过并合并后公开于 GitHub 布局仓库 | 「我的投稿」可撤回/删除（服务端留存审核归档）；已合并的布局可在 GitHub 提 Issue/PR 请求移除 |
| AI 崩溃诊断 | 脱敏后的崩溃报告（截断 12 KB）、日志尾部（截断 8 KB）、MC 版本/加载器/内存/模组数 | 发送至 `service.qookix.cn` 转发模型推理 | 仅按次请求使用 |
| 日志一键上传（mclo.gs） | 脱敏后的启动/崩溃日志 | 第三方 `mclo.gs`（生成分享链接） | 按 `mclo.gs` 自身保留策略自动过期 |
| 模组简介翻译 | 待翻译的项目简介文本 | `service.qookix.cn` 翻译缓存 | 仅含公开项目文本，无个人数据 |
| CurseForge 服务 Key 下发 | 已登录的 QookiX 账号令牌（鉴权用） | 仅下发客户端运行时 Key，不落盘个人数据 | 退出 QookiX 账号即可停止 |
| 拾木空间 | 按用户操作调用拾木空间公开/授权接口 | 拾木空间服务端 | 按拾木空间账号策略处理 |
