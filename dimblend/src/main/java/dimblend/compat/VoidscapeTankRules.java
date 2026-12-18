package dimblend.compat;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

/**
 * Voidscape 五台虚空机器的储罐容量规则：原版写死的 10000 mB（10B）降为 1000 mB（1B）。
 *
 * <p>作用范围（{@code Voidscape-1.21.1-1.9.588.jar} 的 {@code javap -p -c} 核实，每类全类只有一处
 * {@code sipush 10000}，都在 {@code <init>(BlockPos, BlockState)} 里）：</p>
 * <ul>
 *   <li>{@code machine_collector}（虚空复制器，{@code CollectorBlockEntity}）</li>
 *   <li>{@code machine_coop}（虚空产蛋器，{@code CoopBlockEntity}）</li>
 *   <li>{@code machine_defuser}（虚空抽取器，{@code DefuserBlockEntity}）</li>
 *   <li>{@code machine_germinator}（虚空之芽，{@code GerminatorBlockEntity}）</li>
 *   <li>{@code machine_infuser}（虚空灌注器，{@code InfuserBlockEntity}）</li>
 * </ul>
 *
 * <p><b>明确除外，不能改：</b>{@code machine_hatchery}（龙蛋制造器，100000 mB，原版 tick 要求存量
 * {@code >= 100000} 才生成龙蛋）、{@code machine_liquifier}（虚空液化器，10000 mB）、
 * {@code machine_well}（虚空井，{@code Integer.MAX_VALUE}）。</p>
 *
 * <p><b>为什么还需要读档 clamp。</b>NeoForge 的 {@link FluidTank#readFromNBT} 只是把 NBT 里的
 * {@code Fluid} 原样解析回来，不会按容量截断。旧存档里最多可能存着 10000 mB，重进世界后容量已是
 * 1000 mB 而存量仍是 10000 mB：此时 {@code fill} 会算出负的可填充量并返回负数，管道/泵等外部调用方
 * 会拿到非法返回值，EXECUTE 路径还会静默把存量砍到 capacity。所以在五台机器各自的
 * {@code loadAdditional} 末尾统一把超容存量抽掉。</p>
 *
 * <p><b>为什么放在普通包、为什么走反射而不是 {@code @Shadow}。</b>按仓库 Mixin 纪律，
 * {@code dimblend.mixin.*} 内只放 mixin 类与插件类，被 mixin 回调引用的 helper 必须放在普通包，
 * 避免 {@code IllegalClassLoadError}；而且 {@code VoidscapeGerminatorTest} 明确钉死
 * {@code GerminatorBlockEntityMixin} 内不出现 {@code @Shadow} 字段（Voidscape 系列既有
 * {@link VoidscapeCollectorCopy} / {@link VoidscapeGerminator} 也都是反射句柄读 {@code fluids}）。
 * 五台目标机器的字段名统一为 {@code fluids}，这里按运行时类缓存 {@link Field} 句柄（首次读档解析一次），
 * 字段缺失或读取失败时安全返回 0、不抛异常。</p>
 */
public final class VoidscapeTankRules {

    /** Voidscape 1.9.588 里五台目标机器构造器写死的原始容量（mB）。 */
    public static final int ORIGINAL_CAPACITY_MB = 10_000;

    /** 需求要求的新容量（mB）：1B = 1000 mB。 */
    public static final int SHRUNK_CAPACITY_MB = 1_000;

    /** 五台目标机器 BlockEntity 的储罐字段名（{@code javap -p} 核实，五台一致）。 */
    private static final String FLUIDS_FIELD_NAME = "fluids";

    private static final Map<Class<?>, Optional<Field>> FLUIDS_FIELDS = new ConcurrentHashMap<>();

    private VoidscapeTankRules() {}

    /**
     * {@code loadAdditional} TAIL 回调入口：从目标 BlockEntity 实例反射读出 {@code fluids} 字段，
     * 再按 {@link #SHRUNK_CAPACITY_MB} 夹紧。{@code blockEntity == null} 或字段不可读时安全 no-op。
     */
    public static int clampLoadedFluid(Object blockEntity) {
        if (blockEntity == null) {
            return 0;
        }
        return clampFluidTankToShrunkCapacity(readFluidsField(blockEntity));
    }

    /**
     * 把储罐里超过 {@link #SHRUNK_CAPACITY_MB} 的存量抽掉（EXECUTE），返回实际抽走的量。
     *
     * <p>存量不超过新容量、空罐或 {@code tank == null} 时不做任何事并返回 0；重复调用是幂等的。</p>
     */
    public static int clampFluidTankToShrunkCapacity(FluidTank tank) {
        return clampFluidTank(tank, SHRUNK_CAPACITY_MB);
    }

    /**
     * 通用版本：把储罐存量夹到不超过 {@code maxCapacity}，返回实际抽走的量。
     *
     * <p>{@code maxCapacity < 0}、{@code tank == null} 或存量未超限时返回 0，不调用 {@code drain}。</p>
     */
    public static int clampFluidTank(FluidTank tank, int maxCapacity) {
        if (tank == null || maxCapacity < 0) {
            return 0;
        }
        int amount = tank.getFluidAmount();
        if (amount <= maxCapacity) {
            return 0;
        }
        int excess = amount - maxCapacity;
        tank.drain(excess, IFluidHandler.FluidAction.EXECUTE);
        return excess;
    }

    private static FluidTank readFluidsField(Object blockEntity) {
        Optional<Field> cached = FLUIDS_FIELDS.computeIfAbsent(blockEntity.getClass(), VoidscapeTankRules::resolveFluidsField);
        if (cached.isEmpty()) {
            return null;
        }
        try {
            Object value = cached.get().get(blockEntity);
            return value instanceof FluidTank tank ? tank : null;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private static Optional<Field> resolveFluidsField(Class<?> blockEntityClass) {
        try {
            Field field = blockEntityClass.getDeclaredField(FLUIDS_FIELD_NAME);
            field.setAccessible(true);
            return Optional.of(field);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return Optional.empty();
        }
    }
}