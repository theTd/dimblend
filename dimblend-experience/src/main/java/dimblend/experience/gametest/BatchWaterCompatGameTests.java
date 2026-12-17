package dimblend.experience.gametest;

import java.lang.reflect.Method;
import com.simibubi.create.infrastructure.config.AllConfigs;
import com.simibubi.create.content.processing.recipe.HeatCondition;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlockEntity;
import com.simibubi.create.content.kinetics.mixer.MechanicalMixerBlockEntity;
import com.simibubi.create.content.fluids.potion.PotionMixingRecipes;
import com.mikoalopex.createfirefightingadd.content.fluids.nozzle.BucketControllerBlockEntity;
import com.mikoalopex.createfirefightingadd.content.fluids.water_intake.WaterIntakeBlockEntity;
import dev.minhnh.yetanotherthirst.core.block.AbstractFilterFrameBlock;
import dev.minhnh.yetanotherthirst.core.block.FilterCoreType;
import dev.minhnh.yetanotherthirst.core.block.FilterFrameBlockEntity;
import dev.minhnh.yetanotherthirst.core.item.FilterCoreItem;
import dimblend.carwash.server.ChassisWashing;
import dimblend.experience.compat.dirtywater.DirtyWaterFeedback;
import dimblend.experience.compat.water.WaterFluids;
import dimblend.experience.compat.water.WaterInteractionEvents;
import dimblend.experience.compat.water.WaterRules;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import com.mojang.authlib.GameProfile;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.MinecartHopper;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock;
import com.adonis.fluid.block.CopperSink.CopperSinkBlockEntity;
import com.adonis.fluid.block.CopperTap.CopperTapBlock;
import com.adonis.fluid.block.CopperTap.CopperTapBlockEntity;
import com.jesz.createdieselgenerators.CDGConfig;
import com.jesz.createdieselgenerators.CDGBlocks;
import com.jesz.createdieselgenerators.content.diesel_engine.IEngine;
import com.hlysine.create_connected.content.kineticbattery.KineticBatteryBlockEntity;
import com.simibubi.create.AllItems;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllFluids;
import com.simibubi.create.content.fluids.spout.FillingBySpout;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import com.simibubi.create.content.kinetics.mixer.MixingRecipe;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.content.logistics.box.PackageItem;
import com.simibubi.create.content.logistics.depot.DepotBehaviour;
import com.simibubi.create.content.logistics.depot.EjectorBlockEntity;
import com.simibubi.create.content.logistics.packager.PackagerBlock;
import com.simibubi.create.content.logistics.packager.PackagerBlockEntity;
import com.simibubi.create.content.processing.basin.BasinBlockEntity;
import com.simibubi.create.content.processing.basin.BasinRecipe;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HeatLevel;
import com.jesz.createdieselgenerators.content.diesel_engine.normal.DieselEngineBlockEntity;
import com.jesz.createdieselgenerators.content.diesel_engine.modular.ModularDieselEngineBlockEntity;
import com.jesz.createdieselgenerators.content.diesel_engine.huge.HugeDieselEngineBlockEntity;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.minhnh.yetanotherthirst.compat.FluidPurityHelper;
import dev.minhnh.yetanotherthirst.core.purity.WaterPurity;
import dimblend.experience.Config;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Focused runtime tests. Explicitly registered only with CDG, Fluid and YAT present. */
@PrefixGameTestTemplate(false)
public final class BatchWaterCompatGameTests {
    private static final String NS = "dimblend_compat_batch";
    private static final BlockPos MID = new BlockPos(1, 1, 1);

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void dieselRedstoneAndFuelChecks(GameTestHelper helper) {
        boolean behavior = Config.DIESEL_ENGINE_BEHAVIOR.get();
        boolean analog = CDGConfig.ANALOG_SPEED_CONTROL.get();
        boolean redstone = CDGConfig.ENGINES_DISABLED_WITH_REDSTONE.get();
        try {
            Config.DIESEL_ENGINE_BEHAVIOR.set(true);
            CDGConfig.ANALOG_SPEED_CONTROL.set(false);
            CDGConfig.ENGINES_DISABLED_WITH_REDSTONE.set(true);
            for (var block : java.util.List.of(CDGBlocks.DIESEL_ENGINE.get(), CDGBlocks.MODULAR_DIESEL_ENGINE.get(),
                    CDGBlocks.HUGE_DIESEL_ENGINE.get())) {
                String id = BuiltInRegistries.BLOCK.getKey(block).toString();
                helper.setBlock(MID, block.defaultBlockState().setValue(BlockStateProperties.POWERED, true));
                IEngine engine = (IEngine) helper.getBlockEntity(MID);
                helper.assertTrue(!engine.enabled(), id + ": empty fuel must still stop");
                engine.getTank().fill(new FluidStack(BuiltInRegistries.FLUID.get(
                        ResourceLocation.parse("createdieselgenerators:diesel")), 100), FluidAction.EXECUTE);
                helper.assertTrue(engine.validFS(), id + ": test diesel must be valid fuel");
                helper.assertTrue(engine.enabled(), id + ": redstone must not stop a fueled engine");
                if (engine instanceof DieselEngineBlockEntity normal) normal.setAnalogSignal(15);
                if (engine instanceof ModularDieselEngineBlockEntity modular) modular.setAnalogSignal(15);
                if (engine instanceof HugeDieselEngineBlockEntity huge) huge.setAnalogSignal(15);
                CDGConfig.ANALOG_SPEED_CONTROL.set(true);
                helper.assertTrue(engine.getThrottle() == 1.0F, id + ": throttle must stay full");
                Config.DIESEL_ENGINE_BEHAVIOR.set(false);
                helper.assertTrue(engine.getThrottle() == 0.0F, id + ": disabling must restore analog signal 15 to zero throttle");
                CDGConfig.ANALOG_SPEED_CONTROL.set(false);
                helper.assertTrue(!engine.enabled(), id + ": disabling the feature must restore native redstone stop");
                Config.DIESEL_ENGINE_BEHAVIOR.set(true);
            }
        } finally {
            Config.DIESEL_ENGINE_BEHAVIOR.set(behavior);
            CDGConfig.ANALOG_SPEED_CONTROL.set(analog);
            CDGConfig.ENGINES_DISABLED_WITH_REDSTONE.set(redstone);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void finiteSinkKeepsAmountAndPurityAcrossToggle(GameTestHelper helper) {
        boolean previous = Config.COPPER_SINK_INFINITE.get();
        try {
            Config.COPPER_SINK_INFINITE.set(false);
            helper.setBlock(MID, block("fluid:copper_sink").defaultBlockState());
            var sink = (CopperSinkBlockEntity) helper.getBlockEntity(MID);
            var tank = sink.getTank();
            helper.assertTrue(tank.getFluidAmount() == 0, "a new finite sink must be empty");
            tank.fill(water(3, 1500), FluidAction.EXECUTE);
            var drained = tank.drain(500, FluidAction.EXECUTE);
            helper.assertTrue(drained.getAmount() == 500 && FluidPurityHelper.getPurity(drained) == 3,
                    "finite sink must preserve extracted purity");
            helper.assertTrue(tank.getFluidAmount() == 1000, "finite extraction must consume water");
            Config.COPPER_SINK_INFINITE.set(true);
            helper.assertTrue(tank.drain(5000, FluidAction.SIMULATE).getAmount() == 5000, "infinity toggle must apply to drain");
            Config.COPPER_SINK_INFINITE.set(false);
            helper.assertTrue(tank.getFluidAmount() == 1000 && FluidPurityHelper.getPurity(tank.getFluid()) == 3,
                    "switching off infinity must retain the underlying stored water");
            tank.fill(water(0, 500), FluidAction.EXECUTE);
            helper.assertTrue(tank.getFluidAmount() == 1500 && FluidPurityHelper.getPurity(tank.getFluid()) == 0,
                    "mixed purity must follow YAT's lower-purity rule");
            helper.assertTrue(sink.getFillState() == 0.75F, "finite display must use the actual fill ratio");
        } finally {
            Config.COPPER_SINK_INFINITE.set(previous);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void tapLeaksOnlyAfterGraceAndResetsWhenClosed(GameTestHelper helper) {
        boolean previous = Config.COPPER_SINK_INFINITE.get();
        try {
            Config.COPPER_SINK_INFINITE.set(false);
            helper.setBlock(MID, block("fluid:copper_sink").defaultBlockState());
            var source = ((CopperSinkBlockEntity) helper.getBlockEntity(MID)).getTank();
            source.fill(water(1, 1000), FluidAction.EXECUTE);
            BlockPos tapPos = MID.south();
            helper.setBlock(tapPos, block("fluid:copper_tap").defaultBlockState()
                    .setValue(CopperTapBlock.FACING, Direction.SOUTH).setValue(BlockStateProperties.OPEN, true));
            var tap = (CopperTapBlockEntity) helper.getBlockEntity(tapPos);
            for (int i = 0; i < 299; i++) tap.tick();
            helper.assertTrue(source.getFluidAmount() == 1000, "no water may leak before 15 seconds");
            tap.tick();
            helper.assertTrue(source.getFluidAmount() == 999, "first 1mB leak must occur at 15 seconds");
            for (int i = 0; i < 20; i++) tap.tick();
            helper.assertTrue(source.getFluidAmount() == 998, "subsequent leakage must be exactly 1mB per second");
            helper.setBlock(tapPos, tap.getBlockState().setValue(BlockStateProperties.OPEN, false));
            tap.tick();
            helper.setBlock(tapPos, tap.getBlockState().setValue(BlockStateProperties.OPEN, true));
            for (int i = 0; i < 299; i++) tap.tick();
            helper.assertTrue(source.getFluidAmount() == 998, "closing must reset the grace period");
            source.setFluid(water(0, 1000));
            for (int i = 0; i < 320; i++) tap.tick();
            helper.assertTrue(source.getFluidAmount() == 1000, "an idle copper tap must never leak dirty stored water");
        } finally {
            Config.COPPER_SINK_INFINITE.set(previous);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void waterRecipesUseExactPurityAndProduceFullBucket(GameTestHelper helper) {
        var manager = helper.getLevel().getRecipeManager();
        helper.assertTrue(manager.byKey(ResourceLocation.parse("yet_another_thirst:clean_fabric_filter")).isEmpty(),
                "clogged fabric cleaning recipe must be removed");
        helper.assertTrue(manager.byKey(ResourceLocation.parse("yet_another_thirst:water_bottle_from_smelting_acceptable_purity_0")).isEmpty(),
                "old purification shortcut must be removed");
        helper.assertTrue(manager.byKey(ResourceLocation.parse("dimblend_craft:acceptable_water_from_mixing")).isEmpty(),
                "old acceptable_water_from_mixing recipe must stay removed");
        // 烟熏档"脏水瓶 → 可饮水瓶"的洗水捷径已在 2026-11-25 批次删除（决议 9/14），
        // 这里断言它不在配方表里（原来是对它 orElseThrow()，一旦删除整条 GameTest 直接崩）。
        helper.assertTrue(manager.byKey(ResourceLocation.parse("dimblend_craft:dirty_water_bottle_from_smoking")).isEmpty(),
                "dirty water bottle smoking shortcut must stay removed");

        var rawHeated = (MixingRecipe) manager.byKey(ResourceLocation.parse("dimblend_craft:purified_water_from_raw_heated_mixing"))
                .orElseThrow().value();
        var springHeated = (MixingRecipe) manager.byKey(ResourceLocation.parse("dimblend_craft:purified_water_from_heated_mixing"))
                .orElseThrow().value();

        var rawInput = rawHeated.getFluidIngredients().getFirst();
        helper.assertTrue(rawInput.amount() == 1000 && rawInput.ingredient().test(water(1, 1000))
                        && !rawInput.ingredient().test(water(0, 1000)) && !rawInput.ingredient().test(water(2, 1000)),
                "raw heated mixing purity predicate: " + rawInput.ingredient().getClass().getSimpleName()
                        + ", amount=" + rawInput.amount());
        helper.assertTrue(rawHeated.getRequiredHeat() == HeatCondition.HEATED
                        && rawHeated.getIngredients().isEmpty()
                        && rawHeated.getRollableResults().isEmpty()
                        && rawHeated.getFluidResults().getFirst().getAmount() == 1000
                        && FluidPurityHelper.getPurity(rawHeated.getFluidResults().getFirst()) == 3,
                "raw heated mixing must produce 1000mB purified water (Purity=3) with HEATED and no item catalyst");

        var springInput = springHeated.getFluidIngredients().getFirst();
        helper.assertTrue(springInput.amount() == 1000 && springInput.ingredient().test(water(2, 1000))
                        && !springInput.ingredient().test(water(0, 1000)) && !springInput.ingredient().test(water(1, 1000)),
                "spring heated mixing purity predicate: " + springInput.ingredient().getClass().getSimpleName()
                        + ", amount=" + springInput.amount());
        helper.assertTrue(springHeated.getRequiredHeat() == HeatCondition.HEATED
                        && springHeated.getIngredients().isEmpty()
                        && springHeated.getRollableResults().isEmpty()
                        && springHeated.getFluidResults().getFirst().getAmount() == 1000
                        && FluidPurityHelper.getPurity(springHeated.getFluidResults().getFirst()) == 3,
                "spring heated mixing must produce 1000mB purified water (Purity=3) with HEATED and no item catalyst");

        placeHotBurner(helper, HeatLevel.KINDLED);
        helper.setBlock(MID, AllBlocks.BASIN.getDefaultState());
        helper.runAfterDelay(2, () -> {
            var basin = (BasinBlockEntity) helper.getBlockEntity(MID);
            clearBasin(basin);
            helper.assertTrue(basin.inputTank.getCapability().fill(water(1, 1000), FluidAction.EXECUTE) == 1000,
                    "basin must accept 1000mB raw water (Purity=1)");
            helper.assertTrue(BasinRecipe.match(basin, rawHeated), "raw heated recipe must match heated basin");
            helper.assertTrue(basin.inputTank.getPrimaryHandler().getFluidAmount() == 1000,
                    "matching must not consume water");
            helper.assertTrue(BasinRecipe.apply(basin, rawHeated), "basin must execute raw water heated purification");
            var rawOut = basin.getTanks().getSecond().getPrimaryHandler().getFluid();
            helper.assertTrue(basin.inputTank.isEmpty() && rawOut.getAmount() == 1000
                            && FluidPurityHelper.hasPurity(rawOut) && FluidPurityHelper.getPurity(rawOut) == 3,
                    "raw heated output must be 1000mB purified water: " + rawOut);
            var extractedRaw = basin.getTanks().getSecond().getCapability().drain(1000, FluidAction.EXECUTE);
            helper.assertTrue(extractedRaw.getAmount() == 1000 && FluidPurityHelper.getPurity(extractedRaw) == 3
                            && basin.getTanks().getSecond().isEmpty(),
                    "fluid extraction must retain Purity=3 and consume the stored output");

            helper.assertTrue(basin.inputTank.getCapability().fill(water(2, 1000), FluidAction.EXECUTE) == 1000,
                    "basin must accept 1000mB spring water (Purity=2)");
            helper.assertTrue(BasinRecipe.match(basin, springHeated), "spring heated recipe must match heated basin");
            helper.assertTrue(BasinRecipe.apply(basin, springHeated), "basin must execute spring water heated purification");
            var springOut = basin.getTanks().getSecond().getPrimaryHandler().getFluid();
            helper.assertTrue(basin.inputTank.isEmpty() && springOut.getAmount() == 1000
                            && FluidPurityHelper.hasPurity(springOut) && FluidPurityHelper.getPurity(springOut) == 3,
                    "spring heated output must be 1000mB purified water: " + springOut);
            var extractedSpring = basin.getTanks().getSecond().getCapability().drain(1000, FluidAction.EXECUTE);
            helper.assertTrue(extractedSpring.getAmount() == 1000 && FluidPurityHelper.getPurity(extractedSpring) == 3
                            && basin.getTanks().getSecond().isEmpty(),
                    "spring extraction must retain Purity=3 and consume the stored output");
            helper.succeed();
        });
    }

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void sinkPreservesCleanPuritiesAndSealsLegacyRawWater(GameTestHelper helper) {
        boolean previous = Config.COPPER_SINK_INFINITE.get();
        try {
            Config.COPPER_SINK_INFINITE.set(false);
            helper.setBlock(MID, block("fluid:copper_sink").defaultBlockState());
            var sink = (CopperSinkBlockEntity) helper.getBlockEntity(MID);
            var player = helper.makeMockPlayer(GameType.SURVIVAL);
            var absolute = helper.absolutePos(MID);
            var hit = new BlockHitResult(Vec3.atCenterOf(absolute), Direction.UP, absolute, false);
            for (int purity = 1; purity <= 3; purity++) {
                player.setItemInHand(InteractionHand.MAIN_HAND, WaterPurity.addPurity(WaterPurity.waterPotion(), purity));
                sink.getBlockState().useItemOn(player.getMainHandItem(), helper.getLevel(), player, InteractionHand.MAIN_HAND, hit);
                helper.assertTrue(sink.getTank().getFluidAmount() == 250
                                && FluidPurityHelper.getPurity(sink.getTank().getFluid()) == purity,
                        "right-click pour must preserve purity " + purity);
                helper.assertTrue(player.getMainHandItem().is(Items.GLASS_BOTTLE), "pour must return the empty bottle");
                sink.getBlockState().useItemOn(player.getMainHandItem(), helper.getLevel(), player, InteractionHand.MAIN_HAND, hit);
                helper.assertTrue(sink.getTank().isEmpty() && WaterPurity.getPurity(player.getMainHandItem()) == purity,
                        "right-click extraction must preserve purity " + purity);
            }
            sink.getTank().fill(new FluidStack(Fluids.WATER, 250), FluidAction.EXECUTE);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GLASS_BOTTLE));
            sink.getBlockState().useItemOn(player.getMainHandItem(), helper.getLevel(), player, InteractionHand.MAIN_HAND, hit);
            helper.assertTrue(player.getMainHandItem().is(Items.GLASS_BOTTLE) && sink.getTank().getFluidAmount() == 250,
                    "bottling must leave legacy raw water in the sink");
        } finally {
            Config.COPPER_SINK_INFINITE.set(previous);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void sinkTeaExtractionKeepsTheNativePath(GameTestHelper helper) {
        boolean previous = Config.COPPER_SINK_INFINITE.get();
        try {
            Config.COPPER_SINK_INFINITE.set(false);
            helper.setBlock(MID, block("fluid:copper_sink").defaultBlockState());
            var sink = (CopperSinkBlockEntity) helper.getBlockEntity(MID);
            sink.getTank().fill(new FluidStack(AllFluids.TEA.get(), 250), FluidAction.EXECUTE);
            var request = new FluidStack(AllFluids.TEA.get(), 100);
            helper.assertTrue(sink.getTank().drain(request, FluidAction.SIMULATE).getAmount() == 100
                            && sink.getTank().getFluidAmount() == 250,
                    "resource drain simulation must preserve the stored amount");
            helper.assertTrue(sink.getTank().drain(new FluidStack(Fluids.WATER, 100), FluidAction.EXECUTE).isEmpty(),
                    "resource drain must reject a different fluid");
            var differentComponents = request.copy();
            differentComponents.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                    net.minecraft.network.chat.Component.literal("different components"));
            helper.assertTrue(sink.getTank().drain(differentComponents, FluidAction.EXECUTE).isEmpty()
                            && sink.getTank().getFluidAmount() == 250,
                    "resource drain must reject mismatched components without consuming fluid");
            helper.assertTrue(sink.getTank().drain(request, FluidAction.EXECUTE).getAmount() == 100
                            && sink.getTank().getFluidAmount() == 150,
                    "resource drain execution must consume exactly the requested amount");
            sink.getTank().fill(new FluidStack(AllFluids.TEA.get(), 100), FluidAction.EXECUTE);
            var player = helper.makeMockPlayer(GameType.SURVIVAL);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GLASS_BOTTLE));
            var absolute = helper.absolutePos(MID);
            sink.getBlockState().useItemOn(player.getMainHandItem(), helper.getLevel(), player, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(absolute), Direction.UP, absolute, false));
            helper.assertTrue(player.getInventory().countItem(AllItems.BUILDERS_TEA.get()) == 1,
                    "non-water extraction must still use Create's native tea bottling");
            helper.assertTrue(sink.getTank().isEmpty(), "bottling tea must consume the stored 250mB");
            player.getInventory().selected = 1;
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GLASS_BOTTLE));
            sink.getBlockState().useItemOn(player.getMainHandItem(), helper.getLevel(), player, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(absolute), Direction.UP, absolute, false));
            helper.assertTrue(player.getInventory().countItem(AllItems.BUILDERS_TEA.get()) == 1
                            && player.getMainHandItem().is(Items.GLASS_BOTTLE),
                    "an empty sink must not produce another tea bottle");
        } finally {
            Config.COPPER_SINK_INFINITE.set(previous);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 60)
    public static void kineticBatteryConflictDoesNotRestoreDestroyedBlock(GameTestHelper helper) {
        var batteryBlock = block("create_connected:kinetic_battery");
        helper.setBlock(MID, batteryBlock.defaultBlockState());
        var battery = (KineticBatteryBlockEntity) helper.getBlockEntity(MID);
        battery.setBatteryLevel(KineticBatteryBlockEntity.getMaxBatteryLevel());
        helper.setBlock(MID.north(), com.simibubi.create.AllBlocks.CREATIVE_MOTOR.getDefaultState()
                .setValue(BlockStateProperties.FACING, Direction.SOUTH));
        var motor = (com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity) helper.getBlockEntity(MID.north());
        motor.generatedSpeed.setValue(-32);
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(battery.getSpeed() < 0 && battery.hasSource(), "precondition: battery must follow the negative external network");
            helper.setBlock(MID.east(), net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK);
            helper.runAfterDelay(3, () -> {
                helper.assertTrue(helper.getBlockState(MID).isAir(),
                        "opposite-direction discharge must destroy the battery permanently, got " + helper.getBlockState(MID)
                                + ", oldBE removed=" + battery.isRemoved() + ", speed=" + battery.getSpeed()
                                + ", hasNetwork=" + battery.hasNetwork() + ", charge=" + battery.getBatteryLevel());
                var drops = helper.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                        new net.minecraft.world.phys.AABB(helper.absolutePos(MID)).inflate(2));
                long count = drops.stream().map(net.minecraft.world.entity.item.ItemEntity::getItem)
                        .filter(stack -> stack.is(batteryBlock.asItem()) || BuiltInRegistries.ITEM.getKey(stack.getItem())
                                .toString().equals("create_connected:charged_kinetic_battery"))
                        .mapToLong(ItemStack::getCount).sum();
                helper.assertTrue(count == 1, "conflict must drop exactly one battery, got " + count);
                helper.succeed();
            });
        });
    }

    private static FluidStack water(int purity, int amount) {
        return FluidPurityHelper.addPurity(new FluidStack(Fluids.WATER, amount), purity);
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 100)
    public static void kineticBatteryConflictOnSableDoesNotRestoreDestroyedBlock(GameTestHelper helper) {
        var level = helper.getLevel();
        var batteryBlock = block("create_connected:kinetic_battery");
        helper.setBlock(MID, batteryBlock.defaultBlockState());
        ((KineticBatteryBlockEntity) helper.getBlockEntity(MID)).setBatteryLevel(KineticBatteryBlockEntity.getMaxBatteryLevel());
        helper.setBlock(MID.north(), com.simibubi.create.AllBlocks.CREATIVE_MOTOR.getDefaultState()
                .setValue(BlockStateProperties.FACING, Direction.SOUTH));
        ((com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity) helper.getBlockEntity(MID.north()))
                .generatedSpeed.setValue(-32);
        helper.setBlock(MID.east(), net.minecraft.world.level.block.Blocks.STONE);
        var world = helper.absolutePos(MID);
        var subLevel = SubLevelAssemblyHelper.assembleBlocks(level, world,
                java.util.List.of(world, world.north(), world.east()), new BoundingBox3i(world.north(), world.east()));
        helper.assertTrue(subLevel != null, "battery fixture must assemble into Sable");
        var plot = BlockPos.containing(subLevel.logicalPose().transformPositionInverse(Vec3.atCenterOf(world)));
        helper.runAfterDelay(25, () -> {
            helper.assertTrue(level.getBlockEntity(plot) instanceof KineticBatteryBlockEntity,
                    "battery must be loaded in its Sable plot");
            var battery = (KineticBatteryBlockEntity) level.getBlockEntity(plot);
            helper.assertTrue(battery.getSpeed() < 0 && battery.hasSource(), "Sable battery must follow the negative external network");
            level.setBlockAndUpdate(plot.east(), net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK.defaultBlockState());
            helper.runAfterDelay(3, () -> {
                helper.assertTrue(level.getBlockState(plot).isAir(), "Sable conflict must not restore the destroyed battery");
                var center = subLevel.logicalPose().transformPosition(Vec3.atCenterOf(plot));
                var drops = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                        new net.minecraft.world.phys.AABB(center, center).inflate(3));
                drops.addAll(level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                        new net.minecraft.world.phys.AABB(plot).inflate(2)));
                // Sable may project a plot query onto the same world entities; count each entity once.
                long count = drops.stream().distinct().map(net.minecraft.world.entity.item.ItemEntity::getItem)
                        .filter(stack -> stack.is(batteryBlock.asItem()) || BuiltInRegistries.ITEM.getKey(stack.getItem())
                                .toString().equals("create_connected:charged_kinetic_battery"))
                        .mapToLong(ItemStack::getCount).sum();
                helper.assertTrue(count == 1, "Sable conflict must drop exactly one battery, got " + count
                        + ", entities=" + drops.stream().map(entity -> entity.getUUID() + ":" + entity.position() + ":" + entity.getItem()).toList());
                helper.succeed();
            });
        });
    }

    // ------------------------------------------------- I·22 药水/灌瓶水质窗口（真实布局）

    // ------------------------------------------------- I·22 药水/灌瓶水质窗口（真实布局）

    private static final BlockPos BURNER = MID.below();
    private static final BlockPos MIXER = MID.above(2);
    private static final BlockPos MIXER_COG = MID.above(2).east();
    private static final BlockPos MIXER_MOTOR = MID.above(3).east();

    /**
     * 真实盆+机械搅拌器+正下方加热的烈焰人燃烧室：搅拌器在盆上方两格（Create 自己的
     * {@code getBasin() = below(2)}），通过旁边的小齿轮 + 顶部创造马达驱动到 64 RPM
     * （大于 mixer 的 MEDIUM 最低转速）。
     */
    /**
     * 真实的烈焰人燃烧室在无燃料时下一 tick 就会把 {@code HEAT_LEVEL} 退回 {@code SMOULDERING}：
     * Create 6.0.10 的 {@code BlazeBurnerBlockEntity#tick} 末尾无条件调 {@code updateBlockState()}，
     * 而 {@code getHeatLevel()} 在 {@code activeFuel == NONE} 时恒返回 SMOULDERING（字节码 0..79）。
     * 所以只写 blockstate 的夹具在 +5 tick 必然读到冷盆。这里改用创造模式燃烧室
     * （{@code isCreative = true}，tick 在 server 分支早退），设定的档位就不再被覆写。
     */
    private static void placeHotBurner(GameTestHelper helper, HeatLevel heat) {
        helper.setBlock(BURNER, AllBlocks.BLAZE_BURNER.getDefaultState()
                .setValue(BlazeBurnerBlock.HEAT_LEVEL, heat));
        BlazeBurnerBlockEntity burner = helper.getBlockEntity(BURNER);
        burner.isCreative = true;
    }

    private static BasinBlockEntity buildMixingRig(GameTestHelper helper, HeatLevel heat) {
        // 夹具护栏（两轮实测踩到）：模板 empty 只有 1x1，rig 摆在模板格子之外，
        // 同一格被前后批次复用时 setBlock 放"和原来同状态"的方块不会重建 BlockEntity，
        // 上一批的输入/输出（例如 output tank 里 1000mB Purity:3 的水）会原样留下，
        // applyBasinRecipe 就会卡在"水已抽干、药材还没消耗"的中间态。先抹成空气强制换新 BE。
        for (BlockPos pos : new BlockPos[] { BURNER, MID, MIXER, MIXER_COG, MIXER_MOTOR }) {
            helper.setBlock(pos, Blocks.AIR.defaultBlockState());
        }
        if (heat != null) {
            placeHotBurner(helper, heat);
        }
        helper.setBlock(MID, AllBlocks.BASIN.getDefaultState());
        helper.setBlock(MIXER, AllBlocks.MECHANICAL_MIXER.getDefaultState());
        helper.setBlock(MIXER_COG, AllBlocks.COGWHEEL.getDefaultState());
        helper.setBlock(MIXER_MOTOR, AllBlocks.CREATIVE_MOTOR.getDefaultState()
                .setValue(BlockStateProperties.FACING, Direction.DOWN));
        CreativeMotorBlockEntity motor = helper.getBlockEntity(MIXER_MOTOR);
        motor.generatedSpeed.setValue(64);
        BasinBlockEntity basin = helper.getBlockEntity(MID);
        // 夹具护栏：同一批并行测试的格子间距只有 structure size + 5，桶里/输出槽里可能带着
        // 上一批或邻格留下的状态。输出槽一旦非空，Create 的 applyBasinRecipe 会在「水已抽干」
        // 之后卡住、不消耗药材。这里把盆彻底清空，保证每个用例从零状态起跑。
        clearBasin(basin);
        return basin;
    }

    /** 把盆里的输入/输出流体与输入格全部清空，保证每个用例从零状态起跑。 */
    private static void clearBasin(BasinBlockEntity basin) {
        basin.inputTank.getPrimaryHandler().drain(Integer.MAX_VALUE, FluidAction.EXECUTE);
        basin.getTanks().getSecond().getPrimaryHandler().drain(Integer.MAX_VALUE, FluidAction.EXECUTE);
        for (int slot = 0; slot < basin.getInputInventory().getSlots(); slot++) {
            basin.getInputInventory().setStackInSlot(slot, ItemStack.EMPTY);
        }
    }

    /** Create 的 {@code BasinBlockEntity#getHeatLevel()} 是包私有，只能反射读；它读的是盆下方方块的状态。 */
    private static HeatLevel basinHeat(BasinBlockEntity basin) {
        try {
            Method method = BasinBlockEntity.class.getDeclaredMethod("getHeatLevel");
            method.setAccessible(true);
            return (HeatLevel) method.invoke(basin);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Create's BasinBlockEntity#getHeatLevel is no longer callable", failure);
        }
    }

    /**
     * 运行时生成的水→粗制药水配方（{@code create:potion_mixing_vanilla_*}）。它们不在
     * {@code RecipeManager} 里，由 {@code PotionMixingRecipes} 按原版 brewing 表动态构建；
     * 找不到就明确报错，不能把"配方不存在"当成通过。
     */
    private static MixingRecipe waterToAwkwardRecipe(GameTestHelper helper) {
        if (!AllConfigs.server().recipes.allowBrewingInMixer.get()) {
            throw new IllegalStateException("Create's allowBrewingInMixer is disabled; the potion mixing fixture cannot run");
        }
        FluidStack waterProbe = water(2, 1000);
        ItemStack wart = new ItemStack(Items.NETHER_WART);
        for (var holder : PotionMixingRecipes.createRecipes(helper.getLevel())) {
            MixingRecipe recipe = holder.value();
            if (recipe.getRequiredHeat() != HeatCondition.HEATED) {
                continue;
            }
            if (recipe.getFluidIngredients().stream().noneMatch(f -> f.ingredient().test(waterProbe))) {
                continue;
            }
            if (recipe.getIngredients().stream().noneMatch(i -> i.test(wart))) {
                continue;
            }
            boolean awkward = recipe.getFluidResults().stream().anyMatch(result -> {
                PotionContents contents = result.get(DataComponents.POTION_CONTENTS);
                return contents != null && contents.is(Potions.AWKWARD);
            });
            if (awkward) {
                return recipe;
            }
        }
        throw new IllegalStateException("Create generated no water + nether wart -> awkward potion mixing recipe");
    }

    private static CompoundTag mixerTag(GameTestHelper helper) {
        return helper.getBlockEntity(MIXER).saveWithoutMetadata(helper.getLevel().registryAccess());
    }

    private static void assertBasinInputUntouched(GameTestHelper helper, BasinBlockEntity basin, FluidStack expected,
            String label) {
        FluidStack stored = basin.inputTank.getPrimaryHandler().getFluid();
        helper.assertTrue(FluidStack.isSameFluidSameComponents(stored, expected) && stored.getAmount() == expected.getAmount(),
                label + ": basin input must stay " + expected + ", got " + stored);
    }

    private static void assertNoAwkwardPotion(GameTestHelper helper, BasinBlockEntity basin, String label) {
        helper.assertTrue(basin.getTanks().getSecond().isEmpty(),
                label + ": no potion fluid may be produced, got " + basin.getTanks().getSecond().getPrimaryHandler().getFluid());
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 200)
    public static void recipeAllowsLegacyRawWaterAlreadyInBasin(GameTestHelper helper) {
        runPotionMixingAcceptFixture(helper, water(0, 1000));
    }

    private static void awaitPotionMixFinished(GameTestHelper helper, BasinBlockEntity basin, int remaining) {
        boolean inputsConsumed = basin.inputTank.isEmpty() && basin.getInputInventory().isEmpty();
        boolean outputReady = basin.getTanks().getSecond().getPrimaryHandler().getFluidAmount() == 1000;
        if (inputsConsumed && outputReady) {
            assertPotionMixFinished(helper, basin);
            return;
        }
        if (remaining > 0) {
            helper.runAfterDelay(1, () -> awaitPotionMixFinished(helper, basin, remaining - 1));
            return;
        }
        // 超时：仍按原来的四条断言报错，保留具体症状。
        assertPotionMixFinished(helper, basin);
    }

    private static void assertPotionMixFinished(GameTestHelper helper, BasinBlockEntity basin) {
        helper.assertTrue(basin.inputTank.isEmpty(), "input water must be consumed, got "
                + basin.inputTank.getPrimaryHandler().getFluid());
        helper.assertTrue(basin.getInputInventory().isEmpty(), "the nether wart must be consumed once, got "
                + basin.getInputInventory().getStackInSlot(0));
        FluidStack output = basin.getTanks().getSecond().getPrimaryHandler().getFluid();
        PotionContents contents = output.get(DataComponents.POTION_CONTENTS);
        helper.assertTrue(output.getAmount() == 1000 && contents != null && contents.is(Potions.AWKWARD),
                "the basin must produce 1000mB awkward potion fluid, got " + output);
        helper.assertTrue(!mixerTag(helper).getBoolean("Running"),
                "the mixer must finish the potion cycle: " + mixerTag(helper));
        helper.succeed();
    }

    private static void runPotionMixingAcceptFixture(GameTestHelper helper, FluidStack sourceWater) {
        BasinBlockEntity basin = buildMixingRig(helper, HeatLevel.KINDLED);
        helper.runAfterDelay(5, () -> {
            MechanicalMixerBlockEntity mixer = helper.getBlockEntity(MIXER);
            helper.assertTrue(basinHeat(basin) == HeatLevel.KINDLED, "fixture: the burner must heat the basin");
            helper.assertTrue(mixer.isSpeedRequirementFulfilled(), "fixture: the mixer must reach Create's minimum speed");
            MixingRecipe awkward = waterToAwkwardRecipe(helper);
            // Create tries static recipes before brewing, including Craft's heated purity-2 water recipe.
            helper.assertTrue(basin.getFilter().setFilter(PotionContents.createItemStack(Items.POTION, Potions.AWKWARD)),
                    "fixture: the basin must select potion output");
            helper.assertTrue(basin.inputTank.getCapability().fill(sourceWater.copy(), FluidAction.EXECUTE) == 1000,
                    "fixture: preload " + sourceWater + " through the internal tank");
            helper.assertTrue(basin.getInputInventory().insertItem(0, new ItemStack(Items.NETHER_WART), false).isEmpty(),
                    "fixture: the basin must accept the nether wart");
            helper.assertTrue(BasinRecipe.match(basin, awkward),
                    "water " + sourceWater + " must match Create's potion mixing recipe");
            // 64 RPM 下搅拌周期 ≈ 20 tick 起转 + 46 tick 加工；120 tick 后轮询等待
            // "水抽干 + 药材消耗 + 输出就位"三件事同时成立，最多再等 40 tick。
            helper.runAfterDelay(120, () -> awaitPotionMixFinished(helper, basin, 40));
        });
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 200)
    public static void basinPotionMixingAcceptsPurityOne(GameTestHelper helper) {
        runPotionMixingAcceptFixture(helper, water(1, 1000));
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 200)
    public static void basinPotionMixingAcceptsPurityTwo(GameTestHelper helper) {
        runPotionMixingAcceptFixture(helper, water(2, 1000));
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 200)
    public static void basinPotionMixingAcceptsPurityThree(GameTestHelper helper) {
        runPotionMixingAcceptFixture(helper, water(3, 1000));
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 200)
    public static void basinPotionMixingAcceptsUntaggedWater(GameTestHelper helper) {
        runPotionMixingAcceptFixture(helper, new FluidStack(Fluids.WATER, 1000));
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 200)
    public static void basinPotionMixingAcceptsExtraCustomDataKeys(GameTestHelper helper) {
        runPotionMixingAcceptFixture(helper, waterWithExtraKey(2, 1000));
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 160)
    public static void basinPotionMixingStaysColdWithoutHeat(GameTestHelper helper) {
        BasinBlockEntity basin = buildMixingRig(helper, null);
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(basinHeat(basin) == HeatLevel.NONE, "fixture: no burner under the basin");
            MixingRecipe awkward = waterToAwkwardRecipe(helper);
            helper.assertTrue(basin.inputTank.getCapability().fill(water(2, 1000), FluidAction.EXECUTE) == 1000,
                    "fixture: preload acceptable water");
            helper.assertTrue(basin.getInputInventory().insertItem(0, new ItemStack(Items.NETHER_WART), false).isEmpty(),
                    "fixture: the basin must accept the nether wart");
            helper.assertTrue(!BasinRecipe.match(basin, awkward),
                    "a cold basin must not match a HEATED mixing recipe");
            helper.runAfterDelay(40, () -> {
                helper.assertTrue(!mixerTag(helper).getBoolean("Running"), "the unheated mixer must not run");
                assertBasinInputUntouched(helper, basin, water(2, 1000), "cold control");
                assertNoAwkwardPotion(helper, basin, "cold control");
                helper.succeed();
            });
        });
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void playerCanStoreDirtyWaterButAutomationCannotMoveIt(GameTestHelper helper) {
        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        helper.setBlock(MID, Blocks.HOPPER);
        helper.setBlock(MID.above(), Blocks.CHEST);
        var level = helper.getLevel();
        var chestPos = helper.absolutePos(MID.above());
        var chest = (ChestBlockEntity) level.getBlockEntity(chestPos);
        var hopper = (HopperBlockEntity) helper.getBlockEntity(MID);
        var menu = ChestMenu.threeRows(0, player.getInventory(), chest);
        ItemStack dirtyBottle = purityWaterBottle(0);

        menu.setCarried(dirtyBottle.copy());
        menu.clicked(0, 0, ClickType.PICKUP, player);
        helper.assertTrue(ItemStack.matches(chest.getItem(0), dirtyBottle) && menu.getCarried().isEmpty(),
                "a player can put a dirty bottle into a chest");
        player.getInventory().setItem(0, dirtyWaterBucket());
        menu.clicked(1, 0, ClickType.SWAP, player);
        assertItemPurity(helper, chest.getItem(1), 0, "dirty bucket swapped into a chest");

        var automation = level.getCapability(Capabilities.ItemHandler.BLOCK, chestPos, Direction.DOWN);
        helper.assertTrue(automation != null, "chest must expose the automated item capability");
        for (boolean simulate : new boolean[]{true, false}) {
            helper.assertTrue(automation.extractItem(0, 1, simulate).isEmpty(), "automated extraction must fail");
            helper.assertTrue(automation.extractItem(1, 1, simulate).isEmpty(), "automated bucket extraction must fail");
            helper.assertTrue(ItemStack.matches(automation.insertItem(2, dirtyBottle, simulate), dirtyBottle),
                    "automated insertion must return the entire bottle");
        }
        helper.assertTrue(!automation.isItemValid(2, dirtyBottle), "automation must reject dirty water in its validity probe");
        helper.assertTrue(!HopperBlockEntity.suckInItems(level, hopper) && hopper.isEmpty(),
                "the hopper must not move either dirty stack out of the chest");
        chest.setItem(2, new ItemStack(Items.STICK));
        helper.assertTrue(HopperBlockEntity.suckInItems(level, hopper) && hopper.getItem(0).is(Items.STICK),
                "a clean stack can still be extracted past the dirty stacks");

        menu.clicked(0, 0, ClickType.QUICK_MOVE, player);
        helper.assertTrue(chest.getItem(0).isEmpty() && player.getInventory().contains(dirtyBottle),
                "the player can shift-click the dirty bottle back out");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void dirtyItemsStayInDispenserAndDropper(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(MID);
        for (Block block : new Block[]{Blocks.DISPENSER, Blocks.DROPPER}) {
            var state = block.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP);
            helper.setBlock(MID, state);
            var machine = (DispenserBlockEntity) level.getBlockEntity(pos);
            machine.setItem(0, dirtyWaterBucket());
            machine.setItem(1, purityWaterBottle(0));
            helper.assertTrue(machine.getRandomSlot(level.random) == -1, "dirty stacks must never be selected");
            state.tick(level, pos, level.random);
            helper.assertTrue(machine.getItem(0).is(Items.WATER_BUCKET) && machine.getItem(1).is(Items.POTION),
                    "both dirty stacks must stay in the machine after firing");
            helper.assertTrue(level.getFluidState(pos.above()).isEmpty(), "a dirty bucket must not be dispensed");
            var output = new AABB(pos).inflate(1);
            helper.assertTrue(level.getEntitiesOfClass(ItemEntity.class, output).isEmpty(),
                    "a dirty stack must not be ejected");

            machine.setItem(2, new ItemStack(Items.STICK));
            state.tick(level, pos, level.random);
            var ejected = level.getEntitiesOfClass(ItemEntity.class, output);
            helper.assertTrue(machine.getItem(2).isEmpty() && ejected.size() == 1 && ejected.getFirst().getItem().is(Items.STICK),
                    "a clean stack must still be ejected");
            ejected.getFirst().discard();
            // Replacing the machine drops its inventory and would contaminate the next output check.
            machine.clearContent();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void droppedDirtyWaterStaysAvailableToThePlayer(GameTestHelper helper) {
        helper.setBlock(MID, Blocks.HOPPER);
        var level = helper.getLevel();
        var hopper = (HopperBlockEntity) helper.getBlockEntity(MID);
        var pos = helper.absolutePos(MID);
        var drop = new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 1.05, pos.getZ() + 0.5, dirtyWaterBucket());
        drop.setNoPickUpDelay();
        level.addFreshEntity(drop);
        helper.assertTrue(!HopperBlockEntity.suckInItems(level, hopper) && hopper.isEmpty() && drop.isAlive(),
                "the hopper must leave a dropped dirty bucket on the ground");

        var cart = new MinecartHopper(level, drop.getX(), drop.getY(), drop.getZ());
        helper.assertTrue(!cart.suckInItems() && cart.isEmpty() && drop.isAlive(),
                "the hopper minecart must leave the same dirty bucket on the ground");
        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        drop.playerTouch(player);
        helper.assertTrue(!drop.isAlive() && player.getInventory().contains(dirtyWaterBucket()),
                "the player can pick up the bucket directly");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void weightedEjectorLeavesDirtyWaterOnItsDepot(GameTestHelper helper)
            throws ReflectiveOperationException {
        helper.setBlock(MID, AllBlocks.WEIGHTED_EJECTOR.get());
        var ejector = (EjectorBlockEntity) helper.getBlockEntity(MID);
        var depot = ejector.getBehaviour(DepotBehaviour.TYPE);
        Method launch = EjectorBlockEntity.class.getDeclaredMethod("launchItems");
        launch.setAccessible(true);

        ItemStack dirty = dirtyWaterBucket();
        depot.setCenteredHeldItem(new TransportedItemStack(dirty.copy()));
        launch.invoke(ejector);
        helper.assertTrue(ItemStack.matches(depot.getHeldItemStack(), dirty),
                "a dirty bucket placed directly on the depot must survive an activation");

        depot.setCenteredHeldItem(new TransportedItemStack(new ItemStack(Items.STICK)));
        launch.invoke(ejector);
        helper.assertTrue(depot.getHeldItemStack().isEmpty(), "the same setup must launch a clean item");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void packagerRefusesToUnpackDirtyWater(GameTestHelper helper) {
        var behind = MID.relative(Direction.EAST);
        helper.setBlock(behind, Blocks.CHEST);
        helper.setBlock(MID, AllBlocks.PACKAGER.getDefaultState()
                .setValue(PackagerBlock.FACING, Direction.WEST));
        var packager = (PackagerBlockEntity) helper.getBlockEntity(MID);
        var dirty = PackageItem.containing(List.of(new ItemStack(Items.STICK), dirtyWaterBucket()));
        helper.assertTrue(!packager.unwrapBox(dirty, true), "the package must fail its simulated unpack");
        helper.assertTrue(!packager.unwrapBox(dirty, false), "the dirty package must remain intact");
        var chest = (ChestBlockEntity) helper.getBlockEntity(behind);
        helper.assertTrue(chest.isEmpty(), "reject the entire package before transferring any of its contents");
        var clean = PackageItem.containing(List.of(new ItemStack(Items.STICK)));
        helper.assertTrue(packager.unwrapBox(clean, false) && chest.getItem(0).is(Items.STICK),
                "the same setup must still unpack a clean package");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void dirtyRightClicksOnlyBlockFluidTargetsInSurvival(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(MID);
        List<String> prompts = new ArrayList<>();
        var player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "water-test"),
                ClientInformation.createDefault()) {
            @Override
            public void displayClientMessage(Component message, boolean overlay) {
                if (overlay && message.getContents() instanceof TranslatableContents text) {
                    prompts.add(text.getKey());
                }
            }
        };
        player.setItemInHand(InteractionHand.MAIN_HAND, dirtyWaterBucket());
        for (Block target : new Block[]{Blocks.DIRT, Blocks.STONE, Blocks.CHEST, Blocks.CRAFTING_TABLE, Blocks.AIR,
                AllBlocks.ITEM_DRAIN.get(), block("yet_another_thirst:filter_frame")}) {
            helper.setBlock(MID, target);
            var event = waterClick(player, pos);
            WaterInteractionEvents.useBlock(event);
            helper.assertTrue(!event.isCanceled() && prompts.isEmpty(), "click must pass on " + target);
        }
        for (Block target : new Block[]{Blocks.CAULDRON, AllBlocks.BASIN.get(), AllBlocks.FLUID_TANK.get(),
                AllBlocks.CREATIVE_FLUID_TANK.get(), AllBlocks.SPOUT.get(), block("fluid:copper_sink")}) {
            helper.setBlock(MID, target);
            var event = waterClick(player, pos);
            WaterInteractionEvents.useBlock(event);
            helper.assertTrue(event.isCanceled() && event.getCancellationResult() == InteractionResult.SUCCESS
                    && prompts.equals(List.of(DirtyWaterFeedback.MESSAGE_KEY)), "click must be consumed with one prompt on " + target);
            prompts.clear();
        }

        var creative = helper.makeMockPlayer(GameType.CREATIVE);
        GameType.CREATIVE.updatePlayerAbilities(creative.getAbilities());
        creative.setItemInHand(InteractionHand.MAIN_HAND, dirtyWaterBucket());
        helper.setBlock(MID, Blocks.CAULDRON);
        var creativeClick = waterClick(creative, pos);
        WaterInteractionEvents.useBlock(creativeClick);
        helper.assertTrue(!creativeClick.isCanceled(), "creative mode bypasses the water-specific restriction");
        helper.useBlock(MID, creative, creativeClick.getHitVec());
        helper.assertTrue(level.getBlockState(pos).is(Blocks.WATER_CAULDRON),
                "creative pouring must also reach the cauldron handler");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void itemDrainRejectsDirtyPipeWaterButStillAcceptsDirtyBucket(GameTestHelper helper) {
        helper.assertTrue(!WaterRules.acceptsDirtyPipeWater(WaterRules.ITEM_DRAIN),
                "dirty water must not be delivered to the item drain through pipes");
        var level = helper.getLevel();
        var pos = helper.absolutePos(MID);
        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        helper.setBlock(MID, AllBlocks.ITEM_DRAIN.get());
        player.setItemInHand(InteractionHand.MAIN_HAND, dirtyWaterBucket());
        var event = waterClick(player, pos);
        WaterInteractionEvents.useBlock(event);
        helper.assertTrue(!event.isCanceled(),
                "a dirty bucket must still reach the item drain for manual emptying");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void dirtyBucketCanPlaceWaterOnStone(GameTestHelper helper) {
        helper.setBlock(MID, Blocks.STONE);
        var level = helper.getLevel();
        var pos = helper.absolutePos(MID);
        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        // Start the ray below the GameTest structure's barrier ceiling.
        player.setPos(pos.getX() + 0.5, pos.getY() + 1.75 - player.getEyeHeight(), pos.getZ() + 0.5);
        player.setXRot(90);
        player.setItemInHand(InteractionHand.MAIN_HAND, dirtyWaterBucket());
        var event = waterClick(player, pos);
        WaterInteractionEvents.useBlock(event);
        helper.assertTrue(!event.isCanceled(), "stone must let dirty water reach BucketItem.use");
        var placed = Items.WATER_BUCKET.use(level, player, InteractionHand.MAIN_HAND);
        helper.assertTrue(placed.getObject().is(Items.BUCKET) && level.getFluidState(pos.above()).isSource(),
                "the dirty bucket must place a water source and return an empty bucket");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void dirtyBucketWashesChassisWhenCarwashIsLoaded(GameTestHelper helper) {
        if (!ModList.get().isLoaded("dimblend_carwash")) {
            helper.succeed();
            return;
        }
        var level = helper.getLevel();
        var pos = helper.absolutePos(MID);
        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        helper.setBlock(MID, block("dimblend_blocks:creative_copycat_panel").defaultBlockState()
                .setValue(BlockStateProperties.FACING, Direction.DOWN));
        ChassisWashing.soil(level, pos);
        helper.assertTrue(ChassisWashing.canWashArea5x5x5(level, pos), "the fixture must have a dirty chassis");
        player.setItemInHand(InteractionHand.MAIN_HAND, dirtyWaterBucket());
        var event = NeoForge.EVENT_BUS.post(waterClick(player, pos));
        helper.assertTrue(event.isCanceled() && player.getMainHandItem().is(Items.BUCKET),
                "the carwash listener must receive the click and exchange the dirty bucket");
        helper.assertTrue(!ChassisWashing.canWashArea5x5x5(level, pos), "washing must clear the single soil increment");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void creativeTankSetsAndClearsFromBuckets(GameTestHelper helper) {
        helper.setBlock(MID, AllBlocks.CREATIVE_FLUID_TANK.get());
        var level = helper.getLevel();
        var pos = helper.absolutePos(MID);
        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        var tank = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, null);
        helper.assertTrue(tank != null && tank.getFluidInTank(0).isEmpty(), "the creative tank must start empty");
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LAVA_BUCKET));
        helper.useBlock(MID, player);
        helper.assertTrue(tank.getFluidInTank(0).is(Fluids.LAVA), "a full bucket must configure the creative tank");
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BUCKET));
        helper.useBlock(MID, player);
        helper.assertTrue(tank.getFluidInTank(0).isEmpty(), "an empty bucket must clear the creative tank");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void hatchUsesHorizontalFacingAndPreservesTankPurity(GameTestHelper helper) {
        if (!ModList.get().isLoaded("create_dragons_plus")) {
            helper.succeed();
            return;
        }
        var level = helper.getLevel();
        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        var pos = helper.absolutePos(MID);
        var target = MID.relative(Direction.EAST);
        var tankPos = helper.absolutePos(target);
        var hatch = block(WaterRules.FLUID_HATCH.toString()).defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        helper.assertTrue(!hatch.hasProperty(BlockStateProperties.FACING), "the hatch has a four-way facing property");
        helper.setBlock(target, AllBlocks.FLUID_TANK.get());
        helper.setBlock(MID, hatch);
        player.setItemInHand(InteractionHand.MAIN_HAND, dirtyWaterBucket());
        var event = waterClick(player, pos);
        WaterInteractionEvents.useBlock(event);
        helper.assertTrue(!event.isCanceled(), "dirty water is allowed through a hatch attached to a copper tank");
        helper.useBlock(MID, player, event.getHitVec());
        var copperTank = level.getCapability(Capabilities.FluidHandler.BLOCK, tankPos, Direction.WEST);
        helper.assertTrue(copperTank != null && copperTank.getFluidInTank(0).getAmount() == 1000
                && WaterFluids.dirty(copperTank.getFluidInTank(0)) && player.getMainHandItem().is(Items.BUCKET),
                "the hatch must deposit the dirty water with its purity intact");

        helper.setBlock(target, Blocks.AIR);
        helper.setBlock(target, AllBlocks.FLUID_TANK.get());
        helper.setBlock(MID, hatch);
        copperTank = level.getCapability(Capabilities.FluidHandler.BLOCK, tankPos, Direction.WEST);
        helper.assertTrue(copperTank != null && copperTank.fill(water(2, 1000), FluidAction.EXECUTE) == 1000,
                "the fixture must put clean water in the copper tank");
        helper.assertTrue(WaterFluids.purity(copperTank.getFluidInTank(0)) == 2,
                "the fixture's clean water must have purity 2 before opening the hatch");
        player.setItemInHand(InteractionHand.MAIN_HAND, dirtyWaterBucket());
        helper.useBlock(MID, player, event.getHitVec());
        helper.assertTrue(player.getMainHandItem().is(Items.WATER_BUCKET)
                && copperTank.getFluidInTank(0).getAmount() == 1000 && WaterFluids.purity(copperTank.getFluidInTank(0)) == 2,
                "the hatch must preserve the clean tank and the dirty bucket when the fluids do not match: held="
                        + player.getMainHandItem() + ", tank=" + copperTank.getFluidInTank(0)
                        + ", purity=" + WaterFluids.purity(copperTank.getFluidInTank(0)));

        helper.setBlock(target, AllBlocks.CREATIVE_FLUID_TANK.get());
        helper.setBlock(MID, hatch);
        event = waterClick(player, pos);
        WaterInteractionEvents.useBlock(event);
        helper.assertTrue(!event.isCanceled(), "a creative tank is a valid hatch destination");
        helper.useBlock(MID, player, event.getHitVec());
        helper.assertTrue(player.getMainHandItem().is(Items.WATER_BUCKET), "Create keeps the bucket at a creative tank");

        helper.setBlock(target, block("fluid:copper_sink"));
        helper.setBlock(MID, hatch);
        event = waterClick(player, pos);
        WaterInteractionEvents.useBlock(event);
        helper.assertTrue(event.isCanceled(), "a hatch attached to a disallowed tank must reject dirty water");
        helper.succeed();
    }

    private static RightClickBlock waterClick(Player player, BlockPos pos) {
        return new RightClickBlock(player, InteractionHand.MAIN_HAND, pos,
                new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
    }

    private static ItemStack dirtyWaterBucket() {
        return WaterPurity.addPurity(new ItemStack(Items.WATER_BUCKET), 0);
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 60)
    public static void creativeFluidVesselSetsAndClearsFromBuckets(GameTestHelper helper) {
        helper.setBlock(MID, block("create_connected:creative_fluid_vessel"));
        var level = helper.getLevel();
        var pos = helper.absolutePos(MID);
        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        helper.runAfterDelay(2, () -> {
            var vessel = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, null);
            helper.assertTrue(vessel != null && vessel.getFluidInTank(0).isEmpty(),
                    "the creative fluid vessel must start empty");
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LAVA_BUCKET));
            helper.useBlock(MID, player);
            vessel = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, null);
            helper.assertTrue(vessel != null && vessel.getFluidInTank(0).is(Fluids.LAVA),
                    "a full bucket must configure the creative fluid vessel, got "
                            + (vessel == null ? "no capability" : vessel.getFluidInTank(0)));
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BUCKET));
            helper.useBlock(MID, player);
            vessel = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, null);
            helper.assertTrue(vessel != null && vessel.getFluidInTank(0).isEmpty(),
                    "an empty bucket must clear the creative fluid vessel, got "
                            + (vessel == null ? "no capability" : vessel.getFluidInTank(0)));
            helper.succeed();
        });
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 60)
    public static void vesselHatchAcceptsDirtyWater(GameTestHelper helper) {
        if (!ModList.get().isLoaded("create_dragons_plus")) {
            helper.succeed();
            return;
        }
        var level = helper.getLevel();
        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        var pos = helper.absolutePos(MID);
        var target = MID.relative(Direction.EAST);
        var tankPos = helper.absolutePos(target);
        var hatch = block(WaterRules.FLUID_HATCH.toString()).defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        helper.setBlock(target, block("create_connected:fluid_vessel"));
        helper.setBlock(MID, hatch);
        helper.runAfterDelay(2, () -> {
            player.setItemInHand(InteractionHand.MAIN_HAND, dirtyWaterBucket());
            var event = waterClick(player, pos);
            WaterInteractionEvents.useBlock(event);
            helper.assertTrue(!event.isCanceled(), "a fluid vessel is a valid hatch destination");
            helper.useBlock(MID, player, event.getHitVec());
            var vessel = level.getCapability(Capabilities.FluidHandler.BLOCK, tankPos, Direction.WEST);
            helper.assertTrue(vessel != null && vessel.getFluidInTank(0).getAmount() == 1000
                            && WaterFluids.dirty(vessel.getFluidInTank(0))
                            && player.getMainHandItem().is(Items.BUCKET),
                    "the hatch must deposit dirty water into the vessel with purity intact: held="
                            + player.getMainHandItem() + ", vessel="
                            + (vessel == null ? "no capability" : vessel.getFluidInTank(0)));
            helper.succeed();
        });
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 60)
    public static void vesselHatchPreservesCleanWater(GameTestHelper helper) {
        if (!ModList.get().isLoaded("create_dragons_plus")) {
            helper.succeed();
            return;
        }
        var level = helper.getLevel();
        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        var pos = helper.absolutePos(MID);
        var target = MID.relative(Direction.EAST);
        var tankPos = helper.absolutePos(target);
        var hatch = block(WaterRules.FLUID_HATCH.toString()).defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        helper.setBlock(target, block("create_connected:fluid_vessel"));
        helper.setBlock(MID, hatch);
        helper.runAfterDelay(2, () -> {
            var vessel = level.getCapability(Capabilities.FluidHandler.BLOCK, tankPos, Direction.WEST);
            helper.assertTrue(vessel != null && vessel.fill(water(2, 1000), FluidAction.EXECUTE) == 1000,
                    "the fixture must put clean water in the vessel");
            helper.assertTrue(WaterFluids.purity(vessel.getFluidInTank(0)) == 2,
                    "the fixture's clean water must have purity 2 before opening the hatch");
            player.setItemInHand(InteractionHand.MAIN_HAND, dirtyWaterBucket());
            var event = waterClick(player, pos);
            helper.useBlock(MID, player, event.getHitVec());
            helper.assertTrue(player.getMainHandItem().is(Items.WATER_BUCKET)
                            && vessel.getFluidInTank(0).getAmount() == 1000
                            && WaterFluids.purity(vessel.getFluidInTank(0)) == 2,
                    "the hatch must preserve the clean vessel and the dirty bucket when the fluids do not match: held="
                            + player.getMainHandItem() + ", vessel=" + vessel.getFluidInTank(0)
                            + ", purity=" + WaterFluids.purity(vessel.getFluidInTank(0)));
            helper.succeed();
        });
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void dirtyTankDrainsThroughBothCapabilityOverloads(GameTestHelper helper) {
        helper.setBlock(MID, AllBlocks.FLUID_TANK.get());
        assertDirtyDrainWorks(helper, "the copper tank");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 60)
    public static void dirtyVesselDrainsThroughBothCapabilityOverloads(GameTestHelper helper) {
        helper.setBlock(MID, block("create_connected:fluid_vessel"));
        helper.runAfterDelay(2, () -> {
            assertDirtyDrainWorks(helper, "the fluid vessel");
            helper.succeed();
        });
    }

    private static void assertDirtyDrainWorks(GameTestHelper helper, String label) {
        IFluidHandler tank = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, helper.absolutePos(MID), Direction.DOWN);
        helper.assertTrue(tank != null && tank.getTanks() > 0, label + " must expose its fluid capability");
        FluidStack dirty = water(0, 200);
        helper.assertTrue(tank.fill(dirty, FluidAction.EXECUTE) == 200, label + " must accept dirty water");
        for (FluidAction action : FluidAction.values()) {
            helper.assertTrue(tank.drain(50, action).getAmount() == 50,
                    label + " must hand dirty water to pipes under " + action);
            helper.assertTrue(tank.drain(dirty.copyWithAmount(50), action).getAmount() == 50,
                    label + " must hand dirty water to pipes by resource under " + action);
        }
        helper.assertTrue(tank.getFluidInTank(0).getAmount() == 100,
                label + " must keep exactly the water the drains did not take, got " + tank.getFluidInTank(0));
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void forbiddenStorageStillBlocksBothCapabilityOverloads(GameTestHelper helper) {
        helper.setBlock(MID, block("fluid:copper_sink"));
        IFluidHandler sink = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, helper.absolutePos(MID), Direction.DOWN);
        helper.assertTrue(sink != null, "the copper sink must expose its fluid capability");
        FluidStack dirty = water(0, 200);
        helper.assertTrue(sink.fill(dirty, FluidAction.EXECUTE) == 200, "the fixture must get raw water into the sink");
        for (FluidAction action : FluidAction.values()) {
            helper.assertTrue(sink.drain(50, action).isEmpty(), "raw water must fail amount-based drain under " + action);
            helper.assertTrue(sink.drain(dirty.copyWithAmount(50), action).isEmpty(),
                    "raw water must fail resource-based drain under " + action);
        }
        helper.assertTrue(sink.getFluidInTank(0).getAmount() == 200, "failed drains must preserve all stored water");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void filterTreatsUntaggedInputAsDirtyAndClogsWithoutPower(GameTestHelper helper) {
        helper.setBlock(MID, block("yet_another_thirst:filter_frame"));
        var filter = (FilterFrameBlockEntity) helper.getBlockEntity(MID);
        ItemStack core = BuiltInRegistries.ITEM.get(ResourceLocation.parse("yet_another_thirst:fabric_filter_core"))
                .getDefaultInstance();
        filter.setFilterCore(core);
        var pos = helper.absolutePos(MID);
        var level = helper.getLevel();
        var input = new FluidStack(Fluids.WATER, 200);
        helper.assertTrue(filter.getInputTank().fill(input, FluidAction.EXECUTE) == 200, "frame must accept untagged water");

        FilterCoreItem.writeLifespan(filter.getFilterCore(), 80);
        FilterFrameBlockEntity.tick(level, pos, level.getBlockState(pos), filter);
        helper.assertTrue(filter.getOutputTank().getFluidAmount() == 10, "frame must process ten mB per tick");
        helper.assertTrue(WaterFluids.purity(filter.getOutputTank().getFluid()) == 1, "untagged input must filter to purity 1");
        helper.assertTrue(FilterCoreItem.readLifespan(filter.getFilterCore(), 80) == 40,
                "ten mB of purity zero must consume forty lifespan");
        helper.assertFalse(level.getBlockState(pos).isSignalSource(), "an unclogged frame must use native redstone behavior");

        FilterFrameBlockEntity.tick(level, pos, level.getBlockState(pos), filter);
        var clogged = level.getBlockState(pos);
        helper.assertTrue(clogged.getValue(AbstractFilterFrameBlock.CORE_TYPE) == FilterCoreType.CLOGGED_FABRIC,
                "the exhausted fabric core must clog");
        helper.assertFalse(clogged.isSignalSource(), "a clogged frame must use native redstone behavior");
        for (Direction side : Direction.values()) {
            helper.assertTrue(clogged.getSignal(level, pos, side) == 0, "clogged frame must emit zero power toward " + side);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void wirelessIntakeFillsBucketWithoutExposingDirtyWater(GameTestHelper helper) {
        if (!ModList.get().isLoaded("createfirefightingadd")) {
            helper.succeed();
            return;
        }
        BlockPos bucketPos = MID.east();
        helper.setBlock(MID, block("createfirefightingadd:water_intake"));
        helper.setBlock(bucketPos, block("createfirefightingadd:bucket_controller"));
        var intake = (WaterIntakeBlockEntity) helper.getBlockEntity(MID);
        var receiver = (BucketControllerBlockEntity) helper.getBlockEntity(bucketPos);
        intake.setBoundBucket(helper.absolutePos(bucketPos));
        try {
            var transfer = WaterIntakeBlockEntity.class.getDeclaredMethod("tryWirelessTransfer");
            transfer.setAccessible(true);
            transfer.invoke(intake);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot invoke firefighting wireless transfer", e);
        }
        IFluidHandler direct = receiver.getTankHandler();
        FluidStack received = direct.getFluidInTank(0).copy();
        helper.assertTrue(!received.isEmpty() && WaterFluids.dirty(received), "wireless transfer must deliver raw water");
        for (Direction side : Direction.values()) {
            IFluidHandler port = helper.getLevel().getCapability(
                    Capabilities.FluidHandler.BLOCK, helper.absolutePos(bucketPos), side);
            if (port != null) {
                for (FluidAction action : FluidAction.values()) {
                    helper.assertTrue(port.drain(1, action).isEmpty(), "wireless receiver port must reject dirty output");
                    helper.assertTrue(port.drain(received.copyWithAmount(1), action).isEmpty(),
                            "wireless receiver port must reject an exact dirty-water request");
                }
            }
        }
        helper.assertTrue(direct.drain(1, FluidAction.EXECUTE).isEmpty(), "direct callers must be unable to drain dirty water");
        helper.assertTrue(direct.getFluidInTank(0).getAmount() == received.getAmount(),
                "failed extraction must leave the entire wireless delivery in storage");
        helper.succeed();
    }

    private static FluidStack waterWithExtraKey(int purity, int amount) {
        FluidStack stack = water(purity, amount);
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.putString("dimblend_fixture", "extra");
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }
    private static ItemStack purityWaterBottle(int purity) {
        return WaterPurity.addPurity(WaterPurity.waterPotion(), purity);
    }
    private static boolean hasPurityTag(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().contains("Purity");
    }

    private static boolean isWaterPotionStack(ItemStack stack) {
        if (stack.isEmpty() || !stack.is(Items.POTION)) {
            return false;
        }
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        return contents != null && contents.is(Potions.WATER);
    }

    private static void assertItemPurity(GameTestHelper helper, ItemStack stack, int purity, String label) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        helper.assertTrue(data != null && data.copyTag().contains("Purity")
                        && data.copyTag().getInt("Purity") == purity,
                label + " must carry purity " + purity + ", got " + stack);
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void spoutWaterBottleFillingCarriesPurityAndAcceptsExtraData(GameTestHelper helper) {
        Level level = helper.getLevel();
        for (int purity = 0; purity <= 3; purity++) {
            ItemStack bottle = new ItemStack(Items.GLASS_BOTTLE);
            FluidStack source = water(purity, 1000);
            helper.assertTrue(FillingBySpout.getRequiredAmountForItem(level, bottle, source.copy()) == 250,
                    "the flexible recipe must ask for 250mB of purity " + purity + " water");
            ItemStack out = FillingBySpout.fillItem(level, 250, bottle, source);
            helper.assertTrue(isWaterPotionStack(out), "purity " + purity + " must fill a water potion, got " + out);
            assertItemPurity(helper, out, purity, "filled purity " + purity);
            helper.assertTrue(bottle.isEmpty(), "the glass bottle must be consumed");
            helper.assertTrue(source.getAmount() == 750, "exactly 250mB must be consumed, got " + source.getAmount());
        }
        ItemStack untaggedBottle = new ItemStack(Items.GLASS_BOTTLE);
        ItemStack untagged = FillingBySpout.fillItem(level, 250, untaggedBottle, new FluidStack(Fluids.WATER, 1000));
        helper.assertTrue(isWaterPotionStack(untagged), "untagged water must fill a water potion, got " + untagged);
        helper.assertTrue(!hasPurityTag(untagged), "untagged water must stay untagged, got " + untagged);

        ItemStack extraBottle = new ItemStack(Items.GLASS_BOTTLE);
        ItemStack extra = FillingBySpout.fillItem(level, 250, extraBottle, waterWithExtraKey(2, 1000));
        helper.assertTrue(isWaterPotionStack(extra), "extra custom_data keys must not block filling, got " + extra);
        assertItemPurity(helper, extra, 2, "extra custom_data source");

        FluidStack invalid = FluidPurityHelper.addPurity(new FluidStack(Fluids.WATER, 1000), 9);
        ItemStack invalidBottle = new ItemStack(Items.GLASS_BOTTLE);
        helper.assertTrue(FillingBySpout.getRequiredAmountForItem(level, invalidBottle, invalid.copy()) == -1,
                "out-of-range purity must fail the amount probe instead of being clamped");
        helper.assertTrue(FillingBySpout.fillItem(level, 250, invalidBottle, invalid.copy()).isEmpty(),
                "out-of-range purity must not produce a bottle");
        helper.assertTrue(invalidBottle.getCount() == 1, "the rejected bottle must not be consumed");
        helper.succeed();
    }

    private BatchWaterCompatGameTests() { }
}
