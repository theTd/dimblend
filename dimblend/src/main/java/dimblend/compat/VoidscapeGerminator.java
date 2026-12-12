package dimblend.compat;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Voidscape 催熟机（{@code voidscape:machine_germinator}）的服务端改造：把原版
 * 「随机挑 ≤6 个空位、给上方放虚空果 / 打骨粉」换成<b>代码层面的强制催熟</b>
 * ——对 9x9x9 立方体内每一格真正带随机刻的方块各派一次 {@code randomTick}。
 *
 * <p><b>用户口径（逐条锁定）。</b></p>
 * <ul>
 *   <li><b>零过滤</b>：范围内所有 {@code state.isRandomlyTicking()} 为真的方块都算目标，
 *       不再要求 {@code above().isAir()}——矿脉、虚空晶矿、作物、草方块一视同仁。</li>
 *   <li><b>全维度统一</b>：虚空维度里也走随机刻这条路。原版的「虚空果分支」（
 *       {@code LevelUtil.isInVoidDimension} 为真时改为给上方放 Ethereal Fruit）整段废弃，
 *       所以虚空区域不再长果、只吃随机刻。</li>
 *   <li><b>成本与冷却</b>：每次 10 mB 虚空晶液（{@code voidscape:voidic}），冷却 160 tick（8 s）；
 *       红石信号照旧停机；<b>范围内一格目标都没有也算一次施加</b>（照样扣液、照样进冷却、照样发脉冲）。</li>
 *   <li><b>视觉与成就</b>：推动 {@code GERMINATOR_TRIGGER} 成就，并给 32 格内玩家发
 *       {@link GerminatorPulsePayload}，客户端据此画绿色范围框 1 s。</li>
 * </ul>
 *
 * <p><b>为什么逻辑不写在 mixin 里。</b>AGENTS.md 规定 {@code dimblend.mixin.*} 只放 mixin 类，
 * 且 mixin 类成员一律 private；{@code GerminatorBlockEntity.tick} 还是 <b>static</b>
 * 方法，静态回调里拿不到 {@code @Shadow} 的实例字段。于是 mixin 只做「整段接管」
 * （{@code @Inject} HEAD + {@code cancel}），真正的实现放在这里，字段按
 * {@link dimblend.compat.VoidscapeCollectorCopy} 同款反射句柄读取。</p>
 *
 * <p><b>为什么用反射而不是 @Shadow。</b>{@code dimblend/build.gradle} 里 Voidscape 只有
 * {@code localRuntime}，编译期看不到 {@code tamaized.voidscape.*}；{@code fluids} 虽是标准
 * {@link FluidTank}，但 {@code tick} 是静态的，实例字段仍需一个活对象才能读。反射句柄只在首次
 * 调用解析一次并缓存，之后每 tick 只做一次 {@code Field.getInt}。</p>
 */
public final class VoidscapeGerminator {

    /** 施加半径：{@code pos +/- RADIUS}，即 9x9x9 = 729 格的完整立方体（中心块也在扫描范围内）。 */
    public static final int RADIUS = 4;

    /** 每次施加消耗的虚空晶液（mB）。这个量由机器的 {@link FluidTank} 谓词保证只可能是虚空晶液。 */
    public static final int COST_MB = 10;

    /** 冷却：8 s = 160 tick。 */
    public static final int COOLDOWN_TICKS = 160;

    /** 脉冲包与客户端绿框的半径（格）。 */
    public static final double PULSE_RADIUS = 32.0D;

    private static volatile Handles cachedHandles;
    private static volatile boolean handlesResolved;

    private VoidscapeGerminator() {
    }

    /**
     * 9x9x9 立方体的成员判定：三轴都在 {@code +/-RADIUS} 闭区间内，<b>含中心块</b>，共 729 格。
     *
     * <p>中心那格不再排除：机器自己 {@code isRandomlyTicking() == false}（催熟机的方块状态不参与
     * 随机刻），扫到它也只是读一次状态就跳过，体积口径按用户锁定的“整 9x9x9”走。</p>
     *
     * <p>抽成纯函数是为了让 {@code VoidscapeGerminatorTest} 能直接钉死「零过滤的体积」：
     * 729 格、三轴闭区间、含中心。生产循环也走这里，测试钉的就是真实实现。</p>
     */
    public static boolean isSwept(int dx, int dy, int dz) {
        return Math.abs(dx) <= RADIUS
                && Math.abs(dy) <= RADIUS
                && Math.abs(dz) <= RADIUS;
    }

    /**
     * 冷却推进一拍：返回写回 {@code processTick} 的新值。
     *
     * <p>抽成纯函数是为了让单测能<b>逐拍</b>验证“施加 → 160 → 连续 159 拍等待 → 第 160 拍
     * 到 0 并当拍立即施加”这个精确周期（{@code processTick} 只在 {@code > 0} 时递减，所以
     * 两拍实际推进的间隔是 160 而不是 161）。</p>
     */
    static int decrementCooldown(int processTick) {
        return processTick > 0 ? processTick - 1 : 0;
    }

    /**
     * 接管 {@code GerminatorBlockEntity.tick} 的全部行为。原版逻辑一行都不再执行，
     * 所以本方法必须自成闭环：红石门控、冷却、扣液、施加、成就、脉冲。
     */
    public static void tick(Level level, BlockPos pos, BlockEntity be) {
        if (!(level instanceof ServerLevel server)) {
            return;
        }
        // 红石停机与原版一致，且在冷却之前：拉杆一上电就完全不动，冷却也冻结。
        if (level.hasNeighborSignal(pos)) {
            return;
        }
        Handles handles = handles();
        if (handles == null || !handles.germinatorClass().isInstance(be)) {
            return;
        }
        int processTick = handles.readProcessTick(be);
        if (processTick > 0) {
            // 冷却按拍递减并立刻落盘：旧写法（写 processTick-1 后直接 return、从不 setChanged）
            // 既让周期变成 161 拍，也会在存盘/重载时丢掉倒计时进度。
            int remaining = decrementCooldown(processTick);
            handles.writeProcessTick(be, remaining);
            be.setChanged();
            if (remaining > 0) {
                return;
            }
            // remaining == 0：本拍就是第 160 拍，直接落到下面的施加逻辑。
        }
        FluidTank tank = handles.readTank(be);
        if (tank == null) {
            return;
        }
        // 先 SIMULATE 探底再 EXECUTE：液不足时一滴都不许少，也不许进冷却。
        if (tank.drain(COST_MB, IFluidHandler.FluidAction.SIMULATE).getAmount() < COST_MB) {
            return;
        }
        tank.drain(COST_MB, IFluidHandler.FluidAction.EXECUTE);
        handles.writeProcessTick(be, COOLDOWN_TICKS);
        be.setChanged();

        // 以下三件事与「范围内有没有目标」无关：扣完液就是一次完整的施加。
        sweepRandomTicks(server, pos);
        fireAdvancement(server, pos, handles);
        PacketDistributor.sendToPlayersNear(
                server,
                null,
                pos.getX() + 0.5D,
                pos.getY() + 0.5D,
                pos.getZ() + 0.5D,
                PULSE_RADIUS,
                new GerminatorPulsePayload(pos.immutable()));
    }

    /**
     * 对立方体内每个 {@code isRandomlyTicking()} 的方块派一次随机刻。
     *
     * <p>逐格 {@code getBlockState} 读的是实时状态：前一次的随机刻可能已经让旁边那格
     * （比如同一根甘蔗/藤蔓）变了状态，这里跟着看最新值，不预筛快照。</p>
     *
     * <p>未加载区块直接跳过（{@code Level#isLoaded}），绝不为了一台机器强行拉区块。</p>
     */
    private static void sweepRandomTicks(ServerLevel level, BlockPos origin) {
        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dy = -RADIUS; dy <= RADIUS; dy++) {
                for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                    if (!isSwept(dx, dy, dz)) {
                        continue;
                    }
                    BlockPos target = origin.offset(dx, dy, dz);
                    if (!level.isLoaded(target)) {
                        continue;
                    }
                    BlockState state = level.getBlockState(target);
                    if (!state.isRandomlyTicking()) {
                        continue;
                    }
                    state.randomTick(level, target, level.getRandom());
                }
            }
        }
    }

    /**
     * 原版只在「真催到了东西」时推成就；改造后固定推给范围内所有非旁观玩家
     * （{@code GERMINATOR_TRIGGER} 走 Voidscape 自己的 {@code GenericAdvancementTrigger}）。
     *
     * <p>Voidscape 不在编译期，所以三件东西全走反射：静态字段 {@code advancementTriggers}（
     * 由 Voidscape 的注册阶段注入）、它的 {@code GERMINATOR_TRIGGER} {@link Supplier}、
     * 以及 {@code trigger(ServerPlayer)}。任一环缺失（未注入、类被裁剪、注册表未就绪）
     * 都只是跳过成就，绝不让机器 tick 抛异常。</p>
     */
    private static void fireAdvancement(ServerLevel level, BlockPos pos, Handles handles) {
        Advancement advancement = handles.advancement();
        if (advancement == null) {
            return;
        }
        Object trigger;
        try {
            Object triggers = advancement.holder().get(null);
            if (triggers == null) {
                return;
            }
            if (!(advancement.supplier().get(triggers) instanceof Supplier<?> supplier)) {
                return;
            }
            trigger = supplier.get();
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return;
        }
        if (trigger == null) {
            return;
        }
        // 与原版同一个 AABB：这次改造把 4 格膨胀正好解释成 9x9x9 的影响体积。
        AABB area = new AABB(pos).inflate(RADIUS);
        List<ServerPlayer> players =
                level.getEntities(EntityTypeTest.forClass(ServerPlayer.class), area, EntitySelector.NO_SPECTATORS);
        for (ServerPlayer player : players) {
            try {
                advancement.trigger().invoke(trigger, player);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // 单个玩家推不动（离线/进度表锁）不影响其他人，也不影响机器。
            }
        }
    }

    private static Handles handles() {
        if (handlesResolved) {
            return cachedHandles;
        }
        synchronized (VoidscapeGerminator.class) {
            if (handlesResolved) {
                return cachedHandles;
            }
            cachedHandles = resolve();
            handlesResolved = true;
            return cachedHandles;
        }
    }

    /** 首次解析所有反射句柄；Voidscape 缺席时整体为 null，调用方一律 no-op。 */
    private static Handles resolve() {
        try {
            Class<?> germinator = Class.forName("tamaized.voidscape.block.entity.GerminatorBlockEntity");
            Field processTick = germinator.getDeclaredField("processTick");
            processTick.setAccessible(true);
            Field fluids = germinator.getDeclaredField("fluids");
            fluids.setAccessible(true);
            return new Handles(germinator, processTick, fluids, resolveAdvancement(germinator));
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    /**
     * 成就那一环单独解析：拿不到就只是不推成就，扣液与随机刻照跑。
     * 反过来说，{@code processTick} / {@code fluids} 缺一个就整体停摆——那两个是机器的命门，
     * 缺了宁可不工作也不能按「读不到冷却 = 每 tick 都施加」空烧液体。
     */
    private static Advancement resolveAdvancement(Class<?> germinator) {
        try {
            Field holder = germinator.getDeclaredField("advancementTriggers");
            holder.setAccessible(true);
            Field supplier = Class.forName("tamaized.voidscape.registry.ModAdvancementTriggers")
                    .getField("GERMINATOR_TRIGGER");
            Method trigger = Class.forName("tamaized.voidscape.advancement.GenericAdvancementTrigger")
                    .getMethod("trigger", ServerPlayer.class);
            return new Advancement(holder, supplier, trigger);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    /**
     * 反射句柄。字段名与方法签名逐字取自 {@code Voidscape-1.21.1-1.9.588.jar} 的
     * {@code javap -p -c tamaized.voidscape.block.entity.GerminatorBlockEntity}：
     * {@code private int processTick}、{@code public final FluidTank fluids}、
     * {@code private static ModAdvancementTriggers advancementTriggers}。
     */
    private record Handles(
            Class<?> germinatorClass,
            Field processTick,
            Field fluids,
            @Nullable Advancement advancement) {

        int readProcessTick(BlockEntity be) {
            try {
                return processTick.getInt(be);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                return 0;
            }
        }

        void writeProcessTick(BlockEntity be, int value) {
            try {
                processTick.setInt(be, value);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // 写不进去最多是冷却不持久，不影响本次施加。
            }
        }

        FluidTank readTank(BlockEntity be) {
            try {
                return (FluidTank) fluids.get(be);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                return null;
            }
        }
    }

    /** 成就链路：{@code GerminatorBlockEntity.advancementTriggers} → {@code GERMINATOR_TRIGGER} → {@code trigger}。 */
    private record Advancement(Field holder, Field supplier, Method trigger) {
    }
}
