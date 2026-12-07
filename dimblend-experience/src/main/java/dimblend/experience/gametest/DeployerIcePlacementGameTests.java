package dimblend.experience.gametest;

import java.util.List;

import com.simibubi.create.content.kinetics.deployer.DeployerFakePlayer;

import dimblend.experience.Config;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * 批次 1207 条目 5：冰放置禁令已解除，Create 机械手也能放置三种原版冰。
 * 这里故意把旧配置键 {@code icePlacementBan} 设为 true，验证禁令确实不再读取。
 * 引用 Create 类型，仅 Create 在场时注册。
 */
@GameTestHolder("dimblend_experience")
@PrefixGameTestTemplate(false)
public final class DeployerIcePlacementGameTests {

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience",
            timeoutTicks = 100, batch = "limited_water")
    public static void deployerCanPlaceAllIceAfterBanRetired(GameTestHelper helper) {
        GameTestSableRules.acquire();
        boolean iceBan = Config.ICE_PLACEMENT_BAN.get();
        Config.ICE_PLACEMENT_BAN.set(true);
        try {
            DeployerFakePlayer deployer = new DeployerFakePlayer(helper.getLevel(), null);
            LimitedWaterGameTests.Placement stone = LimitedWaterGameTests.tryPlaceIntoAir(helper, deployer, Items.STONE);
            helper.assertTrue(stone.placed(), "the Deployer still places other blocks (" + stone + ")");
            for (Item ice : List.of(Items.ICE, Items.PACKED_ICE, Items.BLUE_ICE)) {
                LimitedWaterGameTests.Placement placement = LimitedWaterGameTests.tryPlaceIntoAir(helper, deployer, ice);
                helper.assertTrue(placement.placed(),
                        "the Deployer must place " + ice + " after the ban is retired (" + placement + ")");
            }
            helper.succeed();
        } finally {
            Config.ICE_PLACEMENT_BAN.set(iceBan);
            GameTestSableRules.release();
        }
    }

    private DeployerIcePlacementGameTests() {
    }
}
