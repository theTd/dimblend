package dimblend.blocks.gametest;

import java.lang.reflect.Method;

import dimblend.blocks.asphalt.AsphaltFloors;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * 沥青地板的两条服务端口径（决策 #6 {@code carpet_shape_stone_feel}）：
 * <ol>
 *   <li><b>行走手感与整块沥青一致</b>：脚踩 1/16 地板时 {@code Entity#getBlockSpeedFactor()}
 *       必须读到 1.25，而不是"因为矮就退回 1.0"。判定依据是 {@code Entity#getBlockSpeedFactor}
 *       先读 {@code blockPosition()}（原版 mcsrc-1.21.1 {@code Entity.java:835-843}，NeoForge 补丁源 851-855），
 *       1/16 高度不参与该判定；
 *       同一条反射入口在灵魂沙上必须读回 0.4，否则 1.25 的断言只是在确认方法返回常量。</li>
 *   <li><b>地毯支撑规则</b>：抽掉下方支撑，地板必须弹成掉落物
 *       （{@code CarpetBlock#updateShape} → 空气 → {@code Block#updateOrDestroy} → {@code destroyBlock(pos, true)}）。</li>
 * </ol>
 */
@PrefixGameTestTemplate(false)
public final class AsphaltFloorGameTest {

    private static final BlockPos SUPPORT = new BlockPos(1, 0, 1);
    private static final BlockPos FLOOR = SUPPORT.above();
    /** 锁定值：CDG {@code asphalt_block} 的 {@code speedFactor(1.25f)}，测试里写死，防注册常量漂移。 */
    private static final float EXPECTED_SPEED_FACTOR = 1.25F;

    @GameTest(template = "empty_3x3", templateNamespace = "dimblend_blocks")
    public static void standingOnAsphaltFloorReadsTheAsphaltSpeedFactor(GameTestHelper helper) {
        helper.setBlock(SUPPORT, Blocks.STONE.defaultBlockState());
        helper.setBlock(FLOOR, AsphaltFloors.ASPHALT_FLOOR.get().defaultBlockState());

        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        BlockPos floorAbsolute = helper.absolutePos(FLOOR);
        // 脚底落在地板顶面（1/16 = 0.0625）——这正是玩家踩在地毯上的真实姿态。
        player.setPos(floorAbsolute.getX() + 0.5D, floorAbsolute.getY() + 0.0625D, floorAbsolute.getZ() + 0.5D);
        player.setOnGround(true);

        BlockState feet = helper.getLevel().getBlockState(player.blockPosition());
        if (!feet.is(AsphaltFloors.ASPHALT_FLOOR.get())) {
            throw new GameTestAssertException(
                    "脚下方块必须是沥青地板，实际为 " + feet + "（实体坐标 " + player.blockPosition() + "）");
        }
        if (AsphaltFloors.ASPHALT_SPEED_FACTOR != EXPECTED_SPEED_FACTOR) {
            throw new GameTestAssertException("注册处的 speedFactor 偏离锁定值 " + EXPECTED_SPEED_FACTOR
                    + "，实际为 " + AsphaltFloors.ASPHALT_SPEED_FACTOR);
        }
        if (feet.getBlock().getSpeedFactor() != EXPECTED_SPEED_FACTOR) {
            throw new GameTestAssertException(
                    "沥青地板的 speedFactor 应为 " + EXPECTED_SPEED_FACTOR
                            + "，实际为 " + feet.getBlock().getSpeedFactor());
        }
        float factor = blockSpeedFactor(player);
        if (factor != EXPECTED_SPEED_FACTOR) {
            throw new GameTestAssertException(
                    "站在沥青地板上 getBlockSpeedFactor 应为 " + EXPECTED_SPEED_FACTOR
                            + "（与整块沥青一致），实际为 " + factor);
        }

        // 起跳离地后（脚底在 0.8 格高空中，getOnPos(0.500001) 会扫到地毯格）绝不能继续施加 1.25 加速。
        player.setPos(floorAbsolute.getX() + 0.5D, floorAbsolute.getY() + 0.8D, floorAbsolute.getZ() + 0.5D);
        player.setOnGround(false);
        float airborneFactor = blockSpeedFactor(player);
        if (airborneFactor != 1.0F) {
            throw new GameTestAssertException(
                    "起跳离地后在沥青地板上方 getBlockSpeedFactor 应回落至 1.0，实际为 " + airborneFactor);
        }

        // 负向对照：拆掉地板、把支撑换成灵魂沙（speedFactor 0.4），同一条反射入口必须读出 0.4。
        helper.setBlock(FLOOR, Blocks.AIR.defaultBlockState());
        helper.setBlock(SUPPORT, Blocks.SOUL_SAND.defaultBlockState());
        BlockPos supportAbsolute = helper.absolutePos(SUPPORT);
        player.setPos(supportAbsolute.getX() + 0.5D, supportAbsolute.getY() + 1.0D, supportAbsolute.getZ() + 0.5D);
        player.setOnGround(true);
        float control = blockSpeedFactor(player);
        if (control != Blocks.SOUL_SAND.getSpeedFactor()) {
            throw new GameTestAssertException(
                    "对照实验失败：站在灵魂沙上 getBlockSpeedFactor 应为 " + Blocks.SOUL_SAND.getSpeedFactor()
                            + "，实际为 " + control + "——说明反射入口没读到真实世界");
        }
        helper.succeed();
    }

    @GameTest(template = "empty_3x3", templateNamespace = "dimblend_blocks")
    public static void removingTheSupportDropsTheAsphaltFloor(GameTestHelper helper) {
        helper.setBlock(SUPPORT, Blocks.STONE.defaultBlockState());
        helper.setBlock(FLOOR, AsphaltFloors.ASPHALT_FLOOR.get().defaultBlockState());

        if (!helper.getLevel().destroyBlock(helper.absolutePos(SUPPORT), false)) {
            throw new GameTestAssertException("支撑方块应能被移除，实际 destroyBlock 返回 false");
        }

        helper.assertBlockPresent(Blocks.AIR, FLOOR);
        // 掉落物走战利品表（minecraft:survives_explosion），不经过玩家工具档位校验，
        // 因此"支撑被结构破坏 → 地板弹落"必须有 1 个沥青地板物品。
        helper.assertItemEntityCountIs(AsphaltFloors.ASPHALT_FLOOR_ITEM.get(), FLOOR, 2.0, 1);
        helper.succeed();
    }

    /**
     * {@code Entity#getBlockSpeedFactor()} 是 protected（原版 Entity.java:835，NeoForge 补丁源 851），
     * 而 GameTest 类在 {@code dimblend.blocks.gametest} 包下，只能反射调用；调用失败必须是测试失败，不能静默跳过。
     */
    private static float blockSpeedFactor(Entity entity) {
        try {
            Method method = Entity.class.getDeclaredMethod("getBlockSpeedFactor");
            method.setAccessible(true);
            return ((Float) method.invoke(entity)).floatValue();
        } catch (ReflectiveOperationException e) {
            throw new GameTestAssertException("反射调用 Entity#getBlockSpeedFactor 失败: " + e);
        }
    }

    private AsphaltFloorGameTest() {
    }
}
