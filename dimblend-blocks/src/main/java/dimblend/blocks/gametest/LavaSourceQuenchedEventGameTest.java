package dimblend.blocks.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import dimblend.blocks.api.LavaSourceQuenchedEvent;
import dimblend.blocks.fragile.FragileStones;
import dimblend.blocks.fragile.WaterBucketLavaQuench;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * {@link LavaSourceQuenchedEvent} 的触发口径 GameTest（1207 锁定 API）。
 *
 * <p>正例两条：右键岩浆<b>源头</b>（水桶）、右键岩浆<b>流</b>并回溯到 16 格内的上游源头（蓝冰），
 * 都必须且只发一次事件，{@code sourcePos} 是源头那一格、{@code player} 是真实玩家、
 * {@code viaBlueIce} 跟着道具走。</p>
 *
 * <p>反例两条：孤立岩浆流（回溯不到源头）与消防喷头水雾（{@code quenchAsBlueIce}，无玩家归属）
 * 都会固化方块，但<b>不得</b>发事件——这两条正是"只报源头、不报流"的边界。</p>
 *
 * <p>为什么这里要真造一个 {@link ServerPlayer}：事件 API 把归属钉死成 {@code ServerPlayer}
 * （{@code makeMockPlayer} 只是 {@code Player} 匿名子类），不造真玩家就测不到发货。
 * 造好即用、不入玩家列表：只在构造期读一次统计/进度文件，{@code inventoryMenu} 没有
 * synchronizer（{@code sendAllDataToRemote} 因此是空操作），不会发包也不会被 tick。</p>
 */
@PrefixGameTestTemplate(false)
public final class LavaSourceQuenchedEventGameTest {

    private static final int LAVA_Y = 1;
    private static final BlockPos CENTER = new BlockPos(4, LAVA_Y, 4);

    @GameTest(template = "empty_9x5x9", templateNamespace = "dimblend_blocks")
    public static void waterBucketOnSourcePostsOneEventForClickedSource(GameTestHelper helper) {
        clearWorkspace(helper);
        ServerLevel level = helper.getLevel();
        BlockPos sourceAbsolute = helper.absolutePos(CENTER);
        level.setBlockAndUpdate(sourceAbsolute, Blocks.LAVA.defaultBlockState());

        ServerPlayer player = newServerPlayer(helper);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WATER_BUCKET));
        aimStraightDownAtCenter(helper, player);

        QuenchRecorder recorder = QuenchRecorder.install();
        try {
            postRightClickBlock(player, sourceAbsolute);
            LavaSourceQuenchedEvent event = recorder.requireSingle();
            if (!event.getSourcePos().equals(sourceAbsolute)) {
                throw new GameTestAssertException("源头命中时 sourcePos 必须是右键的那一格，实际 " + event.getSourcePos());
            }
            if (event.getPlayer() != player) {
                throw new GameTestAssertException("事件必须挂到触发它的服务端玩家上");
            }
            if (event.getLevel() != level) {
                throw new GameTestAssertException("事件维度必须是执行固化的服务端维度");
            }
            if (event.isViaBlueIce()) {
                throw new GameTestAssertException("水桶冷却的 viaBlueIce 应为 false");
            }
        } finally {
            recorder.uninstall();
        }
        if (!level.getBlockState(sourceAbsolute).is(Blocks.OBSIDIAN)) {
            throw new GameTestAssertException("源头应被固化为黑曜石");
        }
        helper.succeed();
    }

    @GameTest(template = "empty_9x5x9", templateNamespace = "dimblend_blocks")
    public static void blueIceOnFlowPostsEventForTracedUpstreamSource(GameTestHelper helper) {
        clearWorkspace(helper);
        ServerLevel level = helper.getLevel();
        BlockPos sourceRel = CENTER.offset(-3, 0, 0);
        level.setBlockAndUpdate(helper.absolutePos(sourceRel), Blocks.LAVA.defaultBlockState());
        level.setBlockAndUpdate(helper.absolutePos(CENTER.offset(-2, 0, 0)),
                Blocks.LAVA.defaultBlockState().setValue(LiquidBlock.LEVEL, 2));
        level.setBlockAndUpdate(helper.absolutePos(CENTER.offset(-1, 0, 0)),
                Blocks.LAVA.defaultBlockState().setValue(LiquidBlock.LEVEL, 4));
        BlockPos clickedAbsolute = helper.absolutePos(CENTER);
        level.setBlockAndUpdate(clickedAbsolute, Blocks.LAVA.defaultBlockState().setValue(LiquidBlock.LEVEL, 6));

        ServerPlayer player = newServerPlayer(helper);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BLUE_ICE, 3));
        aimStraightDownAtCenter(helper, player);

        QuenchRecorder recorder = QuenchRecorder.install();
        try {
            postRightClickBlock(player, clickedAbsolute);
            LavaSourceQuenchedEvent event = recorder.requireSingle();
            if (!event.getSourcePos().equals(helper.absolutePos(sourceRel))) {
                throw new GameTestAssertException(
                        "沿流回溯时 sourcePos 必须是上游源头 " + helper.absolutePos(sourceRel) + "，实际 " + event.getSourcePos());
            }
            if (!event.isViaBlueIce()) {
                throw new GameTestAssertException("蓝冰冷却的 viaBlueIce 应为 true");
            }
            if (event.getPlayer() != player) {
                throw new GameTestAssertException("事件必须挂到触发它的服务端玩家上");
            }
        } finally {
            recorder.uninstall();
        }
        if (!level.getBlockState(helper.absolutePos(sourceRel)).is(Blocks.OBSIDIAN)) {
            throw new GameTestAssertException("回溯到的上游源头应被固化为黑曜石");
        }
        helper.succeed();
    }

    @GameTest(template = "empty_9x5x9", templateNamespace = "dimblend_blocks")
    public static void orphanFlowSolidifiesWithoutPostingEvent(GameTestHelper helper) {
        clearWorkspace(helper);
        ServerLevel level = helper.getLevel();
        BlockPos clickedAbsolute = helper.absolutePos(CENTER);
        level.setBlockAndUpdate(clickedAbsolute, Blocks.LAVA.defaultBlockState().setValue(LiquidBlock.LEVEL, 2));

        ServerPlayer player = newServerPlayer(helper);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WATER_BUCKET));
        aimStraightDownAtCenter(helper, player);

        QuenchRecorder recorder = QuenchRecorder.install();
        try {
            postRightClickBlock(player, clickedAbsolute);
            recorder.requireEmpty("孤立岩浆流没有源头，不应发 LavaSourceQuenchedEvent");
        } finally {
            recorder.uninstall();
        }
        if (!level.getBlockState(clickedAbsolute).is(FragileStones.FRAGILE_STONE.get())) {
            throw new GameTestAssertException("孤立岩浆流应被写成易碎石头");
        }
        helper.succeed();
    }

    @GameTest(template = "empty_9x5x9", templateNamespace = "dimblend_blocks")
    public static void sprinklerBlueIcePathSolidifiesWithoutPostingEvent(GameTestHelper helper) {
        clearWorkspace(helper);
        ServerLevel level = helper.getLevel();
        BlockPos sourceAbsolute = helper.absolutePos(CENTER);
        level.setBlockAndUpdate(sourceAbsolute, Blocks.LAVA.defaultBlockState());

        QuenchRecorder recorder = QuenchRecorder.install();
        try {
            if (!WaterBucketLavaQuench.quenchAsBlueIce(level, sourceAbsolute)) {
                throw new GameTestAssertException("喷头水雾应能按蓝冰口径固化岩浆源头");
            }
            recorder.requireEmpty("消防喷头没有玩家归属，不应发 LavaSourceQuenchedEvent");
        } finally {
            recorder.uninstall();
        }
        if (!level.getBlockState(sourceAbsolute).is(Blocks.OBSIDIAN)) {
            throw new GameTestAssertException("喷头路径下源头应被固化为黑曜石");
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ 工具

    /**
     * 真造一个服务端玩家：事件 API 只收 {@code ServerPlayer}，{@code makeMockPlayer} 不满足。
     *
     * <p>不调用 {@code PlayerList#placeNewPlayer}——那会发登录包、把玩家塞进 tick 列表；
     * 这里只要一个能读统计/进度、能拿主手物品的实例。</p>
     */
    private static ServerPlayer newServerPlayer(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        return new ServerPlayer(level.getServer(), level,
                new GameProfile(UUID.randomUUID(), "dimblend-quench-test"),
                ClientInformation.createDefault());
    }

    private static void postRightClickBlock(Player player, BlockPos clickedAbsolute) {
        PlayerInteractEvent.RightClickBlock event = new PlayerInteractEvent.RightClickBlock(
                player, InteractionHand.MAIN_HAND, clickedAbsolute,
                new BlockHitResult(Vec3.atBottomCenterOf(clickedAbsolute).add(0.0, 1.0, 0.0),
                        Direction.UP, clickedAbsolute, false));
        NeoForge.EVENT_BUS.post(event);
        if (!event.isCanceled()) {
            throw new GameTestAssertException("水桶/蓝冰冷却岩浆必须取消原版交互，实际未取消");
        }
    }

    private static void aimStraightDownAtCenter(GameTestHelper helper, Player player) {
        BlockPos absolute = helper.absolutePos(CENTER);
        player.setPos(absolute.getX() + 0.5D, absolute.getY() + 1.0D, absolute.getZ() + 0.5D);
        player.setYRot(0.0F);
        player.setXRot(90.0F);
    }

    private static void clearWorkspace(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                for (int dy = 0; dy <= 3; dy++) {
                    level.setBlockAndUpdate(helper.absolutePos(CENTER.offset(dx, dy, dz)), Blocks.AIR.defaultBlockState());
                }
            }
        }
    }

    /** 事件收集器：注册到 {@code NeoForge.EVENT_BUS}，用完必须 {@link #uninstall()}。 */
    public static final class QuenchRecorder {

        private final List<LavaSourceQuenchedEvent> events = new ArrayList<>();

        public static QuenchRecorder install() {
            QuenchRecorder recorder = new QuenchRecorder();
            NeoForge.EVENT_BUS.register(recorder);
            return recorder;
        }

        public void uninstall() {
            NeoForge.EVENT_BUS.unregister(this);
            this.events.clear();
        }

        @SubscribeEvent
        public void onLavaSourceQuenched(LavaSourceQuenchedEvent event) {
            this.events.add(event);
        }

        public LavaSourceQuenchedEvent requireSingle() {
            if (this.events.size() != 1) {
                throw new GameTestAssertException("应恰好发 1 次 LavaSourceQuenchedEvent，实际 " + this.events.size() + " 次");
            }
            return this.events.get(0);
        }

        public void requireEmpty(String message) {
            if (!this.events.isEmpty()) {
                throw new GameTestAssertException(message + "，实际发了 " + this.events.size() + " 次");
            }
        }
    }

    private LavaSourceQuenchedEventGameTest() {
    }
}
