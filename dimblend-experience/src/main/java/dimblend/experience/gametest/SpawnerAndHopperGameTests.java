package dimblend.experience.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import dimblend.experience.spawner.SpawnerWaveRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.vehicle.MinecartHopper;
import net.minecraft.world.entity.vehicle.MinecartSpawner;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.TrialSpawnerBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.entity.TrialSpawnerBlockEntity;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerState;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests for three spawner / hopper rules that can only be observed in a live level:
 *
 * <ul>
 *   <li><b>A12</b> - after {@link SpawnerWaveRules#WAVE_LIMIT} spawned waves the spawner retires
 *       itself (block flavour plus {@code MinecartSpawner}), and the wave counter is counted by
 *       real spawns, not by failed attempts, so {@code MaxNearbyEntities} can no longer throttle
 *       it. Exercised for both the block and the minecart flavour: the block flavour goes down the
 *       {@code owner == null} fallback of the wave mixin and must not drop a spawner item, the
 *       minecart flavour goes down the entity branch and must drop a plain minecart.</li>
 *   <li><b>A13</b> - the trial spawner retires itself once it leaves
 *       {@code EJECTING_REWARD} for {@code COOLDOWN}, i.e. after it handed out its reward.</li>
 *   <li><b>A15</b> - a hopper never pushes into or pulls from another hopper block or a hopper
 *       minecart, while plain container transfer keeps working.</li>
 * </ul>
 *
 * <p>Every test uses the {@code density_chamber} 7x5x7 all-air template ({@code x/z} 1..5 and
 * {@code y} 1..3 are interior air, {@code y=0}/{@code y=4} floors and ceilings are built by
 * {@link #buildChamber}). Each test owns its {@code batch} so it runs alone: all of them put real
 * players into {@code ServerLevel#players()} and spawn real monsters, and the default batch would
 * run them concurrently in the same structure area.</p>
 *
 * <p>Block entities and structures are cleared by the framework between tests, so the only
 * resources that need explicit cleanup are the test players (they must leave
 * {@code ServerLevel#players()} or the next test would see a stale listener), the monsters spawned
 * on purpose, and the minecarts.</p>
 */
@GameTestHolder("dimblend_experience")
@PrefixGameTestTemplate(false)
public final class SpawnerAndHopperGameTests {

    private static final String TEMPLATE = "density_chamber";
    private static final String NAMESPACE = "dimblend_experience";

    private static final BlockPos SPAWNER = new BlockPos(3, 2, 3);
    private static final BlockPos PLAYER = new BlockPos(3, 2, 9);
    private static final BlockPos TRIAL_SPAWNER = new BlockPos(3, 2, 3);
    private static final BlockPos TRIAL_PLAYER = new BlockPos(3, 1, 5);
    private static final BlockPos SPAWNER_RAIL = new BlockPos(3, 1, 3);

    /**
     * A12 (block flavour): the wave counter is fed by {@code tryAddFreshEntityWithPassengers} and
     * the nearby-entity census is short-circuited, so a spawner keeps spawning although
     * {@code MaxNearbyEntities} is already exceeded, and it destroys itself (without dropping a
     * spawner item) right after wave {@link SpawnerWaveRules#WAVE_LIMIT}.
     *
     * <p>The chamber is sealed in stone so the zombies cannot burn and cannot reach the player
     * standing outside the box. Three zombies are placed before the test starts: they are the
     * proof that the vanilla nearby cap ({@code MaxNearbyEntities=1}) is being ignored, because
     * any wave that still lands bumps the count past it.</p>
     */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 240,
            batch = "spawner_wave_block_retire")
    public static void spawnerIgnoresNearbyCapAndSelfDestructsAfterEightWaves(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<ServerPlayer> players = new ArrayList<>();
        try {
            buildChamber(helper);
            helper.setBlock(SPAWNER, Blocks.SPAWNER);
            configureBlockSpawner(helper, level, SpawnerWaveRules.WAVE_LIMIT - 1);
            helper.spawn(EntityType.ZOMBIE, new BlockPos(1, 1, 2));
            helper.spawn(EntityType.ZOMBIE, new BlockPos(2, 1, 2));
            helper.spawn(EntityType.ZOMBIE, new BlockPos(5, 1, 5));
            players.add(spawnerTestPlayer(helper, PLAYER, "dbx-wave-block"));
        } catch (RuntimeException failure) {
            releasePlayers(level, players);
            discardZombies(level, chamberArea(helper));
            throw failure;
        }

        // Two independent conditions that only become true at different ticks: polling is the
        // only way to assert both (the first spawned zombie already satisfies the count).
        helper.succeedWhen(() -> {
            AABB area = chamberArea(helper);
            int zombies = level.getEntitiesOfClass(Zombie.class, area, Zombie::isAlive).size();
            helper.assertTrue(zombies >= 4,
                    "the spawner must keep spawning although " + (zombies - 1)
                            + " zombie(s) already exceed MaxNearbyEntities=1 (expected >=4, got " + zombies + ")");
            BlockState state = level.getBlockState(helper.absolutePos(SPAWNER));
            helper.assertTrue(state.isAir(),
                    "the spawner block must self-destruct after wave " + SpawnerWaveRules.WAVE_LIMIT
                            + ", got " + state);
            helper.assertTrue(itemEntities(level, area, Items.SPAWNER).isEmpty(),
                    "the retiring spawner block must not drop a spawner item");
            // The predicate only reaches this point when it passes, which is the only moment at
            // which the leftover state may go away again.
            releasePlayers(level, players);
            discardZombies(level, area);
        });
    }

    /**
     * A12 (minecart flavour): same wave pipeline, but the owner is an entity, so retirement must
     * discard the minecart and pop a plain minecart item in its place.
     *
     * <p>The cart sits on a rail so {@code AbstractMinecart#tick} keeps it in place and its
     * {@code blockPosition()} stays the spawn centre. The drop is polled instead of read at a
     * fixed tick: zombies spawned by the cart can pick items up, but every drop starts with the
     * default 10 tick pickup delay, so polling catches it inside that window.</p>
     */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 200,
            batch = "spawner_wave_minecart_retire")
    public static void minecartSpawnerSelfDestructsAfterEightWavesAndDropsMinecart(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<ServerPlayer> players = new ArrayList<>();
        List<MinecartSpawner> carts = new ArrayList<>();
        try {
            buildChamber(helper);
            helper.setBlock(SPAWNER_RAIL, Blocks.RAIL.defaultBlockState());
            MinecartSpawner cart = helper.spawn(EntityType.SPAWNER_MINECART, new Vec3(3.5D, 1.0625D, 3.5D));
            carts.add(cart);
            cart.getSpawner().setEntityId(EntityType.ZOMBIE, level, level.getRandom(), helper.absolutePos(SPAWNER_RAIL));
            cart.getSpawner().load(level, helper.absolutePos(SPAWNER_RAIL), spawnerTag(SpawnerWaveRules.WAVE_LIMIT - 1));
            players.add(spawnerTestPlayer(helper, PLAYER, "dbx-wave-cart"));
        } catch (RuntimeException failure) {
            releasePlayers(level, players);
            discardMinecarts(carts);
            discardZombies(level, chamberArea(helper));
            throw failure;
        }

        helper.succeedWhen(() -> {
            helper.assertTrue(carts.get(0).isRemoved(),
                    "the minecart spawner must remove itself after wave " + SpawnerWaveRules.WAVE_LIMIT);
            List<ItemEntity> drops = itemEntities(level, new AABB(helper.absolutePos(SPAWNER_RAIL)).inflate(4.0D),
                    Items.MINECART);
            helper.assertTrue(!drops.isEmpty(),
                    "the retiring minecart spawner must drop a minecart item where the cart was");
            releasePlayers(level, players);
            discardZombies(level, chamberArea(helper));
        });
    }

    /**
     * A13: the trial spawner must self-destruct on the {@code EJECTING_REWARD -> COOLDOWN}
     * transition. The block state is forced to {@code EJECTING_REWARD} and the data is seeded
     * through NBT, because the state machine path that normally reaches it runs a full spawn cycle
     * first.
     *
     * <p>Two details make the seeding precise:
     * <ul>
     *   <li>{@code registered_players} is the real storage form of {@code detectedPlayers}; the
     *       {@code EJECTING_REWARD} branch never detects players itself, so without a seeded UUID
     *       the reward shutter would close without ever ejecting anything.</li>
     *   <li>{@code cooldown_ends_at = gameTime + 1} makes the 30 tick ejection gate
     *       ({@code (gameTime - (cooldown_ends_at - targetCooldownLength)) % 30 == 0}, with the
     *       default {@code target_cooldown_length} divisible by 30) open one tick later and again
     *       30 ticks after that, when the now empty player set turns the state into
     *       {@code COOLDOWN}.</li>
     * </ul>
     * The {@code x}/{@code y}/{@code z} keys are mandatory: {@code BlockEntity#loadAdditional}
     * overwrites {@code worldPosition} from them and the later {@code setState} writes the block
     * state at that position.</p>
     */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 200,
            batch = "trial_spawner_reward_retire")
    public static void trialSpawnerSelfDestructsAfterRewardEjection(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<ServerPlayer> players = new ArrayList<>();
        BlockPos trialSpawner = TRIAL_SPAWNER;
        try {
            buildChamber(helper);
            helper.setBlock(trialSpawner, Blocks.TRIAL_SPAWNER.defaultBlockState()
                    .setValue(TrialSpawnerBlock.STATE, TrialSpawnerState.EJECTING_REWARD));
            ServerPlayer player = spawnerTestPlayer(helper, TRIAL_PLAYER, "dbx-trial-spawner");
            players.add(player);
            List<UUID> detected = new ArrayList<>();
            detected.add(player.getUUID());
            configureTrialSpawner(helper, level, trialSpawner, detected);
        } catch (RuntimeException failure) {
            releasePlayers(level, players);
            throw failure;
        }

        // 100 ticks is well past the worst case (first ejection tick + one 30 tick gate).
        helper.runAfterDelay(100, () -> {
            try {
                BlockState state = level.getBlockState(helper.absolutePos(trialSpawner));
                helper.assertTrue(state.isAir(),
                        "the trial spawner must self-destruct when it leaves EJECTING_REWARD for COOLDOWN, got " + state);
            } finally {
                releasePlayers(level, players);
            }
            helper.succeed();
        });
    }

    /**
     * A15: hoppers never exchange items with another hopper block or a hopper minecart, in either
     * direction, while vanilla transfer (including the sped up cooldown) keeps working.
     *
     * <p>Layout inside the chamber:
     * <ul>
     *   <li>{@code (1,1,1) -> (2,1,1)} hopper into hopper: blocked, the source keeps its iron.</li>
     *   <li>{@code (4,3,1) -> (4,2,1)} hopper into hopper (vertical): blocked, the source keeps
     *       its gold.</li>
     *   <li>{@code (1,3,5) -> minecart at (1,2,5)} hopper into hopper minecart: blocked, the
     *       hopper keeps its copper and the cart stays empty.</li>
     *   <li>{@code (4,1,5) -> minecart at (4,2,5)} hopper under hopper minecart: blocked, the
     *       cart keeps its diamonds.</li>
     *   <li>{@code (1,1,4) -> chest at (2,1,4)} control: the four emeralds must arrive.</li>
     * </ul>
     * 30 ticks are enough because {@code VanillaHopperSpeed} moves one item every 2 ticks instead
     * of 8, so the control transfer finishes four times inside the window.</p>
     */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 120,
            batch = "hopper_no_hopper_transfer")
    public static void hopperNeverTransfersToOrFromHopperOrMinecartHopper(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<MinecartHopper> carts = new ArrayList<>();
        BlockPos hopperA = new BlockPos(1, 1, 1);
        BlockPos hopperB = new BlockPos(2, 1, 1);
        BlockPos hopperTop = new BlockPos(4, 3, 1);
        BlockPos hopperBottom = new BlockPos(4, 2, 1);
        BlockPos hopperIntoSideCart = new BlockPos(1, 3, 5);
        BlockPos sideCartRail = new BlockPos(1, 2, 5);
        BlockPos hopperUnderCart = new BlockPos(4, 1, 5);
        BlockPos underCartRail = new BlockPos(4, 2, 5);
        BlockPos hopperIntoChest = new BlockPos(1, 1, 4);
        BlockPos chest = new BlockPos(2, 1, 4);
        try {
            buildChamber(helper);

            placeHopper(helper, hopperA, Direction.EAST);
            placeHopper(helper, hopperB, Direction.DOWN);
            placeHopper(helper, hopperTop, Direction.DOWN);
            placeHopper(helper, hopperBottom, Direction.DOWN);

            placeHopper(helper, hopperIntoSideCart, Direction.DOWN);
            helper.setBlock(sideCartRail.below(), Blocks.STONE);
            helper.setBlock(sideCartRail, Blocks.RAIL.defaultBlockState());
            MinecartHopper sideCart = helper.spawn(EntityType.HOPPER_MINECART, new Vec3(1.5D, 2.0625D, 5.5D));
            carts.add(sideCart);

            placeHopper(helper, hopperUnderCart, Direction.DOWN);
            helper.setBlock(underCartRail, Blocks.RAIL.defaultBlockState());
            MinecartHopper underCart = helper.spawn(EntityType.HOPPER_MINECART, new Vec3(4.5D, 2.0625D, 5.5D));
            carts.add(underCart);

            placeHopper(helper, hopperIntoChest, Direction.EAST);
            helper.setBlock(chest, Blocks.CHEST.defaultBlockState());

            putItem(hopperEntity(helper, hopperA), 0, Items.IRON_INGOT, 4);
            putItem(hopperEntity(helper, hopperTop), 0, Items.GOLD_INGOT, 4);
            putItem(hopperEntity(helper, hopperIntoSideCart), 0, Items.COPPER_INGOT, 4);
            putItem(underCart, 0, Items.DIAMOND, 4);
            putItem(hopperEntity(helper, hopperIntoChest), 0, Items.EMERALD, 4);
        } catch (RuntimeException failure) {
            discardMinecarts(carts);
            throw failure;
        }

        final MinecartHopper sideCartRef = carts.get(0);
        final MinecartHopper underCartRef = carts.get(1);
        helper.runAfterDelay(30, () -> {
            try {
                assertCount(helper, hopperEntity(helper, hopperB), Items.IRON_INGOT, 0,
                        "a hopper must never receive items from the hopper behind it");
                assertCount(helper, hopperEntity(helper, hopperA), Items.IRON_INGOT, 4,
                        "the blocked hopper must keep its iron: nothing may push into it either");
                assertCount(helper, hopperEntity(helper, hopperBottom), Items.GOLD_INGOT, 0,
                        "a hopper must never receive items from the hopper above it");
                assertCount(helper, hopperEntity(helper, hopperTop), Items.GOLD_INGOT, 4,
                        "the blocked hopper must keep its gold");
                assertCount(helper, sideCartRef, Items.COPPER_INGOT, 0,
                        "a hopper must never fill the hopper minecart beside it");
                assertCount(helper, hopperEntity(helper, hopperIntoSideCart), Items.COPPER_INGOT, 4,
                        "the hopper above a hopper minecart must keep its copper");
                assertCount(helper, hopperEntity(helper, hopperUnderCart), Items.DIAMOND, 0,
                        "a hopper must never pull items out of the hopper minecart above it");
                assertCount(helper, underCartRef, Items.DIAMOND, 4,
                        "the hopper minecart above the hopper must keep its diamonds");

                int chestEmeralds = count(container(helper, chest), Items.EMERALD);
                int handedOver = count(container(helper, hopperIntoChest), Items.EMERALD);
                helper.assertTrue(chestEmeralds > 0,
                        "control: a plain chest must still receive emeralds, got " + chestEmeralds);
                helper.assertTrue(chestEmeralds + handedOver == 4,
                        "control: all 4 emeralds must end up in the chest, got " + chestEmeralds
                                + " in the chest and " + handedOver + " still in the hopper");
            } finally {
                discardMinecarts(carts);
            }
            helper.succeed();
        });
    }

    // ------------------------------------------------------------------------------------------
    // setup helpers
    // ------------------------------------------------------------------------------------------

    /** 7x5x7 all-air template turned into a light-sealed stone box ({@code y=0}/{@code y=4} plus walls). */
    private static void buildChamber(GameTestHelper helper) {
        for (int x = 0; x < 7; x++) {
            for (int z = 0; z < 7; z++) {
                helper.setBlock(x, 0, z, Blocks.STONE);
                helper.setBlock(x, 4, z, Blocks.STONE);
            }
        }
        for (int y = 1; y <= 3; y++) {
            for (int x = 0; x < 7; x++) {
                helper.setBlock(x, y, 0, Blocks.STONE);
                helper.setBlock(x, y, 6, Blocks.STONE);
            }
            for (int z = 1; z <= 5; z++) {
                helper.setBlock(0, y, z, Blocks.STONE);
                helper.setBlock(6, y, z, Blocks.STONE);
            }
        }
    }

    /**
     * Arms the block spawner with {@code waves} already counted waves: {@code Delay=1} makes the
     * next tick decrement the delay and the tick after that attempt a spawn, and
     * {@code MaxNearbyEntities=1} is deliberately far below what the chamber holds.
     */
    private static void configureBlockSpawner(GameTestHelper helper, ServerLevel level, int waves) {
        BlockEntity blockEntity = helper.getBlockEntity(SPAWNER);
        helper.assertTrue(blockEntity instanceof SpawnerBlockEntity, "spawner block entity missing");
        SpawnerBlockEntity spawner = (SpawnerBlockEntity) blockEntity;
        spawner.setEntityId(EntityType.ZOMBIE, level.getRandom());
        spawner.getSpawner().load(level, helper.absolutePos(SPAWNER), spawnerTag(waves));
        spawner.setChanged();
    }

    private static CompoundTag spawnerTag(int waves) {
        CompoundTag tag = new CompoundTag();
        tag.putShort("Delay", (short) 1);
        tag.putShort("MinSpawnDelay", (short) 1);
        tag.putShort("MaxSpawnDelay", (short) 2);
        tag.putShort("SpawnCount", (short) 1);
        tag.putShort("MaxNearbyEntities", (short) 1);
        tag.putShort("RequiredPlayerRange", (short) 16);
        tag.putShort("SpawnRange", (short) 2);
        tag.putInt(SpawnerWaveRules.NBT_KEY, waves);
        return tag;
    }

    /**
     * Seeds the trial spawner data. The absolute {@code x}/{@code y}/{@code z} keys are required
     * (the block entity reloads {@code worldPosition} from them), and the tag is parsed through the
     * same codec the block entity uses so a malformed tag fails here instead of silently leaving
     * the default data in place.
     */
    private static void configureTrialSpawner(GameTestHelper helper, ServerLevel level, BlockPos relative,
            List<UUID> detectedPlayers) {
        BlockEntity blockEntity = helper.getBlockEntity(relative);
        helper.assertTrue(blockEntity instanceof TrialSpawnerBlockEntity, "trial spawner block entity missing");
        TrialSpawnerBlockEntity spawner = (TrialSpawnerBlockEntity) blockEntity;
        BlockPos absolute = helper.absolutePos(relative);
        CompoundTag tag = new CompoundTag();
        tag.putInt("x", absolute.getX());
        tag.putInt("y", absolute.getY());
        tag.putInt("z", absolute.getZ());
        tag.putLong("cooldown_ends_at", level.getGameTime() + 1L);
        tag.putString("ejecting_loot_table", "minecraft:spawners/trial_chamber/consumables");
        ListTag players = new ListTag();
        for (UUID id : detectedPlayers) {
            players.add(NbtUtils.createUUID(id));
        }
        tag.put("registered_players", players);
        helper.assertTrue(spawner.getTrialSpawner().codec().parse(NbtOps.INSTANCE, tag).result().isPresent(),
                "trial spawner data must parse: " + tag);
        spawner.loadWithComponents(tag, level.registryAccess());
        spawner.setChanged();
    }

    private static void placeHopper(GameTestHelper helper, BlockPos pos, Direction facing) {
        helper.setBlock(pos, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, facing));
    }

    private static void putItem(Container container, int slot, Item item, int amount) {
        container.setItem(slot, new ItemStack(item, amount));
        container.setChanged();
    }

    // ------------------------------------------------------------------------------------------
    // inspection helpers
    // ------------------------------------------------------------------------------------------

    private static HopperBlockEntity hopperEntity(GameTestHelper helper, BlockPos pos) {
        BlockEntity blockEntity = helper.getBlockEntity(pos);
        helper.assertTrue(blockEntity instanceof HopperBlockEntity, "hopper block entity missing at " + pos);
        return (HopperBlockEntity) blockEntity;
    }

    private static Container container(GameTestHelper helper, BlockPos pos) {
        BlockEntity blockEntity = helper.getBlockEntity(pos);
        helper.assertTrue(blockEntity instanceof Container, "container block entity missing at " + pos);
        return (Container) blockEntity;
    }

    private static void assertCount(GameTestHelper helper, Container container, Item item, int expected, String message) {
        int actual = count(container, item);
        helper.assertTrue(actual == expected, message + " (expected " + expected + ", got " + actual + ")");
    }

    private static int count(Container container, Item item) {
        int total = 0;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (stack.is(item)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    /** 7x7x7 box around the spawner: all zombies the waves can place stay inside it. */
    private static AABB chamberArea(GameTestHelper helper) {
        return new AABB(helper.absolutePos(SPAWNER)).inflate(3.0D);
    }

    private static List<ItemEntity> itemEntities(ServerLevel level, AABB area, Item item) {
        return level.getEntitiesOfClass(ItemEntity.class, area,
                entity -> entity.isAlive() && entity.getItem().is(item));
    }

    // ------------------------------------------------------------------------------------------
    // cleanup helpers
    // ------------------------------------------------------------------------------------------

    /**
     * The spawner needs a player in {@code ServerLevel#players()}. Give it a no-op packet
     * listener: Create kinetic block entities broadcast particles to every player in the level,
     * and a null connection would crash the server tick.
     */
    private static ServerPlayer spawnerTestPlayer(GameTestHelper helper, BlockPos pos, String name) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = new ServerPlayer(level.getServer(), level,
                new GameProfile(UUID.randomUUID(), name), ClientInformation.createDefault());
        new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), player,
                CommonListenerCookie.createInitial(player.getGameProfile(), false)) {
            @Override
            public void send(Packet<?> packet) {
            }
        };
        player.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        player.setPos(helper.absolutePos(pos).getCenter());
        level.players().add(player);
        return player;
    }

    private static void releasePlayers(ServerLevel level, List<ServerPlayer> players) {
        level.players().removeAll(players);
        players.clear();
    }

    private static void discardZombies(ServerLevel level, AABB area) {
        for (Zombie zombie : level.getEntitiesOfClass(Zombie.class, area, Zombie::isAlive)) {
            zombie.discard();
        }
    }

    private static void discardMinecarts(List<? extends Entity> carts) {
        for (Entity cart : carts) {
            cart.discard();
        }
    }

    private SpawnerAndHopperGameTests() {
    }
}
