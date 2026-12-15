package dimblend.experience.gametest;

import java.util.UUID;

import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.fluids.drain.ItemDrainBlockEntity;

import dimblend.experience.Config;
import dimblend.experience.compat.create.ItemDrainGrowthBoost;
import dimblend.experience.compat.create.ItemDrainHud;
import dimblend.experience.compat.create.ItemDrainPipeRefill;
import dimblend.experience.exploration.VoidCropRegression;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.PitcherCropBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("dimblend_compat_batch")
@PrefixGameTestTemplate(false)
public final class GrapeAndVoidGrowthGameTests {

    private static final String NS = "dimblend_compat_batch";
    private static final String BATCH = "grape_and_void_growth";
    private static final ResourceKey<Level> VOID_LEVEL = ResourceKey.create(
            Registries.DIMENSION, ResourceLocation.parse("voidscape:void"));

    @GameTest(template = "empty", templateNamespace = NS, batch = BATCH)
    public static void voidStopsWheatAndPitcherRandomTicks(GameTestHelper helper) {
        if (!Boolean.getBoolean("dimblend.test.grapeVoid")) {
            helper.succeed();
            return;
        }
        ServerLevel overworld = helper.getLevel();
        ServerLevel voidLevel = voidLevel(helper);
        BlockPos wheat = openSkyPosition(helper);
        BlockPos pitcher = wheat.east(2);
        assertRandomTick(helper, overworld, wheat, Blocks.WHEAT, CropBlock.AGE, true);
        assertRandomTick(helper, overworld, pitcher, Blocks.PITCHER_CROP, PitcherCropBlock.AGE, true);
        assertRandomTick(helper, voidLevel, wheat, Blocks.WHEAT, CropBlock.AGE, false);
        assertRandomTick(helper, voidLevel, pitcher, Blocks.PITCHER_CROP, PitcherCropBlock.AGE, false);

        ServerPlayer player = new ServerPlayer(voidLevel.getServer(), voidLevel,
                new GameProfile(UUID.randomUUID(), "void_grow_test"), ClientInformation.createDefault());
        BlockPos fakePlayerCrop = wheat.south(2);
        placeCrop(voidLevel, fakePlayerCrop, Blocks.WHEAT);
        ItemStack fakePlayerMeal = new ItemStack(Items.BONE_MEAL);
        helper.assertTrue(BoneMealItem.applyBonemeal(fakePlayerMeal, voidLevel, fakePlayerCrop,
                        FakePlayerFactory.getMinecraft(voidLevel)) && fakePlayerMeal.isEmpty()
                        && voidLevel.getBlockState(fakePlayerCrop).getValue(CropBlock.AGE) > 0,
                "Fake player bone meal must grow and be consumed in the void");

        BlockPos dispenserCrop = wheat.south(4);
        placeCrop(voidLevel, dispenserCrop, Blocks.WHEAT);
        BlockPos dispenserPos = dispenserCrop.west();
        BlockState dispenser = Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.EAST);
        voidLevel.setBlockAndUpdate(dispenserPos, dispenser);
        var dispenserEntity = (DispenserBlockEntity) voidLevel.getBlockEntity(dispenserPos);
        dispenserEntity.setItem(0, new ItemStack(Items.BONE_MEAL));
        dispenser.tick(voidLevel, dispenserPos, voidLevel.random);
        helper.assertTrue(dispenserEntity.getItem(0).isEmpty()
                        && voidLevel.getBlockState(dispenserCrop).getValue(CropBlock.AGE) > 0,
                "Dispenser bone meal must grow and be consumed in the void");

        helper.assertTrue(BoneMealItem.applyBonemeal(new ItemStack(Items.BONE_MEAL), voidLevel, wheat, player)
                        && voidLevel.getBlockState(wheat).getValue(CropBlock.AGE) > 0,
                "Player bone meal did not grow wheat in the void");
        helper.assertTrue(BoneMealItem.applyBonemeal(new ItemStack(Items.BONE_MEAL), voidLevel, pitcher, player)
                        && voidLevel.getBlockState(pitcher).getValue(PitcherCropBlock.AGE) == 1,
                "Player bone meal did not grow the pitcher crop in the void");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, batch = BATCH)
    public static void voidRegressesMatureCropsWithoutBreakingOrDropping(GameTestHelper helper) {
        if (!Boolean.getBoolean("dimblend.test.grapeVoid")) {
            helper.succeed();
            return;
        }
        ServerLevel overworld = helper.getLevel();
        ServerLevel voidLevel = voidLevel(helper);
        BlockPos pos = openSkyPosition(helper);

        // 对照组：成熟小麦在主世界一次随机刻「不长也不退」（CropBlock 在 maxAge 时直接跳过）
        placeCrop(overworld, pos, Blocks.WHEAT);
        overworld.setBlockAndUpdate(pos, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7));
        overworld.getBlockState(pos).randomTick(overworld, pos, growthRoll());
        helper.assertTrue(overworld.getBlockState(pos).getValue(CropBlock.AGE) == 7,
                "Overworld mature wheat must stay at max age, got "
                        + overworld.getBlockState(pos).getValue(CropBlock.AGE));

        // 虚空：同一个成熟状态一次随机刻退一级（不是「不长」而是「倒着长」）
        placeCrop(voidLevel, pos, Blocks.WHEAT);
        voidLevel.setBlockAndUpdate(pos, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7));
        voidLevel.getBlockState(pos).randomTick(voidLevel, pos, growthRoll());
        helper.assertTrue(voidLevel.getBlockState(pos).getValue(CropBlock.AGE) == 6,
                "Void mature wheat must regress exactly one step, got "
                        + voidLevel.getBlockState(pos).getValue(CropBlock.AGE));

        // 连退到底：0% 就停，方块还在、周围不掉落
        for (int tick = 0; tick < 10; tick++) {
            voidLevel.getBlockState(pos).randomTick(voidLevel, pos, growthRoll());
        }
        BlockState settled = voidLevel.getBlockState(pos);
        helper.assertTrue(settled.is(Blocks.WHEAT), "Void regression must never break the crop, got " + settled);
        helper.assertTrue(settled.getValue(CropBlock.AGE) == 0,
                "Void wheat must stop at 0%, got " + settled.getValue(CropBlock.AGE));
        helper.assertTrue(voidLevel.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1.0D)).isEmpty(),
                "Void regression must not drop items");

        // 瓶子草仍在双格区间（age 4 → 3）：上下两格必须同步成 age 3，
        // 只动下半格会让上半格停在 age 4，看起来还是成熟的
        BlockPos pitcher = pos.east(2);
        placePitcher(voidLevel, pitcher, 4);
        voidLevel.getBlockState(pitcher).randomTick(voidLevel, pitcher, growthRoll());
        BlockState pitcherLower = voidLevel.getBlockState(pitcher);
        helper.assertTrue(pitcherLower.is(Blocks.PITCHER_CROP) && pitcherLower.getValue(PitcherCropBlock.AGE) == 3,
                "Pitcher lower half must regress to age 3, got " + pitcherLower);
        BlockState pitcherUpper = voidLevel.getBlockState(pitcher.above());
        helper.assertTrue(pitcherUpper.is(Blocks.PITCHER_CROP)
                        && pitcherUpper.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER
                        && pitcherUpper.getValue(PitcherCropBlock.AGE) == 3,
                "Pitcher upper half must follow the lower half to age 3, got " + pitcherUpper);

        // 再退一级跨过双格阈值（age 3 → 2）：上半格必须被摘掉，下半格不许被连带破坏
        voidLevel.getBlockState(pitcher).randomTick(voidLevel, pitcher, growthRoll());
        helper.assertTrue(voidLevel.getBlockState(pitcher).is(Blocks.PITCHER_CROP),
                "Pitcher lower half must survive the regression");
        helper.assertTrue(voidLevel.getBlockState(pitcher).getValue(PitcherCropBlock.AGE) == 2,
                "Pitcher must regress to age 2, got " + voidLevel.getBlockState(pitcher).getValue(PitcherCropBlock.AGE));
        helper.assertTrue(voidLevel.getBlockState(pitcher.above()).isAir(),
                "Pitcher upper half must be removed when dropping below the double-tall age");

        assertTickMatureCropsScansFullyMatureSection(helper, voidLevel);
        helper.succeed();
    }

    /**
     * 成熟作物补扫的 section 过滤：一整节 100% 成熟的作物让
     * {@code LevelChunkSection#isRandomlyTicking()} 为 false（没有任何随机刻方块），
     * 只有 {@code hasOnlyAir()} 口径才扫得到这一节。
     *
     * <p>确定性做法：把目标 16³ 节<b>整节填满</b>成熟小麦（age 7，直接用
     * {@code UPDATE_CLIENTS} 放，不铺耕地、也不跑 {@code canSurvive}），于是「这一拍有
     * 没有被抽到」不再是概率问题——抽到哪一格都是它；再只放 1 个样本
     * （{@code randomTickSpeed = 1}），结果就是恰好退一格。旧口径（按 section
     * {@code isRandomlyTicking()} 过滤）在这一节上一格都不会扫，断言必然为 0。</p>
     */
    private static void assertTickMatureCropsScansFullyMatureSection(GameTestHelper helper, ServerLevel level) {
        // 放到离本测试其它格子 4 个区块远的地方，避免和它们共用区块
        BlockPos anchor = openSkyPosition(helper).offset(64, 0, 64);
        int baseX = (anchor.getX() >> 4) << 4;
        int baseY = (anchor.getY() >> 4) << 4;
        int baseZ = (anchor.getZ() >> 4) << 4;
        BlockState matureWheat = Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7);
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                for (int dy = 0; dy < 16; dy++) {
                    // 客户端更新 + UPDATE_KNOWN_SHAPE：markAndNotifyBlock 见到 KNOWN_SHAPE 才跳过
                    // updateNeighbourShapes，省掉 updateShape -> canSurvive（石头位置上没有耕地，
                    // 走 canSurvive 会把这些小麦立刻弹成空气，整节 hasOnlyAir() 变 true）
                    level.setBlock(new BlockPos(baseX + dx, baseY + dy, baseZ + dz), matureWheat,
                            Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
            }
        }
        LevelChunk chunk = level.getChunkAt(new BlockPos(baseX, baseY, baseZ));
        LevelChunkSection section = chunk.getSections()[chunk.getSectionIndex(baseY)];
        helper.assertFalse(section.hasOnlyAir(), "Scan section must not be empty");
        helper.assertFalse(section.isRandomlyTicking(),
                "Scan section is expected to have zero randomly-ticking blocks (all crops are mature)");

        VoidCropRegression.tickMatureCrops(level, chunk, 1);

        int regressed = 0;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                for (int dy = 0; dy < 16; dy++) {
                    BlockState state = level.getBlockState(new BlockPos(baseX + dx, baseY + dy, baseZ + dz));
                    if (state.is(Blocks.WHEAT) && state.getValue(CropBlock.AGE) == 6) {
                        regressed++;
                    }
                }
            }
        }
        helper.assertTrue(regressed == 1, "tickMatureCrops must regress one mature crop in a section with no "
                + "randomly ticking blocks, got " + regressed);
    }

    @GameTest(template = "empty", templateNamespace = NS, batch = BATCH)
    public static void voidDrainClearsCountdownWithoutGrowingOrSpendingWater(GameTestHelper helper) {
        if (!Boolean.getBoolean("dimblend.test.grapeVoid")) {
            helper.succeed();
            return;
        }
        ServerLevel level = voidLevel(helper);
        BlockPos pos = openSkyPosition(helper);
        BlockPos crop = pos.east().above();
        placeCrop(level, crop, Blocks.WHEAT);
        ItemDrainBlockEntity drain = placeDrain(level, pos);
        ItemDrainGrowthBoost.State growth = growthState(drain);
        ItemDrainPipeRefill.openInsertion(drain);
        IFluidHandler tank = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, Direction.DOWN);
        helper.assertTrue(tank != null && tank.fill(new FluidStack(Fluids.WATER, 1000), FluidAction.EXECUTE) == 1000,
                "Drain needs water to exercise the boost path");

        boolean enabled = Config.ITEM_DRAIN_GROWTH.get();
        try {
            Config.ITEM_DRAIN_GROWTH.set(true);
            growth.countdown = 1;
            drain.tick();
            helper.assertTrue(growth.countdown == 0, "Void drain did not reset its armed countdown");
            CompoundTag synced = new CompoundTag();
            drain.write(synced, level.registryAccess(), true);
            helper.assertTrue(synced.getLong(ItemDrainHud.TAG_NEXT_BOOST_AT) == -1, "Drain still advertises a boost time");
            helper.assertTrue(tank.getFluidInTank(0).getAmount() == 1000, "Void drain spent water on growth");
            helper.assertTrue(level.getBlockState(crop).getValue(CropBlock.AGE) == 0, "Void drain grew its wheat");
        } finally {
            Config.ITEM_DRAIN_GROWTH.set(enabled);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, batch = BATCH)
    public static void iceGrapesInOverworldOnlyGrowWithManualBonemeal(GameTestHelper helper) {
        if (!ModList.get().isLoaded("kaleidoscope_tavern")) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos drainPos = openSkyPosition(helper);
        BlockPos cropPos = drainPos.east().above();
        BlockPos trellisPos = cropPos.above();
        BlockState trellis = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kaleidoscope_tavern:ice_grapevine_trellis"))
                .defaultBlockState();
        BlockState crop = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kaleidoscope_tavern:ice_grape_crop"))
                .defaultBlockState();
        var player = helper.makeMockPlayer(GameType.SURVIVAL);

        level.setBlockAndUpdate(trellisPos, trellis);
        trellis.randomTick(level, trellisPos, growthRoll());
        helper.assertTrue(level.getBlockState(trellisPos).getValue(BlockStateProperties.AGE_3) == 0,
                "Ice trellis grew naturally on the surface");
        helper.assertTrue(BoneMealItem.applyBonemeal(new ItemStack(Items.BONE_MEAL), level, trellisPos, player)
                        && level.getBlockState(trellisPos).getValue(BlockStateProperties.AGE_3) > 0,
                "Player bone meal did not grow the ice trellis on the surface");

        level.setBlockAndUpdate(trellisPos, trellis.setValue(BlockStateProperties.AGE_3, 3));
        level.setBlockAndUpdate(cropPos, crop);
        crop.randomTick(level, cropPos, growthRoll());
        helper.assertTrue(level.getBlockState(cropPos).getValue(BlockStateProperties.AGE_5) == 0,
                "Ice grapes grew naturally on the surface");
        helper.assertFalse(((BonemealableBlock) crop.getBlock()).isValidBonemealTarget(level, cropPos, crop),
                "Ice grapes outside their region must not be a valid bone meal target");
        ItemDrainBlockEntity drain = placeDrain(level, drainPos);
        ItemDrainGrowthBoost.State growth = growthState(drain);
        ItemDrainGrowthBoost.tick(level, drain, growth);
        helper.assertTrue(growth.countdown == 0, "Drain armed with ice grapes outside their region");
        growth.countdown = 1;
        ItemDrainGrowthBoost.tick(level, drain, growth);
        helper.assertTrue(growth.countdown == 0, "Armed drain targeted ice grapes outside their region");
        ItemStack blockedMeal = new ItemStack(Items.BONE_MEAL);
        helper.assertFalse(BoneMealItem.applyBonemeal(blockedMeal, level, cropPos, player),
                "Player bone meal must not grow ice grapes outside their region");
        helper.assertTrue(blockedMeal.getCount() == 1,
                "Blocked ice grape bone meal must not consume bone meal");
        helper.assertTrue(level.getBlockState(cropPos).getValue(BlockStateProperties.AGE_5) == 0,
                "Blocked ice grape bone meal must not advance age");
        ((BonemealableBlock) crop.getBlock()).performBonemeal(level, growthRoll(), cropPos,
                level.getBlockState(cropPos));
        helper.assertTrue(level.getBlockState(cropPos).getValue(BlockStateProperties.AGE_5) == 0,
                "Direct performBonemeal must not grow ice grapes outside their region");
        ItemDrainGrowthBoost.State stillDisarmed = growthState(drain);
        ItemDrainGrowthBoost.tick(level, drain, stillDisarmed);
        helper.assertTrue(stillDisarmed.countdown == 0,
                "Drain must stay disarmed with only unsuitable ice grapes nearby");

        // 正向对照：适宜区带（主世界普通葡萄）仍可被骨粉正常催熟
        BlockPos ordinaryCropPos = drainPos.west(3);
        BlockPos ordinaryTrellisPos = ordinaryCropPos.above();
        BlockState ordinaryTrellisBlock = BuiltInRegistries.BLOCK
                .get(ResourceLocation.parse("kaleidoscope_tavern:grapevine_trellis")).defaultBlockState();
        BlockState ordinaryCrop = BuiltInRegistries.BLOCK
                .get(ResourceLocation.parse("kaleidoscope_tavern:grape_crop")).defaultBlockState();
        level.setBlockAndUpdate(ordinaryTrellisPos, ordinaryTrellisBlock.setValue(BlockStateProperties.AGE_3, 3));
        level.setBlockAndUpdate(ordinaryCropPos, ordinaryCrop);
        helper.assertTrue(((BonemealableBlock) ordinaryCrop.getBlock())
                        .isValidBonemealTarget(level, ordinaryCropPos, ordinaryCrop),
                "Ordinary grape crops must remain a valid bone meal target on the surface");
        helper.assertTrue(BoneMealItem.applyBonemeal(new ItemStack(Items.BONE_MEAL), level, ordinaryCropPos, player)
                        && level.getBlockState(ordinaryCropPos).getValue(BlockStateProperties.AGE_5) > 0,
                "Player bone meal should still grow ordinary grapes on the surface");

        // 成熟棚架在区带不宜时不得用骨粉结穗（下方挂出作物）
        BlockPos sproutTrellisPos = drainPos.west(2).above(2);
        level.setBlockAndUpdate(sproutTrellisPos, trellis.setValue(BlockStateProperties.AGE_3, 3));
        helper.assertTrue(level.getBlockState(sproutTrellisPos.below()).isAir(),
                "Trellis sprout fixture needs air below the trellis");
        BlockState matureTrellis = level.getBlockState(sproutTrellisPos);
        helper.assertFalse(((BonemealableBlock) matureTrellis.getBlock())
                        .isValidBonemealTarget(level, sproutTrellisPos, matureTrellis),
                "Mature ice trellis outside its region must not be a valid bone meal target for sprouting");
        ItemStack sproutMeal = new ItemStack(Items.BONE_MEAL);
        helper.assertFalse(BoneMealItem.applyBonemeal(sproutMeal, level, sproutTrellisPos, player),
                "Player bone meal must not sprout ice grapes under a trellis on the surface");
        helper.assertTrue(sproutMeal.getCount() == 1,
                "Blocked trellis sprout must not consume bone meal");
        helper.assertTrue(level.getBlockState(sproutTrellisPos.below()).isAir(),
                "Blocked trellis sprout must not place a grape crop below the trellis");
        helper.succeed();
    }

    private static ServerLevel voidLevel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().getLevel(VOID_LEVEL);
        helper.assertTrue(level != null, "Batch compatibility preset must include voidscape:void");
        return level;
    }

    private static BlockPos openSkyPosition(GameTestHelper helper) {
        return helper.absolutePos(new BlockPos(1, 1, 1)).atY(80);
    }

    private static LegacyRandomSource growthRoll() {
        return new LegacyRandomSource(0L) {
            @Override
            public int nextInt(int bound) {
                return 0;
            }

            @Override
            public double nextDouble() {
                return 0.0D;
            }
        };
    }

    private static void placeCrop(ServerLevel level, BlockPos pos, Block block) {
        level.setBlockAndUpdate(pos.below(), Blocks.FARMLAND.defaultBlockState());
        level.setBlockAndUpdate(pos, block.defaultBlockState());
    }

    /** 放一整株两格高瓶子草（上下两格同一个 age）。 */
    private static void placePitcher(ServerLevel level, BlockPos lower, int age) {
        level.setBlockAndUpdate(lower.below(), Blocks.FARMLAND.defaultBlockState());
        // 两格都用 UPDATE_CLIENTS 放：走 updateShape 的话先放的那格会被判「缺另一半」而自己消失
        level.setBlock(lower, Blocks.PITCHER_CROP.defaultBlockState().setValue(PitcherCropBlock.AGE, age),
                Block.UPDATE_CLIENTS);
        level.setBlock(lower.above(), Blocks.PITCHER_CROP.defaultBlockState()
                        .setValue(PitcherCropBlock.AGE, age)
                        .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER),
                Block.UPDATE_CLIENTS);
    }

    private static void assertRandomTick(GameTestHelper helper, ServerLevel level, BlockPos pos, Block block,
            IntegerProperty age, boolean shouldGrow) {
        placeCrop(level, pos, block);
        helper.assertTrue(level.getRawBrightness(pos, 0) >= 9, "Crop test needs enough natural light at " + pos);
        level.getBlockState(pos).randomTick(level, pos, growthRoll());
        int expectedAge = shouldGrow ? 1 : 0;
        helper.assertTrue(level.getBlockState(pos).getValue(age) == expectedAge,
                block + " expected age " + expectedAge + " after a random tick in " + level.dimension().location());
    }

    private static ItemDrainBlockEntity placeDrain(ServerLevel level, BlockPos pos) {
        level.setBlockAndUpdate(pos, AllBlocks.ITEM_DRAIN.get().defaultBlockState());
        return (ItemDrainBlockEntity) level.getBlockEntity(pos);
    }

    private static ItemDrainGrowthBoost.State growthState(ItemDrainBlockEntity drain) {
        return ((ItemDrainGrowthBoost.HasState) drain).dimblend$growthState();
    }

    private GrapeAndVoidGrowthGameTests() {
    }
}
