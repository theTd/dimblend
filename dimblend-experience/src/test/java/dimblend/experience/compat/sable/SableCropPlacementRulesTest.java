package dimblend.experience.compat.sable;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.world.level.block.BambooSaplingBlock;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.ChorusFlowerBlock;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FlowerBlock;
import net.minecraft.world.level.block.GrowingPlantBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.TallGrassBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.WaterlilyBlock;
import org.junit.jupiter.api.Test;

/**
 * 「Sable 子层级里哪些方块的放置预测要关掉」的自检。
 *
 * <p>只碰 {@link Class} 对象与纯布尔核心，<b>不碰任何 {@code Blocks.*} 实例</b>：
 * 注册表没 {@code Bootstrap} 起来时 {@code new ItemStack}/{@code Blocks.X} 会 NPE
 * （dimblend-dev skill §4.1 / §8.81），而 {@code Class} 字面量与
 * {@link Class#isAssignableFrom(Class)} 都不会触发 {@code <clinit>}。</p>
 *
 * <p>覆盖三件事：</p>
 * <ol>
 *   <li>{@code shouldDefer} 是严格「与」：只有「在子层级里」且「放下去要问环境」同时成立才推迟；</li>
 *   <li>原版作物/树苗/花/蘑菇/高草/睡莲全部走 {@code BushBlock} 这一条（模组作物继承它们自动命中）；</li>
 *   <li>甘蔗 / 仙人掌 / 竹子 / 藤 / 缠怨藤系 / 发光地衣在原版里不继承 {@code BushBlock}，
 *       必须靠单列的那几条兜住——漏一条就等于那类方块还会闪幽灵。</li>
 * </ol>
 */
class SableCropPlacementRulesTest {

    @Test
    void shouldDeferNeedsBothFlags() {
        assertTrue(SableCropPlacementRules.shouldDefer(true, true), "子层级里的作物才推迟预测");
        assertFalse(SableCropPlacementRules.shouldDefer(false, true), "普通世界里原样即时放置");
        assertFalse(SableCropPlacementRules.shouldDefer(true, false), "子层级里的普通方块照旧即时放置");
        assertFalse(SableCropPlacementRules.shouldDefer(false, false));
    }

    @Test
    void missingBlockNeverDefers() {
        assertFalse(SableCropPlacementRules.isLightSensitive(null), "null 一律放行，绝不 NPE");
        assertFalse(SableCropPlacementRules.isEnvironmentDependent(null), "null 类同样放行");
    }

    @Test
    void vanillaCropsAreBushBlocks() {
        assertTrue(BushBlock.class.isAssignableFrom(CropBlock.class), "CropBlock extends BushBlock");
        assertTrue(BushBlock.class.isAssignableFrom(StemBlock.class), "南瓜/西瓜梗 extends BushBlock");
        assertTrue(BushBlock.class.isAssignableFrom(SaplingBlock.class), "树苗 extends BushBlock");
        assertTrue(BushBlock.class.isAssignableFrom(FlowerBlock.class), "花 extends BushBlock");
        assertTrue(BushBlock.class.isAssignableFrom(MushroomBlock.class), "蘑菇 extends BushBlock");
        assertTrue(BushBlock.class.isAssignableFrom(TallGrassBlock.class), "高草 extends BushBlock");
        assertTrue(BushBlock.class.isAssignableFrom(WaterlilyBlock.class), "睡莲 extends BushBlock");
    }

    @Test
    void cropHierarchyAloneIsEnough() {
        assertTrue(SableCropPlacementRules.isEnvironmentDependent(CropBlock.class));
        assertTrue(SableCropPlacementRules.isEnvironmentDependent(StemBlock.class));
        assertTrue(SableCropPlacementRules.isEnvironmentDependent(SaplingBlock.class));
        assertTrue(SableCropPlacementRules.isEnvironmentDependent(FlowerBlock.class));
        assertTrue(SableCropPlacementRules.isEnvironmentDependent(MushroomBlock.class));
        assertTrue(SableCropPlacementRules.isEnvironmentDependent(TallGrassBlock.class));
        assertTrue(SableCropPlacementRules.isEnvironmentDependent(WaterlilyBlock.class));
        assertTrue(SableCropPlacementRules.isEnvironmentDependent(BushBlock.class),
                "抽象基类自己也该判 true（模组可能直接继承它）");
    }

    @Test
    void environmentDependentBlocksOutsideBushBlockAreListed() {
        assertFalse(BushBlock.class.isAssignableFrom(SugarCaneBlock.class), "甘蔗不是 BushBlock，靠单列兜住");
        assertFalse(BushBlock.class.isAssignableFrom(CactusBlock.class), "仙人掌不是 BushBlock");
        assertFalse(BushBlock.class.isAssignableFrom(BambooStalkBlock.class), "竹子不是 BushBlock");
        assertFalse(BushBlock.class.isAssignableFrom(VineBlock.class), "藤不是 BushBlock");
        assertFalse(BushBlock.class.isAssignableFrom(GrowingPlantBlock.class), "缠怨藤/垂泪藤不是 BushBlock");
        assertFalse(BushBlock.class.isAssignableFrom(MultifaceBlock.class), "发光地衣不是 BushBlock");

        assertTrue(SableCropPlacementRules.isEnvironmentDependent(SugarCaneBlock.class));
        assertTrue(SableCropPlacementRules.isEnvironmentDependent(CactusBlock.class));
        assertTrue(SableCropPlacementRules.isEnvironmentDependent(BambooStalkBlock.class));
        assertTrue(SableCropPlacementRules.isEnvironmentDependent(BambooSaplingBlock.class));
        assertTrue(SableCropPlacementRules.isEnvironmentDependent(ChorusFlowerBlock.class));
        assertTrue(SableCropPlacementRules.isEnvironmentDependent(CocoaBlock.class));
        assertTrue(SableCropPlacementRules.isEnvironmentDependent(VineBlock.class));
        assertTrue(SableCropPlacementRules.isEnvironmentDependent(GrowingPlantBlock.class));
        assertTrue(SableCropPlacementRules.isEnvironmentDependent(MultifaceBlock.class));
    }

    @Test
    void plainBlocksStayOnTheFastPath() {
        assertFalse(SableCropPlacementRules.isEnvironmentDependent(Block.class), "基类不能整片命中，否则列车搭方块全变卡");
        assertFalse(SableCropPlacementRules.isEnvironmentDependent(SlabBlock.class), "台阶这类普通建材不该被牵连");
        assertFalse(SableCropPlacementRules.isEnvironmentDependent(Object.class), "与 Block 无关的类一律 false");
    }

    @Test
    void emptyWorldIsNeverASubLevel() {
        assertFalse(SableCropPlacementRules.isInsideSubLevel(null, null), "null level/pos 必须放行");
    }
}
