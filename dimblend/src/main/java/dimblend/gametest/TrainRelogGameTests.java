package dimblend.gametest;

import com.mojang.authlib.GameProfile;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.JOMLConversion;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension;
import dev.ryanhcode.sable.mixinterface.player_freezing.PlayerFreezeExtension;
import dev.ryanhcode.sable.mixinterface.respawn_point.ServerPlayerRespawnExtension;
import dev.ryanhcode.sable.network.packets.tcp.ClientboundFreezePlayerPacket;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.sublevel.storage.holding.GlobalSavedSubLevelPointer;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunkMap;
import dev.ryanhcode.sable.sublevel.tracking_points.SubLevelTrackingPointSavedData;
import dev.ryanhcode.sable.sublevel.tracking_points.TrackingPoint;
import dimblend.DimBlendRegistries;
import dimblend.mixin.DistanceManagerAccessor;
import dimblend.mixin.sable.SubLevelHoldingChunkAccessor;
import dimblend.mixin.sable.SubLevelHoldingChunkMapAccessor;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.locks.LockSupport;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Real logins of players who were saved on a Sable train: a player file on disk, then
 * {@code PlayerList#placeNewPlayer}. This is the only automated check that the relog mixins apply
 * and run in the right order; unit tests never load them.
 *
 * <p>Trains are stored the way the game does it: their chunks unload, then {@code saveAll} drops
 * them from memory. Nothing keeps those chunks loaded during the login. The connection is ticked
 * by the server like any other, and the batch is held to 20 ticks per second, because Sable counts
 * its 160 ticks while real chunk loading takes real time.</p>
 *
 * <p>The players have a simulation distance of 0 here, so every chunk but their own and its direct
 * neighbours is out of ticking range. Only registered when Sable is installed.</p>
 */
@PrefixGameTestTemplate(false)
public final class TrainRelogGameTests {
    private static final String TEMPLATE = "corridor_lava_empty";
    private static final String BATCH = "train_relog";
    /**
     * {@code saveAll} drops every unloaded train of the level from memory, so tests about trains
     * that are still in memory must not run beside tests that call it.
     */
    private static final String UNSAVED_BATCH = "train_relog_unsaved";
    private static final String FIRST_SAVE_BATCH = "train_relog_first_save";
    /** In the empty End band of the rotating dimension. */
    private static final ChunkPos AREA = new ChunkPos(300, 350);
    private static final long TICK_NANOS = 50_000_000L;
    private static final String TICKET_NAME = "dimblend:train_relog";

    private static int pacedTick;
    private static long pacedUntil;
    /** Running tests that need the changed game rule; the last one restores it. */
    private static int spectatorTests;

    private TrainRelogGameTests() {}

    // ---- the train is there ----

    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = BATCH, timeoutTicks = 200)
    public static void returnsToTheTrainWhereItIsNow(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 0);
        ServerSubLevel train = fixture.assembleBlock();
        fixture.savePlayerOn(train, fixture.rotating);
        helper.startSequence().thenExecuteAfter(15, () -> {
            fixture.login();
            helper.assertTrue(fixture.player.position().distanceTo(fixture.savedPosition) > 1.0,
                    "the train fell, so the player must not be at the saved position");
            helper.assertTrue(fixture.player.getBoundingBox().getCenter().distanceTo(fixture.player.position()) < 2.0,
                    "the bounding box must move with the player");
        }).thenExecuteAfter(5, () -> {
            fixture.assertAboard(train.getUniqueId());
            fixture.assertPointSettled();
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = UNSAVED_BATCH, timeoutTicks = 400)
    public static void returnsToATrainThatIsInHolding(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 1);
        UUID train = fixture.assembleBlock().getUniqueId();
        fixture.savePlayerOn(fixture.train(train), fixture.rotating);
        fixture.unload(helper.startSequence(), train).thenExecute(() -> {
            fixture.assertInHolding(train);
            fixture.login();
            helper.assertTrue(fixture.isFrozenTo(train), "player must wait for the unloaded train");
        }).thenWaitUntil(() -> fixture.assertAboard(train)).thenExecuteAfter(1, fixture::assertPointSettled)
                .thenExecuteAfter(45, fixture::assertNoTickets).thenSucceed();
    }

    /** Three coupled cars over eight chunks, from disk, with the player at one end. */
    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = BATCH, timeoutTicks = 500)
    public static void returnsToALongTrainStoredOnDisk(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 24);
        List<UUID> cars = fixture.assembleLongTrain();
        UUID front = cars.getFirst();
        fixture.holding.saveAll();
        fixture.savePlayerOn(fixture.train(front), fixture.rotating);
        fixture.storeOnDisk(helper.startSequence(), cars.toArray(UUID[]::new)).thenExecute(() -> {
            fixture.login();
            helper.assertTrue(fixture.isFrozenTo(front), "player must wait for the stored train");
        }).thenWaitUntil(() -> fixture.assertAboard(front)).thenExecuteAfter(1, () -> {
            fixture.assertLoaded(cars);
            fixture.assertPointSettled();
        }).thenExecuteAfter(10, () -> {
            // Its far end is still out of the player's range, so this would unload it from under them.
            fixture.assertAboard(front);
            fixture.assertLoaded(cars);
            // What BogeyForceLoadReconciler does for a real train, up to 20 ticks after it loads.
            fixture.trains.addForceLoadTicket(fixture.train(front), SubLevelLoadingTicketType.COMMAND_FORCED,
                    Unit.INSTANCE);
        }).thenExecuteAfter(3, fixture::assertNoTickets).thenExecuteAfter(20, () -> {
            fixture.assertAboard(front);
            fixture.assertLoaded(cars);
        }).thenSucceed();
    }

    /**
     * Unloaded before its first save, so Sable never told the login point where it is stored. The
     * far end unloads first, which files the train out of reach of the chunks a login loads anyway.
     */
    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = FIRST_SAVE_BATCH, timeoutTicks = 500)
    public static void returnsToATrainFirstSavedAfterItUnloaded(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 2);
        List<UUID> cars = fixture.assembleLongTrain();
        UUID front = cars.getFirst();
        fixture.savePlayerOn(fixture.train(front), fixture.rotating);
        GameTestSequence sequence = helper.startSequence().thenExecute(() -> {
            for (int x = 5; x <= 8; x++) {
                fixture.force(new ChunkPos(fixture.chunk.x + x, fixture.chunk.z), false);
            }
        }).thenWaitUntil(() -> helper.assertTrue(fixture.train(front) == null, "the far end must unload the train"));
        fixture.unload(sequence, front).thenExecute(() -> {
            fixture.assertInHolding(front);
            helper.assertTrue(fixture.point(fixture.rotating).lastSavedSubLevelPointer() == null, "never saved yet");
            fixture.holding.saveAll();
            helper.assertTrue(fixture.holding.getHoldingSubLevel(front) == null, "train must leave memory");
            fixture.login();
        }).thenWaitUntil(() -> fixture.assertAboard(front)).thenExecuteAfter(1, () -> {
            fixture.assertLoaded(cars);
            fixture.assertPointSettled();
        }).thenSucceed();
    }

    // ---- the player's own tick does not run ----

    /**
     * The train only needs block-ticking chunks, Sable's boarding hook an entity-ticking one. The
     * client stays silent, as it does while it is still loading the world.
     */
    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = UNSAVED_BATCH, timeoutTicks = 300)
    public static void boardsAPlayerWhoseChunkDoesNotTick(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 3);
        UUID train = fixture.assembleRestingBlock().getUniqueId();
        fixture.savePlayerOn(fixture.train(train), fixture.rotating);
        fixture.makeSpectator();
        ChunkPos chunk = fixture.chunk;
        helper.startSequence().thenExecute(() -> {
            fixture.force(new ChunkPos(chunk.x + 1, chunk.z), true);
            fixture.force(chunk, false);
        }).thenWaitUntil(() -> helper.assertFalse(fixture.isEntityTicking(chunk), "chunk must stop ticking"))
                .thenExecute(() -> {
                    fixture.login().silent = true;
                    helper.assertTrue(fixture.isFrozenTo(train), "Sable freezes to a loaded train too");
                }).thenExecuteAfter(4, () -> {
                    helper.assertFalse(fixture.isEntityTicking(chunk), "this must not test Sable's own boarding");
                    fixture.assertAboard(train);
                    helper.assertTrue(fixture.client.freezes(train) == 2, "the client must be frozen again");
                }).thenSucceed();
    }

    /** As above, but the train only loads while the player is already waiting. */
    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = UNSAVED_BATCH, timeoutTicks = 500)
    public static void boardsAPlayerWhoDoesNotTickWhenTheTrainLoadsLater(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 4);
        UUID train = fixture.assembleRestingBlock().getUniqueId();
        fixture.savePlayerOn(fixture.train(train), fixture.rotating);
        fixture.makeSpectator();
        fixture.unload(helper.startSequence(), train).thenExecute(() -> {
            fixture.assertInHolding(train);
            fixture.login().silent = true;
            helper.assertTrue(fixture.isFrozenTo(train), "player must wait for the unloaded train");
        }).thenExecuteAfter(20, () -> fixture.force(new ChunkPos(fixture.chunk.x + 1, fixture.chunk.z), true))
                .thenExecuteAfter(150, () -> {
                    fixture.assertLoaded(List.of(train));
                    fixture.assertAboard(train);
                }).thenSucceed();
    }

    // ---- the train is lost ----

    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = BATCH, timeoutTicks = 500)
    public static void trainThatNeverLoadsSendsThePlayerToSpawn(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 5);
        UUID train = fixture.assembleBlock().getUniqueId();
        fixture.holding.saveAll();
        fixture.savePlayerOn(fixture.train(train), fixture.rotating);
        fixture.breakOnDisk(helper.startSequence(), train).thenExecute(fixture::login).thenExecuteAfter(150, () -> {
            helper.assertTrue(fixture.isFrozenTo(train), "Sable has not given up yet");
            helper.assertTrue(fixture.tickets() > 0, "the train's chunk must be held meanwhile");
        }).thenExecuteAfter(20, () -> {
            fixture.assertAtBed();
            fixture.assertNoTickets();
            fixture.assertPointSettled();
        }).thenSucceed();
    }

    /** The second freeze of the same player object, on the server as well as on the client. */
    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = BATCH, timeoutTicks = 700)
    public static void timedOutPlayerIsHeldForABedOnAnotherTrain(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 6);
        UUID lost = fixture.assembleBlock().getUniqueId();
        Fixture other = new Fixture(helper, 7);
        UUID sleeper = other.assembleBedCar().getUniqueId();
        fixture.movingBed = other.bedInPlot(sleeper);
        fixture.holding.saveAll();
        fixture.savePlayerOn(fixture.train(lost), fixture.rotating);
        fixture.holding.saveAll();
        other.storeOnDisk(fixture.breakOnDisk(helper.startSequence(), lost), sleeper)
                .thenExecute(fixture::login)
                .thenExecuteAfter(150, () -> helper.assertTrue(fixture.isFrozenTo(lost), "still waiting"))
                .thenWaitUntil(() -> helper.assertTrue(fixture.client.freezes(sleeper) == 1, "warped to the bed"))
                .thenExecuteAfter(2, () -> helper.assertTrue(fixture.isFrozenTo(sleeper)
                        || fixture.isAboard(sleeper), "the second freeze must not end at once"))
                .thenWaitUntil(() -> fixture.assertAboard(sleeper))
                .thenExecuteAfter(20, () -> fixture.assertAboard(sleeper)).thenSucceed();
    }

    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = BATCH, timeoutTicks = 100)
    public static void everyFreezeLastsJustAsLong(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 8);
        PlayerFreezeExtension player = (PlayerFreezeExtension) fixture.rider(fixture.rotating, Vec3.ZERO);
        for (int round = 0; round < 3; round++) {
            player.sable$freezeTo(UUID.randomUUID(), new Vector3d());
            for (int tick = 0; tick <= 160; tick++) {
                player.sable$tickStopFreezing();
                helper.assertTrue(player.sable$getFrozenToSubLevel() != null, "round " + round + " tick " + tick);
            }
            player.sable$tickStopFreezing();
            helper.assertTrue(player.sable$getFrozenToSubLevel() == null, "round " + round + " must time out");
        }
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = BATCH, timeoutTicks = 200)
    public static void removedTrainSendsThePlayerToSpawn(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 9);
        fixture.savePlayerOn(fixture.assembleBlock(), fixture.rotating);
        fixture.loseTrain(fixture.rotating);
        // An older overworld ride of the same player, which Sable's own lookup would consume.
        TrackingPoint older = fixture.addOlderOverworldPoint();
        helper.startSequence().thenExecuteAfter(1, () -> {
            fixture.login();
            helper.assertFalse(fixture.isFrozen(), "there is no train to wait for");
            helper.assertFalse(fixture.player.isPassenger(), "the saved vehicle must not be rebuilt");
        }).thenExecuteAfter(2, () -> {
            fixture.assertAtBed();
            fixture.assertPointSettled();
            helper.assertTrue(fixture.point(helper.getLevel()) == older, "the overworld entry must be left alone");
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = BATCH, timeoutTicks = 200)
    public static void removedOverworldTrainSendsThePlayerToSpawn(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 10);
        fixture.savePlayerOn(fixture.assembleBlock(), helper.getLevel());
        fixture.loseTrain(helper.getLevel());
        helper.startSequence().thenExecuteAfter(1, () -> {
            fixture.login();
            helper.assertFalse(fixture.player.isPassenger(), "the saved vehicle must not be rebuilt");
        }).thenExecuteAfter(2, () -> {
            fixture.assertAtBed();
            helper.assertTrue(fixture.point(helper.getLevel()) == null, "the login point must be used up");
        }).thenSucceed();
    }

    // ---- leaving while waiting ----

    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = UNSAVED_BATCH, timeoutTicks = 500)
    public static void quittingWhileWaitingStillReturnsToTheTrain(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 11);
        UUID train = fixture.assembleBlock().getUniqueId();
        fixture.savePlayerOn(fixture.train(train), fixture.rotating);
        fixture.unload(helper.startSequence(), train).thenExecute(() -> {
            fixture.assertInHolding(train);
            fixture.login();
            helper.assertTrue(fixture.isFrozenTo(train), "player must wait for the unloaded train");
            fixture.quit();
            helper.assertTrue(fixture.savedTag().hasUUID("LoginPoint"), "the save must still name the train");
        }).thenExecuteAfter(3, fixture::login).thenWaitUntil(() -> fixture.assertAboard(train))
                .thenExecuteAfter(45, fixture::assertNoTickets).thenSucceed();
    }

    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = BATCH, timeoutTicks = 500)
    public static void quittingWhileWaitingStillNoticesALostTrain(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 12);
        UUID train = fixture.assembleBlock().getUniqueId();
        fixture.holding.saveAll();
        fixture.savePlayerOn(fixture.train(train), fixture.rotating);
        fixture.breakOnDisk(helper.startSequence(), train).thenExecute(fixture::login).thenExecuteAfter(20, () -> {
            helper.assertTrue(fixture.isFrozenTo(train), "still waiting");
            helper.assertTrue(fixture.tickets() > 0, "the train's chunk must be held meanwhile");
            ServerPlayer gone = fixture.player;
            fixture.quit();
            helper.assertTrue(fixture.tickets(gone) == 0, "logging out must release the chunks at once");
            fixture.loseTrain(fixture.rotating);
        }).thenExecuteAfter(3, fixture::login).thenExecuteAfter(3, () -> {
            fixture.assertAtBed();
            fixture.assertPointSettled();
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = BATCH, timeoutTicks = 500)
    public static void leavingTheDimensionWhileWaitingIsRespected(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 13);
        UUID train = fixture.assembleBlock().getUniqueId();
        fixture.holding.saveAll();
        fixture.savePlayerOn(fixture.train(train), fixture.rotating);
        helper.setBlock(1, 1, 1, Blocks.STONE);
        Vec3 target = helper.absoluteVec(new Vec3(1.5, 2.0, 1.5));
        fixture.breakOnDisk(helper.startSequence(), train).thenExecute(fixture::login).thenExecuteAfter(20, () -> {
            helper.assertTrue(fixture.isFrozenTo(train), "still waiting");
            fixture.player.changeDimension(new DimensionTransition(helper.getLevel(), target, Vec3.ZERO, 0.0F, 0.0F,
                    DimensionTransition.DO_NOTHING));
        }).thenExecuteAfter(2, () -> {
            helper.assertFalse(fixture.isFrozen(), "the train belongs to the level they left");
            fixture.assertNoTickets();
            fixture.assertPointSettled();
        }).thenExecuteAfter(165, () -> {
            fixture.assertOnline();
            helper.assertTrue(fixture.player.serverLevel() == helper.getLevel()
                    && fixture.player.position().distanceTo(target) < 1.0,
                    "player must stay where they went, was " + fixture.player.position());
        }).thenSucceed();
    }

    // ---- saving ----

    /** In single player the loaded tag is written out again with level.dat. */
    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = BATCH, timeoutTicks = 100)
    public static void loadingLeavesTheSavedTagAlone(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 14);
        fixture.savePlayerOn(fixture.assembleBlock(), fixture.rotating);
        TrackingPoint older = fixture.addOlderOverworldPoint();
        CompoundTag tag = fixture.savedTag();
        CompoundTag before = tag.copy();
        new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(), fixture.profile,
                ClientInformation.createDefault()).load(tag);
        helper.assertTrue(tag.equals(before), "the tag must not change");
        helper.assertTrue(fixture.point(helper.getLevel()) == older, "the overworld entry must be left alone");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = BATCH, timeoutTicks = 200)
    public static void playerWithoutLoginPointStaysWhereTheyWere(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 15);
        fixture.assembleBlock();
        fixture.write(fixture.saveUntracked(new Vec3(0.0, 0.0, 0.0), true));
        helper.startSequence().thenExecuteAfter(1, fixture::login).thenExecuteAfter(5, () -> helper.assertTrue(
                fixture.player.serverLevel() == fixture.rotating
                        && fixture.player.position().distanceTo(fixture.savedPosition) < 0.01,
                "a pedestrian must not be moved, was " + fixture.player.position())).thenSucceed();
    }

    @GameTest(template = TEMPLATE, templateNamespace = "dimblend", batch = BATCH, timeoutTicks = 100)
    public static void onlyAJumpOffTheTrainsFloorIsSavedAsAboard(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 16);
        // A cobweb sticks out of the side: part of the train, but nothing to stand on.
        fixture.set(fixture.origin.east(), Blocks.COBWEB.defaultBlockState());
        fixture.set(fixture.origin, Blocks.STONE.defaultBlockState());
        fixture.assemble(List.of(fixture.origin, fixture.origin.east()));
        helper.assertTrue(fixture.jump(0.0, 1.2, 0.0, false), "top of a jump");
        helper.assertFalse(fixture.jump(0.0, 1.2, 0.0, true), "standing on the ground");
        helper.assertFalse(fixture.jump(0.0, 4.0, 0.0, false), "far above the train");
        helper.assertFalse(fixture.jump(-1.0, 0.2, 0.0, false), "hopping next to the train, level with its floor");
        helper.assertFalse(fixture.jump(-1.0, -0.8, 0.0, false), "hopping on the ground next to the train");
        helper.assertFalse(fixture.jump(0.0, 0.2, 1.4, false), "hopping past the corner of the train");
        helper.assertFalse(fixture.jump(1.0, 0.8, 0.0, false), "above a part without collision");
        helper.succeed();
    }

    /**
     * The client's side of a login, as far as the server can tell. Its freeze runs on a spare
     * player object, so it uses the very code Sable merges into {@code Player} for both sides.
     */
    private static final class MockClient {
        private final Fixture fixture;
        private final ServerPlayer player;
        private final EmbeddedChannel channel;
        private final Map<UUID, Integer> freezes = new HashMap<>();
        private PlayerFreezeExtension self;
        /** Where on a train the client stands, in its plot. */
        @Nullable
        private Vector3dc aboard;
        /** Still loading the world: receives everything, answers only keep-alives. */
        boolean silent;

        MockClient(Fixture fixture, ServerPlayer player, EmbeddedChannel channel) {
            this.fixture = fixture;
            this.player = player;
            this.channel = channel;
            this.self = this.newLocalPlayer();
        }

        private PlayerFreezeExtension newLocalPlayer() {
            // Its own id: a second player object with the same one would take over the advancements.
            return (PlayerFreezeExtension) new ServerPlayer(this.fixture.rotating.getServer(), this.fixture.rotating,
                    new GameProfile(UUID.randomUUID(), "client"), ClientInformation.createDefault());
        }

        int freezes(UUID train) {
            return this.freezes.getOrDefault(train, 0);
        }

        void tick() {
            for (Object message = this.channel.readOutbound(); message != null; message = this.channel.readOutbound()) {
                if (message instanceof ClientboundKeepAlivePacket ping) {
                    this.player.connection.handleKeepAlive(new ServerboundKeepAlivePacket(ping.getId()));
                } else if (message instanceof ClientboundRespawnPacket) {
                    this.self = this.newLocalPlayer();
                    this.aboard = null;
                } else if (message instanceof ClientboundPlayerPositionPacket position) {
                    this.aboard = null;
                    if (!this.silent) {
                        this.player.connection.handleAcceptTeleportPacket(
                                new ServerboundAcceptTeleportationPacket(position.getId()));
                        this.move(new Vector3d(position.getX(), position.getY(), position.getZ()), false);
                    }
                } else if (message instanceof ClientboundCustomPayloadPacket custom
                        && custom.payload() instanceof ClientboundFreezePlayerPacket freeze) {
                    this.freezes.merge(freeze.subLevelID(), 1, Integer::sum);
                    this.self.sable$freezeTo(freeze.subLevelID(), freeze.localPosition());
                }
            }
            this.self.sable$tickStopFreezing();
            UUID train = this.self.sable$getFrozenToSubLevel();
            if (train != null && this.fixture.trains.getSubLevel(train) != null) {
                this.aboard = this.self.sable$getFrozenToSubLevelAnchor();
                this.self.sable$freezeTo(null, null);
            }
            if (this.aboard != null && !this.silent) {
                this.move(this.aboard, true);
            }
        }

        private void move(Vector3dc position, boolean onGround) {
            this.player.connection.handleMovePlayer(new ServerboundMovePlayerPacket.PosRot(
                    position.x(), position.y(), position.z(), 0.0F, 0.0F, onGround));
        }
    }

    /** One player and their trains, each test in its own chunks. */
    private static final class Fixture implements GameTestListener {
        final GameTestHelper helper;
        final ServerLevel rotating;
        final ServerSubLevelContainer trains;
        final SubLevelHoldingChunkMap holding;
        final GameProfile profile;
        final ChunkPos chunk;
        final BlockPos origin;
        private final BlockPos bed;
        private final Set<ChunkPos> forced = new LinkedHashSet<>();
        private final Set<BlockPos> placed = new LinkedHashSet<>();
        private final Set<UUID> cars = new LinkedHashSet<>();
        private final List<GlobalSavedSubLevelPointer> unfiled = new ArrayList<>();
        /** Respawn at this bed in a train's plot instead of {@link #bed}. */
        @Nullable
        BlockPos movingBed;
        @Nullable
        private UUID movingBedPoint;
        Vec3 savedPosition;
        ServerPlayer player;
        MockClient client;
        @Nullable
        private Connection connection;
        private boolean spectator;

        Fixture(GameTestHelper helper, int slot) {
            this.helper = helper;
            this.rotating = helper.getLevel().getServer().getLevel(DimBlendRegistries.ROTATING_LEVEL);
            if (this.rotating == null) {
                helper.fail("dimblend:rotating is not loaded by this gametest server");
            }
            this.trains = SubLevelContainer.getContainer(this.rotating);
            this.holding = this.trains.getHoldingChunkMap();
            this.profile = new GameProfile(UUID.randomUUID(), "train-relog-" + slot);
            this.chunk = new ChunkPos(AREA.x + slot % 6 * 5, AREA.z + slot / 6 * 5);
            this.origin = this.chunk.getBlockAt(8, 220, 8);
            this.bed = this.origin.offset(4, 20, 0);
            helper.testInfo.addListener(this);
            helper.onEachTick(this::tick);
            this.force(this.chunk, true);
        }

        private void tick() {
            int tick = this.rotating.getServer().getTickCount();
            if (tick != pacedTick) {
                pacedTick = tick;
                // Every chunk task wakes the server thread, so one park is not enough.
                for (long left; (left = pacedUntil - System.nanoTime()) > 0; ) {
                    LockSupport.parkNanos(left);
                }
                pacedUntil = System.nanoTime() + TICK_NANOS;
            }
            if (this.client != null) {
                this.client.tick();
            }
        }

        void force(ChunkPos pos, boolean on) {
            this.rotating.setChunkForced(pos.x, pos.z, on);
            if (on) {
                this.forced.add(pos);
            } else {
                this.forced.remove(pos);
            }
        }

        // ---- trains ----

        void set(BlockPos pos, BlockState state) {
            this.rotating.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            this.placed.add(pos);
        }

        ServerSubLevel assemble(List<BlockPos> blocks) {
            BlockPos min = blocks.stream().reduce((a, b) -> new BlockPos(Math.min(a.getX(), b.getX()),
                    Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()))).orElseThrow();
            BlockPos max = blocks.stream().reduce((a, b) -> new BlockPos(Math.max(a.getX(), b.getX()),
                    Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()))).orElseThrow();
            ServerSubLevel car = SubLevelAssemblyHelper.assembleBlocks(this.rotating, blocks.getFirst(), blocks,
                    new BoundingBox3i(min, max));
            this.cars.add(car.getUniqueId());
            return car;
        }

        /** One block in mid-air: it falls, so it is always somewhere else by the time of the login. */
        ServerSubLevel assembleBlock() {
            this.set(this.origin, Blocks.STONE.defaultBlockState());
            return this.assemble(List.of(this.origin));
        }

        ServerSubLevel assembleRestingBlock() {
            BlockPos.betweenClosed(this.origin.offset(-1, -1, -1), this.origin.offset(1, -1, 1))
                    .forEach(pos -> this.set(pos.immutable(), Blocks.STONE.defaultBlockState()));
            return this.assembleBlock();
        }

        /**
         * Three 40 block cars in a row. Their boxes overlap without touching, which is enough for
         * Sable to load them only together.
         */
        List<UUID> assembleLongTrain() {
            for (int x = 1; x <= 8; x++) {
                this.force(new ChunkPos(this.chunk.x + x, this.chunk.z), true);
            }
            List<UUID> ids = new ArrayList<>();
            ids.add(this.assembleCar(0, 0, 0, 2).getUniqueId());
            ids.add(this.assembleCar(38, 4, 40, 2).getUniqueId());
            ids.add(this.assembleCar(76, 0, 40, 2).getUniqueId());
            return ids;
        }

        /** A 41 block beam, and a post on it that reaches from the beam to {@code postEnd}. */
        private ServerSubLevel assembleCar(int x, int y, int post, int postEnd) {
            List<BlockPos> blocks = new ArrayList<>();
            for (int i = 0; i <= 40; i++) {
                blocks.add(this.origin.offset(x + i, y, 0));
            }
            for (int height = Math.min(y, postEnd); height <= Math.max(y, postEnd); height++) {
                if (height != y) {
                    blocks.add(this.origin.offset(x + post, height, 0));
                }
            }
            blocks.forEach(pos -> this.set(pos, Blocks.STONE.defaultBlockState()));
            return this.assemble(blocks);
        }

        ServerSubLevel assembleBedCar() {
            List<BlockPos> blocks = new ArrayList<>();
            BlockPos.betweenClosed(this.origin.offset(-2, 0, -2), this.origin.offset(2, 0, 2)).forEach(pos -> {
                this.set(pos.immutable(), Blocks.STONE.defaultBlockState());
                blocks.add(pos.immutable());
            });
            BlockState bedState = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.EAST);
            this.set(this.origin.above(), bedState.setValue(BedBlock.PART, BedPart.HEAD));
            this.set(this.origin.above().west(), bedState.setValue(BedBlock.PART, BedPart.FOOT));
            blocks.add(this.origin.above());
            blocks.add(this.origin.above().west());
            return this.assemble(blocks);
        }

        BlockPos bedInPlot(UUID car) {
            BlockPos inPlot = BlockPos.containing(JOMLConversion.toMojang(this.train(car).logicalPose()
                    .transformPositionInverse(JOMLConversion.toJOML(Vec3.atCenterOf(this.origin.above())))));
            this.helper.assertTrue(this.rotating.getBlockState(inPlot).is(Blocks.RED_BED), "the bed must have moved");
            return inPlot;
        }

        ServerSubLevel train(UUID car) {
            return (ServerSubLevel) this.trains.getSubLevel(car);
        }

        /** Let the game unload the trains into memory by no longer keeping their chunks. */
        GameTestSequence unload(GameTestSequence sequence, UUID... ids) {
            Set<ChunkPos> chunks = new LinkedHashSet<>();
            return sequence.thenExecute(() -> {
                chunks.addAll(this.forced);
                chunks.forEach(pos -> this.force(pos, false));
            }).thenWaitUntil(() -> {
                for (UUID id : ids) {
                    this.helper.assertTrue(this.train(id) == null, "train must unload");
                }
                for (ChunkPos pos : chunks) {
                    this.helper.assertTrue(this.rotating.getChunkSource().getChunkNow(pos.x, pos.z) == null,
                            "chunk must unload " + pos);
                }
            });
        }

        void assertInHolding(UUID train) {
            this.helper.assertTrue(this.holding.getHoldingSubLevel(train) != null, "train must still be in memory");
        }

        GameTestSequence storeOnDisk(GameTestSequence sequence, UUID... ids) {
            return this.unload(sequence, ids).thenExecute(() -> {
                this.holding.saveAll();
                for (UUID id : ids) {
                    this.helper.assertTrue(this.holding.getHoldingSubLevel(id) == null, "train must leave memory");
                }
            });
        }

        /** The train's data can be read, but the chunk it was filed under no longer lists it. */
        GameTestSequence breakOnDisk(GameTestSequence sequence, UUID train) {
            return this.storeOnDisk(sequence, train).thenExecute(() -> {
                GlobalSavedSubLevelPointer pointer = this.point(this.rotating).lastSavedSubLevelPointer();
                var filed = this.holding.getStorage().attemptLoadHoldingChunk(pointer.chunkPos());
                this.helper.assertTrue(filed.getSubLevelPointers().remove(pointer.local()), "train must be filed");
                this.holding.getStorage().attemptSaveHoldingChunk(pointer.chunkPos(), filed);
                this.unfiled.add(pointer);
            });
        }

        /** What the region purge and Sable's removal observer leave behind for a deleted train. */
        void loseTrain(ServerLevel level) {
            points(level).setTrackingPoint(this.profile.getId(),
                    new TrackingPoint(false, null, null, JOMLConversion.toJOML(this.savedPosition), null));
        }

        // ---- saves ----

        ServerPlayer rider(ServerLevel level, Vec3 offset) {
            ServerPlayer rider = new ServerPlayer(level.getServer(), level, this.profile,
                    ClientInformation.createDefault());
            this.savedPosition = Vec3.atBottomCenterOf(this.origin.above()).add(offset);
            rider.setPos(this.savedPosition);
            if (this.movingBed != null) {
                rider.setRespawnPosition(DimBlendRegistries.ROTATING_LEVEL, this.movingBed, 0.0F, false, false);
                this.movingBedPoint = ((ServerPlayerRespawnExtension) rider).sable$getRespawnPoint();
                this.helper.assertTrue(this.movingBedPoint != null, "Sable must track the bed");
            } else {
                // The mock client does not fall, and would be kicked for hovering here.
                this.set(this.bed.below(), Blocks.STONE.defaultBlockState());
                rider.setRespawnPosition(DimBlendRegistries.ROTATING_LEVEL, this.bed, 0.0F, true, false);
            }
            return rider;
        }

        void savePlayerOn(ServerSubLevel train, ServerLevel level) {
            ServerPlayer rider = this.rider(level, Vec3.ZERO);
            ((EntityMovementExtension) rider).sable$setTrackingSubLevel(train);
            CompoundTag tag = rider.saveWithoutId(new CompoundTag());
            this.helper.assertTrue(tag.hasUUID("LoginPoint"), "Sable must record a login point");
            Entity cart = EntityType.MINECART.create(this.rotating);
            cart.setPos(this.savedPosition);
            CompoundTag entity = new CompoundTag();
            cart.save(entity);
            CompoundTag vehicle = new CompoundTag();
            vehicle.put("Entity", entity);
            vehicle.putUUID("Attach", cart.getUUID());
            tag.put("RootVehicle", vehicle);
            this.write(tag);
        }

        /** Saves a player Sable no longer tracks but last saw on the first train. */
        CompoundTag saveUntracked(Vec3 offset, boolean onGround) {
            ServerPlayer rider = this.rider(this.rotating, offset);
            ((EntityMovementExtension) rider).sable$setTrackingSubLevel(this.train(this.cars.iterator().next()));
            ((EntityMovementExtension) rider).sable$setTrackingSubLevel(null);
            rider.setOnGround(onGround);
            return rider.saveWithoutId(new CompoundTag());
        }

        boolean jump(double x, double y, double z, boolean onGround) {
            return this.saveUntracked(new Vec3(x, y, z), onGround).contains("LoginPoint");
        }

        /** Spectators can be kept from loading or ticking chunks, by a vanilla game rule. */
        void makeSpectator() {
            this.spectator = true;
            spectatorTests++;
            this.spectatorsLoadChunks(false);
            CompoundTag tag = this.savedTag();
            tag.putInt("playerGameType", GameType.SPECTATOR.getId());
            this.write(tag);
        }

        private void spectatorsLoadChunks(boolean load) {
            this.rotating.getGameRules().getRule(GameRules.RULE_SPECTATORSGENERATECHUNKS)
                    .set(load, this.rotating.getServer());
        }

        private Path playerFile(LevelResource folder, String extension) {
            return this.rotating.getServer().getWorldPath(folder).resolve(this.profile.getId() + extension);
        }

        void write(CompoundTag tag) {
            try {
                Path file = this.playerFile(LevelResource.PLAYER_DATA_DIR, ".dat");
                Files.createDirectories(file.getParent());
                NbtIo.writeCompressed(NbtUtils.addCurrentDataVersion(tag), file);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        CompoundTag savedTag() {
            try {
                return NbtIo.readCompressed(this.playerFile(LevelResource.PLAYER_DATA_DIR, ".dat"),
                        NbtAccounter.unlimitedHeap());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private static SubLevelTrackingPointSavedData points(ServerLevel level) {
            return SubLevelTrackingPointSavedData.getOrLoad(level);
        }

        @Nullable
        TrackingPoint point(ServerLevel level) {
            return points(level).getTrackingPoint(this.profile.getId());
        }

        TrackingPoint addOlderOverworldPoint() {
            TrackingPoint older = new TrackingPoint(false, null, null, new Vector3d(1.0, 2.0, 3.0), null);
            points(this.helper.getLevel()).setTrackingPoint(this.profile.getId(), older);
            return older;
        }

        // ---- the login ----

        MockClient login() {
            MinecraftServer server = this.rotating.getServer();
            CommonListenerCookie cookie = CommonListenerCookie.createInitial(this.profile, false);
            this.player = server.getPlayerList().getPlayerForLogin(this.profile, cookie.clientInformation());
            this.connection = new Connection(PacketFlow.SERVERBOUND);
            EmbeddedChannel channel = new EmbeddedChannel(this.connection);
            NetworkRegistry.configureMockConnection(this.connection);
            server.getPlayerList().placeNewPlayer(this.connection, this.player, cookie);
            server.getConnection().getConnections().add(this.connection);
            this.client = new MockClient(this, this.player, channel);
            return this.client;
        }

        void quit() {
            MinecraftServer server = this.rotating.getServer();
            server.getConnection().getConnections().remove(this.connection);
            if (server.getPlayerList().getPlayer(this.profile.getId()) == this.player) {
                server.getPlayerList().remove(this.player);
            }
            this.connection.disconnect(Component.literal("test"));
            this.connection = null;
            this.client = null;
        }

        boolean isFrozen() {
            return ((PlayerFreezeExtension) this.player).sable$getFrozenToSubLevel() != null;
        }

        boolean isFrozenTo(UUID train) {
            return train.equals(((PlayerFreezeExtension) this.player).sable$getFrozenToSubLevel());
        }

        boolean isEntityTicking(ChunkPos pos) {
            return this.rotating.getChunkSource().chunkMap.getDistanceManager().inEntityTickingRange(pos.toLong());
        }

        /** Chunk tickets held for the current player; the ticket's key is their entity id. */
        long tickets() {
            return this.tickets(this.player);
        }

        long tickets(ServerPlayer owner) {
            return ((DistanceManagerAccessor) this.rotating.getChunkSource().chunkMap.getDistanceManager())
                    .dimblend$getTickets().values().stream().flatMap(Set::stream)
                    .filter(ticket -> ticket.getType().toString().equals(TICKET_NAME)
                            && ticket.toString().contains("(" + owner.getId() + ")"))
                    .count();
        }

        void assertNoTickets() {
            this.helper.assertTrue(this.tickets() == 0, "chunk tickets left over: " + this.tickets());
        }

        void assertPointSettled() {
            this.helper.assertTrue(this.point(this.rotating) == null, "the login point must be used up");
        }

        void assertOnline() {
            this.helper.assertTrue(this.rotating.getServer().getPlayerList().getPlayer(this.profile.getId())
                    == this.player, "player must still be connected");
        }

        void assertLoaded(List<UUID> ids) {
            ids.forEach(id -> this.helper.assertTrue(this.train(id) != null, "car must be loaded " + id));
        }

        boolean isAboard(UUID train) {
            var tracked = Sable.HELPER.getTrackingSubLevel(this.player);
            return !this.isFrozen() && tracked != null && tracked.getUniqueId().equals(train);
        }

        void assertAboard(UUID train) {
            this.assertOnline();
            this.helper.assertTrue(this.isAboard(train), "player must be back on the train, frozen " + this.isFrozen()
                    + ", tracked " + Sable.HELPER.getTrackingSubLevel(this.player));
            var pose = this.train(train).logicalPose();
            Vec3 centre = JOMLConversion.toMojang(pose.position());
            this.helper.assertTrue(this.player.position().distanceTo(centre) < 25.0
                            && Math.abs(this.player.getY() - centre.y) < 5.0,
                    "player must be at the train " + centre + ", was " + this.player.position());
            this.helper.assertFalse(this.player.isPassenger(), "the saved vehicle must not be rebuilt");
        }

        void assertAtBed() {
            this.assertOnline();
            this.helper.assertTrue(this.player.serverLevel() == this.rotating
                            && this.player.position().distanceTo(Vec3.atBottomCenterOf(this.bed)) < 1.0,
                    "player must be at their respawn point " + this.bed + ", was " + this.player.position()
                            + " in " + this.player.serverLevel().dimension().location());
        }

        // ---- cleaning up, whatever the outcome ----

        @Override
        public void testPassed(GameTestInfo test, GameTestRunner runner) {
            this.cleanUp();
        }

        @Override
        public void testFailed(GameTestInfo test, GameTestRunner runner) {
            this.cleanUp();
        }

        @Override
        public void testStructureLoaded(GameTestInfo testInfo) {}

        @Override
        public void testAddedForRerun(GameTestInfo oldTest, GameTestInfo newTest, GameTestRunner runner) {}

        private void cleanUp() {
            if (this.connection != null) {
                this.quit();
            }
            this.cars.forEach(this::discard);
            this.unfiled.forEach(pointer -> this.holding.getStorage().attemptSaveSubLevel(pointer, null));
            points(this.rotating).removeTrackingPoint(this.profile.getId());
            points(this.helper.getLevel()).removeTrackingPoint(this.profile.getId());
            if (this.movingBedPoint != null) {
                points(this.rotating).removeTrackingPoint(this.movingBedPoint);
            }
            this.placed.forEach(pos -> this.rotating.setBlock(pos, Blocks.AIR.defaultBlockState(),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE));
            List.copyOf(this.forced).forEach(pos -> this.force(pos, false));
            if (this.spectator && --spectatorTests == 0) {
                this.spectatorsLoadChunks(true);
            }
            try {
                Files.deleteIfExists(this.playerFile(LevelResource.PLAYER_DATA_DIR, ".dat"));
                Files.deleteIfExists(this.playerFile(LevelResource.PLAYER_DATA_DIR, ".dat_old"));
                Files.deleteIfExists(this.playerFile(LevelResource.PLAYER_STATS_DIR, ".json"));
                Files.deleteIfExists(this.playerFile(LevelResource.PLAYER_ADVANCEMENTS_DIR, ".json"));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private void discard(UUID car) {
            ServerSubLevel loaded = this.train(car);
            if (loaded != null) {
                this.trains.removeForceLoadTicket(loaded, SubLevelLoadingTicketType.COMMAND_FORCED, Unit.INSTANCE);
                this.trains.removeSubLevel(loaded, SubLevelRemovalReason.REMOVED);
                return;
            }
            SubLevelHoldingChunkMapAccessor maps = (SubLevelHoldingChunkMapAccessor) this.holding;
            var held = maps.dimblend$getAllHoldingSubLevels().remove(car);
            maps.dimblend$getLoadedHoldingChunks().values().forEach(filed -> {
                ((SubLevelHoldingChunkAccessor) filed).dimblend$getLoadedHoldingSubLevelsMap().remove(car);
                if (held != null && held.pointer() != null
                        && held.pointer().chunkPos().equals(filed.getChunkPos())) {
                    filed.getSubLevelPointers().remove(held.pointer().local());
                }
            });
            if (held != null && held.pointer() != null) {
                this.holding.getStorage().attemptSaveSubLevel(held.pointer(), null);
            }
        }
    }
}
