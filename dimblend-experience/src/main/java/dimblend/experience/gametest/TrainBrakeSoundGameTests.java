package dimblend.experience.gametest;

import com.crystaelix.simurail.content.SimurailBlocks;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlock;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dimblend.api.TrainBrakeService;
import dimblend.experience.compat.simurail.TrainBrakeSoundState;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Batch-1204 requirement 6/8 runtime checks; registered by {@code DimBlend} only when Simurail is
 * present, and filtered into the chassis GameTest profile
 * ({@code neoforge.enabledGameTestNamespaces=dimblend_chassis}), so both cases use the
 * {@code dimblend_chassis:empty} template.
 *
 * <p>The ender latch generation token is the Dragon Chase curtain's identity: it must exist for a
 * real assembled consist, stay stable while the same consist stays latched (a second cloud at the
 * same X cannot inherit the first curtain), and differ per carriage. The ordinary brake sound is
 * pinned on the pure state machine because no client audio exists on a dedicated server: 4 m/s
 * starts exactly once, 2 m/s sends exactly one STOP of the same epoch, and re-accelerating while
 * the signal stayed ON never replays.</p>
 */
@PrefixGameTestTemplate(false)
public final class TrainBrakeSoundGameTests {

    @GameTest(template = "empty", templateNamespace = "dimblend_chassis", timeoutTicks = 100)
    public static void enderLatchAllocatesOneStableTokenPerCarriage(GameTestHelper helper) {
        var level = helper.getLevel();
        TrainBrakeService service = TrainBrakeService.get();
        helper.assertTrue(service != TrainBrakeService.NONE,
                "the experience service must be registered when Simurail is present");

        BlockPos firstPos = helper.absolutePos(new BlockPos(0, 1, 1));
        helper.setBlock(new BlockPos(0, 0, 1), Blocks.STONE.defaultBlockState());
        helper.setBlock(new BlockPos(0, 1, 1), bogey());
        var first = SubLevelAssemblyHelper.assembleBlocks(level, firstPos, List.of(firstPos),
                new BoundingBox3i(firstPos, firstPos));
        helper.assertTrue(first != null, "first bogey must assemble into a Sable sub-level");
        BlockPos secondPos = helper.absolutePos(new BlockPos(2, 1, 1));
        helper.setBlock(new BlockPos(2, 0, 1), Blocks.STONE.defaultBlockState());
        helper.setBlock(new BlockPos(2, 1, 1), bogey());
        var second = SubLevelAssemblyHelper.assembleBlocks(level, secondPos, List.of(secondPos),
                new BoundingBox3i(secondPos, secondPos));
        helper.assertTrue(second != null, "second bogey must assemble into its own Sable sub-level");

        UUID firstId = first.getUniqueId();
        UUID secondId = second.getUniqueId();
        helper.assertTrue(service.latch(level, firstId), "the first consist must latch");
        long firstToken = service.enderBrakeToken(level, firstId);
        helper.assertTrue(firstToken > 0L, "an ender latch must hand out a non-zero generation token");
        helper.assertTrue(service.enderBrakeToken(level, secondId) == 0L,
                "an unrelated carriage must not share the token");

        helper.assertTrue(service.latch(level, firstId), "re-latching the same consist succeeds");
        helper.assertTrue(service.enderBrakeToken(level, firstId) == firstToken,
                "the token stays stable while the same consist stays latched");

        helper.assertTrue(service.latch(level, secondId), "the second consist must latch");
        long secondToken = service.enderBrakeToken(level, secondId);
        helper.assertTrue(secondToken > 0L && secondToken != firstToken,
                "each latched carriage group gets its own monotonic token");
        helper.assertTrue(service.enderBrakeToken(level, UUID.randomUUID()) == 0L,
                "an unknown carriage answers 0");

        first.markRemoved();
        second.markRemoved();
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_chassis", timeoutTicks = 40)
    public static void brakeSoundStateIsOneShotPerContinuousSignalCycle(GameTestHelper helper) {
        var state = new TrainBrakeSoundState();
        UUID car = UUID.randomUUID();
        helper.assertTrue(TrainBrakeSoundState.START_SPEED == 4.0D
                && TrainBrakeSoundState.STOP_SPEED == 2.0D, "the 4/2 hysteresis is the rule");
        helper.assertTrue(state.update(1L, List.of(group(car, true, 4.0D)), true).isEmpty(),
                "exactly 4.0 m/s must not start");

        var start = state.update(2L, List.of(group(car, true, 10.0D)), true);
        helper.assertTrue(start.size() == 1
                && start.get(0).action() == TrainBrakeSoundState.Action.START,
                "above 4 m/s with a real signal starts exactly one token");
        long epoch = start.get(0).epoch();

        helper.assertTrue(state.update(3L, List.of(group(car, true, 2.0D)), true).isEmpty(),
                "exactly 2.0 m/s keeps the current state");
        var stop = state.update(4L, List.of(group(car, true, 1.99D)), true);
        helper.assertTrue(stop.size() == 1
                && stop.get(0).action() == TrainBrakeSoundState.Action.STOP
                && stop.get(0).epoch() == epoch,
                "below 2 m/s sends exactly one STOP of the same epoch");
        helper.assertTrue(state.update(5L, List.of(group(car, true, 0.5D)), true).isEmpty(),
                "the STOP is not repeated per tick");
        helper.assertTrue(state.update(6L, List.of(group(car, true, 12.0D)), true).isEmpty(),
                "re-accelerating while the signal stayed ON must not replay");
        helper.succeed();
    }

    private static TrainBrakeSoundState.Group group(UUID car, boolean signal, double speed) {
        return new TrainBrakeSoundState.Group(
                List.of(car), List.of(new TrainBrakeSoundState.Sample(signal, speed)), false);
    }

    private static BlockState bogey() {
        return SimurailBlocks.PHYSICS_BOGEY.getDefaultState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST)
                .setValue(PhysicsBogeyBlock.INVERTED, false);
    }

    private TrainBrakeSoundGameTests() {
    }
}
