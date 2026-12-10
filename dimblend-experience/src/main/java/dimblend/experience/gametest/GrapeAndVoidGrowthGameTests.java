package dimblend.experience.gametest;

import java.util.UUID;

import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.fluids.drain.ItemDrainBlockEntity;

import dimblend.experience.Config;
import dimblend.experience.compat.create.ItemDrainGrowthBoost;
import dimblend.experience.compat.create.ItemDrainHud;
import dimblend.experience.compat.create.ItemDrainPipeRefill;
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
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.material.Fluids;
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
        helper.assertTrue(((BonemealableBlock) crop.getBlock()).isValidBonemealTarget(level, cropPos, crop),
                "Ice grapes must be a valid bone meal target for the drain test");
        ItemDrainBlockEntity drain = placeDrain(level, drainPos);
        ItemDrainGrowthBoost.State growth = growthState(drain);
        ItemDrainGrowthBoost.tick(level, drain, growth);
        helper.assertTrue(growth.countdown == 0, "Drain armed with ice grapes outside their region");
        growth.countdown = 1;
        ItemDrainGrowthBoost.tick(level, drain, growth);
        helper.assertTrue(growth.countdown == 0, "Armed drain targeted ice grapes outside their region");
        helper.assertTrue(BoneMealItem.applyBonemeal(new ItemStack(Items.BONE_MEAL), level, cropPos, player)
                        && level.getBlockState(cropPos).getValue(BlockStateProperties.AGE_5) > 0,
                "Player bone meal did not grow ice grapes on the surface");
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
