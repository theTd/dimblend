package dimblend.experience.gametest;

import dev.minhnh.yetanotherthirst.core.purity.WaterPurity;
import dimblend.experience.compat.yat.WaterSourceAttachments;
import dimblend.experience.compat.yat.WaterSourceGeneration;
import dimblend.experience.compat.yat.WaterSourceOverrides;
import dimblend.experience.compat.yat.WaterSourcePurityStore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@PrefixGameTestTemplate(false)
public final class WaterSourcePurityGameTests {
    private static final BlockPos CENTER = new BlockPos(2, 2, 2);

    private static void spring(ServerLevel level, BlockPos pos, int purity) {
        level.setBlock(pos, Blocks.WATER.defaultBlockState(), 2);
        WaterSourcePurityStore.set(level.getChunkAt(pos), pos, purity);
    }

    private static void check(GameTestHelper helper, BlockPos pos, int expected) {
        var level = helper.getLevel();
        helper.assertTrue(WaterPurity.getBlockPurity(level, pos) == expected, "block purity " + expected + " at " + pos);
        helper.assertTrue(WaterPurity.getDisplayPurity(level, pos) == expected, "display purity " + expected + " at " + pos);
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_experience", batch = "batch_1207")
    public static void onlyNewChunksGainSpringsOnPromotion(GameTestHelper helper) {
        var level = helper.getLevel();
        var chunkPos = level.getChunkAt(helper.absolutePos(CENTER)).getPos();
        var pos = chunkPos.getBlockAt(8, 120, 8);
        for (var status : new ChunkStatus[]{ChunkStatus.INITIALIZE_LIGHT, ChunkStatus.LIGHT}) {
            var proto = new ProtoChunk(chunkPos, UpgradeData.EMPTY, level,
                    level.registryAccess().registryOrThrow(Registries.BIOME), null);
            proto.setBlockState(pos, Blocks.WATER.defaultBlockState(), false);
            proto.setPersistedStatus(status);
            WaterSourceGeneration.classify(level,
                    StaticCache2D.create(chunkPos.x, chunkPos.z, 0, (x, z) -> null), proto);
            var promoted = new LevelChunk(level, proto, null);
            var data = promoted.getExistingDataOrNull(WaterSourceAttachments.SOURCES.get());
            if (status == ChunkStatus.LIGHT) {
                helper.assertTrue(data == null, "old chunk should not be reclassified");
            } else {
                helper.assertTrue(data != null && data.get(WaterSourceOverrides.key(8, 120, 8)) == 2,
                        "new isolated spring should survive promotion");
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_experience", batch = "batch_1207")
    public static void borderSpringRequiresStrictIsolationOnPromotion(GameTestHelper helper) {
        var level = helper.getLevel();
        var here = level.getChunkAt(helper.absolutePos(CENTER)).getPos();
        var east = new ChunkPos(here.x + 1, here.z);
        var inner = here.getBlockAt(14, 120, 8);
        var edge = here.getBlockAt(15, 120, 8);
        var neighbor = east.getBlockAt(0, 120, 8);
        var below = here.getBlockAt(6, 120, 6);
        var above = here.getBlockAt(6, 121, 6);
        var pool = new BlockPos[] {here.getBlockAt(3, 120, 3), here.getBlockAt(4, 120, 3),
                here.getBlockAt(5, 120, 3)};

        // 1) 过滤高度带内 1x1x1 孤立源（贴边但邻区块可读且无水）-> grade 2
        var single = proto(level, here, edge);
        classify(level, single, proto(level, east), true);
        var promoted = new LevelChunk(level, single, null);
        var read = promoted.getExistingDataOrNull(WaterSourceAttachments.SOURCES.get());
        helper.assertTrue(read != null
                        && read.get(WaterSourceOverrides.key(edge.getX(), edge.getY(), edge.getZ())) == 2,
                "an isolated 1x1x1 source must become a spring after promotion");

        // 2) 邻区块不可读 -> 贴边格东邻是未知边界 -1 -> 保持基准纯度，不算泉水
        var unknown = proto(level, here, edge);
        classify(level, unknown, proto(level, east), false);
        helper.assertTrue(unknown.getExistingDataOrNull(WaterSourceAttachments.SOURCES.get()) == null,
                "unknown neighbour must keep a lone border source at grade 1");

        // 3) 跨区块 2 格水平池（中心 (15) + 东邻 (0)）-> 都不算泉水
        var cross = proto(level, here, edge);
        classify(level, cross, proto(level, east, neighbor), true);
        helper.assertTrue(cross.getExistingDataOrNull(WaterSourceAttachments.SOURCES.get()) == null,
                "a two-cell pool across the chunk border must not become a spring");

        // 4) 区块内 2 格水平池 -> 不算泉水
        var horizontal = proto(level, here, inner, edge);
        classify(level, horizontal, proto(level, east), true);
        helper.assertTrue(horizontal.getExistingDataOrNull(WaterSourceAttachments.SOURCES.get()) == null,
                "a two-block horizontal pool must not become a spring");

        // 5) 2 格竖直池 -> 不算泉水
        var vertical = proto(level, here, below, above);
        classify(level, vertical, proto(level, east), true);
        helper.assertTrue(vertical.getExistingDataOrNull(WaterSourceAttachments.SOURCES.get()) == null,
                "a two-block vertical pool must not become a spring");

        // 6) 3 格池 -> 不算泉水
        var trio = proto(level, here, pool[0], pool[1], pool[2]);
        classify(level, trio, proto(level, east), true);
        helper.assertTrue(trio.getExistingDataOrNull(WaterSourceAttachments.SOURCES.get()) == null,
                "a three-block pool must not become a spring");
        helper.succeed();
    }

    private static ProtoChunk proto(ServerLevel level, ChunkPos pos, BlockPos... water) {
        var proto = new ProtoChunk(pos, UpgradeData.EMPTY, level,
                level.registryAccess().registryOrThrow(Registries.BIOME), null);
        for (var cell : water) proto.setBlockState(cell, Blocks.WATER.defaultBlockState(), false);
        proto.setPersistedStatus(ChunkStatus.INITIALIZE_LIGHT);
        return proto;
    }

    /** Supplies a completed chunk to the same cache lookup used by generation. */
    private static GenerationChunkHolder holder(ChunkAccess chunk) {
        return new GenerationChunkHolder(chunk.getPos()) {
            @Override
            public int getTicketLevel() {
                return 0;
            }

            @Override
            public int getQueueLevel() {
                return 0;
            }

            @Override
            public ChunkAccess getChunkIfPresentUnchecked(ChunkStatus status) {
                return chunk.getPersistedStatus().isOrAfter(status) ? chunk : null;
            }
        };
    }

    private static void classify(ServerLevel level, ProtoChunk center, ProtoChunk east, boolean readNeighbors) {
        StaticCache2D<GenerationChunkHolder> cache = StaticCache2D.create(center.getPos().x, center.getPos().z, 1, (x, z) ->
                x == center.getPos().x && z == center.getPos().z ? holder(center)
                        : x == east.getPos().x && z == east.getPos().z ? holder(east) : null);
        WaterSourceGeneration.classify(level, cache, center, readNeighbors);
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_experience", batch = "batch_1207")
    public static void springSnapshotFlowAndEviction(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(CENTER);
        spring(level, pos, 2);
        check(helper, pos, 2);
        var chunk = level.getChunkAt(pos);
        var tag = chunk.writeAttachmentsToNBT(level.registryAccess());
        helper.assertTrue(tag != null, "missing water attachment NBT");
        level.setBlock(pos, Blocks.BUBBLE_COLUMN.defaultBlockState(), 2);
        check(helper, pos, 2);
        level.setBlock(pos, Blocks.WATER.defaultBlockState(), 2);
        var stream = pos.east();
        level.setBlock(stream, Fluids.FLOWING_WATER.getFlowing(7, false).createLegacyBlock(), 2);
        check(helper, stream, 2);
        spring(level, stream.east(), 0);
        check(helper, stream, 0);
        level.setBlock(stream.east(), Blocks.AIR.defaultBlockState(), 2);
        check(helper, stream, 2);
        level.setBlock(pos, Blocks.STONE.defaultBlockState(), 2);
        level.setBlock(pos, Blocks.WATER.defaultBlockState(), 2);
        check(helper, pos, WaterSourcePurityStore.altitude(pos.getY()));

        var copy = new LevelChunk(level, chunk.getPos());
        copy.readAttachmentsFromNBT(level.registryAccess(), tag);
        var saved = copy.getExistingDataOrNull(WaterSourceAttachments.SOURCES.get());
        helper.assertTrue(saved != null && saved.get(WaterSourceOverrides.key(pos.getX(), pos.getY(), pos.getZ())) == 2,
                "real chunk snapshot must retain the original spring");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_experience", batch = "batch_1207")
    public static void onlyMatchingOrdinarySourcesConvert(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(CENTER);
        for (var side : new BlockPos[]{pos.below(), pos.north(), pos.south()}) {
            level.setBlock(side, Blocks.STONE.defaultBlockState(), 2);
        }
        for (int[] pair : new int[][]{{1, 1}, {0, 0}, {0, 1}, {2, 2}}) {
            spring(level, pos.west(), pair[0]);
            spring(level, pos.east(), pair[1]);
            level.setBlock(pos, Fluids.FLOWING_WATER.getFlowing(7, false).createLegacyBlock(), 2);
            var state = level.getFluidState(pos);
            state.tick(level, pos);
            boolean allow = pair[0] == pair[1] && pair[0] != 2;
            helper.assertTrue(level.getFluidState(pos).isSource() == allow,
                    "wrong conversion for " + pair[0] + "+" + pair[1]);
            if (allow) check(helper, pos, pair[0]);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_experience", batch = "batch_1207")
    public static void dispenserSamplesBeforePickup(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(CENTER);
        var state = Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.EAST);
        level.setBlock(pos, state, 2);
        var machine = (DispenserBlockEntity) level.getBlockEntity(pos);
        spring(level, pos.east(), 2);
        machine.setItem(0, new ItemStack(Items.BUCKET));
        state.tick(level, pos, level.random);
        assertBucket(helper, machine.getItem(0));
        helper.assertTrue(level.getFluidState(pos.east()).isEmpty(), "registered behavior did not pick up the source");
        machine.clearContent();

        // YAT replaces the registry entry. Also exercise vanilla's shared dispense/remainder methods.
        spring(level, pos.east(), 2);
        var source = new BlockSource(level, pos, state, machine);
        assertBucket(helper, new PickupBehavior().dispense(source, new ItemStack(Items.BUCKET)));
        helper.succeed();
    }

    private static void assertBucket(GameTestHelper helper, ItemStack stack) {
        helper.assertTrue(stack.is(Items.WATER_BUCKET) && WaterPurity.hasPurity(stack)
                && WaterPurity.getPurity(stack) == 2, "expected explicitly stamped sterilized water bucket");
    }

    /**
     * Live coverage of {@code YatBucketPickupMixin}: one jar variant intercepts
     * {@code PlayerInteractEvent.RightClickItem} and cancels it, the other only exposes
     * {@code BucketItem#use}. Both must end with an explicitly stamped sterilization bucket.
     */
    @GameTest(template = "empty", templateNamespace = "dimblend_experience", batch = "batch_1207")
    public static void playerBucketScoopsSterilizedSpring(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(CENTER);
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 2);
        for (Direction side : Direction.Plane.HORIZONTAL) {
            level.setBlock(pos.relative(side), Blocks.STONE.defaultBlockState(), 2);
        }
        level.setBlock(pos.above(), Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(pos.above(2), Blocks.AIR.defaultBlockState(), 2);
        spring(level, pos, 2);
        helper.assertTrue(WaterPurity.getBlockPurity(level, pos) == 2, "fixture must have a sterilized source");

        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        // Both bucket paths raycast straight down using the player's pitch and yaw.
        player.moveTo(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 0.0F, 90.0F);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BUCKET));

        var event = new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND);
        NeoForge.EVENT_BUS.post(event);
        if (!event.isCanceled()) {
            // BucketItem casts to ServerPlayer when it triggers the filled-bucket advancement.
            var serverPlayer = GameTestPlayers.create(helper, GameType.SURVIVAL, player.position());
            serverPlayer.setYRot(player.getYRot());
            serverPlayer.setXRot(player.getXRot());
            serverPlayer.setItemInHand(InteractionHand.MAIN_HAND, player.getItemInHand(InteractionHand.MAIN_HAND));
            serverPlayer.setItemInHand(InteractionHand.MAIN_HAND,
                    Items.BUCKET.use(level, serverPlayer, InteractionHand.MAIN_HAND).getObject());
            player = serverPlayer;
        }

        var held = player.getItemInHand(InteractionHand.MAIN_HAND);
        helper.assertTrue(held.is(Items.WATER_BUCKET), "bucket left unfilled: " + held);
        helper.assertTrue(WaterPurity.hasPurity(held), "filled bucket has no explicit Purity tag");
        helper.assertTrue(WaterPurity.getPurity(held) == 2,
                "filled bucket purity " + WaterPurity.getPurity(held) + " instead of 2");
        helper.assertTrue(level.getFluidState(pos).isEmpty(), "sterilized spring was not picked up");
        helper.succeed();
    }

    private static final class PickupBehavior extends DefaultDispenseItemBehavior {
        @Override
        protected ItemStack execute(BlockSource source, ItemStack item) {
            var target = source.pos().east();
            var state = source.level().getBlockState(target);
            var filled = ((BucketPickup) state.getBlock()).pickupBlock(null, source.level(), target, state);
            return consumeWithRemainder(source, item, new ItemStack(filled.getItem()));
        }
    }
}
