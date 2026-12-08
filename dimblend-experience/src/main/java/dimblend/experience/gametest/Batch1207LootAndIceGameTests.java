package dimblend.experience.gametest;

import java.util.ArrayList;
import java.util.List;

import dimblend.experience.loot.FragileIceInsteadOfIceLootModifier;
import dimblend.experience.loot.FragileIceLootRules;
import dimblend.experience.loot.UnvisitedLootParticleRules;
import dimblend.experience.loot.UnvisitedLootParticles;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.AbstractMinecartContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * 批次 1207 条目 1/5/6/7c 的原版/通用 GameTest：未访问容器粒子、自然冰永不掉落且
 * 精准采集也放水、浮冰/蓝冰保持原版、脆冰战利品替换。Create 专属见
 * {@code Batch1207CreateIceGameTests}。
 */
@PrefixGameTestTemplate(false)
public final class Batch1207LootAndIceGameTests {

    private static final BlockPos ICE_REL = new BlockPos(2, 2, 2);

    @GameTest(template = "empty", templateNamespace = "dimblend_experience", timeoutTicks = 100,
            batch = "batch_1207")
    public static void naturalIceSilkTouchStillMeltsAndDropsNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = placeIce(helper, Blocks.ICE);
        ServerPlayer player = BedRestGameTests.player(helper);
        player.setPos(pos.getCenter().add(0.5, 0.5, 0.5));
        ItemStack tool = silkPickaxe(level);
        try {
            breakBlockAsPlayer(level, player, pos, tool);
            helper.assertTrue(level.getBlockState(pos).is(Blocks.WATER),
                    "silk-touch natural ice must still melt to water");
            helper.assertTrue(iceItemsAround(level, pos).isEmpty(),
                    "silk-touch natural ice must not drop ice");
            helper.succeed();
        } finally {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_experience", timeoutTicks = 100,
            batch = "batch_1207")
    public static void naturalIceEmptyHandMeltsAndDropsNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = placeIce(helper, Blocks.ICE);
        ServerPlayer player = BedRestGameTests.player(helper);
        player.setPos(pos.getCenter().add(0.5, 0.5, 0.5));
        try {
            breakBlockAsPlayer(level, player, pos, ItemStack.EMPTY);
            helper.assertTrue(level.getBlockState(pos).is(Blocks.WATER),
                    "hand-broken natural ice must melt to water");
            helper.assertTrue(iceItemsAround(level, pos).isEmpty(),
                    "hand-broken natural ice must not drop ice");
            helper.succeed();
        } finally {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_experience", timeoutTicks = 100,
            batch = "batch_1207")
    public static void packedAndBlueIceKeepVanillaDropsAndNeverPlaceWater(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos packedPos = placeIce(helper, Blocks.PACKED_ICE);
        ServerPlayer player = BedRestGameTests.player(helper);
        player.setPos(packedPos.getCenter().add(0.5, 0.5, 0.5));
        try {
            breakBlockAsPlayer(level, player, packedPos, silkPickaxe(level));
            helper.assertTrue(level.getBlockState(packedPos).isAir(),
                    "silk-touch packed ice must leave air, never water");
            helper.assertTrue(countItemsAround(level, packedPos, Items.PACKED_ICE) == 1,
                    "silk-touch packed ice must drop exactly one packed ice");

            BlockPos bluePos = placeIce(helper, Blocks.BLUE_ICE);
            player.setPos(bluePos.getCenter().add(0.5, 0.5, 0.5));
            breakBlockAsPlayer(level, player, bluePos, new ItemStack(Items.IRON_PICKAXE));
            helper.assertTrue(level.getBlockState(bluePos).isAir(),
                    "non-silk blue ice must leave air, never water");
            helper.assertTrue(countItemsAround(level, bluePos, Items.BLUE_ICE) == 0,
                    "non-silk blue ice must drop nothing");
            helper.succeed();
        } finally {
            level.setBlock(packedPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            level.getEntitiesOfClass(ItemEntity.class, new AABB(packedPos).inflate(3)).forEach(Entity::discard);
        }
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_experience", timeoutTicks = 100,
            batch = "batch_1207")
    public static void fragileIceLootModifierReplacesIceAndKeepsCount(GameTestHelper helper) {
        ResourceLocation fragileId = ResourceLocation.parse(FragileIceLootRules.FRAGILE_ICE_ID);
        helper.assertTrue(BuiltInRegistries.ITEM.containsKey(fragileId),
                "fixture requires dimblend_blocks:fragile_ice in the dev runtime");

        ObjectArrayList<ItemStack> loot = new ObjectArrayList<>();
        loot.add(new ItemStack(Items.ICE, 4));
        loot.add(new ItemStack(Items.PACKED_ICE, 2));
        FragileIceInsteadOfIceLootModifier modifier =
                new FragileIceInsteadOfIceLootModifier(new LootItemCondition[0]);
        ObjectArrayList<ItemStack> result = modifier.doApply(loot, null);

        helper.assertTrue(result.get(0).is(BuiltInRegistries.ITEM.get(fragileId)),
                "minecraft:ice must become dimblend_blocks:fragile_ice");
        helper.assertTrue(result.get(0).getCount() == 4, "replacement must keep the stack count");
        helper.assertTrue(result.get(1).is(Items.PACKED_ICE), "packed ice must not be replaced");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_experience", timeoutTicks = 100,
            batch = "batch_1207")
    public static void unvisitedChestSparklesButIsNotUnpacked(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos chestPos = helper.absolutePos(new BlockPos(1, 2, 1));
        level.setBlock(chestPos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(chestPos);
        helper.assertTrue(chest != null, "chest block entity must exist");
        chest.setLootTable(BuiltInLootTables.SIMPLE_DUNGEON, 1L);

        List<ClientboundLevelParticlesPacket> particles = new ArrayList<>();
        ServerPlayer player = BedRestGameTests.player(helper, packet -> {
            if (packet instanceof ClientboundLevelParticlesPacket p && p.getParticle().getType() == ParticleTypes.DUST) {
                particles.add(p);
            }
        });
        Vec3 chestCenter = chestPos.getCenter();
        player.setPos(chestCenter.add(1.0, 0.5, 0.5));
        level.players().add(player);
        try {
            long now = level.getGameTime();
            UnvisitedLootParticles.scanLevel(level, now);
            helper.assertTrue(particles.size() == 1,
                    "an unvisited chest must emit one dust packet, got " + particles.size());
            assertGaussianPulse(helper, particles.getFirst(), chestCenter);
            helper.assertTrue(chest.getLootTable() != null,
                    "scanning must never unpack the loot table (getLootTable must stay non-null)");

            UnvisitedLootParticles.scanLevel(level, now + UnvisitedLootParticleRules.CONTAINER_COOLDOWN_TICKS - 1);
            helper.assertTrue(particles.size() == 1, "per-container cooldown must suppress the next scan");
            UnvisitedLootParticles.scanLevel(level, now + UnvisitedLootParticleRules.CONTAINER_COOLDOWN_TICKS);
            helper.assertTrue(particles.size() == 2, "the container must sparkle again after its cooldown");
            assertGaussianPulse(helper, particles.getLast(), chestCenter);
            helper.succeed();
        } finally {
            level.players().remove(player);
            level.setBlock(chestPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            level.getEntitiesOfClass(ItemEntity.class, new AABB(chestPos).inflate(2)).forEach(Entity::discard);
        }
    }

    @GameTest(template = "empty", templateNamespace = "dimblend_experience", timeoutTicks = 100,
            batch = "batch_1207")
    public static void unvisitedChestMinecartSparklesWithoutUnpacking(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        AbstractMinecartContainer minecart =
                (AbstractMinecartContainer) EntityType.CHEST_MINECART.create(level);
        helper.assertTrue(minecart != null, "chest minecart fixture must exist");
        BlockPos anchor = helper.absolutePos(new BlockPos(2, 2, 2));
        minecart.setPos(anchor.getCenter());
        minecart.setLootTable(BuiltInLootTables.SIMPLE_DUNGEON, 2L);
        level.addFreshEntity(minecart);

        List<ClientboundLevelParticlesPacket> particles = new ArrayList<>();
        ServerPlayer player = BedRestGameTests.player(helper, packet -> {
            if (packet instanceof ClientboundLevelParticlesPacket p && p.getParticle().getType() == ParticleTypes.DUST) {
                particles.add(p);
            }
        });
        player.setPos(anchor.getCenter().add(1.0, 0.5, 0.5));
        level.players().add(player);
        try {
            UnvisitedLootParticles.scanLevel(level, level.getGameTime());
            helper.assertTrue(particles.size() == 1,
                    "an unvisited chest minecart must emit one dust packet, got " + particles.size());
            assertGaussianPulse(helper, particles.getFirst(), minecart.getBoundingBox().getCenter());
            helper.assertTrue(minecart.getLootTable() != null,
                    "scanning a chest minecart must not unpack it");
            helper.succeed();
        } finally {
            level.players().remove(player);
            minecart.discard();
        }
    }

    private static void assertGaussianPulse(GameTestHelper helper, ClientboundLevelParticlesPacket packet, Vec3 center) {
        helper.assertTrue(packet.getCount() == 10, "one packet must spawn ten particles");
        helper.assertTrue(packet.getX() == center.x && packet.getY() == center.y && packet.getZ() == center.z,
                "packet position must be the container center");
        float spread = (float) UnvisitedLootParticleRules.GAUSSIAN_SPREAD;
        helper.assertTrue(packet.getXDist() == spread && packet.getYDist() == spread && packet.getZDist() == spread,
                "the Gaussian spread must match on all axes");
        helper.assertTrue(packet.getMaxSpeed() == 0.0F, "the pulse must have no velocity jitter");
    }

    private static BlockPos placeIce(GameTestHelper helper, Block block) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(ICE_REL);
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_ALL);
        return pos;
    }

    /**
     * 模拟 {@code ServerPlayerGameMode#destroyBlock} 的服务端核心顺序：先移除方块，
     * 再以玩家身份执行 {@code Block#playerDestroy}。绕开 GameTest 世界的建造权限/
     * 出生点保护，只验证方块逻辑本身；实际玩家路径此前已在生存 GameTest 覆盖。
     */
    private static void breakBlockAsPlayer(ServerLevel level, ServerPlayer player, BlockPos pos, ItemStack tool) {
        BlockState state = level.getBlockState(pos);
        level.removeBlock(pos, false);
        state.getBlock().playerDestroy(level, player, pos, state, null, tool);
    }

    private static ItemStack silkPickaxe(ServerLevel level) {
        ItemStack stack = new ItemStack(Items.DIAMOND_PICKAXE);
        stack.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.SILK_TOUCH), 1);
        return stack;
    }

    private static List<ItemEntity> iceItemsAround(ServerLevel level, BlockPos pos) {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3)).stream()
                .filter(entity -> entity.getItem().is(Items.ICE))
                .toList();
    }

    private static int countItemsAround(ServerLevel level, BlockPos pos, net.minecraft.world.item.Item item) {
        return (int) level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3)).stream()
                .filter(entity -> entity.getItem().is(item))
                .count();
    }

    private Batch1207LootAndIceGameTests() {
    }
}
