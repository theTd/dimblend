package dimblend.gametest;

import com.mojang.authlib.GameProfile;
import dev.ryanhcode.sable.companion.SableCompanion;
import dimblend.DimBlendRegistries;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EndGatewayBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * End-to-end checks for wild {@code minecraft:end_gateway} handling in {@code dimblend:rotating}.
 *
 * <p>The GameTest structure itself only provides an empty 1×1×1 area in the overworld; every
 * fixture is placed at absolute coordinates inside one chunk of the rotating level, far from the
 * starter depot that {@code DimBlend} force-loads at boot. All tests share one batch so the
 * gateway cooldown windows and the shared handler queue never overlap.</p>
 *
 * <p>Because the template lives in the overworld, GameTest's own teardown cannot reach
 * {@code dimblend:rotating}: every cell a test writes is recorded in a {@link BlockSnapshot} and
 * put back on both the success and the failure path, so a run never hands its gates, cleared
 * spawn cells or leftover block entities to the next one.</p>
 *
 * <p>Entry is driven through {@code BlockState#entityInside}, which is exactly the callback a
 * walking player or a flying ender pearl triggers while its bounding box overlaps the block. A
 * real moving entity is not used because a GameTest server has no client to drive player
 * movement, and ticking a synthetic player would also run unrelated mod hooks.</p>
 *
 * <p>Wild entries deliberately ignore game mode and Sable sub-levels (a wild gateway is
 * pearl-only in practice), so the creative case must return rather than be rejected, while a
 * spectator is still ignored. The built {@code dimblend:warp_gate} keeps its pedestrian rule and
 * is covered by {@code WarpGateReturnHandlerTest}.</p>
 */
@PrefixGameTestTemplate(false)
public final class WildEndGatewayGameTests {
    private static final String TEMPLATE = "corridor_lava_empty";
    private static final String BATCH = "wild_end_gateway";
    /** One chunk of {@code dimblend:rotating}, above any band terrain, away from the depot. */
    private static final BlockPos AREA = new BlockPos(5000, 200, 5000);
    /** Vanilla's hardcoded {@code end_gateway_return} exit. */
    private static final BlockPos VANILLA_EXIT = new BlockPos(100, 50, 0);

    private WildEndGatewayGameTests() {}

    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = BATCH, timeoutTicks = 100)
    public static void wildGatewayDropsTheVanillaExitDestination(GameTestHelper helper) {
        ServerLevel rotating = rotating(helper);
        BlockSnapshot blocks = new BlockSnapshot(rotating);
        try {
            BlockPos gatePos = AREA;
            TheEndGatewayBlockEntity gateway = placeGateway(blocks, gatePos);
            helper.assertFalse(gateway.isCoolingDown(), "fixture gateway must start off cooldown");
            ServerPlayer player = testPlayer(rotating, "wild-destination", GameType.SURVIVAL, AREA.offset(0, 0, 4));

            DimensionTransition destination = ((EndGatewayBlock) Blocks.END_GATEWAY)
                    .getPortalDestination(rotating, player, gatePos);

            helper.assertTrue(destination == null,
                    "dimblend:rotating must not resolve the gateway's (100, 50, 0) exit, got " + destination);
            helper.succeed();
        } finally {
            blocks.restore();
        }
    }

    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = BATCH, timeoutTicks = 100)
    public static void walkingIntoWildGatewayReturnsPlayerToSpawn(GameTestHelper helper) {
        ServerLevel rotating = rotating(helper);
        BlockSnapshot blocks = new BlockSnapshot(rotating);
        try {
            BlockPos gatePos = AREA.offset(2, 0, 0);
            TheEndGatewayBlockEntity gateway = placeGateway(blocks, gatePos);
            BlockPos spawnCell = clearSpawnCell(blocks, AREA.offset(4, 0, 4));
            ServerPlayer player = testPlayer(rotating, "wild-walk", GameType.SURVIVAL, spawnCell);
            player.setPos(gatePos.getX() + 0.5, gatePos.getY(), gatePos.getZ() + 0.5);

            rotating.getBlockState(gatePos).entityInside(rotating, gatePos, player);

            helper.assertTrue(gateway.isCoolingDown(), "an accepted player must arm the gateway cooldown");
            assertAfterReturn(helper, blocks, () -> {
                assertReturnedToSpawn(helper, rotating, player, spawnCell, "player");
                assertTrackingSubLevelCleared(helper, player, "player");
            });
        } catch (RuntimeException | Error failure) {
            blocks.restore();
            throw failure;
        }
    }

    /**
     * The ruling: a wild gateway must not care about game mode, so a creative player who walks in
     * is returned exactly like a survival one (the built warp gate still refuses them).
     */
    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = BATCH, timeoutTicks = 100)
    public static void creativeWalkingIntoWildGatewayStillReturnsToSpawn(GameTestHelper helper) {
        ServerLevel rotating = rotating(helper);
        BlockSnapshot blocks = new BlockSnapshot(rotating);
        try {
            BlockPos gatePos = AREA.offset(4, 0, -4);
            TheEndGatewayBlockEntity gateway = placeGateway(blocks, gatePos);
            BlockPos spawnCell = clearSpawnCell(blocks, AREA.offset(2, 0, -6));
            ServerPlayer player = testPlayer(rotating, "wild-creative", GameType.CREATIVE, spawnCell);
            player.setPos(gatePos.getX() + 0.5, gatePos.getY(), gatePos.getZ() + 0.5);

            rotating.getBlockState(gatePos).entityInside(rotating, gatePos, player);

            helper.assertTrue(gateway.isCoolingDown(),
                    "a creative wild entry must be accepted, not filtered like the built warp gate");
            assertAfterReturn(helper, blocks, () -> {
                assertReturnedToSpawn(helper, rotating, player, spawnCell, "creative player");
                assertTrackingSubLevelCleared(helper, player, "creative player");
            });
        } catch (RuntimeException | Error failure) {
            blocks.restore();
            throw failure;
        }
    }

    /** Spectators are the one exception: no return, no cooldown, no movement. */
    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = BATCH, timeoutTicks = 100)
    public static void spectatorWalkingIntoWildGatewayIsIgnored(GameTestHelper helper) {
        ServerLevel rotating = rotating(helper);
        BlockSnapshot blocks = new BlockSnapshot(rotating);
        try {
            BlockPos gatePos = AREA.offset(-4, 0, 4);
            TheEndGatewayBlockEntity gateway = placeGateway(blocks, gatePos);
            BlockPos spawnCell = clearSpawnCell(blocks, AREA.offset(-6, 0, 2));
            ServerPlayer player = testPlayer(rotating, "wild-spectator", GameType.SPECTATOR, spawnCell);
            player.setPos(gatePos.getX() + 0.5, gatePos.getY(), gatePos.getZ() + 0.5);
            Vec3 start = player.position();

            rotating.getBlockState(gatePos).entityInside(rotating, gatePos, player);

            helper.assertFalse(gateway.isCoolingDown(), "a spectator must not arm the gateway");
            assertAfterReturn(helper, blocks, () -> helper.assertTrue(
                    player.position().distanceToSqr(start) < 1.0E-6,
                    "a spectator must not be moved, was " + player.position()));
        } catch (RuntimeException | Error failure) {
            blocks.restore();
            throw failure;
        }
    }

    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = BATCH, timeoutTicks = 100)
    public static void pearlIntoWildGatewayDiscardsPearlAndReturnsCreativeOwner(GameTestHelper helper) {
        ServerLevel rotating = rotating(helper);
        BlockSnapshot blocks = new BlockSnapshot(rotating);
        try {
            BlockPos gatePos = AREA.offset(0, 0, 3);
            TheEndGatewayBlockEntity gateway = placeGateway(blocks, gatePos);
            BlockPos spawnCell = clearSpawnCell(blocks, AREA.offset(-2, 0, 3));
            // Creative on purpose: a wild gateway ignores game mode for both entry kinds, so the
            // pearl path must accept this owner exactly like the in-person path above.
            ServerPlayer owner = testPlayer(rotating, "wild-pearl", GameType.CREATIVE, spawnCell);
            ThrownEnderpearl pearl = new ThrownEnderpearl(rotating, owner);
            pearl.setPos(gatePos.getX() + 0.5, gatePos.getY() + 0.5, gatePos.getZ() + 0.5);
            helper.assertFalse(pearl.isRemoved(), "fixture pearl must start alive");

            rotating.getBlockState(gatePos).entityInside(rotating, gatePos, pearl);

            helper.assertTrue(pearl.isRemoved(),
                    "an accepted pearl must be discarded in the same tick instead of emerging at the exit");
            helper.assertTrue(gateway.isCoolingDown(), "an accepted pearl must arm the gateway cooldown");
            assertAfterReturn(helper, blocks, () -> {
                assertReturnedToSpawn(helper, rotating, owner, spawnCell, "pearl owner");
                assertTrackingSubLevelCleared(helper, owner, "pearl owner");
            });
        } catch (RuntimeException | Error failure) {
            blocks.restore();
            throw failure;
        }
    }

    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = BATCH, timeoutTicks = 100)
    public static void removedPearlsMobsAndItemsNeverArmTheGateway(GameTestHelper helper) {
        ServerLevel rotating = rotating(helper);
        BlockSnapshot blocks = new BlockSnapshot(rotating);
        try {
            BlockPos spawnCell = clearSpawnCell(blocks, AREA.offset(6, 0, 5));
            ServerPlayer owner = testPlayer(rotating, "wild-rejected", GameType.SURVIVAL, spawnCell);
            Vec3 ownerStart = owner.position();

            BlockPos removedPearlGate = AREA.offset(6, 0, 0);
            TheEndGatewayBlockEntity removedPearlGateway = placeGateway(blocks, removedPearlGate);
            ThrownEnderpearl pearl = new ThrownEnderpearl(rotating, owner);
            pearl.setPos(removedPearlGate.getX() + 0.5, removedPearlGate.getY() + 0.5,
                    removedPearlGate.getZ() + 0.5);
            pearl.discard();
            rotating.getBlockState(removedPearlGate).entityInside(rotating, removedPearlGate, pearl);
            helper.assertFalse(removedPearlGateway.isCoolingDown(),
                    "an already removed pearl must not arm the gateway or queue a return");

            BlockPos mobGate = AREA.offset(-6, 0, -6);
            TheEndGatewayBlockEntity mobGateway = placeGateway(blocks, mobGate);
            Entity mob = EntityType.PIG.create(rotating);
            helper.assertTrue(mob != null, "pig fixture could not be created");
            mob.setPos(mobGate.getX() + 0.5, mobGate.getY(), mobGate.getZ() + 0.5);
            rotating.getBlockState(mobGate).entityInside(rotating, mobGate, mob);
            helper.assertFalse(mobGateway.isCoolingDown(), "a non-player entity must not arm the gateway");

            assertAfterReturn(helper, blocks, () -> helper.assertTrue(
                    owner.position().distanceToSqr(ownerStart) < 1.0E-6,
                    "a rejected pearl must not move its owner, was " + owner.position()));
        } catch (RuntimeException | Error failure) {
            blocks.restore();
            throw failure;
        }
    }

    private static ServerLevel rotating(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().getLevel(DimBlendRegistries.ROTATING_LEVEL);
        if (level == null) {
            helper.fail("dimblend:rotating is not loaded by this gametest server");
        }
        return level;
    }

    /**
     * Original contents of every cell a test mutates inside {@code dimblend:rotating}.
     *
     * <p>The structure template lives in the overworld, so GameTest's own teardown never touches
     * this level: without a snapshot each run would leave its end gateways and its cleared spawn
     * cells behind, and the next run would inherit them. Each cell is recorded the first time it
     * is written and restored exactly once, so both a passing and a failing test give the chunk
     * back in the state they found it.</p>
     *
     * <p>A cell is more than its {@link BlockState}: a gateway carries its exit position and
     * cooldown in block entity data, and any other block entity (a chest, a sign) carries its own
     * payload. Both halves are captured together, because restoring only the state would hand the
     * next test a bare copy of whatever block was there.</p>
     */
    private static final class BlockSnapshot {
        private final ServerLevel level;
        private final Map<BlockPos, SavedCell> originals = new LinkedHashMap<>();
        private boolean restored;

        BlockSnapshot(ServerLevel level) {
            this.level = level;
        }

        /** Write {@code state}, keeping what was there for {@link #restore()}. */
        void set(BlockPos pos, BlockState state) {
            BlockPos cell = pos.immutable();
            this.originals.computeIfAbsent(cell, this::capture);
            // LevelChunk#setBlockState returns early on an identical state, which would keep a
            // leftover gateway's stale block entity (and its old exit position); clearing first
            // guarantees the new block gets a fresh one.
            this.level.removeBlock(cell, false);
            this.level.setBlockAndUpdate(cell, state);
        }

        /** The cell as it stands right now: its state plus its block entity tag, if it has one. */
        private SavedCell capture(BlockPos cell) {
            BlockEntity blockEntity = this.level.getBlockEntity(cell);
            CompoundTag tag = blockEntity == null
                    ? null
                    : blockEntity.saveWithoutMetadata(this.level.registryAccess());
            return new SavedCell(this.level.getBlockState(cell), tag);
        }

        void restore() {
            if (this.restored) {
                return;
            }
            this.restored = true;
            this.originals.forEach(this::restoreCell);
        }

        /**
         * Put one cell back, then refill the fresh block entity from the tag taken before the
         * mutation: {@code setBlockAndUpdate} builds an empty one of the right type, so the exit
         * position, cooldown or inventory only survives by being loaded back on top of it.
         */
        private void restoreCell(BlockPos pos, SavedCell cell) {
            // Clear first, exactly like set: if the original state is the same block type as what
            // the test left behind, setBlockAndUpdate would keep the test's block entity (and its
            // forged exit position), so destroy it and let a fresh one be built.
            this.level.removeBlock(pos, false);
            this.level.setBlockAndUpdate(pos, cell.state());
            BlockEntity blockEntity = this.level.getBlockEntity(pos);
            if (cell.blockEntityTag() != null && blockEntity != null) {
                blockEntity.loadWithComponents(cell.blockEntityTag(), this.level.registryAccess());
                blockEntity.setChanged();
            }
        }
    }

    /** One captured cell: the block state and, when the cell had one, its block entity data. */
    private record SavedCell(BlockState state, @Nullable CompoundTag blockEntityTag) {}

    /**
     * Place a fresh gateway through the snapshot, carrying the vanilla exit, so a {@code null}
     * destination can only come from the mixin.
     */
    private static TheEndGatewayBlockEntity placeGateway(BlockSnapshot blocks, BlockPos pos) {
        blocks.set(pos, Blocks.END_GATEWAY.defaultBlockState());
        BlockEntity blockEntity = blocks.level.getBlockEntity(pos);
        if (!(blockEntity instanceof TheEndGatewayBlockEntity gateway)) {
            throw new IllegalStateException("no end gateway block entity at " + pos);
        }
        gateway.setExitPosition(VANILLA_EXIT, true);
        return gateway;
    }

    /** A forced respawn cell: both this block and the one above it must be non-solid air. */
    private static BlockPos clearSpawnCell(BlockSnapshot blocks, BlockPos cell) {
        blocks.set(cell, Blocks.AIR.defaultBlockState());
        blocks.set(cell.above(), Blocks.AIR.defaultBlockState());
        return cell;
    }

    /**
     * Run the post-return assertions two ticks later, then restore the fixture.
     *
     * <p>The pending return is applied on {@code ServerTickEvent.Post}, so the assertions need at
     * least one full server tick. {@code restore()} sits in a {@code finally} block: a failed
     * assertion is rethrown for {@code GameTestInfo} to record as the failure, but the rotating
     * chunk is cleaned either way.</p>
     */
    private static void assertAfterReturn(GameTestHelper helper, BlockSnapshot blocks, Runnable assertions) {
        helper.runAfterDelay(2L, () -> {
            try {
                assertions.run();
                helper.succeed();
            } finally {
                blocks.restore();
            }
        });
    }

    /**
     * A return to a stationary ground bed must not leave Sable's tracking sub-level on the
     * player. Sable's {@code ServerPlayer#tick} HEAD replays the tracked sub-level's pose delta
     * onto the player's current position, so a stale reference displaces the player on the first
     * tick after the teleport — the reason {@code WarpGateReturnHandler.returnToSpawn} clears it
     * before changing dimension.
     *
     * <p>Read through {@code SableCompanion} on purpose: the companion is JarJar'd into this mod
     * and answers {@code null} without Sable installed, so the check needs no mod-list guard and
     * still observes the exact field the tick hook reads when Sable is present.</p>
     */
    private static void assertTrackingSubLevelCleared(GameTestHelper helper, ServerPlayer player, String label) {
        helper.assertTrue(SableCompanion.INSTANCE.getTrackingSubLevel(player) == null,
                label + " must not keep a Sable tracking sub-level after returning to a stationary bed");
    }

    private static ServerPlayer testPlayer(ServerLevel level, String name, GameType mode, BlockPos spawnCell) {
        ServerPlayer player = new ServerPlayer(level.getServer(), level,
                new GameProfile(UUID.randomUUID(), name), ClientInformation.createDefault()) {
            @Override
            public boolean isCreative() {
                return mode.isCreative();
            }

            @Override
            public boolean isSpectator() {
                return mode == GameType.SPECTATOR;
            }
        };
        // Vanilla's ServerPlayer#changeDimension drives its move through
        // connection.teleport / resetPosition, so a null connection would NPE; this installs a
        // no-op transport without PlayerList#placeNewPlayer, which would fire login and
        // datapack-sync hooks for a throwaway test player.
        new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND),
                player, CommonListenerCookie.createInitial(player.getGameProfile(), false));
        mode.updatePlayerAbilities(player.getAbilities());
        player.setPos(spawnCell.getX() + 0.5, spawnCell.getY(), spawnCell.getZ() + 0.5);
        player.setRespawnPosition(DimBlendRegistries.ROTATING_LEVEL, spawnCell, 0.0F, true, false);
        return player;
    }

    private static void assertReturnedToSpawn(
            GameTestHelper helper, ServerLevel rotating, ServerPlayer player, BlockPos spawnCell, String label) {
        Vec3 vanillaExit = Vec3.atBottomCenterOf(VANILLA_EXIT);
        Vec3 spawn = new Vec3(spawnCell.getX() + 0.5, spawnCell.getY() + 0.1, spawnCell.getZ() + 0.5);
        helper.assertTrue(player.serverLevel() == rotating, label + " must stay in dimblend:rotating");
        helper.assertTrue(player.position().distanceToSqr(vanillaExit) > 1.0,
                label + " must not be sent to the vanilla (100, 50, 0) exit, was " + player.position());
        helper.assertTrue(player.position().distanceToSqr(spawn) < 1.0E-6,
                label + " must land on its respawn point " + spawn + ", was " + player.position());
    }
}
