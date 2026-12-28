package dimblend.experience.compat.coldsweat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

/**
 * Item 24：燃油/离子推进器作为 Cold Sweat 方块热源（{@code each_block_1x_lava} + {@code base_two_only}）。
 *
 * <p>{@code cold_sweat} 与 {@code createpropulsion} 都是 compileOnly，测试运行期不保证在
 * classpath 上，所以这里两层验证：</p>
 * <ol>
 *   <li><b>行为层</b>：直接跑 {@link PropulsionHeatCompat#isRunningThruster} 的纯判定逻辑，
 *       注入假 {@code ThrusterProbe} + 假 BE 查表（不需要 Level/BE 实例），覆盖单格运行、
 *       堵死 {@code thrust == 0}、未激活、多方块成员格解析 controller、controller 区块未加载等。</li>
 *   <li><b>源码契约层</b>：注册序 / 只注册两种基础推进器 / 复用 1× 岩浆且不放大 /
 *       零编译期依赖 / 不用 {@code getControllerBE} / 句柄只解析一次——这些在运行期只能靠
 *       真整合包才能观测，这里用源码检查锁定。</li>
 * </ol>
 */
class PropulsionHeatCompatTest {

    private static final double EPSILON = 1.0E-12;

    // ---------------------------------------------------------------- 单格

    /** 1×1×1 controller 正在出力（有电/有油 + thrust > 0）→ 热源成立。 */
    @Test
    void runningSingleBlockThrusterIsAHeatSource() {
        Fixture fixture = new Fixture();
        BlockPos pos = new BlockPos(4, 64, 4);
        fixture.placeThruster(pos, new FakeThruster(true, null, true, 12.5F));

        assertTrue(fixture.isRunning(pos));
        assertEquals(List.of(pos), fixture.queries);
    }

    /** 被完全堵死：{@code isActive()} 仍为 true（有电有油），但 {@code getCurrentThrust() == 0} → 不热。 */
    @Test
    void fullyObstructedThrusterWithZeroThrustIsNotAHeatSource() {
        Fixture fixture = new Fixture();
        BlockPos pos = new BlockPos(4, 64, 4);
        fixture.placeThruster(pos, new FakeThruster(true, null, true, 0.0F));

        assertFalse(fixture.isRunning(pos), "thrust == 0 时不该烧油/出力，也就不该发热");
    }

    /** 有电但不工作（isActive=false）→ 不热。 */
    @Test
    void inactiveThrusterIsNotAHeatSource() {
        Fixture fixture = new Fixture();
        BlockPos pos = new BlockPos(4, 64, 4);
        fixture.placeThruster(pos, new FakeThruster(true, null, false, 0.0F));

        assertFalse(fixture.isRunning(pos));
    }

    /** 该格根本没有方块实体（区块未加载 / 方块不是推进器）→ false。 */
    @Test
    void missingBlockEntityIsNotAHeatSource() {
        Fixture fixture = new Fixture();
        assertFalse(fixture.isRunning(new BlockPos(4, 64, 4)));
    }

    /** 同位置的 BE 不是推进器（比如别的模组方块）→ false，且不做任何句柄访问。 */
    @Test
    void nonThrusterBlockEntityIsNotAHeatSource() {
        Fixture fixture = new Fixture();
        BlockPos pos = new BlockPos(4, 64, 4);
        fixture.placeOther(pos);

        assertFalse(fixture.isRunning(pos));
        assertEquals(List.of(pos), fixture.queries);
    }

    // ---------------------------------------------------------------- 多方块

    /**
     * 多方块成员格：解析 controller 后按 controller 的 {@code isActive && thrust > 0} 判定
     * ——这是“结构里每一格都 isValid”的支点（1×1×1 / 2×2×2 / 3×3×3 逐格验证）。
     */
    @Test
    void everyCellOfEveryMultiblockSizeIsAHeatSourceWhileRunning() {
        for (int width : new int[] {1, 2, 3}) {
            Fixture fixture = new Fixture();
            BlockPos controller = new BlockPos(10, 60, 10);
            fixture.placeThruster(controller, new FakeThruster(true, null, true, 40.0F));

            List<BlockPos> cells = cells(controller, width);
            for (BlockPos cell : cells) {
                if (cell.equals(controller)) {
                    continue;
                }
                fixture.placeThruster(cell, new FakeThruster(false, controller, true, 0.0F));
            }

            for (BlockPos cell : cells) {
                assertTrue(fixture.isRunning(cell),
                        "width=" + width + " 的每一格都必须产热，cell=" + cell);
            }
        }
    }

    /** 成员格的 {@code controllerPos == null}（结构拆掉瞬间）→ 宁可这一 tick 不热，也不返回 true。 */
    @Test
    void memberCellWithoutControllerPosIsNotAHeatSource() {
        Fixture fixture = new Fixture();
        BlockPos member = new BlockPos(11, 60, 10);
        fixture.placeThruster(member, new FakeThruster(false, null, true, 0.0F));

        assertFalse(fixture.isRunning(member));
    }

    /** controller 所在区块没加载（lookup 返回 null）→ false，且不抛异常。 */
    @Test
    void memberCellWithUnloadedControllerChunkIsNotAHeatSource() {
        Fixture fixture = new Fixture();
        BlockPos member = new BlockPos(11, 60, 10);
        BlockPos controller = new BlockPos(10, 60, 10);
        fixture.placeThruster(member, new FakeThruster(false, controller, true, 0.0F));

        assertFalse(fixture.isRunning(member));
        assertEquals(List.of(member, controller), fixture.queries,
                "必须真的去 controller 格查一次（getChunkNow 口径），而不是走 getControllerBE()");
    }

    /** 成员格的 controllerPos 指向一个已经不是推进器的 BE（陈旧指针）→ false。 */
    @Test
    void memberCellWithStaleControllerPosIsNotAHeatSource() {
        Fixture fixture = new Fixture();
        BlockPos member = new BlockPos(11, 60, 10);
        BlockPos staleController = new BlockPos(10, 60, 10);
        fixture.placeThruster(member, new FakeThruster(false, staleController, true, 0.0F));
        fixture.placeOther(staleController);

        assertFalse(fixture.isRunning(member));
    }

    /** controller 自己在跑但被堵死（thrust == 0）：成员格也一起不热。 */
    @Test
    void memberCellFollowsControllerZeroThrust() {
        Fixture fixture = new Fixture();
        BlockPos controller = new BlockPos(10, 60, 10);
        BlockPos member = new BlockPos(11, 60, 10);
        fixture.placeThruster(controller, new FakeThruster(true, null, true, 0.0F));
        fixture.placeThruster(member, new FakeThruster(false, controller, true, 0.0F));

        assertFalse(fixture.isRunning(member));
        assertFalse(fixture.isRunning(controller));
    }

    /** controller 未激活（没电/没油）：成员格不热。 */
    @Test
    void memberCellFollowsControllerInactive() {
        Fixture fixture = new Fixture();
        BlockPos controller = new BlockPos(10, 60, 10);
        BlockPos member = new BlockPos(11, 60, 10);
        fixture.placeThruster(controller, new FakeThruster(true, null, false, 0.0F));
        fixture.placeThruster(member, new FakeThruster(false, controller, false, 0.0F));

        assertFalse(fixture.isRunning(member));
    }

    /** controller 格自己也直接按 controller 判据走，不做“先解析 controller”的多一跳。 */
    @Test
    void controllerCellIsJudgedInPlaceWithoutControllerLookup() {
        Fixture fixture = new Fixture();
        BlockPos controller = new BlockPos(10, 60, 10);
        fixture.placeThruster(controller, new FakeThruster(true, null, true, 3.0F));

        assertTrue(fixture.isRunning(controller));
        assertEquals(1, fixture.queries.size(), "controller 格不该再去查 controllerPos");
    }

    /** 探针/查表异常必须被吞成 false（方块扫描里绝不放异常上抛，也不刷日志）。 */
    @Test
    void gateSwallowsRuntimeFailures() throws IOException {
        String source = moduleSource("src/main/java/dimblend/experience/compat/coldsweat/PropulsionHeatCompat.java");

        String gate = slice(source, "static boolean isRunningThruster(ThrusterProbe probe", "private static ThrusterProbe probe()");
        assertTrue(gate.contains("catch (RuntimeException"),
                "每 tick 的方块扫描里必须兜住运行时异常");
        assertTrue(gate.contains("return false"), "异常一律按“未运行”处理");

        String handleCalls = slice(source, "private static boolean invokeBoolean", "private static void noteRuntimeFailure");
        assertTrue(handleCalls.contains("catch (Throwable"), "MethodHandle#invokeExact 只能 catch Throwable");
        assertTrue(source.contains("compareAndSet(false, true)"),
                "失败日志必须只打一次，不能每 tick 刷屏");
    }

    // ---------------------------------------------------------------- 数值口径

    /**
     * 两种推进器都复用 {@link ColdSweatHeatSources#LAVA_EQUIVALENT}：30°F / range 7 /
     * maxEffect ±200°F / maxTemp 1000°F / fade / logarithmic，且<b>没有</b> 4× 放大。
     */
    @Test
    void propulsionProfilesArePlainOneTimesLava() {
        ColdSweatHeatSources.HeatProfile lava = ColdSweatHeatSources.LAVA_EQUIVALENT;

        assertEquals(30.0 / 45.0, lava.temperatureMc(), EPSILON);
        assertEquals(7.0, lava.range(), EPSILON);
        assertEquals(-200.0 / 45.0, lava.minEffectMc(), EPSILON);
        assertEquals(200.0 / 45.0, lava.maxEffectMc(), EPSILON);
        assertEquals((1000.0 - 32.0) / 45.0, lava.maxTemperatureMc(), EPSILON);
        assertEquals(Double.NEGATIVE_INFINITY, lava.minTemperatureMc());
        assertTrue(lava.fade());
        assertTrue(lava.logarithmic(), "岩浆是 logarithmic；多方块体积热度正来自这条 ^0.52 曲线");
    }

    // ---------------------------------------------------------------- 源码契约

    /**
     * {@code ColdSweatHeatBlockTemps.thruster(...)} 直接用 {@code LAVA_EQUIVALENT}，
     * 不得走 {@code scaleLogarithmicEffect}（用户口径：每格精确 1×，不做 4× 放大/折算）。
     */
    @Test
    void thrusterFactoryUsesLavaEquivalentWithoutScaling() throws IOException {
        String source = moduleSource("src/main/java/dimblend/experience/compat/coldsweat/ColdSweatHeatSources.java");

        String factory = slice(source, "static BlockTemp thruster(", "private static final class Gated");
        assertTrue(factory.contains("new Gated(ColdSweatHeatSources.LAVA_EQUIVALENT"),
                "推进器热源必须直接复用 LAVA_EQUIVALENT");
        assertFalse(factory.contains("scaleLogarithmicEffect"),
                "每格口径是 1× 岩浆，不允许任何倍数放大");
        assertFalse(factory.contains("STEAM_ENGINE_EXHAUST"),
                "8× 岩浆是蒸汽引擎排气专用，推进器不共用");
    }

    /** 注册只覆盖两种基础推进器，且都走 {@code registerFirst}（不被 create_cold_sweat 截胡）。 */
    @Test
    void registersOnlyTheTwoBaseThrustersWithRegisterFirst() throws IOException {
        String source = moduleSource("src/main/java/dimblend/experience/compat/coldsweat/ColdSweatHeatSources.java");

        assertTrue(source.contains("isLoaded(\"createpropulsion\")"),
                "createpropulsion 缺席时必须早退，内部类不能被加载");

        String register = slice(source, "private static final class Propulsion", "private ColdSweatHeatSources()");
        assertEquals(3, occurrences(register, "registerFirst("),
                "注册燃油 + 离子两种基础推进器，以及燃料电池（coral_generator）热源，全部抢下标 0");
        assertFalse(register.contains("event.register("), "三条都要抢下标 0");
        assertTrue(register.contains("coral_generator"), "燃料电池燃烧时按 LAVA_EQUIVALENT 供温");
        assertTrue(register.contains("PropulsionHeatCompat.thrusterBlock()"));
        assertTrue(register.contains("PropulsionHeatCompat.ionThrusterBlock()"));
        assertFalse(register.contains("vector"), "矢量推进器不注册");
        assertFalse(register.contains("creative"), "创造推进器不注册");
    }

    /** 方块 ID 只有两个基础推进器；反射源码里不许出现矢量/创造 ID。 */
    @Test
    void compatExposesOnlyTheTwoBaseThrusterBlockIds() throws IOException {
        String source = moduleSource("src/main/java/dimblend/experience/compat/coldsweat/PropulsionHeatCompat.java");

        assertTrue(source.contains("\"createpropulsion:thruster\""));
        assertTrue(source.contains("\"createpropulsion:ion_thruster\""));
        assertEquals(2, occurrences(source, "\"createpropulsion:"),
                "只允许这两个 createpropulsion 方块 ID");
        assertFalse(source.contains("vector_thruster"));
        assertFalse(source.contains("creative_thruster"));
    }

    /** 零编译期依赖：只有类名字符串，没有任何 {@code dev.propulsionteam} 的 import。 */
    @Test
    void compatHasNoCompileTimeDependencyOnCreatePropulsion() throws IOException {
        String source = moduleSource("src/main/java/dimblend/experience/compat/coldsweat/PropulsionHeatCompat.java");

        assertFalse(source.contains("import dev.propulsionteam"),
                "createpropulsion 不能进 build.gradle / 编译 classpath，只能按类名字符串反射");
        assertFalse(source.contains("instanceof ThrusterBlockEntity"),
                "只能用 Class#isInstance 做运行时类型判断");
        assertTrue(source.contains("Class.forName("));
        assertFalse(source.contains("net.minecraft.client"),
                "专用服务器安全：热源判定不许引用客户端类");
    }

    /** 成员格解析 controller 必须走 getChunkNow 的查表，绝不用 {@code getControllerBE()}。 */
    @Test
    void controllerResolutionNeverUseGetControllerBE() throws IOException {
        String source = moduleSource("src/main/java/dimblend/experience/compat/coldsweat/PropulsionHeatCompat.java");

        String gate = slice(source, "static boolean isRunningThruster(ThrusterProbe probe", "private static ThrusterProbe probe()");
        assertTrue(gate.contains("lookup.find(controllerPos)"),
                "controller 必须用同一个 getChunkNow 查表解析");
        assertFalse(gate.contains("getControllerBE"),
                "getControllerBE 在 plot 边缘会 getChunkAt 同步加载区块");
        assertTrue(gate.contains("probe.isActive(controller)"));
        assertTrue(gate.contains("probe.currentThrust(controller) > 0.0F"));
    }

    /** 句柄只在初始化里解析一次；每 tick 的判定路径不许出现反射查成员。 */
    @Test
    void methodHandlesAreResolvedOnceNotPerScan() throws IOException {
        String source = moduleSource("src/main/java/dimblend/experience/compat/coldsweat/PropulsionHeatCompat.java");

        assertTrue(source.contains("unreflectGetter"), "controllerPos 用 MethodHandle 读");
        assertTrue(source.contains("MethodType.methodType("));

        String gate = slice(source, "static boolean isRunningThruster(ThrusterProbe probe", "private static ThrusterProbe probe()");
        assertFalse(gate.contains("unreflect"), "扫描路径不许反射解析");
        assertFalse(gate.contains("getMethod("));
        assertFalse(gate.contains("getDeclaredField("));
        assertFalse(gate.contains("getField("));

        String probeInit = slice(source, "private ReflectiveThrusterProbe()", "@Override");
        assertTrue(probeInit.contains("MethodHandles.lookup()"));
        assertTrue(probeInit.contains("asType("));
    }

    // ---------------------------------------------------------------- 假实现与工具

    /** 一格推进器的假状态（{@code isController}/{@code controllerPos}/{@code isActive}/{@code currentThrust}）。 */
    private record FakeThruster(boolean controller, BlockPos controllerPos, boolean active, float thrust) {
    }

    private static final class Fixture {

        private final Map<BlockPos, Object> loaded = new HashMap<>();
        private final IdentityHashMap<Object, FakeThruster> states = new IdentityHashMap<>();
        private final List<BlockPos> queries = new ArrayList<>();

        private Object placeThruster(BlockPos pos, FakeThruster state) {
            Object blockEntity = new Object();
            this.loaded.put(pos, blockEntity);
            this.states.put(blockEntity, state);
            return blockEntity;
        }

        private Object placeOther(BlockPos pos) {
            Object blockEntity = new Object();
            this.loaded.put(pos, blockEntity);
            return blockEntity;
        }

        private PropulsionHeatCompat.ThrusterProbe probe() {
            return new PropulsionHeatCompat.ThrusterProbe() {
                @Override
                public boolean isThruster(Object blockEntity) {
                    return blockEntity != null && Fixture.this.states.containsKey(blockEntity);
                }

                @Override
                public boolean isController(Object blockEntity) {
                    FakeThruster state = Fixture.this.states.get(blockEntity);
                    return state != null && state.controller();
                }

                @Override
                public boolean isActive(Object blockEntity) {
                    FakeThruster state = Fixture.this.states.get(blockEntity);
                    return state != null && state.active();
                }

                @Override
                public float currentThrust(Object blockEntity) {
                    FakeThruster state = Fixture.this.states.get(blockEntity);
                    return state == null ? 0.0F : state.thrust();
                }

                @Override
                public BlockPos controllerPos(Object blockEntity) {
                    FakeThruster state = Fixture.this.states.get(blockEntity);
                    return state == null ? null : state.controllerPos();
                }
            };
        }

        private boolean isRunning(BlockPos pos) {
            return PropulsionHeatCompat.isRunningThruster(probe(), pos, query -> {
                this.queries.add(query);
                return this.loaded.get(query);
            });
        }
    }

    /** controller 以自身为最小角、按 {@code width} 展开的立方体全部格坐标。 */
    private static List<BlockPos> cells(BlockPos controller, int width) {
        List<BlockPos> cells = new ArrayList<>();
        for (int dx = 0; dx < width; dx++) {
            for (int dy = 0; dy < width; dy++) {
                for (int dz = 0; dz < width; dz++) {
                    cells.add(controller.offset(dx, dy, dz));
                }
            }
        }
        return cells;
    }

    /** 模块内源码文本（从测试工作目录逐级向上找）。 */
    private static String moduleSource(String relative) throws IOException {
        Path start = Path.of("").toAbsolutePath();
        for (Path dir = start; dir != null; dir = dir.getParent()) {
            Path direct = dir.resolve(relative);
            if (Files.exists(direct)) {
                return Files.readString(direct, StandardCharsets.UTF_8);
            }
            Path inModule = dir.resolve("dimblend-experience").resolve(relative);
            if (Files.exists(inModule)) {
                return Files.readString(inModule, StandardCharsets.UTF_8);
            }
        }
        throw new AssertionError("找不到 " + relative + "（从 " + start + " 逐级向上都没找到）");
    }

    private static String slice(String source, String fromMarker, String toMarker) {
        int from = source.indexOf(fromMarker);
        assertTrue(from >= 0, "源码里找不到起始标记: " + fromMarker);
        int to = source.indexOf(toMarker, from + fromMarker.length());
        assertTrue(to > from, "源码里找不到结束标记: " + toMarker);
        return source.substring(from, to);
    }

    private static int occurrences(String source, String token) {
        int count = 0;
        int index = source.indexOf(token);
        while (index >= 0) {
            count++;
            index = source.indexOf(token, index + token.length());
        }
        return count;
    }
}
