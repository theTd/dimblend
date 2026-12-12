package dimblend.experience.exploration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.PitcherCropBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * 虚空区作物倒退的纯判定单测（{@link VoidCropRegression}）。
 *
 * <p>只钉「谁该倒退、退几级、按哪个属性退」；真正落方块（{@code setBlock}、摘上半格）
 * 需要 {@code ServerLevel}，由 GameTest（{@code GrapeAndVoidGrowthGameTests}）覆盖。</p>
 */
class VoidCropRegressionTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @ParameterizedTest
    @CsvSource({
            // current, min, expected
            "7, 0, 6",
            "1, 0, 0",
            "0, 0, 0",
            "4, 0, 3",
            "1, 1, 1",
            "2, 1, 1"
    })
    void regressionIsExactlyOneStepAndNeverBelowMin(int current, int min, int expected) {
        assertEquals(expected, VoidCropRegression.regressedAge(current, min));
    }

    @Test
    void regressionNeverProducesANegativeAge() {
        for (int min = 0; min <= 3; min++) {
            // 状态里的 age 不可能低于属性的最小值，所以从 min 起算
            for (int current = min; current <= 25; current++) {
                int next = VoidCropRegression.regressedAge(current, min);
                assertTrue(next >= min, "age " + current + " 倒退后不许低于最小值 " + min);
                assertTrue(next >= 0, "age 永远不为负");
                assertTrue(next <= current, "倒退只许减，不许涨");
            }
        }
    }

    /** 原版作物族全覆盖：成熟（maxAge）也必须算作物，否则 100% 的作物在虚空里卡住不动。 */
    @Test
    void everyVanillaCropFamilyIsRegressibleIncludingMatureStates() {
        List<BlockState> crops = List.of(
                mature(Blocks.WHEAT),
                mature(Blocks.CARROTS),
                mature(Blocks.POTATOES),
                mature(Blocks.BEETROOTS),
                mature(Blocks.TORCHFLOWER_CROP),
                mature(Blocks.PITCHER_CROP),
                mature(Blocks.NETHER_WART),
                mature(Blocks.SWEET_BERRY_BUSH),
                mature(Blocks.COCOA),
                mature(Blocks.MELON_STEM),
                mature(Blocks.PUMPKIN_STEM));
        for (BlockState crop : crops) {
            assertTrue(VoidCropRegression.isRegressibleCrop(crop), crop + " 应当倒退");
            IntegerProperty age = VoidCropRegression.ageProperty(crop);
            assertNotNull(age, crop + " 应当能按名字找到 age 属性");
            assertEquals(maxAge(age), crop.getValue(age).intValue(), crop + " 的 maxAge 状态没设上");
        }
    }

    /** 非作物一律不碰：装饰型骨粉目标（草方块/树苗）、无 age 的连接体、石头。 */
    @ParameterizedTest
    @ValueSource(strings = {"grass_block", "oak_sapling", "stone", "farmland", "attached_melon_stem",
            "cactus", "sugar_cane"})
    void decorationAndNonCropsAreNotRegressible(String id) {
        BlockState state = stateOf(id);
        assertFalse(VoidCropRegression.isRegressibleCrop(state), state + " 不是作物，不许倒退");
    }

    /**
     * 年龄属性必须按名字从状态自己的属性表里找，不能写死 {@code CropBlock.AGE}（{@code AGE_7}）：
     * 火把花的年龄是 {@code AGE_2}，拿 {@code AGE_7} 去 {@code setValue} 会直接抛异常。
     */
    @Test
    void agePropertyFollowsTheStateNotACropBlockStaticField() {
        IntegerProperty wheatAge = VoidCropRegression.ageProperty(Blocks.WHEAT.defaultBlockState());
        IntegerProperty torchflowerAge = VoidCropRegression.ageProperty(Blocks.TORCHFLOWER_CROP.defaultBlockState());
        assertNotNull(wheatAge);
        assertNotNull(torchflowerAge);
        assertEquals(0, minAge(wheatAge));
        assertEquals(7, maxAge(wheatAge));
        assertEquals(0, minAge(torchflowerAge));
        assertEquals(1, maxAge(torchflowerAge));
        assertEquals("age", torchflowerAge.getName());
    }

    @Test
    void blockWithoutAgePropertyIsNotRegressibleThroughTheGenericFallback() {
        // 草方块是骨粉目标但没有 age：兜底分支必须靠「有 age」把蔓延型目标筛掉
        assertNull(VoidCropRegression.ageProperty(Blocks.GRASS_BLOCK.defaultBlockState()));
        assertFalse(VoidCropRegression.isRegressibleCrop(Blocks.GRASS_BLOCK.defaultBlockState()));
    }

    /** 双格作物：上半格只取消随机刻、不做驱动（由下半格统一倒退）。 */
    @Test
    void onlyTheLowerHalfDrivesDoubleTallCrops() {
        BlockState upper = mature(Blocks.PITCHER_CROP).setValue(BlockStateProperties.DOUBLE_BLOCK_HALF,
                DoubleBlockHalf.UPPER);
        BlockState lower = mature(Blocks.PITCHER_CROP);
        assertTrue(VoidCropRegression.isUpperHalf(upper));
        assertFalse(VoidCropRegression.isUpperHalf(lower));
        // 上半格仍然算「作物」（randomTick HEAD 要能取消它），只是 regress 里不动它
        assertTrue(VoidCropRegression.isRegressibleCrop(upper));
        assertEquals(BlockStateProperties.DOUBLE_BLOCK_HALF, PitcherCropBlock.HALF);
    }

    /** 四类显式白名单各自的 maxAge：值不能写错，否则第一条随机刻就退到 0 或原地不动。 */
    @Test
    void vanillaAgeRangesMatchTheirBlocks() {
        assertEquals(3, maxAge(VoidCropRegression.ageProperty(Blocks.NETHER_WART.defaultBlockState())));
        assertEquals(3, maxAge(VoidCropRegression.ageProperty(Blocks.SWEET_BERRY_BUSH.defaultBlockState())));
        assertEquals(2, maxAge(VoidCropRegression.ageProperty(Blocks.COCOA.defaultBlockState())));
        assertEquals(4, maxAge(VoidCropRegression.ageProperty(Blocks.PITCHER_CROP.defaultBlockState())));
        assertEquals(7, maxAge(StemBlock.AGE));
        assertEquals(7, maxAge(CropBlock.AGE));
        assertEquals(3, maxAge(SweetBerryBushBlock.AGE));
        assertEquals(3, maxAge(NetherWartBlock.AGE));
        assertEquals(2, maxAge(CocoaBlock.AGE));
    }

    private static BlockState mature(Block block) {
        BlockState state = block.defaultBlockState();
        IntegerProperty age = VoidCropRegression.ageProperty(state);
        assertNotNull(age, state + " 没有 age 属性");
        return state.setValue(age, maxAge(age));
    }

    private static BlockState stateOf(String id) {
        return switch (id) {
            case "grass_block" -> Blocks.GRASS_BLOCK.defaultBlockState();
            case "oak_sapling" -> Blocks.OAK_SAPLING.defaultBlockState();
            case "stone" -> Blocks.STONE.defaultBlockState();
            case "farmland" -> Blocks.FARMLAND.defaultBlockState();
            case "attached_melon_stem" -> Blocks.ATTACHED_MELON_STEM.defaultBlockState();
            case "cactus" -> Blocks.CACTUS.defaultBlockState();
            case "sugar_cane" -> Blocks.SUGAR_CANE.defaultBlockState();
            default -> throw new IllegalArgumentException(id);
        };
    }

    private static int maxAge(IntegerProperty age) {
        return Collections.max(age.getPossibleValues());
    }

    private static int minAge(IntegerProperty age) {
        return Collections.min(age.getPossibleValues());
    }
}
