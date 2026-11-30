# DimBlend 多人联机与专用服务端审计

代码基线为 `64655f804594befc0133ea2d314b4c36d91d8607`，Minecraft 1.21.1 / NeoForge 21.1.249（`gradle.properties:17`）。九个子工程按 `settings.gradle:13-21` 核对。整合包样本为 `E:\misc\TrainTripWorld\mods` 中 203 个顶层 JAR，另解析其 Jar-in-Jar 索引及一层内嵌元数据。报告采用源码静态分析和只读元数据检查。启动、注入应用、真实握手、存档恢复及多人实机结果均待验收。

## 结论与优先级

四处 P0 是专用服的**客户端链接隔离验收项**。当前接收端大多由 NeoForge 的包方向约束，客户端类调用延迟到 handler 执行。源码没有证实这些调用在专用服注册时抛异常。Mixin 逐项核对没有发现明确物理客户端目标放进公共列表。整合包另有可静态证实的装包问题，包括四组重复顶层 modId 和一处排除 MC 1.21.1 的版本声明。

P1 覆盖已有玩家可触发的越界、跨玩家或跨会话行为，以及多人上线前应明确的共享规则。P2 是打包或组合验证事项。每个编号计一次，网络表和附录复用相同编号。

| 模块 | P0 | P1 | P2 | 角色 |
|---|---:|---:|---:|---|
| dimblend | 1 | 4 | 0 | 双端，地图和列车状态由服务端维护 |
| dimblend-experience | 1 | 5 | 0 | 双端，玩法规则和物品状态由服务端维护 |
| dimblend-craft | 0 | 1 | 0 | 整包双端，配方修改由服务端执行，另有客户端查看器 |
| dimblend-blocks | 1 | 2 | 0 | 双端，方块、菜单、管网 |
| dimblend-radio | 1 | 3 | 0 | 双端，服务端选曲和时间轴，客户端播放 |
| dimblend-carwash | 0 | 0 | 1 | 双端，服务端清洗和污渍，客户端滴水/渲染 |
| dimblend-asyncsave | 0 | 1 | 0 | 逻辑服务端，集成服也执行，专用服可单端部署待验 |
| dimblend-spyglass | 0 | 0 | 1 | 双端，服务端探测，客户端叠加层 |
| dimblend-dragonchase | 0 | 2 | 0 | 双端，服务端追逐、客户端实体和音乐 |
| **九模块小计** | **4** | **18** | **2** |  |
| TrainTripWorld 打包 | 0 | 0 | 4 | 单独计数 |

### 物理端、入口和依赖审计

所有依赖条目的 `side` 是该条依赖关系的适用端。Mod 本体的实际角色来自入口、注册对象和网络握手。以下表中未单列的 `neoforge` / `minecraft` 均为 required/BOTH/NONE。共核对 9 个 `@Mod`、10 份 Mixin 配置、430 项 Mixin 列表条目和 8 个 `IMixinConfigPlugin` 实现。完整目标、订阅和网络注册位置见附录 A。

| 模块 | 入口、侧别与 Phase 1 检查 | 依赖及顺序 |
|---|---|---|
| core | **D0-1**。入口已按物理客户端挂界面。公共 S2C 的处理仍会进入客户端实现，特别是 TimeLock→ClientDayTimeWrite（ClientLevel 和客户端 accessor）、BandTrain→ClientBandTrain（Minecraft）、ForceLoadedSable→renderer。把桥接点集中到 DimBlendClient 安装的普通 Java 接收器，公共注册只留 DTO、通用签名和接收器入口。Mirage 已有接收桥。`dimblend/src/main/java/dimblend/DimBlend.java:58-90`、`dimblend/src/main/java/dimblend/DimBlend.java:199-211`、`dimblend/src/main/java/dimblend/time/TimeLockPayload.java:39-48`、`dimblend/src/main/java/dimblend/client/ClientDayTimeWrite.java:16-23`、`dimblend/src/main/java/dimblend/band/BandTrainPayload.java:48-51`、`dimblend/src/main/java/dimblend/bandrift/ForceLoadedSablePayload.java:90-97`、`dimblend/src/main/java/dimblend/mirage/BandSeamInfoPayload.java:41-44`。 | Twilight Forest、Create、Railways、Deeper and Darker、Aether、Eternal Starlight、Voidscape、BOP 均 required/BOTH/AFTER，TerraBlender、Sable、Simurail 为 optional/BOTH/AFTER。Better Caves 单独验证缺席分支。`dimblend/src/main/templates/META-INF/neoforge.mods.toml:86-188`、`dimblend/src/main/java/dimblend/mixin/BetterCavesMasterControllerMixin.java:13-14`。 |
| experience | **E0-1**。两端都注册的 chassis、tuning、deadman/最低速、horn、nickname、far-curse 中，把直接客户端调用与渲染/声音类型解析移到客户端入口安装的接收器。SophisticatedCore 的 RecipeHelperClientLevelMixin 目标是 common，回退桥检查物理端和客户端执行线程，可把纯客户端注入移进 client 列表并验证服务端配方。`dimblend-experience/src/main/java/dimblend/experience/DimBlend.java:48-120`、`dimblend-experience/src/main/java/dimblend/experience/client/DimBlendClient.java:18`、`dimblend-experience/src/main/java/dimblend/experience/chassis/ChassisNetwork.java:14-22`、`dimblend-experience/src/main/java/dimblend/experience/tuning/TuningNetwork.java:32-50`、`dimblend-experience/src/main/java/dimblend/experience/compat/simurail/TrainDeadmanNetwork.java:16-20`、`dimblend-experience/src/main/java/dimblend/experience/compat/create/TrainHornNetwork.java:16-19`、`dimblend-experience/src/main/java/dimblend/experience/nickname/NicknameNetwork.java:17-21`、`dimblend-experience/src/main/java/dimblend/experience/exploration/ExplorationNetwork.java:16-20`、`dimblend-experience/src/main/java/dimblend/experience/compat/sophisticated/SophisticatedClientLevels.java:25-43`、`dimblend-experience/src/main/resources/dimblend_experience.mixins.json:135`。 | optional/BOTH/AFTER 为 Create、Aeronautics、Carwash、Radio、Sable、Kaleidoscope End、YAT、Cold Sweat。optional/BOTH/NONE 为 CDG、CCA、Jade、Simurail、Factory Blocks。依赖缺席测试重点查有直接引用的 core/Blocks/DragonChase API。`dimblend-experience/src/main/templates/META-INF/neoforge.mods.toml:90-190`、`dimblend-experience/src/main/java/dimblend/experience/DimBlend.java:80-123`、`dimblend-experience/src/main/java/dimblend/experience/chassis/ChassisDragonSpawner.java:18-22`。 |
| craft | 入口装 reload/start 服务端回调。Millstone/Twilight 适配按 ModId，客户端查看器由列表分流。验证少依赖条件和装齐后的配方/查看器。`dimblend-craft/src/main/java/dimblend/craft/DimblendCraft.java:31-48`、`dimblend-craft/src/main/java/dimblend/craft/mixin/DimBlendCraftMixinPlugin.java:31-43`、`dimblend-craft/src/main/resources/dimblend_craft.mixins.json:6-16`。 | 仅基础依赖。Create、森罗、Twilight/TACZ 改写按实际配方键与兼容分支验证。`dimblend-craft/src/main/resources/META-INF/neoforge.mods.toml:66-91`、`dimblend-craft/src/main/java/dimblend/craft/recipe/RecipeEditApplicator.java:150-172`。 |
| blocks | **B0-1**。客户端初始化已有 Dist 检查，管网 common handler 直接调用客户端缓存，改为客户端安装的接收器。专用服实际放置 DumpFunnel（BE 会建 Create ValueBoxTransform 子类，覆盖签名含 PoseStack），验证模型 API 的消费边界，另验 DumpGauge、EnderStorage/CCL 缺席与在位。`dimblend-blocks/src/main/java/dimblend/blocks/DimBlendBlocks.java:27-105`、`dimblend-blocks/src/main/java/dimblend/blocks/compat/rail/TrainTubeLinksPayload.java:138-154`、`dimblend-blocks/src/main/java/dimblend/blocks/compat/create/funnel/DumpFunnelBlockEntity.java:62-80`、`dimblend-blocks/src/main/java/dimblend/blocks/compat/create/funnel/DumpFunnelFilterSlotPositioning.java:41-81`。 | Create、Copycats optional/BOTH/NONE，EnderStorage、CCL、Sable optional/BOTH/AFTER。`dimblend-blocks/src/main/templates/META-INF/neoforge.mods.toml:90-128`。 |
| radio | **R0-1**。common 网络类调用 RadioState/RadioTuneClient。把客户端调用绑定到客户端入口，保留两端协议。RadioNetwork 手动注册入口为空，网络由注解订阅一次。验证无 Create 及装 Create 的组合。`dimblend-radio/src/main/java/dimblend/radio/DimBlendRadio.java:15-30`、`dimblend-radio/src/main/java/dimblend/radio/net/RadioNetwork.java:16-53`、`dimblend-radio/src/main/java/dimblend/radio/net/RadioStatePayload.java:79-83`。 | Sable optional/BOTH/AFTER，Create optional/CLIENT/AFTER。公共 Mixin 两项为 JukeboxBlock，Create 渲染联动在 client 列表。`dimblend-radio/src/main/templates/META-INF/neoforge.mods.toml:87-100`、`dimblend-radio/src/main/resources/dimblend_radio.mixins.json:7-24`。 |
| carwash | 三组 common handlers，FireFighting 按可选检测，滴水入口与订阅有侧保护。无自有 Mixin/包。两组依赖组合覆盖湿海绵、下雨、喷枪。`dimblend-carwash/src/main/java/dimblend/carwash/DimBlendCarwash.java:27-48`、`dimblend-carwash/src/main/java/dimblend/carwash/client/CarwashClientSetup.java:22-36`。 | Create、Copycats、Blocks、Sable required/BOTH，Blocks AFTER，FireFighting optional/BOTH/NONE。`dimblend-carwash/src/main/templates/META-INF/neoforge.mods.toml:36-73`。 |
| asyncsave | 空 Mod 构造，四个公共 Mixin 是 MC 世界/玩家存档。无客户端注册/包。执行 autosave、flush、退出重进。`dimblend-asyncsave/src/main/java/dimblend/asyncsave/DimBlendAsyncSave.java:7-14`、`dimblend-asyncsave/src/main/resources/dimblend_asyncsave.mixins.json:6-11`。 | 仅基础依赖。`dimblend-asyncsave/src/main/templates/META-INF/neoforge.mods.toml:25-40`。 |
| spyglass | 公共网络注册委托到中性的接收器，SpyglassClientSetup 接线。无 Mixin。验证 DS 纯注册和服务端测绘。`dimblend-spyglass/src/main/java/dimblend/spyglass/DimBlendSpyglass.java:11-23`、`dimblend-spyglass/src/main/java/dimblend/spyglass/net/SpyglassNetwork.java:33-60`、`dimblend-spyglass/src/main/java/dimblend/spyglass/net/SpyglassSnapshotHandlers.java:13-25`、`dimblend-spyglass/src/main/java/dimblend/spyglass/client/SpyglassClientSetup.java:17-26`。 | core required/BOTH/NONE。`dimblend-spyglass/src/main/templates/META-INF/neoforge.mods.toml:15-34`。 |
| dragonchase | 实体、声音公共注册，客户端渲染和三个 S2C 消费均检查物理端。无 Mixin。测试专用服真生成龙和跟踪。`dimblend-dragonchase/src/main/java/dimblend/dragonchase/DimBlendDragonChase.java:26-45`、`dimblend-dragonchase/src/main/java/dimblend/dragonchase/DragonChaseRegistries.java:67-76`、`dimblend-dragonchase/src/main/java/dimblend/dragonchase/entity/CrystalBeams.java:61-66`、`dimblend-dragonchase/src/main/java/dimblend/dragonchase/entity/CrystalMountsPayload.java:91-97`、`dimblend-dragonchase/src/main/java/dimblend/dragonchase/music/ChaseMusicStatePayload.java:70-80`。 | core/Sable/Simurail/Create/Copycats/Blocks required/BOTH，core AFTER，其余 NONE。验 Blocks 的注册句柄在消费时可用。`dimblend-dragonchase/src/main/templates/META-INF/neoforge.mods.toml:37-81`。 |

Mixin 插件在早期阶段用 FMLLoader 加载清单与类资源探测。Sodium 插件仅挂 client 列表，Starlight 公共和客户端分流，Sable 插件公共列表全为服务端访问器，Simurail 公共配置 optional。Experience、Blocks、Radio、Craft 插件主要查兼容 Mod 存在性。Craft 的 MillstoneRecipeMixinPlugin 是 DimBlendCraftMixinPlugin 的委托。八个插件均无 FMLEnvironment.dist 检查。已由 client 列表兑现的侧别无需重复开关。Experience 的 Accessories ScreenOpen 是公共网络消息目标，服务端规则留公共列表，界面另有 client 条目。保持注入匹配数，核验缺席分支与真实触发。`dimblend/src/main/resources/dimblend.sodium.mixins.json:4-13`、`dimblend/src/main/resources/dimblend.starlight.mixins.json:4-15`、`dimblend/src/main/resources/dimblend.sable.mixins.json:4-12`、`dimblend/src/main/resources/dimblend.simurail.mixins.json:3-9`、`dimblend-experience/src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java:17-31`、`dimblend-experience/src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java:462-496`、`dimblend-experience/src/main/java/dimblend/experience/mixin/compat/accessories/AccessoriesScreenOpenSurvivalMixin.java:14-27`、`dimblend-craft/src/main/java/dimblend/craft/mixin/DimBlendCraftMixinPlugin.java:25-43`、`dimblend-craft/src/main/java/dimblend/craft/mixin/MillstoneRecipeMixinPlugin.java:21-26`。

## 多人状态与连接生命周期

### dimblend

- **D1-1 · Band、TimeLock 和强加载快照。** BandInfo、BandLane、TimeLock 的发送去重按玩家 UUID，登出或在非 rotating tick 移除。BandLane 用各玩家 X、创造权限和邻带状态，Band 1/Band 5 得到各自 lane。BandTrain 每 20 tick 扫候选，再按玩家 X/Z 选车，登出/换维度清服务端去重。Sable 强加载列表整维度共享，按变化/心跳发，晚入者等心跳，core 在 stop 重置。未注册统一的 respawn 快照。按连接、维度和玩家实例清理发送指纹，login/respawn/dim-change 主动发当前或空快照，复用候选扫描。客户端 KnownBandSize、ClientBandLane、ClientTimeLock 需要 logout/level transition reset。ClientBandTrain 现以 Level 实例延迟重置，Mirage/BandRift 有 LoggingOut。`dimblend/src/main/java/dimblend/band/BandInfoSync.java:23-51`、`dimblend/src/main/java/dimblend/band/BandLaneSync.java:41-79`、`dimblend/src/main/java/dimblend/time/TimeLockSync.java:25-62`、`dimblend/src/main/java/dimblend/band/BandTrainSync.java:49-104`、`dimblend/src/main/java/dimblend/band/BandTrainSync.java:136-145`、`dimblend/src/main/java/dimblend/band/BandTrainLocator.java:42-77`、`dimblend/src/main/java/dimblend/bandrift/ForceLoadedSableSync.java:43-95`、`dimblend/src/main/java/dimblend/bandrift/ForceLoadSyncPlan.java:36-85`、`dimblend/src/main/java/dimblend/DimBlend.java:154-163`、`dimblend/src/main/java/dimblend/band/KnownBandSize.java:14-27`、`dimblend/src/main/java/dimblend/client/ClientBandLane.java:10-28`、`dimblend/src/main/java/dimblend/client/ClientTimeLock.java:25-40`、`dimblend/src/main/java/dimblend/client/ClientBandTrain.java:19-59`、`dimblend/src/main/java/dimblend/client/DimBlendClient.java:46-48`。
- **D1-2 · 当前编组与全服折跃门门控。** Chase 写一个进程级 BandTrainMarker，发送时跳过每人选车，远带 HUD 同样显示追逐警报。门控对全服查任意玩家的 Sable 乘坐/跟随状态，缺同维度、存活和每条加载链过滤。让 marker 绑定 encounter 及订阅范围，折跃资格绑定正在穿门的依赖链。清理 INSIDE/TRACK 的世界生命周期状态。`dimblend/src/main/java/dimblend/api/BandTrainMarker.java:20-32`、`dimblend/src/main/java/dimblend/band/BandTrainSync.java:70-84`、`dimblend/src/main/java/dimblend/band/BandTrainSync.java:117-132`、`dimblend-dragonchase/src/main/java/dimblend/dragonchase/chase/ChaseDirector.java:342-351`、`dimblend/src/main/java/dimblend/worldgen/WarpGateSableCrossing.java:65-76`、`dimblend/src/main/java/dimblend/worldgen/WarpGateSableCrossing.java:114-149`、`dimblend/src/main/java/dimblend/worldgen/WarpGateSableCrossing.java:248-263`。
- **D1-3 · Mirage 公平性和失效边界。** 队列 UUID×side，cache 按 seam，调度有合并及容量。请求验 rotating、seam、side、X≤400、Z≤32 chunks，钳制深宽。未见每人请求频率限制。发送阶段固定总预算并按 map 遍历，单队列可吃完整轮，且只检查 UUID 在线，换维度后仍可收到旧快照。玩家退出不从 queues/pendingJobs/schedule 主动移除，停服和 rotating unload 才批量清。加入每连接代次、维度/距离校验、旧任务取消、round-robin、每人限流和总预算。cache 隔离世界，旧 worker 结果不得进入新会话。Z 差先拓宽算术。客户端已有 LoggingOut 清空 seam、mesh 和 bake。`dimblend/src/main/java/dimblend/mirage/MirageServerManager.java:65-99`、`dimblend/src/main/java/dimblend/mirage/MirageServerManager.java:121-204`、`dimblend/src/main/java/dimblend/mirage/MirageServerManager.java:249-281`、`dimblend/src/main/java/dimblend/mirage/MirageServerManager.java:297-351`、`dimblend/src/main/java/dimblend/client/mirage/ClientMirageManager.java:608-619`。
- **D1-4 · 区域回收上线安全。** 已合并所有在线玩家和 SavedData 离线 UUID 锚点，考虑区块、票据和实体。Sable 以依赖链根 UUID 计时，链退出 eligible 集合时重置。离线保护锚点只写最后位置，无过期语义，长期公开服会积累保护范围。保留 A/B 的保护并集，明确离线锚点保留策略，加 dry-run。删除/撤票时复核当前玩家、chunk 和 Sable 链，验 stop epoch、离线/跨维/中途回场及重启。`dimblend/src/main/java/dimblend/purge/RegionPurgeController.java:144-213`、`dimblend/src/main/java/dimblend/purge/RegionPurgeController.java:295-375`、`dimblend/src/main/java/dimblend/purge/RegionPurgeController.java:554-604`、`dimblend/src/main/java/dimblend/purge/RegionPurgeAnchors.java:23-49`、`dimblend/src/main/java/dimblend/purge/RegionSablePurger.java:111-174`、`dimblend/src/main/java/dimblend/purge/RegionSablePurger.java:673-755`、`dimblend/src/main/java/dimblend/purge/SableForceLoadIdleTracker.java:17-47`。

Voidscape 用 ThreadLocal 位置栈查询当前位置，常规顺序分别 push/pop。测试同一线程顺序运行不同带玩家、嵌套 spawn、死亡和异常退栈。Corridor 防护按 level/pos 执行，覆盖破坏、爆炸和世界生成。站场装配与配额见 E1-3。`dimblend/src/main/java/dimblend/compat/VoidscapeBand.java:37`、`dimblend/src/main/java/dimblend/compat/VoidscapeBand.java:84-163`、`dimblend/src/main/java/dimblend/mixin/voidscape/LevelUtilMixin.java:27-53`、`dimblend/src/main/java/dimblend/DimBlend.java:118-125`、`dimblend/src/main/java/dimblend/compat/CorridorTrackProtector.java:49-85`、`dimblend/src/main/java/dimblend/worldgen/StationDepot.java:58-98`。

### dimblend-experience

- **E1-1 · Deadman、最低速和音频。** Deadman 采样按编组/层级维护，水平面全体非旁观玩家在半径内均算有人照看，缺存活判定。明确驾驶者、乘员、站台旁观者的作用，验无交叉管控。Latch 变更整维度推送，login/dim-change 补发，level unload/stop 清理。MinimumSpeedSync 只比较每维度前值才广播，没有晚入快照或 LAST_SENT 的生命周期清理。补 login/dim-change/respawn 的 latch、minimum-speed 快照，并验证换维、退出后的客户端状态清理。刹车接合及松闸经 TrainBrakeBroadcast 发原版一次性音效。TrainBrakeBroadcast 对原版音效的去重以事件、tick、世界坐标比较，字段为全局且不含维度。同坐标或时钟回拨的新世界可能误消音，写入 level/server identity 并在停止时清。`dimblend-experience/src/main/java/dimblend/experience/compat/simurail/TrainBrakeBroadcast.java:57-106`。`dimblend-experience/src/main/java/dimblend/experience/compat/simurail/TrainDeadmanBrake.java:57-78`、`dimblend-experience/src/main/java/dimblend/experience/compat/simurail/TrainDeadmanBrake.java:277-343`、`dimblend-experience/src/main/java/dimblend/experience/compat/simurail/TrainDeadmanBrake.java:425-435`、`dimblend-experience/src/main/java/dimblend/experience/compat/simurail/TrainDeadmanBrake.java:485-498`、`dimblend-experience/src/main/java/dimblend/experience/compat/simurail/TrainDeadmanSync.java:22-40`、`dimblend-experience/src/main/java/dimblend/experience/compat/simurail/MinimumSpeedSync.java:27-57`。
- **E1-2 · 调参的权威和连接状态。** /dbx tune 与写包均 OP2，范围、可用性、保存回滚和每人 ack 已有，所有在线玩家接收全局快照。SERVER spec 与 Sable/Carwash/Radio 的运行态桥并存。远端客户端会应用部分 Experience 配置和外部桥，Logout 仅清 Spyglass 目录接收器。给远程参数加连接 overlay 与丢弃逻辑，保留本地配置，明确全服规则、客户端偏好与 OP 写权限。验双 OP 修改、保存失败回滚、广播版本与重启。`dimblend-experience/src/main/java/dimblend/experience/tuning/TuningEvents.java:14-26`、`dimblend-experience/src/main/java/dimblend/experience/tuning/TuningNetwork.java:53-111`、`dimblend-experience/src/main/java/dimblend/experience/tuning/TuningSettings.java:79-159`、`dimblend-experience/src/main/java/dimblend/experience/tuning/SableTuningBridge.java:13-74`、`dimblend-experience/src/main/java/dimblend/experience/tuning/CarwashTuningBridge.java:1-13`、`dimblend-radio/src/main/java/dimblend/radio/api/RadioTuning.java:16-77`、`dimblend-experience/src/main/java/dimblend/experience/client/TuningClient.java:43-74`、`dimblend-experience/src/main/java/dimblend/experience/DimBlend.java:166-168`。
- **E1-3 · 底盘选择与站场配额。** UUID→session、一次性 token、实际维度/距离/方块验证已有，退出的 session 由 tick 检测，停服清理。两名玩家可分别拿同一站点 token，最终受服务端执行顺序和方块/构造条件影响。绑定站点版本、到期和已加载区块，原子处理消耗、装配及失败退款。站场按 level 存储，扫描附近玩家，已检查 FULL chunk。轮询 cursor 目前进程级，随世界状态重置。整个盘面使用所有维度中靠玩家的车做全局配额，Band 1 可占 Band 5 的名额。保留总上限，并增加按带/站公平配额。`dimblend-experience/src/main/java/dimblend/experience/chassis/ChassisSelection.java:29-121`、`dimblend-experience/src/main/java/dimblend/experience/chassis/ChassisEvents.java:88-137`、`dimblend-experience/src/main/java/dimblend/experience/chassis/StationDepotAssembly.java:53-117`、`dimblend-experience/src/main/java/dimblend/experience/chassis/StationDepotAssembly.java:547-577`、`dimblend-experience/src/main/java/dimblend/experience/chassis/StationDepotAssemblyData.java:74-75`、`dimblend-experience/src/main/java/dimblend/experience/chassis/StationDepotCarriageBudget.java:95-167`。
- **E1-4 · 二段跳服务端验真。** 包来自自身，禁止乘坐/飞行/旁观/死亡，有 attachment 单次门。消费仍没核验已离地或流体/攀爬状态，Tick Pre 会在这些状态重新充能。复用充能规则并加入服务端 tick 窗口，再重置坠落距离，保留延迟容差。`dimblend-experience/src/main/java/dimblend/experience/jump/MidAirJumpNetwork.java:28-60`。
- **E1-5 · 昵称快照重连。** 服务端 SavedData 是共享 item ID 昵称表，权限可配，login 守 Config flag。客户端静态缓存没有列入 LoggingOut，进入禁用昵称的第二台服务器可能保持上一服表。补 disable/login 发空快照和 logout reset。`dimblend-experience/src/main/java/dimblend/experience/nickname/NicknameActions.java:32-79`、`dimblend-experience/src/main/java/dimblend/experience/nickname/NicknameStore.java:20-49`、`dimblend-experience/src/main/java/dimblend/experience/nickname/NicknameSync.java:18-24`、`dimblend-experience/src/main/java/dimblend/experience/nickname/ClientNicknames.java:17-39`、`dimblend-experience/src/main/java/dimblend/experience/client/DimBlendClient.java:65-76`。

| 兼容路径 | 多人结论和验收 |
|---|---|
| Corridor、Death | Corridor 按地图坐标。Death 对事件玩家处理掉落、经验和 clone。DepthCurse 已有 login/respawn/换维度快照。验一人睡觉、死亡、归队，另一人的诅咒独立。`dimblend/src/main/java/dimblend/compat/CorridorTrackProtector.java:49-83`、`dimblend-experience/src/main/java/dimblend/experience/exploration/DeathRules.java:32-58`、`dimblend-experience/src/main/java/dimblend/experience/exploration/DepthCurse.java:99-121`。 |
| Coupler | 状态属于 bogey/车钩 BE，core Simurail 补缺失 partner，交互上下文有 ThreadLocal。测跨带、对端卸载、wrench 清上下文、停服重开。`dimblend/src/main/java/dimblend/mixin/simurail/AutomaticCouplerDependencyMixin.java:28-51`、`dimblend-experience/src/main/java/dimblend/experience/mixin/compat/simurail/AutomaticCouplerChargeMixin.java:39-74`、`dimblend-experience/src/main/java/dimblend/experience/compat/simurail/SimurailBlockGuard.java:51-129`。 |
| Doll | 以 ticker、seat、doll 和操作玩家菜单定位。测两人并发请求、移除 doll 或换维时关菜单，确认请求对应玩家与实际菜单。`dimblend-experience/src/main/java/dimblend/experience/compat/create/stockkeeper/DollStockKeeperCompat.java:36-79`、`dimblend-experience/src/main/java/dimblend/experience/compat/dolls/DollStockKeeperInteraction.java:27-92`、`dimblend-experience/src/main/java/dimblend/experience/mixin/compat/create/stockkeeper/DollStockTickerBlockEntityMixin.java:20-32`。 |
| Thirst、ColdSweat | YAT 启动和 tags 重载覆写共享食物/饮品表。ColdSweat 热源为共享规则，查询用对应世界和已在位区块。测水壶纯度、睡眠渴度、异带热源、两次集成服启动时覆写幂等。`dimblend-experience/src/main/java/dimblend/experience/compat/yat/EdibleThirstOverrides.java:47-110`、`dimblend-experience/src/main/java/dimblend/experience/mixin/compat/yat/SleepThirstSuspensionMixin.java:13-19`、`dimblend-experience/src/main/java/dimblend/experience/compat/coldsweat/ColdSweatHeatSources.java:206-221`、`dimblend-experience/src/main/java/dimblend/experience/compat/coldsweat/ColdSweatHeatSources.java:315-322`。 |
| TACZ、Gunsmith | 检视和弹匣余量 HUD 是客户端态。换弹期间及完成后 3 秒显示弹药数。枪械切换和退出清理 HUD 状态。Gunsmith 的开火、近战、换弹与耐久依靠实体、物品和服务端注入。测双人换弹、击杀、切槽、重连。第三方协议入口另做回归。`dimblend-experience/src/main/java/dimblend/experience/compat/tacz/TaczReloadInspectClient.java:29-65`、`dimblend-experience/src/main/java/dimblend/experience/mixin/compat/gunsmith/GunsmithServerReloadMixin.java:30-48`、`dimblend-experience/src/main/java/dimblend/experience/mixin/compat/gunsmith/GunsmithBulletDamageMixin.java:36-66`、`dimblend-experience/src/main/java/dimblend/experience/compat/gunsmith/GunsmithRuntime.java:27-78`。 |
| Spawner、Hopper | 波次和 TrialSpawner retire 用目标实例状态。Hopper 走当前容器、目标位置和 tick。测两带独立刷怪笼、两玩家触发同笼、不同车体漏斗拆装和并发容器交互。`dimblend-experience/src/main/java/dimblend/experience/mixin/BaseSpawnerWaveLimitMixin.java:51-132`、`dimblend-experience/src/main/java/dimblend/experience/mixin/TrialSpawnerRetireMixin.java:32-58`、`dimblend-experience/src/main/java/dimblend/experience/mixin/HopperBlockEntityTransferMixin.java:26-64`、`dimblend-experience/src/main/java/dimblend/experience/mixin/HopperBlockEntitySpeedMixin.java:19-41`。 |

Experience 的 LoggingOut 覆盖 FarCurse、Deadman、TACZ、MinimumSpeed、Horn和诊断，Headlight 有单独 listener，Tuning 只拆 Spyglass 的临时接收器。`dimblend-experience/src/main/java/dimblend/experience/client/DimBlendClient.java:65-76`、`dimblend-experience/src/main/java/dimblend/experience/client/headlight/HeadlightRenderer.java:62`、`dimblend-experience/src/main/java/dimblend/experience/client/TuningClient.java:43-46`。

### dimblend-blocks

- **B1-1 · 管网缓存生命周期。** 真实链接是 per-level SavedData，每名客户端收到该维度公共拓扑、池状态和自己的 selection。已有 login/dim-change、客户端 Logout 清两份缓存。服务端 PENDING、POOL_DIRTY、CACHE 和 cacheLevel 为静态，selection 为 UUID map。实现 level-owned runtime 清理、同服 respawn 快照、维度切换/退出即时清 selection，以及停服时清 BE teardown 队列。离线 prune 和超时仍用作兜底。验证玩家同时两端选链、同坐标不同维度、删除区块、重启和断线。`dimblend-blocks/src/main/java/dimblend/blocks/compat/rail/TrainTubeNetworkManager.java:50-123`、`dimblend-blocks/src/main/java/dimblend/blocks/compat/rail/TrainTubeNetworkManager.java:436-454`、`dimblend-blocks/src/main/java/dimblend/blocks/compat/rail/TrainTubeLinkInteraction.java:48-53`、`dimblend-blocks/src/main/java/dimblend/blocks/compat/rail/TrainTubeLinkInteraction.java:186-222`、`dimblend-blocks/src/main/java/dimblend/blocks/compat/rail/TrainTubeLinksPayload.java:157-167`、`dimblend-blocks/src/main/java/dimblend/blocks/compat/rail/client/TrainTubeClient.java:27-37`、`dimblend-blocks/src/main/java/dimblend/blocks/compat/rail/TrainTubePlacementGuard.java:25-52`。
- **B1-2 · 放置队列与 EnderChest 共享规则。** Guard 的全局 PENDING 存实际 ServerLevel/实体，通常每 tick 清空，未绑定 stop/unload。teardown 只检查当前位置方块类型，身份对照要带本次放置的 BE 或版本，避免同 tick 重放置仍按旧任务拆除退款。MountedStorage 使用 EnderStorage server 实例按 Frequency 取库存，这是同频道共享语义，验证私有频道和玩家归属透传、两客户端同时开同仓和拆卸重挂，保持旧存档频道归属。`dimblend-blocks/src/main/java/dimblend/blocks/compat/enderstorage/TrainEnderChestGuard.java:25-76`、`dimblend-blocks/src/main/java/dimblend/blocks/compat/enderstorage/TrainEnderChestMountedStorage.java:37-99`、`dimblend-blocks/src/main/java/dimblend/blocks/DimBlendBlocks.java:93-105`。

DumpGauge 的指令按客户端开 UI、服务端实际改过滤/频率或开菜单分流。DumpFunnel 冷却和 totals 缓存属于单个 BE，转移在服务端 tick，Copycat 模型刷新队列消耗时校验当前 Level 与 BE identity。加入 respawn/level unload 之后的真实菜单和渲染检查，Copycat 可在 LoggingOut 即释放待刷新 BE。LavaQuenchSmokeTrail 已在 ServerStopping 清理。`dimblend-blocks/src/main/java/dimblend/blocks/compat/deployer/DumpGaugeInteraction.java:49-74`、`dimblend-blocks/src/main/java/dimblend/blocks/compat/create/funnel/DumpFunnelBlockEntity.java:49-55`、`dimblend-blocks/src/main/java/dimblend/blocks/compat/create/funnel/DumpFunnelBlockEntity.java:92-139`、`dimblend-blocks/src/main/java/dimblend/blocks/client/CopycatLoadRenderRefresh.java:16-42`、`dimblend-blocks/src/main/java/dimblend/blocks/fragile/LavaQuenchSmokeTrail.java:90-97`。

### dimblend-radio

- **R1-1 · RadioHello 曲库信任。** 任意已连玩家提交曲库，decoder 双层计数和字符串用通用读法，无产品大小上限，merge 接受客户端新 hash 和更长时长，且 onHello 扫全部维度。改成服务端曲库/管理员白名单为唯一选曲来源，客户端只报可播 hash 或版本，限制 station/条目/字节/时长、去重、每连接发送预算。维持缺歌客户端的本地提示。`dimblend-radio/src/main/java/dimblend/radio/net/RadioHelloPayload.java:26-42`、`dimblend-radio/src/main/java/dimblend/radio/net/RadioHelloPayload.java:64-69`、`dimblend-radio/src/main/java/dimblend/radio/RadioCatalog.java:27-30`、`dimblend-radio/src/main/java/dimblend/radio/RadioCatalog.java:68-87`、`dimblend-radio/src/main/java/dimblend/radio/server/RadioSync.java:119-124`。
- **R1-2 · RadioTune 的目标范围。** Request 要空手、已加载 jukebox 和 radio 条件，缺距离、交互权限和 rate limit。Edit 要 OP2、目标 jukebox 和有限范围值，但先直接读位置 BE，缺 loaded/距离/有效会话检查。位置级设置与全局设置分开授权，服务端验证持有交互会话、实际维度、加载状态、距离及 server 权限。`dimblend-radio/src/main/java/dimblend/radio/server/RadioTuneService.java:30-76`、`dimblend-radio/src/main/java/dimblend/radio/server/RadioTuneService.java:79-134`。
- **R1-3 · Radio 的连接/服务器生命周期。** 各个 jukebox 按维度位置广播，login、换维、respawn 都触发当前维度全量重播，已有玩家也会被重发。曲库 LENGTHS、serverScanned、广播诊断和时钟是进程级，RadioState.STATES 仅用维度名与位置做 key，配置卸载只重置 RadioLiveSettings。把入场全量发给触发的玩家，按服务器实例管理电台、逻辑时钟和目录。`dimblend-radio/src/main/java/dimblend/radio/RadioState.java:16-47`、`dimblend-radio/src/main/java/dimblend/radio/server/RadioClock.java:20-39`、`dimblend-radio/src/main/java/dimblend/radio/server/RadioSync.java:302-316`。客户端 null-level tick 清播放和 ClientRadioState，并按维度清快照，未找到专门的 LoggingOut listener。显式清会话状态、异步播放请求和临时 UI，保留纯内容缓存时校验缓存键。服务端在各自生命周期重建曲库并丢弃旧扫描结果。声学 bake 使用集成服入口，远程连接的声学模式待实机验收。`dimblend-radio/src/main/java/dimblend/radio/server/RadioSync.java:42-65`、`dimblend-radio/src/main/java/dimblend/radio/server/RadioSync.java:100-152`、`dimblend-radio/src/main/java/dimblend/radio/RadioCatalog.java:27-30`、`dimblend-radio/src/main/java/dimblend/radio/RadioCatalog.java:91-107`、`dimblend-radio/src/main/java/dimblend/radio/RadioServerConfig.java:78-87`、`dimblend-radio/src/main/java/dimblend/radio/client/RadioController.java:64-142`、`dimblend-radio/src/main/java/dimblend/radio/client/AcousticBakeScheduler.java:508-516`。

### dimblend-carwash、asyncsave、spyglass

- **W2-1 · 清洗事件与渲染生命周期。** Carwash 污渍按车厢 BE，手洗的修改走 ServerLevel，喷枪待处理按 ServerLevel 使用弱键，在 level post tick 消耗。加明确的 unload/stop 清队列并测试异步 nozzle 回调不携带已关闭 level。客户端滴水用 LevelEvent.Unload 清理，验断线、换服和同维度重连。`dimblend-carwash/src/main/java/dimblend/carwash/server/ChassisTravelGrime.java:33-86`、`dimblend-carwash/src/main/java/dimblend/carwash/server/ChassisHandInteractions.java:30-103`、`dimblend-carwash/src/main/java/dimblend/carwash/server/ChassisSprayWashQueue.java:21-48`、`dimblend-carwash/src/main/java/dimblend/carwash/client/CreativeSlabDripClient.java:159-168`。
- **A1-1 · 异步保存的多人边界。** 正常路径每玩家 UUID 文件去重，服务端做快照，后台单 writer。load 和同步存档窗口先 drain 全局队列，重连玩家要等其他玩家的积压。验证成批退出再快速重连时的最大等待、保存失败时可见性、磁盘错误和强制关停一致性。应明确 flush 成功语义和失败计数，改造时保证同路径快照顺序不回退。有写失败须在管理员侧可观察。确认 sync 窗口异常路径归还 ThreadLocal，线程名筛选也需专用服实测。NeoForge stop 先 saveAll/removeAll，再执行 flush 入口，因此测试确认停服前排队的玩家存档也已写完。WorldGenSettingsTagCache 比较 WorldOptions 和 dimensions registry 的身份并复制 NBT，再用连接两个不同世界确认隔离。`neoforge-21.1.249-sources.jar!/net/minecraft/server/MinecraftServer.java:592-625`、`dimblend-asyncsave/src/main/java/dimblend/asyncsave/WorldGenSettingsTagCache.java:28-54`。无客户端包或断线缓存。`dimblend-asyncsave/src/main/java/dimblend/asyncsave/AsyncSaveQueue.java:24-94`、`dimblend-asyncsave/src/main/java/dimblend/asyncsave/SaveMode.java:13-33`、`dimblend-asyncsave/src/main/java/dimblend/asyncsave/mixin/PlayerDataStorageMixin.java:34-69`、`dimblend-asyncsave/src/main/java/dimblend/asyncsave/mixin/LevelStorageAccessMixin.java:27-44`、`dimblend-asyncsave/src/main/java/dimblend/asyncsave/mixin/MinecraftServerSaveMixin.java:18-43`。
- **S2-1 · 测绘任务和编辑配置。** service 随 server 实例，按 UUID/新序列、维度/范围检查结果，退出/停服撤销，客户端 Logout/Unload 清所有 HUD/cache。编辑源列表 OP2，改后 invalidateAll，目录/ack 只回操作者。保留结构读取的 worker 探测与 client Tuning 解耦，验 A/B 分带、换维后迟到包、重连扫描、频繁镜头进出与服务器 I/O 总配额。两个管理员打开目录时如需实时一致，增加 config revision 和失效/刷新。`dimblend-spyglass/src/main/java/dimblend/spyglass/server/SpyglassServerService.java:82-134`、`dimblend-spyglass/src/main/java/dimblend/spyglass/server/SpyglassServerService.java:192-243`、`dimblend-spyglass/src/main/java/dimblend/spyglass/server/SpyglassServerService.java:518-556`、`dimblend-spyglass/src/main/java/dimblend/spyglass/server/SpyglassSourceService.java:30-77`、`dimblend-spyglass/src/main/java/dimblend/spyglass/client/SpyglassClientState.java:142-179`。

### dimblend-dragonchase

- **G1-1 · 追逐是整张 rotating 的共享事件。** ChaseDirector 驱动一个 rotating SavedData，按力加载的同走廊车体选前导/目标。Prologue、巢车和 boss phase 共用该状态。阶段音乐整维度广播，Band 1 即使远离 Band 5 也会收到。设计保持每世界一次剧情时，事件持久化照旧，把音乐/提示/目标绑定 encounter 的编组、区间与订阅者。SpawnRule 的三项 volatile 字段合成单个不可变快照并含世界身份，避免世界生成线程同时读取不同批相位和坐标。`dimblend-dragonchase/src/main/java/dimblend/dragonchase/chase/ChaseSpawnRule.java:30-68`。验迟到编队、两车竞争、目标死亡或退出后的迁移，以及无人参与时暂停或安全 cleanup。`dimblend-dragonchase/src/main/java/dimblend/dragonchase/chase/ChaseDirector.java:116-193`、`dimblend-dragonchase/src/main/java/dimblend/dragonchase/chase/ChaseDirector.java:458-497`、`dimblend-dragonchase/src/main/java/dimblend/dragonchase/chase/ChaseDirector.java:591-622`、`dimblend-dragonchase/src/main/java/dimblend/dragonchase/music/ChaseMusicStatePayload.java:88-100`。
- **G1-2 · 晚入/重生和奖励结算。** 音乐有 login/dim-change，晶体挂接用维度 delta 和两种生命周期定向补发，beam 按实体跟踪，追踪开始补发已有数据。呼吸幕粒子按附近玩家发送，区域伤害/效果据 encounter/车辆更新。验 B 中途加入、重生、换维即清缓存并复原 UI、音乐和光束。奖励在巢车生成，成就按范围授予，世代推进。明确共享奖励领取机制和参与范围、胜败/卸载和重启后的幂等结算，验奖励一次、车厢/票据/龙与呼吸区域都收尾。客户端已有 beam、mount、music LoggingOut。CrystalMountsSync 还持有静态 ServerLevel 和上次列表，改为世界状态并在 unload/stop 清理。`dimblend-dragonchase/src/main/java/dimblend/dragonchase/carriage/CrystalMountsSync.java:38-55`。`dimblend-dragonchase/src/main/java/dimblend/dragonchase/chase/ChaseDirector.java:768-798`、`dimblend-dragonchase/src/main/java/dimblend/dragonchase/chase/ChaseDirector.java:830-850`、`dimblend-dragonchase/src/main/java/dimblend/dragonchase/chase/ChaseDirector.java:973-999`、`dimblend-dragonchase/src/main/java/dimblend/dragonchase/chase/ChaseBreathZones.java:40-96`、`dimblend-dragonchase/src/main/java/dimblend/dragonchase/carriage/CarriageBootstrap.java:30-54`、`dimblend-dragonchase/src/main/java/dimblend/dragonchase/carriage/CrystalMountsSync.java:47-66`、`dimblend-dragonchase/src/main/java/dimblend/dragonchase/entity/ChaseDragon.java:1091-1101`、`dimblend-dragonchase/src/main/java/dimblend/dragonchase/client/DragonChaseClient.java:20-27`、`dimblend-dragonchase/src/main/java/dimblend/dragonchase/client/music/ClientChaseMusicController.java:60-64`。

### dimblend-craft 与 NeoForge 配方顺序

**C1-1 · 晚期编辑只接初次 ServerStarted。** 常规 recipe edit 和 tag 过滤先于专用服登录或 /reload 的原版配方包。lateEdits 单独在 ServerStarted 处理上游额外配方，/reload 会换全新的 manager，原调用点不重入。整合包 Sentry Mechanical Arm 1.3.6 的 DynamicRecipeManager.java:45-63 只在 ServerAboutToStartEvent 建动态配方，injectRecipes 的字节码从 byType 取全集并在偏移 51 调 replaceRecipes，使 byName 同步更新。SentryRecipeHandler.java:16 的 reload handler 只记日志。正常 /reload 后动态条目会消失，现规则注释已明确此行为。如果专用服需要无重启保留弹药切削，先以正式的上游加载入口或版本固定的集成在新 manager 重建动态内容，再运行本地改写，位置需早于 PlayerList 发包，并保证重载不重复注入。`sentrymechanicalarm-neoforge-1.21.1-1.3.6.jar!/euphy/upo/sentrymechanicalarm/recipe/DynamicRecipeManager.class:45-63`、`sentrymechanicalarm-neoforge-1.21.1-1.3.6.jar!/euphy/upo/sentrymechanicalarm/recipe/DynamicRecipeManager.class:524-539`、`sentrymechanicalarm-neoforge-1.21.1-1.3.6.jar!/euphy/upo/sentrymechanicalarm/recipe/SentryRecipeHandler.class:16`。Craft 无自有客户端网络静态缓存，客户端 RecipeManager 由原版包替换。`dimblend-craft/src/main/java/dimblend/craft/DimblendCraft.java:36-48`、`dimblend-craft/src/main/java/dimblend/craft/recipe/RecipeEditRules.java:621-637`、`dimblend-craft/src/main/java/dimblend/craft/recipe/RecipeEditReloadListener.java:22-37`、`dimblend-craft/src/main/java/dimblend/craft/recipe/RecipeIngredientReloadFilter.java:14-29`。

以下行号均来自 `E:\misc\dimblend\build\moddev\artifacts\neoforge-21.1.249-sources.jar` 的条目正文。

1. `net/minecraft/server/ReloadableServerResources.java:43-53` 构造本次 manager，`net/minecraft/server/ReloadableServerResources.java:76-85` 列原版 listeners，`net/minecraft/server/ReloadableServerResources.java:110-124` 把 NeoForge AddReloadListenerEvent 回调所得 listener 追加到列表。`net/minecraft/server/packs/resources/SimpleReloadInstance.java:58-92` 通过前序 future 串行 apply。`net/minecraft/world/item/crafting/RecipeManager.java:49-76` 先构建原版表，然后 Craft listener 在该 manager 上改写，replaceRecipes 重新构建按类型与 ID 的视图。`dimblend-craft/src/main/java/dimblend/craft/recipe/RecipeEditApplicator.java:175-194`、`net/minecraft/world/item/crafting/RecipeManager.java:165-177`。
2. `net/minecraft/server/MinecraftServer.java:1504-1543` 完成 reload 之后安装新 resources，绑定 tags，再 PlayerList.reloadResources。`net/minecraft/server/ReloadableServerResources.java:139-144` 发 SERVER_DATA_LOAD tags 更新，Craft 在该事件应用依赖标签的过滤。`net/minecraft/server/players/PlayerList.java:915-927` 先发 OnDatapackSyncEvent(null)，随后 tags、以新 manager.getOrderedRecipes 构包、逐人发包和 recipe book。
3. 进服 `net/minecraft/server/players/PlayerList.java:195-212` 先发 OnDatapackSyncEvent(player)，随即从服务器当前 manager 获取已排序 recipes，再 recipe book。`net/minecraft/client/multiplayer/ClientPacketListener.java:1584-1587` 在客户端线程以包内容替换 manager。无需为常规配方改写新增自定义包。初次点火线在 MinecraftServer.runServer 初始化后发 ServerStartedEvent，随后进入 tick。RecipeManager.getOrderedRecipes 读 byType，Craft 的 getRecipes 读 byName，两个视图经 replaceRecipes 同时更新。验初次客户端得到改写结果，以及 /reload 后动态条目按制定的预期处理。`net/minecraft/server/MinecraftServer.java:674-686`、`net/neoforged/neoforge/server/ServerLifecycleHooks.java:112-114`、`net/minecraft/world/item/crafting/RecipeManager.java:147-177`。
4. 验收在同一次专用服中记录启动后、两客户端已连、/reload 完成以及 C 晚入的 recipe ID 集哈希与关键优先顺序。至少覆盖新增/删除/挪序、TACZ 物品过滤和 tag 后的火车外壳过滤。对 Create、JEI/Twilight 和 TACZ 分别实际做一次工作台/查看器操作，捕捉第三方独立缓存行为。`dimblend-craft/src/main/java/dimblend/craft/recipe/RecipeEditReloadListener.java:33-37`、`dimblend-craft/src/main/java/dimblend/craft/recipe/RecipeIngredientReloadFilter.java:23-29`、`dimblend-craft/src/main/java/dimblend/craft/recipe/RecipeEditApplicator.java:155-187`。

## 自定义网络包和权限

源树共 **35** 个 CustomPacketPayload，全部 PLAY，**24 S2C、11 C2S**。Carwash、Craft、AsyncSave 为 0。下面每一行的版本是实际 registrar 字符串，同一模块可有多个版本。NeoForge 同时注册方向和 codec，默认 MAIN handler、非 optional，按 channel 和 version 握手。保留双端注册，两个方向的消费端分流。在此版本不要靠跳过 DS 上的 playToClient 注册来隔离客户端实现。参考 `neoforge-21.1.249-sources.jar!/net/neoforged/neoforge/network/registration/PayloadRegistrar.java:27-53`、`neoforge-21.1.249-sources.jar!/net/neoforged/neoforge/network/registration/PayloadRegistrar.java:145-169`、`neoforge-21.1.249-sources.jar!/net/neoforged/neoforge/network/registration/NetworkRegistry.java:123-146`、`neoforge-21.1.249-sources.jar!/net/neoforged/neoforge/network/registration/NetworkRegistry.java:203-225`、`neoforge-21.1.249-sources.jar!/net/neoforged/neoforge/network/registration/NetworkRegistry.java:339-403`。

表中「本人」表示 S2C 用 sendToPlayer 或 player.connection.send 的单连接。「维度」表示 sendToPlayersInDimension 或 level.players 逐一 sendToPlayer。「全体」表示服务器在线列表逐一 sendToPlayer。全表没有使用 sendToAllPlayers 的自有发送点。C2S 使用客户端 sendToServer，服务器从 IPayloadContext 获取已认证 sender。权限列逐项写 OP、距离及归属，目标为本人或全局配置时标注适用范围。

| 模块 | Payload / Flow / 版本 | 触发与实际发送范围 | C2S 校验或客户端断线清理 |
|---|---|---|---|
| core | BandInfoPayload · S2C · 4 | rotating 玩家 tick 按带宽变化，本人。`dimblend/src/main/java/dimblend/band/BandInfoPayload.java:20-29`、`dimblend/src/main/java/dimblend/band/BandInfoSync.java:27-46` | KnownBandSize 静态量，缺 logout reset，D1-1。 |
| core | BandLanePayload · S2C · 4 | 玩家带区/权限变化，本人。`dimblend/src/main/java/dimblend/band/BandLanePayload.java:25-35`、`dimblend/src/main/java/dimblend/band/BandLaneSync.java:45-79` | ClientBandLane 静态量，缺 logout reset，D1-1。 |
| core | BandTrainPayload · S2C · 4 | 20 tick 扫描后按玩家变化，本人。`dimblend/src/main/java/dimblend/band/BandTrainPayload.java:29-45`、`dimblend/src/main/java/dimblend/band/BandTrainSync.java:57-102` | 换 Level 延迟 reset，缺显式 logout，D1-1/2。 |
| core | ForceLoadedSablePayload · S2C · 4 | Sable 列表变化/心跳，维度 sendToPlayersInDimension。`dimblend/src/main/java/dimblend/bandrift/ForceLoadedSablePayload.java:34-40`、`dimblend/src/main/java/dimblend/bandrift/ForceLoadedSableSync.java:68-95` | BandRift logout 清理相关状态。`dimblend/src/main/java/dimblend/client/bandrift/BandRiftRenderer.java:195-205`。 |
| core | TimeLockPayload · S2C · 4 | rotating 玩家目标时间变化，本人。`dimblend/src/main/java/dimblend/time/TimeLockPayload.java:21-31`、`dimblend/src/main/java/dimblend/time/TimeLockSync.java:29-46` | ClientTimeLock 缺集中 logout，D1-1。 |
| core | MirageChunkPayload · S2C · 4 | worker/cache 返回，受每 tick 总预算限制，本人。`dimblend/src/main/java/dimblend/mirage/MirageChunkPayload.java:36-48`、`dimblend/src/main/java/dimblend/mirage/MirageServerManager.java:297-318`、`dimblend/src/main/java/dimblend/mirage/MirageServerManager.java:352-354` | Mirage LoggingOut 清场景。`dimblend/src/main/java/dimblend/client/mirage/ClientMirageManager.java:608-619`。 |
| core | BandSeamInfoPayload · S2C · 4 | 每次通过校验的请求先回 seam lane，本人。`dimblend/src/main/java/dimblend/mirage/BandSeamInfoPayload.java:20-33`、`dimblend/src/main/java/dimblend/mirage/MirageServerManager.java:150-154`、`dimblend/src/main/java/dimblend/mirage/MirageServerManager.java:356-358` | 同 Mirage reset。 |
| core | MirageRequestPayload · C2S · 4 | 客户端靠近 seam 请求。本端送服。`dimblend/src/main/java/dimblend/client/mirage/ClientMirageManager.java:298-311`、`dimblend/src/main/java/dimblend/mirage/MirageRequestPayload.java:24-50` | 距离/维度/side/边界有校验。无 OP，公共可见地形无需玩家产权。缺 rate/连接代次，D1-3。`dimblend/src/main/java/dimblend/mirage/MirageServerManager.java:121-161`。 |
| experience | TuningEditPayload · C2S · 34 | 调参热键、滑块或刷新，本端送服。`dimblend-experience/src/main/java/dimblend/experience/tuning/TuningEditPayload.java:10-20`、`dimblend-experience/src/main/java/dimblend/experience/client/TuningClient.java:49-55`、`dimblend-experience/src/main/java/dimblend/experience/client/TuningScreen.java:263-266` | OP2，白名单、有效值、可用性，服务端保存失败回滚。全局操作距离/产权不适用。`dimblend-experience/src/main/java/dimblend/experience/tuning/TuningNetwork.java:53-95`。 |
| experience | TuningSnapshotPayload · S2C · 34 | login/open/失败本人，编辑成功逐人发全体并区分 ack。`dimblend-experience/src/main/java/dimblend/experience/tuning/TuningSnapshotPayload.java:12-20`、`dimblend-experience/src/main/java/dimblend/experience/tuning/TuningEvents.java:24-27`、`dimblend-experience/src/main/java/dimblend/experience/tuning/TuningNetwork.java:53-111` | 远服参数缺完整 reset，E1-2。 |
| experience | PerfCheckRequestPayload · C2S · 34 | 性能面板提交读取/fix，本端送服。`dimblend-experience/src/main/java/dimblend/experience/tuning/perf/PerfCheckRequestPayload.java:10-18`、`dimblend-experience/src/main/java/dimblend/experience/client/PerfChecklistScreen.java:102-106` | OP2、fix ID 解析/白名单，全局诊断距离/产权不适用。加管理员节流。`dimblend-experience/src/main/java/dimblend/experience/tuning/perf/PerfCheckService.java:11-27`。 |
| experience | PerfCheckReportPayload · S2C · 34 | 性能收集或错误，本人。`dimblend-experience/src/main/java/dimblend/experience/tuning/perf/PerfCheckReportPayload.java:12-22`、`dimblend-experience/src/main/java/dimblend/experience/tuning/perf/PerfCheckService.java:11-27` | 仅当前 UI 接收消费。`dimblend-experience/src/main/java/dimblend/experience/client/TuningClient.java:77-81`。 |
| experience | NicknameEditPayload · C2S · 1 | 对当前主手物品类型编辑/清除，本端送服。`dimblend-experience/src/main/java/dimblend/experience/nickname/NicknameEditPayload.java:16-44`、`dimblend-experience/src/main/java/dimblend/experience/client/NicknameScreen.java:114-125` | 配置权限（核验 hasPermissions）、长度、服务端主手。无距离，主手控制已有，修改对象为全局 item ID。`dimblend-experience/src/main/java/dimblend/experience/nickname/NicknameActions.java:32-79`。 |
| experience | NicknameSyncPayload · S2C · 1 | login 本人，修改逐人发全体。`dimblend-experience/src/main/java/dimblend/experience/nickname/NicknameSyncPayload.java:20-43`、`dimblend-experience/src/main/java/dimblend/experience/nickname/NicknameSync.java:18-24` | ClientNicknames 缺 reset，E1-5。 |
| experience | MidAirJumpPayload · C2S · 1 | 空中按键，本端送服。`dimblend-experience/src/main/java/dimblend/experience/jump/MidAirJumpPayload.java:18-27`、`dimblend-experience/src/main/java/dimblend/experience/mixin/client/LocalPlayerMidAirJumpMixin.java:104` | 自身权限，无 OP/距离概念，状态及使用次数部分验证，缺服务端离地/流体/攀爬核验，E1-4。`dimblend-experience/src/main/java/dimblend/experience/jump/MidAirJumpNetwork.java:45-60`。 |
| experience | CurseClickPayload · C2S · 1 | 客户端鼠标点击，本端送服。`dimblend-experience/src/main/java/dimblend/experience/curse/CurseClickPayload.java:17-34`、`dimblend-experience/src/main/java/dimblend/experience/mixin/client/MouseClickMixin.java:47` | 仅自己的携带物，服务端资格/UUID 限流，logout 清限流。无 OP，距离/其他玩家产权不适用。`dimblend-experience/src/main/java/dimblend/experience/curse/CurseEvents.java:95-142`。 |
| experience | FarCurseTierPayload · S2C · 1 | tick 值变化和 login/respawn/维度，本人。`dimblend-experience/src/main/java/dimblend/experience/exploration/FarCurseTierPayload.java:16-33`、`dimblend-experience/src/main/java/dimblend/experience/exploration/DepthCurse.java:77`、`dimblend-experience/src/main/java/dimblend/experience/exploration/DepthCurse.java:99-122` | ClientFarCurseTier.logout。`dimblend-experience/src/main/java/dimblend/experience/client/DimBlendClient.java:67-69`。 |
| experience | ChassisChoicePayload · C2S · 2 | 确定/关闭选车界面，本端送服。`dimblend-experience/src/main/java/dimblend/experience/chassis/ChassisChoicePayload.java:18-24`、`dimblend-experience/src/main/java/dimblend/experience/client/ChassisScreen.java:124`、`dimblend-experience/src/main/java/dimblend/experience/client/ChassisScreen.java:160` | session 属 sender/一次性 nonce，维度、距离、角色/预设门，未见站点所有者或保护插件权限。普通玩家功能，无普遍 OP 门，E1-3。`dimblend-experience/src/main/java/dimblend/experience/chassis/ChassisSelection.java:58-112`。 |
| experience | ChassisScreenPayload · S2C · 2 | 打开和失效关闭，本人。`dimblend-experience/src/main/java/dimblend/experience/chassis/ChassisScreenPayload.java:17-23`、`dimblend-experience/src/main/java/dimblend/experience/chassis/ChassisSelection.java:73-78`、`dimblend-experience/src/main/java/dimblend/experience/chassis/ChassisSelection.java:114-120` | 当前客户端 screen/token，无单独缓存 reset，断线/换场关闭需验。`dimblend-experience/src/main/java/dimblend/experience/chassis/ChassisNetwork.java:21-22`。 |
| experience | DeadmanLatchPayload · S2C · 2 | latch 变更 sendToPlayersInDimension，login/dim-change 本人。`dimblend-experience/src/main/java/dimblend/experience/compat/simurail/DeadmanLatchPayload.java:26-54`、`dimblend-experience/src/main/java/dimblend/experience/compat/simurail/TrainDeadmanSync.java:22-40` | ClientDeadmanLatch reset。`dimblend-experience/src/main/java/dimblend/experience/client/DimBlendClient.java:67-70`。 |
| experience | MinimumSpeedActivePayload · S2C · 2 | level tick 列表变化，维度逐人。`dimblend-experience/src/main/java/dimblend/experience/compat/simurail/MinimumSpeedActivePayload.java:19-46`、`dimblend-experience/src/main/java/dimblend/experience/compat/simurail/MinimumSpeedSync.java:35-57` | ClientMinimumSpeedState reset。晚入缺基线，E1-1。`dimblend-experience/src/main/java/dimblend/experience/client/DimBlendClient.java:73`。 |
| experience | TrainHornPayload · S2C · 2 | start/stop 原版 PlayerList 维度与半径 broadcast。`dimblend-experience/src/main/java/dimblend/experience/compat/create/TrainHornPayload.java:26-35`、`dimblend-experience/src/main/java/dimblend/experience/compat/create/TrainHorn.java:191`、`dimblend-experience/src/main/java/dimblend/experience/compat/create/TrainHorn.java:218`、`dimblend-experience/src/main/java/dimblend/experience/compat/create/TrainHorn.java:242-247` | TrainHornClient reset。`dimblend-experience/src/main/java/dimblend/experience/client/DimBlendClient.java:74`。 |
| blocks | TrainTubeLinksPayload · S2C · dimblend_blocks | 管网变更，维度逐人。login/dim-change 本人，selection 每人。`dimblend-blocks/src/main/java/dimblend/blocks/compat/rail/TrainTubeLinksPayload.java:49-56`、`dimblend-blocks/src/main/java/dimblend/blocks/compat/rail/TrainTubeLinksPayload.java:152-167`、`dimblend-blocks/src/main/java/dimblend/blocks/compat/rail/TrainTubeNetworkManager.java:436-454` | links/pools logout 清理。`dimblend-blocks/src/main/java/dimblend/blocks/compat/rail/client/TrainTubeClient.java:35-37`。 |
| radio | RadioStatePayload · S2C · 2 | 红石、时间轴、启停等，维度逐人。login/respawn/dim-change 也重播整个当前维度，非定向。`dimblend-radio/src/main/java/dimblend/radio/net/RadioStatePayload.java:36-43`、`dimblend-radio/src/main/java/dimblend/radio/server/RadioSync.java:100-152`、`dimblend-radio/src/main/java/dimblend/radio/server/RadioSync.java:313-316` | null level/player 后 tick 清，R1-3。`dimblend-radio/src/main/java/dimblend/radio/client/RadioController.java:107-125`。 |
| radio | RadioHelloPayload · C2S · 2 | 客户端曲库扫描完/就绪，本端送服。`dimblend-radio/src/main/java/dimblend/radio/client/RadioController.java:130-142`、`dimblend-radio/src/main/java/dimblend/radio/net/RadioHelloPayload.java:21-42` | 无 OP/发布者归属，也未限制条数和时长。目录全局、距离不适用。R1-1。`dimblend-radio/src/main/java/dimblend/radio/net/RadioHelloPayload.java:64-69`、`dimblend-radio/src/main/java/dimblend/radio/server/RadioSync.java:119-124`。 |
| radio | RadioTunePayloads.Request · C2S · 2 | 点击空手无线电调参，本端送服。`dimblend-radio/src/main/java/dimblend/radio/net/RadioTunePayloads.java:50-68`、`dimblend-radio/src/main/java/dimblend/radio/client/RadioTuneClient.java:25-29` | 已加载、radio、空手。无 OP/距离/交互归属，读允许普通玩家时仍需距离和会话验证。R1-2。`dimblend-radio/src/main/java/dimblend/radio/server/RadioTuneService.java:33-51`。 |
| radio | RadioTunePayloads.Edit · C2S · 2 | 音量、全局设置编辑，本端送服。`dimblend-radio/src/main/java/dimblend/radio/net/RadioTunePayloads.java:125-146`、`dimblend-radio/src/main/java/dimblend/radio/client/RadioTuneScreen.java:153-176` | OP2、类型和值校验。方块编辑缺距离、加载和会话归属。全局编辑本身无范围。R1-2。`dimblend-radio/src/main/java/dimblend/radio/server/RadioTuneService.java:60-107`。 |
| radio | RadioTunePayloads.Snapshot · S2C · 2 | 打开或编辑 ack，本人。`dimblend-radio/src/main/java/dimblend/radio/net/RadioTunePayloads.java:82-113`、`dimblend-radio/src/main/java/dimblend/radio/server/RadioTuneService.java:124-134` | 由 radio screen 消费，验断线 UI 生命周期。`dimblend-radio/src/main/java/dimblend/radio/client/RadioTuneClient.java:15-16`。 |
| spyglass | SpyglassSnapshotPayload · S2C · 8 | 扫描结果当前请求，本人。`dimblend-spyglass/src/main/java/dimblend/spyglass/net/SpyglassSnapshotPayload.java:35-44`、`dimblend-spyglass/src/main/java/dimblend/spyglass/net/SpyglassSnapshotPayload.java:193-197`、`dimblend-spyglass/src/main/java/dimblend/spyglass/server/SpyglassServerService.java:518-556` | LoggingOut 清集合/HUD。`dimblend-spyglass/src/main/java/dimblend/spyglass/client/SpyglassClientState.java:142-179`。 |
| spyglass | SpyglassBusyPayload · S2C · 8 | 每人 busy transition，本人。`dimblend-spyglass/src/main/java/dimblend/spyglass/net/SpyglassBusyPayload.java:22-44`、`dimblend-spyglass/src/main/java/dimblend/spyglass/server/SpyglassServerService.java:232-244` | clear 调 BusyHandlers.reset。`dimblend-spyglass/src/main/java/dimblend/spyglass/client/SpyglassClientState.java:142-166`。 |
| spyglass | SpyglassSourcesPayload · S2C · 8 | 调参目录/拒绝/ack，本人。`dimblend-spyglass/src/main/java/dimblend/spyglass/net/SpyglassSourcesPayload.java:22-30`、`dimblend-spyglass/src/main/java/dimblend/spyglass/server/SpyglassSourceService.java:102-105` | 临时 receiver 可清，Experience Logout 已解除。`dimblend-experience/src/main/java/dimblend/experience/client/TuningClient.java:43-46`。 |
| spyglass | SpyglassSourceEditPayload · C2S · 8 | 打开目录或修改 enable，本端送服。`dimblend-spyglass/src/main/java/dimblend/spyglass/net/SpyglassSourceEditPayload.java:17-41`、`dimblend-spyglass/src/main/java/dimblend/spyglass/api/SpyglassTuning.java:100-106` | OP2、命名空间白名单/现有项、保存和失效。全局控制距离/产权不适用。`dimblend-spyglass/src/main/java/dimblend/spyglass/server/SpyglassSourceService.java:30-77`。 |
| dragonchase | CrystalBeams · S2C · 1 | beam 变化 sendToPlayersTrackingEntity。开始跟踪者本人。`dimblend-dragonchase/src/main/java/dimblend/dragonchase/entity/CrystalBeams.java:22-27`、`dimblend-dragonchase/src/main/java/dimblend/dragonchase/entity/ChaseDragon.java:1091-1101` | DragonChaseClient logout reset。`dimblend-dragonchase/src/main/java/dimblend/dragonchase/client/DragonChaseClient.java:24-26`。 |
| dragonchase | CrystalMountsPayload · S2C · 1 | 挂接快照变化整维度。login/换维本人，非对应场景回空。`dimblend-dragonchase/src/main/java/dimblend/dragonchase/entity/CrystalMountsPayload.java:35-45`、`dimblend-dragonchase/src/main/java/dimblend/dragonchase/carriage/CrystalMountsSync.java:47-68`、`dimblend-dragonchase/src/main/java/dimblend/dragonchase/carriage/CarriageBootstrap.java:44-54` | 同 DragonChaseClient reset。 |
| dragonchase | ChaseMusicStatePayload · S2C · 1 | 阶段变化维度逐人，login/换维本人。`dimblend-dragonchase/src/main/java/dimblend/dragonchase/music/ChaseMusicStatePayload.java:38-41`、`dimblend-dragonchase/src/main/java/dimblend/dragonchase/music/ChaseMusicStatePayload.java:79-98`、`dimblend-dragonchase/src/main/java/dimblend/dragonchase/chase/ChaseDirector.java:768-798` | 音乐控制器 LoggingOut。`dimblend-dragonchase/src/main/java/dimblend/dragonchase/client/music/ClientChaseMusicController.java:60-64`。 |

实际注册锚点为 core `dimblend/src/main/java/dimblend/DimBlend.java:199-211`，experience `dimblend-experience/src/main/java/dimblend/experience/tuning/TuningNetwork.java:28-50`、`dimblend-experience/src/main/java/dimblend/experience/nickname/NicknameNetwork.java:17-22`、`dimblend-experience/src/main/java/dimblend/experience/jump/MidAirJumpNetwork.java:22-25`、`dimblend-experience/src/main/java/dimblend/experience/curse/CurseNetwork.java:17-20`、`dimblend-experience/src/main/java/dimblend/experience/exploration/ExplorationNetwork.java:16-20`、`dimblend-experience/src/main/java/dimblend/experience/chassis/ChassisNetwork.java:11-22`、`dimblend-experience/src/main/java/dimblend/experience/compat/create/TrainHornNetwork.java:16-19`、`dimblend-experience/src/main/java/dimblend/experience/compat/simurail/TrainDeadmanNetwork.java:16-20`，blocks `dimblend-blocks/src/main/java/dimblend/blocks/compat/rail/TrainTubeLinksPayload.java:148-154`，radio `dimblend-radio/src/main/java/dimblend/radio/net/RadioNetwork.java:26-53`，spyglass `dimblend-spyglass/src/main/java/dimblend/spyglass/net/SpyglassNetwork.java:30-60`，dragonchase `dimblend-dragonchase/src/main/java/dimblend/dragonchase/DragonChaseRegistries.java:67-76`。Phase 3 另验第三方 C2S mixin 的输入/调用者契约，例 Simurail bogey options 与消防水带放置，以及 YAT 饮水。`dimblend-experience/src/main/java/dimblend/experience/mixin/compat/simurail/BogeySetOptionsSurvivalMixin.java:22-41`、`dimblend-experience/src/main/java/dimblend/experience/mixin/compat/firefightingadd/FireHosePlacementCostMixin.java:44-70`、`dimblend-experience/src/main/java/dimblend/experience/mixin/compat/yat/DrinkByHandFilterMixin.java:56-101`。

## TrainTripWorld 专用服包

- **T2-1 · 清理装包输入中的重复顶层 modId。** `createdynlight`、`entityculling`、`nowheel`、`obscure_tooltips` 各有两个顶层文件，附录 B 每文件带条目行号。两份 obscure_tooltips SHA-256 同为 `2109a6678cf89141dc88f3fed671631cc7401148f605c1cb796c2e780537e8b3`。在新 staging manifest 选定单个客户端版本或全排出服务器包，对比 launcher 实际扫描的文件与清单，原样本目录只读。
- **T2-2 · Iron Chests 版本约束。** `ironchest-1.21-neoforge-16.0.7.jar!/META-INF/neoforge.mods.toml:24-28` 声明 required/BOTH 的 `[1.21,1.21.1)`。FML 4.0.44 的 `ModSorter.verifyDependencyVersions` 在侧别过滤后调用 `VersionSupportMatrix.testVersionSupportMatrix`。后者在 MC 1.21.1 上也用别名 1.21 检查该范围，因此通过元数据门。清单保留此 JAR 并记录警告。实际加载及已有世界的注册表、物品恢复待实机验证。
- **T2-3 · 锁定服务端依赖拓扑与内嵌版本。** Create 是双端，Flywheel required/CLIENT，Ponder required/BOTH，内嵌 loader 选择完整 Create JAR。Sable 2.0.5 需要随发行包保留 SableCompanion 1.6.0、Rapier 和 Veil 4.3.2。Veil 在嵌套中出现，服务端保留 Sable 原包，确认 headless 启动与渲染客户端分流。Simurail 要 Sable ≥2 与 Simulated ≥1，后者来自 Aeronautics bundled。校验 Sable 本地文件与仓库的 cui-modded 发行 JAR SHA-256 一致，值为 `e4dc4a5231a5e2c9726c14fd806cb0c3585dc86542dfb535d32ffbaba420f3c3`。实际 physics provider 待启动日志确认。TACZ、GunDB、TACZ-Aero 是双端组合，匹配枪包和弹道兼容。kill feed 单独按客户端筛。清单对暂存集合递归检查 NeoForge/Forge TOML 中属于实际 modId 的 required 非 CLIENT 边。174 个顶层 JAR 提供 239 个 ID（含 Minecraft 和 NeoForge），检查 625 条边，缺失 provider ID 和重复顶层 modId 均为零。内嵌版本选择和全量版本范围由实际 FML 启动检查。`[机械动力] create-1.21.1-6.0.10.jar!/META-INF/neoforge.mods.toml:35-55`、`sable-neoforge-1.21.1-2.0.5.jar!/META-INF/jarjar/metadata.json:12-36`、`sable-neoforge-1.21.1-2.0.5.jar!/META-INF/jarjar/veil-neoforge-1.21.1-4.3.2.jar!/META-INF/neoforge.mods.toml:57-77`、`sable-neoforge-1.21.1-2.0.5.jar!/META-INF/neoforge.mods.toml:57-70`、`simurail-1.21.1-0.0.0-a+ecd2dd3.jar!/META-INF/neoforge.mods.toml:19-31`、`create-aeronautics-bundled-1.21.1-1.3.0.jar!/META-INF/jarjar/metadata.json:12-36`、`tacz-neoforge-1.21.1-1.1.8-hotfix-r1.jar!/META-INF/neoforge.mods.toml:21-32`、`gundb-2.2.2-1.21.1.jar!/META-INF/neoforge.mods.toml:51-73`。
- **T2-4 · 客户端上载清单。** Sodium 顶层 TOML 所有要求均 CLIENT，且有客户端嵌套实现。Sodium Dynamic Lights 和 Create Dynamic Light 同为客户端候选。AppleSkin 的依赖边均为 CLIENT，初始服包排除后验证食品 HUD。Loot Journal 为提示类、IGNORE_SERVER_VERSION，但 Fragmentum 是其他模块可能共享的库，按保留集合依赖闭包决定去留。Jade、JEI、JER、SableJade 等先列待验证，不凭功能名判定一律去掉。Iris、Oculus、Sound Physics 在本次顶层及一层索引的这些元数据中未出现，新增时单独做客户端装包验证。DimBlend 的 Sodium 配置仅 client，Experience 的 Veil/Iris 条件仍需在客户端组合验收。`sodium-neoforge-0.8.13+mc1.21.1.jar!/META-INF/neoforge.mods.toml:27-46`、`loot_journal-neoforge-1.21.1-6.2.2.jar!/META-INF/neoforge.mods.toml:14-16`、`loot_journal-neoforge-1.21.1-6.2.2.jar!/META-INF/neoforge.mods.toml:39-43`、`sablejade-1.3.0.jar!/META-INF/neoforge.mods.toml:29-47`、`dimblend/src/main/resources/dimblend.sodium.mixins.json:4-13`、`dimblend-experience/src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java:28-51`。

## 四阶段实施与可调度验收

### Phase 1 · 专用服可启动并触发功能

所有改动保留实际包 ID、codec、注册方向及加载顺序直到双方基线通过。代码证据和涉及行见前面的每模块入口表、网络表和附录 A。以下工作单元可并行派发，合并前共用同一 JDK 与依赖锁定清单。

| 单元 | 改动与检查位置 | 独立交付门 |
|---|---|---|
| 1A · Core 侧别 | D0-1。调整 core DimBlend 网络注册、TimeLock/Band/ForceLoadedSable 接收器和 DimBlendClient 接线。保持 Mirage 已有桥。检查 5 份 Mixin 配置，验证 Sodium 缺席、Starlight 共用、Simurail/Sable 可选门，以及 server 载入 rotating 和保存。 | core + required 闭包两套矩阵，Sable/Simurail 在位与缺席。首次玩家进入 rotating 并触发带、时间、seam 和折跃。 |
| 1B · Experience 侧别 | E0-1。按实际注册锚点改 Chassis/Tuning/Exploration/Nickname/Simurail/Horn handler 接线。核验 plugin 的 class-resource gate。将 RecipeHelper 客户端回退按侧别验收。任选最小依赖与真实兼容矩阵各一次。 | 专用服注册无 client 类型解析，加两个客户端验证最少一条真实底盘、刹车、药效、昵称及调参路径。 |
| 1C · Blocks 与 Carwash | B0-1 和 W2-1 的启动部分。接线 TrainTubeLinksPayload，复测 DimBlendBlocks 构造、DumpFunnel BE、DumpGauge、EnderStorage 类型，Carwash 的依赖在位及 FireFighting 可选分支。 | 专用服 Open 菜单/放置/同步，并用客户端穿过实际 Copycat 渲染、Sable 车体、滴水和喷洗路径。 |
| 1D · Radio、Spyglass | R0-1。RadioNetwork/RadioStatePayload 侧别改线，验证 radio 正常播放。Spyglass Network/ClientSetup 当前接收桥作为模式并跑测试。 | 无 Create 与有 Create 的 radio 启动和红石播放，实际 Spyglass 探测，确认物理客户端缺席时服务端正常注册。 |
| 1E · Craft、AsyncSave、DragonChase | 复核三个入口、4 async Mixin、craft optional 插件和 dragon 三个侧检查。模块无 P0 代码缺口，产出最小真实运行覆盖。 | 专用服运行一次 reload、存档、退出恢复、生成追逐实体和客户端跟踪，核对 Optional 裸依赖及全兼容矩阵。 |
| 1F · CI 和组装夹具 | `scripts/dedicated_server_smoke.py` 使用缓存的 ModDevGradle 专用服构件，或通过发行安装目录启动 `forgeserver`。`scripts/build_server_pack_manifest.py` 校验第三方制品与服务端依赖。 | 在本地或 CI 上使用同一脚本，所有启动写入单次运行目录。真实启动结果留待 1A–1F 集成验收。 |

#### Phase 1F · 执行专用服冒烟

用 JDK 21 构建九个模块的发行 JAR，例如 `./gradlew jar`。脚本从当前工作树的 `<模块>/build/libs/` 取件，`--build-root` 可指向同一次构建的其他工作树。Python 3.10 及以上可直接运行。

```powershell
python scripts/build_server_pack_manifest.py --check --source-mods-dir E:/misc/TrainTripWorld/mods
python scripts/dedicated_server_smoke.py --mode dev
python scripts/dedicated_server_smoke.py --mode staged-pack --source-mods-dir E:/misc/TrainTripWorld/mods
```

- **Dev．** 在本机从清单取九个新 JAR 的必需依赖闭包。可用 `--extra-mods-dir` 增加已经筛过的服务器 JAR。给出额外目录而省略 `--source-mods-dir` 时，该目录提供完整的第三方依赖。
- **Staged pack．** 按 [TrainTripWorld 服务器清单](traintripworld-server-manifest.json) 校验 SHA-256，再复制锁定的第三方 JAR 和九个新 JAR。源目录内的旧 DimBlend JAR 只用于清单核对。Jade、JEI、JER、SableJade 暂缓进入首轮整包测试。Iron Chests 纳入暂存，保留版本警告。独立暂存可用 `python scripts/build_server_pack_manifest.py --stage-dir <新目录> --source-mods-dir <源目录>`。
- **本机缓存运行时．** 两种模式默认使用 `cpw.mods.bootstraplauncher.BootstrapLauncher --launchTarget forgeserverdev`。FML 4.0.44 的 `NeoForgeServerDevLaunchHandler.getDist()` 返回 `DEDICATED_SERVER`。脚本读取 TrainTripWorld 的 21.1.249 installer 内嵌参数，解析 `libraries` 及 Gradle `caches/modules-2/files-2.1` 中的库，再使用 `E:/misc/dimblend/build/moddev/artifacts` 里已生成的 `neoforge-21.1.249.jar` 和 Minecraft 资源 JAR。该目录的 `serverRunProgramArgs.txt` 已声明 `forgeserverdev`，FML/MC/NeoForm 参数分别为 4.0.44、1.21.1、20240808.144430。脚本隔离 JVM classpath 和 ModDir，沿用同版本的模块路径和 opens/exports。实际 mod 从暂存目录发现。
- **发行运行时．** `--mode staged-pack --server-install-dir <已安装的 NeoForge 21.1.249 专用服目录>` 使用官方 `win_args.txt` 或 `unix_args.txt`，运行 `forgeserver`。本机 PCL 的 `launch.args.txt` 指向 `forgeclient`，现有 TrainTripWorld client 安装缺少 server SRG、extra 和补丁产物。Linux 或 CI 可提供已有发行服安装，或指定 `--installer`、`--moddev-dir`、`--libraries-dir`、`--gradle-cache` 复用本地缓存。单独准备 ModDevGradle 运行文件可用 `./gradlew :dimblend:prepareServerRun`。
- **通过门．** 脚本在 `build/dedicated-server-smoke/<run-id>/` 创建新世界，用调用方已接受的 EULA 配置。默认回环临时端口，使用 `--port`、`--level-type`、`--timeout` 或 `--heap` 调整。启动后等待 `Done (`，发 `reload` 并观察 `Reloading!`，再以同一服务器控制台队列的 `execute in dimblend:rotating run list` 回复确认 reload 返回且 rotating 已加载。1.21.1 的 `MinecraftServer.reloadResources` 在服务器线程调用时阻塞至 future 完成。收到 `save-all flush` 的全维度保存及成功回执后发 `stop`。要求退出码为零，并在 `console.log` 和 `logs/latest.log` 检查侧别、类加载、Mixin、modId、payload、重载与保存错误。默认 JVM 超时 240 秒，终止前尽力抓取线程栈。每轮保留 JSON、Markdown 和日志。

`dimblend:rotating` 在当前基线是维度 ID。服务器按 world preset 解析 `level-type`，该 ID 会回退到正常预设，随后按数据包定义加载附加维度。恢复已有世界、客户端握手以及触发关键 Mixin 属于后续验收。Sable 已知 GameTest 时序抖动按 `AGENTS.md` 的 8278e40 基线对比。

### Phase 2 · 每连接同步与共享玩法

依赖 Phase 1 的稳定启动和网络接线。先完成 D1-1 / B1-1 的 snapshot/clear 生命周期，再接 D1-2 / G1-1 共享事件范围。D1-3 在 worker 层加取消代次和公平预算，D1-4 用副本验回收。Experience 落 E1-1、E1-2、E1-3、E1-5，Radio 落 R1-3。Dragon/Carwash/Spyglass 加剩余会话、实体和渲染验证。用操作者 A 在 Band 1、B 在 Band 5，同 tick 发不同变化，C 中途登录，然后互换带、同维死亡重生、换维、重连和重启。记录每类 payload 的接收者/快照版本、每站点车厢总数和世界状态，验证玩家互不串数据且共享物件仍一致。

### Phase 3 · C2S 权限与配方

先修 R1-1/R1-2，再修 E1-4 与 D1-3 的输入门，按网络表覆盖其余已验证的 OP/距离/归属契约。使用普通玩家、OP、旁观者、不同维度、会话过期、未加载目标以及超规格输入测接受与拒绝。确认拒绝路径不会改状态或加载区块，检查包版本变更在混编时被拒绝。C1-1 按前面配方时间轴跑首启/重载/晚入对照。A1-1 先做高存档延迟与失败可观测验证，与 Phase 4 中的持续运行结合。

### Phase 4 · 双端装包与多人验收

由附录 B 生成两个有哈希的 manifest，先去重、替换不兼容版本并解析依赖闭包，再在干净目录建立 server/client 包。对可选或模糊模块逐个加回并运行对应功能，服务器启动后核对最终 modId、版本、JarJar 选择和 Sable physics provider。保留包含枪包、配方/数据包与 server config 的部署清单。双真客户端同时联网，用新世界和旧存档副本覆盖 A/B 分带、同站、换维、死亡、掉线、第三人晚入、跨带清区、强加载车厢、追逐奖励。向最终交付附上日志、取证录像/时间、包哈希和客户端兼容版本。完成断电恢复或受控故障注入前，AsyncSave 的部署状态单独记录。

### 侧别补查 · 非 Payload 的共同调用边

Blocks 的 TrainPressuredTubeBlockEntity 在逻辑客户端检查之后读取池缓存。DumpPanelBehaviour 的模型方法签名指向 Flywheel 模型类型，屏幕/客户端 tick 分支做逻辑 client 检查。Phase 1 实际覆盖 BE 与过滤/面板构造，检查 shared class 解析和所有公有/反射可见签名。RadioStatePayload 的下一跳 ClientRadioState 又调用 RadioController，需要一起隔离。`dimblend-blocks/src/main/java/dimblend/blocks/compat/rail/TrainPressuredTubeBlockEntity.java:64-71`、`dimblend-blocks/src/main/java/dimblend/blocks/compat/deployer/DumpPanelBehaviour.java:146-155`、`dimblend-blocks/src/main/java/dimblend/blocks/compat/deployer/DumpPanelBehaviour.java:193-200`、`dimblend-blocks/src/main/java/dimblend/blocks/compat/deployer/DumpPanelBehaviour.java:473-480`、`dimblend-radio/src/main/java/dimblend/radio/net/ClientRadioState.java:32-45`。

## 附录 A · 源码覆盖索引

以下按 Mixin JSON 和声明的目标枚举，行号来自审计 commit。client 列表由 Mixin 框架按物理端选入。common 包含服务端独用目标及共同目标。插件列为声明位置或独立委托。Carwash、Spyglass、DragonChase 没有 Mixin JSON。

| Mixin 配置 | required | common | client | 插件 |
|---|---|---:|---:|---|
| `dimblend/src/main/resources/dimblend.mixins.json:2` | true | 96 | 17 | — |
| `dimblend/src/main/resources/dimblend.sable.mixins.json:2` | false | 4 | 0 | `dimblend.mixin.sable.SableMixinPlugin` |
| `dimblend/src/main/resources/dimblend.simurail.mixins.json:2` | false | 2 | 0 | — |
| `dimblend/src/main/resources/dimblend.sodium.mixins.json:2` | false | 0 | 4 | `dimblend.mixin.sodium.SodiumMixinPlugin` |
| `dimblend/src/main/resources/dimblend.starlight.mixins.json:2` | false | 4 | 1 | `dimblend.mixin.starlight.StarlightMixinPlugin` |
| `dimblend-asyncsave/src/main/resources/dimblend_asyncsave.mixins.json:2` | true | 4 | 0 | — |
| `dimblend-blocks/src/main/resources/dimblend_blocks.mixins.json:2` | true | 4 | 2 | `dimblend.blocks.mixin.DimBlendBlocksMixinPlugin` |
| `dimblend-craft/src/main/resources/dimblend_craft.mixins.json:2` | true | 4 | 3 | `dimblend.craft.mixin.DimBlendCraftMixinPlugin` |
| `dimblend-experience/src/main/resources/dimblend_experience.mixins.json:2` | true | 206 | 65 | `dimblend.experience.mixin.DimBlendMixinPlugin` |
| `dimblend-radio/src/main/resources/dimblend_radio.mixins.json:2` | true | 2 | 12 | `dimblend.radio.mixin.DimBlendRadioMixinPlugin` |

#### 插件源码与选择规则

- `dimblend/src/main/java/dimblend/mixin/sable/SableMixinPlugin.java:15-35`、`dimblend/src/main/java/dimblend/mixin/starlight/StarlightMixinPlugin.java:18-39`、`dimblend/src/main/java/dimblend/mixin/sodium/SodiumMixinPlugin.java:19-40` 用已加载 mod 与对应 class 资源。
- `dimblend-experience/src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java:14-458` 对每组可选兼容按 Mod ID 与目标资源判断，`dimblend-experience/src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java:462-496` 为查找实现。target name list 下方逐项对照。
- `dimblend-blocks/src/main/java/dimblend/blocks/mixin/DimBlendBlocksMixinPlugin.java:14-30`、`dimblend-radio/src/main/java/dimblend/radio/mixin/DimBlendRadioMixinPlugin.java:14-25` 用 Create/Copycats loading checks。
- `dimblend-craft/src/main/java/dimblend/craft/mixin/DimBlendCraftMixinPlugin.java:25-43` 检测 Twilight 并转交 `dimblend-craft/src/main/java/dimblend/craft/mixin/MillstoneRecipeMixinPlugin.java:21-26` 判断森罗条件。

### A1 · Mixin 清单

#### dimblend.mixins.json

Java 路径相对于 `dimblend/src/main/java/`，首列为 `dimblend/src/main/resources/dimblend.mixins.json` 的行号。

```text
7 mixins BetterCavesMasterControllerMixin | dimblend/mixin/BetterCavesMasterControllerMixin.java:14 | @Mixin(targets = "com.yungnickyoung.minecraft.bettercaves.worldgen.controller.MasterController", remap = false)
8 mixins BlockStateRandomTickMixin | dimblend/mixin/BlockStateRandomTickMixin.java:12 | @Mixin(BlockBehaviour.BlockStateBase.class)
9 mixins ConstantHeightMixin | dimblend/mixin/ConstantHeightMixin.java:13 | @Mixin(ConstantHeight.class)
10 mixins LayerLightSectionStorageMixin | dimblend/mixin/LayerLightSectionStorageMixin.java:37 | @Mixin(LayerLightSectionStorage.class)
11 mixins LivingEntityTickMixin | dimblend/mixin/LivingEntityTickMixin.java:10 | @Mixin(LivingEntity.class)
12 mixins MinecraftServerSlowTickMixin | dimblend/mixin/MinecraftServerSlowTickMixin.java:19 | @Mixin(MinecraftServer.class)
13 mixins MinecraftServerLevelTickEventSectionMixin | dimblend/mixin/MinecraftServerLevelTickEventSectionMixin.java:18 | @Mixin(MinecraftServer.class)
14 mixins LevelDayTimeMixin | dimblend/mixin/LevelDayTimeMixin.java:11 | @Mixin(Level.class)
15 mixins LevelChunkPostProcessFluidMixin | dimblend/mixin/LevelChunkPostProcessFluidMixin.java:19 | @Mixin(LevelChunk.class)
16 mixins LevelWeatherAccessor | dimblend/mixin/LevelWeatherAccessor.java:7 | @Mixin(Level.class)
17 mixins NaturalSpawnerMixin | dimblend/mixin/NaturalSpawnerMixin.java:20 | @Mixin(NaturalSpawner.class)
18 mixins PhantomSpawnerMixin | dimblend/mixin/PhantomSpawnerMixin.java:12 | @Mixin(PhantomSpawner.class)
19 mixins TrapezoidHeightMixin | dimblend/mixin/TrapezoidHeightMixin.java:13 | @Mixin(TrapezoidHeight.class)
20 mixins VeryBiasedToBottomHeightMixin | dimblend/mixin/VeryBiasedToBottomHeightMixin.java:13 | @Mixin(VeryBiasedToBottomHeight.class)
21 mixins BlockBehaviourMixin | dimblend/mixin/BlockBehaviourMixin.java:39 | @Mixin(BlockBehaviour.class)
22 mixins ConfiguredFeatureMixin | dimblend/mixin/ConfiguredFeatureMixin.java:35 | @Mixin(ConfiguredFeature.class)
23 mixins EndGatewayBlockMixin | dimblend/mixin/EndGatewayBlockMixin.java:27 | @Mixin(EndGatewayBlock.class)
24 mixins EndIslandDensityFunctionMixin | dimblend/mixin/EndIslandDensityFunctionMixin.java:32 | @Mixin(targets = "net.minecraft.world.level.levelgen.DensityFunctions$EndIslandDensityFunction")
25 mixins JigsawStructureMixin | dimblend/mixin/JigsawStructureMixin.java:18 | @Mixin(JigsawStructure.class)
26 mixins DecorationClearanceMixin | dimblend/mixin/DecorationClearanceMixin.java:12 | @Mixin(value = DecorationClearance.class, remap = false)
27 mixins FlowingFluidTickMixin | dimblend/mixin/FlowingFluidTickMixin.java:18 | @Mixin(FlowingFluid.class)
28 mixins FlowingFluidSpreadInvoker | dimblend/mixin/FlowingFluidSpreadInvoker.java:13 | @Mixin(FlowingFluid.class)
29 mixins FlowingFluidSeamMixin | dimblend/mixin/FlowingFluidSeamMixin.java:33 | @Mixin(FlowingFluid.class)
30 mixins CorridorLavaChunkPyramidMixin | dimblend/mixin/CorridorLavaChunkPyramidMixin.java:12 | @Mixin(ChunkPyramid.class)
31 mixins CorridorLavaChunkStatusTasksMixin | dimblend/mixin/CorridorLavaChunkStatusTasksMixin.java:20 | @Mixin(ChunkStatusTasks.class)
32 mixins StationDepotChunkStatusTasksMixin | dimblend/mixin/StationDepotChunkStatusTasksMixin.java:20 | @Mixin(ChunkStatusTasks.class)
33 mixins LavaFluidUltrawarmMixin | dimblend/mixin/LavaFluidUltrawarmMixin.java:18 | @Mixin(LavaFluid.class)
34 mixins LiquidBlockLavaFlowMixin | dimblend/mixin/LiquidBlockLavaFlowMixin.java:20 | @Mixin(LiquidBlock.class)
35 mixins DistanceManagerAccessor | dimblend/mixin/DistanceManagerAccessor.java:12 | @Mixin(DistanceManager.class)
36 mixins ChunkGeneratorAccessor | dimblend/mixin/ChunkGeneratorAccessor.java:16 | @Mixin(ChunkGenerator.class)
37 mixins ChunkGeneratorDecorationMixin | dimblend/mixin/ChunkGeneratorDecorationMixin.java:18 | @Mixin(ChunkGenerator.class)
38 mixins EntityStorageAccessor | dimblend/mixin/EntityStorageAccessor.java:9 | @Mixin(EntityStorage.class)
39 mixins IOWorkerAccessor | dimblend/mixin/IOWorkerAccessor.java:18 | @Mixin(IOWorker.class)
40 mixins PersistentEntitySectionManagerAccessor | dimblend/mixin/PersistentEntitySectionManagerAccessor.java:12 | @Mixin(PersistentEntitySectionManager.class)
41 mixins PoiManagerAccessor | dimblend/mixin/PoiManagerAccessor.java:10 | @Mixin(PoiManager.class)
42 mixins ProtoChunkTicksAccessor | dimblend/mixin/ProtoChunkTicksAccessor.java:15 | @Mixin(ProtoChunk.class)
43 mixins RegionFileStorageAccessor | dimblend/mixin/RegionFileStorageAccessor.java:11 | @Mixin(RegionFileStorage.class)
44 mixins SectionStorageAccessor | dimblend/mixin/SectionStorageAccessor.java:12 | @Mixin(SectionStorage.class)
45 mixins ServerLevelCachesAccessor | dimblend/mixin/ServerLevelCachesAccessor.java:11 | @Mixin(ServerLevel.class)
46 mixins ServerLevelWeatherMixin | dimblend/mixin/ServerLevelWeatherMixin.java:25 | @Mixin(ServerLevel.class)
47 mixins TimeCommandMixin | dimblend/mixin/TimeCommandMixin.java:16 | @Mixin(TimeCommand.class)
48 mixins SimpleRegionStorageAccessor | dimblend/mixin/SimpleRegionStorageAccessor.java:9 | @Mixin(SimpleRegionStorage.class)
49 mixins StructureCheckAccessor | dimblend/mixin/StructureCheckAccessor.java:16 | @Mixin(StructureCheck.class)
50 mixins ChunkMapAccessor | dimblend/mixin/ChunkMapAccessor.java:12 | @Mixin(ChunkMap.class)
51 mixins ChunkMapMixin | dimblend/mixin/ChunkMapMixin.java:29 | @Mixin(ChunkMap.class)
52 mixins ChunkHolderMixin | dimblend/mixin/ChunkHolderMixin.java:19 | @Mixin(ChunkHolder.class)
53 mixins ChunkTaskPriorityQueueSorterMessageAccessor | dimblend/mixin/ChunkTaskPriorityQueueSorterMessageAccessor.java:11 | @Mixin(ChunkTaskPriorityQueueSorter.Message.class)
54 mixins ChunkTaskPriorityQueueSorterMixin | dimblend/mixin/ChunkTaskPriorityQueueSorterMixin.java:19 | @Mixin(ChunkTaskPriorityQueueSorter.class)
55 mixins GenerationChunkHolderAccessor | dimblend/mixin/GenerationChunkHolderAccessor.java:13 | @Mixin(GenerationChunkHolder.class)
56 mixins GenerationChunkHolderMixin | dimblend/mixin/GenerationChunkHolderMixin.java:16 | @Mixin(GenerationChunkHolder.class)
57 mixins BiasedToBottomHeightMixin | dimblend/mixin/BiasedToBottomHeightMixin.java:13 | @Mixin(BiasedToBottomHeight.class)
58 mixins UniformHeightMixin | dimblend/mixin/UniformHeightMixin.java:13 | @Mixin(UniformHeight.class)
59 mixins MobSunBurnMixin | dimblend/mixin/MobSunBurnMixin.java:10 | @Mixin(Mob.class)
60 mixins NoiseBasedChunkGeneratorAccessor | dimblend/mixin/NoiseBasedChunkGeneratorAccessor.java:13 | @Mixin(NoiseBasedChunkGenerator.class)
61 mixins NoiseBasedChunkGeneratorMixin | dimblend/mixin/NoiseBasedChunkGeneratorMixin.java:15 | @Mixin(NoiseBasedChunkGenerator.class)
62 mixins StructureDensityMappingMixin | dimblend/mixin/StructureDensityMappingMixin.java:10 | @Mixin(DensityFunctions.HolderHolder.class)
63 mixins StructureDensityNodeMappingMixin | dimblend/mixin/StructureDensityNodeMappingMixin.java:10 | @Mixin(targets = { "net.minecraft.world.level.levelgen.DensityFunctions$Ap2", "net.minecraft.world.level.levelgen.DensityFunctions$MulOrAdd", "net.minecraft.world.level.levelgen.DensityFunctions$RangeChoice" })
64 mixins StructureNoiseRouterMixin | dimblend/mixin/StructureNoiseRouterMixin.java:12 | @Mixin(NoiseChunk.class)
65 mixins SignalPropagatorMixin | dimblend/mixin/SignalPropagatorMixin.java:34 | @Mixin(value = SignalPropagator.class, remap = false)
66 mixins SkyLightSectionStorageMixin | dimblend/mixin/SkyLightSectionStorageMixin.java:30 | @Mixin(SkyLightSectionStorage.class)
67 mixins StructureStartMixin | dimblend/mixin/StructureStartMixin.java:16 | @Mixin(StructureStart.class)
68 mixins TrackPropagatorMixin | dimblend/mixin/TrackPropagatorMixin.java:53 | @Mixin(value = TrackPropagator.class, remap = false)
69 mixins VerticalAnchorAbsoluteMixin | dimblend/mixin/VerticalAnchorAbsoluteMixin.java:18 | @Mixin(VerticalAnchor.Absolute.class)
70 mixins WeatherCommandMixin | dimblend/mixin/WeatherCommandMixin.java:12 | @Mixin(WeatherCommand.class)
71 mixins WorldGenerationContextMixin | dimblend/mixin/WorldGenerationContextMixin.java:16 | @Mixin(WorldGenerationContext.class)
72 mixins aether.AechorPlantSpawnFlowerScanMixin | dimblend/mixin/aether/AechorPlantSpawnFlowerScanMixin.java:19 | @Mixin(targets = "com.aetherteam.aether.entity.monster.AechorPlant")
73 mixins aether.DungeonBlacklistFilterMixin | dimblend/mixin/aether/DungeonBlacklistFilterMixin.java:29 | @Mixin(targets = "com.aetherteam.aether.world.placementmodifier.DungeonBlacklistFilter")
74 mixins aether.SwetSpawnBannerScanMixin | dimblend/mixin/aether/SwetSpawnBannerScanMixin.java:17 | @Mixin(targets = "com.aetherteam.aether.entity.monster.Swet")
75 mixins twilight.CapabilityEventsMixin | dimblend/mixin/twilight/CapabilityEventsMixin.java:18 | @Mixin(value = CapabilityEvents.class, remap = false)
76 mixins twilight.EmptyMagicMapItemMixin | dimblend/mixin/twilight/EmptyMagicMapItemMixin.java:14 | @Mixin(value = EmptyMagicMapItem.class, remap = false)
77 mixins twilight.EndermanTakeBlockGoalMixin | dimblend/mixin/twilight/EndermanTakeBlockGoalMixin.java:12 | @Mixin(targets = "twilightforest.events.EntityEvents$ExtendedEndermanTakeBlockGoal", remap = false)
78 mixins twilight.EnforcementMixin | dimblend/mixin/twilight/EnforcementMixin.java:26 | @Mixin(value = Enforcement.class, remap = false)
79 mixins twilight.FinalCastleEntranceTowerMixin | dimblend/mixin/twilight/FinalCastleEntranceTowerMixin.java:9 | @Mixin(value = FinalCastleEntranceTowerComponent.class, remap = false)
80 mixins twilight.GrowingBeanstalkMixin | dimblend/mixin/twilight/GrowingBeanstalkMixin.java:12 | @Mixin(value = GrowingBeanstalkBlockEntity.class, remap = false)
81 mixins twilight.HydraLairStructureMixin | dimblend/mixin/twilight/HydraLairStructureMixin.java:11 | @Mixin(value = HydraLairStructure.class, remap = false)
82 mixins twilight.LabyrinthStructureMixin | dimblend/mixin/twilight/LabyrinthStructureMixin.java:11 | @Mixin(value = LabyrinthStructure.class, remap = false)
83 mixins twilight.LocationPredicateMixin | dimblend/mixin/twilight/LocationPredicateMixin.java:17 | @Mixin(LocationPredicate.class)
84 mixins twilight.MagicMapItemMixin | dimblend/mixin/twilight/MagicMapItemMixin.java:18 | @Mixin(value = MagicMapItem.class, remap = false)
85 mixins twilight.MazeEntranceShaftMixin | dimblend/mixin/twilight/MazeEntranceShaftMixin.java:10 | @Mixin(value = MazeEntranceShaftComponent.class, remap = false)
86 mixins twilight.ProgressionEventsMixin | dimblend/mixin/twilight/ProgressionEventsMixin.java:12 | @Mixin(value = ProgressionEvents.class, remap = false)
87 mixins twilight.StrongholdUpperAscenderMixin | dimblend/mixin/twilight/StrongholdUpperAscenderMixin.java:13 | @Mixin(value = StrongholdUpperAscenderComponent.class, remap = false)
88 mixins twilight.TFDimensionMixin | dimblend/mixin/twilight/TFDimensionMixin.java:11 | @Mixin(value = TFDimension.class, remap = false)
89 mixins twilight.TFPortalBlockMixin | dimblend/mixin/twilight/TFPortalBlockMixin.java:24 | @Mixin(value = TFPortalBlock.class, remap = false)
90 mixins twilight.TFTeleportCommandMixin | dimblend/mixin/twilight/TFTeleportCommandMixin.java:17 | @Mixin(value = TFTeleportCommand.class, remap = false)
91 mixins twilight.TravellersGearLogicMixin | dimblend/mixin/twilight/TravellersGearLogicMixin.java:14 | @Mixin(value = TravellersGearLogic.class, remap = false)
92 mixins twilight.YetiCaveStructureMixin | dimblend/mixin/twilight/YetiCaveStructureMixin.java:11 | @Mixin(value = YetiCaveStructure.class, remap = false)
93 mixins voidscape.BlockTransformerItemMixin | dimblend/mixin/voidscape/BlockTransformerItemMixin.java:10 | @Mixin(targets = "tamaized.voidscape.item.BlockTransformerItem", remap = false)
94 mixins voidscape.EtherealPlantGeneratorMixin | dimblend/mixin/voidscape/EtherealPlantGeneratorMixin.java:12 | @Mixin(targets = "tamaized.voidscape.event.EtherealPlantGenerator", remap = false)
95 mixins voidscape.GerminatorBlockEntityMixin | dimblend/mixin/voidscape/GerminatorBlockEntityMixin.java:12 | @Mixin(targets = "tamaized.voidscape.block.entity.GerminatorBlockEntity", remap = false)
96 mixins voidscape.InfuserBlockEntityMixin | dimblend/mixin/voidscape/InfuserBlockEntityMixin.java:15 | @Mixin(targets = "tamaized.voidscape.block.entity.InfuserBlockEntity", remap = false)
97 mixins voidscape.CollectorBlockEntityMixin | dimblend/mixin/voidscape/CollectorBlockEntityMixin.java:13 | @Mixin(targets = "tamaized.voidscape.block.entity.CollectorBlockEntity", remap = false)
98 mixins voidscape.InsanityMixin | dimblend/mixin/voidscape/InsanityMixin.java:12 | @Mixin(targets = "tamaized.voidscape.data.Insanity", remap = false)
99 mixins voidscape.LevelUtilMixin | dimblend/mixin/voidscape/LevelUtilMixin.java:27 | @Mixin(targets = "tamaized.voidscape.util.LevelUtil", remap = false)
100 mixins voidscape.SpireFeatureMixin | dimblend/mixin/voidscape/SpireFeatureMixin.java:31 | @Mixin(targets = "tamaized.voidscape.features.SpireFeature", remap = false)
102 mixins voidscape.VoidDimensionDeathHandlerMixin | dimblend/mixin/voidscape/VoidDimensionDeathHandlerMixin.java:17 | @Mixin(targets = "tamaized.voidscape.event.VoidDimensionDeathHandler", remap = false)
```

#### dimblend.mixins.json（续）

Java 路径相对于 `dimblend/src/main/java/`，首列为 `dimblend/src/main/resources/dimblend.mixins.json` 的行号。

```text
103 mixins voidscape.VoidicCrystalOreGeneratorMixin | dimblend/mixin/voidscape/VoidicCrystalOreGeneratorMixin.java:12 | @Mixin(targets = "tamaized.voidscape.event.VoidicCrystalOreGenerator", remap = false)
106 client BiomeManagerMixin | dimblend/mixin/BiomeManagerMixin.java:20 | @Mixin(BiomeManager.class)
107 client BiomeNotifierMixin | dimblend/mixin/BiomeNotifierMixin.java:28 | @Mixin(targets = "com.hicham.biomnotifier.BiomeNotifierMod", remap = false)
108 client ClientChunkCacheMixin | dimblend/mixin/ClientChunkCacheMixin.java:17 | @Mixin(ClientChunkCache.class)
109 client ClientLevelAccessor | dimblend/mixin/ClientLevelAccessor.java:8 | @Mixin(ClientLevel.class)
110 client ClientLevelDataMixin | dimblend/mixin/ClientLevelDataMixin.java:22 | @Mixin(ClientLevel.ClientLevelData.class)
111 client ClientLevelMixin | dimblend/mixin/ClientLevelMixin.java:24 | @Mixin(ClientLevel.class)
112 client ClientTimePacketTraceMixin | dimblend/mixin/ClientTimePacketTraceMixin.java:11 | @Mixin(ClientPacketListener.class)
113 client NeoForgeTimePayloadTraceMixin | dimblend/mixin/NeoForgeTimePayloadTraceMixin.java:11 | @Mixin(ClientboundCustomSetTimePayload.class)
114 client DimensionTypeClientMixin | dimblend/mixin/DimensionTypeClientMixin.java:13 | @Mixin(DimensionType.class)
115 client ShaderInstanceMixin | dimblend/mixin/ShaderInstanceMixin.java:27 | @Mixin(ShaderInstance.class)
116 client twilight.ClientGameEventsMixin | dimblend/mixin/twilight/ClientGameEventsMixin.java:14 | @Mixin(value = ClientGameEvents.class, remap = false)
117 client twilight.LockedBiomeToastHandlerMixin | dimblend/mixin/twilight/LockedBiomeToastHandlerMixin.java:19 | @Mixin(value = LockedBiomeToastHandler.class, remap = false)
118 client twilight.TFDimensionClientMixin | dimblend/mixin/twilight/TFDimensionClientMixin.java:12 | @Mixin(value = TFDimension.class, remap = false)
119 client twilight.TFWeatherRendererMixin | dimblend/mixin/twilight/TFWeatherRendererMixin.java:41 | @Mixin(value = TFWeatherRenderer.class, remap = false)
120 client twilight.TwilightForestRenderInfoMixin | dimblend/mixin/twilight/TwilightForestRenderInfoMixin.java:15 | @Mixin(value = TwilightForestRenderInfo.class, remap = false)
121 client twilight.StructureProtectionPacketMixin | dimblend/mixin/twilight/StructureProtectionPacketMixin.java:13 | @Mixin(value = StructureProtectionPacket.class, remap = false)
122 client voidscape.LevelUtilClientMixin | dimblend/mixin/voidscape/LevelUtilClientMixin.java:19 | @Mixin(targets = "tamaized.voidscape.util.LevelUtil", remap = false)
```

#### dimblend.sable.mixins.json

Java 路径相对于 `dimblend/src/main/java/`，首列为 `dimblend/src/main/resources/dimblend.sable.mixins.json` 的行号。

```text
8 mixins sable.ServerSubLevelContainerAccessor | dimblend/mixin/sable/ServerSubLevelContainerAccessor.java:14 | @Mixin(ServerSubLevelContainer.class)
9 mixins sable.SubLevelHoldingChunkMapAccessor | dimblend/mixin/sable/SubLevelHoldingChunkMapAccessor.java:17 | @Mixin(SubLevelHoldingChunkMap.class)
10 mixins sable.SubLevelHoldingChunkAccessor | dimblend/mixin/sable/SubLevelHoldingChunkAccessor.java:11 | @Mixin(SubLevelHoldingChunk.class)
11 mixins sable.SubLevelStorageAccessor | dimblend/mixin/sable/SubLevelStorageAccessor.java:11 | @Mixin(SubLevelStorage.class)
```

#### dimblend.simurail.mixins.json

Java 路径相对于 `dimblend/src/main/java/`，首列为 `dimblend/src/main/resources/dimblend.simurail.mixins.json` 的行号。

```text
7 mixins simurail.AutomaticCouplerDependencyMixin | dimblend/mixin/simurail/AutomaticCouplerDependencyMixin.java:28 | @Mixin(value = AutomaticCouplerBlockEntity.class, remap = false)
8 mixins simurail.PhysicsBogeyAxleLockMixin | dimblend/mixin/simurail/PhysicsBogeyAxleLockMixin.java:99 | @Mixin(value = PhysicsBogeyAxle.class, remap = false)
```

#### dimblend.sodium.mixins.json

Java 路径相对于 `dimblend/src/main/java/`，首列为 `dimblend/src/main/resources/dimblend.sodium.mixins.json` 的行号。

```text
9 client ShaderLoaderProbeMixin | dimblend/mixin/sodium/ShaderLoaderProbeMixin.java:24 | @Mixin(value = ShaderLoader.class, remap = false)
10 client ShaderParserInjectionMixin | dimblend/mixin/sodium/ShaderParserInjectionMixin.java:28 | @Mixin(value = ShaderParser.class, remap = false)
11 client DefaultShaderInterfaceRiftUniformsMixin | dimblend/mixin/sodium/DefaultShaderInterfaceRiftUniformsMixin.java:34 | @Mixin(value = DefaultShaderInterface.class, remap = false)
12 client SodiumWorldRendererAccessor | dimblend/mixin/sodium/SodiumWorldRendererAccessor.java:17 | @Mixin(value = SodiumWorldRenderer.class, remap = false)
```

#### dimblend.starlight.mixins.json

Java 路径相对于 `dimblend/src/main/java/`，首列为 `dimblend/src/main/resources/dimblend.starlight.mixins.json` 的行号。

```text
8 mixins starlight.ESCommonHandlerMixin | dimblend/mixin/starlight/ESCommonHandlerMixin.java:19 | @Mixin(ESCommonHandler.class)
9 mixins starlight.MeteorShowerWeatherMixin | dimblend/mixin/starlight/MeteorShowerWeatherMixin.java:31 | @Mixin(MeteorShowerWeather.class)
10 mixins starlight.ServerLevelPrecipitationMixin | dimblend/mixin/starlight/ServerLevelPrecipitationMixin.java:22 | @Mixin(ServerLevel.class)
11 mixins starlight.WitnessWeatherTriggerMixin | dimblend/mixin/starlight/WitnessWeatherTriggerMixin.java:29 | @Mixin(WitnessWeatherTrigger.TriggerInstance.class)
14 client starlight.ESClientHandlerMixin | dimblend/mixin/starlight/ESClientHandlerMixin.java:15 | @Mixin(ESClientHandler.class)
```

#### dimblend_asyncsave.mixins.json

Java 路径相对于 `dimblend-asyncsave/src/main/java/`，首列为 `dimblend-asyncsave/src/main/resources/dimblend_asyncsave.mixins.json` 的行号。

```text
7 mixins LevelStorageAccessMixin | dimblend/asyncsave/mixin/LevelStorageAccessMixin.java:22 | @Mixin(targets = "net.minecraft.world.level.storage.LevelStorageSource$LevelStorageAccess")
8 mixins MinecraftServerSaveMixin | dimblend/asyncsave/mixin/MinecraftServerSaveMixin.java:16 | @Mixin(MinecraftServer.class)
9 mixins PlayerDataStorageMixin | dimblend/asyncsave/mixin/PlayerDataStorageMixin.java:28 | @Mixin(PlayerDataStorage.class)
10 mixins PrimaryLevelDataWorldGenSettingsMixin | dimblend/asyncsave/mixin/PrimaryLevelDataWorldGenSettingsMixin.java:18 | @Mixin(PrimaryLevelData.class)
```

#### dimblend_blocks.mixins.json

Java 路径相对于 `dimblend-blocks/src/main/java/`，首列为 `dimblend-blocks/src/main/resources/dimblend_blocks.mixins.json` 的行号。

```text
8 mixins BucketItemLavaQuenchMixin | dimblend/blocks/mixin/BucketItemLavaQuenchMixin.java:28 | @Mixin(BucketItem.class)
9 mixins BlockPropertiesAccessor | dimblend/blocks/mixin/BlockPropertiesAccessor.java:14 | @Mixin(BlockBehaviour.Properties.class)
10 mixins compat.copycats.CopycatsObsidianHardnessMixin | dimblend/blocks/mixin/compat/copycats/CopycatsObsidianHardnessMixin.java:20 | @Mixin({CCCopycatBlock.class, MultiStateCopycatBlock.class})
11 mixins compat.create.CreateCopycatObsidianHardnessMixin | dimblend/blocks/mixin/compat/create/CreateCopycatObsidianHardnessMixin.java:17 | @Mixin(CopycatBlock.class)
14 client compat.create.CreateCopycatLoadRenderMixin | dimblend/blocks/mixin/compat/create/CreateCopycatLoadRenderMixin.java:12 | @Mixin(value = CopycatBlockEntity.class, remap = false)
15 client compat.copycats.CopycatsLoadRenderMixin | dimblend/blocks/mixin/compat/copycats/CopycatsLoadRenderMixin.java:13 | @Mixin(value = {CCCopycatBlockEntity.class, MultiStateCopycatBlockEntity.class}, remap = false)
```

#### dimblend_craft.mixins.json

Java 路径相对于 `dimblend-craft/src/main/java/`，首列为 `dimblend-craft/src/main/resources/dimblend_craft.mixins.json` 的行号。

```text
7 mixins compat.kaleidoscope.MillstoneMatchRecipeMixin | dimblend/craft/mixin/compat/kaleidoscope/MillstoneMatchRecipeMixin.java:13 | @Mixin(MillstoneBlockEntity.class)
8 mixins compat.kaleidoscope.MillstoneNativeRecipeMixin | dimblend/craft/mixin/compat/kaleidoscope/MillstoneNativeRecipeMixin.java:10 | @Mixin(MillstoneRecipe.class)
9 mixins compat.kaleidoscope.MillstoneSearchRecipeMixin | dimblend/craft/mixin/compat/kaleidoscope/MillstoneSearchRecipeMixin.java:15 | @Mixin(CreateCompat.class)
10 mixins compat.twilightforest.UncraftingMenuMixin | dimblend/craft/mixin/compat/twilightforest/UncraftingMenuMixin.java:41 | @Mixin(targets = "twilightforest.inventory.UncraftingMenu", remap = false)
13 client client.LanguageOverrideMixin | dimblend/craft/mixin/client/LanguageOverrideMixin.java:55 | @Mixin(LanguageManager.class)
14 client client.I18nAccessor | dimblend/craft/mixin/client/I18nAccessor.java:17 | @Mixin(I18n.class)
15 client compat.twilightforest.UncraftingViewerMixin | dimblend/craft/mixin/compat/twilightforest/UncraftingViewerMixin.java:45 | @Mixin(targets = "twilightforest.compat.RecipeViewerConstants", remap = false)
```

#### dimblend_experience.mixins.json

Java 路径相对于 `dimblend-experience/src/main/java/`，首列为 `dimblend-experience/src/main/resources/dimblend_experience.mixins.json` 的行号。

```text
10 mixins OriginCompassMixin | dimblend/experience/mixin/OriginCompassMixin.java:12 | @Mixin(CompassItem.class)
11 mixins compat.simulated.NavigationCompassMixin | dimblend/experience/mixin/compat/simulated/NavigationCompassMixin.java:16 | @Mixin(targets = "dev.simulated_team.simulated.content.navigation_targets.CompassNavigationTarget", remap = false)
12 mixins compat.simulated.VelocitySensorRelativeSpeedMixin | dimblend/experience/mixin/compat/simulated/VelocitySensorRelativeSpeedMixin.java:38 | @Mixin(targets = "dev.simulated_team.simulated.content.display_sources.VelocitySensorDisplaySource", remap = false)
13 mixins ServerPlayerTotemDeathMixin | dimblend/experience/mixin/ServerPlayerTotemDeathMixin.java:11 | @Mixin(ServerPlayer.class)
14 mixins compat.solcarrot.FoodRecordDeathMixin | dimblend/experience/mixin/compat/solcarrot/FoodRecordDeathMixin.java:10 | @Mixin(targets = "com.cazsius.solcarrot.tracking.CapabilityHandler", remap = false)
15 mixins PlayerBedRestMixin | dimblend/experience/mixin/PlayerBedRestMixin.java:17 | @Mixin(Player.class)
16 mixins PlayerStandingFitInvoker | dimblend/experience/mixin/PlayerStandingFitInvoker.java:8 | @Mixin(Player.class)
17 mixins ServerLevelBedRestMixin | dimblend/experience/mixin/ServerLevelBedRestMixin.java:14 | @Mixin(ServerLevel.class)
18 mixins compat.yat.SleepThirstSuspensionMixin | dimblend/experience/mixin/compat/yat/SleepThirstSuspensionMixin.java:13 | @Mixin(value = ThirstCompat.class, remap = false)
19 mixins compat.dndecor.FrontlightSpotlightStateMixin | dimblend/experience/mixin/compat/dndecor/FrontlightSpotlightStateMixin.java:14 | @Mixin(targets = "dev.lopyluna.dndecor.content.blocks.frontlight.FrontlightBlock", remap = false)
20 mixins BeaconBlockEntityMixin | dimblend/experience/mixin/BeaconBlockEntityMixin.java:23 | @Mixin(BeaconBlockEntity.class)
21 mixins CurseOfBindingPickupMixin | dimblend/experience/mixin/CurseOfBindingPickupMixin.java:38 | @Mixin(targets = "net.minecraft.world.inventory.ArmorSlot")
22 mixins NaturalSpawnerCapMixin | dimblend/experience/mixin/NaturalSpawnerCapMixin.java:38 | @Mixin(NaturalSpawner.class)
23 mixins CopycatBlockStateBaseMixin | dimblend/experience/mixin/CopycatBlockStateBaseMixin.java:27 | @Mixin(BlockBehaviour.BlockStateBase.class)
24 mixins CopycatBlockStateExtensionMixin | dimblend/experience/mixin/CopycatBlockStateExtensionMixin.java:29 | @Mixin(IBlockStateExtension.class)
25 mixins MerchantOfferAccessor | dimblend/experience/mixin/MerchantOfferAccessor.java:12 | @Mixin(MerchantOffer.class)
26 mixins VillagerAccessor | dimblend/experience/mixin/VillagerAccessor.java:16 | @Mixin(AbstractVillager.class)
27 mixins VillagerMasterMixin | dimblend/experience/mixin/VillagerMasterMixin.java:26 | @Mixin(Villager.class)
28 mixins TreasureMapTradeMixin | dimblend/experience/mixin/TreasureMapTradeMixin.java:29 | @Mixin(targets = "net.minecraft.world.entity.npc.VillagerTrades$TreasureMapForEmeralds")
29 mixins LimitedWaterMixin | dimblend/experience/mixin/LimitedWaterMixin.java:26 | @Mixin(Level.class)
30 mixins SurvivalWaterlogBlockMixin | dimblend/experience/mixin/SurvivalWaterlogBlockMixin.java:22 | @Mixin(BucketItem.class)
31 mixins IcePlacementBanMixin | dimblend/experience/mixin/IcePlacementBanMixin.java:19 | @Mixin(BlockItem.class)
32 mixins ChunkMapVoidFitStripMixin | dimblend/experience/mixin/ChunkMapVoidFitStripMixin.java:24 | @Mixin(ChunkMap.class)
33 mixins LevelChunkLoadedAccessor | dimblend/experience/mixin/LevelChunkLoadedAccessor.java:7 | @Mixin(LevelChunk.class)
34 mixins StructureVoidBlockPassthroughMixin | dimblend/experience/mixin/StructureVoidBlockPassthroughMixin.java:45 | @Mixin(StructureVoidBlock.class)
35 mixins ExplosionVoidFitPassthroughMixin | dimblend/experience/mixin/ExplosionVoidFitPassthroughMixin.java:21 | @Mixin(Explosion.class)
36 mixins compat.sable.SableVoidFitBlockChangeMixin | dimblend/experience/mixin/compat/sable/SableVoidFitBlockChangeMixin.java:25 | @Mixin(value = SableCommonEvents.class, remap = false)
37 mixins BuriedTreasureShellMarkerMixin | dimblend/experience/mixin/BuriedTreasureShellMarkerMixin.java:29 | @Mixin(BuriedTreasurePieces.BuriedTreasurePiece.class)
38 mixins ExplorationMapFunctionBanMixin | dimblend/experience/mixin/ExplorationMapFunctionBanMixin.java:29 | @Mixin(ExplorationMapFunction.class)
39 mixins LootItemAccessor | dimblend/experience/mixin/LootItemAccessor.java:13 | @Mixin(LootItem.class)
40 mixins LootPoolAccessor | dimblend/experience/mixin/LootPoolAccessor.java:16 | @Mixin(LootPool.class)
41 mixins LootPoolEntryContainerAccessor | dimblend/experience/mixin/LootPoolEntryContainerAccessor.java:15 | @Mixin(LootPoolEntryContainer.class)
42 mixins LootPoolSingletonContainerAccessor | dimblend/experience/mixin/LootPoolSingletonContainerAccessor.java:14 | @Mixin(LootPoolSingletonContainer.class)
43 mixins CompositeEntryBaseAccessor | dimblend/experience/mixin/CompositeEntryBaseAccessor.java:15 | @Mixin(CompositeEntryBase.class)
44 mixins LootTableAccessor | dimblend/experience/mixin/LootTableAccessor.java:14 | @Mixin(LootTable.class)
45 mixins compat.dimblend.WarpGateBlockMixin | dimblend/experience/mixin/compat/dimblend/WarpGateBlockMixin.java:23 | @Mixin(targets = "dimblend.block.WarpGateBlock", remap = false)
46 mixins compat.coldsweat.RainWetnessShelterMixin | dimblend/experience/mixin/compat/coldsweat/RainWetnessShelterMixin.java:46 | @Mixin(WorldHelper.class)
47 mixins compat.cdg.DieselEngineRampMixin | dimblend/experience/mixin/compat/cdg/DieselEngineRampMixin.java:75 | @Mixin({DieselEngineBlockEntity.class, ModularDieselEngineBlockEntity.class})
48 mixins compat.cdg.HugeDieselEngineMixin | dimblend/experience/mixin/compat/cdg/HugeDieselEngineMixin.java:59 | @Mixin(HugeDieselEngineBlockEntity.class)
49 mixins compat.cdg.CdgEngineTankCapacityMixin | dimblend/experience/mixin/compat/cdg/CdgEngineTankCapacityMixin.java:30 | @Mixin(DieselEngineBlockEntity.class)
50 mixins compat.cdg.CdgModularEngineTankCapacityMixin | dimblend/experience/mixin/compat/cdg/CdgModularEngineTankCapacityMixin.java:35 | @Mixin(ModularDieselEngineBlockEntity.class)
51 mixins compat.cdg.EngineThrottleLockMixin | dimblend/experience/mixin/compat/cdg/EngineThrottleLockMixin.java:18 | @Mixin(IEngine.class)
52 mixins compat.cdg.ModularEngineRedstoneMixin | dimblend/experience/mixin/compat/cdg/ModularEngineRedstoneMixin.java:12 | @Mixin(ModularDieselEngineBlockEntity.class)
53 mixins compat.cdg.CdgEngineGoggleFuelHintMixin | dimblend/experience/mixin/compat/cdg/CdgEngineGoggleFuelHintMixin.java:22 | @Mixin({DieselEngineBlockEntity.class, ModularDieselEngineBlockEntity.class, HugeDieselEngineBlockEntity.class})
54 mixins compat.cdg.OilChunksSavedDataMixin | dimblend/experience/mixin/compat/cdg/OilChunksSavedDataMixin.java:23 | @Mixin(OilChunksSavedData.class)
55 mixins compat.cdg.OilScannerItemMixin | dimblend/experience/mixin/compat/cdg/OilScannerItemMixin.java:19 | @Mixin(OilScannerItem.class)
56 mixins compat.cca.ElectricMotorMixin | dimblend/experience/mixin/compat/cca/ElectricMotorMixin.java:63 | @Mixin(ElectricMotorBlockEntity.class)
57 mixins compat.cca.AlternatorIdleDrainMixin | dimblend/experience/mixin/compat/cca/AlternatorIdleDrainMixin.java:44 | @Mixin(AlternatorBlockEntity.class)
58 mixins compat.cca.AlternatorCapacityMixin | dimblend/experience/mixin/compat/cca/AlternatorCapacityMixin.java:39 | @Mixin(AlternatorBlockEntity.class)
59 mixins compat.cca.AlternatorOverstressLatchMixin | dimblend/experience/mixin/compat/cca/AlternatorOverstressLatchMixin.java:56 | @Mixin(AlternatorBlockEntity.class)
60 mixins compat.create.AlternatorLatchSyncMixin | dimblend/experience/mixin/compat/create/AlternatorLatchSyncMixin.java:25 | @Mixin(KineticBlockEntity.class)
61 mixins compat.create.ItemDrainIrrigationMixin | dimblend/experience/mixin/compat/create/ItemDrainIrrigationMixin.java:34 | @Mixin(ItemDrainBlockEntity.class)
62 mixins compat.create.ItemDrainGrowthBoostMixin | dimblend/experience/mixin/compat/create/ItemDrainGrowthBoostMixin.java:31 | @Mixin(ItemDrainBlockEntity.class)
63 mixins compat.create.ItemDrainNetherEvaporationMixin | dimblend/experience/mixin/compat/create/ItemDrainNetherEvaporationMixin.java:32 | @Mixin(ItemDrainBlockEntity.class)
64 mixins compat.create.ItemDrainPipeRefillMixin | dimblend/experience/mixin/compat/create/ItemDrainPipeRefillMixin.java:28 | @Mixin(ItemDrainBlockEntity.class)
65 mixins compat.create.ItemDrainHudSyncMixin | dimblend/experience/mixin/compat/create/ItemDrainHudSyncMixin.java:36 | @Mixin(ItemDrainBlockEntity.class)
66 mixins compat.create.PortableEngineAttachMixin | dimblend/experience/mixin/compat/create/PortableEngineAttachMixin.java:30 | @Mixin(RotationPropagator.class)
67 mixins compat.create.RotationPropagatorInvoker | dimblend/experience/mixin/compat/create/RotationPropagatorInvoker.java:18 | @Mixin(RotationPropagator.class)
68 mixins compat.create.KineticNetworkUnloadedAccessor | dimblend/experience/mixin/compat/create/KineticNetworkUnloadedAccessor.java:13 | @Mixin(KineticNetwork.class)
69 mixins compat.create.KineticUnloadedShareMixin | dimblend/experience/mixin/compat/create/KineticUnloadedShareMixin.java:31 | @Mixin(KineticBlockEntity.class)
70 mixins compat.create.KineticNetworkLedgerTraceMixin | dimblend/experience/mixin/compat/create/KineticNetworkLedgerTraceMixin.java:25 | @Mixin(KineticNetwork.class)
71 mixins compat.fluid.GutterOutletPrecipitationMixin | dimblend/experience/mixin/compat/fluid/GutterOutletPrecipitationMixin.java:25 | @Mixin(GutterOutletBlockEntity.class)
72 mixins compat.fluid.GutterOutletBiomeProjectionMixin | dimblend/experience/mixin/compat/fluid/GutterOutletBiomeProjectionMixin.java:28 | @Mixin(GutterOutletBlockEntity.class)
73 mixins compat.fluid.SmartGutterOutletBiomeProjectionMixin | dimblend/experience/mixin/compat/fluid/SmartGutterOutletBiomeProjectionMixin.java:28 | @Mixin(SmartGutterOutletBlockEntity.class)
74 mixins compat.fluid.CopperSinkTankMixin | dimblend/experience/mixin/compat/fluid/CopperSinkTankMixin.java:17 | @Mixin(targets = "com.adonis.fluid.block.CopperSink.CopperSinkBlockEntity$CopperSinkTank")
75 mixins compat.fluid.CopperSinkDisplayMixin | dimblend/experience/mixin/compat/fluid/CopperSinkDisplayMixin.java:12 | @Mixin(CopperSinkBlockEntity.class)
76 mixins compat.fluid.CopperTapLeakMixin | dimblend/experience/mixin/compat/fluid/CopperTapLeakMixin.java:17 | @Mixin(CopperTapBlockEntity.class)
77 mixins compat.fluid.CopperTapCookeryFillMixin | dimblend/experience/mixin/compat/fluid/CopperTapCookeryFillMixin.java:26 | @Mixin(value = CopperTapBlockEntity.class, remap = false)
78 mixins compat.fluid.PowderSnowBucketDrainMixin | dimblend/experience/mixin/compat/fluid/PowderSnowBucketDrainMixin.java:52 | @Mixin(targets = "com.adonis.fluid.fluid.powdersnow.PowderSnowBucketHandler$PowderSnowBucketFluidHandler", remap = false)
79 mixins compat.fluid.FlowingFluidFlowGuardMixin | dimblend/experience/mixin/compat/fluid/FlowingFluidFlowGuardMixin.java:30 | @Mixin(FlowingFluid.class)
80 mixins compat.yat.WaterBottleDrainPurityMixin | dimblend/experience/mixin/compat/yat/WaterBottleDrainPurityMixin.java:17 | @Mixin(ItemDrainBlockEntity.class)
81 mixins compat.yat.CopperSinkBottlePurityMixin | dimblend/experience/mixin/compat/yat/CopperSinkBottlePurityMixin.java:22 | @Mixin(CopperSinkBlock.class)
82 mixins compat.connected.KineticBatteryLifecycleMixin | dimblend/experience/mixin/compat/connected/KineticBatteryLifecycleMixin.java:10 | @Mixin(KineticBatteryBlockEntity.class)
83 mixins compat.connected.LinkHandlerEventHitMixin | dimblend/experience/mixin/compat/connected/LinkHandlerEventHitMixin.java:15 | @Mixin(LinkHandler.class)
84 mixins compat.connected.LinkedItemUseOverridesMixin | dimblend/experience/mixin/compat/connected/LinkedItemUseOverridesMixin.java:16 | @Mixin(ItemUseOverrides.class)
85 mixins compat.create.SteamEngineOverloadMixin | dimblend/experience/mixin/compat/create/SteamEngineOverloadMixin.java:37 | @Mixin(SteamEngineBlockEntity.class)
86 mixins compat.create.SlidingDoorBlockMixin | dimblend/experience/mixin/compat/create/SlidingDoorBlockMixin.java:33 | @Mixin(SlidingDoorBlock.class)
87 mixins compat.create.SlidingDoorBlockEntityMixin | dimblend/experience/mixin/compat/create/SlidingDoorBlockEntityMixin.java:21 | @Mixin(SlidingDoorBlockEntity.class)
88 mixins compat.create.WhistleHornBlockMixin | dimblend/experience/mixin/compat/create/WhistleHornBlockMixin.java:41 | @Mixin(WhistleBlock.class)
89 mixins compat.create.WhistleHornBlockEntityMixin | dimblend/experience/mixin/compat/create/WhistleHornBlockEntityMixin.java:33 | @Mixin(WhistleBlockEntity.class)
90 mixins compat.create.DisplayLinkUnlimitedItemMixin | dimblend/experience/mixin/compat/create/DisplayLinkUnlimitedItemMixin.java:17 | @Mixin(DisplayLinkBlockItem.class)
91 mixins compat.create.DisplayLinkUnlimitedTargetMixin | dimblend/experience/mixin/compat/create/DisplayLinkUnlimitedTargetMixin.java:21 | @Mixin(DisplayLinkBlockEntity.class)
92 mixins compat.create.stockkeeper.DollStockTickerInteractionMixin | dimblend/experience/mixin/compat/create/stockkeeper/DollStockTickerInteractionMixin.java:20 | @Mixin(StockTickerInteractionHandler.class)
93 mixins compat.create.stockkeeper.DollSeatBlockInteractionMixin | dimblend/experience/mixin/compat/create/stockkeeper/DollSeatBlockInteractionMixin.java:18 | @Mixin(SeatBlock.class)
94 mixins compat.create.stockkeeper.DollEntityItemSeatMixin | dimblend/experience/mixin/compat/create/stockkeeper/DollEntityItemSeatMixin.java:15 | @Mixin(targets = "com.github.ysbbbbbb.kaleidoscopedoll.item.DollEntityItem")
95 mixins compat.create.stockkeeper.DollStockTickerBlockEntityMixin | dimblend/experience/mixin/compat/create/stockkeeper/DollStockTickerBlockEntityMixin.java:20 | @Mixin(StockTickerBlockEntity.class)
96 mixins compat.dragonsplus.FluidHatchDirectionMixin | dimblend/experience/mixin/compat/dragonsplus/FluidHatchDirectionMixin.java:24 | @Mixin(targets = "plus.dragons.createdragonsplus.common.fluids.hatch.FluidHatchBlock", remap = false)
97 mixins compat.firefightingadd.FireHoseExtraDropMixin | dimblend/experience/mixin/compat/firefightingadd/FireHoseExtraDropMixin.java:33 | @Mixin(FireHoseBlockEntity.class)
98 mixins compat.firefightingadd.FireHosePlacementCostMixin | dimblend/experience/mixin/compat/firefightingadd/FireHosePlacementCostMixin.java:44 | @Mixin(PlaceFireHosePacket.class)
99 mixins compat.simurail.PhysicsBogeyInteractionMixin | dimblend/experience/mixin/compat/simurail/PhysicsBogeyInteractionMixin.java:32 | @Mixin(PhysicsBogeyBlock.class)
100 mixins compat.simurail.PhysicsBogeyBrakeSoundMixin | dimblend/experience/mixin/compat/simurail/PhysicsBogeyBrakeSoundMixin.java:45 | @Mixin(PhysicsBogeyBlockEntity.class)
101 mixins compat.simurail.PhysicsBogeyBrakeSignalCapMixin | dimblend/experience/mixin/compat/simurail/PhysicsBogeyBrakeSignalCapMixin.java:50 | @Mixin(PhysicsBogeyBlockEntity.class)
102 mixins compat.simurail.PhysicsBogeyDeadmanBrakeMixin | dimblend/experience/mixin/compat/simurail/PhysicsBogeyDeadmanBrakeMixin.java:27 | @Mixin(PhysicsBogeyBlockEntity.class)
103 mixins compat.simurail.PhysicsBogeyDeadmanStressMixin | dimblend/experience/mixin/compat/simurail/PhysicsBogeyDeadmanStressMixin.java:22 | @Mixin(PhysicsBogeyBlockEntity.class)
104 mixins compat.simurail.PhysicsBogeyLateralForceMixin | dimblend/experience/mixin/compat/simurail/PhysicsBogeyLateralForceMixin.java:44 | @Mixin(PhysicsBogeyBlockEntity.class)
```

#### dimblend_experience.mixins.json（续）

Java 路径相对于 `dimblend-experience/src/main/java/`，首列为 `dimblend-experience/src/main/resources/dimblend_experience.mixins.json` 的行号。

```text
105 mixins compat.simurail.AutomaticCouplerRedstoneMixin | dimblend/experience/mixin/compat/simurail/AutomaticCouplerRedstoneMixin.java:24 | @Mixin(AutomaticCouplerBlock.class)
106 mixins compat.simurail.AutomaticCouplerPartnerAccessor | dimblend/experience/mixin/compat/simurail/AutomaticCouplerPartnerAccessor.java:10 | @Mixin(AutomaticCouplerBlockEntity.class)
107 mixins compat.simurail.AutomaticCouplerChargeMixin | dimblend/experience/mixin/compat/simurail/AutomaticCouplerChargeMixin.java:39 | @Mixin(AutomaticCouplerBlockEntity.class)
108 mixins compat.simurail.AutomaticCouplerWrenchMixin | dimblend/experience/mixin/compat/simurail/AutomaticCouplerWrenchMixin.java:27 | @Mixin(AutomaticCouplerBlock.class)
109 mixins compat.simurail.AutomaticCouplerTypeAccessor | dimblend/experience/mixin/compat/simurail/AutomaticCouplerTypeAccessor.java:14 | @Mixin(AutomaticCouplerBlockEntity.class)
110 mixins compat.camerapture.CameraItemRulesMixin | dimblend/experience/mixin/compat/camerapture/CameraItemRulesMixin.java:26 | @Mixin(value = CameraItem.class, remap = false)
111 mixins compat.camerapture.CameraptureNewPictureMixin | dimblend/experience/mixin/compat/camerapture/CameraptureNewPictureMixin.java:26 | @Mixin(value = Camerapture.class, remap = false)
112 mixins compat.camerapture.PictureItemOriginMixin | dimblend/experience/mixin/compat/camerapture/PictureItemOriginMixin.java:19 | @Mixin(value = PictureItem.class, remap = false)
113 mixins compat.tavern.BarrelRecipeMixin | dimblend/experience/mixin/compat/tavern/BarrelRecipeMixin.java:20 | @Mixin(value = BarrelRecipe.class, remap = false)
114 mixins compat.tavern.BarrelBlockEntityMixin | dimblend/experience/mixin/compat/tavern/BarrelBlockEntityMixin.java:55 | @Mixin(value = BarrelBlockEntity.class, remap = false)
115 mixins compat.tavern.BarrelIngredientHandlerMixin | dimblend/experience/mixin/compat/tavern/BarrelIngredientHandlerMixin.java:13 | @Mixin(targets = "com.github.ysbbbbbb.kaleidoscopetavern.blockentity.brew.BarrelBlockEntity$1", remap = false)
116 mixins compat.starlight.CrystalbornCatalystBlockEntityAccessor | dimblend/experience/mixin/compat/starlight/CrystalbornCatalystBlockEntityAccessor.java:9 | @Mixin(value = CrystalbornCatalystBlockEntity.class, remap = false)
117 mixins compat.starlight.CrystalbornCatalystBlockEntityMixin | dimblend/experience/mixin/compat/starlight/CrystalbornCatalystBlockEntityMixin.java:28 | @Mixin(value = CrystalbornCatalystBlockEntity.class, remap = false)
118 mixins compat.starlight.CrystalbornCatalystPlacementMixin | dimblend/experience/mixin/compat/starlight/CrystalbornCatalystPlacementMixin.java:17 | @Mixin(BlockItem.class)
119 mixins compat.accessories.AccessoriesScreenOpenSurvivalMixin | dimblend/experience/mixin/compat/accessories/AccessoriesScreenOpenSurvivalMixin.java:16 | @Mixin(value = ScreenOpen.class, remap = false)
120 mixins compat.yat.VoidicWellPurityMixin | dimblend/experience/mixin/compat/yat/VoidicWellPurityMixin.java:25 | @Mixin(targets = "tamaized.voidscape.block.entity.WellBlockEntity", remap = false)
121 mixins compat.coldsweat.ThermolithBlockModeMixin | dimblend/experience/mixin/compat/coldsweat/ThermolithBlockModeMixin.java:30 | @Mixin(value = ThermolithBlock.class, remap = false)
122 mixins compat.coldsweat.ThermolithBlockEntityModeMixin | dimblend/experience/mixin/compat/coldsweat/ThermolithBlockEntityModeMixin.java:24 | @Mixin(value = ThermolithBlockEntity.class, remap = false)
123 mixins compat.coldsweat.ThermolithBlockEntityAccessor | dimblend/experience/mixin/compat/coldsweat/ThermolithBlockEntityAccessor.java:16 | @Mixin(ThermolithBlockEntity.class)
124 mixins compat.dirtywater.ShapedRecipeDirtyWaterMixin | dimblend/experience/mixin/compat/dirtywater/ShapedRecipeDirtyWaterMixin.java:21 | @Mixin(ShapedRecipe.class)
125 mixins compat.dirtywater.ShapelessRecipeDirtyWaterMixin | dimblend/experience/mixin/compat/dirtywater/ShapelessRecipeDirtyWaterMixin.java:17 | @Mixin(ShapelessRecipe.class)
126 mixins compat.dirtywater.CraftingMenuDirtyWaterMixin | dimblend/experience/mixin/compat/dirtywater/CraftingMenuDirtyWaterMixin.java:29 | @Mixin(CraftingMenu.class)
127 mixins compat.dirtywater.BasinBlockEntityDirtyWaterMixin | dimblend/experience/mixin/compat/dirtywater/BasinBlockEntityDirtyWaterMixin.java:26 | @Mixin(value = BasinBlockEntity.class, remap = false)
128 mixins compat.dirtywater.BasinRecipeDirtyWaterMixin | dimblend/experience/mixin/compat/dirtywater/BasinRecipeDirtyWaterMixin.java:21 | @Mixin(value = BasinRecipe.class, remap = false)
129 mixins compat.dirtywater.GenericItemEmptyingDirtyWaterMixin | dimblend/experience/mixin/compat/dirtywater/GenericItemEmptyingDirtyWaterMixin.java:23 | @Mixin(value = GenericItemEmptying.class, remap = false)
130 mixins compat.dirtywater.FluidHelperBasinHandDirtyWaterMixin | dimblend/experience/mixin/compat/dirtywater/FluidHelperBasinHandDirtyWaterMixin.java:23 | @Mixin(value = FluidHelper.class, remap = false)
131 mixins compat.dirtywater.StockpotDirtyWaterMixin | dimblend/experience/mixin/compat/dirtywater/StockpotDirtyWaterMixin.java:27 | @Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.StockpotBlockEntity", remap = false)
132 mixins compat.dirtywater.TeapotDirtyWaterMixin | dimblend/experience/mixin/compat/dirtywater/TeapotDirtyWaterMixin.java:23 | @Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.TeapotBlockEntity", remap = false)
133 mixins compat.dirtywater.TeapotItemDirtyWaterMixin | dimblend/experience/mixin/compat/dirtywater/TeapotItemDirtyWaterMixin.java:25 | @Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.item.TeapotItem", remap = false)
134 mixins compat.toolbelt.ToolBeltConfigBackpackGuardMixin | dimblend/experience/mixin/compat/toolbelt/ToolBeltConfigBackpackGuardMixin.java:26 | @Mixin(targets = "dev.gigaherz.toolbelt.ConfigData", remap = false)
135 mixins compat.sophisticated.RecipeHelperClientLevelMixin | dimblend/experience/mixin/compat/sophisticated/RecipeHelperClientLevelMixin.java:28 | @Mixin(targets = "net.p3pp3rf1y.sophisticatedcore.util.RecipeHelper", remap = false)
136 mixins compat.sophisticated.StorageContainerMenuSyncMixin | dimblend/experience/mixin/compat/sophisticated/StorageContainerMenuSyncMixin.java:46 | @Mixin(targets = "net.p3pp3rf1y.sophisticatedcore.common.gui.StorageContainerMenuBase", remap = false)
137 mixins compat.sophisticated.SlotSuppliedHandlerMixin | dimblend/experience/mixin/compat/sophisticated/SlotSuppliedHandlerMixin.java:20 | @Mixin(targets = "net.p3pp3rf1y.sophisticatedcore.common.gui.SlotSuppliedHandler", remap = false)
138 mixins compat.sophisticated.CraftingItemHandlerMixin | dimblend/experience/mixin/compat/sophisticated/CraftingItemHandlerMixin.java:20 | @Mixin(targets = "net.p3pp3rf1y.sophisticatedcore.upgrades.crafting.CraftingItemHandler", remap = false)
139 mixins compat.sophisticated.UpgradeContainerBaseWrapperSyncMixin | dimblend/experience/mixin/compat/sophisticated/UpgradeContainerBaseWrapperSyncMixin.java:19 | @Mixin(targets = "net.p3pp3rf1y.sophisticatedcore.common.gui.UpgradeContainerBase", remap = false)
140 mixins compat.sophisticated.CraftingUpgradeContainerMixin | dimblend/experience/mixin/compat/sophisticated/CraftingUpgradeContainerMixin.java:31 | @Mixin(targets = "net.p3pp3rf1y.sophisticatedcore.upgrades.crafting.CraftingUpgradeContainer", remap = false)
141 mixins compat.sophisticated.BlockConverterRecipeContainerMixin | dimblend/experience/mixin/compat/sophisticated/BlockConverterRecipeContainerMixin.java:36 | @Mixin(targets = "net.p3pp3rf1y.sophisticatedcore.upgrades.blockconverter.BlockConverterRecipeContainer", remap = false)
142 mixins compat.sophisticated.BlockConverterUpgradeContainerMixin | dimblend/experience/mixin/compat/sophisticated/BlockConverterUpgradeContainerMixin.java:20 | @Mixin(targets = "net.p3pp3rf1y.sophisticatedcore.upgrades.blockconverter.BlockConverterUpgradeContainer", remap = false)
143 mixins compat.sophisticated.SmithingUpgradeContainerMixin | dimblend/experience/mixin/compat/sophisticated/SmithingUpgradeContainerMixin.java:29 | @Mixin(targets = "net.p3pp3rf1y.sophisticatedbackpacks.upgrades.smithing.SmithingUpgradeContainer", remap = false)
144 mixins compat.simurail.PhysicsBogeyChaseBrakeMarkerMixin | dimblend/experience/mixin/compat/simurail/PhysicsBogeyChaseBrakeMarkerMixin.java:28 | @Mixin(PhysicsBogeyBlockEntity.class)
145 mixins ShulkerClosedImmunityMixin | dimblend/experience/mixin/ShulkerClosedImmunityMixin.java:28 | @Mixin(Shulker.class)
146 mixins ShulkerPeekAccess | dimblend/experience/mixin/ShulkerPeekAccess.java:14 | @Mixin(Shulker.class)
147 mixins PlayerLadderClimbMixin | dimblend/experience/mixin/PlayerLadderClimbMixin.java:41 | @Mixin(LivingEntity.class)
148 mixins HopperBlockEntitySpeedMixin | dimblend/experience/mixin/HopperBlockEntitySpeedMixin.java:19 | @Mixin(HopperBlockEntity.class)
149 mixins HopperBlockEntityTransferMixin | dimblend/experience/mixin/HopperBlockEntityTransferMixin.java:26 | @Mixin(HopperBlockEntity.class)
150 mixins BaseSpawnerWaveLimitMixin | dimblend/experience/mixin/BaseSpawnerWaveLimitMixin.java:51 | @Mixin(BaseSpawner.class)
151 mixins TrialSpawnerRetireMixin | dimblend/experience/mixin/TrialSpawnerRetireMixin.java:32 | @Mixin(TrialSpawner.class)
152 mixins FarmBlockMaintainMixin | dimblend/experience/mixin/FarmBlockMaintainMixin.java:17 | @Mixin(FarmBlock.class)
153 mixins VanillaInventoryCodeHooksSpeedMixin | dimblend/experience/mixin/VanillaInventoryCodeHooksSpeedMixin.java:19 | @Mixin(value = VanillaInventoryCodeHooks.class, remap = false)
154 mixins compat.sable.CreateGeneratorPlacementBanMixin | dimblend/experience/mixin/compat/sable/CreateGeneratorPlacementBanMixin.java:22 | @Mixin(BlockItem.class)
155 mixins compat.create.CreateWindmillBearingSableGuardMixin | dimblend/experience/mixin/compat/create/CreateWindmillBearingSableGuardMixin.java:16 | @Mixin(value = WindmillBearingBlockEntity.class, remap = false)
156 mixins compat.create.CreateWaterWheelSableGuardMixin | dimblend/experience/mixin/compat/create/CreateWaterWheelSableGuardMixin.java:19 | @Mixin(value = SmartBlockEntity.class, remap = false)
157 mixins compat.create.FluidValveBlockEntityMixin | dimblend/experience/mixin/compat/create/FluidValveBlockEntityMixin.java:40 | @Mixin(FluidValveBlockEntity.class)
158 mixins compat.create.SmartBlockEntityExhaustNbtMixin | dimblend/experience/mixin/compat/create/SmartBlockEntityExhaustNbtMixin.java:27 | @Mixin(SmartBlockEntity.class)
159 mixins compat.create.PoweredShaftBlockExhaustMixin | dimblend/experience/mixin/compat/create/PoweredShaftBlockExhaustMixin.java:32 | @Mixin(PoweredShaftBlock.class)
160 mixins compat.create.SteamEngineExhaustGuardMixin | dimblend/experience/mixin/compat/create/SteamEngineExhaustGuardMixin.java:29 | @Mixin(SteamEngineBlock.class)
161 mixins compat.create.AndesiteFunnelRedstoneMixin | dimblend/experience/mixin/compat/create/AndesiteFunnelRedstoneMixin.java:32 | @Mixin(AbstractFunnelBlock.class)
162 mixins compat.create.AndesiteFunnelPlacementMixin | dimblend/experience/mixin/compat/create/AndesiteFunnelPlacementMixin.java:25 | @Mixin({AbstractFunnelBlock.class, FunnelBlock.class, BeltFunnelBlock.class})
163 mixins compat.create.AndesiteFunnelInsertMixin | dimblend/experience/mixin/compat/create/AndesiteFunnelInsertMixin.java:21 | @Mixin(FunnelBlock.class)
164 mixins compat.create.AndesiteFunnelModeMixin | dimblend/experience/mixin/compat/create/AndesiteFunnelModeMixin.java:21 | @Mixin(FunnelBlockEntity.class)
165 mixins compat.cdg.CdgBurnerAudioMixin | dimblend/experience/mixin/compat/cdg/CdgBurnerAudioMixin.java:32 | @Mixin(targets = "com.jesz.createdieselgenerators.content.burner.BurnerBlockEntity", remap = false)
166 mixins compat.cdg.CdgEnginePistonRepairMixin | dimblend/experience/mixin/compat/cdg/CdgEnginePistonRepairMixin.java:61 | @Mixin({DieselEngineBlock.class, ModularDieselEngineBlock.class, HugeDieselEngineBlock.class})
167 mixins compat.cdg.CdgPistonDamageDropMixin | dimblend/experience/mixin/compat/cdg/CdgPistonDamageDropMixin.java:42 | @Mixin({DieselEngineBlock.class, ModularDieselEngineBlock.class, HugeDieselEngineBlock.class})
168 mixins compat.cdg.CdgPistonDamageRestoreMixin | dimblend/experience/mixin/compat/cdg/CdgPistonDamageRestoreMixin.java:27 | @Mixin(BlockItem.class)
169 mixins compat.cdg.CdgPistonDamagedSyncMixin | dimblend/experience/mixin/compat/cdg/CdgPistonDamagedSyncMixin.java:30 | @Mixin({DieselEngineBlockEntity.class, ModularDieselEngineBlockEntity.class, HugeDieselEngineBlockEntity.class})
170 mixins compat.cdg.EngineFuelGateMixin | dimblend/experience/mixin/compat/cdg/EngineFuelGateMixin.java:42 | @Mixin(value = IEngine.class, remap = false)
171 mixins compat.cca.LiquidBlazeBurnerSoundMixin | dimblend/experience/mixin/compat/cca/LiquidBlazeBurnerSoundMixin.java:21 | @Mixin(value = LiquidBlazeBurnerBlockEntity.class, remap = false)
172 mixins compat.cca.LiquidBlazeBurnerFuelMixin | dimblend/experience/mixin/compat/cca/LiquidBlazeBurnerFuelMixin.java:39 | @Mixin(value = LiquidBlazeBurnerBlockEntity.class, remap = false)
173 mixins compat.cca.SubLevelWireDistanceMixin | dimblend/experience/mixin/compat/cca/SubLevelWireDistanceMixin.java:26 | @Mixin(targets = "dev.codex.sablecreateadditioncompat.SubLevelWireTransforms", remap = false)
174 mixins compat.simurail.AutomaticCouplerWireBreakMixin | dimblend/experience/mixin/compat/simurail/AutomaticCouplerWireBreakMixin.java:21 | @Mixin(value = AutomaticCouplerBlockEntity.class, remap = false)
175 mixins compat.simurail.PhysicsBogeyZeroHoldMixin | dimblend/experience/mixin/compat/simurail/PhysicsBogeyZeroHoldMixin.java:28 | @Mixin(PhysicsBogeyBlockEntity.class)
176 mixins compat.simurail.PhysicsBogeyAxleBrakeHoldMixin | dimblend/experience/mixin/compat/simurail/PhysicsBogeyAxleBrakeHoldMixin.java:43 | @Mixin(PhysicsBogeyAxle.class)
177 mixins compat.simurail.BogeySetOptionsSurvivalMixin | dimblend/experience/mixin/compat/simurail/BogeySetOptionsSurvivalMixin.java:22 | @Mixin(value = PhysicsBogeySetOptionsPacket.class, remap = false)
178 mixins compat.cookery.TeapotItemBarMixin | dimblend/experience/mixin/compat/cookery/TeapotItemBarMixin.java:29 | @Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.item.TeapotItem", remap = false)
179 mixins compat.cookery.TeapotRecipeMixin | dimblend/experience/mixin/compat/cookery/TeapotRecipeMixin.java:18 | @Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.crafting.recipe.TeapotRecipe", remap = false)
180 mixins compat.coldsweat.WaterskinDrinkPurityMixin | dimblend/experience/mixin/compat/coldsweat/WaterskinDrinkPurityMixin.java:37 | @Mixin(targets = "com.momosoftworks.coldsweat.common.item.FilledWaterskinItem", remap = false)
181 mixins compat.coldsweat.WaterskinPurityMixin | dimblend/experience/mixin/compat/coldsweat/WaterskinPurityMixin.java:25 | @Mixin(targets = "com.momosoftworks.coldsweat.common.item.WaterskinItem", remap = false)
182 mixins compat.coldsweat.SoulspringLampDataMixin | dimblend/experience/mixin/compat/coldsweat/SoulspringLampDataMixin.java:26 | @Mixin(value = SoulspringLampData.class, remap = false)
183 mixins compat.coldsweat.SoulspringLampItemMixin | dimblend/experience/mixin/compat/coldsweat/SoulspringLampItemMixin.java:43 | @Mixin(value = SoulspringLampItem.class, remap = false)
184 mixins compat.coldsweat.SoulLampTempModifierMixin | dimblend/experience/mixin/compat/coldsweat/SoulLampTempModifierMixin.java:28 | @Mixin(value = SoulLampTempModifier.class, remap = false)
185 mixins compat.firefighting.WaterIntakePurityMixin | dimblend/experience/mixin/compat/firefighting/WaterIntakePurityMixin.java:49 | @Mixin(targets = "com.mikoalopex.createfirefightingadd.content.fluids.water_intake.WaterIntakeBlockEntity", remap = false)
186 mixins compat.sophisticatedcore.PumpUpgradeWrapperPurityMixin | dimblend/experience/mixin/compat/sophisticatedcore/PumpUpgradeWrapperPurityMixin.java:50 | @Mixin(targets = "net.p3pp3rf1y.sophisticatedcore.upgrades.pump.PumpUpgradeWrapper", remap = false)
187 mixins compat.tavern.BarrelBlockMixin | dimblend/experience/mixin/compat/tavern/BarrelBlockMixin.java:29 | @Mixin(value = BarrelBlock.class, remap = false)
188 mixins compat.tavern.FluidUtilsPurityMixin | dimblend/experience/mixin/compat/tavern/FluidUtilsPurityMixin.java:32 | @Mixin(value = FluidUtils.class, remap = false)
189 mixins compat.tavern.TapBlockMixin | dimblend/experience/mixin/compat/tavern/TapBlockMixin.java:37 | @Mixin(value = TapBlock.class, remap = false)
190 mixins compat.yat.BucketPickupPurityMixin | dimblend/experience/mixin/compat/yat/BucketPickupPurityMixin.java:32 | @Mixin(BucketItem.class)
191 mixins compat.yat.CauldronFluidHandlerPurityMixin | dimblend/experience/mixin/compat/yat/CauldronFluidHandlerPurityMixin.java:45 | @Mixin(targets = "com.adonis.fluid.handler.CauldronFluidHandler", remap = false)
192 mixins compat.yat.CauldronPurityMixin | dimblend/experience/mixin/compat/yat/CauldronPurityMixin.java:32 | @Mixin({CauldronBlock.class, LayeredCauldronBlock.class})
193 mixins compat.yat.CopperTapCauldronPurityMixin | dimblend/experience/mixin/compat/yat/CopperTapCauldronPurityMixin.java:25 | @Mixin(targets = "com.adonis.fluid.block.CopperTap.CopperTapBlockEntity", remap = false)
194 mixins compat.yat.CopperTapWaterloggedPurityMixin | dimblend/experience/mixin/compat/yat/CopperTapWaterloggedPurityMixin.java:30 | @Mixin(targets = "com.adonis.fluid.block.CopperTap.CopperTapBlockEntity$WaterloggedBlockFluidHandler", remap = false)
195 mixins compat.yat.DispenseWaterPurityMixin | dimblend/experience/mixin/compat/yat/DispenseWaterPurityMixin.java:42 | @Mixin(DefaultDispenseItemBehavior.class)
196 mixins compat.yat.DrinkByHandFilterMixin | dimblend/experience/mixin/compat/yat/DrinkByHandFilterMixin.java:56 | @Mixin(targets = "dev.minhnh.yetanotherthirst.NeoForgeNetwork$DrinkByHandPacket", remap = false)
197 mixins compat.yat.FluidDrainingBehaviourPurityMixin | dimblend/experience/mixin/compat/yat/FluidDrainingBehaviourPurityMixin.java:30 | @Mixin(FluidDrainingBehaviour.class)
198 mixins compat.yat.GutterDrainerPurityMixin | dimblend/experience/mixin/compat/yat/GutterDrainerPurityMixin.java:29 | @Mixin(targets = "com.adonis.fluid.block.GutterOutlet.GutterFluidDrainingBehaviour", remap = false)
199 mixins compat.yat.GutterOutletPurityMixin | dimblend/experience/mixin/compat/yat/GutterOutletPurityMixin.java:30 | @Mixin(targets = "com.adonis.fluid.block.GutterOutlet.GutterOutletBlockEntity", remap = false)
```

#### dimblend_experience.mixins.json（续）

Java 路径相对于 `dimblend-experience/src/main/java/`，首列为 `dimblend-experience/src/main/resources/dimblend_experience.mixins.json` 的行号。

```text
200 mixins compat.yat.HosePulleyFluidHandlerPurityMixin | dimblend/experience/mixin/compat/yat/HosePulleyFluidHandlerPurityMixin.java:26 | @Mixin(HosePulleyFluidHandler.class)
201 mixins compat.yat.OpenEndedPipePurityMixin | dimblend/experience/mixin/compat/yat/OpenEndedPipePurityMixin.java:46 | @Mixin(OpenEndedPipe.class)
202 mixins compat.yat.VanillaFluidTargetsPurityMixin | dimblend/experience/mixin/compat/yat/VanillaFluidTargetsPurityMixin.java:29 | @Mixin(targets = "com.simibubi.create.content.fluids.pipes.VanillaFluidTargets", remap = false)
203 mixins compat.yat.WaterPurityBlockPosMixin | dimblend/experience/mixin/compat/yat/WaterPurityBlockPosMixin.java:22 | @Mixin(WaterPurity.class)
204 mixins compat.yat.WaterPurityDrinkFilterMixin | dimblend/experience/mixin/compat/yat/WaterPurityDrinkFilterMixin.java:23 | @Mixin(WaterPurity.class)
205 mixins compat.disenchantingtable.DisenchantmentHelperCurseMixin | dimblend/experience/mixin/compat/disenchantingtable/DisenchantmentHelperCurseMixin.java:24 | @Mixin(targets = "neoforge.com.cursee.disenchanting_table.core.util.DisenchantmentHelper", remap = false)
206 mixins compat.cosmeticarmor.CosmeticArmorBackpackBanMixin | dimblend/experience/mixin/compat/cosmeticarmor/CosmeticArmorBackpackBanMixin.java:29 | @Mixin(targets = "lain.mods.cos.impl.inventory.ContainerCosArmor$3", remap = false)
207 mixins compat.curios.CuriosContainerSurvivalMixin | dimblend/experience/mixin/compat/curios/CuriosContainerSurvivalMixin.java:26 | @Mixin(targets = "top.theillusivec4.curios.common.inventory.container.CuriosContainer", remap = false)
208 mixins compat.gunsmith.GunDurabilityFireMixin | dimblend/experience/mixin/compat/gunsmith/GunDurabilityFireMixin.java:39 | @Mixin(targets = "mod.cdv.gdb.GunDurability", remap = false)
209 mixins compat.gunsmith.GunsmithAnvilMenuMixin | dimblend/experience/mixin/compat/gunsmith/GunsmithAnvilMenuMixin.java:49 | @Mixin(value = AnvilMenu.class, priority = 900)
210 mixins compat.gunsmith.GunsmithBulletDamageMixin | dimblend/experience/mixin/compat/gunsmith/GunsmithBulletDamageMixin.java:36 | @Mixin(targets = "com.tacz.guns.entity.EntityKineticBullet", remap = false)
211 mixins compat.gunsmith.GunsmithMeleeDamageMixin | dimblend/experience/mixin/compat/gunsmith/GunsmithMeleeDamageMixin.java:23 | @Mixin(targets = "com.tacz.guns.item.ModernKineticGunItem", remap = false)
212 mixins compat.gunsmith.GunsmithServerReloadMixin | dimblend/experience/mixin/compat/gunsmith/GunsmithServerReloadMixin.java:30 | @Mixin(targets = "com.tacz.guns.item.ModernKineticGunScriptAPI", remap = false)
213 mixins compat.gunsmith.GunsmithReloadMagDurabilityMixin | dimblend/experience/mixin/compat/gunsmith/GunsmithReloadMagDurabilityMixin.java:30 | @Mixin(targets = "com.tacz.guns.item.ModernKineticGunItem", priority = 900, remap = false)
214 mixins compat.gunsmith.AttachmentNoRepairMixin | dimblend/experience/mixin/compat/gunsmith/AttachmentNoRepairMixin.java:25 | @Mixin(targets = "com.tacz.guns.item.AttachmentItem", priority = 1100, remap = false)
215 mixins compat.gunsmith.GunsmithGunNoRepairMixin | dimblend/experience/mixin/compat/gunsmith/GunsmithGunNoRepairMixin.java:28 | @Mixin(targets = "com.tacz.guns.item.ModernKineticGunItem", priority = 1100, remap = false)
218 client client.InBedChatScreenMixin | dimblend/experience/mixin/client/InBedChatScreenMixin.java:20 | @Mixin(InBedChatScreen.class)
219 client client.LocalPlayerMidAirJumpMixin | dimblend/experience/mixin/client/LocalPlayerMidAirJumpMixin.java:46 | @Mixin(LocalPlayer.class)
220 client client.FrontlightBlockChangeMixin | dimblend/experience/mixin/client/FrontlightBlockChangeMixin.java:13 | @Mixin(LevelChunk.class)
221 client client.SableSubLevelSpriteAnimationMixin | dimblend/experience/mixin/client/SableSubLevelSpriteAnimationMixin.java:30 | @Mixin(targets = "dev.ryanhcode.sable.sublevel.render.vanilla.VanillaChunkedSubLevelRenderData", remap = false)
222 client client.SableSingleBlockSpriteAnimationMixin | dimblend/experience/mixin/client/SableSingleBlockSpriteAnimationMixin.java:33 | @Mixin(targets = "dev.ryanhcode.sable.sublevel.render.vanilla.VanillaSingleSubLevelRenderData", remap = false)
223 client client.SableParticleRenderPoseMixin | dimblend/experience/mixin/client/SableParticleRenderPoseMixin.java:35 | @Mixin(Particle.class)
224 client client.SableParticleEngineRenderPoseMixin | dimblend/experience/mixin/client/SableParticleEngineRenderPoseMixin.java:36 | @Mixin(ParticleEngine.class)
225 client client.SableCritParticleInitMixin | dimblend/experience/mixin/client/SableCritParticleInitMixin.java:24 | @Mixin(CritParticle.class)
226 client client.VeilWrappedDepthStencilMixin | dimblend/experience/mixin/client/VeilWrappedDepthStencilMixin.java:18 | @Mixin(targets = "foundry.veil.api.client.render.framebuffer.AdvancedFboTextureAttachment", remap = false)
227 client client.VeilFboStencilClearMixin | dimblend/experience/mixin/client/VeilFboStencilClearMixin.java:39 | @Mixin(targets = { "foundry.veil.impl.client.render.framebuffer.LegacyAdvancedFboImpl", "foundry.veil.impl.client.render.wrapper.LegacyVanillaAdvancedFboWrapper" }, remap = false)
228 client client.VeilDsaFboStencilClearMixin | dimblend/experience/mixin/client/VeilDsaFboStencilClearMixin.java:46 | @Mixin(targets = { "foundry.veil.impl.client.render.framebuffer.DSAAdvancedFboImpl", "foundry.veil.impl.client.render.wrapper.DSAVanillaAdvancedFboWrapper" }, remap = false)
229 client compat.lootjournal.LootJournalPickupRenderMixin | dimblend/experience/mixin/compat/lootjournal/LootJournalPickupRenderMixin.java:27 | @Mixin(targets = "dev.obscuria.lootjournal.client.renderer.PickupComponent", remap = false)
230 client compat.lootjournal.LootJournalLayoutSanitizerMixin | dimblend/experience/mixin/compat/lootjournal/LootJournalLayoutSanitizerMixin.java:20 | @Mixin(targets = "dev.obscuria.lootjournal.client.renderer.layout.LayoutParser", remap = false)
231 client compat.lootjournal.LootJournalItemIconRenderMixin | dimblend/experience/mixin/compat/lootjournal/LootJournalItemIconRenderMixin.java:30 | @Mixin(targets = "dev.obscuria.lootjournal.client.events.ItemPickupEvent", remap = false)
232 client compat.tacz.TaCzScopeStencilCleanupMixin | dimblend/experience/mixin/compat/tacz/TaCzScopeStencilCleanupMixin.java:51 | @Mixin(targets = "com.tacz.guns.client.model.BedrockAttachmentModel", remap = false)
233 client compat.tacz.TaczGunHudInspectMixin | dimblend/experience/mixin/compat/tacz/TaczGunHudInspectMixin.java:22 | @Mixin(targets = "com.tacz.guns.client.gui.overlay.GunHudOverlay", remap = false)
234 client compat.toolbelt.ToolBeltRadialMenuBackpackGuardMixin | dimblend/experience/mixin/compat/toolbelt/ToolBeltRadialMenuBackpackGuardMixin.java:25 | @Mixin(targets = "dev.gigaherz.toolbelt.client.ClientEvents", remap = false)
235 client compat.create.StockKeeperRequestScreenOrderMixin | dimblend/experience/mixin/compat/create/StockKeeperRequestScreenOrderMixin.java:35 | @Mixin(StockKeeperRequestScreen.class)
236 client compat.sophisticated.StorageScreenInitialSyncMixin | dimblend/experience/mixin/compat/sophisticated/StorageScreenInitialSyncMixin.java:29 | @Mixin(targets = "net.p3pp3rf1y.sophisticatedcore.client.gui.StorageScreenBase", remap = false)
237 client compat.railways.PhantomSpriteManagerMixin | dimblend/experience/mixin/compat/railways/PhantomSpriteManagerMixin.java:39 | @Mixin(targets = "com.railwayteam.railways.content.custom_tracks.phantom.PhantomSpriteManager", remap = false)
238 client compat.camerapture.PictureItemFrameMixin | dimblend/experience/mixin/compat/camerapture/PictureItemFrameMixin.java:21 | @Mixin(ItemFrameRenderer.class)
239 client compat.camerapture.CameraPictureCropMixin | dimblend/experience/mixin/compat/camerapture/CameraPictureCropMixin.java:13 | @Mixin(value = PictureTaker.class, remap = false)
240 client compat.camerapture.CameraViewfinderMixin | dimblend/experience/mixin/compat/camerapture/CameraViewfinderMixin.java:12 | @Mixin(value = CameraViewFinder.class, remap = false)
241 client compat.camerapture.CameraPreGuiCaptureMixin | dimblend/experience/mixin/compat/camerapture/CameraPreGuiCaptureMixin.java:11 | @Mixin(GameRenderer.class)
242 client client.ItemStackNicknameMixin | dimblend/experience/mixin/client/ItemStackNicknameMixin.java:15 | @Mixin(ItemStack.class)
243 client client.MouseClickMixin | dimblend/experience/mixin/client/MouseClickMixin.java:26 | @Mixin(MouseHandler.class)
244 client compat.cca.ElectricMotorSoundClientMixin | dimblend/experience/mixin/compat/cca/ElectricMotorSoundClientMixin.java:71 | @Mixin(ElectricMotorBlockEntity.class)
245 client client.compat.cca.CrossSableWireThicknessMixin | dimblend/experience/mixin/client/compat/cca/CrossSableWireThicknessMixin.java:26 | @Mixin(value = WireNodeRenderer.class, remap = false)
246 client compat.cca.ElectricMotorGoggleMixin | dimblend/experience/mixin/compat/cca/ElectricMotorGoggleMixin.java:44 | @Mixin(ElectricMotorBlockEntity.class)
247 client compat.create.ItemDrainGoggleMixin | dimblend/experience/mixin/compat/create/ItemDrainGoggleMixin.java:37 | @Mixin(ItemDrainBlockEntity.class)
248 client compat.create.SlidingDoorRendererMixin | dimblend/experience/mixin/compat/create/SlidingDoorRendererMixin.java:14 | @Mixin(SlidingDoorRenderer.class)
249 client compat.create.GameRendererDoorOverhangMixin | dimblend/experience/mixin/compat/create/GameRendererDoorOverhangMixin.java:13 | @Mixin(value = GameRenderer.class, priority = 1500)
250 client compat.create.WhistleHornClientMixin | dimblend/experience/mixin/compat/create/WhistleHornClientMixin.java:41 | @Mixin(WhistleBlockEntity.class)
251 client compat.create.CrushingWheelControllerParticleMixin | dimblend/experience/mixin/compat/create/CrushingWheelControllerParticleMixin.java:30 | @Mixin(CrushingWheelControllerBlock.class)
252 client compat.create.CrushingWheelControllerBeParticleMixin | dimblend/experience/mixin/compat/create/CrushingWheelControllerBeParticleMixin.java:35 | @Mixin(CrushingWheelControllerBlockEntity.class)
253 client compat.create.CrushingWheelKineticEffectParticleMixin | dimblend/experience/mixin/compat/create/CrushingWheelKineticEffectParticleMixin.java:18 | @Mixin(KineticEffectHandler.class)
254 client compat.create.CrushingWheelRotationIndicatorMixin | dimblend/experience/mixin/compat/create/CrushingWheelRotationIndicatorMixin.java:40 | @Mixin(RotationIndicatorParticle.class)
255 client compat.create.ElectricMotorGeneratorStatsMixin | dimblend/experience/mixin/compat/create/ElectricMotorGeneratorStatsMixin.java:41 | @Mixin(GeneratingKineticBlockEntity.class)
256 client compat.create.stockkeeper.DollStockKeeperRequestScreenMixin | dimblend/experience/mixin/compat/create/stockkeeper/DollStockKeeperRequestScreenMixin.java:36 | @Mixin(StockKeeperRequestScreen.class)
257 client compat.simurail.PhysicsBogeyTrackSoundMixin | dimblend/experience/mixin/compat/simurail/PhysicsBogeyTrackSoundMixin.java:32 | @Mixin(PhysicsBogeyBlockEntity.class)
258 client compat.simurail.PhysicsBogeyWideGaugeParticleMixin | dimblend/experience/mixin/compat/simurail/PhysicsBogeyWideGaugeParticleMixin.java:30 | @Mixin(PhysicsBogeyBlockEntity.class)
259 client compat.simurail.PhysicsBogeyDeadmanParticleMixin | dimblend/experience/mixin/compat/simurail/PhysicsBogeyDeadmanParticleMixin.java:25 | @Mixin(PhysicsBogeyBlockEntity.class)
260 client compat.simurail.AutomaticCouplerChargeParticleMixin | dimblend/experience/mixin/compat/simurail/AutomaticCouplerChargeParticleMixin.java:27 | @Mixin(AutomaticCouplerBlockEntity.class)
261 client compat.tavern.BarrelJeiCategoryMixin | dimblend/experience/mixin/compat/tavern/BarrelJeiCategoryMixin.java:15 | @Mixin(targets = "com.github.ysbbbbbb.kaleidoscopetavern.compat.jei.category.BarrelRecipeCategory", remap = false)
262 client compat.tavern.BarrelEmiRecipeMixin | dimblend/experience/mixin/compat/tavern/BarrelEmiRecipeMixin.java:15 | @Mixin(targets = "com.github.ysbbbbbb.kaleidoscopetavern.compat.emi.category.EmiBarrelRecipe", remap = false)
263 client compat.tavern.BarrelReiCategoryMixin | dimblend/experience/mixin/compat/tavern/BarrelReiCategoryMixin.java:15 | @Mixin(targets = "com.github.ysbbbbbb.kaleidoscopetavern.compat.rei.category.ReiBarrelRecipeCategory", remap = false)
264 client compat.accessories.AccessoriesClientSurvivalMixin | dimblend/experience/mixin/compat/accessories/AccessoriesClientSurvivalMixin.java:22 | @Mixin(value = AccessoriesClient.class, remap = false)
265 client client.VeilMutableDepthStencilDetachMixin | dimblend/experience/mixin/client/VeilMutableDepthStencilDetachMixin.java:30 | @Mixin(targets = "foundry.veil.impl.client.render.framebuffer.AdvancedFboMutableTextureAttachment", remap = false)
266 client client.VeilVanillaWrapperStencilMixin | dimblend/experience/mixin/client/VeilVanillaWrapperStencilMixin.java:30 | @Mixin(targets = "foundry.veil.impl.client.render.wrapper.VanillaAdvancedFboWrapper", remap = false)
267 client client.compat.coldsweat.SoulspringLampTooltipMixin | dimblend/experience/mixin/client/compat/coldsweat/SoulspringLampTooltipMixin.java:30 | @Mixin(value = ClientSoulspringTooltip.class, remap = false)
268 client client.compat.coldsweat.SoulspringLampRendererMixin | dimblend/experience/mixin/client/compat/coldsweat/SoulspringLampRendererMixin.java:22 | @Mixin(value = SoulSpringLampRenderer.class, remap = false)
269 client client.compat.curios.CuriosScreenSurvivalMixin | dimblend/experience/mixin/client/compat/curios/CuriosScreenSurvivalMixin.java:24 | @Mixin(targets = "top.theillusivec4.curios.client.gui.CuriosScreen", remap = false)
270 client compat.simurail.PhysicsBogeyMinimumSpeedParticleMixin | dimblend/experience/mixin/compat/simurail/PhysicsBogeyMinimumSpeedParticleMixin.java:26 | @Mixin(PhysicsBogeyBlockEntity.class)
271 client compat.simurail.BogeyOptionsScreenSurvivalMixin | dimblend/experience/mixin/compat/simurail/BogeyOptionsScreenSurvivalMixin.java:34 | @Mixin(value = PhysicsBogeyOptionsScreen.class, remap = false)
272 client compat.simurail.BogeyMenuScreenSurvivalMixin | dimblend/experience/mixin/compat/simurail/BogeyMenuScreenSurvivalMixin.java:61 | @Mixin(value = PhysicsBogeyMenuScreen.class, remap = false)
273 client compat.cookery.TeapotEmiRecipeMixin | dimblend/experience/mixin/compat/cookery/TeapotEmiRecipeMixin.java:17 | @Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.compat.emi.category.EmiTeapotRecipe", remap = false)
274 client compat.cookery.TeapotJeiCategoryMixin | dimblend/experience/mixin/compat/cookery/TeapotJeiCategoryMixin.java:24 | @Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.compat.jei.category.TeapotRecipeCategory", remap = false)
275 client compat.cookery.TeapotReiCategoryMixin | dimblend/experience/mixin/compat/cookery/TeapotReiCategoryMixin.java:15 | @Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.compat.rei.category.ReiTeapotRecipeCategory", remap = false)
276 client compat.create.FluidValveVisualMixin | dimblend/experience/mixin/compat/create/FluidValveVisualMixin.java:25 | @Mixin(FluidValveVisual.class)
277 client compat.fluid.CopperSinkTooltipSummaryMixin | dimblend/experience/mixin/compat/fluid/CopperSinkTooltipSummaryMixin.java:23 | @Mixin(ItemDescription.class)
278 client compat.gunsmith.GunsmithClientAnimationMixin | dimblend/experience/mixin/compat/gunsmith/GunsmithClientAnimationMixin.java:28 | @Mixin(targets = "com.tacz.guns.api.client.animation.ObjectAnimationRunner", remap = false)
279 client compat.gunsmith.GunsmithGunLevelTooltipMixin | dimblend/experience/mixin/compat/gunsmith/GunsmithGunLevelTooltipMixin.java:38 | @Mixin(targets = "com.tacz.guns.client.tooltip.ClientGunTooltip", remap = false)
280 client compat.gunsmith.GunsmithSoundPitchMixin | dimblend/experience/mixin/compat/gunsmith/GunsmithSoundPitchMixin.java:36 | @Mixin(targets = "com.tacz.guns.client.sound.SoundPlayManager", remap = false)
281 client compat.gunsmith.GunsmithUnjamSpeedMixin | dimblend/experience/mixin/compat/gunsmith/GunsmithUnjamSpeedMixin.java:25 | @Mixin(targets = "mod.cdv.gdb.network.StartJamWorkerPacket", remap = false)
282 client compat.gunsmith.JeiGunsmithRepairPluginMixin | dimblend/experience/mixin/compat/gunsmith/JeiGunsmithRepairPluginMixin.java:20 | @Mixin(targets = "mod.cdv.gdb.jei.JeiRepairPlugin", remap = false)
```

#### dimblend_radio.mixins.json

Java 路径相对于 `dimblend-radio/src/main/java/`，首列为 `dimblend-radio/src/main/resources/dimblend_radio.mixins.json` 的行号。

```text
8 mixins JukeboxControlMixin | dimblend/radio/mixin/JukeboxControlMixin.java:35 | @Mixin(JukeboxBlock.class)
9 mixins JukeboxRedstoneInputMixin | dimblend/radio/mixin/JukeboxRedstoneInputMixin.java:34 | @Mixin(JukeboxBlock.class)
12 client SoundCacheAccessor | dimblend/radio/mixin/SoundCacheAccessor.java:19 | @Mixin(net.minecraft.client.sounds.SoundManager.class)
13 client SoundBufferMixin | dimblend/radio/mixin/SoundBufferMixin.java:26 | @Mixin(net.minecraft.client.sounds.SoundBufferLibrary.class)
14 client client.RadioCameraMixin | dimblend/radio/mixin/client/RadioCameraMixin.java:21 | @Mixin(GameRenderer.class)
15 client client.AcousticPaletteVersionMixin | dimblend/radio/mixin/client/AcousticPaletteVersionMixin.java:14 | @Mixin(PalettedContainer.class)
16 client client.RadioStreamingChannelMixin | dimblend/radio/mixin/client/RadioStreamingChannelMixin.java:22 | @Mixin(Channel.class)
17 client client.SoundManagerAccessor | dimblend/radio/mixin/client/SoundManagerAccessor.java:8 | @Mixin(SoundManager.class)
18 client client.SoundEngineAccessor | dimblend/radio/mixin/client/SoundEngineAccessor.java:12 | @Mixin(SoundEngine.class)
19 client client.SoundEngineReloadMixin | dimblend/radio/mixin/client/SoundEngineReloadMixin.java:11 | @Mixin(SoundEngine.class)
20 client client.MusicDuckingMixin | dimblend/radio/mixin/client/MusicDuckingMixin.java:21 | @Mixin(MusicManager.class)
21 client client.SoundEngineMusicDuckingMixin | dimblend/radio/mixin/client/SoundEngineMusicDuckingMixin.java:21 | @Mixin(SoundEngine.class)
22 client client.JukeboxGoggleMixin | dimblend/radio/mixin/client/JukeboxGoggleMixin.java:72 | @Mixin(JukeboxBlockEntity.class)
23 client client.JukeboxTuneMixin | dimblend/radio/mixin/client/JukeboxTuneMixin.java:43 | @Mixin(JukeboxBlock.class)
```

### A2 · Mod 入口、注解事件订阅和注册事件

以下为 95 条 @Mod 或 @EventBusSubscriber 注解的声明索引。Dist.CLIENT 由注解侧别隔离。其他 subscriber 以及构造器手动注册路径对照 A3 和入口审计。

```text
dimblend/src/main/java/dimblend/DimBlend.java:58 @Mod("dimblend")
dimblend/src/main/java/dimblend/band/BandTrainSync.java:46 @EventBusSubscriber(modid = "dimblend")
dimblend/src/main/java/dimblend/client/ClientPauseBridge.java:21 @EventBusSubscriber(modid = "dimblend", value = Dist.CLIENT)
dimblend/src/main/java/dimblend/client/MeshPressureSampler.java:13 @EventBusSubscriber(modid = "dimblend", value = Dist.CLIENT)
dimblend/src/main/java/dimblend/client/WarpGateRenderSetup.java:30 @EventBusSubscriber(modid = "dimblend", value = Dist.CLIENT)
dimblend/src/main/java/dimblend/compat/AetherPlacementBanCompat.java:16 @EventBusSubscriber(modid = "dimblend")
dimblend/src/main/java/dimblend/diagnostics/SkyTimeTraceSettings.java:10 @EventBusSubscriber(modid = "dimblend", bus = EventBusSubscriber.Bus.MOD)
dimblend/src/main/java/dimblend/worldgen/StarterDepot.java:24 @EventBusSubscriber(modid = "dimblend")
dimblend-asyncsave/src/main/java/dimblend/asyncsave/DimBlendAsyncSave.java:7 @Mod(DimBlendAsyncSave.MODID)
dimblend-blocks/src/main/java/dimblend/blocks/CreativeTabContents.java:17 @EventBusSubscriber(modid = DimBlendBlocks.MODID)
dimblend-blocks/src/main/java/dimblend/blocks/DimBlendBlocks.java:27 @Mod(DimBlendBlocks.MODID)
dimblend-blocks/src/main/java/dimblend/blocks/client/CopycatLoadRenderRefresh.java:16 @EventBusSubscriber(modid = DimBlendBlocks.MODID, value = Dist.CLIENT)
dimblend-blocks/src/main/java/dimblend/blocks/client/CreativeCopycatClient.java:47 @EventBusSubscriber(modid = DimBlendBlocks.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
dimblend-blocks/src/main/java/dimblend/blocks/client/CreativeCopycatHidingClient.java:18 @EventBusSubscriber(modid = DimBlendBlocks.MODID, value = Dist.CLIENT)
dimblend-blocks/src/main/java/dimblend/blocks/client/CreativeKineticsClient.java:67 @EventBusSubscriber(modid = DimBlendBlocks.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
dimblend-blocks/src/main/java/dimblend/blocks/client/LavaCoolTooltipClient.java:15 @EventBusSubscriber(modid = DimBlendBlocks.MODID, value = Dist.CLIENT)
dimblend-blocks/src/main/java/dimblend/blocks/fragile/FragileFluidResults.java:24 @EventBusSubscriber(modid = DimBlendBlocks.MODID)
dimblend-blocks/src/main/java/dimblend/blocks/fragile/FragileStonesCreativeTab.java:12 @EventBusSubscriber(modid = DimBlendBlocks.MODID)
dimblend-blocks/src/main/java/dimblend/blocks/fragile/LavaQuenchSmokeTrail.java:28 @EventBusSubscriber(modid = DimBlendBlocks.MODID)
dimblend-blocks/src/main/java/dimblend/blocks/fragile/WaterBucketLavaQuench.java:51 @EventBusSubscriber(modid = DimBlendBlocks.MODID)
dimblend-blocks/src/main/java/dimblend/blocks/treasure/ShellMarkerCreativeTab.java:12 @EventBusSubscriber(modid = DimBlendBlocks.MODID)
dimblend-carwash/src/main/java/dimblend/carwash/DimBlendCarwash.java:27 @Mod(DimBlendCarwash.MODID)
dimblend-carwash/src/main/java/dimblend/carwash/client/CarwashClientSetup.java:22 @EventBusSubscriber(modid = DimBlendCarwash.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
dimblend-carwash/src/main/java/dimblend/carwash/client/CreativeSlabDripClient.java:36 @EventBusSubscriber(modid = DimBlendCarwash.MODID, value = Dist.CLIENT)
dimblend-craft/src/main/java/dimblend/craft/DimblendCraft.java:31 @Mod(DimblendCraft.MODID)
dimblend-craft/src/main/java/dimblend/craft/gametest/TrainCasingRecipeGameTests.java:19 @EventBusSubscriber(modid = DimblendCraft.MODID, bus = EventBusSubscriber.Bus.MOD)
dimblend-craft/src/main/java/dimblend/craft/recipe/RecipeIngredientReloadFilter.java:14 @EventBusSubscriber(modid = DimblendCraft.MODID)
dimblend-dragonchase/src/main/java/dimblend/dragonchase/DimBlendDragonChase.java:26 @Mod(DimBlendDragonChase.MODID)
dimblend-experience/src/main/java/dimblend/experience/DimBlend.java:48 @Mod(DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/chassis/ChassisEvents.java:24 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/chassis/ChassisNetwork.java:8 @EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
dimblend-experience/src/main/java/dimblend/experience/chassis/RailwayCasingRecovery.java:29 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/client/DimBlendClient.java:18 @EventBusSubscriber(modid = DimBlend.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
dimblend-experience/src/main/java/dimblend/experience/client/NicknameKeyHandler.java:20 @EventBusSubscriber(modid = DimBlend.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
dimblend-experience/src/main/java/dimblend/experience/client/TuningClient.java:23 @EventBusSubscriber(modid = DimBlend.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
dimblend-experience/src/main/java/dimblend/experience/curse/CurseEvents.java:40 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/curse/CurseNetwork.java:13 @EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
dimblend-experience/src/main/java/dimblend/experience/exploration/BedRestRules.java:31 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/exploration/DeathRules.java:28 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/exploration/DepthCurse.java:34 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/exploration/ExplorationNetwork.java:12 @EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
dimblend-experience/src/main/java/dimblend/experience/exploration/MonsterCensusCommand.java:20 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/exploration/MonsterDensitySpawnGuard.java:39 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/exploration/PortalBan.java:27 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/exploration/SafeZoneSpawnGuard.java:20 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/exploration/StructureBedGuard.java:25 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/exploration/VillagerMasterRules.java:44 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/gametest/ChassisGameTests.java:33 @EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
dimblend-experience/src/main/java/dimblend/experience/gametest/ChassisInteractionGameTests.java:40 @EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
dimblend-experience/src/main/java/dimblend/experience/gametest/ChassisWorldAnchorGameTests.java:54 @EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
dimblend-experience/src/main/java/dimblend/experience/gametest/RailwayCasingRecoveryGameTests.java:40 @EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
dimblend-experience/src/main/java/dimblend/experience/loot/ExplorationMapLootFilter.java:38 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/nickname/NicknameCommand.java:20 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/nickname/NicknameNetwork.java:13 @EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
dimblend-experience/src/main/java/dimblend/experience/nickname/NicknameSync.java:14 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/reward/RewardWagonEvents.java:40 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/tuning/TuningConfigEvents.java:10 @EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
dimblend-experience/src/main/java/dimblend/experience/tuning/TuningEvents.java:11 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/tuning/TuningNetwork.java:16 @EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
dimblend-experience/src/main/java/dimblend/experience/compat/cdg/CdgPlacementGuard.java:46 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/compat/connected/LinkedTransmitterDebugSettings.java:9 @EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
dimblend-experience/src/main/java/dimblend/experience/compat/connected/LinkedTransmitterDiagnostics.java:31 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/compat/create/ItemDrainNetherHeatRules.java:59 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/compat/create/TrainHornNetwork.java:9 @EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
dimblend-experience/src/main/java/dimblend/experience/compat/createeggproduction/EggCollectorModelInstaller.java:21 @EventBusSubscriber(modid = DimBlend.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
dimblend-experience/src/main/java/dimblend/experience/compat/dndecor/FrontlightSpotlight.java:21 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/compat/gunsmith/GunsmithDecoratorEvents.java:24 @EventBusSubscriber(modid = DimBlend.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
dimblend-experience/src/main/java/dimblend/experience/compat/kaleidoscopegrilling/BigVatModelInstaller.java:28 @EventBusSubscriber(modid = DimBlend.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
dimblend-experience/src/main/java/dimblend/experience/compat/sable/ChassisProbeCommand.java:33 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/compat/simulated/PhysicsAssemblerGuard.java:40 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/compat/simulated/PortableEngineExclusivity.java:64 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/compat/simurail/SimurailBlockGuard.java:42 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/compat/simurail/TrainDeadmanNetwork.java:12 @EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
dimblend-experience/src/main/java/dimblend/experience/compat/simurail/TrainDeadmanSync.java:18 @EventBusSubscriber(modid = DimBlend.MODID)
dimblend-experience/src/main/java/dimblend/experience/compat/create/observer/ObserverBlazeClient.java:15 @EventBusSubscriber(modid = DimBlend.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
dimblend-radio/src/main/java/dimblend/radio/DimBlendRadio.java:15 @Mod(DimBlendRadio.MODID)
dimblend-radio/src/main/java/dimblend/radio/client/AcousticBakeView.java:49 @EventBusSubscriber(modid = DimBlendRadio.MODID, value = Dist.CLIENT)
dimblend-radio/src/main/java/dimblend/radio/client/AcousticRecordingCommand.java:29 @EventBusSubscriber(modid = DimBlendRadio.MODID, value = Dist.CLIENT)
dimblend-radio/src/main/java/dimblend/radio/client/RadioController.java:34 @EventBusSubscriber(modid = DimBlendRadio.MODID, value = Dist.CLIENT)
dimblend-radio/src/main/java/dimblend/radio/client/RadioNoteParticles.java:33 @EventBusSubscriber(modid = DimBlendRadio.MODID, value = Dist.CLIENT)
dimblend-radio/src/main/java/dimblend/radio/net/RadioNetwork.java:16 @EventBusSubscriber(modid = DimBlendRadio.MODID, bus = EventBusSubscriber.Bus.MOD)
dimblend-radio/src/main/java/dimblend/radio/server/RadioSync.java:36 @EventBusSubscriber(modid = DimBlendRadio.MODID)
dimblend-spyglass/src/main/java/dimblend/spyglass/DimBlendSpyglass.java:11 @Mod(DimBlendSpyglass.MODID)
dimblend-spyglass/src/main/java/dimblend/spyglass/client/CrosshairDistanceLayer.java:31 @EventBusSubscriber(modid = DimBlendSpyglass.MODID, value = Dist.CLIENT)
dimblend-spyglass/src/main/java/dimblend/spyglass/client/EdgeArrowLayer.java:31 @EventBusSubscriber(modid = DimBlendSpyglass.MODID, value = Dist.CLIENT)
dimblend-spyglass/src/main/java/dimblend/spyglass/client/MarkFramePublisher.java:42 @EventBusSubscriber(modid = DimBlendSpyglass.MODID, value = Dist.CLIENT)
dimblend-spyglass/src/main/java/dimblend/spyglass/client/MeasuringHud.java:29 @EventBusSubscriber(modid = DimBlendSpyglass.MODID, value = Dist.CLIENT)
dimblend-spyglass/src/main/java/dimblend/spyglass/client/SpyglassClientSetup.java:18 @EventBusSubscriber(modid = DimBlendSpyglass.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
dimblend-spyglass/src/main/java/dimblend/spyglass/client/SpyglassClientState.java:31 @EventBusSubscriber(modid = DimBlendSpyglass.MODID, value = Dist.CLIENT)
dimblend-spyglass/src/main/java/dimblend/spyglass/client/SpyglassRevealState.java:44 @EventBusSubscriber(modid = DimBlendSpyglass.MODID, value = Dist.CLIENT)
dimblend-spyglass/src/main/java/dimblend/spyglass/client/SpyglassTooltips.java:18 @EventBusSubscriber(modid = DimBlendSpyglass.MODID, value = Dist.CLIENT)
dimblend-spyglass/src/main/java/dimblend/spyglass/client/StructureMarkInput.java:31 @EventBusSubscriber(modid = DimBlendSpyglass.MODID, value = Dist.CLIENT)
dimblend-spyglass/src/main/java/dimblend/spyglass/client/StructureMarkLayer.java:59 @EventBusSubscriber(modid = DimBlendSpyglass.MODID, value = Dist.CLIENT)
dimblend-spyglass/src/main/java/dimblend/spyglass/net/SpyglassNetwork.java:11 @EventBusSubscriber(modid = DimBlendSpyglass.MODID, bus = EventBusSubscriber.Bus.MOD)
dimblend-spyglass/src/main/java/dimblend/spyglass/server/SpyglassServerService.java:60 @EventBusSubscriber(modid = DimBlendSpyglass.MODID)
```
以下是 RegisterPayloadHandlersEvent 形参的入口与委托，其他携带 PayloadRegistrar 的注册方法由网络表回溯。

```text
dimblend/src/main/java/dimblend/DimBlend.java:199 private static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
dimblend-blocks/src/main/java/dimblend/blocks/compat/rail/TrainTubeLinksPayload.java:152 private static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
dimblend-dragonchase/src/main/java/dimblend/dragonchase/DragonChaseRegistries.java:67 private static void registerPayloads(RegisterPayloadHandlersEvent event) {
dimblend-dragonchase/src/main/java/dimblend/dragonchase/music/ChaseMusicStatePayload.java:79 public static void register(RegisterPayloadHandlersEvent event) {
dimblend-experience/src/main/java/dimblend/experience/chassis/ChassisNetwork.java:11 @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
dimblend-experience/src/main/java/dimblend/experience/curse/CurseNetwork.java:17 public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
dimblend-experience/src/main/java/dimblend/experience/exploration/ExplorationNetwork.java:16 public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
dimblend-experience/src/main/java/dimblend/experience/jump/MidAirJumpNetwork.java:22 private static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
dimblend-experience/src/main/java/dimblend/experience/nickname/NicknameNetwork.java:17 public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
dimblend-experience/src/main/java/dimblend/experience/tuning/TuningNetwork.java:31 public static void register(RegisterPayloadHandlersEvent event) {
dimblend-experience/src/main/java/dimblend/experience/compat/create/TrainHornNetwork.java:16 public static void register(RegisterPayloadHandlersEvent event) {
dimblend-experience/src/main/java/dimblend/experience/compat/simurail/MinimumSpeedSync.java:35 public static void registerPayloads(RegisterPayloadHandlersEvent event, PayloadRegistrar registrar) {
dimblend-experience/src/main/java/dimblend/experience/compat/simurail/TrainDeadmanNetwork.java:16 public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
dimblend-radio/src/main/java/dimblend/radio/net/RadioNetwork.java:33 public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
dimblend-spyglass/src/main/java/dimblend/spyglass/net/SpyglassNetwork.java:33 public static void register(RegisterPayloadHandlersEvent event) {
```

### A3 · 客户端依赖扫描

扫描 src/main 的 net.minecraft.client / NeoForge client event / Blaze3D 类型导入及直接 Minecraft.getInstance()，以下每文件列第一个命中位置，另列共同/服务端路径中的本仓客户端接线。client 包、client Mixin、Dist.CLIENT 安装入口及测试工具具有不同入口约束。共同目标的 RecipeHelper 桥和 DumpFunnel 的 PoseStack 单列在 P0 检查中。公共 Mixin 的目标与 import 另对照第三方 client 包，未发现明确仅客户端的目标进 common。命中注释的 DumpFunnelLayout 无实际 Minecraft 调用。

```text
dimblend-blocks/src/main/java/dimblend/blocks/client/CopycatLoadRenderRefresh.java:7
dimblend-blocks/src/main/java/dimblend/blocks/client/CreativeCopycatClient.java:13
dimblend-blocks/src/main/java/dimblend/blocks/client/CreativeCopycatGhostRenderer.java:3
dimblend-blocks/src/main/java/dimblend/blocks/client/CreativeCopycatHidingClient.java:5
dimblend-blocks/src/main/java/dimblend/blocks/client/CreativeKineticsClient.java:20
dimblend-blocks/src/main/java/dimblend/blocks/client/HidingCopycatModel.java:4
dimblend-blocks/src/main/java/dimblend/blocks/compat/create/funnel/DumpFunnelClient.java:11
dimblend-blocks/src/main/java/dimblend/blocks/compat/create/funnel/DumpFunnelFilterSlotPositioning.java:3
dimblend-blocks/src/main/java/dimblend/blocks/compat/create/funnel/DumpFunnelLayout.java:33
dimblend-blocks/src/main/java/dimblend/blocks/compat/deployer/client/DumpPanelScreen.java:19
dimblend-blocks/src/main/java/dimblend/blocks/compat/enderstorage/client/TrainEnderChestClient.java:4
dimblend-blocks/src/main/java/dimblend/blocks/compat/enderstorage/client/TrainEnderChestItemRenderer.java:3
dimblend-blocks/src/main/java/dimblend/blocks/compat/enderstorage/client/TrainEnderChestRenderer.java:6
dimblend-blocks/src/main/java/dimblend/blocks/compat/rail/client/TrainTubeCableRenderer.java:7
dimblend-blocks/src/main/java/dimblend/blocks/compat/rail/client/TrainTubeClient.java:11
dimblend-carwash/src/main/java/dimblend/carwash/client/CarwashClientSetup.java:5
dimblend-carwash/src/main/java/dimblend/carwash/client/ChassisGrimeModel.java:6
dimblend-carwash/src/main/java/dimblend/carwash/client/ChassisGrimeQuads.java:5
dimblend-carwash/src/main/java/dimblend/carwash/client/ChassisGrimeSprites.java:5
dimblend-carwash/src/main/java/dimblend/carwash/client/CreativeSlabDripClient.java:6
dimblend-carwash/src/main/java/dimblend/carwash/client/GrimeSpriteSource.java:3
dimblend-craft/src/main/java/dimblend/craft/mixin/client/I18nAccessor.java:6
dimblend-craft/src/main/java/dimblend/craft/mixin/client/LanguageOverrideMixin.java:10
dimblend-dragonchase/src/main/java/dimblend/dragonchase/client/ChaseDragonRenderer.java:3
dimblend-dragonchase/src/main/java/dimblend/dragonchase/client/ClientCrystalMounts.java:8
dimblend-dragonchase/src/main/java/dimblend/dragonchase/client/DragonChaseClient.java:5
dimblend-dragonchase/src/main/java/dimblend/dragonchase/client/music/ChaseMusicSoundInstance.java:4
dimblend-dragonchase/src/main/java/dimblend/dragonchase/client/music/ClientChaseMusicController.java:11
dimblend-experience/src/main/java/dimblend/experience/client/BogeyTrackSound.java:8
dimblend-experience/src/main/java/dimblend/experience/client/ChassisScreen.java:9
dimblend-experience/src/main/java/dimblend/experience/client/ClientPerfChecks.java:12
dimblend-experience/src/main/java/dimblend/experience/client/DimBlendClient.java:10
dimblend-experience/src/main/java/dimblend/experience/client/LinkedTransmitterDebugClient.java:5
dimblend-experience/src/main/java/dimblend/experience/client/MotorLoopSound.java:4
dimblend-experience/src/main/java/dimblend/experience/client/NicknameKeyHandler.java:3
dimblend-experience/src/main/java/dimblend/experience/client/NicknameScreen.java:9
dimblend-experience/src/main/java/dimblend/experience/client/NvgBatteryFadeLayer.java:3
dimblend-experience/src/main/java/dimblend/experience/client/PerfChecklistScreen.java:13
dimblend-experience/src/main/java/dimblend/experience/client/SpyglassSourceScreen.java:6
dimblend-experience/src/main/java/dimblend/experience/client/SupplementTooltips.java:5
dimblend-experience/src/main/java/dimblend/experience/client/TrainHornClient.java:11
dimblend-experience/src/main/java/dimblend/experience/client/TrainHornSoundInstance.java:5
dimblend-experience/src/main/java/dimblend/experience/client/TuningClient.java:3
dimblend-experience/src/main/java/dimblend/experience/client/TuningScreen.java:12
dimblend-experience/src/main/java/dimblend/experience/client/ZProgressHud.java:6
dimblend-experience/src/main/java/dimblend/experience/client/dolls/DollKeeperSeatRenderer.java:3
dimblend-experience/src/main/java/dimblend/experience/client/dolls/DollStockKeeperScreenSupport.java:6
dimblend-experience/src/main/java/dimblend/experience/client/headlight/FrontlightIndex.java:10
dimblend-experience/src/main/java/dimblend/experience/client/headlight/HeadlightCollector.java:9
dimblend-experience/src/main/java/dimblend/experience/client/headlight/HeadlightDiagnostics.java:3
dimblend-experience/src/main/java/dimblend/experience/client/headlight/HeadlightLavaHighlight.java:3
dimblend-experience/src/main/java/dimblend/experience/client/headlight/HeadlightOcclusion.java:11
dimblend-experience/src/main/java/dimblend/experience/client/headlight/HeadlightRenderState.java:3
dimblend-experience/src/main/java/dimblend/experience/client/headlight/HeadlightRenderer.java:3
dimblend-experience/src/main/java/dimblend/experience/client/headlight/HeadlightTargets.java:3
dimblend-experience/src/main/java/dimblend/experience/client/headlight/HeadlightWorldGrid.java:8
dimblend-experience/src/main/java/dimblend/experience/client/headlight/LavaOutlineRenderTypes.java:3
dimblend-experience/src/main/java/dimblend/experience/client/headlight/VeilWrappedDepthFormat.java:3
dimblend-experience/src/main/java/dimblend/experience/compat/accessories/AccessoriesSurvivalRules.java:5
dimblend-experience/src/main/java/dimblend/experience/compat/camerapture/FramedPictureRenderer.java:3
dimblend-experience/src/main/java/dimblend/experience/compat/camerapture/PhotoOriginHud.java:7
dimblend-experience/src/main/java/dimblend/experience/compat/cca/client/CrossSableWireRenderer.java:7
dimblend-experience/src/main/java/dimblend/experience/compat/coldsweat/SoulspringLampClientOverrides.java:6
dimblend-experience/src/main/java/dimblend/experience/compat/connected/mobdisplay/MobDisplayCatalystRenderer.java:3
dimblend-experience/src/main/java/dimblend/experience/compat/create/SlidingDoorOverhangPick.java:3
dimblend-experience/src/main/java/dimblend/experience/compat/create/SlidingDoorPairedRenderer.java:3
dimblend-experience/src/main/java/dimblend/experience/compat/create/SlidingDoorSableOverhangPick.java:10
dimblend-experience/src/main/java/dimblend/experience/compat/create/observer/ObserverBlazeClient.java:8
dimblend-experience/src/main/java/dimblend/experience/compat/create/observer/ObserverBlazeRenderer.java:3
dimblend-experience/src/main/java/dimblend/experience/compat/createeggproduction/EggCollectorLayerSplitModel.java:6
dimblend-experience/src/main/java/dimblend/experience/compat/createeggproduction/EggCollectorModelInstaller.java:6
dimblend-experience/src/main/java/dimblend/experience/compat/curios/CuriosCosmeticButtonHider.java:6
dimblend-experience/src/main/java/dimblend/experience/compat/gunsmith/GunOverDurabilityDecorator.java:3
dimblend-experience/src/main/java/dimblend/experience/compat/gunsmith/GunsmithAnimations.java:7
dimblend-experience/src/main/java/dimblend/experience/compat/gunsmith/GunsmithDecoratorEvents.java:12
dimblend-experience/src/main/java/dimblend/experience/compat/kaleidoscopegrilling/BigVatCutoutModel.java:3
dimblend-experience/src/main/java/dimblend/experience/compat/kaleidoscopegrilling/BigVatModelInstaller.java:6
dimblend-experience/src/main/java/dimblend/experience/compat/lootjournal/LootJournalIconDiagnostics.java:5
dimblend-experience/src/main/java/dimblend/experience/compat/sable/SableAnimationDiagnostics.java:5
dimblend-experience/src/main/java/dimblend/experience/compat/sable/SodiumSpriteAnimationBridge.java:8
dimblend-experience/src/main/java/dimblend/experience/compat/sable/SubLevelAnimatedSprites.java:7
dimblend-experience/src/main/java/dimblend/experience/compat/sable/SubLevelParticleRenderPose.java:7
dimblend-experience/src/main/java/dimblend/experience/compat/sophisticated/SophisticatedClientLevels.java:16
dimblend-experience/src/main/java/dimblend/experience/compat/tacz/ScopeAimProgress.java:5
dimblend-experience/src/main/java/dimblend/experience/compat/tacz/TaczReloadInspectClient.java:9
dimblend-experience/src/main/java/dimblend/experience/mixin/client/FrontlightBlockChangeMixin.java:4
dimblend-experience/src/main/java/dimblend/experience/mixin/client/InBedChatScreenMixin.java:3
dimblend-experience/src/main/java/dimblend/experience/mixin/client/LocalPlayerMidAirJumpMixin.java:8
dimblend-experience/src/main/java/dimblend/experience/mixin/client/MouseClickMixin.java:5
dimblend-experience/src/main/java/dimblend/experience/mixin/client/SableCritParticleInitMixin.java:8
dimblend-experience/src/main/java/dimblend/experience/mixin/client/SableParticleEngineRenderPoseMixin.java:12
dimblend-experience/src/main/java/dimblend/experience/mixin/client/SableParticleRenderPoseMixin.java:9
dimblend-experience/src/main/java/dimblend/experience/mixin/client/SableSingleBlockSpriteAnimationMixin.java:3
dimblend-experience/src/main/java/dimblend/experience/mixin/client/SableSubLevelSpriteAnimationMixin.java:6
dimblend-experience/src/main/java/dimblend/experience/mixin/client/VeilDsaFboStencilClearMixin.java:3
dimblend-experience/src/main/java/dimblend/experience/mixin/client/VeilFboStencilClearMixin.java:3
dimblend-experience/src/main/java/dimblend/experience/mixin/client/VeilVanillaWrapperStencilMixin.java:3
dimblend-experience/src/main/java/dimblend/experience/mixin/client/compat/cca/CrossSableWireThicknessMixin.java:3
dimblend-experience/src/main/java/dimblend/experience/mixin/client/compat/curios/CuriosScreenSurvivalMixin.java:11
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/camerapture/CameraPictureCropMixin.java:5
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/camerapture/CameraPreGuiCaptureMixin.java:4
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/camerapture/CameraViewfinderMixin.java:5
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/camerapture/PictureItemFrameMixin.java:5
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/cca/ElectricMotorSoundClientMixin.java:7
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/create/CrushingWheelRotationIndicatorMixin.java:12
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/create/GameRendererDoorOverhangMixin.java:4
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/create/SlidingDoorRendererMixin.java:3
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/create/stockkeeper/DollStockKeeperRequestScreenMixin.java:11
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/gunsmith/GunsmithSoundPitchMixin.java:6
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/gunsmith/GunsmithUnjamSpeedMixin.java:5
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/lootjournal/LootJournalItemIconRenderMixin.java:3
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/lootjournal/LootJournalPickupRenderMixin.java:7
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/railways/PhantomSpriteManagerMixin.java:7
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/simurail/AutomaticCouplerChargeParticleMixin.java:8
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/simurail/BogeyMenuScreenSurvivalMixin.java:15
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/simurail/BogeyOptionsScreenSurvivalMixin.java:7
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/simurail/PhysicsBogeyDeadmanParticleMixin.java:7
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/simurail/PhysicsBogeyMinimumSpeedParticleMixin.java:7
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/simurail/PhysicsBogeyTrackSoundMixin.java:9
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/simurail/PhysicsBogeyWideGaugeParticleMixin.java:7
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/sophisticated/RecipeHelperClientLevelMixin.java:23
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/sophisticated/StorageScreenInitialSyncMixin.java:4
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/tacz/TaCzScopeStencilCleanupMixin.java:8
dimblend-radio/src/main/java/dimblend/radio/client/AcousticBakeScheduler.java:29
dimblend-radio/src/main/java/dimblend/radio/client/AcousticBakeView.java:3
dimblend-radio/src/main/java/dimblend/radio/client/AcousticDownloadNotice.java:6
dimblend-radio/src/main/java/dimblend/radio/client/AcousticIdleGate.java:5
dimblend-radio/src/main/java/dimblend/radio/client/AcousticRecordingCommand.java:10
dimblend-radio/src/main/java/dimblend/radio/client/RadioAcousticController.java:20
dimblend-radio/src/main/java/dimblend/radio/client/RadioAudibility.java:7
dimblend-radio/src/main/java/dimblend/radio/client/RadioAudioStream.java:5
dimblend-radio/src/main/java/dimblend/radio/client/RadioController.java:12
dimblend-radio/src/main/java/dimblend/radio/client/RadioEndVoices.java:15
dimblend-radio/src/main/java/dimblend/radio/client/RadioInjector.java:4
dimblend-radio/src/main/java/dimblend/radio/client/RadioInstance.java:4
dimblend-radio/src/main/java/dimblend/radio/client/RadioMusicDucking.java:4
dimblend-radio/src/main/java/dimblend/radio/client/RadioNoteParticles.java:6
dimblend-radio/src/main/java/dimblend/radio/client/RadioStreamPump.java:3
dimblend-radio/src/main/java/dimblend/radio/client/RadioTuneScreen.java:6
dimblend-radio/src/main/java/dimblend/radio/mixin/SoundBufferMixin.java:14
dimblend-radio/src/main/java/dimblend/radio/mixin/client/MusicDuckingMixin.java:13
dimblend-radio/src/main/java/dimblend/radio/mixin/client/RadioCameraMixin.java:3
dimblend-radio/src/main/java/dimblend/radio/mixin/client/RadioStreamingChannelMixin.java:3
dimblend-radio/src/main/java/dimblend/radio/mixin/client/SoundEngineAccessor.java:4
dimblend-radio/src/main/java/dimblend/radio/mixin/client/SoundEngineMusicDuckingMixin.java:8
dimblend-radio/src/main/java/dimblend/radio/mixin/client/SoundEngineReloadMixin.java:4
dimblend-radio/src/main/java/dimblend/radio/mixin/client/SoundManagerAccessor.java:3
dimblend-spyglass/src/main/java/dimblend/spyglass/client/CrosshairDistanceLayer.java:3
dimblend-spyglass/src/main/java/dimblend/spyglass/client/EdgeArrowLayer.java:3
dimblend-spyglass/src/main/java/dimblend/spyglass/client/MarkFramePublisher.java:8
dimblend-spyglass/src/main/java/dimblend/spyglass/client/MeasuringHud.java:5
dimblend-spyglass/src/main/java/dimblend/spyglass/client/SpyglassClientState.java:10
dimblend-spyglass/src/main/java/dimblend/spyglass/client/SpyglassRevealState.java:3
dimblend-spyglass/src/main/java/dimblend/spyglass/client/SpyglassScopeGate.java:3
dimblend-spyglass/src/main/java/dimblend/spyglass/client/StructureMarkInput.java:3
dimblend-spyglass/src/main/java/dimblend/spyglass/client/StructureMarkLayer.java:3
dimblend/src/main/java/dimblend/client/BandProgressHud.java:7
dimblend/src/main/java/dimblend/client/ClientBandTrain.java:5
dimblend/src/main/java/dimblend/client/ClientDayTimeWrite.java:5
dimblend/src/main/java/dimblend/client/ClientPauseBridge.java:4
dimblend/src/main/java/dimblend/client/ClientSkyTimeTrace.java:9
dimblend/src/main/java/dimblend/client/DimBlendClient.java:11
dimblend/src/main/java/dimblend/client/MeshPressureSampler.java:5
dimblend/src/main/java/dimblend/client/RotatingDimensionEffects.java:7
dimblend/src/main/java/dimblend/client/TwilightBandFog.java:4
dimblend/src/main/java/dimblend/client/WarpGateRenderSetup.java:6
dimblend/src/main/java/dimblend/client/bandrift/BandFarSkyRenderer.java:3
dimblend/src/main/java/dimblend/client/bandrift/BandFogProfile.java:3
dimblend/src/main/java/dimblend/client/bandrift/BandFogTransition.java:8
dimblend/src/main/java/dimblend/client/bandrift/BandLightTexture.java:3
dimblend/src/main/java/dimblend/client/bandrift/BandRiftCommands.java:11
dimblend/src/main/java/dimblend/client/bandrift/BandRiftRenderState.java:3
dimblend/src/main/java/dimblend/client/bandrift/BandRiftRenderer.java:3
dimblend/src/main/java/dimblend/client/bandrift/BandRiftShaders.java:3
dimblend/src/main/java/dimblend/client/bandrift/ClientForceLoadedSables.java:9
dimblend/src/main/java/dimblend/client/bandrift/WarpGateMembraneRenderer.java:3
dimblend/src/main/java/dimblend/client/mirage/ClientMirageChunk.java:9
dimblend/src/main/java/dimblend/client/mirage/ClientMirageManager.java:3
dimblend/src/main/java/dimblend/client/mirage/MirageSectionBaker.java:3
dimblend/src/main/java/dimblend/client/mirage/MirageSectionMesh.java:3
dimblend/src/main/java/dimblend/compat/starlight/StarlightWeatherClient.java:5
dimblend/src/main/java/dimblend/mixin/BiomeManagerMixin.java:7
dimblend/src/main/java/dimblend/mixin/BiomeNotifierMixin.java:5
dimblend/src/main/java/dimblend/mixin/ClientChunkCacheMixin.java:5
dimblend/src/main/java/dimblend/mixin/ClientLevelAccessor.java:3
dimblend/src/main/java/dimblend/mixin/ClientLevelDataMixin.java:6
dimblend/src/main/java/dimblend/mixin/ClientLevelMixin.java:8
dimblend/src/main/java/dimblend/mixin/ClientTimePacketTraceMixin.java:6
dimblend/src/main/java/dimblend/mixin/DimensionTypeClientMixin.java:5
dimblend/src/main/java/dimblend/mixin/ShaderInstanceMixin.java:3
dimblend/src/main/java/dimblend/mixin/sodium/DefaultShaderInterfaceRiftUniformsMixin.java:3
dimblend/src/main/java/dimblend/mixin/twilight/ClientGameEventsMixin.java:4
dimblend/src/main/java/dimblend/mixin/twilight/LockedBiomeToastHandlerMixin.java:4
dimblend/src/main/java/dimblend/mixin/twilight/StructureProtectionPacketMixin.java:4
dimblend/src/main/java/dimblend/mixin/twilight/TFDimensionClientMixin.java:4
dimblend/src/main/java/dimblend/mixin/twilight/TFWeatherRendererMixin.java:7
dimblend/src/main/java/dimblend/mixin/twilight/TwilightForestRenderInfoMixin.java:4
```
以下为路径名之外的本仓客户端接线命中，包含侧别已由配置隔离的兼容类。

```text
dimblend/src/main/java/dimblend/DimBlend.java:11:import dimblend.client.DimBlendClient;
dimblend-carwash/src/main/java/dimblend/carwash/DimBlendCarwash.java:8:import dimblend.carwash.client.CreativeSlabDripClient;
dimblend-dragonchase/src/main/java/dimblend/dragonchase/music/ChaseMusicStatePayload.java:4:import dimblend.dragonchase.client.music.ClientChaseMusicController;
dimblend-dragonchase/src/main/java/dimblend/dragonchase/entity/CrystalMountsPayload.java:4:import dimblend.dragonchase.client.ClientCrystalMounts;
dimblend-dragonchase/src/main/java/dimblend/dragonchase/entity/CrystalBeams.java:4:import dimblend.dragonchase.client.ClientCrystalBeams;
dimblend-dragonchase/src/main/java/dimblend/dragonchase/DimBlendDragonChase.java:7:import dimblend.dragonchase.client.DragonChaseClient;
dimblend-blocks/src/main/java/dimblend/blocks/mixin/compat/create/CreateCopycatLoadRenderMixin.java:4:import dimblend.blocks.client.CopycatLoadRenderRefresh;
dimblend/src/main/java/dimblend/time/TimeLockPayload.java:3:import dimblend.client.ClientDayTimeWrite;
dimblend/src/main/java/dimblend/time/TimeLockPayload.java:4:import dimblend.client.ClientTimeLock;
dimblend-blocks/src/main/java/dimblend/blocks/mixin/compat/copycats/CopycatsLoadRenderMixin.java:5:import dimblend.blocks.client.CopycatLoadRenderRefresh;
dimblend-radio/src/main/java/dimblend/radio/net/RadioNetwork.java:53:                        dimblend.radio.client.RadioTuneClient.receive(payload)));
dimblend-radio/src/main/java/dimblend/radio/net/ClientRadioState.java:41:        dimblend.radio.client.RadioController.onStateChanged();
dimblend/src/main/java/dimblend/bandrift/ForceLoadedSablePayload.java:3:import dimblend.client.bandrift.ClientForceLoadedSables;
dimblend-blocks/src/main/java/dimblend/blocks/DimBlendBlocks.java:18:import dimblend.blocks.compat.enderstorage.client.TrainEnderChestClient;
dimblend-blocks/src/main/java/dimblend/blocks/DimBlendBlocks.java:84:                    dimblend.blocks.compat.deployer.client.DumpGaugeClient.register(modEventBus);
dimblend-blocks/src/main/java/dimblend/blocks/DimBlendBlocks.java:102:                dimblend.blocks.compat.rail.client.TrainTubeClient.register(modEventBus);
dimblend/src/main/java/dimblend/mixin/BiomeNotifierMixin.java:4:import dimblend.client.ClientBandLane;
dimblend-radio/src/main/java/dimblend/radio/mixin/SoundBufferMixin.java:13:import dimblend.radio.client.RadioAudioStream;
dimblend/src/main/java/dimblend/mixin/ClientLevelMixin.java:6:import dimblend.client.ClientSkyTimeTrace;
dimblend/src/main/java/dimblend/mixin/ClientLevelMixin.java:7:import dimblend.client.ClientTimeLock;
dimblend/src/main/java/dimblend/mixin/ClientLevelDataMixin.java:4:import dimblend.client.ClientTimeLock;
dimblend/src/main/java/dimblend/mixin/ClientLevelDataMixin.java:5:import dimblend.client.ClientSkyTimeTrace;
dimblend/src/main/java/dimblend/band/BandTrainPayload.java:3:import dimblend.client.ClientBandTrain;
dimblend/src/main/java/dimblend/band/BandLanePayload.java:3:import dimblend.client.ClientBandLane;
dimblend/src/main/java/dimblend/band/BandInfoPayload.java:3:import dimblend.client.ClientBandProgress;
dimblend/src/main/java/dimblend/mixin/DimensionTypeClientMixin.java:4:import dimblend.client.ClientTimeLock;
dimblend/src/main/java/dimblend/mixin/ClientTimePacketTraceMixin.java:5:import dimblend.client.ClientSkyTimeTrace;
dimblend-blocks/src/main/java/dimblend/blocks/compat/rail/TrainTubeLinksPayload.java:9:import dimblend.blocks.compat.rail.client.ClientTrainTubeLinks;
dimblend-blocks/src/main/java/dimblend/blocks/compat/rail/TrainTubeLinksPayload.java:10:import dimblend.blocks.compat.rail.client.ClientTrainTubePools;
dimblend-blocks/src/main/java/dimblend/blocks/compat/rail/TrainPressuredTubeBlockEntity.java:12:import dimblend.blocks.compat.rail.client.ClientTrainTubePools;
dimblend-experience/src/main/java/dimblend/experience/tuning/TuningNetwork.java:41:                        dimblend.experience.client.TuningClient.receive(payload)));
dimblend-experience/src/main/java/dimblend/experience/tuning/TuningNetwork.java:50:                        dimblend.experience.client.TuningClient.receivePerfReport(payload)));
dimblend/src/main/java/dimblend/mixin/NeoForgeTimePayloadTraceMixin.java:3:import dimblend.client.ClientSkyTimeTrace;
dimblend/src/main/java/dimblend/mixin/voidscape/LevelUtilClientMixin.java:3:import dimblend.client.ClientBandLane;
dimblend-experience/src/main/java/dimblend/experience/chassis/ChassisNetwork.java:22:                context.enqueueWork(() -> dimblend.experience.client.ChassisScreen.apply(payload)));
dimblend-experience/src/main/java/dimblend/experience/chassis/ChassisClientTrackRule.java:5:import dimblend.client.ClientBandLane;
dimblend-experience/src/main/java/dimblend/experience/chassis/ChassisClientTrackRule.java:6:import dimblend.client.ClientBandProgress;
dimblend/src/main/java/dimblend/mixin/sodium/ShaderParserInjectionMixin.java:3:import dimblend.client.bandrift.SodiumRiftBridge;
dimblend/src/main/java/dimblend/mixin/sodium/ShaderParserInjectionMixin.java:4:import dimblend.client.bandrift.SodiumRiftShaderSource;
dimblend/src/main/java/dimblend/mixin/sodium/ShaderLoaderProbeMixin.java:3:import dimblend.client.bandrift.SodiumRiftBridge;
dimblend/src/main/java/dimblend/mixin/sodium/DefaultShaderInterfaceRiftUniformsMixin.java:4:import dimblend.client.bandrift.SodiumRiftBridge;
dimblend/src/main/java/dimblend/mixin/sodium/DefaultShaderInterfaceRiftUniformsMixin.java:5:import dimblend.client.bandrift.VolumetricRiftState;
dimblend-blocks/src/main/java/dimblend/blocks/compat/deployer/DumpPanelBehaviour.java:26:import dimblend.blocks.compat.deployer.client.DumpGaugeClient;
dimblend-blocks/src/main/java/dimblend/blocks/compat/deployer/DumpPanelBehaviour.java:27:import dimblend.blocks.compat.deployer.client.DumpGaugePartialModels;
dimblend-experience/src/main/java/dimblend/experience/compat/create/TrainHornNetwork.java:19:                        () -> dimblend.experience.client.TrainHornClient.apply(payload)));
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/create/WhistleHornClientMixin.java:5:import dimblend.experience.client.TrainHornClient;
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/cca/ElectricMotorSoundClientMixin.java:6:import dimblend.experience.client.MotorLoopSound;
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/create/stockkeeper/DollStockKeeperRequestScreenMixin.java:8:import dimblend.experience.client.dolls.DollStockKeeperScreenSupport;
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/simurail/PhysicsBogeyTrackSoundMixin.java:7:import dimblend.experience.client.BogeyTrackSound;
dimblend-experience/src/main/java/dimblend/experience/mixin/compat/simurail/PhysicsBogeyTrackSoundMixin.java:8:import dimblend.experience.client.TrainLoopLeader;
```

### A4 · 其他共享静态状态的验证

- Core 的 MinimumSpeedState 以维度、车厢 UUID 存且已有 level unload/stop 清理。RegionOverrideStore 有 active server 生命周期，CreateTrackGraphCompat 有 stop。缓存只含注册表/反射句柄的 VoidscapeCollectorCopy 与独立 ThreadLocal 上下文分别按类加载期和调用栈检查。`dimblend/src/main/java/dimblend/api/MinimumSpeedState.java:56`、`dimblend/src/main/java/dimblend/worldgen/RegionOverrideStore.java:76`、`dimblend/src/main/java/dimblend/worldgen/RegionOverrideStore.java:128`、`dimblend/src/main/java/dimblend/compat/CreateTrackGraphCompat.java:97`、`dimblend/src/main/java/dimblend/compat/VoidscapeCollectorCopy.java:27-28`。
- Experience 的 Camerapture 待写图片来源以图片 ID 做上限为 1024 的共享暂存，达到上限清整表。多人同拍或退出失败时应该只淘汰过期项，并核验第三方请求归属。本项纳入 E1-3 的会话压力用例，与底盘会话分开存储。另以短间隔重开验证 SableVoidFit、LavaMelt、RailLock、蒸汽热区和 MarkedLavaTracker。GunsmithAccess 将 common/server reflection 与 client reflection 分开，实际枪械路径仍需按 E0-1 起服验证。`dimblend-experience/src/main/java/dimblend/experience/compat/camerapture/PhotoOriginData.java:36-70`、`dimblend-experience/src/main/java/dimblend/experience/compat/sable/SableVoidFit.java:71-74`、`dimblend-experience/src/main/java/dimblend/experience/compat/sable/SableLavaMelt.java:158-162`、`dimblend-experience/src/main/java/dimblend/experience/compat/sable/ChassisRailLock.java:75-76`、`dimblend-experience/src/main/java/dimblend/experience/compat/create/SteamEngineExhaustHeatZones.java:42-92`、`dimblend-experience/src/main/java/dimblend/experience/headlight/MarkedLavaTracker.java:87-114`、`dimblend-experience/src/main/java/dimblend/experience/compat/gunsmith/GunsmithAccess.java:74-173`。
- Blocks 的消防熔岩队列按维度，提供 clear(dim)。在 B1-1 的生命周期验收里实测两个维度同坐标的积压与释放。Carwash 的 ChassisGrimeBehaviour 有物理客户端注入的中性签名，确认服务器无 renderer reference。Craft 的 TACZ 反射/物品 Ingredient 缓存按进程和冻结注册表生命周期使用，执行两个世界和 /reload 验幂等。Radio 声学/PCM 内容缓存、Spyglass handler 引用与状态的连接清理依据前文。`dimblend-blocks/src/main/java/dimblend/blocks/compat/firefighting/LavaSprayQuenchQueue.java:30-45`、`dimblend-blocks/src/main/java/dimblend/blocks/compat/firefighting/LavaSprayQuenchQueue.java:73-105`、`dimblend-carwash/src/main/java/dimblend/carwash/chassis/ChassisGrimeBehaviour.java:37`、`dimblend-craft/src/main/java/dimblend/craft/recipe/TaczGunRecipeEditor.java:64-79`、`dimblend-craft/src/main/java/dimblend/craft/recipe/TaczGunRecipeEditor.java:161-168`。

## 附录 B · TrainTripWorld 全量顶层 JAR 元数据清单

共 203 条。202 个顶层 JAR 带 NeoForge TOML，其中 20 个同时带 Forge TOML、7 个同时带 Fabric JSON。KotlinForForge 顶层为容器，Mod ID 在内嵌项。索引覆盖另外 81 份含可识别 mod 元数据的一级 JarJar 条目。B = 双端保留候选 142，C = 客户端候选 25，A = 待定/服务器单侧候选 36。B 基于整包内容/玩法需要和底层 required 依赖闭包。C 基于 Fabric 环境声明、全 CLIENT 依赖或元数据明确描述的本地渲染/HUD。A 的元数据不足以判定服务器必装或可移除。分类用于分批装包验收。TOML 中 dependency side 与 displayTest 单独出现时不足以证明整个 mod 的物理侧。也须防止 B 中的结构数据包在客户端被误当作握手必装。N = META-INF/neoforge.mods.toml，F = META-INF/mods.toml，J = fabric.mod.json，JarJar = META-INF/jarjar/metadata.json。冒号后的数字为相应条目的行号。

| 顶层文件 | Mod ID | 元数据头 | 部署判定 · 关键非 CLIENT required 依赖或内嵌 ID |
|---|---|---|---|
| [暮色森林] twilightforest-1.21.1-4.8.3345-universal.jar | twilightforest | N:7 | B · 内容/玩法或整包用途 |
| [机械动力] create-1.21.1-6.0.10.jar | create | N:8 | B · 内容/玩法或整包用途 · ponder · 内置 flywheel, ponder |
| [森罗厨房：思索] ponderforkc-1.0.0.jar | ponderforkc | N:6 | A · 侧别证据不足 |
| [森罗物语：下界] kaleidoscope_nether-1.1.2-neoforge+mc1.21.1.jar | kaleidoscope_nether | N:24 | B · 内容/玩法或整包用途 |
| [森罗物语：动态结构] kaleidoscope_contraption-1.0.2.jar | kaleidoscope_contraption | N:28 | B · 内容/玩法或整包用途 · create |
| [森罗物语：厨房] kaleidoscopecookery-1.4.1-neoforge+mc1.21.1.jar | kaleidoscope_cookery | N:12 | B · 内容/玩法或整包用途 |
| [森罗物语：国味] kaleidoscope_chinesefood-1.1.10-neoforge+1.21.1.jar | kaleidoscope_chinesefood | N:24 | B · 内容/玩法或整包用途 |
| [森罗物语：幽匿] kaleidoscope_sculk-1.2.jar | kaleidoscope_sculk | N:18 | B · 内容/玩法或整包用途 |
| [森罗物语：暮色] kaleidoscope_twilight-1.1.3-neoforge+mc1.21.1.jar | kaleidoscope_twilight | N:24 | B · 内容/玩法或整包用途 · kaleidoscope_cookery, twilightforest |
| [森罗物语：末地] kaleidoscope_end-1.0.14-neoforge+mc1.21.1.jar | kaleidoscope_end | N:24 | B · 内容/玩法或整包用途 |
| [森罗物语：次元酒窖] kaleidoscope_dim_wine-1.5.3-mc1.21.1-neoforge.jar | kaleidoscope_dim_wine | N:24 | B · 内容/玩法或整包用途 · kaleidoscope_tavern |
| [森罗物语：玩偶] kaleidoscopedoll-1.4.1-neoforge+mc1.21.1.jar | kaleidoscope_doll | N:9 | B · 内容/玩法或整包用途 |
| [森罗物语：酒馆] kaleidoscopetavern-1.2.0-neoforge+mc1.21.1.jar | kaleidoscope_tavern | N:12 | B · 内容/玩法或整包用途 |
| [森罗酒馆：世界名酒] kaleidoscope_world_liquor-1.1.8-neoforge+1.21.1.jar | kaleidoscope_world_liquor | N:24 | B · 内容/玩法或整包用途 · kaleidoscope_tavern |
| aether-1.21.1-1.5.10-neoforge.jar | aether | N:7 | B · 内容/玩法或整包用途 · 内置 cumulus_menus, nitrogen_internals, accessories |
| ambimod-neoforge-1.0.2.jar | ambimod | N:6 | C · 渲染、HUD 或描述侧 · architectury |
| appleskin-neoforge-mc1.21-3.0.9.jar | appleskin | N:7 | C · 依赖均 CLIENT |
| architectury-13.0.8-neoforge.jar | architectury | N:7 | B · 保留项依赖闭包 |
| atmospheric-1.21.1-7.0.1.jar | atmospheric | N:10 | B · 内容/玩法或整包用途 · blueprint |
| awcapi-neoforge-1.21.1-1.0.2.jar | awcapi | N:6 | A · 侧别证据不足 |
| bakery_villager_trader-1.2.0-neoforge-1.21.1.jar | bakery_villager_trader | N:6 | B · 内容/玩法或整包用途 |
| balm-neoforge-1.21.1-21.0.56.jar | balm | N:6 | A · 侧别证据不足 · 内置 kuma_api |
| beautify-neoforge-1.21.1-2.0.2.jar | beautify | N:23 / F:18 | B · 内容/玩法或整包用途 |
| BEB-NeoForge-1.21-6.0.0.jar | beb | N:7 | A · 侧别证据不足 |
| bellsandwhistles-0.4.7-1.21.1.jar | bellsandwhistles | N:18 | B · 内容/玩法或整包用途 · create |
| better_lib-neoforge-1.21.1-1.0.111.jar | better_lib | N:6 | A · 侧别证据不足 |
| bettercobstgen-neoforge-1.21.1-1.1.0.jar | bettercobstgen | N:6 | B · 内容/玩法或整包用途 |
| bettercombat-neoforge-2.3.2+1.21.1.jar | bettercombat | N:7 | B · 内容/玩法或整包用途 · playeranimator, cloth_config · 内置 tiny_config |
| BiomesOPlenty-neoforge-1.21.1-21.1.0.13.jar | biomesoplenty | N:15 | B · 内容/玩法或整包用途 |
| biomnotifier-neoforge-1.21.1-3.5.jar | biomnotifier | N:6 | C · 依赖均 CLIENT |
| blueprint-1.21.1-8.1.1.jar | blueprint | N:10 | B · 保留项依赖闭包 |
| BTP-NeoForge-1.21.1-2.0.0.jar | beautiful_potions | N:7 | A · 侧别证据不足 |
| Camerapture-1.10.12+mc1.21.1-neoforge.jar | camerapture | N:7 | B · 内容/玩法或整包用途 |
| carrasconlib-neoforge-1.21.1-0.1.jar | carrasconlib | N:7 | A · 侧别证据不足 · architectury |
| cfwinfo-1.9.1.jar | cfwinfo | N:24 | C · 渲染、HUD 或描述侧 |
| cloth-config-15.0.140-neoforge.jar | cloth_config | N:10 | B · 保留项依赖闭包 |
| CodeChickenLib-1.21.1-4.6.1.526.jar | codechickenlib | N:7 | B · 保留项依赖闭包 |
| ColdSweat-2.4.2.jar | cold_sweat | N:6 | B · 内容/玩法或整包用途 · 内置 sablecompanion |
| collective-1.21.1-8.22.jar | collective | N:8 / F:8 / J:20 | A · 侧别证据不足 |
| copycats-3.0.4+mc.1.21.1-neoforge.jar | copycats | N:6 | B · 内容/玩法或整包用途 · create |
| copyfoxies-2.0.0.jar | copyfoxies | N:6 | B · 内容/玩法或整包用途 · create, copycats |
| Corgilib-NeoForge-1.21.1-5.0.0.9.jar | corgilib | N:6 | B · 保留项依赖闭包 |
| cosmeticarmorreworked-1.21.1-v1-neoforge.jar | cosmeticarmorreworked | N:5 | B · 内容/玩法或整包用途 |
| create-aeronautics-bundled-1.21.1-1.3.0.jar | aeronautics_bundled | N:6 | B · 内容/玩法或整包用途 · 内置 aeronautics, offroad, simulated |
| create-dyn-light-2.3.1-sodium-sable.jar | createdynlight | N:7 | C · 渲染、HUD 或描述侧 · create |
| create-dyn-light-forge-1.21.1-2.0.1.jar | createdynlight | N:15 | C · 渲染、HUD 或描述侧 · create |
| create-otbwg-compat-1.0.jar | create_otbwg_compat | N:11 | B · 内容/玩法或整包用途 · biomeswevegone, create |
| create_aeronautics_transmission_linkage-0.2.5.jar | aeronautics_utility_objects | N:6 | B · 内容/玩法或整包用途 · create, sable, simulated |
| create_cold_sweat-1.1.2.jar | create_cold_sweat | N:6 | B · 内容/玩法或整包用途 · create, cold_sweat |
| create_connected-1.2.2-mc1.21.1.jar | create_connected | N:7 | B · 内容/玩法或整包用途 · create · 内置 sablecompanion |
| create_easy_structures-0.2a-neoforge-1.21.1.jar | create_easy_structures | N:6 / F:6 | B · 内容/玩法或整包用途 |
| create_egg_production-1.1.0.jar | createeggproduction | N:6 | B · 内容/玩法或整包用途 · create |
| create_item_drawers-mc1.21.1+1.2.2.jar | create_item_drawers | N:24 | B · 内容/玩法或整包用途 · create |
| create_jetpack-forge-5.1.2.jar | create_jetpack | N:7 | B · 内容/玩法或整包用途 · kotlinforforge, create · 内置 flightlib |
| create_recycle_everything-2.1.0.jar | create_recycle_everything | N:6 | B · 内容/玩法或整包用途 · create |
| create_rustic_structures-1.0.1-neoforge-1.21.1.jar | create_rustic_structures | N:6 | B · 内容/玩法或整包用途 |
| create_sabers-1.21.1+2.0.1.jar | create_sabers | N:7 | B · 内容/玩法或整包用途 · create |
| create_sophback_compat-1.0.jar | create_sophback_compat | N:11 | B · 内容/玩法或整包用途 · sophisticatedbackpacks, create |
| createaddition-1.5.10.jar | createaddition | N:18 | B · 内容/玩法或整包用途 · create |
| createbetterfps-1.21.1-1.1.5.jar | createbetterfps | N:18 | A · 侧别证据不足 |
| createdieselgenerators-1.21.1-1.3.15.jar | createdieselgenerators | N:7 | B · 内容/玩法或整包用途 · create · 内置 sablecompanion |
| CreateDragonsPlus-1.10.0b.jar | create_dragons_plus | N:7 | A · 侧别证据不足 · create · 内置 conditional_mixin |
| createenderstorage-1.1.1.jar | createenderstorage | N:8 | B · 内容/玩法或整包用途 · create, enderstorage |
| createfirefightingadd-0.2.1-beta.jar | createfirefightingadd | N:7 | B · 内容/玩法或整包用途 · create |
| createjeicompat-1.0.3.jar | createjeicompat | N:22 | C · 渲染、HUD 或描述侧 · create |
| createlowheated-neoforge-1.21.1-6.0.10-2_modded.jar | createlowheated | N:9 | B · 内容/玩法或整包用途 · create |
| createpropulsion-1.1.4.jar | createpropulsion | N:6 | B · 内容/玩法或整包用途 · create, sable, sablecompanion |
| createtransmission-1.1.2+neoforge-create6-1.21.1.jar | createtransmission | N:7 | B · 内容/玩法或整包用途 · create |
| creatorsword-0.2.8b.jar | creatorsword | N:23 | B · 内容/玩法或整包用途 · create |
| cupboard-1.21-3.5.jar | cupboard | N:18 | A · 侧别证据不足 |
| curios-neoforge-9.5.1+1.21.1.jar | curios | N:8 | A · 侧别证据不足 |
| deeperdarker-neoforge-1.21.1-1.4.1.jar | deeperdarker | N:7 | B · 内容/玩法或整包用途 |
| deployer-0.1.2.jar | deployer | N:6 | B · 保留项依赖闭包 · create, compat_manager · 内置 compat_manager |
| desert_oasis-1.0.2-neoforge-1.21.1.jar | desert_oasis | N:6 / F:6 | B · 内容/玩法或整包用途 |
| desert_villager_trader-1.0.1-neoforge-1.21.1.jar | desert_villager_trader | N:6 | B · 内容/玩法或整包用途 |
| Design-n-Decor-1.21.1-2.2b.jar | dndecor | N:6 | B · 内容/玩法或整包用途 · ponder, create |
| dimblend-0.1.2.jar | dimblend | N:24 | B · 内容/玩法或整包用途 · twilightforest, create, railways, deeperdarker, aether, eternal_starlight, voidscape, biomesoplenty · 内置 sablecompanion |
| dimblend_asyncsave-0.1.0.jar | dimblend_asyncsave | N:9 | A · 服务端功能，验单侧握手 |
| dimblend_blocks-0.1.0.jar | dimblend_blocks | N:24 | B · 内容/玩法或整包用途 |
| dimblend_carwash-0.1.0.jar | dimblend_carwash | N:9 | B · 内容/玩法或整包用途 · create, copycats, dimblend_blocks, sable |
| dimblend_craft-0.1.0.jar | dimblend_craft | N:24 | B · 内容/玩法或整包用途 |
| dimblend_dragonchase-0.1.0.jar | dimblend_dragonchase | N:9 | B · 内容/玩法或整包用途 · dimblend, sable, simurail, create, copycats, dimblend_blocks |
| dimblend_experience-1.0.0.jar | dimblend_experience | N:24 | B · 内容/玩法或整包用途 |
| dimblend_radio-0.1.0.jar | dimblend_radio | N:24 | B · 内容/玩法或整包用途 · 内置 sablecompanion |
| dimblend_spyglass-0.1.0.jar | dimblend_spyglass | N:6 | B · 内容/玩法或整包用途 · dimblend |
| disenchanting_table-merged-1.21.1-5.0.2.jar | disenchanting_table | N:7 / F:8 / J:16 | B · 内容/玩法或整包用途 · monolib |
| dtrchneo-1.0.6-neoforge-1.21.1.jar | dtrchneo | N:6 | A · 侧别证据不足 |
| dummmmmmy-1.21-2.0.12-neoforge.jar | dummmmmmy | N:14 | B · 内容/玩法或整包用途 · moonlight |
| dungeons-and-taverns-v4.4.4 [NeoForge].jar | mr_dungeons_andtaverns | N:0 | B · 内容/玩法或整包用途 |
| DungeonsArise-1.21.1-2.1.68-release.jar | dungeons_arise | N:7 | B · 内容/玩法或整包用途 |
| DungeonsAriseSevenSeas-1.21.x-1.0.4-neoforge.jar | dungeons_arise_seven_seas | N:7 | B · 内容/玩法或整包用途 |
| easy_mob_spawn_control-1.1.5.jar | easy_mob_spawn_control | N:24 | B · 内容/玩法或整包用途 |
| echo_compass_hud-neoforge-1.21.1-2.0.0.jar | echo_compass_hud | N:6 | C · 渲染、HUD 或描述侧 |
| ecologics-1.21.1-2.3.7.jar | ecologics | N:7 | B · 内容/玩法或整包用途 |
| end_villager_trader-1.0.1-neoforge-1.21.1.jar | end_villager_trader | N:6 / F:6 | B · 内容/玩法或整包用途 |
| EnderStorage-1.21.1-2.13.0.191.jar | enderstorage | N:7 | B · 内容/玩法或整包用途 · codechickenlib |
| entityculling-neoforge-1.10.5-mc1.21.1.jar | entityculling | N:7 / F:7 | C · 渲染、HUD 或描述侧，IGNORE_ALL_VERSION · 内置 trender, transition |
| entityculling-neoforge-1.12.1-mc1.21.1.jar | entityculling | N:7 / F:7 | C · 渲染、HUD 或描述侧，IGNORE_ALL_VERSION · 内置 trender, transition |
| eternalstarlight-0.9.0+1.21.1+neoforge.jar | eternal_starlight | N:12 | B · 内容/玩法或整包用途 |
| explorations-neoforge-1.21.1-1.6.2.jar | explorations | N:7 | B · 内容/玩法或整包用途 |
| extra_gauges-2.1.2.jar | extra_gauges | N:6 | B · 内容/玩法或整包用途 · create, deployer |
| ExtremeSoundMuffler-3.56_NeoForge-1.21.jar | extremesoundmuffler | N:7 | C · 渲染、HUD 或描述侧 |
| factory_blocks-neoforge-1.4.0+mc1.21.1.jar | factory_blocks | N:7 | B · 内容/玩法或整包用途 · architectury |
| fieldnotes-0.2.2-neoforge-1.21.1.jar | fieldnotes | N:8 | A · 侧别证据不足 · patchouli |
| fluid-2.0.1.jar | fluid | N:5 | B · 内容/玩法或整包用途 · create |
| forgified-fabric-api-0.116.15+2.3.5+1.21.1.jar | fabric_api, forgified_fabric_api | N:7,31 | A · 侧别证据不足 · 内置 fabric_command_api_v2, fabric_convention_tags_v2, fabric_block_view_api_v2, fabric_content_registries_v0, fabric_transfer_api_v1, fabric_biome_api_v1, fabric_particles_v1, fabric_lifecycle_events_v1 …44 |
| formations-1.0.4-neoforge-mc1.21.jar | formations | N:12 | B · 保留项依赖闭包 |
| formationsnether-1.0.5a-mc1.21+.jar | formationsnether | N:12 / F:12 / J:16 | B · 内容/玩法或整包用途 · formations |
| formationsoverworld-1.0.5a-mc1.21+.jar | formationsoverworld | N:12 / F:12 / J:16 | B · 内容/玩法或整包用途 · formations |
| fragmentum-5.0.0+1.21.1-neoforge.jar | fragmentum | N:24 | A · 侧别证据不足 · 内置 yet_another_config_lib_v3 |
| geckolib-neoforge-1.21.1-4.8.4.jar | geckolib | N:7 | B · 保留项依赖闭包 |
| Geophilic v3.5.mod.jar | geophilic | N:8 / F:8 / J:16 | B · 内容/玩法或整包用途 |
| GlitchCore-neoforge-1.21.1-2.1.0.0.jar | glitchcore | N:15 | A · 侧别证据不足 |
| guard_villager_trader-1.0.1-neoforge-1.21.1.jar | guard_villager_trader | N:6 / F:6 | B · 内容/玩法或整包用途 |
| gundb-2.2.2-1.21.1.jar | gundb | N:18 | B · 内容/玩法或整包用途 |
| hardcore_nvg-1.1.2-neoforge-1.21.1.jar | hardcore_nvg | N:6 / F:6 | B · 内容/玩法或整包用途 |
| healthbarbeam-1.21.1.jar | healthbarbeam | N:24 | C · 渲染、HUD 或描述侧 |
| Highlighter-1.21-neoforge-1.1.11.jar | highlighter | N:6 | C · 渲染、HUD 或描述侧 · iceberg |
| hunter_villager_trader-1.0.1-neoforge-1.21.1.jar | hunter_villager_trader | N:6 / F:6 | B · 内容/玩法或整包用途 |
| Iceberg-1.21.1-neoforge-1.3.2.jar | iceberg | N:6 | A · 侧别证据不足 |
| illager_chef-1.0.1-neoforge-1.21.1.jar | illager_chef | N:6 / F:6 | B · 内容/玩法或整包用途 |
| ironchest-1.21-neoforge-16.0.7.jar | ironchest | N:7 | B · 内容及注册表，Minecraft 版本别名与实机验证见 T2-2 |
| Jade-1.21.1-NeoForge-15.10.5.jar | jade | N:6 | A · 侧别证据不足 |
| jei-1.21.1-neoforge-19.27.0.340.jar | jei | N:28 | A · 侧别证据不足 |
| journal-neoforge-1.4.3.jar | journal | N:7 | A · 侧别证据不足 · architectury |
| jungle_villager_trader-1.0.1-neoforge-1.21.1.jar | jungle_villager_trader | N:6 | B · 内容/玩法或整包用途 |
| JustEnoughResources-NeoForge-1.21.1-1.6.0.17.jar | jeresources | N:12 | A · 侧别证据不足 · jei |
| kaleidoscope_grilling-1.1.1-neoforge1.21.1.jar | kaleidoscope_grilling | N:6 | B · 内容/玩法或整包用途 · kaleidoscope_cookery |
| kaleidoscope_ImmersiveEating-neoforge1.21.1-1.3.1.jar | food | N:18 | A · 侧别证据不足 · geckolib |
| kotlinforforge-5.11.0-all.jar | kotlinforforge（内置） | JarJar:108 | A · 容器/加载库，内嵌检查 · 内置 kotlinforforge |
| lazyengines-2.0.1-neoforge-1.21.1.jar | lazyengines | N:6 | B · 内容/玩法或整包用途 · create |
| leaf_villager-1.0.0-neoforge-1.21.1.jar | leaf_villager | N:6 / F:6 | B · 内容/玩法或整包用途 |
| linearbearing-1.2.6.jar | linearbearing | N:24 | B · 内容/玩法或整包用途 · create, sable, simulated |
| loot_journal-neoforge-1.21.1-6.2.2.jar | loot_journal | N:7 | C · 渲染、HUD 或描述侧，IGNORE_SERVER_VERSION · fragmentum |
| mcd_d_nether-neoforge-1.21.1-1.3.3.jar | mcd_d_nether | N:6 | B · 内容/玩法或整包用途 |
| mobstrength-2.0.0.jar | mobstrength | N:23 | B · 内容/玩法或整包用途 |
| monolib-neoforge-1.21.1-4.0.2.jar | monolib | N:7 | B · 保留项依赖闭包 · monolib |
| moonlight-neoforge-1.21.1-3.0.7.jar | moonlight | N:14 | B · 保留项依赖闭包 |
| MoreMobGriefingOptions-1.21.1-3.0.1.jar | moremobgriefingoptions | N:18 | A · 侧别证据不足 |
| mushroom_villager_trader-2.0.0-neoforge-1.21.1.jar | mushroom_villager_trader | N:6 | B · 内容/玩法或整包用途 |
| nethervillagertrader-2.0.0-neoforge-1.21.1.jar | nethervillagertrader | N:6 | B · 内容/玩法或整包用途 |
| notely-neoforge-1.21.1-1.0.1.jar | notely | N:6 | C · 渲染、HUD 或描述侧 |
| nowheel-1.0.6+1.21.1neoforge.jar | nowheel | N:7 | C · 依赖均 CLIENT |
| nowheel-2.1.1+1.21.1neoforge.jar | nowheel | N:7 | C · 依赖均 CLIENT |
| obscure_tooltips-neoforge-1.21.1-4.2.5 (1).jar | obscure_tooltips | N:7 | C · 渲染、HUD 或描述侧 · fragmentum |
| obscure_tooltips-neoforge-1.21.1-4.2.5.jar | obscure_tooltips | N:7 | C · 渲染、HUD 或描述侧 · fragmentum |
| OELib-neoforge-1.21.1-0.2.3.jar | oelib | N:7 | A · 侧别证据不足 |
| Oh-The-Biomes-Weve-Gone-NeoForge-2.5.5.jar | biomeswevegone | N:7 | B · 内容/玩法或整包用途 · terrablender, corgilib, ohthetreesyoullgrow, geckolib |
| Oh-The-Trees-Youll-Grow-neoforge-1.21.1-5.3.1.jar | ohthetreesyoullgrow | N:7 | B · 保留项依赖闭包 |
| oneenoughitem-neoforge-1.21.1-1.0.8.jar | oneenoughitem | N:7 | A · 侧别证据不足 · oelib |
| owo-lib-neoforge-0.12.15.5-beta.1+1.21.jar | owo | N:7 | A · 侧别证据不足 · 内置 fabric_api_base |
| particular-1.21.1-NeoForge-1.5.7.jar | particular | N:7 | C · 渲染、HUD 或描述侧 |
| Patchouli-1.21.1-93-NEOFORGE.jar | patchouli | N:8 | A · 侧别证据不足 |
| plains_villager_trader-1.0.0-neoforge-1.21.1.jar | plains_villager_trader | N:6 / F:6 | B · 内容/玩法或整包用途 |
| player-animation-lib-forge-2.0.4+1.21.1.jar | playeranimator | N:7 | B · 保留项依赖闭包 |
| PuzzlesLib-v21.1.51-1.21.1-NeoForge.jar | puzzleslib | N:7 | A · 侧别证据不足 |
| railways-0.2.0-beta.2+neoforge-mc1.21.1.jar | railways | N:7 | B · 内容/玩法或整包用途 · create |
| RecipesLibrary-1.21.1-4.0.1.jar | recipes_lib | N:21 | A · 侧别证据不足 |
| resourcefulconfig-neoforge-1.21-3.0.11.jar | resourcefulconfig | N:8 | A · 侧别证据不足 |
| ruined_lighthouse-1.0.1-neoforge-1.21.1.jar | ruined_lighthouse | N:6 | B · 内容/玩法或整包用途 |
| sable-neoforge-1.21.1-2.0.5.jar | sable | N:7 | B · 内容/玩法或整包用途 · 内置 sablecompanion, sable_rapier, veil |
| sable_createaddition_compat-0.1.13.jar | sable_createaddition_compat | N:6 | B · 内容/玩法或整包用途 · createaddition, sable, sablecompanion |
| sable_xaero_bridge-0.1.11.jar | sable_xaero_bridge | N:6 | C · 依赖均 CLIENT，IGNORE_SERVER_VERSION |
| sablejade-1.3.0.jar | sablejade | N:6 | A · 侧别证据不足 · sable |
| saloon-1.0.1-neoforge-1.21.1.jar | saloon | N:6 / F:6 | B · 内容/玩法或整包用途 |
| selfexpression-2.22a-neoforge-1.21.1.jar | selfexpression | N:6 / J:16 | B · 内容/玩法或整包用途 |
| sentrymechanicalarm-neoforge-1.21.1-1.3.6.jar | sentrymechanicalarm | N:6 | B · 内容/玩法或整包用途 · create · 内置 sablecompanion |
| SereneSeasons-neoforge-1.21.1-10.1.0.3.jar | sereneseasons | N:15 | B · 内容/玩法或整包用途 |
| simurail-1.21.1-0.0.0-a+ecd2dd3.jar | simurail | N:7 | B · 内容/玩法或整包用途 · sable, simulated |
| sodium-neoforge-0.8.13+mc1.21.1.jar | sodium | N:6 | C · 依赖均 CLIENT · 内置 sodium, fabric_api_base, fabric_block_view_api_v2, fabric_renderer_api_v1, fabric_rendering_data_attachment_v1 |
| sodiumdynamiclights-neoforge-1.0.10-1.21.1.jar | sodiumdynamiclights | N:9 / F:9 | C · 渲染、HUD 或描述侧 |
| solcarrot-1.21.1-1.16.6.jar | solcarrot | N:13 | B · 内容/玩法或整包用途 |
| sophisticatedbackpacks-1.21.1-3.25.44.1736.jar | sophisticatedbackpacks | N:8 | B · 内容/玩法或整包用途 · sophisticatedcore |
| sophisticatedbackpackscreateintegration-1.21.1-0.1.5.29.jar | sophisticatedbackpackscreateintegration | N:8 | B · 内容/玩法或整包用途 · sophisticatedbackpacks, create |
| sophisticatedcore-1.21.1-1.4.38.1847.jar | sophisticatedcore | N:8 | B · 保留项依赖闭包 |
| spark-1.10.124-neoforge.jar | spark | N:7 | B · 内容/玩法或整包用途 |
| structurecredits-1.21.1-3.0.jar | structurecredits | N:7 | A · 侧别证据不足 · architectury, carrasconlib |
| tacz-kill-feed-1.21.1-neoforge-1.0.0.jar | tacz_kill_feed | N:5 | C · 依赖均 CLIENT |
| tacz-neoforge-1.21.1-1.1.8-hotfix-r1.jar | tacz | N:8 | B · 内容/玩法或整包用途 · 内置 simplebedrockmodel |
| tacz_aero_compat-1.8.0.jar | tacz_aero_compat | N:7 | B · 内容/玩法或整包用途 |
| taczaddon-1.1.8-fix2-1.21.1-neoforge.jar | taczaddon | N:6 | B · 内容/玩法或整包用途 · tacz |
| TerraBlender-neoforge-1.21.1-4.1.0.8.jar | terrablender | N:15 | B · 保留项依赖闭包 |
| Terralith_1.21.x_v2.5.8.jar | terralith | N:7 / F:7 / J:21 | B · 内容/玩法或整包用途 |
| tf_dnv-2.0.3.jar | tf_dnv | N:6 | B · 内容/玩法或整包用途 · twilightforest |
| ToolBelt-1.21.1-2.2.9.jar | toolbelt | N:7 | B · 内容/玩法或整包用途 |
| TreeChop-1.21.1-neoforge-0.19.3.jar | treechop | N:7 | B · 内容/玩法或整包用途 |
| visual_keybinder-1.21.1-0.1.13-neoforge.jar | visual_keybinder | N:18 | C · 依赖均 CLIENT，IGNORE_ALL_VERSION |
| Voidscape-1.21.1-1.9.588.jar | voidscape | N:6 | B · 内容/玩法或整包用途 |
| wetland_whimsy-2.0.4-1.21.1.jar | wetland_whimsy | N:7 | B · 内容/玩法或整包用途 · 内置 biolith, trimmed |
| yet_another_config_lib_v3-3.8.2+1.21.1-neoforge.jar | yet_another_config_lib_v3 | N:10 | A · 侧别证据不足 |
| YetAnotherThirst-neoforge-1.21-1.5.2.jar | yet_another_thirst | N:6 | B · 内容/玩法或整包用途 |
| YungsApi-1.21.1-NeoForge-5.1.8.jar | yungsapi | N:7 | B · 保留项依赖闭包 |
| YungsBetterCaves-1.21.1-NeoForge-3.1.5.jar | bettercaves | N:7 | B · 内容/玩法或整包用途 · yungsapi |
| YungsBetterDesertTemples-1.21.1-NeoForge-4.1.5.jar | betterdeserttemples | N:7 | B · 内容/玩法或整包用途 · yungsapi |
| YungsBetterDungeons-1.21.1-NeoForge-5.1.4.jar | betterdungeons | N:7 | B · 内容/玩法或整包用途 · yungsapi |
| YungsBetterEndIsland-1.21.1-NeoForge-3.1.2.jar | betterendisland | N:7 | B · 内容/玩法或整包用途 · yungsapi |
| YungsBetterJungleTemples-1.21.1-NeoForge-3.1.2.jar | betterjungletemples | N:7 | B · 内容/玩法或整包用途 · yungsapi |
| YungsBetterMineshafts-1.21.1-NeoForge-5.1.1.jar | bettermineshafts | N:7 | B · 内容/玩法或整包用途 · yungsapi |
| YungsBetterNetherFortresses-1.21.1-NeoForge-3.1.5.jar | betterfortresses | N:7 | B · 内容/玩法或整包用途 · yungsapi |
| YungsBetterOceanMonuments-1.21.1-NeoForge-4.1.2.jar | betteroceanmonuments | N:7 | B · 内容/玩法或整包用途 · yungsapi |
| YungsBetterWitchHuts-1.21.1-NeoForge-4.1.1.jar | betterwitchhuts | N:7 | B · 内容/玩法或整包用途 · yungsapi |
| YungsCaveBiomes-1.21.1-NeoForge-3.1.1.jar | yungscavebiomes | N:7 | B · 内容/玩法或整包用途 · yungsapi, terrablender, geckolib |
| YungsExtras-1.21.1-NeoForge-5.1.1.jar | yungsextras | N:7 | B · 内容/玩法或整包用途 · yungsapi |

## 附录 C · 可变静态字段候选索引

扫描九模块 src/main/java 的字段声明，排除 gametest。记录 629 个候选声明，包含非 final static 及常见可变容器、数组、ThreadLocal、原子引用。注册表/反射缓存、固定查表数组、纯诊断和实际玩家/世界状态可同出现在索引中。生命周期判断见正文与 A4。额外复核了 BandInfo/Lane/TimeLock、Purge 和 Mirage 的实例级全局注册对象，这些成员不全表现为 static 字段。

#### dimblend

路径相对于 `dimblend/src/main/java/`。

```text
dimblend/api/BandNextLaneReveal.java | 21 provider
dimblend/api/BandTrainMarker.java | 20 override
dimblend/api/DepotCarQuery.java | 29 query
dimblend/api/DragonChaseClientState.java | 14 chaseActive
dimblend/api/MinimumSpeedState.java | 56 STATE
dimblend/api/NonCrewCarriages.java | 34 provider, 35 unticketGuard
dimblend/api/RegionOverrides.java | 74 impl
dimblend/api/TrainBrakeService.java | 55 service
dimblend/api/WarpGateColumns.java | 36 impl
dimblend/band/BandTrainSync.java | 51 SENT
dimblend/band/KnownBandSize.java | 14 bandSize
dimblend/bandrift/ForceLoadedSableSync.java | 43 payloadRegistered, 44 warnedUnregistered, 45 lastSendTick, 46 lastSent, 47 lastTick
dimblend/client/BandProgressHud.java | 60 HEAD_GLYPH, 68 TAIL_GLYPH
dimblend/client/bandrift/BandFarSkyRenderer.java | 23 quad, 24 cached, 25 invViewProj, 27 riftMode, 28 riftPlane, 29 riftCenter, 30 riftRadii, 31 riftStyle, 32 riftCam
dimblend/client/bandrift/BandFogProfile.java | 34 SAVED_COLOR, 35 savedStart, 36 savedEnd, 37 savedShape, 38 saved
dimblend/client/bandrift/BandLightTexture.java | 35 texture, 36 location, 37 lane, 38 gamma, 39 updates
dimblend/client/bandrift/BandRiftCommands.java | 30 MODES, 31 OPEN_VALUES
dimblend/client/bandrift/BandRiftMode.java | 30 current
dimblend/client/bandrift/BandRiftRenderer.java | 81 seam, 86 playerOpen, 87 sableOpen, 89 open, 90 solid, 91 glitch, 92 fade, 93 membraneChunkReady, 94 s2Active, 95 seamDistance, 97 cloakX, 100 sableBox, 101 lastSableCentreX, 102 lastSableId, 104 membraneMesh, 105 glitchQuad, 106 screenTexture, 107 screenFramebuffer, 108 screenWidth, 109 screenHeight, 111 cachedRift, 112 cachedGlitch, 113 riftExtent, 114 riftOpen, 115 riftFx, 116 riftTint, 117 glitchIntensity, 118 glitchFlash, 120 FRAME_MICROS, 121 TINT, 122 SABLE_BOX_X, 126 lastFrameNanos, 127 frameDt, 128 lastCameraX, 129 velocityX, 130 manualOpen, 131 manualPulse, 132 lastBurst, 133 lastFlash, 134 lastIntensity, 135 lastStageNanos, 136 frameCursor, 137 sableRiding, 138 sableBoxMinX, 139 sableBoxMaxX, 140 loggedMissingUniforms, 1009 checked, 1010 present
dimblend/client/bandrift/BandRiftShaders.java | 36 rift, 37 glitch, 38 mirageTerrain, 39 farSky, 40 failure
dimblend/client/bandrift/ClientForceLoadedSables.java | 76 ids
dimblend/client/bandrift/SodiumRiftBridge.java | 36 CURRENT_SHADER, 38 vertexInjected, 39 fragmentInjected, 40 vertexHash, 41 fragmentHash, 42 vertexAnchor, 43 fragmentAnchor, 44 programsInjected, 45 failure, 47 presence, 48 perspectiveChecked, 49 perspectiveMethod, 50 mainLightmap
dimblend/client/bandrift/VolumetricRiftMath.java | 340 MISS_EDGE
dimblend/client/bandrift/VolumetricRiftState.java | 40 PLANE, 41 CENTER, 42 RADII, 43 STYLE, 44 CAM, 46 active, 47 mode, 48 lightOverride, 49 slabX, 50 nearLane, 51 farLane, 52 distance, 53 open, 54 glitch, 55 farLaneDistance, 57 params, 59 farDraws, 60 farDrawsThisFrame, 61 farFrameStart, 62 lastFrameMicros
dimblend/client/ClientBandLane.java | 10 lane, 11 nextLane
dimblend/client/ClientBandTrain.java | 20 level, 21 lastHeadX, 22 lastTailX, 23 lastAlert
dimblend/client/ClientSkyTimeTrace.java | 18 frameLevel, 19 daylightAdvance, 20 previousAdvance, 21 previousDayTime, 22 previousFrameNanos, 23 nextHeartbeat, 24 observedState
dimblend/client/ClientTimeLock.java | 25 target, 26 twilightWander
dimblend/client/MeshPressureSampler.java | 15 previousFrame, 16 frameNanos, 17 slowUntil, 18 nextTargetSample, 19 targetFps
dimblend/client/mirage/ClientMirageManager.java | 85 SEAMS, 86 SIDES, 87 BAKE, 89 tick, 91 lastPayloadTick, 92 requestsSent, 93 payloads, 94 bakedSections, 95 discarded, 541 BOUNDS, 543 cached, 544 mode, 545 alphaCutoff, 546 plane, 547 center, 548 radii, 549 style, 550 cam, 551 bounds
dimblend/client/RotatingDimensionEffects.java | 79 loggedMissingVoidscapeEffects, 81 lastOverlay
dimblend/client/TwilightBandFog.java | 44 active, 45 skyChunkLoaded, 46 skyFar, 47 skyNear, 48 terrainChunkLoaded, 49 terrainFar, 50 terrainNear
dimblend/client/VoidscapeMachineTooltips.java | 15 TOOLTIP_KEYS
dimblend/client/WarpGateRenderSetup.java | 32 registered
dimblend/compat/CreateTrackGraphCompat.java | 33 pendingStitch
dimblend/compat/starlight/StarlightWeatherController.java | 64 SYNCED
dimblend/compat/VoidscapeBand.java | 37 POSITION
dimblend/compat/VoidscapeCollectorCopy.java | 27 cachedHandles, 28 handlesResolved
dimblend/compat/VoidscapeSkyLight.java | 35 PROBE
dimblend/compat/VoidscapeUndeadInfusion.java | 31 REMOTE_PROCESSED, 32 cachedHandles, 33 handlesResolved
dimblend/diagnostics/ShutdownUnloadGuard.java | 33 SAVING_SINCE, 34 ABORTING, 35 LOGGED
dimblend/diagnostics/SkyTimeTraceSettings.java | 17 state
dimblend/diagnostics/SlowTickRecorder.java | 41 session, 42 current, 43 tickNumber, 45 serverThread, 46 tickStartNanos, 47 tickSerial, 48 sampler
dimblend/fluid/NetherLavaFlow.java | 27 COLUMN
dimblend/mirage/BandSeamInfoClientReceiver.java | 12 sink
dimblend/mirage/MirageClientReceiver.java | 16 sink
dimblend/time/ServerBandTime.java | 27 STACK, 31 laneTargets
dimblend/worldgen/BandLaneAssigner.java | 38 POOL_MID, 41 POOL_FAR
dimblend/worldgen/BandSeam.java | 42 framelessSeam
dimblend/worldgen/CorridorLavaOriginals.java | 22 CODEC, 25 ORIGINALS, 28 OUTPUTS
dimblend/worldgen/CorridorLavaSources.java | 32 OUTLETS
dimblend/worldgen/MeshPressure.java | 12 sample
dimblend/worldgen/OakTrackCorridor.java | 38 DIRECTIONS
dimblend/worldgen/PostProcessFluidFilter.java | 47 finiteWaterLoaded
dimblend/worldgen/RegionBoundaryWallProtector.java | 52 cachedWall
dimblend/worldgen/RegionOverrideStore.java | 76 active
dimblend/worldgen/StructureNoiseSetup.java | 14 DEPTH, 15 MAPPING
dimblend/worldgen/WarpGateSableCrossing.java | 68 INSIDE, 71 TRACK
dimblend/worldgen/YShiftScope.java | 14 STACK
```

#### dimblend-asyncsave

路径相对于 `dimblend-asyncsave/src/main/java/`。

```text
dimblend/asyncsave/AsyncSaveQueue.java | 29 PENDING
dimblend/asyncsave/SaveMode.java | 14 SYNC_DEPTH
dimblend/asyncsave/WorldGenSettingsTagCache.java | 28 cachedOptions, 29 cachedDimensions, 30 cachedTag
```

#### dimblend-blocks

路径相对于 `dimblend-blocks/src/main/java/`。

```text
dimblend/blocks/client/CopycatLoadRenderRefresh.java | 19 PENDING
dimblend/blocks/client/CreativeCopycatClient.java | 50 ALL_LAYERS
dimblend/blocks/client/CreativeCopycatGhostRenderer.java | 35 GHOST_TINT
dimblend/blocks/compat/deployer/client/DumpGaugePartialModels.java | 25 PANEL, 26 PANEL_WITH_BULB, 27 PANEL_RESTOCKER, 28 PANEL_RESTOCKER_WITH_BULB
dimblend/blocks/compat/deployer/DumpPanelBehaviour.java | 74 formatter
dimblend/blocks/compat/enderstorage/BlockTrainEnderChest.java | 42 BUTTONS, 43 LATCH, 44 SHAPES, 45 BUTTON_T
dimblend/blocks/compat/firefighting/LavaSprayQuenchQueue.java | 30 QUEUES
dimblend/blocks/compat/firefighting/NozzleLavaQuench.java | 47 registered
dimblend/blocks/compat/rail/client/ClientTrainTubeLinks.java | 21 dimension, 22 links, 23 selection
dimblend/blocks/compat/rail/client/ClientTrainTubePools.java | 36 dimension, 37 pools
dimblend/blocks/compat/rail/TrainPressuredTubeBlock.java | 71 DIRECTIONS, 79 bracketDropSuppression
dimblend/blocks/compat/rail/TrainPressuredTubeItem.java | 22 TOOLTIP_KEYS
dimblend/blocks/compat/rail/TrainTubeLinkInteraction.java | 53 SELECTIONS
dimblend/blocks/compat/rail/TrainTubeNetworkManager.java | 57 PENDING, 65 POOL_DIRTY, 67 CACHE, 68 cacheGameTime, 69 cacheLevel
dimblend/blocks/fragile/WaterBucketLavaQuenchMath.java | 52 HORIZONTAL_DIRS
```

#### dimblend-carwash

路径相对于 `dimblend-carwash/src/main/java/`。

```text
dimblend/carwash/chassis/ChassisGrimeBehaviour.java | 37 clientWashDrip
dimblend/carwash/client/ChassisGrimeModel.java | 34 OVERLAY_LAYER
dimblend/carwash/client/ChassisGrimeQuads.java | 20 SIDES
dimblend/carwash/client/ChassisGrimeSprites.java | 37 resolved
dimblend/carwash/client/CreativeSlabDripClient.java | 49 HORIZONTALS, 53 ACTIVE_SLABS, 56 trackedLevel
dimblend/carwash/server/ChassisSprayWashQueue.java | 21 PENDING
```

#### dimblend-craft

路径相对于 `dimblend-craft/src/main/java/`。

```text
dimblend/craft/client/LanguageOverrides.java | 31 CACHE
dimblend/craft/recipe/RecipeEditRules.java | 152 CASING_EXEMPT_RECIPE_IDS
dimblend/craft/recipe/RecipeIngredientReloadFilter.java | 16 PENDING
dimblend/craft/recipe/TaczGunRecipeEditor.java | 67 handles, 68 handlesUnresolved, 71 ingredients, 72 ingredientsUnresolved, 75 mechanismIngredient, 76 mechanismResolved, 78 missingIngredientWarned, 79 reflectionFailureWarned
```

#### dimblend-dragonchase

路径相对于 `dimblend-dragonchase/src/main/java/`。

```text
dimblend/dragonchase/carriage/CrystalMountsSync.java | 39 cachedLevel, 40 cached
dimblend/dragonchase/chase/ChaseDirector.java | 69 lastErrorLogTick
dimblend/dragonchase/chase/ChaseMath.java | 78 HEALTH_THRESHOLDS, 321 ROMAN_VALUES, 322 ROMAN_SYMBOLS
dimblend/dragonchase/chase/ChaseSpawnRule.java | 31 pauseActive, 32 nestX, 33 nestZ
dimblend/dragonchase/client/ClientCrystalBeams.java | 12 NONE, 13 BY_DRAGON
dimblend/dragonchase/client/ClientCrystalMounts.java | 38 entries
dimblend/dragonchase/client/music/ClientChaseMusicController.java | 54 phase, 55 trackIndex, 56 active, 57 blockingMusic
dimblend/dragonchase/Config.java | 11 VALUES
dimblend/dragonchase/entity/ChaseDragons.java | 14 listener
dimblend/dragonchase/structure/CarPlans.java | 103 NEST_DECK, 118 NEST_ORE, 133 NEST_PILLAR, 148 NEST_CHEST, 165 BRAKE_DECK, 182 CRYSTAL_DECK
dimblend/dragonchase/structure/NestReward.java | 37 REPORTED_MISSING
```

#### dimblend-experience

路径相对于 `dimblend-experience/src/main/java/`。

```text
dimblend/experience/chassis/ChassisRailLockRules.java | 121 LOCKED_AXES, 133 MICRO_ROLL_LOCKED_AXES
dimblend/experience/chassis/ChassisSelection.java | 29 SESSIONS
dimblend/experience/chassis/StationDepotAssembly.java | 47 cursor
dimblend/experience/client/headlight/FrontlightIndex.java | 22 LAMPS, 23 level, 24 bootstrapNeeded
dimblend/experience/client/headlight/HeadlightDiagnostics.java | 24 next, 25 missingWarned, 32 beams, 35 writeWarned, 36 file
dimblend/experience/client/headlight/HeadlightLavaHighlight.java | 79 edges, 80 surfaces, 81 ticks, 82 idleTicks, 83 signature, 84 valid, 85 nextLog
dimblend/experience/client/headlight/HeadlightOcclusion.java | 40 world, 41 vehicles, 42 map, 43 traced, 44 tanHalf
dimblend/experience/client/headlight/HeadlightRenderer.java | 43 buffers, 44 debug, 46 fogBeams
dimblend/experience/client/TrainHornClient.java | 40 WINDOWS, 41 SOUNDS
dimblend/experience/client/TrainLoopLeader.java | 51 MEMBERS
dimblend/experience/compat/camerapture/PhotoOriginData.java | 38 PENDING
dimblend/experience/compat/cdg/CdgOverloadProbe.java | 54 EPISODE_SEQ, 55 STATES
dimblend/experience/compat/coldsweat/ThermolithModeRules.java | 125 ACTIVE_POLICY
dimblend/experience/compat/connected/LinkedTransmitterDebugSettings.java | 16 enabled
dimblend/experience/compat/connected/LinkedTransmitterDiagnostics.java | 33 STATES, 34 LAST_LOG
dimblend/experience/compat/copycat/CopycatObsidianHardness.java | 27 CACHE
dimblend/experience/compat/create/NvgGogglesCompat.java | 41 inventoryCapability, 42 getCuriosMethod, 43 getStacksMethod, 44 resolved, 46 registered
dimblend/experience/compat/create/SlidingDoorPairing.java | 47 CLOSED_PAIRED_SHAPES, 48 OPEN_SLIDING_PAIRED_SHAPES, 49 OPEN_FOLDING_PAIRED_SHAPES
dimblend/experience/compat/create/SteamEngineExhaustAccess.java | 38 REMAINING
dimblend/experience/compat/create/SteamEngineExhaustHeatZones.java | 42 ZONES, 44 refreshCounter
dimblend/experience/compat/createeggproduction/EggCollectorLayerSplitModel.java | 34 LAYERS
dimblend/experience/compat/curios/CuriosCosmeticButtonHider.java | 33 removeWidget, 35 removeWidgetResolved
dimblend/experience/compat/dirtywater/DirtyWaterFeedback.java | 25 LAST_SENT
dimblend/experience/compat/dolls/DollKeeperSeats.java | 22 SEATS
dimblend/experience/compat/fluid/CookeryCopperTapSupport.java | 38 initialized, 39 available, 41 stockpotClass, 42 stockpotHasLid, 43 stockpotGetStatus, 44 stockpotSetStatus, 45 stockpotRefresh, 46 stockpotSoupBaseId, 47 waterSoupBaseId, 49 teapotClass, 50 teapotGetStatus, 51 teapotGetTeaFluidId, 52 teapotRefresh, 53 teapotTeaFluidId, 54 emptyTeaFluidId
dimblend/experience/compat/gunsmith/GunsmithAccess.java | 39 resolved, 40 clientResolved, 42 gunInterface, 43 attachmentInterface, 44 attachmentItemClass, 45 attachmentTypes, 46 extendedMagType, 48 getIGunOrNull, 49 getGunId, 50 getAttachment, 51 unloadAttachment, 52 dropAllAmmo, 53 postChangeEvent, 54 fromLivingEntity, 55 getSynReloadState, 56 getStateType, 57 stateTypeIsReloading, 59 getCommonGunIndex, 60 commonIndexGetType, 62 scriptApiGetShooter, 63 scriptApiGetItemStack, 65 getClientGunIndex, 66 clientIndexGetType, 67 getGunDisplay, 68 displayGetSounds, 70 jammedComponent
dimblend/experience/compat/gunsmith/GunsmithAnimations.java | 24 getAnimation, 25 getTransitionTo, 26 nameField, 27 resolved
dimblend/experience/compat/kaleidoscopegrilling/BigVatCutoutModel.java | 35 CUTOUT
dimblend/experience/compat/lootjournal/LootJournalLayoutRepair.java | 30 resolved, 31 unsupported, 32 layoutField, 33 defaultLayout, 34 parseMethod, 35 elementOrderConfig, 36 elementOrderGet
dimblend/experience/compat/lootjournal/LootJournalLayoutSanitizer.java | 51 LAST_WARNED_RAW
dimblend/experience/compat/sable/ChassisRailLock.java | 66 LOCKED_AXES, 68 MICRO_ROLL_LOCKED_AXES, 75 LEVELS, 76 PENDING
dimblend/experience/compat/sable/ChassisWorldAnchorProbe.java | 88 PENDING_REMOVAL, 89 active, 90 last, 91 lastFailure
dimblend/experience/compat/sable/CrushingWheelParticleScope.java | 17 DEPTH
dimblend/experience/compat/sable/LavaFlowGuard.java | 40 REFS, 43 HELD
dimblend/experience/compat/sable/SableAnimationDiagnostics.java | 46 lastSectionLogAt, 47 lastParticleLogAt, 48 sectionsLogged, 49 statesLogged
dimblend/experience/compat/sable/SableLavaMelt.java | 158 BY_DIMENSION, 159 SCAN_CURSOR, 162 RESUME_PENDING
dimblend/experience/compat/sable/SableVoidFit.java | 71 RETRY, 74 PENDING_CHUNKS
dimblend/experience/compat/sable/SodiumSpriteAnimationBridge.java | 41 MARK_FAILURES, 42 QUERY_FAILURES, 43 NEXT_FAILURE_LOG
dimblend/experience/compat/sable/SubLevelAnimatedSprites.java | 79 NO_SPRITES, 81 DIRECTIONS, 106 FLOW_PROBE, 107 MISSING_PROBE, 109 RELOAD_GENERATION
dimblend/experience/compat/sable/VoidFitApplier.java | 88 NO_LAVA_REST
dimblend/experience/compat/sable/VoidFitTracker.java | 62 BY_DIMENSION
dimblend/experience/compat/simulated/PortableEngineExclusivity.java | 114 DIRTY_LEVELS, 120 LOADED_ENGINES
dimblend/experience/compat/simulated/VelocitySensorRelativeSpeed.java | 48 adjustedVelocityGetter
dimblend/experience/compat/simurail/ClientDeadmanLatch.java | 18 LATCHED_CARRIAGES
dimblend/experience/compat/simurail/ClientMinimumSpeedState.java | 21 ACTIVE
dimblend/experience/compat/simurail/MinimumSpeedSync.java | 27 LAST_SENT
dimblend/experience/compat/simurail/SimurailBlockGuard.java | 51 THIRD_PARTY_BOGEY_WRENCH_EVENT
dimblend/experience/compat/simurail/SimurailBlocksHolder.java | 17 BLOCKS
dimblend/experience/compat/simurail/TrainBrakeBroadcast.java | 58 MEMBERS, 61 lastEvent, 62 lastTick, 63 lastPos
dimblend/experience/compat/simurail/TrainDeadmanBrake.java | 46 LATCHED, 55 ENDER_LATCHED, 56 FLEETS, 64 FORCED_IMPACTS
dimblend/experience/compat/simurail/TrainLateralShakeScheduler.java | 48 ACTIVE_PULSES, 49 LEVELS
dimblend/experience/compat/sophisticated/SophisticatedWrapperBridge.java | 33 GET_UPGRADE_WRAPPER, 34 GET_INVENTORY, 35 GET_INPUT_INVENTORY, 36 GET_RECIPE_ID, 37 SET_RECIPE_ID, 38 GET_RECIPE_CONTAINER, 39 INPUT_INVENTORY_FIELD
dimblend/experience/compat/starlight/CrystalbornCatalystRules.java | 54 ACTIVE_REPLACE_MODE
dimblend/experience/compat/tacz/ScopeAimProgress.java | 23 fromLocalPlayer, 24 getClientAimingProgress, 25 resolved
dimblend/experience/compat/tacz/TaczReloadInspectClient.java | 27 HUD_STATE, 29 reflectionReady, 30 reflectionFailed, 31 iGunClass, 32 getGunIdMethod, 33 fromLivingEntityMethod, 34 getSynReloadStateMethod, 35 getStateTypeMethod, 36 isReloadingMethod, 37 getGunDisplayMethod, 38 getAnimationStateMachineMethod, 39 getAnimationControllerMethod, 40 getUpdatingTrackArrayMethod, 41 getAnimationMethod, 42 isRunningMethod, 43 isHoldingMethod, 44 isTransitioningMethod, 45 runnerGetAnimationMethod, 46 runnerGetTransitionToMethod, 47 objectAnimationNameField
dimblend/experience/compat/tavern/BarrelWaterPurity.java | 40 TAKING_BARREL_WATER
dimblend/experience/compat/tavern/TavernBrewingRules.java | 28 ACTIVE_MODE
dimblend/experience/compat/yat/EdibleThirstOverrides.java | 47 table, 48 tableFailed, 49 applyLogged
dimblend/experience/compat/yat/PumpUpgradeReflection.java | 18 getFluidFilterLogicMethod, 19 fluidMatchesMethod, 20 failed
dimblend/experience/compat/yat/ThirstFilterBalance.java | 27 fabricDurabilityBase, 28 carbonDurabilityBase
dimblend/experience/compat/yat/VoidicWellPurityRules.java | 34 PRE_TICK_CAULDRON_MASK
dimblend/experience/exploration/ClientFarCurseTier.java | 9 tier
dimblend/experience/exploration/RotatingDimension.java | 28 cachedKey, 29 warnedInvalid, 30 parseCount
dimblend/experience/headlight/HeadlightOccluders.java | 20 CACHE
dimblend/experience/headlight/MarkedLavaTracker.java | 87 BY_LEVEL
dimblend/experience/mixin/compat/gunsmith/GunDurabilityFireMixin.java | 43 DIMBLEND_SHOOTER, 46 DIMBLEND_UPDATED_GUN
dimblend/experience/mixin/compat/gunsmith/GunsmithSoundPitchMixin.java | 40 DIMBLEND_IN_SCALED_SOUND
dimblend/experience/nickname/ClientNicknames.java | 17 nicknames
dimblend/experience/reward/RewardWagonLayout.java | 66 DRAWING, 156 LEVER_DY
dimblend/experience/reward/RewardWagonTicker.java | 40 cursor, 43 REPORTED_MISSING
dimblend/experience/treasure/TreasureShellMarker.java | 35 X_ARMS
dimblend/experience/tuning/DragonChaseTuningBridge.java | 19 OPTIONS
dimblend/experience/tuning/perf/ServerPerfChecks.java | 27 sparkDisabledThisRun, 28 asyncSaveMixinActive, 30 blockEntityTickers, 31 blockEntityTickersFailed
```

#### dimblend-radio

路径相对于 `dimblend-radio/src/main/java/`。

```text
dimblend/radio/acoustics/AcousticAvailability.java | 13 gpu
dimblend/radio/acoustics/AcousticBlockMaterials.java | 38 BY_NAME
dimblend/radio/acoustics/AcousticBlockNames.java | 22 MATERIAL_WORDS, 23 FORM_WORDS, 25 SUFFIXES, 26 SUFFIX_MATERIALS
dimblend/radio/acoustics/AcousticDiffraction.java | 37 BAND_EXPONENT
dimblend/radio/acoustics/AcousticDirectTransmission.java | 31 OFFSETS
dimblend/radio/acoustics/AcousticMaterials.java | 46 PROFILES
dimblend/radio/acoustics/AcousticMesh.java | 65 FRONT
dimblend/radio/acoustics/AcousticRay.java | 15 NONE
dimblend/radio/acoustics/AcousticSceneChanges.java | 7 GENERATION, 8 REVISION
dimblend/radio/acoustics/AcousticSurfaceKinds.java | 16 KINDS
dimblend/radio/acoustics/AcousticUpdateGate.java | 37 TERRAIN, 38 SCENES, 39 STATES
dimblend/radio/acoustics/bake/PathingProbePlacement.java | 28 CELL_SIZES
dimblend/radio/acoustics/BinauralSpatializer.java | 48 STATES, 50 api
dimblend/radio/acoustics/EchoDecorrelator.java | 25 DELAYS_MS
dimblend/radio/acoustics/RadeonRaysHistogramFix.java | 20 FAULTY, 21 FIXED, 23 COPIES
dimblend/radio/acoustics/SteamAudio.java | 277 api
dimblend/radio/acoustics/SteamAudioDownload.java | 58 status, 59 failure, 61 listener
dimblend/radio/acoustics/SteamBaking.java | 53 api
dimblend/radio/acoustics/SteamGpu.java | 38 api
dimblend/radio/client/AcousticBakeReadout.java | 19 COMPASS
dimblend/radio/client/AcousticBakeScheduler.java | 196 RADIOS, 197 RESULTS, 200 baker, 201 bakerBroken, 202 level, 203 files, 206 generation, 207 baking, 208 lastSample, 210 inspecting
dimblend/radio/client/AcousticBakeView.java | 79 open, 80 NEAR
dimblend/radio/client/AcousticDownloadNotice.java | 14 armed
dimblend/radio/client/AcousticRecording.java | 55 active
dimblend/radio/client/RadioAcousticController.java | 41 SESSIONS, 42 level, 43 snapshot, 44 captured, 45 capturedRevision
dimblend/radio/client/RadioController.java | 64 LIVE, 65 PLAYBACKS, 68 REQUESTS, 69 PCM_CACHE, 78 DECODING, 81 helloSent, 82 MISSING_WARNED
dimblend/radio/client/RadioEndVoices.java | 57 groups, 58 RESAMPLED, 59 loading, 61 generation
dimblend/radio/client/RadioLibrary.java | 49 TRACKS, 50 HASH_TO_FILE, 51 HASH_TO_TITLE, 52 HASH_TO_ARTIST, 53 scanned
dimblend/radio/client/RadioMusicDucking.java | 17 suppressing
dimblend/radio/client/RadioPcmFeed.java | 14 NEXT_ID, 15 PCM
dimblend/radio/client/RadioStreamBuffering.java | 16 LEARNED
dimblend/radio/client/RadioStreamPump.java | 17 STREAMS
dimblend/radio/client/RadioTuneScreen.java | 33 GLOBAL_KEYS, 38 GLOBAL_STEPS, 40 GLOBAL_MAX
dimblend/radio/client/SharedReflectionSimulator.java | 98 ENGINES, 99 latestScene
dimblend/radio/net/ClientRadioState.java | 15 STATES, 17 RECEIVED_NANOS
dimblend/radio/net/RadioTunePayloads.java | 39 GLOBAL_OPTIONS
dimblend/radio/RadioCatalog.java | 27 LENGTHS, 29 FALLBACK_LOGGED, 30 serverScanned
dimblend/radio/RadioLiveSettings.java | 25 receptionNoiseVolume, 26 acousticIntensity, 27 endVoiceFrequency, 28 endVoiceVolume
dimblend/radio/RadioState.java | 16 STATES
dimblend/radio/server/RadioClock.java | 20 radioMillis, 21 lastTickNanos
dimblend/radio/server/RadioSync.java | 42 lastLoggedReading, 44 lastFullPollMillis
```

#### dimblend-spyglass

路径相对于 `dimblend-spyglass/src/main/java/`。

```text
dimblend/spyglass/api/SpyglassTuning.java | 24 catalogReceiver
dimblend/spyglass/client/MarkFrame.java | 50 current
dimblend/spyglass/client/MarkScreenFrame.java | 88 current
dimblend/spyglass/client/SpyglassClientState.java | 33 dimension, 34 sequence, 35 structures, 37 memoFrame, 38 memoSnapshot, 39 memoPlayerX, 40 memoPlayerZ, 41 memoRevealEnabled, 43 memoBandSize, 44 memoStructures
dimblend/spyglass/client/SpyglassRevealState.java | 47 enabled, 48 revealDistanceBlocks, 49 fogEndBlocks, 50 fogShape
dimblend/spyglass/client/StructureMarkInput.java | 39 leftDown
dimblend/spyglass/net/SpyglassBusyHandlers.java | 11 busy
dimblend/spyglass/net/SpyglassSnapshotHandlers.java | 14 handler
dimblend/spyglass/server/SpyglassServerService.java | 76 current
```

---

## 8. 实施与验收记录（Phase 1 – Phase 4，2026-12-01）

所有 P0 服务端侧别隔离、P1 多人状态同步/安全/共享玩法、P2 清理与配额，以及生产级 `TrainTripWorld` 独立服务端清点与实机联机验收已在工作树 `integrate-mp-phase1`（分支 `feat/mp-phase1-ds-isolation`，基线 `64655f8`）完成：

- **9 模块全量单元测试**：`2,512 / 2,512` 全部通过（0 失败 / 0 错误；含 `dimblend` 524、`dimblend-experience` 992、`dimblend-craft` 86、`dimblend-blocks` 164、`dimblend-radio` 365 [其中 69 条既有环境假设跳过]、`dimblend-carwash` 22、`dimblend-asyncsave` 11、`dimblend-spyglass` 209、`dimblend-dragonchase` 139）。
- **Dedicated Server GameTest**：`dimblend-blocks` + `dimblend-carwash` 专项 GameTest（Create+Deployer `17/17`、全兼容 `30/30`）全部通过。
- **独立服务端冒烟（`scripts/dedicated_server_smoke.py`）**：
  - `dev` 模式（9 个自研模块 + 15 个依赖模组）：`exit_code=0`，7/7 门禁通过，0 致命日志，78.6s。
  - `staged-pack` 生产模式（真 NeoForge `21.1.249` `--launchTarget forgeserver` 173 顶层 JAR / 136 嵌套 JAR，清单见 `docs/traintripworld-server-manifest.json`）：`exit_code=0`，7/7 门禁通过，`Done (49.87s)!`，全 9 维度含 `RapierPhysicsPipelineProvider` 正常挂载，在线 `/reload` 正确补回 72 条 Sentry 动态弹药配方与 24 条黄铜板改写并移除 `aeronautics:mixing/levitite_blend`，`save-all flush` + `/stop` 干净落盘。
- **实机 Client ↔ 173-mod 生产独立服务端联机验收**：
  - 真 `TrainTripWorld` 客户端（203 mod）连接本地 173-mod 生产独立服务端（`127.0.0.1:25569`），35 条网络通道握手并登录成功。
  - 首轮实机捕获并修复 `Config.remoteBacking()` 在远程内存配置调用 `ModConfig.getFullPath()` 抛出 `IllegalStateException` 的运行时缺陷（NeoForge FML 4.0.44 行为），并新增 8 条回归单测（`ConfigRemoteBackingTest` + `RemoteTuningSessionTest`）。
  - 复跑验收全链路绿灯：登录 → 传送进入 `dimblend:rotating` → 在线 `/reload`（JEI 刷新至 11,823 条目）→ 客户端 `WM_CLOSE` 优雅退出（`rc=0`）→ 服务端 `save-all flush` + `/stop`（`rc=0`）；双端 `dimblend*` 错误均为 `0`，§4.6 重复循环日志均为 `0`。
- **生产服模组清单实测发现**：
  - `ponderforkc`（`[森罗厨房：思索]`）为纯客户端模组（`@OnlyIn(Dist.CLIENT)`），已在 `scripts/build_server_pack_manifest.py` 排除。
  - `formations` 在开发模式（`isProduction() == false`）下触发缺失依赖 mixin，但在生产 `forgeserver` 下加载正常。
  - `kaleidoscope_world_liquor` 第三方模组在 common mixin 中含 `GuiGraphicsMixin`，独立服启动时输出非致命跳过日志，不影响开服与联机。
