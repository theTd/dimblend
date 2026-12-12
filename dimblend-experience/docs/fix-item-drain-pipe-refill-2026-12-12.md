# 分液池管道补水：三条失效路径修复（2026-12-12）

范围：`dimblend-experience` 模块，`compat.create.ItemDrainPipeRefill` 及其 mixin / GameTest。
不改 `dimblend_experience.mixins.json`、`DimBlendMixinPlugin`、`build.gradle`、其他模块。

> **集成方必读**：新增 mixin 必须补 `mixins.json` 条目 + `DimBlendMixinPlugin` 守卫；插件默认
> `return true`（`DimBlendMixinPlugin:687`），**漏写守卫 = 单独装本模组时类加载崩溃**。

---

## 1. 结论

| # | 失效路径（现象） | 根因 | 修法 |
|---|---|---|---|
| 1 | 管道对着分液池但永远不补水；管口停在 `OpenEndedPipe` / `FlowSource.Blocked` | 注水口分类只在“方块变化事件”里一次性结算；现有自愈只扫 UP 面、且只在池子空时扫 | 自愈扩到六面（含 DOWN）、按池子“还有空位”放行；`OpenEndedPipe`/`Blocked` 用 `propagateChangedPipe` 逼重分类；已认成分液池但外向压力恒 0 的面补一次压力重分发 |
| 2 | 网络原本在补水，一次重新分类后永久断供 | `FluidNetwork` 的 `sourceSupplier` 把**旧 FlowSource 实例**焊死；`wipePressure()` 不清 `network`（`resetNetwork()` 只 `reset()` 不置空），下一拍 `manageFlows` 走 `network = retainedNetwork` 复用旧网络，旧端点被淘汰后没人再 `manageSource` 它，能力缓存失效即永久 null | 新 mixin 在 `manageFlows` 里 `network` 字段的**第二次读取**（`GETFIELD … network`，`ordinal = 1`，就在 `network.get().tick()` 之前）比较“网络绑的端点”与 connection 当前端点，实例变了就用当前端点重建网络 |
| 3 | Sable 子层级上的开口管在结构移走后永不抽水 | Sable 的 `OpenEndedPipeMixin` 在 `getBlockState` 重定向里把 `outputPos` 改写成**世界坐标**；Create 的四个早退判断 `world.isLoaded(outputPos)` 读的仍是旧世界坐标，区块卸载后直接 return | 构造期（`<init>` TAIL）抓一份不可变的管子面坐标；四处 `isLoaded`（外层 2 + 内层 `OpenEndFluidHandler` 2）全部改成“先复位基准坐标、再按当前子层级位姿投影判加载”，两个 mixin 共用一个鸭子接口 |

三条路径互不替代：路径 1 只管“分类/压力过期”，路径 2 只管“网络绑错端点”，路径 3 只管“子层级坐标过期”。

---

## 2. 改动清单

| 文件 | 类型 | 说明 |
|---|---|---|
| `src/main/java/dimblend/experience/compat/create/ItemDrainPipeRefill.java` | 改 | 自愈逻辑重写（六面 / 非满池 / 两种坏态 / 弱引用令牌去重）；`RecoveryState.claim(Direction, FlowSource)` 语义与旧单测保持逐字兼容 |
| `src/main/java/dimblend/experience/compat/create/DrainEndpointRecovery.java` | 新 | 纯逻辑账本：`(面, 动作) → 弱引用令牌` 去重、`forget`、`prune`；零 Minecraft 世界依赖 |
| `src/main/java/dimblend/experience/compat/create/OpenEndedPipeSableOutput.java` | 新 | `inSubLevel` / `projectBlock` 两个惰性桥（`ModList` 守卫 + 嵌套类延迟解析 sable 类型） |
| `src/main/java/dimblend/experience/compat/create/OpenEndedPipeSableAccess.java` | 新 | 鸭子接口 `dimblend$isReachableOutputLoaded(Level, BlockPos)`：外层与内层两个 mixin 共用同一份判定（必须在 `compat.create`，mixin 包内的接口不能被包外类引用） |
| `src/main/java/dimblend/experience/mixin/compat/create/PipeConnectionSourceRebindMixin.java` | 新 | 路径 2：`@Inject` 到 `manageFlows` 内 `network` 字段的第二次 `GETFIELD`（`ordinal = 1`，`FluidNetwork#tick()` 之前），回调 `CallbackInfoReturnable<Boolean>`；嵌套 `SideAccess`（`@Accessor("side")`） |
| `src/main/java/dimblend/experience/mixin/compat/create/OpenEndedPipeSableOutputPosMixin.java` | 新 | 路径 3 外层：`<init>` TAIL 抓基准坐标；`@Redirect` 点名 `removeFluidFromSpace` / `provideFluidToSpace`（`require = 2, allow = 2`）；实现鸭子接口 |
| `src/main/java/dimblend/experience/mixin/compat/create/OpenEndFluidHandlerSableOutputPosMixin.java` | 新 | 路径 3 内层：`@Mixin(targets = "...OpenEndedPipe$OpenEndFluidHandler")` + `@Shadow @Final this$0`；`@Redirect` 点名 `fill` / `drainInner`（`require = 2, allow = 2`），转交鸭子接口 |
| `src/main/java/dimblend/experience/mixin/compat/create/FluidNetworkTargetsAccess.java` | 新（**未使用 / 待删**） | 曾计划用于“网络 targets 掉项”分支；核对 6.0.10 源码后确认 `targets` **只增不删**（`FluidNetwork:145`），该分支不成立，实现里已无任何引用。属**本轮新增的未跟踪文件**，已确认为过时，**请集成方直接删除**（本轮未执行删除，见 §10） |
| `src/test/java/dimblend/experience/compat/create/DrainEndpointRecoveryTest.java` | 新 | 5 条纯逻辑单测 |
| `src/main/java/dimblend/experience/gametest/ItemDrainPipeRefillGameTests.java` | 改 | 新增 4 条 GameTest（路径 1 ×3 + 路径 2 ×1），`buildPoweredLine` 加一个带管口状态的私有重载 |
| `src/main/java/dimblend/experience/gametest/ItemDrainNetherEvaporationSableGameTests.java` | 改 | 新增 1 条 Sable GameTest（路径 3） |

---

## 3. 根因取证（Create 6.0.10 字节码 + 本地 6.0.11 源码 + Sable 源码）

### 3.1 路径 1：分类/压力一次性结算

- `PipeConnection#determineSource`（`PipeConnection.java:163`）只在 `source` **为空**时被调用
  （`manageSource:86`、`manageFlows:100`）；分类结果一旦落地，邻居换成有能力的方块也不会自动重算。
- `FluidPropagator#propagateChangedPipe`（`:49`）是唯一的重算入口：BFS 里对每根管
  `pipe.wipePressure()`（清 `source`、`resetNetwork()`），最后 `PumpBlockEntity#updatePipesOnSide`。
- `PumpBlockEntity#distributePressureTo` 只给“能走到有效端点”的分支布压
  （`hasReachedValidEndpoint`：泵/管/能力方块/开放端）。**布压时这条分支还是实心方块 ⇒ 该面永远
  拿不到外向压力**，即使之后补上分液池也不会重算——这就是“零外压”坏态。
- 已有自愈 `ItemDrainPipeRefill#recoverStaleEndpoints`（修复前）：`INTAKE_FACES` 只有
  N/S/W/E/UP（漏 DOWN）；门控 `tank.getPrimaryHandler().getFluid().isEmpty()`（只有空池才扫）。
  ⇒ 池子里只要有一滴水，任何面都不再自愈；池子在管道下方（DOWN）也永远不修。

### 3.2 路径 2：网络焊死旧端点

- `FluidNetwork` 构造参数 `Supplier<ICapabilityProvider<IFluidHandler>> sourceSupplier`
  （`FluidNetwork.java:40,52`），`PipeConnection#manageFlows` 用 `flowSource::provideHandler` 传入
  （`:148`）——方法引用把**当时的 FlowSource 实例**钉死在网络里。
- `PipeConnection#wipePressure`（`:293`）：
  ```java
  this.pressure.replace(f -> 0f);
  if (this.source.isPresent()) this.previousSource = this.source;
  this.source = Optional.empty();
  resetNetwork();                       // 只是 network.get().reset()，Optional 仍非空！
  ```
  `resetNetwork():338` = `network.ifPresent(FluidNetwork::reset)`，**不清 `network` 字段**。
- `manageFlows` 开头（`:96-97`）`retainedNetwork = network; network = empty();`，末尾
  `:146-150` `network = retainedNetwork; if (!hasNetwork()) new FluidNetwork(...); network.get().tick();`
  ⇒ 清压力 + 泵在同一调用里重新布压（`propagateChangedPipe` 的最后一步）时，下一拍 `flow` 仍是
  `complete && inbound`、压力又已恢复，于是**旧网络被原样复用**，而 connection 的 `source` 已在
  `determineSource` 里换成了**新实例**（`FlowSource.FluidHandler` 从不复用 `previousSource`）。
- 旧实例只剩网络的 supplier 与 `previousSource` 引用，`FlowSource.FluidHandler#manageSource`
  再没人调用；`Level#invalidateCapabilities` 把它的 `fluidHandlerCache` 清成 null 后永不重建，
  `provideHandler()` 恒 null ⇒ `FluidNetwork#tick` 的 `source.getCapability()` 恒 null ⇒ 永久断供。
- 既有 `FluidNetworkSourceRefreshMixin` 只在“同一个 supplier 还能返回 provider”时生效，救不了换实例。

### 3.3 路径 3：Sable 子层级 outputPos

- `OpenEndedPipe` 的四个早退点（`OpenEndedPipe.java:115,171,235,287`）：
  `if (!world.isLoaded(outputPos)) return ...`。外层类 2 处（`removeFluidFromSpace` /
  `provideFluidToSpace`），内嵌 `OpenEndFluidHandler` 2 处（`fill` / `drainInner`）。
- Sable `OpenEndedPipeMixin`（`neoforge/.../fluid_handling/OpenEndedPipeMixin.java`）：
  - `@Inject(<init>, TAIL)` 抓 `sable$plotOutputPos = outputPos`（管子面坐标）；
  - `@Redirect(Level#getBlockState)`：先 `outputPos = sable$plotOutputPos`，再
    `runIncludingSubLevels(...)`，命中非空气方块时 `outputPos = b`（**世界坐标**）；
  - **不拦 `Level#isLoaded`**。
- 于是字段在两种取值间来回跳：被 gather 写成世界坐标 → 子层级移走 + 旧区块卸载 → 下一次
  `removeFluidFromSpace` 第一行 `isLoaded(旧世界坐标)` 为假，永久早退。
- 关键顺序：`isLoaded` 判断发生在 `getBlockState`（Sable 的复位点）**之前**，所以“每个 tick 复位”
  单独不够，必须同时改 `isLoaded` 的判据。

---

## 4. 修法细节

### 4.1 `ItemDrainPipeRefill#recoverStaleEndpoints`（路径 1）

每 20 tick（`(gameTime + x + y + z) % 20`）扫 **N/S/W/E/UP/DOWN** 六面；门控改为
`handler.getFluidInTank(0).getAmount() < handler.getTankCapacity(0)`（**非满池**才修）。
每面流程：

1. `getChunkNow` 守卫 → 取该面管的 `FluidTransportBehaviour` 与 `interfaces.get(face.getOpposite())`；
   任一缺失 → `forget(face)`。
2. `connection.comparePressure() < 0`（泵的抽吸侧）或该面 `getCapability(FluidHandler, drainPos, face) == null`
   → `forget(face)`，**不修**。
3. `source instanceof OpenEndedPipe || FlowSource.Blocked` → 旧账本 `claim(face, source)` 为真才
   `FluidPropagator.propagateChangedPipe(...)`（每个旧端点实例只修一次）。
4. `source instanceof FlowSource.FluidHandler` 且 `provideOutboundFlow().isEmpty()`
   且 `getPressure().getSecond() == 0` → `claim(face, REPRESSURIZE, connection)` 为真才重分发压力
   （同一个 connection 对象只修一次）。
5. 其余情形（有外向流 / 有外向压力 / 其它 `FlowSource`）→ `forget(face)`，回到“可再修”状态。

去重令牌：`OpenEndedPipe`/`Blocked` 用旧 `RecoveryState`（弱引用 `FlowSource`，列表语义与既有单测
`ItemDrainPipeRefillTest` 完全一致）；新坏态用 `DrainEndpointRecovery`（`(面, 动作) → 弱引用令牌`）。
弱引用保证“泵断电、压力恒 0”时同一连接只修一次，不会每 20 tick 刷 `propagateChangedPipe`。

### 4.2 `PipeConnectionSourceRebindMixin`（路径 2）

```java
@Mixin(value = PipeConnection.class, remap = false)
abstract class PipeConnectionSourceRebindMixin {
    @Shadow private Optional<FluidNetwork> network;
    @Shadow private Optional<FlowSource> source;
    @Unique private FluidNetwork dimblend$boundNetwork;   // 上次记账的网络
    @Unique private FlowSource dimblend$boundSource;     // 该网络创建时焊死的端点

    @Inject(method = "manageFlows(Level;BlockPos;FluidStack;Predicate;)Z",   // 返回 boolean
            at = @At(value = "FIELD",
                     target = "Lcom/simibubi/create/content/fluids/PipeConnection;network:Ljava/util/Optional;",
                     opcode = Opcodes.GETFIELD,
                     ordinal = 1),                                          // 第二处读 network
            require = 1, allow = 1)
    private void dimblend$rebindStaleNetwork(Level world, BlockPos pos, FluidStack internalFluid,
            Predicate<FluidStack> extractionPredicate, CallbackInfoReturnable<Boolean> cir) {
        FlowSource current = source.orElse(null);
        FluidNetwork bound = network.orElse(null);
        if (current == null || bound == null) return;
        if (dimblend$boundNetwork != bound) {            // Create 新建/换了一个网络：采纳
            dimblend$boundNetwork = bound; dimblend$boundSource = current; return;
        }
        if (dimblend$boundSource == current) return;     // 常态：零分配、零行为
        Direction side = ((SideAccess) (Object) this).dimblend$getSide();
        FluidNetwork rebuilt = new FluidNetwork(world, new BlockFace(pos, side), current::provideHandler);
        network = Optional.of(rebuilt);
        dimblend$boundNetwork = rebuilt; dimblend$boundSource = current;
    }
}
```

要点：
- `manageFlows` 的 descriptor 是 `(Level;BlockPos;FluidStack;Predicate;)Z`（**返回 boolean，不是 void**），
  所以回调参数是 `CallbackInfoReturnable<Boolean>`，不是 `CallbackInfo`；
- 注入点从“`FluidNetwork#tick()` 调用点”改成**字段读**：字节码里 `network` 被读两次——偏移 1
  （`ordinal = 0`，取上一拍留下的网络）与偏移 427（`ordinal = 1`），后者紧接
  `Optional.get()` @430 / `checkcast FluidNetwork` @433 / `invokevirtual …tick()` @436。
  取 `ordinal = 1` 的 `GETFIELD` 意味着注入发生在 `network = retainedNetwork`（@377）与
  新建网络（@420-423）**之后**、`tick()` **之前**，此刻字段正是本拍要 tick 的那个网络；
- “采纳 vs 重建”靠 `dimblend$boundNetwork != bound` 区分：新建网络必经本注入点，所以第一次见到的
  网络总会被正确记账；只有“同一网络对象 + 端点实例变了”才重建；
- 每次注入只做两次引用比较，不分配对象；重建发生在“端点换代”这一罕见事件上；
- 旧网络的 `targets` 已被 `reset()` 清空（`resetNetwork` 的效果），重建代价与 Create 自己
  `reset()` 相同。

### 4.3 `OpenEndedPipeSableOutputPosMixin` + `OpenEndFluidHandlerSableOutputPosMixin` + `OpenEndedPipeSableAccess`（路径 3）

四条 `isLoaded` 分布在两个类里（字节码核对，6.0.10）：外层 `OpenEndedPipe` 的
`removeFluidFromSpace(Z)…FluidStack` / `provideFluidToSpace(FluidStack;Z)Z`，内层
`OpenEndedPipe$OpenEndFluidHandler` 的 `fill(FluidStack;FluidAction)I` /
`drainInner(I;FluidStack;FluidAction)…FluidStack`。内层读的是 `this$0.outputPos`，所以两处必须
**同一口径**——共用 `OpenEndedPipeSableAccess#dimblend$isReachableOutputLoaded`。

```java
// 外层：构造期抓一份不可变基准坐标 + 显式点名两个方法的 redirect
@Mixin(value = OpenEndedPipe.class, remap = false)
abstract class OpenEndedPipeSableOutputPosMixin implements OpenEndedPipeSableAccess {
    @Shadow private BlockPos pos;
    @Shadow private BlockPos outputPos;
    @Unique private BlockPos dimblend$canonicalOutputPos;

    @Inject(method = "<init>(Lnet/createmod/catnip/math/BlockFace;)V", at = @At("TAIL"),
            require = 1, allow = 1)
    private void dimblend$captureCanonicalOutputPos(BlockFace location, CallbackInfo ci) {
        dimblend$canonicalOutputPos = location.getConnectedPos();   // 构造期字段还没被改写过
    }

    @Override
    public boolean dimblend$isReachableOutputLoaded(Level level, BlockPos queried) {
        if (level == null || pos == null || dimblend$canonicalOutputPos == null
                || !OpenEndedPipeSableOutput.inSubLevel(level, pos)) {
            return level.isLoaded(queried);                          // 子层级外逐字原逻辑
        }
        outputPos = dimblend$canonicalOutputPos;                     // 先复位，Sable 的 gather 再按需改写
        return level.isLoaded(OpenEndedPipeSableOutput.projectBlock(level, dimblend$canonicalOutputPos));
    }

    @Redirect(method = {"removeFluidFromSpace(Z)Lnet/neoforged/neoforge/fluids/FluidStack;",
                        "provideFluidToSpace(Lnet/neoforged/neoforge/fluids/FluidStack;Z)Z"},
              at = @At(value = "INVOKE",
                       target = "Lnet/minecraft/world/level/Level;isLoaded(Lnet/minecraft/core/BlockPos;)Z"),
              require = 2, allow = 2)
    private boolean dimblend$redirectIsLoaded(Level level, BlockPos queried) { … }
}

// 内层：只转交，不重复实现
@Mixin(targets = "com.simibubi.create.content.fluids.OpenEndedPipe$OpenEndFluidHandler", remap = false)
abstract class OpenEndFluidHandlerSableOutputPosMixin {
    @Shadow @Final private OpenEndedPipe this$0;

    @Redirect(method = {"fill(Lnet/neoforged/neoforge/fluids/FluidStack;Lnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)I",
                        "drainInner(ILnet/neoforged/neoforge/fluids/FluidStack;Lnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/neoforged/neoforge/fluids/FluidStack;"},
              at = @At(value = "INVOKE",
                       target = "Lnet/minecraft/world/level/Level;isLoaded(Lnet/minecraft/core/BlockPos;)Z"),
              require = 2, allow = 2)
    private boolean dimblend$redirectIsLoaded(Level level, BlockPos queried) {
        return ((OpenEndedPipeSableAccess) this$0).dimblend$isReachableOutputLoaded(level, queried);
    }
}
```

- **基准坐标在构造器 TAIL 抓**，不再用“第一次 `manageSource` 返回时懒抓”，也不再每 tick 做
  `manageSource` RETURN / `provideHandler` HEAD 两次复位注入；`<init>(BlockFace)` 是
  `fromNBT` 也走的同一个构造器，字段此刻等于 `location.getConnectedPos()`；
- 两个类的 `@Redirect` 都**逐方法点名**（不再用 `method = "*"`），各自 `require = 2, allow = 2`
  钉死该类恰好两处 `isLoaded`；Create 版本漂移（多/少一处）启动期直接报错；
- 非子层级（含 sable 缺席）四条路径全部原样返回原逻辑，主世界行为逐指令不变；
- `projectBlock` 对已投影的世界坐标幂等（`SableWorldPosition#projectBlock` 走
  `Sable.HELPER.projectOutOfSubLevel`，不命中子层级时原样返回）；
- 鸭子接口放 `dimblend.experience.compat.create`（**不能**放 `mixin.*`：内层 mixin 在
  `dimblend.experience.mixin.compat.create`，包外引用 mixin 包内的非注册类会
  `IllegalClassLoadError`）；接口方法按 Java 规则必须 `public`，其余成员一律 `private`。

---

## 5. 注册与门控（已在 `dimblend-experience` 内落地）

### 5.1 `src/main/resources/dimblend_experience.mixins.json` → `"mixins"` 数组

紧邻 `compat.create.FluidNetworkSourceRefreshMixin` / `PipeConnectionSableSourceMixin`（第 103-105 行）：

```json
"compat.create.PipeConnectionSourceRebindMixin",
"compat.create.PipeConnectionSourceRebindMixin$SideAccess",
"compat.create.OpenEndedPipeSableOutputPosMixin",
"compat.create.OpenEndFluidHandlerSableOutputPosMixin",
```

（`FluidNetworkTargetsAccess` 若保留文件也需登记 `compat.create.FluidNetworkTargetsAccess`，但该
accessor 目前**无人使用**，建议连同文件一起删。）

### 5.2 `DimBlendMixinPlugin#shouldApplyMixin` 守卫

三条都是**独立门控**且都带 `classPresent`（不再混进只查模组在场性的 create-only 大组）：

```java
// 路径 2：目标类 + 嵌套 accessor 按字节码存在性过滤（排在 create-only 大组之前）
if (mixinClassName.endsWith(".compat.create.PipeConnectionSourceRebindMixin")
        || mixinClassName.endsWith(".compat.create.PipeConnectionSourceRebindMixin$SideAccess")) {
    return isLoaded("create") && classPresent(targetClassName);
}

// 路径 3：外层 + 内层 handler 同一门控（只应用一条 → 内层 cast 到鸭子接口就 ClassCastException）
if (mixinClassName.endsWith(".compat.create.OpenEndedPipeSableOutputPosMixin")
        || mixinClassName.endsWith(".compat.create.OpenEndFluidHandlerSableOutputPosMixin")) {
    return isLoaded("create")
            && isLoaded("sable")
            && classPresent("dev.ryanhcode.sable.Sable")
            && classPresent(targetClassName);
}

// CreateGeneratorPlacementBanMixin 也要 Sable 类本体在场（规则里直接调 sable 的子层级判定）
if (mixinClassName.endsWith(".compat.sable.CreateGeneratorPlacementBanMixin")) {
    return isLoaded("sable") && classPresent("dev.ryanhcode.sable.Sable");
}
```

`classPresent` 走 `ClassLoader#getResource`（点号换斜杠、保留 `$`），对内层类
`com/simibubi/create/content/fluids/OpenEndedPipe$OpenEndFluidHandler.class` 同样成立。

> 为什么必须写：`shouldApplyMixin` 兜底 `return true`，漏守卫时单独安装本模组
> （无 Create/sable）会因目标类缺失在启动期崩。

`ItemDrainPipeRefill` 里的 `(SourceAccessor) connection` 依赖既有
`compat.create.PipeConnectionSableSourceMixin$SourceAccessor`（已注册、守卫仅 create），无需改动。

---

## 6. 测试

### 6.1 纯逻辑单测（新增 `DrainEndpointRecoveryTest`，5 例）

1. 同（面,动作,令牌）只 claim 一次；不同面/动作互不影响；
2. 同面换令牌可再 claim（连接被重建 = 新坏态）；
3. `forget(face, action)` 只清该动作；`forget(face)` 清两面账；
4. null face/action/token 一律 false，`forget` 未知键 no-op；
5. `prune()` 清理已被 GC 的弱引用（GC 没赶上时退化为“prune 幂等”断言，不伪造结论）。

既有 `ItemDrainPipeRefillTest` 2 例保持通过（`RecoveryState.claim(Direction, FlowSource)` 语义未变）。

### 6.2 GameTest（新增 5 条，全部确定性）

| 用例 | batch | 断言要点 |
|---|---|---|
| `ItemDrainPipeRefillGameTests#downFaceRecoversAfterMissedNeighbourUpdate` | `pipe_refill_network` | L 形管（WEST+DOWN）先在空气里被分类成 `OpenEndedPipe` → 用 `UPDATE_CLIENTS\|UPDATE_KNOWN_SHAPE` 把分液池静默放到正下方 → 80 tick 内重分类为 `FlowSource.FluidHandler` 且池子进过水 |
| `...#blockedFaceRecoversAfterDrainReplacesSolidNeighbour` | 同上 | 东侧先放石方块（分类 `Blocked`）→ 静默换成分液池 → 80 tick 内重分类并补水 |
| `...#staleNetworkRebindsAfterSourceReclassification` | 同上 | 线正常补水后 `propagateChangedPipe`（清压→泵重布压）逼换新端点；3 tick 后 `invalidateCapabilities(源)` 让被淘汰端点永久失效；再清空池子，80 tick 内必须继续进水 |
| `...#zeroOutletPressureRecovers` | 同上 | 清压 + `determineSource` 造出“已认成分液池但外向压力恒 0”的面 → 80 tick 内重布压并补水 |
| `ItemDrainNetherEvaporationSableGameTests#subLevelOpenEndReProjectsInsteadOfTrustingCachedOutput` | `item_drain_pipe_refill_sable` | 单根竖管组装进子层级 → 在投影位置放水源 → 正常抽 1000 mB 并断言 `getOutputPos().equals(projected)`（**不**断言 `isSource()`：`removeFluidFromSpace(false)` 已把水源降成 flow level 14）→ 显式把水源放回 → 把 `outputPos` 写成 29,999,000 处的未加载坐标（等价于“子层级移走 + 旧区块卸载”，不赌卸载竞态）→ 再抽 1000 mB 且 `outputPos` 仍等于 `projected` |

`staleNetworkRebinds...` 的判别性：无路径 2 修复时，旧网络仍绑在已被淘汰的端点上，`invalidateCapabilities`
之后 `provideHandler()` 恒 null，那一面永远不再进水 → 断言失败；有修复时下一拍就换绑到活端点。

**两条 Sable 用例的区块/票据口径（2026-12-12 补齐）**：`GameTestServer` 在测试维度没有玩家，
普通 `getChunk` 票据到点过期，世界区块一卸载 Sable 就把子层级收进 holding，后续
`level.getBlockEntity(plot)` 直接拿到 null。所以两条用例都：

1. 组装前 `setChunkForced(cx, cz, true)` + `getChunk` 盖住组装点周围 3x3 区块；
2. 算出 `projected` 之后再给投影出口所在那一个区块上票据（不赌“它和组装点同区块”）；
3. 组装成功即给子层级挂 `COMMAND_FORCED` 强制票据；
4. 收尾统一走 `SableTestCleanup#run()`（幂等）：逆序执行登记过的恢复动作（群系覆盖等）→
   `removeForceLoadTicket` + `markRemoved()` → 逐个 `setChunkForced(..., false)`。
   成功路径在 `finally` 里调、失败路径由 `delayed(...)` 的 catch 或外层 catch 调，
   **成功与失败都会释放每一张票据**（与 `ChassisWorldAnchorGameTests` 同一套模式）。

### 6.3 无法在本轮验证的部分（必须实机/`runGameTestServer` 复核）

- 所有 GameTest 只做了**编译期**校验，未运行（见 §7）。
- 路径 3 用例依赖 Sable 的 `SubLevelAssemblyHelper` 在本仓 GameTest 环境下的行为（既有同族用例
  `subLevelDrainEvaporatesWhereWorldIsNether` 已在跑，风险可控但未由本轮执行确认）。
- mixin 应用期风险见 §8。

---

## 7. 编译自查（未跑 Gradle，按要求）

方法：`javac`（JDK 21，`C:\Program Files\Java\jdk-21`）+ 手工 classpath：

- MC：`E:\misc\dimblend-craft\build\neoForm\neoFormJoined1.21.1-20240808.144430\steps\recompile\outputs.jar`
- NeoForge：`neoforge-21.1.249-universal.jar` / `-userdev.jar`（Gradle 缓存）
- Create `6.0.10-281`、Ponder `1.0.82`（**catnip 被 shade 在 Ponder jar 内**，无需单独依赖）、
  Flywheel `1.0.6`、Registrate `1.3.0+67`、Architectury `13.0.8`
- Sable `libs/sable-neoforge-1.21.1-2.0.5_cui-modded.jar` + `sable-companion-common-1.21.1-1.6.0.jar`
- sponge-mixin `0.15.2`、mixinextras `0.5.3`、gson/guava/joml/fastutil/datafixerupper/bus/loader/asm
- 其余 `dimblend-experience` 类复用 `E:\misc\dimblend-experience\build\classes\java\main`（旧构建产物）

结果：

| 目标 | 结果 |
|---|---|
| `DrainEndpointRecovery` + `ItemDrainPipeRefill` + `OpenEndedPipeSableOutput` + 3 个新 mixin + `PipeConnectionSableSourceMixin`（为了 `SourceAccessor`） | **EXIT=0，0 error** |
| `DrainEndpointRecoveryTest` + 既有 `ItemDrainPipeRefillTest` | **EXIT=0**，并用 `junit-platform-launcher` 手写 runner 实跑：**7/7 通过** |
| `ItemDrainPipeRefillGameTests`（含 4 条新用例） | **EXIT=0** |
| `ItemDrainNetherEvaporationSableGameTests`（含路径 3 新用例） | **EXIT=0**（为绕开旧构建产物里缺失的两个**未改动**类 `GameTestBiomes` / `ItemDrainNetherEvaporation`，在 `build/tmp-diag/stubs` 放了同签名桩；桩只在自查 classpath 里，不进仓库） |

收尾复核（同一命令重跑一遍、`classes`/`test-classes` 重新编译）：

- 主源码 6 个文件（`DrainEndpointRecovery`、`ItemDrainPipeRefill`、`OpenEndedPipeSableOutput`、
  `PipeConnectionSourceRebindMixin`、`OpenEndedPipeSableOutputPosMixin`、`PipeConnectionSableSourceMixin`）
  → **MAIN EXIT=0 errors=0**；
- 两个单测类 + `MiniJUnitRunner` → **TEST EXIT=0 errors=0**，实跑 **`TESTS=7/7 FAILED=0`**
  （3 containers / 7 tests，333 ms）。

> classpath 里 `E:/misc/dimblend-experience/build/classes/java/main` 只用来提供**未改动**的既有类
> （`Config`、`PipeConnectionSableSourceMixin$SourceAccessor` 等）；本轮改动的类全部从源码重新编译。
> 运行时另需 `commons-lang3-3.14.0`、`authlib-6.0.54`、`brigadier-1.3.10`、`logging-1.2.7` 与
> 非 native 的 `netty-*.jar`，单测另需 `junit-jupiter-5.11.4` / `junit-platform-1.11.4` /
> `opentest4j-1.3.0` / `apiguardian-api-1.1.2`。

未做的：`./gradlew :dimblend-experience:test`、`runGameTestServer`、启动冒烟。

### 7.1 复审批次（F1 + F2 + F3）追加校验（2026-12-12）

同样只用 `javac` + 手写 JUnit runner，**未跑 Gradle**：

| 目标 | 结果 |
|---|---|
| `PipeConnectionSourceRebindMixin`、`OpenEndedPipeSableOutputPosMixin`、`OpenEndFluidHandlerSableOutputPosMixin`、`OpenEndedPipeSableAccess`、`OpenEndedPipeSableOutput`、`SableWorldPosition`、`PipeConnectionSableSourceMixin`、`DimBlendMixinPlugin`、`ItemDrainNetherEvaporationSableGameTests` | **EXIT=0，0 error** |
| `VoidscapeGerminator` + `GerminatorPulsePayload` | **EXIT=0，0 error** |
| `VoidscapeGerminatorTest` + `TestSourceTree` | **EXIT=0**；`junit-platform-launcher` 实跑 **8/8 通过**（含新增 `cooldownFiresOnTheExactOneHundredSixtiethTick` 与改写后的 `sweptVolumeIsTheWholeNineCubeIncludingTheMachine`） |

> 自查 classpath 里 `E:/misc/dimblend-experience/build/classes/java/main`、`E:/misc/dimblend/build/classes/java/main`
> 来自旧检出的构建产物，缺少本批次新类；为编译 `ItemDrainNetherEvaporationSableGameTests`，在
> `build/tmp-audit/stubs` 放了 `GameTestBiomes` / `ItemDrainNetherEvaporation` / `ItemDrainPipeRefill`
> 三个**同签名桩**（桩只在自查 classpath 里，不进仓库、不影响交付）。

字节码复核（`javap -p -c`，Create `6.0.10-281`）：

- `PipeConnection#manageFlows(Level;BlockPos;FluidStack;Predicate;)Z` 返回 **boolean**；`GETFIELD network`
  恰两处——偏移 1（`ordinal = 0`）与偏移 427（`ordinal = 1`），后者后接 `Optional.get()`@430 /
  `checkcast FluidNetwork`@433 / `invokevirtual FluidNetwork.tick()`@436；
- `OpenEndedPipe`：`Level#isLoaded` 恰 2 处（`removeFluidFromSpace(Z)`、`provideFluidToSpace(FluidStack;Z)`）；
- `OpenEndedPipe$OpenEndFluidHandler`：`Level#isLoaded` 恰 2 处（`fill`、`drainInner`），`this$0` 为 `final`。

未验证：mixin 应用期（`@Shadow` 是否能定位 `network` / `this$0`、`implements` 接口是否能顺利并入
`OpenEndedPipe`）与 GameTest 实跑——必须启动一次/跑 `runGameTestServer` 才算验证完（见 §9）。

---

## 8. 风险与回退

1. **注入点用「字段读 + ordinal」而不是 `method="*"`**：路径 3 的两个 `@Redirect` 都逐方法点名，
   各自 `require = 2, allow = 2` 钉死该类恰好两处 `Level#isLoaded(BlockPos)`；路径 2 的 `@Inject`
   钉在 `network` 的**第二次** `GETFIELD`（`ordinal = 1`）。Create 版本漂移（方法改名/重载、
   字段多读一次）会**启动期直接报错**而不是静默半修；升级 Create 时先 `javap -c` 复核。
2. **`@Shadow private BlockPos pos;` / `@Shadow private Optional<FluidNetwork> network;`**：
   Create 里这些是 private/包级实例字段（非 static），符合 mixin 纪律；字段改名会在 mixin 应用期报错。
3. **`@Shadow @Final private OpenEndedPipe this$0;`**（内层 handler）：`this$0` 是编译器生成的
   `final` 合成字段，`remap = false` 下按字面名定位；只读不写。若 Create 把内层改成静态嵌套类
   （字段消失），mixin 应用期报错——正好暴露结构变化。
4. **`implements OpenEndedPipeSableAccess`**：外层 mixin 把鸭子接口并入 `OpenEndedPipe`；内层 handler
   靠 `(OpenEndedPipeSableAccess) this$0` 调同一份判定。两条 mixin 必须**同门控**
   （§5.2），只应用一条就会 `ClassCastException`。
5. **`@Accessor("side")` 而非 shadow 公开字段**：`PipeConnection.side` 是 `public`，公开字段
   shadow 容易触发可见性校验，故走 accessor（与既有 `SourceAccessor` 同型）。
6. **路径 2 的重建会让网络重新 `reset()`（2 tick settle）**：端点换代本就是“路由失效”的语义，
   与 Create 自身 `reset()` 代价相同；只在实例变化时发生一次。
7. **路径 1 的自愈会在“泵停机 + 池子有空位 + 端点已是能力方块”时各面各触发一次
   `propagateChangedPipe`**：该调用在泵停机时不布压（`getSpeed()==0` 直接返回），只有清压力的副作用，
   一次性（连接对象不变就不再触发）。
8. **回退**：三条路径彼此独立，可单独回退——删对应 mixin 的 JSON 条目即恢复旧行为（路径 1 的
   `recoverStaleEndpoints` 改动需回退 `ItemDrainPipeRefill` 文件）。
9. **未使用的 `FluidNetworkTargetsAccess.java`**：核对源码后确认“网络 targets 掉项”不成立
   （`targets` 只增不删），实现已无任何引用。这是**上一轮新增的未跟踪文件**，已判定过时，
   **请集成方直接删除**（清理清单见 §10）。

## 9. 待实机确认

- `runGameTestServer -PwithCdg` 跑 `pipe_refill_network` / `item_drain_pipe_refill_sable` 两个 batch；
- 手动走一遍：泵 + 分液池（侧面/下方/上方三种接法）→ 断泵再开 → 拆掉分液池再放回 → 均应在
  1 秒内恢复补水；
- Sable 载具：车上开口管抽世界水源 → 开走 → 应继续抽新位置的水（`getOutputPos()` 跟随）。

## 10. 未跟踪文件 / 改动文件（清理清单）

以下文件均为新增、`git status` 里未跟踪（`??`）；除第 9 项外都属交付内容，需随修复一起提交：

1. `src/main/java/dimblend/experience/compat/create/DrainEndpointRecovery.java` — 交付
2. `src/main/java/dimblend/experience/compat/create/OpenEndedPipeSableOutput.java` — 交付
3. `src/main/java/dimblend/experience/compat/create/OpenEndedPipeSableAccess.java` — 交付（鸭子接口，
   必须留在 `compat.create`，不能挪进 `mixin.*`）
4. `src/main/java/dimblend/experience/mixin/compat/create/PipeConnectionSourceRebindMixin.java` — 交付
5. `src/main/java/dimblend/experience/mixin/compat/create/OpenEndedPipeSableOutputPosMixin.java` — 交付
6. `src/main/java/dimblend/experience/mixin/compat/create/OpenEndFluidHandlerSableOutputPosMixin.java` — 交付
7. `src/test/java/dimblend/experience/compat/create/DrainEndpointRecoveryTest.java` — 交付
8. `docs/fix-item-drain-pipe-refill-2026-12-12.md` — 本报告
9. `src/main/java/dimblend/experience/mixin/compat/create/FluidNetworkTargetsAccess.java` — **过时，待删**
   （无引用、`targets` 只增不删，对应修复路径不存在；未登记进 `mixins.json`，删掉即可，不影响编译）

改动（`M`）而非新增的文件：`dimblend_experience.mixins.json`、`DimBlendMixinPlugin.java`、
`ItemDrainPipeRefill.java`、`ItemDrainPipeRefillGameTests.java`、`ItemDrainNetherEvaporationSableGameTests.java`；
`dimblend` 模块侧同样是未跟踪：`VoidscapeGerminator.java`、`VoidscapeGerminatorTest.java`、
`GerminatorBlockEntityMixin.java`、`mixin/DimBlendMixinPlugin.java`、`compat/sable/TipsyMotionSickness.java`。
`build/tmp-audit/**`（`cp.txt`、`MiniRunner.java`、`stubs/`、`classes-*`、`*.txt` 字节码转储）只是自查工具物，
在 gitignore 的 `build/` 下，不是交付内容，可随时删。
