package dimblend.experience.gametest;

import com.momosoftworks.coldsweat.api.util.Temperature;
import com.momosoftworks.coldsweat.common.block.HearthBottomBlock;
import com.momosoftworks.coldsweat.common.blockentity.HearthBlockEntity;
import com.momosoftworks.coldsweat.common.capability.handler.EntityTempManager;
import com.momosoftworks.coldsweat.core.init.ModBlocks;
import com.momosoftworks.coldsweat.core.init.ModEffects;
import dimblend.experience.DimBlend;
import dimblend.experience.mixin.PlayerListProbeDataAccessor;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Cold Sweat 2.4.2 壁炉扩散防占坑毒死（{@code HearthSpreadNoPoisonMixin}）的 4 场景 GameTest 验收。
 *
 * <p>运行命令：{@code ./gradlew :dimblend-experience:runGameTestServer -PwithE5c}</p>
 */
@PrefixGameTestTemplate(false)
public final class HearthSpreadNoPoisonGameTests {

    private static final String TEMPLATE = "hearth_spread_12x12x8";
    private static final String NAMESPACE = DimBlend.MODID;
    private static final String BATCH = "hearth_spread_no_poison";
    private static final int SPREAD_WAIT_TICKS = 80;

    private HearthSpreadNoPoisonGameTests() {
    }

    /** 场景 1：密闭包间无洞时，包间内不被温暖覆盖，且隔墙块仍记录在 {@code pathLookup} 中（保留破墙重算）。 */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, batch = BATCH, timeoutTicks = 200)
    public static void hearthSealedCompartmentStaysIsolated(GameTestHelper helper) {
        BlockPos origin = new BlockPos(1, 2, 1);
        buildBoxRoom(helper, origin, 9, 4, 5, Blocks.STONE);
        // 在 x = origin.x + 4 建整面实心隔墙（无洞）
        for (int y = 1; y <= 3; y++) {
            for (int z = 1; z <= 3; z++) {
                helper.setBlock(origin.offset(4, y, z), Blocks.STONE);
            }
        }
        BlockPos hearthPos = origin.offset(2, 1, 2);
        placeLitHeatingHearth(helper, hearthPos);

        BlockPos wallAbs = helper.absolutePos(origin.offset(4, 2, 2));
        BlockPos insideAbs = helper.absolutePos(origin.offset(6, 1, 2));
        ServerPlayer target = spawnColdPlayer(helper, origin.offset(6, 1, 2));

        helper.runAfterDelay(SPREAD_WAIT_TICKS, () -> {
            try {
                HearthBlockEntity hearth = (HearthBlockEntity) helper.getBlockEntity(hearthPos);
                helper.assertTrue(hearth != null, "HearthBlockEntity must exist");
                helper.assertTrue(hearth.getPathLookup().contains(wallAbs),
                        "Adjacent partition wall block must stay in pathLookup so breaking it triggers rebuild");
                helper.assertFalse(hearth.areaContainsEntity(target),
                        "Sealed compartment with no hole must not be warmed");
                helper.assertFalse(hearth.getPathLookup().contains(insideAbs),
                        "Air inside sealed compartment must not be in pathLookup");
                helper.assertFalse(target.hasEffect(ModEffects.WARMTH),
                        "Player inside sealed compartment must not receive cold_sweat:warmth");
            } finally {
                removePlayer(helper.getLevel(), target);
            }
            helper.succeed();
        });
    }

    /** 场景 2：包间隔墙顶部 y+3 开 1×1 洞（原版 2.4.2 必毒死场景）→ 修复后包间全面覆盖且玩家获 Warmth。 */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, batch = BATCH, timeoutTicks = 200)
    public static void hearthCompartmentTopOneByOneHoleReceivesWarmth(GameTestHelper helper) {
        BlockPos origin = new BlockPos(1, 2, 1);
        buildBoxRoom(helper, origin, 9, 4, 5, Blocks.STONE);
        for (int y = 1; y <= 3; y++) {
            for (int z = 1; z <= 3; z++) {
                helper.setBlock(origin.offset(4, y, z), Blocks.STONE);
            }
        }
        // 在隔墙顶部 y+3 (相对 origin y=3) 开 1×1 洞
        helper.setBlock(origin.offset(4, 3, 2), Blocks.AIR);

        BlockPos hearthPos = origin.offset(2, 1, 2);
        placeLitHeatingHearth(helper, hearthPos);
        ServerPlayer target = spawnColdPlayer(helper, origin.offset(6, 1, 2));

        helper.runAfterDelay(SPREAD_WAIT_TICKS, () -> {
            try {
                HearthBlockEntity hearth = (HearthBlockEntity) helper.getBlockEntity(hearthPos);
                helper.assertTrue(hearth != null, "HearthBlockEntity must exist");
                helper.assertTrue(hearth.areaContainsEntity(target),
                        "Compartment with top 1x1 hole must receive hearth warmth without being poisoned");
                helper.assertTrue(target.hasEffect(ModEffects.WARMTH),
                        "Player inside compartment with top 1x1 hole must receive cold_sweat:warmth");
            } finally {
                removePlayer(helper.getLevel(), target);
            }
            helper.succeed();
        });
    }

    /** 场景 3：双层结构 + 两侧有墙的 1 格宽楼梯（原版 2.4.2 二楼 0 覆盖）→ 二楼地板层与楼梯井均获 Warmth。 */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, batch = BATCH, timeoutTicks = 240)
    public static void hearthTwoStoryWalledStairsReachSecondFloor(GameTestHelper helper) {
        BlockPos origin = new BlockPos(1, 2, 1);
        // 建 9x8x5 的封闭双层盒（1F: y=1..3, 2F楼板: y=4, 2F: y=5..7, 屋顶: y=8）
        buildBoxRoom(helper, origin, 9, 8, 5, Blocks.STONE);
        // 2F 楼板 y=4（先全铺）
        for (int x = 1; x <= 7; x++) {
            for (int z = 1; z <= 3; z++) {
                helper.setBlock(origin.offset(x, 4, z), Blocks.STONE);
            }
        }
        // 在 z=2 通道 x=4..7 建两侧有墙的 1 格宽楼梯井（z=1 和 z=3 在 x=4..6 放侧墙）
        for (int x = 4; x <= 6; x++) {
            helper.setBlock(origin.offset(x, 4, 2), Blocks.AIR); // 开口楼梯井
            for (int y = 1; y <= 3; y++) {
                helper.setBlock(origin.offset(x, y, 1), Blocks.STONE);
                helper.setBlock(origin.offset(x, y, 3), Blocks.STONE);
            }
        }
        BlockState eastStair = Blocks.STONE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST);
        helper.setBlock(origin.offset(4, 1, 2), eastStair);
        helper.setBlock(origin.offset(5, 2, 2), eastStair);
        helper.setBlock(origin.offset(6, 3, 2), eastStair);
        helper.setBlock(origin.offset(7, 4, 2), eastStair);

        BlockPos hearthPos = origin.offset(2, 1, 2);
        placeLitHeatingHearth(helper, hearthPos);
        ServerPlayer secondFloorTarget = spawnColdPlayer(helper, origin.offset(2, 5, 2));

        helper.runAfterDelay(100, () -> {
            try {
                HearthBlockEntity hearth = (HearthBlockEntity) helper.getBlockEntity(hearthPos);
                helper.assertTrue(hearth != null, "HearthBlockEntity must exist");
                helper.assertTrue(hearth.areaContainsEntity(secondFloorTarget),
                        "2F above walled 1-wide stairs must be warmed without floor/stair poisoning");
                helper.assertTrue(secondFloorTarget.hasEffect(ModEffects.WARMTH),
                        "2F player must receive cold_sweat:warmth");
            } finally {
                removePlayer(helper.getLevel(), secondFloorTarget);
            }
            helper.succeed();
        });
    }

    /** 场景 4：2F 露天露台（无屋顶，canSeeSky == true）与室内相邻 → 室内获暖、露天露台仍不获暖。 */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, batch = BATCH, timeoutTicks = 200, skyAccess = true)
    public static void hearthOpenSkyTerraceRemainsExcluded(GameTestHelper helper) {
        BlockPos origin = new BlockPos(1, 2, 1);
        buildBoxRoom(helper, origin, 9, 4, 5, Blocks.STONE);
        // 把东半边 x=5..8 的屋顶挖空（变成露天露台）
        for (int x = 5; x <= 8; x++) {
            for (int z = 0; z <= 4; z++) {
                helper.setBlock(origin.offset(x, 4, z), Blocks.AIR);
            }
        }
        BlockPos hearthPos = origin.offset(2, 1, 2);
        placeLitHeatingHearth(helper, hearthPos);
        ServerPlayer indoorTarget = spawnColdPlayer(helper, origin.offset(3, 1, 2));
        ServerPlayer terraceTarget = spawnColdPlayer(helper, origin.offset(6, 1, 2));

        helper.runAfterDelay(SPREAD_WAIT_TICKS, () -> {
            try {
                HearthBlockEntity hearth = (HearthBlockEntity) helper.getBlockEntity(hearthPos);
                helper.assertTrue(hearth != null, "HearthBlockEntity must exist");
                helper.assertTrue(hearth.areaContainsEntity(indoorTarget),
                        "Covered indoor side must be in hearth area");
                helper.assertTrue(indoorTarget.hasEffect(ModEffects.WARMTH),
                        "Covered indoor player must receive cold_sweat:warmth");
                helper.assertFalse(hearth.areaContainsEntity(terraceTarget),
                        "Open-sky terrace must remain excluded by canSeeSky");
                helper.assertFalse(terraceTarget.hasEffect(ModEffects.WARMTH),
                        "Open-sky terrace player must not receive cold_sweat:warmth");
            } finally {
                removePlayer(helper.getLevel(), indoorTarget);
                removePlayer(helper.getLevel(), terraceTarget);
            }
            helper.succeed();
        });
    }

    private static void buildBoxRoom(GameTestHelper helper, BlockPos origin, int sx, int sy, int sz, Block wall) {
        for (int x = 0; x < sx; x++) {
            for (int y = 0; y <= sy; y++) {
                for (int z = 0; z < sz; z++) {
                    boolean shell = x == 0 || x == sx - 1 || y == 0 || y == sy || z == 0 || z == sz - 1;
                    helper.setBlock(origin.offset(x, y, z), shell ? wall : Blocks.AIR);
                }
            }
        }
    }

    private static void placeLitHeatingHearth(GameTestHelper helper, BlockPos bottomPos) {
        BlockState bottom = ModBlocks.HEARTH_BOTTOM.get().defaultBlockState()
                .setValue(HearthBottomBlock.FACING, Direction.NORTH);
        BlockState top = ModBlocks.HEARTH_TOP.get().defaultBlockState();
        helper.setBlock(bottomPos, bottom);
        helper.setBlock(bottomPos.above(), top);
        // 加热红石侧：FACING = NORTH 时 EAST/SOUTH 为加热侧，放南侧红石块避免阻塞东向通路
        helper.setBlock(bottomPos.south(), Blocks.REDSTONE_BLOCK);
        if (helper.getBlockEntity(bottomPos) instanceof HearthBlockEntity hearth) {
            hearth.setHotFuel(1000, true);
            hearth.checkInputSignal();
        }
    }

    private static ServerPlayer spawnColdPlayer(GameTestHelper helper, BlockPos relPos) {
        ServerLevel level = helper.getLevel();
        BlockPos abs = helper.absolutePos(relPos);
        ServerPlayer player = BedRestGameTests.player(helper);
        player.setInvulnerable(true);
        player.setPos(abs.getX() + 0.5, abs.getY(), abs.getZ() + 0.5);
        EntityTempManager.getTemperatureCap(player).ifPresent(cap -> {
            cap.setTrait(Temperature.Trait.FREEZING_POINT, -1.0);
            cap.setTrait(Temperature.Trait.WORLD, -5.0);
            cap.setTrait(Temperature.Trait.BURNING_POINT, 1.0);
        });
        level.addNewPlayer(player);
        return player;
    }

    private static void removePlayer(ServerLevel level, ServerPlayer player) {
        if (player == null) {
            return;
        }
        level.removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
        player.getAdvancements().stopListening();
        player.connection = null;
        PlayerListProbeDataAccessor playerList = (PlayerListProbeDataAccessor) level.getServer().getPlayerList();
        UUID id = player.getUUID();
        playerList.dimblend$advancements().remove(id);
        playerList.dimblend$stats().remove(id);
    }
}
