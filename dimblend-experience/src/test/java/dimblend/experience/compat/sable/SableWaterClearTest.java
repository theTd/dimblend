package dimblend.experience.compat.sable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * {@link SableWaterClear} 的纯规则自检：清理口径（水源 → 空气、含水方块 → 排水、流动水
 * 与干方块一律不动）与写入口径的接线（mixin 的目标类/注入点/优先级）。
 *
 * <p>不加载 Sable、不启动世界：只 {@code Bootstrap.bootStrap()} 起方块注册表
 * （{@code Blocks.WATER.defaultBlockState()} 需要状态注册表，与 {@code WaterBoundaryTest}
 * 同口径）。{@code SableWaterClear} 把 Sable 类型全部收在惰性内部类里，本 JVM 里缺
 * Sable 也能直接加载（仓库既有口径，见 {@code SablePlacementBanRulesTest}）。</p>
 *
 * <p>优先级断言是真实回归防线：{@code SableWaterClearMixin} 必须比
 * {@code LimitedWaterMixin}（默认 1000）更早应用，否则落到载具上的水源会被 G3 有限水
 * 先降级成 {@code flowingWater7}，本条就认不出水源、车上留一格流动水。这条只能靠
 * {@code priority = 900} 保证，单测在这里钉死。</p>
 */
class SableWaterClearTest {

    private static final String MIXIN_CLASS =
            "dimblend/experience/mixin/compat/sable/SableWaterClearMixin";

    @BeforeAll
    static void bootMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    // —— 清理口径 ——

    @Test
    void pureWaterSourceBecomesAir() {
        BlockState source = Blocks.WATER.defaultBlockState();
        assertTrue(SableWaterClear.isWaterSource(source), "water[level=0] 必须判为纯水源");
        assertFalse(SableWaterClear.isWaterlogged(source), "水方块没有 WATERLOGGED 属性，不能被判成含水方块");
        assertTrue(SableWaterClear.needsClearing(source), "纯水源必须进清理集");
        assertSame(Blocks.AIR.defaultBlockState(), SableWaterClear.clearedState(source),
                "纯水源必须清成空气");
    }

    @Test
    void flowingWaterIsNeverTouched() {
        for (int level = 1; level <= 15; level++) {
            BlockState flowing = Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, level);
            assertFalse(SableWaterClear.isWaterSource(flowing), "LEVEL=" + level + " 不是纯水源");
            assertFalse(SableWaterClear.needsClearing(flowing), "LEVEL=" + level + " 不能进清理集");
            assertNull(SableWaterClear.clearedState(flowing),
                    "流动水不直接清（源没了由原版流体 tick 自然排干）: LEVEL=" + level);
        }
    }

    @Test
    void waterloggedSlabIsDrainedInPlace() {
        BlockState waterlogged = Blocks.OAK_SLAB.defaultBlockState()
                .setValue(SlabBlock.WATERLOGGED, true);
        assertTrue(SableWaterClear.isWaterlogged(waterlogged), "含水台阶必须判为含水方块");
        assertFalse(SableWaterClear.isWaterSource(waterlogged), "含水台阶不是纯水源");
        assertTrue(SableWaterClear.needsClearing(waterlogged), "含水台阶必须进清理集");

        BlockState cleared = SableWaterClear.clearedState(waterlogged);
        assertNotNull(cleared, "含水台阶必须给出清理态");
        assertSame(Blocks.OAK_SLAB, cleared.getBlock(), "排水不换方块");
        assertFalse(cleared.getValue(BlockStateProperties.WATERLOGGED), "排水后 WATERLOGGED 必须为 false");
        assertSame(Blocks.OAK_SLAB.defaultBlockState(), cleared,
                "排水后就是方块自己的默认（干）状态，不带多余属性漂移");
    }

    @Test
    void waterloggedStairsKeepTheirShape() {
        BlockState waterlogged = Blocks.OAK_STAIRS.defaultBlockState()
                .setValue(StairBlock.FACING, Direction.EAST)
                .setValue(StairBlock.WATERLOGGED, true);
        BlockState cleared = SableWaterClear.clearedState(waterlogged);
        assertNotNull(cleared, "含水楼梯必须给出清理态");
        assertEquals(Direction.EAST, cleared.getValue(StairBlock.FACING),
                "排水只动 WATERLOGGED，朝向等其它属性必须原样保留");
        assertFalse(cleared.getValue(StairBlock.WATERLOGGED));
    }

    @Test
    void dryAndUnrelatedBlocksAreLeftAlone() {
        assertFalse(SableWaterClear.needsClearing(Blocks.OAK_SLAB.defaultBlockState()), "干台阶不进清理集");
        assertNull(SableWaterClear.clearedState(Blocks.OAK_SLAB.defaultBlockState()), "干台阶原样");
        assertFalse(SableWaterClear.needsClearing(Blocks.STONE.defaultBlockState()), "石头不进清理集");
        assertNull(SableWaterClear.clearedState(Blocks.STONE.defaultBlockState()), "石头原样");
        assertFalse(SableWaterClear.isWaterSource(Blocks.STONE.defaultBlockState()));
        assertFalse(SableWaterClear.isWaterlogged(Blocks.STONE.defaultBlockState()));
        assertFalse(SableWaterClear.needsClearing(Blocks.AIR.defaultBlockState()), "空气不进清理集");
    }

    /** {@code needsClearing} 与 {@code clearedState} 必须同源：section 预筛不会漏格也不会空转。 */
    @Test
    void needsClearingAgreesWithClearedState() {
        List<BlockState> states = List.of(
                Blocks.WATER.defaultBlockState(),
                Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 3),
                Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.WATERLOGGED, true),
                Blocks.OAK_SLAB.defaultBlockState(),
                Blocks.STONE.defaultBlockState(),
                Blocks.AIR.defaultBlockState());
        for (BlockState state : states) {
            assertEquals(SableWaterClear.clearedState(state) != null, SableWaterClear.needsClearing(state),
                    "needsClearing 必须等价于 clearedState != null: " + state);
        }
    }

    // —— 写入口径的接线 ——

    /**
     * mixin 必须仍以 {@code Level} 为目标、注入 4 参 {@code setBlock} 的 {@code state}
     * 参数、且优先级早于 {@code LimitedWaterMixin} 的 1000。
     */
    @Test
    void writeHookStaysOnLevelSetBlockAheadOfLimitedWater() throws IOException {
        AnnotationNode mixin = annotation(readBytecode(MIXIN_CLASS), "Lorg/spongepowered/asm/mixin/Mixin;");
        assertNotNull(mixin, "SableWaterClearMixin 必须带 @Mixin（缺 Sable 时由 DimBlendMixinPlugin 门控）");

        Integer priority = (Integer) element(mixin, "priority");
        assertNotNull(priority, "@Mixin 必须显式写 priority");
        assertTrue(priority < 1000, "priority 必须小于 LimitedWaterMixin 的默认 1000，实际 " + priority);
        assertEquals(900, priority.intValue(), "写入口径钉在 900（改动须同步本条与 SableWaterClear 类注释）");

        List<?> targets = (List<?>) element(mixin, "value");
        assertNotNull(targets, "@Mixin 必须写明目标类");
        assertEquals(1, targets.size(), "只允许一个目标类");
        assertEquals("net/minecraft/world/level/Level", ((Type) targets.get(0)).getInternalName(),
                "目标必须是原版 Level（ServerLevel 不重写 4 参 setBlock）");
    }

    /** 注入点自检：{@code @ModifyVariable} 打在 4 参 {@code setBlock} 的 {@code state} 上。 */
    @Test
    void modifyVariableTargetsTheFourArgSetBlockState() throws IOException {
        ClassNode node = readBytecode(MIXIN_CLASS);
        var handler = node.methods.stream()
                .filter(candidate -> candidate.desc.equals(
                        "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)"
                                + "Lnet/minecraft/world/level/block/state/BlockState;"))
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "写入口径方法签名变了：必须是 (BlockState, @Local BlockPos) -> BlockState"));
        AnnotationNode modify = annotation(handler, "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;");
        assertNotNull(modify, "处理函数必须带 @ModifyVariable");

        assertEquals(List.of("setBlock(Lnet/minecraft/core/BlockPos;"
                        + "Lnet/minecraft/world/level/block/state/BlockState;II)Z"),
                element(modify, "method"),
                "必须注在原版 4 参 setBlock（3 参 setBlock / setBlockAndUpdate 都委托到它）");
        assertEquals(Boolean.TRUE, element(modify, "argsOnly"), "只改参数、不动局部变量表");
        // Sol/med P2 #5：命中数必须显式钉死（仓库 mixin 纪律）。缺了它时目标方法签名漂移只会
        // 静默不注入——写入口径整条失效，单测/启动冒烟都看不出来。
        assertEquals(Integer.valueOf(1), element(modify, "require"),
                "@ModifyVariable 必须显式 require = 1：目标签名漂移时宁可启动报错，不能静默失效");
        assertEquals(Integer.valueOf(1), element(modify, "allow"),
                "@ModifyVariable 必须显式 allow = 1：允许额外匹配等于改写悄悄作用到别的方法上");
        // @ModifyVariable.at() 是 At（不是 At[]），ASM 里存成单个 AnnotationNode
        AnnotationNode at = (AnnotationNode) element(modify, "at");
        assertNotNull(at, "@ModifyVariable 必须写明注入点");
        assertEquals("HEAD", element(at, "value"),
                "只在方法入口改写：后续逻辑与其它模组的注入看到的就是改写后的状态");
    }

    /** 单测之外还要有人真的把它加进配置：mixins.json 少了这条，写入口径整条静默失效。 */
    @Test
    void mixinStaysRegisteredInTheConfig() throws IOException {
        try (InputStream in = SableWaterClearTest.class
                .getResourceAsStream("/dimblend_experience.mixins.json")) {
            assertNotNull(in, "缺少 dimblend_experience.mixins.json");
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(text.contains("\"compat.sable.SableWaterClearMixin\""),
                    "SableWaterClearMixin 必须加进 dimblend_experience.mixins.json 的 mixins 数组"
                            + "（写入口径的注册；DimBlendMixinPlugin 的 sable 门控同步加）");
        }
    }

    // —— 字节码读取 ——

    private static ClassNode readBytecode(String owner) throws IOException {
        try (InputStream input = SableWaterClearTest.class.getClassLoader()
                .getResourceAsStream(owner + ".class")) {
            assertNotNull(input, "字节码缺失: " + owner);
            ClassNode node = new ClassNode();
            new ClassReader(input).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return node;
        }
    }

    /** {@code @Mixin} 是 CLASS 保留（invisibleAnnotations），这里两处都查以防上游改保留策略。 */
    private static AnnotationNode annotation(ClassNode node, String desc) {
        AnnotationNode found = find(node.visibleAnnotations, desc);
        return found != null ? found : find(node.invisibleAnnotations, desc);
    }

    private static AnnotationNode annotation(MethodNode node, String desc) {
        AnnotationNode found = find(node.visibleAnnotations, desc);
        return found != null ? found : find(node.invisibleAnnotations, desc);
    }

    private static AnnotationNode find(List<AnnotationNode> annotations, String desc) {
        if (annotations == null) {
            return null;
        }
        for (AnnotationNode annotation : annotations) {
            if (desc.equals(annotation.desc)) {
                return annotation;
            }
        }
        return null;
    }

    /** 注解元素按 [name, value, name, value, ...] 平铺存放。 */
    private static Object element(AnnotationNode annotation, String name) {
        if (annotation.values == null) {
            return null;
        }
        for (int index = 0; index + 1 < annotation.values.size(); index += 2) {
            if (name.equals(annotation.values.get(index))) {
                return annotation.values.get(index + 1);
            }
        }
        return null;
    }
}
