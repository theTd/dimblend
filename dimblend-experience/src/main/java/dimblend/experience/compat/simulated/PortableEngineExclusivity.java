package dimblend.experience.compat.simulated;

import dimblend.experience.advancement.DblAdvancementTriggers;

import dimblend.experience.Config;
import dimblend.experience.DimBlend;
import dimblend.experience.compat.create.KineticComponentScan;
import dimblend.experience.compat.sable.SableWorldPosition;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Clearable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * F2 simulated 便携引擎同 Create 动力网络互斥：一个连通的动力网络里最多一台，
 * 且<b>网络里出现物理转向架时整网的便携引擎全毁</b>。
 *
 * <p>目标 16 色 {@code simulated:<color>_portable_engine} 全算同类（以注册表名
 * {@code simulated} 命名空间 + {@code _portable_engine} 后缀识别，无编译依赖；
 * 裸 {@code simulated:portable_engine} 是 BlockEntityType id、不是方块）。</p>
 *
 * <p>物理转向架（用户锁定口径：{@code 便携式引擎 所在网络不能有任何 物理转向架
 * 否则破坏自身并掉落}）按注册表名 {@code simurail:physics_bogey} 识别——它是唯一
 * {@code 物理转向架} 方块 id（{@code inverted} 是方块状态、样式/轨距是同一方块的选项），
 * 同样不引编译依赖（simurail 是可选依赖）。{@code PhysicsBogeyBlock} 是
 * {@code HorizontalKineticBlock}、BE 是 {@code KineticBlockEntity}，轴面沿
 * {@code HORIZONTAL_FACING} 轴（{@code hasShaftTowards = dir.getAxis() == facing.getAxis()}），
 * 传动杆/齿轮按 Create 规则接得上，{@link KineticComponentScan} 天然穿过它。</p>
 *
 * <p><b>“同网”按连通判，与转速无关</b>（用户拍板：网络不必转起来，零转速也照毁）。
 * Create 的 {@code KineticNetwork} 只在转起来后才存在，故不用 network id，改由
 * {@link KineticComponentScan} 按 Create 连接规则广搜连通分量；通电离合器等分轴隔断的两侧
 * 不算同网（静置语义见该类注释）。</p>
 *
 * <p>三条结算规则，都在服务端 tick 末执行、一律按 loot 掉落、无豁免：</p>
 * <ol>
 * <li><b>物理转向架在场（新需求，优先于下面两条）</b>：分量内只要有一个
 * {@code simurail:physics_bogey}，该分量里<b>所有</b>便携引擎（含只有一台、含放置前就在的
 * 老引擎）一次全毁。</li>
 * <li>实体放置（{@code EntityPlaceEvent}：玩家、机械手 FakePlayer 等）：新放引擎所在
 * 分量内已有其他引擎 → 新放的这台自毁（后来者让位）。按方块查连通、不依赖新 BE 是否已
 * 接入网络，故机械手在 BE tick 期间放置（新 BE 下一 tick 才首 tick）同样当拍判定。</li>
 * <li>任何动力块（重新）接入（{@code PortableEngineAttachMixin} 挂
 * {@code RotationPropagator.handleAdded}）：只标记该维度有变动；tick 末从该维度已加载的
 * 每台引擎出发扫连通分量，N≥2 台则随机留 1 台、其余全毁（机率均等、一次收敛）。
 * 覆盖：用传动杆/齿轮/皮带/链传动把两边接起来、离合器/变速箱红石切换、蓝图炮/装置解体/
 * 指令等不发放置事件的写入、区块加载（存量违规读档即收敛）、引擎起转（起转也会
 * {@code attachKinetics}）。</li>
 * </ol>
 *
 * <p>{@code level.random} 只用于规则 3 的“随机留一台”；规则 1、2 是全毁/定点击杀，不掷骰。</p>
 *
 * <p>不做轮询（已砍，不要加回来）：只在有动力块接入的那一 tick 结算。维度内已加载引擎为空时
 * 连扫描都跳过；<b>“不足 2 台跳过”已删</b>——单台引擎接上物理转向架照样要自毁，那是规则 1
 * 的单引擎分支。开关关闭期间放置登记直接丢弃，维度变动标记保留，重新打开后的第一个 tick
 * 补结算。</p>
 *
 * <p>延迟到 tick 末的原因：接入钩子处 Create 的传播尚未跑完；在 BE tick 内同步拆引擎，
 * 引擎 tick 余下逻辑的 {@code setBlock(LIT)} 会把刚拆掉的方块写回来。
 * tick 末两问题都不存在。</p>
 *
 * <p>掉落要投到世界坐标：引擎可能在 Sable 载具（子层级）的 plot 存储区里，那里的
 * {@code destroyBlock} 会把掉落物撒在玩家够不到的 plot 坐标上（车在跑，方块在远处存储区）。
 * {@link #destroyPortableEngine} 按 {@link SableWorldPosition#projectBlock} 投影后再生成
 * 掉落物与破坏粒子，口径同 {@code SableLavaMelt#meltBlock}；普通世界坐标投影为恒等，
 * 直接走 {@code destroyBlock(pos, true)} 的原版路径（loot 掉落、统计、方块移除回调齐全）。</p>
 *
 * <p><b>投影路径的燃料不能丢</b>：便携引擎的 loot 表只有引擎本体，燃料由
 * {@code PortableEngineBlock#onRemove} 从 {@code inventory} 槽 0 丢在方块自身坐标上；
 * 而 BE 是 {@code Clearable} 但不是 {@code Container}，{@code Clearable.tryClear} 会把
 * 燃料直接抹掉。所以投影路径先用 {@link PortableEngineFuelDrop} 把内容物取进掉落表、
 * 再清空、再移除方块，最后把「loot + 燃料」一起 {@code popResource} 到投影位置
 * （详见 {@link #destroyPortableEngine}）。</p>
 *
 * <p>本类是常驻事件订阅者，方法签名不得出现 Create / Simurail 类型（可选依赖缺席时 FML
 * 反射扫描会 {@code NoClassDefFoundError}）；Create 相关逻辑全部在
 * {@link KineticComponentScan}，两个 mod 的方块都只按注册表 id 字面量识别。
 * {@link SableWorldPosition} 是本模组自己的类，内部有 {@code ModList.isLoaded("sable")}
 * 守卫（Sable 缺席时原样返回），可以安全引用。</p>
 */
@EventBusSubscriber(modid = DimBlend.MODID)
public final class PortableEngineExclusivity {

    /**
     * 是否同类引擎注册名（纯函数，单测口径）：simulated 命名空间 +
     * _portable_engine 后缀（16 色全中；裸 portable_engine、
     * physics_assembler、engine_assembly 都不中）。
     */
    public static boolean isPortableEngineId(String namespace, String path) {
        return MODID.equals(namespace) && path.endsWith(SUFFIX);
    }

    /**
     * 是否同类引擎方块：simulated 命名空间 + _portable_engine 后缀（16 色全中，
     * physics_assembler 等其他 simulated 方块不中）。
     */
    public static boolean isPortableEngine(BlockState state) {
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return key != null && isPortableEngineId(key.getNamespace(), key.getPath());
    }

    /**
     * 是否物理转向架注册名（纯函数，单测口径）：{@code simurail:physics_bogey} 是唯一
     * “物理转向架”方块（{@code inverted} 只是方块状态；样式/轨距是同一方块的选项）。
     * 其他 simurail 方块（车钩等）与其他命名空间的同名路径都不中。
     */
    public static boolean isPhysicsBogeyId(String namespace, String path) {
        return SIMURAIL_MODID.equals(namespace) && PHYSICS_BOGEY_PATH.equals(path);
    }

    /** 是否物理转向架方块：只按注册表 id 判，不引 simurail 编译依赖。 */
    public static boolean isPhysicsBogey(BlockState state) {
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return key != null && isPhysicsBogeyId(key.getNamespace(), key.getPath());
    }

    /** 8 秒轮询间隔（tick）。轮询已砍：仅保留常量供文档/测试引用，不得用于调度。 */
    public static final int INTERVAL_TICKS = 160;

    /**
     * 同网 N 台引擎中要拆掉的那些：除 {@code survivorIndex} 外全部（纯函数，单测口径）。
     * 不足 2 台返回空表。结算时 {@code survivorIndex} 取均匀随机。
     */
    public static <T> List<T> victimsKeepingOne(List<T> engines, int survivorIndex) {
        if (engines.size() < 2) {
            return List.of();
        }
        List<T> victims = new ArrayList<>(engines);
        victims.remove(survivorIndex);
        return victims;
    }

    /**
     * 一个连通分量最终要拆的引擎（纯函数，单测口径）。
     *
     * <ul>
     * <li>分量为空 → 空表；</li>
     * <li>分量里有物理转向架 {@code hasPhysicsBogey} → <b>整分量全拆</b>（一台也拆，不考虑
     * 幸存者——用户口径“所在网络不能有任何物理转向架”）；</li>
     * <li>否则 → 随机留一台，其余全拆（{@link #victimsKeepingOne}）。</li>
     * </ul>
     */
    public static <T> List<T> victimsForComponent(List<T> engines, boolean hasPhysicsBogey, int survivorIndex) {
        if (engines.isEmpty()) {
            return List.of();
        }
        if (hasPhysicsBogey) {
            return List.copyOf(engines);
        }
        return victimsKeepingOne(engines, survivorIndex);
    }

    private static final String MODID = "simulated";
    private static final String SUFFIX = "_portable_engine";
    private static final String SIMURAIL_MODID = "simurail";
    private static final String PHYSICS_BOGEY_PATH = "physics_bogey";

    private PortableEngineExclusivity() {
    }

    private record PendingPlacement(ServerLevel level, BlockPos pos) {
    }

    /** 实体放置登记，tick 末按“后来者让位 / 物理转向架全毁”结算。 */
    private static final List<PendingPlacement> PENDING_PLACEMENTS = new ArrayList<>();

    /** 本 tick 有动力块接入（或放下物理转向架）的维度，tick 末按“随机留一台 / 全毁”结算。 */
    private static final Set<ServerLevel> DIRTY_LEVELS = new LinkedHashSet<>();

    /**
     * 各维度已加载引擎位置（接入钩子登记，结算时惰性剔除已卸载/已拆除的）。
     * 只用作扫描起点，不是判定依据本身。
     */
    private static final Map<ServerLevel, Set<BlockPos>> LOADED_ENGINES = new HashMap<>();

    @SubscribeEvent
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!ModList.get().isLoaded(MODID) || !ModList.get().isLoaded("create")) {
            return;
        }
        BlockState state = event.getBlockSnapshot().getCurrentState();
        if (isPortableEngine(state)) {
            if (event.getLevel() instanceof ServerLevel level) {
                PENDING_PLACEMENTS.add(new PendingPlacement(level, event.getPos().immutable()));
            }
            return;
        }
        if (isPhysicsBogey(state) && event.getLevel() instanceof ServerLevel level) {
            // 双保险：转向架自己也会 attachKinetics 走 onKineticAttached；机械手/蓝图等
            // 不发放置事件的路径靠那一条，这里只管有实体放置者的情况。
            DIRTY_LEVELS.add(level);
        }
    }

    /**
     * 动力块（重新）接入时调用（{@code PortableEngineAttachMixin}，Create
     * {@code RotationPropagator.handleAdded} HEAD）：只登记，不扫描、不拆。
     * 开关不在此判——关闭期间照常登记，重新打开后补结算。
     */
    public static void onKineticAttached(Level level, BlockPos pos, BlockState state) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        DIRTY_LEVELS.add(serverLevel);
        if (isPortableEngine(state)) {
            LOADED_ENGINES.computeIfAbsent(serverLevel, key -> new HashSet<>()).add(pos.immutable());
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (PENDING_PLACEMENTS.isEmpty() && DIRTY_LEVELS.isEmpty()) {
            return;
        }
        if (!Config.PORTABLE_ENGINE_EXCLUSIVITY.get()) {
            PENDING_PLACEMENTS.clear();
            return;
        }
        // 先结算放置（含“新引擎所在的网里有物理转向架 → 整网全毁”），再结算维度变动
        // （随机留一 / 整网全毁）：同一台新引擎两条都会命中时，放置规则先把它拆掉，
        // 随机规则就不会误拆老引擎。
        if (!PENDING_PLACEMENTS.isEmpty()) {
            List<PendingPlacement> placements = List.copyOf(PENDING_PLACEMENTS);
            PENDING_PLACEMENTS.clear();
            for (PendingPlacement placement : placements) {
                settlePlacement(placement.level(), placement.pos());
            }
        }
        if (!DIRTY_LEVELS.isEmpty()) {
            List<ServerLevel> levels = List.copyOf(DIRTY_LEVELS);
            DIRTY_LEVELS.clear();
            for (ServerLevel level : levels) {
                settleLevel(level);
            }
        }
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            // 关服/维度卸载：不留旧 ServerLevel 引用（单人存档退出再进同一 JVM）
            PENDING_PLACEMENTS.removeIf(placement -> placement.level() == level);
            DIRTY_LEVELS.remove(level);
            LOADED_ENGINES.remove(level);
        }
    }

    /**
     * 实体放置结算：新引擎所在分量里有物理转向架 → 整分量引擎全毁；否则“后来者让位”。
     *
     * <p>有转向架这一支必须拆<b>整个</b> {@code matched}，不能只拆新放的这台：老引擎同样
     * 违反“所在网络不能有任何物理转向架”，而且它们不会自己再触发一次结算（它们的 BE 没有
     * 重新接入）。</p>
     */
    private static void settlePlacement(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos) || !isPortableEngine(level.getBlockState(pos))) {
            return; // 已被其他监听取消或替换
        }
        LOADED_ENGINES.computeIfAbsent(level, key -> new HashSet<>()).add(pos);
        KineticComponentScan.ScanResult result = KineticComponentScan.scanComponent(
                level, pos, new HashSet<>(),
                PortableEngineExclusivity::isPortableEngine, PortableEngineExclusivity::isPhysicsBogey);
        if (result.hasForbidden()) {
            for (BlockPos victim : victimsForComponent(result.matched(), true, 0)) {
                destroyTrackedEngine(level, victim);
            }
            return;
        }
        if (result.matched().size() >= 2) {
            destroyTrackedEngine(level, pos);
        }
    }

    private static void settleLevel(ServerLevel level) {
        Set<BlockPos> tracked = LOADED_ENGINES.get(level);
        if (tracked == null) {
            return;
        }
        tracked.removeIf(pos -> !level.isLoaded(pos) || !isPortableEngine(level.getBlockState(pos)));
        if (tracked.isEmpty()) {
            LOADED_ENGINES.remove(level);
            return;
        }
        // 不再“不足 2 台跳过”：单台引擎接上物理转向架同样要自毁（规则 1 的单引擎分支）
        Set<BlockPos> visited = new HashSet<>();
        for (BlockPos start : List.copyOf(tracked)) {
            KineticComponentScan.ScanResult result = KineticComponentScan.scanComponent(
                    level, start, visited,
                    PortableEngineExclusivity::isPortableEngine, PortableEngineExclusivity::isPhysicsBogey);
            if (result.matched().isEmpty()) {
                continue; // 起点已在本轮别的分量里扫过
            }
            int survivorIndex = level.random.nextInt(result.matched().size());
            for (BlockPos victim : victimsForComponent(result.matched(), result.hasForbidden(), survivorIndex)) {
                destroyTrackedEngine(level, victim);
            }
        }
    }

    /** 拆除单台引擎并按成就口径记账；位置可能已被别的规则/玩家先拆，重读状态复核。 */
    private static void destroyTrackedEngine(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos) || !isPortableEngine(level.getBlockState(pos))) {
            return;
        }
        if (destroyPortableEngine(level, pos)) {
            DblAdvancementTriggers.onPortableEngineDestroyed(level, pos);
        }
    }

    /**
     * 拆一台便携引擎。普通世界坐标直接走原版 {@code destroyBlock(pos, true)}（loot 掉落、
     * 粒子、统计全套）。
     *
     * <p>Sable 载具上的引擎在 plot 存储区（同一 {@code ServerLevel} 的远处真实区块）：
     * 原版 {@code destroyBlock} 会把掉落物与破坏粒子全撒在 plot 坐标上——车在跑、方块在
     * 存储区，玩家永远捡不到。故投影到世界坐标后手工发放：掉落按方块自身 loot 规则
     * （口径同 {@code SableLavaMelt#meltBlock}），容器/可清空 BE 的内容物先取出（或清空）
     * 再移除方块，避免 {@code onRemove} 把内容物喷在原地存储区。</p>
     *
     * <p>{@code SableWorldPosition.projectBlock} 不在子层级内时原样返回（Sable 缺席同样
     * 原样返回），所以 {@code worldPos.equals(pos)} 精确等价于“普通世界方块”。</p>
     *
     * @return 方块是否真的被移除
     */
    private static boolean destroyPortableEngine(ServerLevel level, BlockPos pos) {
        BlockPos worldPos = SableWorldPosition.projectBlock(level, pos);
        if (worldPos.equals(pos)) {
            return level.destroyBlock(pos, true);
        }
        BlockState state = level.getBlockState(pos);
        BlockEntity blockEntity = level.getBlockEntity(pos);
        // 掉落 = 方块自身 loot（便携引擎的表里只有引擎本体）+ 物品容器内容物（燃料）。
        // 内容物必须在这里「先取走」：BE 是 Clearable 但不是 Container（单槽燃料在
        // public inventory 字段里，见 PortableEngineFuelDrop），下面的 tryClear 会把它
        // 直接抹掉；而 PortableEngineBlock#onRemove 的燃料掉落只会落在 pos —— 也就是
        // plot 存储格，玩家够不到。取走之后再清空，onRemove 看不到内容物就不会重复丢。
        List<ItemStack> drops = PortableEngineFuelDrop.withInventoryDrops(
                Block.getDrops(state, level, pos, blockEntity),
                PortableEngineFuelDrop.takeStacks(
                        PortableEngineFuelDrop.itemContainerOf(blockEntity)));
        Clearable.tryClear(blockEntity);
        // 先移除方块，成功后才生成掉落/粒子：setBlock 失败时不能凭空掉东西
        // （removeBlock(pos,false) 等价于 setBlock(pos, fluidState.createLegacyBlock(), 3)，
        // 便携引擎无流体，即 setBlock(pos, AIR, 3)）。
        boolean removed = level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        if (removed) {
            // 破坏粒子/音效播世界侧投影位置：播在 plot 存储格玩家看不见
            level.levelEvent(null, net.minecraft.world.level.block.LevelEvent.PARTICLES_DESTROY_BLOCK,
                    worldPos, Block.getId(state));
            for (ItemStack drop : drops) {
                if (!drop.isEmpty()) {
                    Block.popResource(level, worldPos, drop);
                }
            }
        }
        return removed;
    }
}
