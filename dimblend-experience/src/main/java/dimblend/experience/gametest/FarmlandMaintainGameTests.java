package dimblend.experience.gametest;

import dimblend.experience.exploration.FarmlandMaintainRules;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * 干枯耕地保土 GameTest（2026-11-30）：
 * <ol>
 *   <li>干透的空耕地（{@code MOISTURE=0}）经 {@code randomTick} 仍正常退化为泥土；</li>
 *   <li>干透的作物耕地经 {@code randomTick} 保持干枯耕地不退化（校验 {@code FarmBlockMaintainMixin}
 *       在真实运行期正常注入且不破坏原版路径）；</li>
 *   <li>校验 {@link FarmlandMaintainRules#maintainsFarmland} 对空气/非作物方块返回 {@code false}、
 *       对作物/茎方块返回 {@code true}，且漏标 {@code #minecraft:maintains_farmland} 的
 *       {@code CropBlock} 分支返回 {@code true}。</li>
 * </ol>
 */
@GameTestHolder("dimblend_experience")
@PrefixGameTestTemplate(false)
public final class FarmlandMaintainGameTests {

    private static final String TEMPLATE = "item_drain_refill";
    private static final String NAMESPACE = "dimblend_experience";

    private FarmlandMaintainGameTests() {
    }

    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 40,
            batch = "farmland_maintain_under_crops")
    public static void dryFarmlandKeepsCropsAndDegradesWhenEmpty(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos emptyFarm = new BlockPos(0, 1, 0);
        BlockPos croppedFarm = new BlockPos(2, 1, 0);

        BlockState dryFarmland = Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 0);
        helper.setBlock(emptyFarm, dryFarmland);
        helper.setBlock(emptyFarm.above(), Blocks.AIR);

        helper.setBlock(croppedFarm, dryFarmland);
        helper.setBlock(croppedFarm.above(), Blocks.CARROTS.defaultBlockState());

        BlockPos emptyAbs = helper.absolutePos(emptyFarm);
        BlockPos croppedAbs = helper.absolutePos(croppedFarm);
        level.getBlockState(emptyAbs).randomTick(level, emptyAbs, level.getRandom());
        level.getBlockState(croppedAbs).randomTick(level, croppedAbs, level.getRandom());

        helper.assertTrue(level.getBlockState(emptyAbs).is(Blocks.DIRT),
                "dry farmland with nothing planted must still turn to dirt, got " + level.getBlockState(emptyAbs));
        helper.assertTrue(level.getBlockState(croppedAbs).is(Blocks.FARMLAND),
                "dry farmland under a crop must stay farmland, got " + level.getBlockState(croppedAbs));
        helper.assertTrue(level.getBlockState(croppedAbs.above()).is(Blocks.CARROTS),
                "crop above dry farmland must survive, got " + level.getBlockState(croppedAbs.above()));

        helper.assertTrue(!FarmlandMaintainRules.maintainsFarmland(Blocks.AIR.defaultBlockState()),
                "air must not maintain farmland");
        helper.assertTrue(!FarmlandMaintainRules.maintainsFarmland(Blocks.STONE.defaultBlockState()),
                "non-crop block must not maintain farmland");
        helper.assertTrue(FarmlandMaintainRules.maintainsFarmland(Blocks.CARROTS.defaultBlockState()),
                "crop block must maintain farmland");
        helper.assertTrue(FarmlandMaintainRules.maintainsFarmland(Blocks.MELON_STEM.defaultBlockState()),
                "stem block must maintain farmland");
        helper.assertTrue(FarmlandMaintainRules.shouldMaintain(false, false, true),
                "untagged CropBlock subclass must maintain farmland");

        helper.succeed();
    }
}
