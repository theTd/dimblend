package dimblend.blocks.gametest;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.redstone.link.LinkBehaviour;
import com.simibubi.create.content.redstone.link.LinkHandler;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlock;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlockEntity;
import dimblend.blocks.DimBlendBlocks;
import dimblend.blocks.compat.create.pullswitch.PullRingSwitchActiveHolds;
import dimblend.blocks.compat.create.pullswitch.PullRingSwitchBlock;
import dimblend.blocks.compat.create.pullswitch.PullRingSwitchBlockEntity;
import dimblend.blocks.compat.create.pullswitch.PullRingSwitches;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(DimBlendBlocks.MODID)
@PrefixGameTestTemplate(false)
public final class PullRingSwitchGameTest {
    private static final BlockPos SWITCH = new BlockPos(1, 1, 1);
    private static final BlockPos RECEIVER = new BlockPos(2, 1, 1);

    private PullRingSwitchGameTest() {
    }

    @GameTest(template = "empty_3x3", templateNamespace = DimBlendBlocks.MODID)
    public static void pullRingOnlyPlacesOnCeilingAndBreaksWithoutSupport(GameTestHelper helper) {
        helper.setBlock(SWITCH.above(), Blocks.STONE);
        helper.setBlock(SWITCH.west(), Blocks.STONE);
        helper.setBlock(SWITCH.below(), Blocks.STONE);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.setYRot(90);
        player.setItemInHand(InteractionHand.MAIN_HAND, PullRingSwitches.ITEM.get().getDefaultInstance());
        var item = player.getMainHandItem().getItem();

        item.useOn(useContext(helper, player, SWITCH.west(), Direction.EAST));
        helper.assertBlockState(SWITCH, BlockState::isAir, () -> "A side click placed a switch under a valid ceiling");
        item.useOn(useContext(helper, player, SWITCH.below(), Direction.UP));
        helper.assertBlockState(SWITCH, BlockState::isAir, () -> "A floor click placed a switch under a valid ceiling");
        helper.assertTrue(item.useOn(useContext(helper, player, SWITCH.above(), Direction.DOWN)).consumesAction(),
                "The switch must place on the underside of a ceiling");
        helper.assertBlockState(SWITCH, state -> state.is(PullRingSwitches.BLOCK.get())
                        && state.getValue(PullRingSwitchBlock.FACING) == Direction.WEST,
                () -> "Ceiling placement must follow the player's horizontal facing");
        helper.setBlock(SWITCH.above(), Blocks.AIR);
        helper.assertBlockState(SWITCH, BlockState::isAir, () -> "The switch remained after its ceiling was removed");
        helper.succeed();
    }

    @GameTest(template = "empty_3x3", templateNamespace = DimBlendBlocks.MODID)
    public static void pullRingWrenchRotatesOnlyHandle(GameTestHelper helper) {
        placeSwitch(helper);
        var blockEntity = switchEntity(helper);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        ItemStack wrench = AllItems.WRENCH.asStack();
        player.setItemInHand(InteractionHand.MAIN_HAND, wrench);
        var context = useContext(helper, player, SWITCH, Direction.NORTH);
        BlockState initial = helper.getBlockState(SWITCH);

        helper.assertTrue(initial.useItemOn(wrench, helper.getLevel(), player, InteractionHand.MAIN_HAND,
                switchHit(helper, 0.5, -0.49, 0.5)) == ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION,
                "The switch must give Create's wrench the click");
        helper.assertTrue(wrench.getItem().useOn(context).consumesAction(), "The wrench did not handle the click");
        helper.assertBlockState(SWITCH, state -> state == initial.cycle(PullRingSwitchBlock.HANDLE_ROTATED),
                () -> "The wrench must change only the handle's quarter turn");
        helper.assertTrue(!blockEntity.getBehaviour(LinkBehaviour.TYPE).isListening()
                && blockEntity.getTransmittedSignal() == 0, "Wrenching affected the link's mode or signal");
        wrench.getItem().useOn(context);
        helper.assertBlockState(SWITCH, state -> state == initial, () -> "A second turn did not restore the ring axis");

        player.setShiftKeyDown(true);
        wrench.getItem().useOn(context);
        helper.assertBlockState(SWITCH, BlockState::isAir, () -> "Sneak-wrenching did not dismantle the switch");
        helper.succeed();
    }

    @GameTest(template = "empty_3x3", templateNamespace = DimBlendBlocks.MODID)
    public static void pullRingTapLastsTwentyTicks(GameTestHelper helper) {
        placeSwitch(helper);
        var blockEntity = switchEntity(helper);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, Items.COBBLESTONE.getDefaultInstance());
        pull(helper, player);
        helper.assertTrue(blockEntity.getTransmittedSignal() == 15, "A tap must immediately transmit strength 15");
        helper.runAfterDelay(19, () ->
                helper.assertTrue(blockEntity.getTransmittedSignal() == 15, "The tap ended before tick 20"));
        helper.runAfterDelay(20, () ->
                helper.assertTrue(blockEntity.getTransmittedSignal() == 0, "The tap did not expire at tick 20"));
        helper.runAfterDelay(21, () -> {
            helper.assertBlockState(SWITCH, state -> !state.getValue(PullRingSwitchBlock.POWERED),
                    () -> "The tap expired with POWERED still set");
            helper.succeed();
        });
    }

    @GameTest(template = "empty_3x3", templateNamespace = DimBlendBlocks.MODID)
    public static void pullRingHoldExtendsAndExpiresAfterLastRepeat(GameTestHelper helper) {
        placeSwitch(helper);
        var blockEntity = switchEntity(helper);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        pull(helper, player);
        // The vanilla client repeats the click every 4 ticks while the key is down; the server-side keep-alive must
        // ride that cadence without ever restarting the one-second window.
        for (int tick = 4; tick <= 28; tick += 4) {
            helper.runAfterDelay(tick, () -> pull(helper, player));
        }
        // Letting go at 29 must end the hold exactly 0.2s later, not 10 ticks later.
        helper.runAfterDelay(29, () -> PullRingSwitchActiveHolds.releaseAll(player.getUUID()));
        helper.runAfterDelay(32, () ->
                helper.assertTrue(blockEntity.getTransmittedSignal() == 15, "The release cut the signal before its 4-tick tail"));
        helper.runAfterDelay(33, () -> {
            helper.assertTrue(blockEntity.getTransmittedSignal() == 0, "The held signal outlasted the 0.2s release tail");
            helper.succeed();
        });
    }

    @GameTest(template = "empty_3x3", templateNamespace = DimBlendBlocks.MODID)
    public static void pullRingTapKeepsItsFullSecondWhenReleasedImmediately(GameTestHelper helper) {
        placeSwitch(helper);
        var blockEntity = switchEntity(helper);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        pull(helper, player);
        helper.assertTrue(PullRingSwitchActiveHolds.isTracking(player.getUUID()),
                "A pull must leave an index entry for the release packet to find");
        // A tap is released one tick later in real play; the release may not truncate the one-second floor.
        helper.runAfterDelay(1, () -> {
            helper.assertTrue(PullRingSwitchActiveHolds.isTracking(player.getUUID()),
                    "The held ring left the index before the release was even sent");
            PullRingSwitchActiveHolds.releaseAll(player.getUUID());
            // Prove the release really detached the static index instead of passing through without doing anything;
            // a silently skipped release would still satisfy the signal assertions below.
            helper.assertFalse(PullRingSwitchActiveHolds.isTracking(player.getUUID()),
                    "Releasing did not detach the player's hold from the static index");
        });
        helper.runAfterDelay(19, () ->
                helper.assertTrue(blockEntity.getTransmittedSignal() == 15, "The release truncated the tap's 1.0s floor"));
        helper.runAfterDelay(20, () -> {
            helper.assertTrue(blockEntity.getTransmittedSignal() == 0, "The tap outlasted its 1.0s floor");
            helper.succeed();
        });
    }

    @GameTest(template = "empty_3x3", templateNamespace = DimBlendBlocks.MODID)
    public static void pullRingSetsFrequenciesTransmitsAndCleansUp(GameTestHelper helper) {
        placeSwitch(helper);
        var switchEntity = switchEntity(helper);
        helper.setBlock(RECEIVER.below(), Blocks.STONE);
        // Place it as a transmitter first, like a player would: Create only builds a receiver's LinkBehaviour
        // when the block entity notices RECEIVER flip during its own tick(), never on a direct receiver placement.
        helper.setBlock(RECEIVER, AllBlocks.REDSTONE_LINK.getDefaultState()
                .setValue(RedstoneLinkBlock.FACING, Direction.UP));
        helper.runAfterDelay(2, () -> helper.setBlock(RECEIVER,
                helper.getBlockState(RECEIVER).setValue(RedstoneLinkBlock.RECEIVER, true)));
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        helper.runAfterDelay(3, () -> {
            var receiver = (RedstoneLinkBlockEntity) helper.getBlockEntity(RECEIVER);
            var receiverLink = receiver.getBehaviour(LinkBehaviour.TYPE);
            helper.assertTrue(receiverLink != null && receiverLink.isListening(),
                    "The redstone link never rebuilt itself as a listening receiver");
            ItemStack blue = Items.BLUE_WOOL.getDefaultInstance();
            ItemStack red = Items.RED_WOOL.getDefaultInstance();
            setFrequency(helper, player, blue, 4.5 / 16);
            setFrequency(helper, player, red, 11.5 / 16);
            receiverLink.setFrequency(true, blue);
            receiverLink.setFrequency(false, red);
            helper.assertTrue(receiverLink.getNetworkKey().equals(switchEntity.getBehaviour(LinkBehaviour.TYPE)
                    .getNetworkKey()), "The two frequency plates selected the wrong ordered pair");
            helper.assertTrue(switchEntity.getTransmittedSignal() == 0, "Setting a frequency pulled the ring");
            pull(helper, player);
            helper.assertTrue(receiver.getReceivedSignal() == 15, "The Create receiver did not get strength 15");
            helper.getLevel().removeBlock(helper.absolutePos(SWITCH), false);
            helper.assertTrue(switchEntity.getTransmittedSignal() == 0 && receiver.getReceivedSignal() == 0,
                    "Removing an active switch left a stale signal");
            helper.succeed();
        });
    }

    @GameTest(template = "empty_3x3", templateNamespace = DimBlendBlocks.MODID)
    public static void pullRingClearsPoweredStateOnLoad(GameTestHelper helper) {
        helper.setBlock(SWITCH.above(), Blocks.STONE);
        helper.setBlock(SWITCH, PullRingSwitches.BLOCK.get().defaultBlockState().setValue(PullRingSwitchBlock.POWERED, true));
        helper.runAfterDelay(2, () -> {
            helper.assertBlockState(SWITCH, state -> !state.getValue(PullRingSwitchBlock.POWERED),
                    () -> "A POWERED block loaded without a hold session and stayed lit");
            helper.succeed();
        });
    }

    private static void placeSwitch(GameTestHelper helper) {
        helper.setBlock(SWITCH.above(), Blocks.STONE);
        helper.setBlock(SWITCH, PullRingSwitches.BLOCK.get());
    }

    private static PullRingSwitchBlockEntity switchEntity(GameTestHelper helper) {
        return (PullRingSwitchBlockEntity) helper.getBlockEntity(SWITCH);
    }

    private static void pull(GameTestHelper helper, Player player) {
        var state = helper.getBlockState(SWITCH);
        var hit = switchHit(helper, 0.5, -0.49, 0.5);
        var held = player.getMainHandItem();
        boolean consumed = held.isEmpty()
                ? state.useWithoutItem(helper.getLevel(), player, hit).consumesAction()
                : state.useItemOn(held, helper.getLevel(), player, InteractionHand.MAIN_HAND, hit).consumesAction();
        helper.assertTrue(consumed, "A pull must consume the interaction for both empty and occupied hands");
    }

    private static void setFrequency(GameTestHelper helper, Player player, ItemStack held, double z) {
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        var event = new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND,
                helper.absolutePos(SWITCH), switchHit(helper, 0.5, 12.5 / 16, z));
        LinkHandler.onBlockActivated(event);
        helper.assertTrue(event.isCanceled(), "Create's interaction handler missed a frequency plate");
    }

    private static UseOnContext useContext(GameTestHelper helper, Player player, BlockPos pos, Direction face) {
        BlockPos absolute = helper.absolutePos(pos);
        Vec3 faceCenter = Vec3.atCenterOf(absolute).add(Vec3.atLowerCornerOf(face.getNormal()).scale(0.5));
        return new UseOnContext(player, InteractionHand.MAIN_HAND, new BlockHitResult(faceCenter, face, absolute, false));
    }

    private static BlockHitResult switchHit(GameTestHelper helper, double x, double y, double z) {
        BlockPos absolute = helper.absolutePos(SWITCH);
        return new BlockHitResult(Vec3.atLowerCornerOf(absolute).add(x, y, z), Direction.DOWN, absolute, false);
    }
}
