# DimBlend Blocks

DimBlend 系列方块 Mod。Minecraft **1.21.1** + NeoForge **21.1.249**，构建基于
ModDevGradle 2.0.147 / Gradle 9.2.1，与 `dimblend`、`dimblend-craft`、
`dimblend-experience` 保持同一基线。

当前内容：

- C 板块·创造模式伪装方块（自 `dimblend-experience` v1.6 迁出）——伪装半砖/伪装粱
  （Copycats+ 基类）+ 伪装板（Create 本体基底）+ 自有 BE 类型 + C0 全体伪装方块硬度
  统一黑曜石 mixin；C4 洁净伪装板/半砖（永不积脏，洗车死角用）+ C5 伪装板/半砖隐藏
  （未贴材质空手右键隐藏、持扳手幽灵显现（冷蓝着色区分普通伪装块）、扳手恢复、
  隐藏/恢复生存同权（2026-10-22 拍板，放置/破坏仍仅创造）、隐藏期洗车脏值冻结；隐藏状态挂
  BE NBT 不走方块状态）。仅在 Copycats+ 在场时激活（mods.toml optional 依赖 + mixin plugin 过滤）。
- K 板块·Create 创造模式传动件——创造模式传动杆/齿轮（同 create:shaft / create:cogwheel，
  生存不可破坏、生存扳手不可拆、可套壳、潜行扳手拆壳、蒸汽引擎天然不接入；扳手按模式
  分派：创造=原版旋转+潜行拆卸不掉落、生存=裸件互转禁拆；乌木齿轮+黑铁杆识别色与原版区分）。
  仅在 Create 在场时激活。

- L 板块·水桶浇岩浆（无外部依赖，常驻）——手持满水桶
  （`minecraft:water_bucket`、`#c:buckets/water` 标签桶、或内容流体为水的 `BucketItem`，
  排除生物桶）右键岩浆：命中格与同 Y 层水平 5x5 范围内的源岩浆固化黑曜石、流动岩浆固化
  易碎石头，外环原样；<strong>任何路径都不放水</strong>（视线命中岩浆即取消
  `RightClickBlock`/`RightClickItem`，另有 `BucketItem#emptyContents` mixin 兜底直接调用的
  与「点干燥面递归到岩浆格」的路径）。生存/冒险扣掉桶内水（回空桶，优先物品自定义合成
  剩余物），创造保留满水桶。先查 `getChunkNow` 再读方块状态，未加载区块不触碰。
- E 板块·列车末影物流箱（`dimblend_blocks:train_ender_chest`，仅在 EnderStorage 在场时激活）——
  复刻 `enderstorage:ender_chest` 全套功能（三枚独立色标垫片染色、27 格同频共享存储、
  `IItemHandler` 与比较器信号、Create `MountedItemStorage` 兼容），箱体黑曜石部分替换为 Create
  物品保险库深蓝铆接钢板材质；默认采用独立 `StorageType("dimblend_train_item")` 列车专属通道（不与
  普通末影箱/末影袋串频），且仅允许放置在 Sable 子层级结构上（`BlockItem#canPlace` + `EntityPlaceEvent`
  纵深防御）。**不提供个人上锁**：锁扣（subHit 4）不再消耗/退回钻石，也不写入 owner——`BlockTrainEnderChest`
  覆写 `useItemOn` 只把锁扣直接交给正常开箱规则（`activate`），subHit 1..3 染色与开箱仍委托父类；BE 的
  `setFreq`/`loadAdditional`/`readFromPacket`、物品 `getFreq`/tooltip、Create 挂载存储 `ChestData`
  都会剥掉旧存档遗留的 owner，旧锁过的列车箱读档后落到公开频道；渲染器只画铁灰色 `lock` 部件（无
  `diamondLock` 分支），`train_ender_chest.png` 的锁扣 UV 区（6×5）已从金色重上色为铁灰，箱体其余金色铆边保留。
- M 板块·cable 木制/金属支架（`createpropulsion:cable`，仅在 Create + Create Propulsion 在场时激活）——
  只给直通形状（恰两条同轴连接）挂 `BracketType.SHAFT` 木制/金属支架：普通与潜行右键共用
  `RightClickBlock` 入口（点击面优先、视线反方向作后备、非创造扣件、换材质把旧支架返还背包），
  扳手优先拆支架（那一手不改形状；潜行扳手仍走原版拆方块）；失直/换轴/替换各只掉一件，
  等轴 `*_disabled` 翻转与 Sable 搬运（`isMoving`）保留；支架模型走 `PipeAttachmentModel` 静态包装，
  服务端拆支架后客户端收空 `Bracket` 同步包会清掉残留（联机不再"幽灵支架"）。
  测试：`./gradlew :dimblend-blocks:runGameTestServer -PwithPropulsion`。

## 常用命令

| 命令（仓库根执行） | 说明 |
| --- | --- |
| `./gradlew :dimblend-blocks:build` | 构建并输出 jar 到 `dimblend-blocks/build/libs/` |
| `./gradlew :dimblend-blocks:test` | 跑纯逻辑单测（`WaterBucketLavaQuenchMathTest`） |
| `./gradlew :dimblend-blocks:runGameTestServer` | 跑无软依赖基线 GameTest（含 `WaterBucketLavaQuenchGameTest`） |
| `./gradlew :dimblend-blocks:runGameTestServer -PwithEnderStorage` | 连同 EnderStorage + CodeChickenLib + Sable 跑 `TrainEnderChestGameTest` / `TrainPressuredTubeGameTest` |
| `./gradlew :dimblend-blocks:runGameTestServer -PwithPropulsion` | 连同 Create Propulsion + Sable + companion 跑 `CableBracketGameTest` |
| `./gradlew :dimblend-blocks:runClient` | 启动开发客户端 |
| `./gradlew :dimblend-blocks:runServer` | 启动开发服务端 |
| `./gradlew :dimblend-blocks:runData` | 运行数据生成，输出到 `dimblend-blocks/src/generated/resources/` |

## 目录结构

- `src/main/java/dimblend/blocks/` — Java 源码（主类 `DimBlendBlocks`）
  - `compat/copycats/` — C 板块方块/BE/物品/创造栏注册（`CreativeCopycats`；含 C4 洁净变体、C5 隐藏交互）
  - `compat/create/` — K 板块创造传动件注册（`CreativeKinetics`，仅 Create 在场）
  - `compat/enderstorage/` — E 板块列车末影物流箱方块/BE/物品/存储插件/Sable 放置守卫/Create 移动存储/3D 渲染器
  - `compat/createpropulsion/` — M 板块 cable 支架（`CableBracketRules` 轴/转换判定、`CableBracketBehaviour`、
    `CableBracketSupport` 安装/拆卸/掉落、`CableBrackets` 右键入口；`client/CableBracketClient` 模型包装）
  - `api/` — 对兄弟 mod 开放的唯一入口（`CreativeCopycatHiding` 隐藏查询）
  - `client/` — 客户端渲染（`CreativeCopycatClient` 模型装饰/幽灵渲染，`CreativeKineticsClient` 传动件 visual）
  - `fragile/` — 易碎石头家族（`FragileStones` / 流体结果重定向 `FragileFluidResults`）+ 水桶浇岩浆
    （`WaterBucketLavaQuench` 事件层、`WaterBucketLavaQuenchMath` 纯判定表）
  - `mixin/` — C0 硬度统一（`DimBlendBlocksMixinPlugin` 按 copycats/create 在场性过滤）+
    水桶浇岩浆兜底（`BucketItemLavaQuenchMixin`，原版目标，无条件应用）
  - `gametest/` — GameTest（`WaterBucketLavaQuenchGameTest` 常驻；`CreativeCopycatHidingGameTest` 仅 copycats 在场；`TrainEnderChestGameTest` 仅 enderstorage + create + sable 在场；`CableBracketGameTest` 仅 create + createpropulsion 在场）
- `src/test/java/` — 纯逻辑单测（不吃游戏引导）
- `src/main/resources/` — 资源（assets / data）
- `src/main/templates/` — `neoforge.mods.toml` 模板，属性由 `gradle.properties` 展开注入
- `src/generated/resources/` — datagen 输出

## libs jar

Copycats+（C 板块编译基类）走 Modrinth Maven 定点版本
（`maven.modrinth:copycats:3.0.4+mc.1.21.1-neoforge`），EnderStorage 与 CodeChickenLib（E 板块）
走官方 covers1624 Maven（`1.21.1-2.13.0.191` / `1.21.1-4.6.1.526`），Create Propulsion（M 板块）走
Modrinth Maven 的 project-id + version-id 定点（`maven.modrinth:ApkoHNO9:hTnJ29I0`，POM 无 dependencies），
Sable 引用全仓唯一追踪的 `dimblend/libs/sable-neoforge-1.21.1-2.0.5_cui-modded.jar`（见 `build.gradle`）。
需运行时联测时通过 `-PwithCopycats` / `-PwithEnderStorage` / `-PwithPropulsion` 临时将 `compileOnly`
提升为 `localRuntime`。