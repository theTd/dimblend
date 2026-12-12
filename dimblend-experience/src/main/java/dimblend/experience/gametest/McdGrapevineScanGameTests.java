package dimblend.experience.gametest;

import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import com.mojang.logging.LogUtils;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.placement.EnvironmentScanPlacement;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * 诡异/绯红葡萄藤 {@code environment_scan} 穿透 mcd 菌盖覆盖层的实机验证（FP1 §3）。
 *
 * <p>直接从 placed feature 注册表取出 kaleidoscope 的 {@code *_grapevine_lower}，用它真实的
 * {@link EnvironmentScanPlacement} 在测试世界里跑 {@code getPositions}：起点先放一块普通方块，
 * 扫描必须照旧停住；再把起点换成 mcd 的 hanging/fluff、上方放 wart 方块，扫描必须穿过去
 * 返回 wart 所在格。两组断言一起证明"只放宽 mcd 覆盖层，没有放宽其它方块"。</p>
 *
 * <p>mcd 或 kaleidoscope 缺失时整类不注册（见 {@code DimBlend#onRegisterGameTests}），
 * 这里仍保留运行期 SKIP 兜底，避免手工注册时假绿。</p>
 */
@GameTestHolder("dimblend_experience")
@PrefixGameTestTemplate(false)
public final class McdGrapevineScanGameTests {

    @GameTest(template = "empty", timeoutTicks = 60)
    public static void warpedGrapevineScanCrossesMcdCover(GameTestHelper helper) {
        runCoverScan(helper, "kaleidoscope_dim_wine:warped_grapevine_lower",
                "mcd_d_nether:warped_wart_hanging", Blocks.WARPED_WART_BLOCK);
    }

    @GameTest(template = "empty", timeoutTicks = 60)
    public static void crimsonGrapevineScanCrossesMcdCover(GameTestHelper helper) {
        runCoverScan(helper, "kaleidoscope_dim_wine:crimson_grapevine_lower",
                "mcd_d_nether:nether_wart_fluff", Blocks.NETHER_WART_BLOCK);
    }

    private static void runCoverScan(GameTestHelper helper, String featureId, String coverId, Block target) {
        if (!ModList.get().isLoaded("kaleidoscope_dim_wine") || !ModList.get().isLoaded("mcd_d_nether")) {
            LogUtils.getLogger().warn("[grapevine gametest] SKIPPED: 需要 kaleidoscope_dim_wine + mcd_d_nether");
            helper.succeed();
            return;
        }
        Block cover = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(coverId));
        helper.assertTrue(cover != Blocks.AIR, "mcd cover block is missing: " + coverId);
        EnvironmentScanPlacement scan = environmentScan(helper, featureId);
        helper.assertTrue(scan != null, featureId + " must contain an environment_scan placement");

        ServerLevel level = helper.getLevel();
        BlockPos originRel = new BlockPos(2, 1, 2);
        BlockPos aboveRel = originRel.above();
        BlockPos origin = helper.absolutePos(originRel);

        // 负向对照：非覆盖方块仍必须截断扫描（放宽只针对 mcd 的 hanging/fluff）。
        helper.setBlock(originRel, Blocks.DIRT);
        helper.setBlock(aboveRel, target);
        helper.assertTrue(find(level, scan, origin) == null,
                featureId + " must still stop on a non-cover block");

        helper.setBlock(originRel, cover);
        BlockPos found = find(level, scan, origin);
        helper.assertTrue(origin.above().equals(found),
                featureId + " must scan through " + coverId + " up to the wart at "
                        + origin.above() + ", found " + found);
        helper.succeed();
    }

    @Nullable
    private static BlockPos find(ServerLevel level, EnvironmentScanPlacement scan, BlockPos origin) {
        PlacementContext context = new PlacementContext(
                level, level.getChunkSource().getGenerator(), Optional.empty());
        return scan.getPositions(context, level.getRandom(), origin).findFirst().orElse(null);
    }

    @Nullable
    private static EnvironmentScanPlacement environmentScan(GameTestHelper helper, String featureId) {
        ServerLevel level = helper.getLevel();
        PlacedFeature placed = level.registryAccess()
                .registryOrThrow(Registries.PLACED_FEATURE)
                .getOptional(ResourceLocation.parse(featureId))
                .orElse(null);
        if (placed == null) {
            helper.assertTrue(false, "placed feature is missing: " + featureId);
            return null;
        }
        for (PlacementModifier modifier : placed.placement()) {
            if (modifier instanceof EnvironmentScanPlacement scan) {
                return scan;
            }
        }
        return null;
    }

    private McdGrapevineScanGameTests() {
    }
}
