package dimblend.experience.compat.coldsweat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

import dimblend.experience.DimBlend;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

/**
 * Create Propulsion（{@code createpropulsion}）燃油/离子推进器作为 Cold Sweat 方块热源。
 *
 * <p><b>口径（用户 2026-12-07 锁定）：每格 1× 岩浆 + 只算两种基础推进器。</b></p>
 * <ul>
 *   <li>目标方块只有 {@code createpropulsion:thruster}（燃油）与 {@code createpropulsion:ion_thruster}（离子）；
 *       矢量推进器 / 创造推进器不注册。</li>
 *   <li>产热强度直接复用 {@link ColdSweatHeatSources#LAVA_EQUIVALENT}（30°F / range 7 /
 *       maxEffect ±200°F / maxTemp 1000°F / fade / logarithmic），<b>不做倍数放大</b>。</li>
 *   <li><b>多方块每一格都产热</b>：1×1×1 / 2×2×2 / 3×3×3 运行时，结构里每一格都
 *       {@code isValid == true}。于是 Cold Sweat 的 {@code ^0.52} 对数叠加自然给出
 *       “体积越大越烫、四周表面均匀散热”的形状（27 格 ≈ 单格的 27^0.52 ≈ 5.6 倍温升）。</li>
 * </ul>
 *
 * <p><b>为什么是纯反射、零新依赖、零 Mixin、零同步区块加载</b>：</p>
 * <ol>
 *   <li>{@code dimblend-experience/build.gradle} 不为 {@code createpropulsion} 加任何依赖；
 *       本类只在 {@code ModList.isLoaded("createpropulsion")} 的分支里被加载，源码里
 *       不出现任何 {@code dev.propulsionteam} 类型。</li>
 *   <li>方块按注册名取（{@link BuiltInRegistries#BLOCK} + {@link ResourceLocation#parse}），
 *       任一缺失只打一次 warn 并跳过。</li>
 *   <li>成员句柄在<b>注册期一次解析并缓存</b>（{@code MethodHandle} 字段），每 tick 的方块扫描
 *       只做三次虚调用，绝不在热路径上反射查方法。</li>
 *   <li>多方块成员格解析 controller 时<b>只用</b> {@link ColdSweatHeatSources#loadedBlockEntity}
 *       （{@code getChunkNow}），不用 {@code getControllerBE()}
 *       —— 后者在 plot 边缘会 {@code getChunkAt} 同步加载区块。</li>
 * </ol>
 *
 * <p><b>“运行中”的判据</b>（反编译 1.1.4 核实）：{@code isActive() = isPowered() && isWorking()}
 * 只说明“有电/有油”，被完全堵死的推进器仍然为 true；真正出力还要
 * {@code getCurrentThrust() > 0}（{@code thrustPercentage = min(power, obstructionEffect)}）。
 * 且 {@code getCurrentThrust()} 只在 controller 上被写。因此：
 * <b>controller 格 {@code isActive() && getCurrentThrust() > 0}</b>。</p>
 *
 * <p><b>为什么一套句柄覆盖两种推进器</b>：{@code IonThrusterBlockEntity extends ThrusterBlockEntity
 * extends AbstractThrusterBlockEntity}；{@code isActive}/{@code getCurrentThrust} 在抽象基类、
 * {@code isController}/{@code controllerPos} 在 {@code ThrusterBlockEntity}，子类全部继承。</p>
 *
 * <p><b>Sable 子层级</b>：不用单独写逻辑。Cold Sweat 自带的 {@code SublevelBlockTempModifier}
 * 会把 plot 里的方块用同一套 {@code BlockTemp} 扫一遍，blockTemp 注册也不需要维度白名单。</p>
 *
 * <p><b>专用服务器安全</b>：本类零客户端类型引用；{@link Level} 只用于
 * {@link ColdSweatHeatSources#loadedBlockEntity}。</p>
 */
public final class PropulsionHeatCompat {

    /** 燃油推进器（{@code AbstractThrusterBlockEntity} + 松节油燃料）。 */
    public static final String THRUSTER_BLOCK_ID = "createpropulsion:thruster";

    /** 离子推进器（FE 供能，继承链同燃油推进器）。 */
    public static final String ION_THRUSTER_BLOCK_ID = "createpropulsion:ion_thruster";

    /** {@code AbstractThrusterBlockEntity}：{@code isActive()Z} / {@code getCurrentThrust()F} 的声明处。 */
    static final String ABSTRACT_THRUSTER_BLOCK_ENTITY_CLASS =
            "dev.propulsionteam.propulsionsimulated.content.thruster.AbstractThrusterBlockEntity";

    /** {@code ThrusterBlockEntity}：{@code isController()Z} 与 {@code controllerPos} 字段的声明处。 */
    static final String THRUSTER_BLOCK_ENTITY_CLASS =
            "dev.propulsionteam.propulsionsimulated.content.thruster.thruster.ThrusterBlockEntity";

    /** 多方块成员格指向 controller 的 {@code protected BlockPos} 字段名。 */
    static final String CONTROLLER_POS_FIELD = "controllerPos";

    /**
     * 推进器方块实体的状态探针。生产实现是缓存的 {@link MethodHandle}；
     * 单测注入假实现，从而不需要真的 {@code Level}/{@code BlockEntity} 实例。
     *
     * <p>入参一律 {@code Object}：缺失模组时源码里不允许出现 {@code dev.propulsionteam} 类型，
     * 测试也不需要构造真实 BE。所有方法都必须接受 {@code null}（返回 {@code false}/0/null）。</p>
     */
    interface ThrusterProbe {

        boolean isThruster(Object blockEntity);

        boolean isController(Object blockEntity);

        boolean isActive(Object blockEntity);

        float currentThrust(Object blockEntity);

        BlockPos controllerPos(Object blockEntity);
    }

    /** 按坐标取“已加载”的方块实体（生产实现是 {@code getChunkNow}，绝不加载区块）。 */
    @FunctionalInterface
    interface BlockEntityLookup {

        Object find(BlockPos pos);
    }

    private static final Object PROBE_LOCK = new Object();
    private static final AtomicBoolean INIT_FAILURE_LOGGED = new AtomicBoolean();
    private static final AtomicBoolean RUNTIME_FAILURE_LOGGED = new AtomicBoolean();

    private static volatile ThrusterProbe probe;
    private static volatile boolean probeResolved;

    /**
     * 注册期调用：把句柄解析出来（失败只记一次 warn，之后永远按“未运行”处理）。
     *
     * <p>放在注册期而不是扫描期，是为了让“推进器热源没生效”的原因出现在服务端启动日志里，
     * 而不是等玩家贴到喷口上才发现没热。</p>
     */
    public static void initialize() {
        probe();
    }

    /** 燃油推进器方块；{@code createpropulsion} 装了但没这个方块时打一次 warn 并返回 {@code null}。 */
    public static Block thrusterBlock() {
        return block(THRUSTER_BLOCK_ID);
    }

    /** 离子推进器方块；缺失时同 {@link #thrusterBlock()}。 */
    public static Block ionThrusterBlock() {
        return block(ION_THRUSTER_BLOCK_ID);
    }

    /**
     * {@code BlockTemp#isValid} 的判据：这一格推进器此刻是否在真正出力。
     *
     * <p>仅供注册期拼出的 {@link ColdSweatHeatSources.StateGate} 调用；每 tick 每格一次，
     * 句柄已缓存，不反射查方法。</p>
     */
    public static boolean isRunningThruster(Level level, BlockPos pos) {
        ThrusterProbe resolved = probe();
        if (resolved == null) {
            return false;
        }
        return isRunningThruster(resolved, pos, query -> ColdSweatHeatSources.loadedBlockEntity(level, query));
    }

    /**
     * 纯判定逻辑（可单测）。
     *
     * <p>步骤：</p>
     * <ol>
     *   <li>当前格 BE 必须是推进器（{@code getChunkNow}，未加载 → {@code null} → false）；</li>
     *   <li>非 controller 时读 {@code controllerPos}，为 {@code null} 直接 false；
     *       否则<b>用同一个 lookup</b> 取 controller 格的 BE（controller 区块没加载 → {@code null} → false）；</li>
     *   <li>最终在 controller 上判 {@code isActive() && getCurrentThrust() > 0}。</li>
     * </ol>
     *
     * <p>异常一律吞成 {@code false}（每 tick 的方块扫描里不能抛异常、不能刷日志）。</p>
     */
    static boolean isRunningThruster(ThrusterProbe probe, BlockPos pos, BlockEntityLookup lookup) {
        if (probe == null || pos == null) {
            return false;
        }
        try {
            Object self = lookup.find(pos);
            if (!probe.isThruster(self)) {
                return false;
            }

            Object controller = self;
            if (!probe.isController(self)) {
                BlockPos controllerPos = probe.controllerPos(self);
                if (controllerPos == null) {
                    return false;
                }
                controller = lookup.find(controllerPos);
                if (!probe.isThruster(controller)) {
                    return false;
                }
            }

            return probe.isActive(controller) && probe.currentThrust(controller) > 0.0F;
        } catch (RuntimeException failure) {
            if (RUNTIME_FAILURE_LOGGED.compareAndSet(false, true)) {
                DimBlend.LOGGER.warn("[coldsweat] 推进器热源判定抛异常，之后一律按“未运行”处理：{}",
                        failure.toString());
            }
            return false;
        }
    }

    private static ThrusterProbe probe() {
        if (probeResolved) {
            // 可能为 null：初始化失败后永远走这条快路径，不再重试、不再刷日志。
            return probe;
        }
        synchronized (PROBE_LOCK) {
            if (!probeResolved) {
                probe = resolveProbe();
                probeResolved = true;
            }
            return probe;
        }
    }

    private static ThrusterProbe resolveProbe() {
        try {
            return new ReflectiveThrusterProbe();
        } catch (Throwable failure) {
            // Class.forName / getMethod / setAccessible / unreflectGetter 的失败都属于 Throwable 家族
            // （含 InaccessibleObjectException 这类 RuntimeException）；这里只兜一次，之后永久 false。
            if (INIT_FAILURE_LOGGED.compareAndSet(false, true)) {
                DimBlend.LOGGER.warn("[coldsweat] 推进器热源反射初始化失败，推进器将不作为方块热源：{}",
                        failure.toString());
            }
            return null;
        }
    }

    private static Block block(String id) {
        Block block = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id)).orElse(null);
        if (block == null) {
            DimBlend.LOGGER.warn("[coldsweat] createpropulsion 里找不到方块 {}，对应推进器热源跳过", id);
        }
        return block;
    }

    /**
     * 反射实现：类名固定（1.1.4 反编译核实），一次解析、字段缓存。
     *
     * <p>{@code controllerPos} 是 {@code protected}，先 {@code setAccessible} 再
     * {@code unreflectGetter}；若 lookup 无访问权（命名模块未开放包）再退
     * {@code privateLookupIn}，仍失败就让整个初始化失败（warn + 永远 false），
     * 不做“每次扫描反射 field.get”的静默降级。</p>
     */
    private static final class ReflectiveThrusterProbe implements ThrusterProbe {

        private final Class<?> thrusterClass;
        private final MethodHandle isActive;
        private final MethodHandle currentThrust;
        private final MethodHandle isController;
        private final MethodHandle controllerPos;

        private ReflectiveThrusterProbe() throws ReflectiveOperationException {
            ClassLoader loader = PropulsionHeatCompat.class.getClassLoader();
            // initialize=false：只取结构，不触发目标类静态初始化。
            this.thrusterClass = Class.forName(THRUSTER_BLOCK_ENTITY_CLASS, false, loader);
            Class<?> baseClass = Class.forName(ABSTRACT_THRUSTER_BLOCK_ENTITY_CLASS, false, loader);

            MethodHandles.Lookup lookup = MethodHandles.lookup();
            this.isActive = adapt(lookup.unreflect(publicMethod(baseClass, "isActive")), boolean.class);
            this.currentThrust = adapt(lookup.unreflect(publicMethod(baseClass, "getCurrentThrust")), float.class);
            this.isController = adapt(lookup.unreflect(publicMethod(thrusterClass, "isController")), boolean.class);

            Field field = findField(thrusterClass, CONTROLLER_POS_FIELD);
            field.setAccessible(true);
            MethodHandle getter;
            try {
                getter = lookup.unreflectGetter(field);
            } catch (IllegalAccessException inaccessible) {
                getter = MethodHandles.privateLookupIn(field.getDeclaringClass(), lookup).unreflectGetter(field);
            }
            this.controllerPos = getter.asType(MethodType.methodType(BlockPos.class, Object.class));
        }

        @Override
        public boolean isThruster(Object blockEntity) {
            return this.thrusterClass.isInstance(blockEntity);
        }

        @Override
        public boolean isController(Object blockEntity) {
            return invokeBoolean(this.isController, blockEntity);
        }

        @Override
        public boolean isActive(Object blockEntity) {
            return invokeBoolean(this.isActive, blockEntity);
        }

        @Override
        public float currentThrust(Object blockEntity) {
            try {
                return (float) this.currentThrust.invokeExact(blockEntity);
            } catch (Throwable failure) {
                noteRuntimeFailure(failure);
                return 0.0F;
            }
        }

        @Override
        public BlockPos controllerPos(Object blockEntity) {
            try {
                return (BlockPos) this.controllerPos.invokeExact(blockEntity);
            } catch (Throwable failure) {
                noteRuntimeFailure(failure);
                return null;
            }
        }
    }

    private static boolean invokeBoolean(MethodHandle handle, Object receiver) {
        try {
            return (boolean) handle.invokeExact(receiver);
        } catch (Throwable failure) {
            noteRuntimeFailure(failure);
            return false;
        }
    }

    private static void noteRuntimeFailure(Throwable failure) {
        if (RUNTIME_FAILURE_LOGGED.compareAndSet(false, true)) {
            DimBlend.LOGGER.warn("[coldsweat] 推进器热源句柄调用失败，之后一律按“未运行”处理：{}",
                    failure.toString());
        }
    }

    /** 统一擦成 {@code (Object)返回值}：{@code invokeExact} 才能零装箱地按 Object 接收者调用。 */
    private static MethodHandle adapt(MethodHandle raw, Class<?> returnType) {
        return raw.asType(MethodType.methodType(returnType, Object.class));
    }

    private static Method publicMethod(Class<?> type, String name) throws NoSuchMethodException {
        return type.getMethod(name);
    }

    /** 沿类层级找字段（未来版本把 {@code controllerPos} 提到基类也能解析）。 */
    private static Field findField(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                return current.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                // 继续沿父类找。
            }
        }
        throw new NoSuchFieldException(type.getName() + "#" + name);
    }

    private PropulsionHeatCompat() {
    }
}
