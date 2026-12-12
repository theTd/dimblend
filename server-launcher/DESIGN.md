# TrainTripWorld 专用服务端启动器架构

**2026-12-09 · Phase 1**。本设计以 [DECISIONS.md](DECISIONS.md) 为决策锁。一个 Rust daemon 托管一个 Minecraft `1.21.1` / NeoForge `21.1.249` 生产专服，Windows 默认使用 Tauri v2 主窗口和常驻托盘。桌面请求和实时事件走当前账户专用的 Windows 命名管道，桌面模式监听 HTTP TCP 端口数为 0。Linux 静态无头二进制和 Windows 显式 HTTP 模式共用内嵌中文页面。HTTP 面板端口和游戏端口独立配置。

## 1. 源码与实物证据

| 检查对象 | 实际观察与实现依据 |
| --- | --- |
| [清单生成脚本](../scripts/build_server_pack_manifest.py) | 从 NeoForge TOML 读顶层及 JarJar modId 和依赖。清单的 `mod_ids` 是递归并集，`source_duplicate_top_level_mod_ids` 与 `closure.duplicate_top_level_mod_ids` 才是顶层重复。依赖静态门只检查必需且 `side != CLIENT` 的提供者，版本范围最终由 FML 验证。 |
| [专服冒烟脚本](../scripts/dedicated_server_smoke.py) | `production_runtime` → `server_args` → `library_args` → `write_argfile` 是移植基准。物理 `Starting minecraft server version 1.21.1`、`Done`、`reload`、rotating 命令、双重 `save-all flush` ACK、`stop`、退出码 0 是集成验收链。`FATAL` 与 `BENIGN_OPTIONAL_MIXIN_WARN` 是错误规则基线。 |
| [嵌入清单](../docs/traintripworld-server-manifest.json) | schema 1，源 203 顶层 JAR。163 `include_server`、26 `exclude_client_only`、5 `needs_verification`、9 `own_dimblend_mods`。暂存 173 顶层与 136 嵌套，623 条必需服务端依赖边，缺失与暂存顶层重复均为 0。`stage=true` 仅 Iron Chests，其余四项暂缓。 |
| `E:\misc\TrainTripWorld`，只读 | 平铺根有 `mods/`（204 个顶层 `.jar`，含中文文件名和非 JAR 子目录）、`config/`、`defaultconfigs/biolith/`、`tacz/`（含枪包 ZIP）、空的 `moonlight-global-datapacks/`、`libraries/`、`PCL/{config.json,Setup.ini}`，以及 `versions/{1.21.1,neoforge-21.1.249}/`。根 `TrainTripWorld_1.21.1-NeoForge_21.1.249.json` 声明 `forgeclient`、Java 21、FML 4.0.44、144 条客户端 libraries。九个自家 JAR 文件名与快照一致但哈希全异，新出现 `dimblend_antimoire-0.3.4.jar` 的 NeoForge 元数据明确标记客户端用途。 |
| 同目录 NeoForge 安装器及缓存，只读 | 安装器 6,972,110 B，SHA-256 `d88b448eab73cd65bdf1720844a4828262de30a15fc71bd04dd81acc61c5399a`。安装器两组 JSON 共 117 条 Maven artifact 记录在客户端 `libraries/` 有同路径候选，尚须验证字节与重复坐标。缓存有 NeoForge `client.jar` 和 `universal.jar`，缺 `libraries/net/minecraft/server/1.21.1/server-1.21.1.jar` 和 NeoForge `server.jar`。安装器字节码证实会先查原版 server JAR 目标路径，再取版本信息和下载，随后处理 Maven libraries 与 server processors。原版客户端 JAR 与补丁产物各自有独立用途。 |

## 2. Cargo、交付及文件边界

Rust edition 2024，Cargo resolver 3，`rust-toolchain.toml` 和 `package.rust-version` 为 `1.99.1`。以下为首版直接依赖 pin，版本前加 `=`，提交 `Cargo.lock`，发布构建始终 `--locked`。无注明处使用默认 feature。

| 用途 | crate、版本与 feature |
| --- | --- |
| 异步、HTTP、WS | `tokio=1.53.3`（`rt-multi-thread,macros,net,process,io-util,fs,sync,time,signal`），`axum=0.8.9`（关默认，开 `http1,json,ws,tokio,query`），`axum-server=0.8.0`（`tls-rustls-no-provider`），`futures-util=0.3.34`，`rust-embed=8.9.0`（`debug-embed`）。 |
| 下载与 TLS | `reqwest=0.12.28`（关默认，开 `rustls-tls-webpki-roots-no-provider,json,stream`），`rustls=0.23.40`（关默认，开 `std,ring,tls12`），`rcgen=0.14.7`（关默认，开 `ring,pem`）。程序入口只安装一次 rustls ring provider，HTTPS 服务和出站客户端共用。TLS 层用 Rust rustls，ring 的编译期 C/汇编与 Rust 链接入产物，运行时无需 OpenSSL 或其动态库。 |
| 模型与文件 | `serde=1.0.229`（`derive`），`serde_json=1.0.154`，`toml=0.9.8`，`sha2=0.10.9`，`sha1=0.10.7`（仅上游 Maven/Mojang 校验），`zip=6.0.0`（关默认，开 `deflate-flate2`），`flate2=1.1.10`（关默认，开 `rust_backend`），`tar=0.4.44`，`unicode-normalization=0.1.26`，`unicode-casefold=0.2.0`，`tempfile=3.27.0`，`directories=6.0.0`，`sysinfo=0.37.2`（关默认，开 `system,disk`）。 |
| CLI、错误、会话 | `clap=4.5.51`（`derive`），`thiserror=2.0.21`，`regex=1.13.1`，`argon2=0.5.3`，`rand=0.9.5`（`OsRng`），`base64=0.22.1`，`subtle=2.6.1`，`uuid=1.28.0`（`v4,serde`），`tracing=0.1.44`，`tracing-subscriber=0.3.22`。 |
| 目标专属 | `tauri` v2（`tray-icon`、`custom-protocol`）、`rfd` 和 `windows-sys` 仅在 Windows 依赖表，`tauri-build` v2 仅在 Windows 构建依赖表。Unix 仅按需依赖 `libc`。Windows 桌面使用系统 WebView2。Linux 无头二进制依赖图不含 Tauri、WebKitGTK 或桌面工具包。 |
| 路由与测试 | `tower=0.5.3`（`util`）提供本机 RPC 的 `ServiceExt::oneshot`。测试使用 `http-body-util=0.1.5` 和 Tokio `test-util`。 |

构建使用 `rustc/cargo 1.99.1`，依赖版本写入 `Cargo.lock`。桌面自定义协议直接映射 `web-ui/` 到 `http://tauri.localhost/`，CSP 允许本地资源和 Tauri IPC。

交付 `traintripworld-server-launcher.exe`（x64 MSVC，静态 CRT）及 `traintripworld-server-launcher`（x64 Linux，首选静态 musl，glibc 作为服务器环境兼容产物）。静态 launcher 可在 glibc Linux 执行官方 glibc JRE，真正 musl 宿主探测现有 Java 或取 Temurin Alpine JRE。Windows 原生窗口由 Tauri v2 承载，系统托盘、文件对话框和外部链接使用系统能力。Windows release 使用 GUI 子系统，显式 CLI 参数附加已有的父控制台。内嵌文件限 `web-ui/` 和发行所需的清单，发行 `--release` 设 `lto="thin"`、`strip="symbols"`、`codegen-units=1`，产物按约 10–25 MB 目标验收。构建不涉及 Gradle 或前端编译工具。

```text
server-launcher/
  Cargo.toml  Cargo.lock  rust-toolchain.toml   # 集成者
  DECISIONS.md  DESIGN.md
  src/main.rs  src/lib.rs  src/app.rs            # 集成者组装依赖、CLI、IPC、命令队列
  src/core/{mod,config,properties,manifest,guardrails,txn,paths}.rs
  src/importer/{mod,client,zip,filters,plan,update,neoforge,java,jvm_args,download}.rs
  src/process/{mod,supervisor,platform,console,errors,backup,diag}.rs
  src/web/{mod,http,ws,auth,assets,socket_transport,tray_win,headless}.rs
  contracts/{runtime-lock,error-rules}.json     # 分别由 importer、process 拥有
  web-ui/{index.html,css/{tokens,base,components,screens}.css,js/}
  assets/tray.ico                              # Windows 托盘编入资源
  tests/{decision_lock,import_contract,process_contract,http_contract,real_pack}.rs
```

Worker 边界按以上目录。`core` 提供 `DataPaths`、`LauncherConfig`、`ManagedManifest`、`Properties`、`Guardrails` 和文件事务。`importer` 提供 `plan/put_file/inspect/apply/cancel` 与 `prepare_runtime`，只通过 core 写受管状态。`process` 提供 `start/stop/restart/force/command/backup/rollback/export_diag` 和日志读取。`web` 管 HTTP、鉴权、事件编码和托盘协调，UI 以 §6 为唯一协议。`app.rs` 负责所有权组装和操作互斥，核心类型不引用上层模块。核心对外失败携带 `code/message_zh/details`，由 web 映射状态码。`tests/real_pack.rs` 和总 Cargo 配置由集成者负责，其余测试归同名领域。`rust-embed` 用 `web-ui/`，基线清单用 `include_bytes!` 引用 `../docs/traintripworld-server-manifest.json` 的仓库原件（相对宏所在源码计算）。

```text
data-dir/
  launcher.toml  managed-manifest.json  launcher.lock
  runtime/jre21/                       # 便携 JRE
  runtime/installers/neoforge-21.1.249-installer.jar
  runtime/https/{cert.pem,key.pem}      # 远程启用时生成或导入
  server/
    mods/  config/  defaultconfigs/  tacz/  moonlight-global-datapacks/
    libraries/  world/  logs/  crash-reports/
    server.properties  eula.txt  server.args  legacy-classpath.txt
  backups/{world,updates}/             # UUID.zip 与同名 .json，含索引与哈希
  staging/{imports,downloads,journal,diagnostics}/
  logs/launcher.log                    # daemon 日志，有限轮转
```

Windows 数据目录按 `--data-dir`、`TTW_SERVER_DATA_DIR`、`%LOCALAPPDATA%\TrainTripWorld\launcher-location.toml` 的顺序解析。位置文件以原子替换写入 `schema_version = 1` 和绝对 DOS 路径 `data_dir`，读取拒绝重解析点。损坏或无法读取时报错并指明文件。三项均缺省时，桌面在初始化后端前通过 rfd 要求选择目录。依据 `GetLogicalDrives` 和 `GetDriveTypeW` 列出固定盘余量与容量，推荐非 C 固定盘中余量最大的 `TrainTripWorldServer` 文件夹，仅有 C 盘时推荐 `%LOCALAPPDATA%\TrainTripWorld\ServerLauncher`。选址要求固定盘支持文件权限，拒绝设备路径、verbatim 路径、重解析点、已识别的客户端目录及与 CLI 导入来源重叠。可用空间少于 5 GiB 禁止选址，少于 8 GiB 需确认。Windows 无头首启应传 `--data-dir` 或预先保存位置。Linux 默认使用 XDG 数据目录下的 `traintripworld-server-launcher`，可用 `--data-dir` 覆盖。 启动时持有 `File::try_lock` 文件独占锁，恢复事务日志后清除 `staging/imports/` 内遗留的普通目录及 staging 下已知位置的 Temurin 临时归档，然后开放写操作。运行目录和 staging 同文件系统，文件写入先写同目录 `.part`、同步再替换，目录改动有同卷 journal。Windows 部署用 OS 原子替换和当前账户 DACL，Linux 使用用户私有目录及 `0600` 文件。锁文件 PID 仅用于诊断。`launcher.toml` schema 1 固定含 `[web]` 的 `mode,bind,port,public_origin,password_phc`、`[server]` 的 `java_path,ram_mib,auto_restart`，与顶层 `schema_version,setup_complete,revision`。可空项在 TOML 缺省，PHC 和证书私钥无 API 读口。HTTP 模式的默认面板 `127.0.0.1:8787`，端口占用给出冲突并允许 `--port` 覆盖。运行依赖与子进程均使用选定数据目录，客户端输入只读。

CLI 形式 `traintripworld-server-launcher [--data-dir PATH] [--remote] [--bind IP] [--port PORT] [--public-origin ORIGIN] [--tls-cert PATH --tls-key PATH] [--no-tray] [--import PATH | PATH | --reset-password]`，`--import` 和位置参数等价且只接一个路径。回环之外的 bind 或明确远程 origin 一律启用远程口令模式。未指定远程 origin 时，精确 IP bind 使用 `https://<ip>:<port>`，通配 bind 允许 CLI 按所选本机网卡列出实际可用 IP origin，单次 daemon 固定一个显式 `--public-origin` 或按 IPv4 接口地址排序在首启选定的首个非回环地址。配置的 `host:port` 与监听套接字独立，支持映射域名。路径按启动调用者当前目录解释。同数据目录二次执行经当前账户专用 Windows 命名管道或 Linux `0600` Unix socket 投递 `focus` / `import`。桌面实例收到请求后显示、取消最小化并聚焦主窗口，导入文件归属桌面会话。Windows 桌面进程启动时持有固定名称 `Local\TrainTripWorldServerLauncherSingleInstance` 的命名互斥体，Windows 登录会话内的第二个桌面实例尝试通过现有数据目录的管道激活原窗口，否则给出已有实例提示。HTTP 实例通过返回值提供面板入口。密码重置见 §7。

Windows 参数 `--no-tray`、`--remote`、`--bind` 进入无头 HTTP/HTTPS 模式。桌面窗口为 1160×780，最小 860×600，居中，图标来自 `assets/tray.ico`。托盘显示启动器与专用服状态、数据目录、Java 路径及最近探测版本、异常详情、日志目录和重试入口。「更换数据目录…」要求停服及无互斥作业。如果旧位置已配置或有存档，先提示手工复制，可打开原目录或选择新位置。切换只写位置文件，保留旧数据，关闭旧后端和窗口并释放互斥体后启动新进程。首次和搬迁共用同一选址校验。关窗仅隐藏窗口。托盘退出走 §8.1 停服流程，停服卡住时保留主窗口。原生拖放和选择器将本机路径交给导入计划，诊断包通过原生保存窗口流式写入所选文件。

桌面 RPC 使用独立的当前账户命名管道 `traintripworld-server-launcher-<hash>-rpc`，Unix 适配器使用 `runtime/rpc.sock`（`0600`）。请求元数据、响应元数据和事件均以大端 32 位长度加 JSON 编码。上传携带声明长度的原始字节，下载使用长度分帧的原始字节。接收方按会话注入仅由本机 socket 适配器可构造的请求扩展，并以 Axum `Router::oneshot` 调用与 HTTP 相同的路由和校验。桌面事件按 Hello、游标重放、实时事件顺序通过 Tauri Channel 发送。浏览器仍使用 HTTP 请求屏障和 WebSocket 子协议 `ttw.v1`。


## 3. 导入识别、过滤与浏览器预检

### 3.1 输入与根目录

统一输入 `LocalTree | LocalZip | UploadedZip | BrowserFiles`。拖到 EXE、`--import`、回环页面粘贴路径和 Windows 原生选择器接宿主文件夹或 ZIP，原生选择器取消不建计划。Linux 无头从 CLI 接宿主路径。HTTP 远程输入可用浏览器上传 ZIP 或文件夹。已存在的专服目录也可打包成 §3.3 发行 ZIP 导入。对 ZIP 先读取中央目录再按任务解压。HTTP 的 ZIP 上传通过字节流写私有 staging，正文按块处理和累计计数。

根目录候选只从声明入口生成。以 `S` 为所选位置，ZIP 解包清单允许额外一层纯包装目录。`S`、`S/.minecraft`、`S/minecraft`、`S/versions/<name>`、`S/.minecraft/versions/<name>` 和 `S/instances/<name>/{minecraft,.minecraft}` 是候选。若用户直接点选 `versions/<name>`，用该目录作为 `S`。PCL2 版本隔离和 HMCL 独立游戏目录走 `versions/<name>`，共享游戏目录走 `.minecraft`。Prism 实例优先 `minecraft/`，也支持 `.minecraft/`。只接受该根直属 `mods/` 有至少一个匹配基线自家 mod 的 JAR，或浏览器预检中具候选文件名及相应版本标记。后端最终用元数据重判。版本标记取根同名 JSON、`versions/*/*.json` 尾部所列 `--fml.mcVersion` / `--fml.neoForgeVersion`、Prism `mmc-pack.json` 的 `net.minecraft` / `net.neoforged` 或已确认的 mod 闭包。`PCL/` 只是 hint，不解析登录态。显式识别到其他版本则报 `PACK_VERSION`。唯一有效根直接选。多个有效根把排序候选及来源返回给用户，通过 `root` 重新试算，禁止跨实例合并 `mods/` 或配置。只见 `saves/` 的目录无效。

从选中根取直属 `mods/*.jar`（大小写不敏感扩展名）及递归 `config/`、`defaultconfigs/`、`tacz/`，首装同时复制 `moonlight-global-datapacks/`（可为空）。以选中根 → 其直接拥有此实例的 `.minecraft`/游戏根 → 同一 Prism 安装根的 `libraries/` 作为库查找顺序，只接受必要坐标。具体地，`<game>/versions/<name>` 走 `<game>/libraries`，`<Prism>/instances/<name>/minecraft` 走 `<Prism>/libraries`，入口是 `.minecraft` 的同级外壳时还查 `<shell>/libraries`。安装器用相同根顺序查 `neoforge-21.1.249-installer.jar`，再查对应 `libraries/net/neoforged/neoforge/21.1.249/`。浏览器只能列出用户选中的文件。库目录在选择范围外时页面提示可重选含库的上层目录、添加同客户端的 `libraries/` 目录或在宿主用本地路径导入。额外浏览器库目录作为单独来源挂载到虚拟 `libraries/`，只用于库匹配。保留选中根的必要目录结构，丢弃 `saves/`、`screenshots/`、`logs/`、`shaderpacks/`、`resourcepacks/`、`assets/`、`PCL/` 等输入路径。

### 3.2 客户端 JAR 规则

按以下顺序运行，所有最终写入的 JAR 都重新在 staging 中读元数据。基线 SHA-256 十六进制小写，文件名比较用 §5 通用路径键。

1. 从 `META-INF/neoforge.mods.toml` 优先、`META-INF/mods.toml` 次选解析顶层 ID 和依赖；沿 `META-INF/jarjar/metadata.json` 递归获取嵌套 ID 和依赖，最大深度 8、每个顶层 JAR 至多 256 个嵌套项、单个元数据项 2 MiB、该 JAR 解开的嵌套数据累计 512 MiB。JarJar 内容留在所属 JAR 内。损坏或歧义报 `JAR_METADATA`，仅有 Fabric metadata 或无适用 mod 元数据的输入列为跳过或待核验，闭包据实检查。
2. 按 `exclude_client_only` 的基线文件名、哈希或客户端专属 ID 排除 JAR。通过 ID 匹配时只看待导入 JAR 的顶层 ID，服务端基线条目也提供的 ID 视为共享库。明确的客户端环境声明和 `dimblend_antimoire` 仍触发硬排除。仅有 `displayTest=IGNORE_ALL_VERSION`、CLIENT 依赖或一个 client mixin 时只产生提示。
3. 对 `own_dimblend_mods` 以九个已知顶层 `mod_id` 为权威。允许 `dimblend-`、`dimblend_` 或相应模块前缀定位更名 JAR（先剥离可选中文显示名前缀），最终需要命中九个受管顶层 ID 中的一项。新哈希产生 `MOD_HASH_CHANGED` 并进入可确认列表，九项均必需。`dimblend_antimoire` 仍走硬排除。`needs_verification` 的 `stage=false` 依基线名或对应 modId 跳过，`stage=true` 的 Iron Chests 进暂存并显示清单警告。`include_server` 优先匹配精确 SHA-256。对哈希变化的客户端第三方 JAR，仅在与基线同文件名、当前至少一个实际顶层 ID 位于该条目的 `mod_ids` 且所有顶层 ID 通过安全网时列为待确认，附实际顶层 ID 和哈希变更警告。清单中的递归 ID 并集不独立用于推断改名的第三方身份；首装/更新发行 ZIP 可声明新的第三方版本，仍跑安全网与闭包。客户端未识别第三方默认跳过，显式告知并检查缺依赖。
4. 去掉 SHA 相同的输入副本。每个重叠顶层 ID 组，内容不同则按「用户在计划选择的合法候选 → 基线 SHA 精确匹配 → 仅一个受管候选」确定；仍并列返回 `DUPLICATE_MOD_ID` 并让用户选保留项，禁止按文件名猜版本。选择后重跑整个多 ID 冲突图及依赖闭包，任何顶层 ID 最多一个。更新时保留下来的管理员 JAR 也参与冲突与闭包，若冲突报阻塞并列出路径，保持管理员文件原样。只按提供者 ID 检查所有 `required` / `mandatory` 且非 CLIENT 的边（含 JarJar），Minecraft/NeoForge 作为内建提供者。FML 启动仍需验证版本范围与 JarJar 选择，保留 Iron Chests 兼容别名提示。

### 3.3 ZIP 与浏览器两阶段上传

客户端 ZIP 与目录走同一根和过滤流程。预制服务端包 ZIP、更新 ZIP 以根 `ttw-pack.json` 显式声明，允许一层纯包装目录。格式 `{schema_version:1,kind:"server_pack"|"update_pack",platform:{minecraft:"1.21.1",neoforge:"21.1.249"},scope:string[],files:[{path,sha256,size_bytes}],remove:string[]}`。所有声明文件必须存在且逐个验哈希。初装 `server_pack` 的 scope 含四个受管目录，可含 `moonlight-global-datapacks`、`libraries` 和固定安装器文件；`remove=[]`。运行时产物仍按 §4 校验。`update_pack` 的 `scope` 是 §5 四目录非空子集，`files` 指明增改，`remove` 显式列退役路径，二者互斥；未列路径保留。清单外输入条目忽略并提示，恶意路径在读目录阶段拒绝整包。空目录可由 `scope` 声明。普通 ZIP 可识别成客户端，无 `ttw-pack.json` 的专服 ZIP 用有 NeoForge 生产 args 且能通过客户端根规则的兼容模式导入。

浏览器 `webkitdirectory` 与 `webkitGetAsEntry` 产生相对路径清单，目录 drop 必须读尽每次批量返回直到空组。`import.js` 先裁掉永不使用的路径段，只枚举文件名、大小、mtime、必要的版本提示和 JAR 元数据提示。JAR preflight 从 `File.slice` 定位 ZIP 尾部和中央目录，对目标 TOML/Fabric JSON 使用 Stored 或 `DecompressionStream('deflate-raw')` 提取小块，累计限制见 §6。浏览器预检失败的 JAR 返回 `unreadable`，由服务端请求仅上传可能需要的基线候选或提示用 ZIP/本地路径完成识别，不能静默当作已接受。清单中的 JAR 名称/客户端标志用于跳过服务端已知排除项。浏览器只 PUT `/api/import/plan` 列出的文件，`saves/` 等目录和确定排除的客户端 JAR 零文件字节上传。初装库清单用嵌入的固定版本 Maven recipe 选择所需坐标；相同数据目录已验证的 blob 可用 SHA-256 跳过。收到文件后服务端以自己的读取结果覆盖浏览器提示，复核根识别、文件类型、哈希、实际退出路径和完整闭包，输出权威 diff。计划本身无 server 写入权限。

## 4. Java 与 NeoForge 运行时

1. Java 探测顺序为显式 `java_path`、已安装的 `runtime/jre21/bin/java[.exe]`、`JAVA_HOME/bin/java`、系统 PATH、Windows `%ProgramFiles%/Java/jdk-21/bin/java.exe` 及 Eclipse Adoptium 安装目录、Linux `/usr/lib/jvm` 的 Java 21 候选。去掉 `JAVA_HOME` 和各 PATH 项的外层双引号。配置路径优先，已消失时回退到自动发现，存在但验证失败时提示重新检测。每个候选探测 30 秒，超时最多再试一次，执行 `-XshowSettings:properties -version`，须进程成功且 `java.specification.version=21`、`sun.arch.data.model=64`、`os.arch` 为宿主 x86-64 的别名。`CLASSPATH`、`MOD_CLASSES`、`JAVA_TOOL_OPTIONS`、`JDK_JAVA_OPTIONS`、`_JAVA_OPTIONS` 从安装器、探测与 server 子环境剥离。首装持久化实际解析的 Java 路径，本机设置可停服重新检测并保存。两条首装接口均先验证主机堆策略以及至少 1 GiB 工作空间加磁盘预留，其中准备接口验证最低堆值，首装提交验证选定堆值。后续每项下载和提交仍核对其所需空间。
2. 缺 Java 时安装便携 Temurin。发行的 `contracts/runtime-lock.json` 嵌入 NeoForge 安装器 recipe、原版 server JAR 及映射的官方 URL/哈希和平台化 Temurin GA 21 JRE release `{url,sha256,size_bytes}`，由发行者从官方元数据生成并随发行验证。本期可用 Temurin `jdk-21.0.13.1+2` 发布资产，分别选 `jre_x64_windows_hotspot` ZIP、`jre_x64_linux_hotspot` TAR.GZ、`jre_x64_alpine-linux_hotspot` TAR.GZ。依次尝试官方资产 URL 和 `https://ghfast.top/<官方 GitHub 资产 URL>` 国内下载备用入口。镜像字节与嵌入的官方 SHA-256 一致才可用。余量预检后下载至 staging，流式验长度、哈希，安全解档并对提取的二进制跑步骤 1，成功后原子迁入 `runtime/jre21/`。首装修复可重试；本地更新流程不触发运行时联网。来源为 [Adoptium 发布资产](https://github.com/adoptium/temurin21-binaries/releases) 与 [GitHub Release 下载镜像规则](https://doc.oplist.org/guide/drivers/github_releases)。
3. 初装以 `staging/imports/<id>/install/server/` 为隔离安装目标。先查已经验证的运行时和本地输入安装器；本地安装器必须命中 §1 SHA-256，坏件不执行。否则依次取 `https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.249/neoforge-21.1.249-installer.jar`、`https://bmclapi2.bangbang93.com/maven/net/neoforged/neoforge/21.1.249/neoforge-21.1.249-installer.jar`，都比对同一固定哈希。官方摘要随发行锁编入，首次构建用源码证据和官方摘要交叉验证。来源为 [NeoForge Maven](https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.249/) 与 [BMCLAPI Maven 映射](https://bmclapidoc.bangbang93.com/)。
4. 从受信安装器 `install_profile.json`、`version.json`、`data/{win,unix}_args.txt` 生成 server 侧必需 artifact 路径到期望哈希的映射，交叉校验发行 recipe。取 `server` 或双侧 processors 所需及两个 JSON 对应的适用 Maven 条目，跳过仅客户端 classifier 与 natives。优先复用 staging/既有可信缓存 → 本地输入 `libraries/` → 安装器内 `maven/`，以精确 Maven 路径和上游校验和选取。先填安装目标的 `server/libraries/`。外部来源使用 copy，受 daemon 独占且不可变的已验证 cache 可 hardlink，任何安装器可能覆盖的文件用 copy，避免经硬链回写客户端。补齐缺失 SHA-1/size 可核的常规 Maven 制品、Mojang 官方 server JAR（准确落点 `libraries/net/minecraft/server/1.21.1/server-1.21.1.jar`）及 server mappings。客户端的 `versions/1.21.1/1.21.1.jar` 不能充当 server JAR。预制 ZIP 内的生成产物只有在发行锁给出对应可信哈希时才可复用；否则由安装器生成，弃置其提供的 args。所有下载基于内置 URL 映射，缓存或清单提供的 URL 不参与解析。镜像 fallback 校验与官方相同。计量 `reused_files/reused_bytes/downloaded_bytes` 只记录实际完成的 cache 命中和网络流量。
5. 运行 Java 进程参数向量 `["-Djava.awt.headless=true","-Duser.home=<private_staging_home>","-jar",installer_abs,"--installServer",staged_server_abs,"--offline"]`，安装器工作目录位于 staging，`user.home` 指向 launcher 创建的私有临时目录。确认 server starter shim 未启用；JVM 只需要 production args。120 秒无进展或总计 15 分钟超时可终止 **安装任务子进程树** 并重试，游戏服不在这一策略内。将 stdout/stderr 逐行写 installer 作业流。缺少已知输入时在当前首装任务定点补齐并再运行，离线模式可用性与所需 artifact 清单必须由 §9 验证。审查 pinned 安装器的 server processors 后，优先让它完全离线处理；若存在必须在线的官方初始化请求，以固定官方地址单独预取并复验，不能把未受 launcher 计量的 installer 网络当作零下载。完整且已验证的预制生产安装和合格 Java 已存在时跳过安装器。全部运行时校验成功后以首装文件事务发布整个所需运行时子集与安装器缓存。缓存齐备时要求零下载，当前客户端快照只会少量补齐服务端专有输入，以实际计量为准。
6. 校验生成的 `libraries/net/neoforged/neoforge/21.1.249/{win_args.txt,unix_args.txt}` 平台对应项与安装器模板。Java argfile tokenizer 处理 ASCII 空白、单双引号、注释、转义和续行，测试覆盖已锁定模板。复用现有脚本口径验证主类 `cpw.mods.bootstraplauncher.BootstrapLauncher`、`forgeserver`、`21.1.249/4.0.44/1.21.1/20240808.144430`；重写 `-p` 的模块路径（Windows `;`，Linux `:`），从 `-DlegacyClassPath` 拆出 `legacy-classpath.txt`，重建 `-DignoreList`（模块 basenames）及 `-DlibraryDirectory`。验证每项留在受管 `libraries`，并存在 `server-1.21.1-20240808.144430-{srg,extra}.jar` 和 `neoforge-21.1.249-{server,universal}.jar`。使用相对 `server/` 工作目录的 `/` 路径避免数据目录迁移破坏。`server.args` 由 Java 原生 argfile 编码逐 token 加引号并转义字面 `\` 和 `"`，拒绝 NUL/换行，不调用系统 shell。前置内存/GC 参数和 `-Djava.awt.headless=true -Dterminal.jline=false -Dterminal.ansi=false -Dfile.encoding=UTF-8 -Duser.language=en -Duser.country=US`，末尾 `nogui`。以 `java @server.args` 方式启动。每次启动按当前配置重写 argfile，永不执行输入自带 `run.bat` / `run.sh`。

## 5. 路径、受管更新和设置

**文件边界。** ZIP/TAR 与浏览器相对路径只接受 UTF-8 普通文件和目录。拒绝绝对路径、`..`、反斜线、NUL、Windows 盘符/ADS、设备名、尾随点空格和链接/重解析点，统一 NFC 与 Unicode 大小写折叠作为冲突键，保留原始可见拼写。源目录无跟随打开，输入及目标每层都拒绝链接和 reparse，采用相对已验证目录句柄逐层打开并检查文件身份，Windows 再检查目标卷的原生命名冲突，通用处理同时用于 ZIP、热备归档和回档。ZIP/TAR 计数、CRC/长度、空间校验覆盖流式展开；客户端归档限制 16 GiB 下载、32 GiB 总展开、200,000 项、单项 4 GiB。受信 JRE TAR 可保留经检查、仅指向提取树内部的相对链接（全部延迟创建），客户端及备份归档禁用链接。上传、展开和备份预检保留 `min(max(1 GiB, 5% 文件系统容量), 4 GiB)`，设备满或空间不足可清掉该任务的 `.part` 并重试。数据目录和导入来源禁止重叠，案件归档以 UUID 定位。

`managed-manifest.json` 结构 `{schema_version:1,revision:u64,platform:{minecraft,neoforge},files:[{path,sha256,size_bytes,mod_ids:string[]}],last_update_id:UUID|null}`，按规范路径排序。仅四个目录进入此清单。首装只创建不存在的受管文件，并在已有目标冲突时报错。所有离线更新只在无 JVM 的 `stopped` 或 `crash_locked` 提交。客户端重导入用根下实际存在且完整枚举的受管目录作替换快照，缺目录保留；制品式更新 ZIP 只影响列出的项。错版本、留下缺依赖、候选冲突或文件冲突时整单阻塞并显示差异。移除某个基线 JAR 由显式 `remove` 或完整快照的缺失决定，未知/丢弃 JAR 若会导致旧同 ID 受管项被误删则视为冲突。`moonlight-global-datapacks/` 仅首装导入；运行时库和安装器、Java、`world/`、`server.properties`、`eula.txt`、`ops.json`、`whitelist.json`、`banned-*.json` 及未受管文件从更新事务范围排除。

差异按 `old SHA-256`、实际 `disk SHA-256`、`new SHA-256` 三方比较。相同文件 `keep`，新路径空闲 `add`，旧清单内且磁盘内容等于旧哈希才可 `replace/remove`。目标已有未受管文件，即便同哈希也保持其归属，标为冲突或保持不纳管。已被管理员改动或删除的受管项若会被变更标记 `conflict`，完整保留现场；目标下额外的管理员文件和目录保留。以 manifest revision 加文件基线哈希绑定方案。用户看过权威 diff 才可提交，提交前持全局 operation lock 并重算所有碰撞和依赖。快照先在 `backups/updates/<id>.zip` 持久化，内含旧 manifest、受影响文件原字节及每个新增目标的缺席记录。随后的事务 log 写入原值、目标值和阶段；逐文件替换并校验，最后原子发布新 manifest 和已提交标志。启动恢复在只读 API 可访问前完成，未提交事务恢复原文件，已提交事务清除过期清理记录。恢复失败进入 `recovery_required`，阻塞启动和写操作，仍允许诊断。手动更新回滚仅针对 `last_update_id` 指向的直接前一版，复核现有受管哈希与管理员碰撞，再创建反向安全快照并恢复清单及文件，生成单调递增的新 revision，`last_update_id` 指向本次反向快照，可安全撤销。更新回滚始终逐文件处理，保留管理员自定义文件。

基础设置仅暴露 §6 `Config` 字段。游戏 `server-port=25565`（1–65535），`motd=TrainTripWorld`（UTF-8 ≤256 字节，禁止控制字符）、`max-players=20`（1–100）、`view-distance=8`（2–16）、`simulation-distance=6`（2–12）、`difficulty=normal`（`peaceful/easy/normal/hard`）、`online-mode=true`。`server-ip` 首装默认空，Java 并行探测端口时依据实际绑定。表单将 `world` 与四条锁定规则固定写入，使用 Java Properties 解析与转义，保持未知键和注释，例如 `level-type=dimblend\:rotating`。若管理员手工改了运行保护项，启动报 `GUARDRAIL` 并在配置页提供「应用锁定值」保存动作，防止打开错误世界。常规设置保存运行中也可做，返回 `restart_required=true`，当前子进程按启动快照运行。配置文件与 Properties 跨文件提交用相同 journal。EULA 认领仅在向导最终提交并校验 `eula_accepted:true` 后写 `eula=true`；更新与回档不改此值。

内存计算用有效物理或 cgroup 上限 `T`、有效可用内存 `A`（MiB）。`base=max(2048,ceil(T/4))`，`max_mib=floor_256(max(0,T-base))`。`available_allowance_mib=floor_256(max(0,A-1024))`。滑块下限 4096 MiB、步长 256 MiB。若上限低于下限，推荐值为空，向导禁用提交，后端返回 `RAM_INSUFFICIENT`。其他情况下推荐 `min(max_mib,clamp(available_allowance_mib,4096,8192))`。所选值低于 6144 MiB 或超过当前可用余量时，向导和设置显示黄色提醒。`low_ram_warning` 表示推荐值会触发这一提醒。服务器运行期间将当前 JVM RSS 加回可用内存估算。 `-Xms=min(4096,max(1024,ram_mib/2))m`、`-Xmx=<ram_mib>m` 与 `-XX:+UseG1GC -XX:MaxGCPauseMillis=200 -XX:+ParallelRefProcEnabled -XX:+DisableExplicitGC -XX:+ExitOnOutOfMemoryError` 为 `g1_balanced` 固定预设。接口只接受数值堆上限。首次保存时可选自动推荐作为值而非随每次启动漂移。

## 6. HTTP 与 WebSocket v1

`GET /` 和 `GET /assets/{file}` 只提供编入的资源。`GET /ws` 独立升级。REST 路径统一 `/api`，下表路径省略该前缀。响应 `application/json; charset=utf-8`，`204` 无载荷，ZIP 下载流经指定端点。字段名固定 snake_case，未标 `?` 必须提供，`?` 可省略，读模型总是回传表中全部字段，允许空处显式 `null`。符号 `UUID` 为连字符 UUID 字符串，`Time` 为 UTC RFC 3339 字符串，`Seq` 为 JSON 安全范围内的非负整数，`sha256` 为 64 位小写 hex。对象体拒绝未定义字段，空动作传 `{}`。写操作均带 §7 请求头，设置更新用 JSON `revision` 做并发检查。形状中的 `|` 表示枚举或 union，`[]` 表示数组。

```text
Error = {error:{code:string,message_zh:string,request_id:UUID,details:{field?:string,paths?:string[],card?:Card,retry_after_s?:int,candidates?:Root[],operation_id?:UUID,current_revision?:Seq}}}
SessionGate = {mode:"local"|"remote",auth:"required"|"setup_required"|"authenticated",csrf:string|null}
Platform = {minecraft:"1.21.1",neoforge:"21.1.249"}
Game = {server_port:int,motd:string,max_players:int,view_distance:int,simulation_distance:int,difficulty:"peaceful"|"easy"|"normal"|"hard",online_mode:bool}
Settings = {game:Game,ram_mib:int,auto_restart:bool}
JavaStatus = {path:string|null,major:int|null,source:"configured"|"portable"|"java_home"|"path"|"system"|null,usable:bool|null}
Config = {revision:Seq,settings:Settings,heap:{min_mib:int,max_mib:int,recommended_mib:int|null,available_allowance_mib:int,low_ram_warning:bool,step_mib:256,preset:"g1_balanced"},locked:{level_type:"dimblend:rotating",allow_flight:true,max_tick_time:120000,spawn_protection:0,level_name:"world"},restart_required:bool}
Card = {code:string,title_zh:string,action_zh:string,severity:"warning"|"error",evidence_line_seq:Seq|null}
State = {phase:"unconfigured"|"stopped"|"starting"|"running"|"saving_stop"|"stopping"|"stop_stalled"|"restart_wait"|"crash_locked"|"recovery_required",revision:Seq,run_id:UUID|null,pid:int|null,since:Time,crashes_in_window:int,restart_at:Time|null,active_operation_id:UUID|null,setup_complete:bool,error:Card|null,platform:Platform}
Operation = {id:UUID,kind:"plan"|"pick"|"inspect"|"prepare_runtime"|"setup"|"update"|"start"|"stop"|"restart"|"force_stop"|"backup"|"resume_saves"|"world_restore"|"update_restore"|"diagnostics",status:"queued"|"running"|"succeeded"|"failed"|"cancelled",stage:string,completed_bytes:int,total_bytes:int|null,started_at:Time|null,finished_at:Time|null,error:Error|null,result:{plan_id?:UUID,entry_id?:UUID,download_id?:UUID,revision?:Seq,reused_files?:int,reused_bytes?:int,downloaded_bytes?:int}}
LogLine = {seq:Seq,at:Time,run_id:UUID|null,operation_id:UUID|null,source:"server"|"installer"|"launcher",stream:"stdout"|"stderr"|"system",text:string}
Root = {id:string,label:string,layout:"flat"|"versions"|"minecraft"|"dot_minecraft"|"server_pack"}
FileHint = {path:string,size_bytes:int,mtime_ms:int,mod_ids?:string[],metadata?:"known"|"unreadable"|"client_only",profile_hint?:{minecraft:string,neoforge:string},sha256?:string}
Warning = {code:string,path:string|null,message_zh:string}
DiffRow = {path:string,action:"add"|"replace"|"remove"|"keep"|"skip"|"conflict",old_sha256:string|null,new_sha256:string|null,reason_code:string|null}
Plan = {id:UUID,mode:"setup"|"update",status:"scanning"|"select_root"|"await_upload"|"inspecting"|"ready"|"blocked"|"applying"|"applied"|"cancelled",version:Seq,base_revision:Seq,roots:Root[],selected_root:string|null,required:[{id:string,path:string,size_bytes:int|null,sha256:string|null,received:bool}],duplicates:[{mod_ids:string[],choices:string[]}],diff:DiffRow[],warnings:Warning[],estimates:{upload_bytes:int|null,reused_bytes:int,download_bytes:int|null},expires_at:Time}
Backup = {id:UUID,kind:"world"|"update",created_at:Time,size_bytes:int,sha256:string,label:string,restorable:bool}
Confirm = {token:string,expires_at:Time}
```

HTTP `400` 用于 JSON/参数语法，`401` 缺会话或凭据错误，`403` 来源、CSRF 或功能权限，`404` ID 不存在或不属当前会话，`405` 方法不匹配，`409` 状态/计划过期/并发/快照冲突，`413` 超配额，`415` 类型错误，`422` 路径、包、设置语义校验失败，`429` 限流（带 `Retry-After` 秒），`500` 意外错误，`507` 空间不足。Host 不匹配 `421`。典型机器码 `AUTH_REQUIRED,AUTH_FAILED,SETUP_REQUIRED,BAD_HOST,BAD_ORIGIN,CSRF,LOCAL_ONLY,NOT_FOUND,STATE_CONFLICT,STALE_PLAN,STALE_REVISION,INVALID_PATH,IMPORT_LIMIT,PACK_VERSION,JAR_METADATA,DUPLICATE_MOD_ID,DEPENDENCY_MISSING,GUARDRAIL,DISK_FULL,PORT_IN_USE,BOOT_TIMEOUT,STOP_STALLED,CRASH_LOOP,BACKUP_UNSTABLE,RECOVERY_REQUIRED,INTERNAL`。长任务失败编码进 `Operation.error`，作业查询仍 `200`。所有响应带 `X-Request-Id` 与 `Cache-Control: no-store`，成功的静态带内容哈希资产可缓存。`202` 返回 `Operation`，控制台命令使用下表中的接收回执。响应状态默认 `200`，下表明确覆盖。

| 方法与路径 | 请求 | 成功响应与约束 |
| --- | --- | --- |
| `GET /auth/session` | 无 | `SessionGate`，未认证可读，只暴露认证门状态。 |
| `POST /auth/bootstrap` | `{token:string}` | `SessionGate` + Cookie，仅本机初始令牌。 |
| `POST /auth/setup` | `{code:string,password:string}` | `SessionGate` + Cookie，仅远程首设/重置待设密。 |
| `POST /auth/login` | `{password:string}` | `SessionGate` + Cookie，仅远程。 |
| `POST /auth/logout` | `{}` | `204`，清除当前会话并关闭关联 WS。 |
| `GET /status` | 无 | `State`。 |
| `GET /config` | 无 | `Config`。 |
| `PATCH /config` | `{revision:Seq,settings:Settings}` | `Config`，全量替换可编辑字段。初始化走向导。 |
| `GET /config/java` | 无 | `JavaStatus`，仅本机会话可读路径及最近探测结果。 |
| `POST /config/java` | `{}` | `JavaStatus`，仅本机且停服时重新探测。成功后原子保存新路径，路径改变时递增 revision。 |
| `POST /import/pick` | `{mode:"setup"\|"update",kind:"folder"\|"zip"}` | `202`，原生选取后排入计划并在作业结果给 `plan_id`。取消则 `cancelled`。 |
| `POST /import/plan` | `{mode,source:{kind:"local_path",path:string}\|{kind:"upload_zip",name:string,size_bytes:int}\|{kind:"browser_tree",files:FileHint[]},root?:string}` | `202`，`Operation.result.plan_id` 分配即可读。`local_path` 仅本机回环 HTTP；CLI 走 IPC。`upload_zip` 的 `required` 为单条 ZIP，随后按后端流式解包。 |
| `GET /import/plans/{id}` | 无 | `Plan`，仅计划所有者。 |
| `POST /import/plans/{id}/claim` | `{token:string}` | `Plan`，认领本地 CLI/EXE 发起、尚未归属会话的计划。CLI 回显或 Windows 打开一次性 URL `/#plan=<id>&claim=<token>`，token 32 随机字节、15 分钟有效且与 plan 绑定。前端清掉 fragment，认证后提交认领请求。 |
| `PATCH /import/plans/{id}` | `{version:Seq,root?:string,duplicate_choices?:string[]}` | `202`，仅 `select_root` 或有可解重复的 `blocked`，新 `version` 覆盖旧计划，已上传文件经哈希验证后可复用。 |
| `PUT /import/plans/{id}/files/{file_id}` | `application/octet-stream` 单文件，`Content-Length` 匹配计划（允许代理用 chunked，仍核最终长度） | `201 {id:string,size_bytes:int,sha256:string}`；同内容安全重试 `200`。只有当前计划预期项可上传，URL 中无来源路径，完成前落 `.part`。 |
| `POST /import/plans/{id}/inspect` | `{version:Seq}` | `202`，全部 `required` 到齐后执行权威检查。后端本地路径自动执行这一步。产生 `ready` 版本供确认，失败/冲突为 `blocked`。 |
| `DELETE /import/plans/{id}` | 无 | `204`，取消计划并释放临时文件，提交中返回状态冲突。 |
| `GET /setup` | 无 | `{complete:bool,step:"eula"\|"import"\|"runtime"\|"settings"\|"done",plan_id:UUID\|null,operation_id:UUID\|null}`，返回本会话向导进度，刷新可恢复。 |
| `POST /setup/runtime` | `{plan_id:UUID,version:Seq,eula_accepted:true}` | `202`，仅 `unconfigured` 的 `ready` setup 计划。在 staging 准备 JAVA/NeoForge 并推送进度，成功后步骤为 `settings`，计划版本不变。 |
| `POST /setup` | `{plan_id:UUID,version:Seq,eula_accepted:true,settings:Settings,start_after_setup?:bool}` | `202`，仅 `unconfigured` 且 `ready` 的 setup 计划。复用已验证的准备结果，未预先准备时由此作业完成。提交后进入 `stopped`，`start_after_setup=true` 时进入同作业的启动阶段。 |
| `POST /updates` | `{plan_id:UUID,version:Seq}` | `202`，仅可改动的 `ready` update 计划，确认当前差异。无变更可成功且无需快照。 |
| `POST /server/start` | `{}` | `202`，`stopped` 启服或 `crash_locked` 手动清熔断后启服。 |
| `POST /server/stop`、`POST /server/restart` | `{}` | `202`，状态见 §8；停止 `restart_wait` 取消待重启。重复操作回 `409` 并带当前作业 ID。 |
| `POST /server/force-stop/prepare` | `{run_id:UUID}` | `Confirm`，仅 `stop_stalled`，对当前 JVM 生成 60 秒一次性确认。 |
| `POST /server/force-stop` | `{run_id:UUID,confirm_token:string}` | `202`，同会话、同 run、同状态消费确认。 |
| `POST /console/commands` | `{command:string}` | `202 {command_id:UUID,accepted_at:Time}`；云台生命周期命令用专门 API，命令条款见 §8。 |
| `GET /console` | `?before=Seq&limit=int&q=string&source=server\|installer\|launcher`（均可选） | `{lines:LogLine[],next_before:Seq\|null,oldest_seq:Seq\|null,latest_seq:Seq\|null}`，按 seq 升序，`before` 独占，默认最近 200 条，1–500 条。`q` 为 Unicode 不区分大小写子串，≤128 字符。 |
| `GET /operations/{id}` | 无 | `Operation`，支持重连补状态。 |
| `GET /backups` | `?kind=world\|update`（可选） | `{items:Backup[]}`，按 `created_at` 新到旧，同时间按 UUID 排。 |
| `POST /backups` | `{mode:"auto"\|"offline",label?:string}` | `202`，`auto` 按运行态热备或冷备，`offline` 要求停服，`result.entry_id` 为归档 ID。`label` ≤64 字符，仅备注。 |
| `POST /server/resume-saves` | `{run_id:UUID}` | `202`，只在当前 run 的备份保存恢复 ACK 失败后可调用。重发 `save-on`，ACK 后解除保存恢复阻塞。 |
| `POST /backups/{id}/restore` | `{confirm:true}` | `202`，按备份 kind 做世界回档或受管更新回滚。结果保持停止。 |
| `POST /diagnostics` | `{}` | `202`，`result.download_id` 为产物 ID。 |
| `GET /diagnostics/{id}/file` | 无 | `200 application/zip` 文件流，`Content-Disposition: attachment; filename="ttw-diagnostics-<id>.zip"`，认证后可在创建 30 分钟内重下。 |

JSON 请求体一般至多 64 KiB，`/import/plan` 至多 16 MiB、200,000 条清单项，以先达者为限；大树可改用本地路径或 ZIP。浏览器元数据提取总工作按 §3 的单包限制，后端始终重算。计划绑定授权会话和数据目录，滑动 30 分钟、总计最多 4 小时，上传空闲 60 秒断开。提交接管后随任务生命周期持有，不受浏览器关闭或计划计时影响。每计划同时 4 个文件流，所有未提交文件计划按磁盘余量总量裁定。计划、操作与下载资格分别保有，操作结果至少保留至 daemon 此次运行相应 TTL（普通作业 24h、活跃不限）。CLI 计划工作由 daemon 执行且只在同用户本机 IPC 可投递，首次授权会话认领后使用同一权限检查。

`GET /ws?after=<Seq>` 用 `ttw.v1` 子协议，Cookie + 精确 Origin 认证，SV 心跳 ping 每 30 秒，60 秒无 pong 断开。只传服务器到浏览器 JSON 文本帧，客户端发命令用 REST。除 hello 外，业务帧有单 daemon 递增 `seq` 与 `at:Time`。

```text
{type:"hello",protocol:1,epoch:UUID,latest_seq:Seq,oldest_seq:Seq,state:State}
{type:"state",seq:Seq,at:Time,data:State}
{type:"operation",seq:Seq,at:Time,data:Operation}
{type:"console",seq:Seq,at:Time,data:LogLine}
{type:"error_card",seq:Seq,at:Time,data:Card}
{type:"gap",seq:Seq,at:Time,data:{oldest_seq:Seq,latest_seq:Seq}}
```

daemon 重启生成新 `epoch`。订阅先注册游标再发 `hello`，随后按顺序 replay `(after,latest_seq]` 再追实时。缺 `after` 只收新事件，前端拿历史走 `GET /console`；游标过旧或重启使用 `gap` 并重读状态、相关作业、日志分页。每连接缓冲 256 帧，溢出断开（1013）后补读，不能阻塞 JVM 出日志。全局事件环 10,000 帧且最大 24 MiB，控制台独立保留当前 daemon 最近 20,000 行或 32 MiB（先到为限），单行 16 KiB 截断加标识。会话过期以 1008 结束，服务关闭用 1001。`Operation.stage` 固定 `queued,detecting,uploading,validating,java_probe,java_install,cache_seed,neoforge_install,pre_snapshot,applying,boot,save_ack,exit_wait,freeze,copy,archive,restore,redact,finalize,done`，UI 提供对应中文文案。其他字段、命令与日志均以文本渲染。

向导从 `GET /setup` 恢复。已提交时为 `done`，本会话开始选包并取得计划后为 `import`，计划就绪可进 `runtime`，其安装作业成功后为 `settings`；无计划返回 `eula`。在前端勾 EULA 后可进选包，只有 `POST /setup` 成功才写 `eula.txt`。若 `start_after_setup` 的 JVM 步骤失败，保留已提交的设置并显示启动错误卡。登录若失效，应恢复页面路由并从 `GET /status` 获取活动作业，已提交的作业归属于 daemon。

嵌入 UI 走上面的 `web-ui/` 和 §6 协议。并行视觉规范 [UI_SPEC.md](UI_SPEC.md) 的 §12 后端假设以此处状态、错误和鉴权字段对接。UI 由 `Plan.diff` 投影增加、替换、移除及冲突，不据 UI 自己推算能否提交。强杀按钮在 `stop_stalled` 显示，设置用重启生效提示，远程例子用 HTTPS、一次性高熵设置码与 CLI 重置。未在 §6 提供的玩家名单、实时性能采样、删除备份和浏览器远程模式切换本期不接接口。素材使用静态同源文件，CSP 要求的脚本、样式和 favicon 均从同源资源路由加载。

## 7. 认证、权限和入口

- **回环。** 只监听 `127.0.0.1`，`Host` 精确匹配 `127.0.0.1:<port>`，TCP 对端也必须是回环。HTTP 无头入口生成 32 随机字节的 base64url 一次性 token，60 秒 TTL，URL 为 `http://127.0.0.1:<port>/#bootstrap=<token>`。回环无头入口在 stdout 打印对应 URL。页面同步读 fragment 后立即 `history.replaceState` 清除，再同源 `POST /api/auth/bootstrap`。同一本机浏览器已持有效会话可直接开页。无会话、无 token 只见引导入口并提示从终端打开。服务端只留 token 哈希，消费原子处理，认证绝不按单独源 IP 自动签发。
- **远程。** `--remote`、有效远程 bind 或 public origin 触发 `https`。默认生成持久化自签证书，SAN 为精确 origin 主机，终端启动提示显示 URL 和证书 SHA-256 指纹。可传受信 PEM 证书链及私钥覆盖，两个参数同时提供。系统验证 TLS 之后才传口令。首次无 `password_phc` 时在终端打印 URL 和 128 位一次性 setup code（base64url，15 分钟，原样输进浏览器）。有效 setup 必须同时满足 setup 状态与 code，原子保存口令并销毁 token；尚未完成认证时无业务读取。使用 Argon2id v19、64 MiB、3 iterations、parallelism 1、16 随机字节盐、32 字节输出，入库为 PHC。口令 UTF-8 12–128 字节。每源 IP 5 次失败/5 分钟，第 6 次 `429`；全局 30 次失败/分钟，Argon2 并发 2，重负载拒绝排队。登录、设密及本机 token 交换均做限速和常时比对。`--reset-password` 是同账户 CLI，经 IPC 或取得数据目录独占锁原子撤销 PHC、会话、连接和旧设置码，生成新码并只打印到终端；在运行的 daemon 中不影响游戏进程。待设密且 code 过期时用同一命令重开窗口。认证按真实对端 IP，忽略 `X-Forwarded-*`。
- **HTTP 请求屏障。** 浏览器路由先比对规范化 authority 和配置 origin，拒绝重复/伪造 `Host`、不同端口和无效 scheme。远程 `Host` 精确为 `public_origin` authority。所有变更请求与 WS 必须存在唯一且精确匹配的 `Origin`；拒绝 `Origin: null`。带 Origin 的读请求同样校验；静态资源及认证门状态可在登录前读取，其余无 Origin 的普通同站读须持会话，且 `Sec-Fetch-Site: cross-site` 一律拒绝。所有变更要求 `X-TTW-Request: 1`，认证后的变更另带 `X-TTW-CSRF: <session.csrf>`；bootstrap/设密/登录只凭来源、固定头及有效凭据。服务器不开 CORS，不为跨站请求提供写权限。Cookie 为随机 256 位 `ttw_session`（远程名 `__Host-ttw_session`），`HttpOnly; SameSite=Strict; Path=/`、远程加 `Secure`、无 `Domain`；由服务端保存摘要和独立随机 CSRF。空闲 60 分钟或绝对 12 小时失效，HTTP 业务请求或有效在线 WS 心跳可刷新空闲时间，重启 daemon、登出、重新设密清除关联 WS。浏览器不写 localStorage 凭据。安全头含 CSP `default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self'; connect-src 'self' <exact-ws-origin>; frame-ancestors 'none'; base-uri 'none'; form-action 'self'`、`Referrer-Policy: no-referrer`、`X-Content-Type-Options: nosniff`。日志、纯文本游戏消息、文件名从未送进 HTML 解释器。
- **本地能力。** Windows 桌面会话可使用原生选择器和本机路径。回环 HTTP 会话可在完成本机 bootstrap 后提交本机路径。远程会话上传浏览器获准读取的文件。服务端命令是真管理员权限，前端始终标注命令发送给本机游戏进程。进程启动使用固定可执行文件与分离参数。安装器、JRE 和可信缓存只执行在当前普通用户上下文，导入确认页明确列出最终会加载的第三方 JAR。归档上传保持流式背压，下载及解档均有时间和空间上限。

## 8. 运行运维

### 8.1 监督器与刷盘

单 actor 是 child handle、stdin 和生命周期唯一拥有者，I/O 读取以独立任务持续 drain 两个管道，事务、ZIP 和 Argon2 在有限并发的阻塞线程执行。全局 operation lock 保护涉及 JVM/存档/受管文件的变更，snapshot、导入提交、回档与启停互斥。启动前验 EULA、生产 args、Java、内存、配置 guardrails、空间和端口。Windows 用 Job Object 记录进程树，游戏 Job 禁用关闭即杀；Linux 新建进程组。等进程和 stdout drain，用 handle/启动时间绑定 run，禁止按进程名或裸 PID 猜测。持久化最后 run 的 PID 加启动标识；daemon 意外退出留有同一 JVM 时进入 `recovery_required`，不抢占或重复启动。JVM 退出后可自动重新检查归档 journal 并解锁。

| 事件 | 状态转移与动作 |
| --- | --- |
| 首装、启动 | `unconfigured → stopped` 需首装提交。`stopped → starting` 分配 `run_id`，拉起 `java @server.args`，8 分钟内依序匹配 `Starting minecraft server version 1.21.1` 和 `Done ([0-9.]+s)! For help, type "help"` 后进 `running`。屏蔽 ANSI 与进程外伪造行，匹配该 run 的 `[Server thread/INFO]` 消息体。启动超时先发正常停服，卡住才进入 `stop_stalled`。 |
| 请求停止 | 非活动的 `stopped` 立即成功。`running → saving_stop` 拦控制台命令，写 `save-all\n` 并 flush stdin。从发送时的日志游标往后等服务器线程 `Saved the game`，最多 60 秒。成功或超时后发送一次 `stop\n`，超时附错误卡，正式进入 `stopping`。`starting` 阶段请求停止时仍顺序入队 `save-all` 再 `stop`，等待从写入 `stop` 起计。`restart_wait → stopped` 取消定时器。JVM 已死则走退出处理。 |
| 正常退出 | `stopping → stopped` 要求预期的退出码 0、进程已回收且流读到 EOF。等待 `dimblend-asyncsave` 同步保存范围与 Sable 随服务器执行的 save/close，观察 `Stopping server`、`All dimensions are saved` 和 JVM 出口。以退出闸门给出结果，日志缺失时留诊断证据。仓库 [MinecraftServerSaveMixin](../dimblend-asyncsave/src/main/java/dimblend/asyncsave/mixin/MinecraftServerSaveMixin.java) 在 `force/flush` 和 `stopServer` 进入 `SaveMode.runSync`；本地 Sable `plot.ServerLevelMixin` 在保存路径调 holding map `saveAll`，关闭路径调 `ServerSubLevelContainer.close`。 |
| 卡顿与强杀 | 写 `stop` 后 180 秒仍活跃才 `stopping → stop_stalled`，提供确认。未确认时保持等待，正常退出仍可完成。当前授权会话消费与 `run_id` 绑定的一次性 token 后，才向该 Windows Job 或该 Linux 进程组执行强杀并等待回收，结束在 `stopped`、标注非干净停服。重启/回档计划随强杀取消，用户重新执行。 |
| 手动重启 | `running → saving_stop → stopping → stopped → starting` 持同一个作业，只有确认干净退出再启动。对 `stopped` 等效手动启动。其他生命周期过渡返回 `409`。托盘退出/`SIGTERM`/`Ctrl-C` 复用停机流程，卡住保留面板并记录，不能隐式强杀。 |
| 意外退出 | 无计划的退出，包括手工 console 之外的 `exit 0`，记录诊断。`auto_restart=false` 时 `→ stopped`。开启时统计最近 10 分钟的意外退出，第 1、2 次分别 `restart_wait` 10/30 秒，第 3 次立即 `crash_locked`。启动前验证失败例如端口、内存、EULA 时停在 `stopped` 等修复，防止无穷等。自动重启经过同一完整预检。稳定运行 10 分钟清空滚动失败计数。手动启动清熔断及旧计数。预期停服、确认强杀、更新与回档不计入崩溃窗口。 |

控制台命令只在 `running` 且无独占备份/生命周期作业时接收，一行 ≤1024 UTF-8 字节，去首尾空白和一个前导 `/`，拒绝空行、控制字符与 `stop`,`restart`,`save-on`,`save-off`,`save-all`（这些由监督器串行持有）。stdin 写入失败给该命令关联错误卡。用 stdout/stderr 的读序赋事件 seq；游戏 ACK 只消费受信 run、源和预期的 Server thread 日志格式，排除玩家聊天/转述及旧游标。控制台提交不会回显命令到持久诊断文件。实时输出和 Unicode 文件名按 UTF-8 处理，异常字节替换显示。

### 8.2 热备、冷备与回档

热备独占 guard 持有直到恢复自动保存。确认世界存在、空间和实例状态后，写 `save-off` 等 `Automatic saving is now disabled`（已关闭 ACK 单独记录并以本次备份恢复保存），随后 `save-all flush` 等连续阶段 ACK `All dimensions are saved` 和 `Saved the game`，各自只认当前 run 的新消息。`save-off` ACK 最长 15 秒，flush 最长 120 秒。进入 streaming ZIP，在同一保存窗口内先枚举初始文件清单并逐项读取、验证前后元信息与 SHA-256，再完整复核路径集合和源哈希。保存关闭只暂停正常的维度保存，玩家离线或 mod 写入仍可能改文件，部分文件变化、锁冲突、JVM 退出、空间不足或超过 5 分钟时丢弃临时热备并返回 `BACKUP_UNSTABLE` 或对应 I/O 失败，界面提供离线备份动作。范围是整个 `world/`（含维度、Sable 数据与 serverconfigs），排除会话锁 `session.lock`。ZIP 用 ZIP64，条目带路径和 SHA-256 侧清单，完成 ZIP 后 `save-on` 并最多 15 秒等 `Automatic saving is now enabled` 或对应已开启 ACK。finally 在错误与取消路径也发 `save-on`。若无法确认恢复，日志和 UI 置错误卡，停服/重试恢复入口保留，归档不标成功。热备一致性的实测门见 §9。离线备份在 world 为静止态时同样流式生成、校验并原子发布，无需 Minecraft 命令。

世界回档先完整校验 ZIP、各成员哈希、`level.dat` 和写入大小，再以 §8.1 停服并禁止自动重启，确认无进程持有世界。通过冷备生成当前世界的安全快照（当前世界缺席时归档缺席记录），停服失败则终止作业。把选定备份解到同卷 staging，journal 记录 `world → world.previous` 和 `staged world → world` 两次重命名。校验提交前可由 journal 还原旧目录。提交后保留安全快照，删除 staging 树，保持停服让用户确认后启动。回档只换 `world/`。更新回档走 §5，快照索引只接受 launcher 实际生成的 UUID。

### 8.3 中文错误卡与诊断

规则表 `contracts/error-rules.json` 固定 `code,priority,pattern,title_zh,action_zh`，正则由仓库 `FATAL` 和 benign 异常行移植并有 fixture。按来源分 installer/daemon/server，先走结构化错误，再过滤 benign optional mixin WARN，随后按下表顺序首匹配归类。多行异常按同一 run、最前触发的主因去重，保留 `evidence_line_seq` 给控制台定位。FATAL 正则全覆盖，标记运行失败以 JVM 状态为准，错误卡本身不杀进程。

| Code | 特征 / 中文卡片说明与措施 |
| --- | --- |
| `RAM_INSUFFICIENT` | 预留系统内存后堆上限低于 4096 MiB →「主机无法分配 4096 MiB 内存」／增加物理内存或更换主机。 |
| `JAVA21_REQUIRED` | 探测失败、架构错、`UnsupportedClassVersionError` 与实际 Java 非 21 一致 →「需要 64 位 Java 21」／重新探测或安装便携 Java。 |
| `DISK_FULL` | OS `ENOSPC` / Windows disk-full，`No space left on device`、`There is not enough space on the disk` →「磁盘空间不足」／显示数据盘与所需余量。 |
| `PORT_IN_USE` | OS socket `AddrInUse`，`FAILED TO BIND TO PORT` 或 `BindException: Address already in use` →「端口已占用」／显示游戏或面板端口及改动入口。 |
| `OUT_OF_MEMORY` | `OutOfMemoryError`、`Could not reserve enough space`、`There is insufficient memory for the Java Runtime Environment` →「内存不足」／显示堆与主机余量。单独 exit 137 仅标异常退出。 |
| `EULA_REQUIRED` | eula 缺失/false 或 `agree to the EULA` →「尚未同意 EULA」／返回首启步骤。 |
| `DUPLICATE_MOD_ID` | 清单冲突、`DuplicateModsFound`、`Mod ... is present in multiple files`、duplicate mod id/file →「存在重复模组」／列出候选。duplicate payload 单独显示 `MOD_LOAD_FAILED`。 |
| `CLIENT_ONLY_MOD` | `InvalidDist`、`Attempted to load class net[./]minecraft[./]client`、确认客户端 JAR →「检测到客户端模组」／重新检查导入差异。 |
| `DEPENDENCY_MISSING` | 静态闭包缺边或 `Missing or unsupported mandatory dependenc` →「模组前置缺失或版本不符」／显示实际提供者、范围与本地导入入口。 |
| `MOD_LOAD_FAILED` | `ModLoadingException`、`NoClassDefFoundError`、`ClassNotFoundException`、Mixin/注入/链接/类格式失败、payload 注册失败 →「模组加载失败」／定位首个异常和相关 JAR。 |
| `RELOAD_FAILED`, `SAVE_FAILED`, `ROTATING_DIMENSION` | `Failed to execute reload` / `Reload failed; keeping old data`、`Unable to save the game`、`Unknown dimension 'dimblend:rotating` → 分别显示数据包重载、落盘、主维度异常，定位日志。 |
| `CRASH_LOOP`, `STOP_STALLED`, `SERVER_FAILED` | 熔断、停服期限、剩余 FATAL（包括 `Failed to start the minecraft server`、`Encountered an unexpected exception`、`Minecraft has crashed!`）→ 对应卡和诊断 ZIP 入口。 |

诊断 ZIP 由 staging 生成且只通过已认证下载路由公开。条目为 `logs/launcher.log` 与 `logs/latest.log` 的尾部、`last-failed-operation.json`（code、message_zh、phase、timestamp，未失败时为 null）、`java-probe-trace.json`（最近最多 256 条，只给固定的可执行文件名、来源类型或 PATH 序号、尝试次数、结果与版本）、`crash-reports/` 最近 3 份（mtime，文件名打破并列）、`hs_err/` 最近 3 份 `hs_err_pid*.log`、`launcher.redacted.toml`、`server.properties.redacted`、`manifest-diff.json`、`host-summary.json`（OS/架构/内存/磁盘余量/总容量/保留空间/仅盘符/堆策略/最近实际探测的 Java 版本和来源类型）、`diagnostic-index.json`（收集失败、截断、脱敏记录）。单日志保留末尾至多 8 MiB，所有成品文件累计至多 64 MiB，解析失败条目不携原文。配置按字段允许列表重建，Java 路径只输出 `java_path_configured` 布尔值及最近探测来源 `java_source`（若已探测），任何密码、PHC、token、cookie、CSRF、端点 query、TLS 私钥、RCON 密码/地址、认证 URL、用户名/家目录、可识别的私密主机与 IP、系统环境及 JVM 命令行敏感段均删除或占位。文本流逐行覆盖 `<accessToken>` 参数、`Authorization`、密钥赋值、JWT 等模式，跨行 PEM 从 BEGIN 到 END 直接整段删去。只允许已知日志文件，不跟 links，不收集 `world/`、screenshots、备份、玩家管理 JSON 或完整环境。下载前使用同一限制与脱敏器复核。无当前安装日志亦可导出主机摘要和可用证据。

## 9. 实现验收与打包

1. **构建与静态检查。** 在 `server-launcher/` 首次用 `cargo +1.99.1 generate-lockfile`，用 `cargo +1.99.1 metadata --locked --format-version 1` 验各发行目标最终依赖版本和 MSRV。`cargo +1.99.1 test --locked` 与 `cargo +1.99.1 fmt --check` 在对应系统通过。使用发行目标的 `cargo tree --locked --target <triple> -e normal,build` 核对运行/构建图，OpenSSL、`openssl-sys`、`native-tls`/`tokio-native-tls` 和 `aws-lc-rs` 均应为 0，Linux 目标上 Tauri、WebKitGTK、GTK/GDK、X11、`tray-icon`、Tao 与 `rfd` 均为 0。包含明确 fixture 的启服、下载及诊断测试保留在 Cargo 子项目，高层 Gradle settings 无需接入。
2. **Windows x64。** 在 WinSta0\Default 用 `cargo test -j 2` 与 `cargo build --release -j 2` 验证。检查发行 exe 的 PE Subsystem 为 2，桌面窗口可见，PID 的 TCP Listen 数为 0，命名管道可读取 `/api/setup`。覆盖托盘关窗继续运行、再次启动激活窗口、原生导入、诊断保存和无头模式端口冲突。
3. **Linux x64。** 在 WSL Ubuntu 用户空间或 Docker 的干净 Linux build stage 装 `build-essential binutils musl-tools` 和 `rustup` 的 `1.99.1`，两条路径构建均使用 Linux 文件系统内的源码检出，另置 `CARGO_TARGET_DIR`。先 `cargo +1.99.1 test --locked --target x86_64-unknown-linux-gnu`。然后 `rustup target add --toolchain 1.99.1 x86_64-unknown-linux-musl`，设 `CARGO_TARGET_X86_64_UNKNOWN_LINUX_MUSL_LINKER=musl-gcc`、`CC_x86_64_unknown_linux_musl=musl-gcc`，执行 `cargo +1.99.1 test --locked --target x86_64-unknown-linux-musl` 与 `cargo +1.99.1 build --release --locked --target x86_64-unknown-linux-musl`。`readelf -l -d` 无 ELF interpreter 或 `NEEDED` 项。若交付 glibc 备选，Ubuntu 22.04 baseline stage 构建 `--target x86_64-unknown-linux-gnu`，用 `readelf --version-info` 核对不高于 GLIBC_2.35，`ldd` 无 libssl 或 GUI 库。两者在无 DISPLAY 的干净 Linux 运行，远程首启终端显示 HTTPS URL 和 setup code，浏览器使用同一套界面。参考 [Rust MSVC 目标](https://doc.rust-lang.org/stable/rustc/platform-support/windows-msvc.html) 与 [Rust 静态 CRT 链接](https://doc.rust-lang.org/stable/reference/linkage.html)。
4. **协议与故障注入。** 用小型 NeoForge metadata/JarJar fixture 造 PCL2 平铺、版本隔离、HMCL、Prism 和包装层 ZIP，覆盖多根待选、更新 DimBlend、`dimblend_antimoire`、嵌套黑名单、重复 modId、管理员 JAR 冲突、缺依赖、ZIP 边界、截断上传、非 UTF-8 与大小写碰撞。Python 生成脚本有一份与 Rust 分类共用的只读 oracle。用假 Java/安装器子进程输出固定行，包含 stdout/stderr 交错、挂死和错误退出，验证启动、停服、日志重连、已确认强杀、熔断、磁盘满、错误卡和保存恢复。Web 验证 Cookie/Host/Origin/CSRF、远程路径禁止、Setup code 重放、登录限速与 WS 掉线重放。用真浏览器记录串行或并行 PUT 文件集，证明客户端排除项零上传。事务注入在 journal 每个写点中断，复测更新与回档可恢复，世界、管理员文件和保护项逐字节不变。
5. **真包物理专服。** 从 `E:\misc\TrainTripWorld` 建只读输入快照，源不写入。快照至少包含 mods、五个配置/内容目录、libs、安装器、根 NeoForge profile，源和快照各记必要文件的相对路径及 SHA-256。所有 staging、启动和导出放另一数据目录。在 Windows 和 Linux 各以真实 client 和 ZIP 从首启向导走完全程，验证九个变化的 DimBlend 保留、`dimblend_antimoire` 和基线排除 JAR 被跳过、文件去重以及配置复制。验证本机 Java 21 和便携缺件补全两个分支。完整专服缓存禁网安装通过、`downloaded_bytes=0`；客户端缓存禁网试算列出其实际缺项，开启依赖补全后记录每个 URL 与已验证字节，并覆盖官方失败→镜像成功、坏哈希不执行。真实服务器必须是 `forgeserver`，执行与 Python 冒烟脚本同等 gate 的 `reload`、`execute in dimblend:rotating run list`、`save-all flush` 双 ACK、正常 `stop`、退出码 0。新世界测试玩家与运行中的 Sable 列车子层级两条存档路径，执行热备、变更、停服、回档、启动后复查相关区块、实体与状态。故意在热备窗口内触发玩家离线/存档变更，验证捕获不稳定归档且恢复 `save-on`。保留客户端输入快照前后比对、进程日志和两个目标的产物大小/链接报告。产物只包含单二进制及必要发行说明，无默认大整合包。

**本次核验范围。** 已核对原始回答、仓库 manifest/build/smoke 脚本、原版保存源码、两个本地 JAR 的相应元数据或字节码，以及实际客户端只读目录和哈希。Windows 直接调用 rustup 工具链目录内的两个二进制报告 `1.99.1`。当前会话的 rustup shim 无法访问其 home，WSL 列表未向此会话提供 Ubuntu，Docker CLI `29.10.1` 可读但 daemon pipe 拒绝访问。本次交付只有文档，完整 Cargo 解析、跨平台编译、镜像下载与真包端到端运行列入上述实施验收门。
