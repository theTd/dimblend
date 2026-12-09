# TrainTripWorld 专用服务端启动器决策锁

锁定日期 **2026-12-09**。来源为 `dimblend-server-launcher-1209-decisions.json` 的 `answers.md` 导出。以下七条均已定稿。接口与实现参数见 [DESIGN.md](DESIGN.md)。

| ID | 锁定值 | 原默认项 | 约束 |
| --- | --- | --- | --- |
| `form_factor` | `daemon_web` | 是 | 单 daemon 托管 JVM 并内嵌中文 Web UI。Windows 双击后驻留托盘并自动打开浏览器，关闭网页不影响服务器。Linux 无头运行，使用同一套浏览器界面。 |
| `tech_stack` | `rust_embed` | 否，改选 | Rust 单二进制，以 `rust-embed` 内嵌轻量前端。启动器无需额外运行时，Linux 交付静态 musl 或干净的 glibc 构建。Windows Rust/Cargo `1.99.1`，Linux 走 WSL Ubuntu 或 Docker 构建与测试。 |
| `pack_distribution` | `轻量启动器，但是允许用户拖拽一个本地客户端来避免多余下载` | 否，自填原文 | 默认交付约 10–25 MB 的启动器。可拖拽或选择本地 TrainTripWorld 客户端文件夹或 ZIP，识别 PCL2、HMCL、Prism、`.minecraft/versions/<name>` 与平铺实例。筛出服务端 `mods/` 并去重，导入 `config/`、`defaultconfigs/`、`tacz/`、`moonlight-global-datapacks/`，复用已有 `libraries/` 和 `neoforge-21.1.249-installer.jar`。另支持预制服务端包 ZIP 和更新 ZIP。先探测本机 64 位 Java 21，缺失时补装便携 Temurin JRE 21 至 `runtime/jre21/`，缺 NeoForge 安装器时补下约 7 MB 安装器，两者均提供国内备用源。 |
| `update_channel` | `local_only` | 否，改选 | 只接受本地更新 ZIP 或新版客户端重导入。按 SHA-256 与受管清单做差异，只更新或移除受管的 `mods/`、`config/`、`defaultconfigs/`、`tacz/`，变更前自动创建可回滚快照。保护 `world/`、`server.properties`、`ops.json`、`whitelist.json`、`banned-*.json` 及管理员添加的自定义文件。 |
| `remote_access` | `local_opt_in` | 是 | 默认绑定 `127.0.0.1`，以 Host、Origin 和一次性启动令牌保证本机免密进入。绑定 `0.0.0.0`、其他非回环地址或显式启用 Linux 无头远程模式均强制管理员口令，使用 Argon2id、`HttpOnly; SameSite=Strict` 会话 Cookie 和登录限速。Linux 远程首启在终端打印一次性设置码及面板地址，由浏览器完成设密。 |
| `ops_scope` | `lean_mvp` | 否，改选 | 交付首启向导（EULA、本地导入、Java 21、NeoForge、端口和推荐内存）、启停重启（含保存、等待刷盘、卡住后二次确认强杀、崩溃自动重启开关与熔断）、WebSocket 控制台（命令、检索、中文错误卡）、基础设置表单（含内存和预设 GC）、手动热备或离线备份、停服回档及当前世界预快照、一键诊断 ZIP、本地离线更新。 |
| `repo_location` | `in_dimblend_subproject` | 是 | 项目落在 dimblend 单仓 `server-launcher/`，当前交付在 `E:\misc\dimblend-worktrees\feat-server-launcher`，主仓为 `E:\misc\dimblend`。Cargo 子项目独立于 Gradle 构建。 |

## TrainTripWorld 固定约束

- Minecraft `1.21.1`、NeoForge `21.1.249`、同宿主架构的 64 位 Java `21`，使用生产专服启动目标 `forgeserver`。
- 基础设置表单锁定 `level-type=dimblend\:rotating`、`allow-flight=true`、`max-tick-time=120000`、`spawn-protection=0`。`level-name=world` 作为存档、备份与回档的固定目录契约。EULA 由管理员在首启向导明确同意。
- 导入以 `docs/traintripworld-server-manifest.json` 为基线，同时用 JAR 元数据和依赖检查复核。新版自家 DimBlend 可按受信 modId 匹配并提示哈希变化。已知纯客户端 mod、重复顶层 modId 和客户端存档均在导入管线处理。
- 停服发 `save-all`，再发 `stop` 并等 JVM 完成退出。在线手动备份按 `save-off`、`save-all flush`、归档 `world/`、`save-on` 顺序执行。回档在停服后先备份当前世界。诊断包经脱敏后导出。

## Phase 2，本期范围外

- 定时备份与 cron。
- 玩家、OP、白名单的可视化管理表。
- 单人 `saves/` 拖拽迁档。
- Docker Compose。Docker 构建环境仍用于 Linux 产物验证。
- 电台音频目录 UI。
- 在线发布源、更新订阅和更新 URL 拉取。首装运行依赖补全按 `pack_distribution` 执行。

## 锁定检查

实现阶段新增 `tests/decision_lock.rs`。测试逐行读取本表，断言恰好七个 ID，各自仅出现一次，锁定值和默认标记与 2026-12-09 记录逐字一致。`pack_distribution` 校验完整中文原文。编译配置、运行时枚举与 UI 的可选项继续受 [设计契约](DESIGN.md) 约束。后续有新决策时先更新本锁及其同次验收断言。
