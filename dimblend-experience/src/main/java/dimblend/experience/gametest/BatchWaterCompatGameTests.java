package dimblend.experience.gametest;

import java.lang.reflect.Method;
import com.simibubi.create.infrastructure.config.AllConfigs;
import com.simibubi.create.content.processing.recipe.HeatCondition;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlockEntity;
import com.simibubi.create.content.kinetics.mixer.MechanicalMixerBlockEntity;
import com.simibubi.create.content.fluids.potion.PotionMixingRecipes;
import com.mikoalopex.createfirefightingadd.content.fluids.nozzle.BucketControllerBlockEntity;
import com.mikoalopex.createfirefightingadd.content.fluids.water_intake.WaterIntakeBlockEntity;
import dev.minhnh.yetanotherthirst.core.block.FilterFrameBlockEntity;
import dev.minhnh.yetanotherthirst.core.item.FilterCoreItem;
import dimblend.experience.compat.water.WaterFluids;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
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
import com.simibubi.create.content.kinetics.mixer.MixingRecipe;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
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
    public static void waterRecipesUseExactPurityAndKeepCatalyst(GameTestHelper helper) {
        var manager = helper.getLevel().getRecipeManager();
        helper.assertTrue(manager.byKey(ResourceLocation.parse("yet_another_thirst:clean_fabric_filter")).isEmpty(),
                "clogged fabric cleaning recipe must be removed");
        helper.assertTrue(manager.byKey(ResourceLocation.parse("yet_another_thirst:water_bottle_from_smelting_acceptable_purity_0")).isEmpty(),
                "old purification shortcut must be removed");
        var recipe = (MixingRecipe) manager.byKey(ResourceLocation.parse("dimblend_craft:acceptable_water_from_mixing")).orElseThrow().value();
        var input = recipe.getFluidIngredients().getFirst();
        helper.assertTrue(input.amount() == 1000 && input.ingredient().test(water(1, 1000))
                        && !input.ingredient().test(water(0, 1000)) && !input.ingredient().test(water(2, 1000)),
                "mixing purity predicate: " + input.ingredient().getClass().getSimpleName() + ", amount=" + input.amount()
                        + ", matches=" + input.ingredient().test(water(0, 1000)) + "/" + input.ingredient().test(water(1, 1000))
                        + "/" + input.ingredient().test(water(2, 1000)));
        helper.assertTrue(recipe.getFluidResults().getFirst().getAmount() == 1000
                        && FluidPurityHelper.getPurity(recipe.getFluidResults().getFirst()) == 2,
                "mixing must produce 1000mB acceptable water");
        helper.assertTrue(recipe.getIngredients().getFirst().test(new ItemStack(Items.BLAZE_POWDER))
                        && recipe.getRollableResults().getFirst().getStack().is(Items.BLAZE_POWDER),
                "blaze powder must be required and returned");
        // 烟熏档"脏水瓶 → 可饮水瓶"的洗水捷径已在 2026-11-25 批次删除（决议 9/14），
        // 这里断言它不在配方表里（原来是对它 orElseThrow()，一旦删除整条 GameTest 直接崩）。
        helper.assertTrue(manager.byKey(ResourceLocation.parse("dimblend_craft:dirty_water_bottle_from_smoking")).isEmpty(),
                "dirty water bottle smoking shortcut must stay removed");
        helper.setBlock(MID, AllBlocks.BASIN.getDefaultState());
        helper.runAfterDelay(2, () -> {
            var basin = (BasinBlockEntity) helper.getBlockEntity(MID);
            helper.assertTrue(basin.inputTank.getCapability().fill(water(1, 1000), FluidAction.EXECUTE) == 1000,
                    "basin must accept 1000mB slightly dirty water");
            helper.assertTrue(basin.getInputInventory().insertItem(0, new ItemStack(Items.BLAZE_POWDER), false).isEmpty(),
                    "basin must accept the catalyst");
            helper.assertTrue(BasinRecipe.match(basin, recipe), "the loaded recipe must match an actual basin");
            helper.assertTrue(basin.inputTank.getPrimaryHandler().getFluidAmount() == 1000
                            && basin.getInputInventory().getStackInSlot(0).getCount() == 1,
                    "matching must not consume water or catalyst");
            helper.assertTrue(BasinRecipe.apply(basin, recipe), "the basin must execute purification");
            var output = basin.getTanks().getSecond().getPrimaryHandler().getFluid();
            helper.assertTrue(basin.inputTank.isEmpty() && output.getAmount() == 1000
                            && FluidPurityHelper.hasPurity(output) && FluidPurityHelper.getPurity(output) == 2,
                    "actual basin output must be 1000mB explicitly acceptable water: " + output);
            int returnedCatalysts = 0;
            for (int slot = 0; slot < basin.getOutputInventory().getSlots(); slot++) {
                var stack = basin.getOutputInventory().getStackInSlot(slot);
                if (stack.is(Items.BLAZE_POWDER)) returnedCatalysts += stack.getCount();
            }
            helper.assertTrue(basin.getInputInventory().isEmpty() && returnedCatalysts == 1,
                    "actual processing must return exactly one catalyst");
            var extracted = basin.getTanks().getSecond().getCapability().drain(1000, FluidAction.EXECUTE);
            helper.assertTrue(extracted.getAmount() == 1000 && FluidPurityHelper.getPurity(extracted) == 2
                            && basin.getTanks().getSecond().isEmpty(),
                    "fluid extraction must retain the produced purity and consume the stored output");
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
        // 上一批的输入/输出（例如 output tank 里 500mB Purity:3 的水）会原样留下，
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

    /** fill 闸门：显式 0 只许工业，untagged 可进空盆/药水盆，1/2/3 一律放行，越界不 clamp。 */
    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void dirtyItemsStayInPlayerStorageAndLegacyWaterCanBeRemoved(GameTestHelper helper) {
        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        var chest = new SimpleContainer(27);
        var menu = ChestMenu.threeRows(0, player.getInventory(), chest);
        ItemStack dirtyBottle = purityWaterBottle(0);

        menu.setCarried(dirtyBottle.copy());
        menu.clicked(0, 0, ClickType.PICKUP, player);
        helper.assertTrue(chest.getItem(0).isEmpty() && ItemStack.matches(menu.getCarried(), dirtyBottle),
                "a rejected click must keep the dirty bottle on the cursor");
        menu.setCarried(ItemStack.EMPTY);
        player.getInventory().setItem(0, dirtyBottle.copy());
        menu.clicked(0, 0, ClickType.SWAP, player);
        helper.assertTrue(chest.getItem(0).isEmpty() && ItemStack.matches(player.getInventory().getItem(0), dirtyBottle),
                "a rejected hotbar swap must leave the source and destination unchanged");

        chest.setItem(0, dirtyBottle.copy());
        menu.clicked(0, 0, ClickType.QUICK_MOVE, player);
        helper.assertTrue(chest.getItem(0).isEmpty(), "legacy dirty water must shift out of the chest");
        helper.assertTrue(player.getInventory().contains(dirtyBottle), "the player must retain legacy dirty water");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void dirtyTankCannotDrainThroughEitherCapabilityOverload(GameTestHelper helper) {
        helper.setBlock(MID, AllBlocks.FLUID_TANK.get());
        IFluidHandler tank = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, helper.absolutePos(MID), Direction.DOWN);
        helper.assertTrue(tank != null, "the copper tank must expose its fluid capability");
        FluidStack dirty = new FluidStack(Fluids.WATER, 200);
        helper.assertTrue(tank.fill(dirty, FluidAction.EXECUTE) == 200, "the copper tank accepts raw water");
        for (FluidAction action : FluidAction.values()) {
            helper.assertTrue(tank.drain(50, action).isEmpty(), "raw water must fail amount-based drain under " + action);
            helper.assertTrue(tank.drain(dirty.copyWithAmount(50), action).isEmpty(),
                    "raw water must fail resource-based drain under " + action);
        }
        helper.assertTrue(tank.getFluidInTank(0).getAmount() == 200, "failed drains must preserve all stored water");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = NS, timeoutTicks = 40)
    public static void filterTreatsUntaggedInputAsDirtyAndClogPowersEveryFace(GameTestHelper helper) {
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
        helper.assertTrue(level.getBlockState(pos).isSignalSource(), "redstone must stay connected to an unclogged frame");
        helper.assertTrue(level.getBlockState(pos).getSignal(level, pos, Direction.UP) == 0, "unclogged output must be zero");

        FilterFrameBlockEntity.tick(level, pos, level.getBlockState(pos), filter);
        for (Direction side : Direction.values()) {
            helper.assertTrue(level.getBlockState(pos).getSignal(level, pos, side) == 15,
                    "clogged frame must power " + side);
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
