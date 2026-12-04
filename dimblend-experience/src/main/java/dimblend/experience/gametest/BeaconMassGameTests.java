package dimblend.experience.gametest;

import com.mojang.logging.LogUtils;

import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * 信标 4 kpg（Item 14）的运行时验证：本模组往 {@code sable:super_heavy} 里加的
 * {@code minecraft:beacon} 必须真的落到方块 tag 上（资源文件写错路径/被
 * {@code replace:true} 顶掉都会在这里红）。
 *
 * <p>Sable 缺席时 SKIP——那个 tag 是 Sable 的命名空间，没装就无从验证重量表。</p>
 */
@PrefixGameTestTemplate(false)
public final class BeaconMassGameTests {

    private static final String TEMPLATE = "treasure_shell_x";
    private static final String NAMESPACE = "dimblend_experience";

    private BeaconMassGameTests() {
    }

    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 100,
            batch = "e5c_beacon_mass")
    public static void beaconLandsInSableSuperHeavyTag(GameTestHelper helper) {
        if (!ModList.get().isLoaded("sable")) {
            LogUtils.getLogger().warn("[beacon mass gametest] SKIPPED: sable 不在场，无法验证 super_heavy tag");
            helper.succeed();
            return;
        }
        TagKey<Block> superHeavy = TagKey.create(Registries.BLOCK,
                ResourceLocation.fromNamespaceAndPath("sable", "super_heavy"));
        helper.assertTrue(Blocks.BEACON.defaultBlockState().is(superHeavy),
                "minecraft:beacon must be in #sable:super_heavy (=> sable:mass 4.0 kpg)");
        helper.assertTrue(!Blocks.STONE.defaultBlockState().is(superHeavy),
                "#sable:super_heavy must stay a small curated list, stone must not be heavy");
        helper.succeed();
    }
}
