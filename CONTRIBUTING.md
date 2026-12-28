# 贡献指南（Contributing）

感谢关注 **QookiX Launcher Android**！项目目前由个人核心维护，欢迎从低风险、高价值的方向开始参与：

## 推荐切入点（无需熟悉全部底层）
1. **兼容性矩阵反馈**：实测不同机型 / SoC / Android 版本 × 渲染器 × Minecraft 版本的运行结果（崩溃请附脱敏后的 `mclo.gs` 链接）。
2. **按键布局与模板**：欢迎向社区布局仓库 [`QookiX-Launcher-Android-Layouts`](https://github.com/QookiX/Qookix-Launcher-Android-Layouts) 投稿通用布局。
3. **文案与翻译**：补齐 `android/app/src/main/res/values/` 与 `values-en/` 中的翻译或错别字。
4. **文档与问题复现**：补充排查步骤、最小复现样例。

## 开发与自检
- **体量闸门**：提交前运行 `node scripts/check-file-size.mjs`（大文件只减不增，新逻辑拆成独立模块）。
- **Rust 测试**：`cd src-tauri && cargo test --lib`
- **Kotlin 编译/单测**：`cd android && ./gradlew :app:testArm64DebugUnitTest`
- **本地打包**：`node scripts/build-android.mjs arm64`（先编译 Rust，再拷 `.so`，最后打 APK）

## 提交规范
- 遵循约定式提交（如 `fix:`、`feat:`、`docs:`、`chore:`）。
- 一次 PR 尽量聚焦一个问题；涉及 UI 改动建议附横屏/竖屏截图。
- **不要**提交密钥、个人路径或未声明来源的第三方二进制/资源；若引入外部依赖或参考，请同步更新 `THIRD_PARTY_NOTICES.md`。
- 本项目主体以 **GPL-3.0** 发布，提交代码即表示同意以相同许可分发。
