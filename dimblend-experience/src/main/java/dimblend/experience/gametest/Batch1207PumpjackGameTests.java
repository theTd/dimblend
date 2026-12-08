package dimblend.experience.gametest;

import com.jesz.createdieselgenerators.CDGBlocks;
import com.jesz.createdieselgenerators.content.pumpjack.PumpjackBearingBlockEntity;
import com.jesz.createdieselgenerators.content.pumpjack.PumpjackCrankBlockEntity;
import com.jesz.createdieselgenerators.content.pumpjack.PumpjackHoleBlockEntity;
import com.jesz.createdieselgenerators.contraption.PumpjackBearingBMovementBehaviour;
import com.jesz.createdieselgenerators.world.OilChunksSavedData;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.api.contraption.BlockMovementChecks;
import com.simibubi.create.api.equipment.goggles.IHaveHoveringInformation;
import com.simibubi.create.content.contraptions.ControlledContraptionEntity;
import com.simibubi.create.content.contraptions.bearing.BearingContraption;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import dimblend.experience.compat.cdg.PumpjackAnchorEvents;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Registered from DimBlend when CDG, Create and dimblend_blocks are all loaded. */
@PrefixGameTestTemplate(false)
public final class Batch1207PumpjackGameTests {
    private static final BlockPos HOLE = new BlockPos(2, 5, 2);
    private static final String TOOLTIP_PREFIX = "tooltip.dimblend_experience.pumpjack_hole.";
    private static final String LOW_SPEED_TOOLTIP = "tooltip.dimblend_experience.pumpjack.speed_too_low";

    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", timeoutTicks = 50)
    public static void wetStrokeAnchorsAndSweepsPumpjack(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(HOLE);
        ChunkPos oilChunk = new ChunkPos(pos);
        Block nativePipe = AllBlocks.FLUID_PIPE.get();
        Block oilPipe = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse("dimblend_blocks:oil_pipe"))
                .orElseThrow();
        helper.setBlock(HOLE.below(4), Blocks.BEDROCK);
        helper.setBlock(HOLE, CDGBlocks.PUMPJACK_HOLE.get());
        helper.assertTrue(wrench(helper, pos, true).consumesAction(), "unanchored hole must remain removable by wrench");
        helper.assertBlockPresent(Blocks.AIR, HOLE);
        helper.setBlock(HOLE, CDGBlocks.PUMPJACK_HOLE.get());
        for (int depth = 1; depth <= 3; depth++) {
            helper.setBlock(HOLE.below(depth), verticalPipe(nativePipe));
        }
        PumpjackHoleBlockEntity hole = (PumpjackHoleBlockEntity) helper.getBlockEntity(HOLE);
        helper.assertTrue(wrench(helper, pos, false) == InteractionResult.SUCCESS,
                "an unanchored pumpjack must still toggle its side");
        helper.assertTrue(level.getCapability(Capabilities.FluidHandler.BLOCK, pos, Direction.EAST) == null,
                "closed horizontal side must hide the capability");
        helper.assertTrue(wrench(helper, pos, false) == InteractionResult.SUCCESS, "wrench must reopen the side");
        helper.assertTrue(level.getCapability(Capabilities.FluidHandler.BLOCK, pos, Direction.UP) == null
                && level.getCapability(Capabilities.FluidHandler.BLOCK, pos, Direction.DOWN) == null,
                "both vertical faces must remain closed");
        IFluidHandler port = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, Direction.EAST);
        helper.assertTrue(port != null && port.getTanks() == 2, "horizontal face must expose both tanks");
        helper.assertTrue(port.getTankCapacity(0) == 8000 && port.getTankCapacity(1) == 1000,
                "oil output capacity must remain 8000 and water input capacity must be 1000");

        helper.runAtTickTime(22, () -> {
            helper.assertTrue(hole.pipeLength == 4, "CDG must accept the vertical pipe column and its deposit");
            helper.assertTrue(!hole.started && hasGoggleLine(hole, "water"),
                    "valid pipe column must show water before the first stroke");
            OilChunksSavedData.setChunkOilAmount(level, oilChunk, 20_000);
            hole.headPos = 1;
            hole.bearingPos = 2;
            hole.pumpjackRotation(false);
            helper.assertTrue(port.getFluidInTank(0).isEmpty() && !PumpjackAnchorEvents.isAnchored(hole),
                    "dry stroke must produce zero oil and leave the pumpjack unanchored");
            helper.assertTrue(OilChunksSavedData.getChunkOilAmount(level, oilChunk) == 20_000,
                    "dry stroke must preserve the deposit");

            helper.assertTrue(port.fill(water(0, 650), FluidAction.EXECUTE) == 650
                    && port.fill(water(3, 700), FluidAction.EXECUTE) == 350,
                    "different water purities must share the capped tank");
            helper.assertFalse(port.getFluidInTank(1).has(DataComponents.CUSTOM_DATA),
                    "stored fracturing water must have no purity data");
            helper.assertTrue(port.drain(1000, FluidAction.EXECUTE).isEmpty()
                    && port.drain(water(0, 1000), FluidAction.EXECUTE).isEmpty(),
                    "neither drain overload may return the input water");
        });
        helper.runAtTickTime(25, () -> {
            helper.assertTrue(port.getFluidInTank(1).getAmount() == 1000 && hasGoggleLine(hole, "water"),
                    "idle pumpjack must retain the water in its visible tank");
            hole.pumpjackRotation(false);
            assertStrokeAmounts(helper, port, oilChunk, 1000, 0, 19_000, "short arm");
            helper.assertTrue(PumpjackAnchorEvents.isAnchored(hole) && hasGoggleLine(hole, "anchored"),
                    "first production must anchor the pumpjack and update its goggles");
            helper.assertBlockPresent(nativePipe, HOLE.below());

            hole.headPos = 2;
            hole.bearingPos = 1;
            port.fill(water(0, 1000), FluidAction.EXECUTE);
            hole.pumpjackRotation(true);
            assertStrokeAmounts(helper, port, oilChunk, 1000, 0, 18_000, "large crank");

            hole.headPos = 0;
            port.fill(water(0, 300), FluidAction.EXECUTE);
            hole.pumpjackRotation(false);
            assertStrokeAmounts(helper, port, oilChunk, 300, 0, 17_700, "zero geometry with partial water");

            OilChunksSavedData.setChunkOilAmount(level, oilChunk, 250);
            port.fill(water(0, 1000), FluidAction.EXECUTE);
            hole.pumpjackRotation(false);
            assertStrokeAmounts(helper, port, oilChunk, 250, 750, 0, "short deposit");
            hole.pumpjackRotation(false);
            assertStrokeAmounts(helper, port, oilChunk, 0, 750, 0, "empty deposit");
        });
        helper.runAtTickTime(26, () -> {
            helper.assertBlockPresent(oilPipe, HOLE.below());
            helper.assertBlockPresent(nativePipe, HOLE.below(2));
            helper.assertBlockPresent(nativePipe, HOLE.below(3));
            helper.setBlock(HOLE.below(2), Blocks.AIR);
        });
        helper.runAtTickTime(27, () -> {
            helper.assertBlockPresent(Blocks.AIR, HOLE.below(2));
            helper.assertBlockPresent(nativePipe, HOLE.below(3));
            helper.setBlock(HOLE.below(2), Blocks.STONE);
        });
        helper.runAtTickTime(28, () -> {
            helper.assertBlockPresent(Blocks.STONE, HOLE.below(2));
            helper.assertBlockPresent(nativePipe, HOLE.below(3));
            helper.setBlock(HOLE.below(2), verticalPipe(nativePipe));
        });
        helper.runAtTickTime(29, () -> {
            helper.assertBlockPresent(oilPipe, HOLE.below(2));
            helper.assertBlockPresent(nativePipe, HOLE.below(3));
        });
        helper.runAtTickTime(41, () -> {
            helper.assertBlockPresent(oilPipe, HOLE.below(3));
            helper.assertBlockPresent(Blocks.BEDROCK, HOLE.below(4));
            helper.assertTrue(hole.pipeLength == 4, "CDG must still accept the converted pipe column");
            assertAnchorProtectionAndSalvage(helper, hole, pos);
            OilChunksSavedData.removeChunk(level, oilChunk);
            helper.succeed();
        });
    }

    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience")
    public static void pumpjackRemapsSpeedAndShowsLowRpmWarning(GameTestHelper helper) {
        BlockPos bearingPos = new BlockPos(1, 5, 2);
        BlockPos actorPos = new BlockPos(0, 0, 1);
        BlockPos crankPos = bearingPos.east().offset(actorPos).below(3);
        helper.setBlock(bearingPos, CDGBlocks.PUMPJACK_BEARING.getDefaultState()
                .setValue(BlockStateProperties.FACING, Direction.EAST));
        helper.setBlock(crankPos, CDGBlocks.PUMPJACK_CRANK.getDefaultState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
        PumpjackBearingBlockEntity bearing = (PumpjackBearingBlockEntity) helper.getBlockEntity(bearingPos);
        PumpjackCrankBlockEntity crank = (PumpjackCrankBlockEntity) helper.getBlockEntity(crankPos);

        helper.runAtTickTime(2, () -> {
            helper.assertTrue(crank.calculateStressApplied() == 4.0F, "pumpjack crank must apply 4 SU per RPM");
            assertCrankAdvance(helper, crank, 32.0F, 0.8F);
            assertCrankAdvance(helper, crank, 64.0F, 1.6F);
            assertCrankAdvance(helper, crank, 256.0F, 6.4F);

            ServerLevel level = helper.getLevel();
            BearingContraption contraption = new BearingContraption(false, Direction.EAST);
            contraption.anchor = bearing.getBlockPos().east();
            contraption.bounds = new AABB(BlockPos.ZERO).minmax(new AABB(actorPos));
            var connectingRod = new StructureBlockInfo(actorPos, CDGBlocks.PUMPJACK_BEARING_B.getDefaultState(), null);
            var context = new MovementContext(level, connectingRod, contraption);
            var behaviour = new PumpjackBearingBMovementBehaviour();

            crank.setSpeed(16.0F);
            behaviour.tick(context);
            helper.assertTrue(bearing.crankPos.equals(crank.getBlockPos()) && bearing.crankSpeed == 4.0F,
                    "rod tick must resolve the world crank position and publish scaled speed");
            assertLowSpeedTooltip(helper, crank, true);
            assertLowSpeedTooltip(helper, bearing, false);
            bearing.attach(ControlledContraptionEntity.create(level, bearing, contraption));
            assertLowSpeedTooltip(helper, bearing, true);

            crank.setSpeed(32.0F);
            assertLowSpeedTooltip(helper, crank, false);
            assertLowSpeedTooltip(helper, bearing, false);
            behaviour.tick(context);
            helper.assertTrue(bearing.crankSpeed == 8.0F, "32 RPM must reach the head's 8 RPM tick threshold");

            crank.setSpeed(-16.0F);
            assertLowSpeedTooltip(helper, crank, true);
            assertLowSpeedTooltip(helper, bearing, true);
            behaviour.tick(context);
            helper.assertTrue(bearing.crankSpeed == 4.0F, "dropping below 32 RPM must clear the extraction threshold");
            bearing.crankPos = BlockPos.ZERO;
            assertLowSpeedTooltip(helper, bearing, true);

            crank.setSpeed(0.0F);
            behaviour.tick(context);
            helper.assertTrue(bearing.crankSpeed == 0.0F, "stopped crank must report zero RPM on the next rod tick");
            assertLowSpeedTooltip(helper, crank, false);
            assertLowSpeedTooltip(helper, bearing, false);
            helper.succeed();
        });
    }

    private static void assertStrokeAmounts(GameTestHelper helper, IFluidHandler port, ChunkPos chunk,
            int oil, int water, int remainingDeposit, String stroke) {
        helper.assertTrue(port.getFluidInTank(0).getAmount() == oil, stroke + " must produce " + oil + " mB");
        helper.assertTrue(port.getFluidInTank(1).getAmount() == water, stroke + " must leave " + water + " mB water");
        helper.assertTrue(OilChunksSavedData.getChunkOilAmount(helper.getLevel(), chunk) == remainingDeposit,
                stroke + " must leave " + remainingDeposit + " mB in the deposit");
        if (oil > 0) {
            helper.assertTrue(port.drain(oil, FluidAction.EXECUTE).getAmount() == oil
                    && port.drain(oil, FluidAction.EXECUTE).isEmpty()
                    && port.getFluidInTank(1).getAmount() == water,
                    "the port must drain oil while leaving the input water intact");
        }
    }

    private static void assertCrankAdvance(GameTestHelper helper, PumpjackCrankBlockEntity crank,
            float rawRpm, float expectedDelta) {
        crank.setSpeed(rawRpm);
        float before = crank.angle;
        crank.tick();
        helper.assertTrue(Math.abs(crank.angle - before - expectedDelta) < 0.0001F,
                "crank must advance " + expectedDelta + " degrees per tick at " + rawRpm + " RPM");
    }

    private static void assertLowSpeedTooltip(GameTestHelper helper, IHaveHoveringInformation block, boolean expected) {
        List<Component> tooltip = new ArrayList<>();
        boolean added = block.addToTooltip(tooltip, false);
        helper.assertTrue(added == expected, "unexpected tooltip result for " + block.getClass().getSimpleName());
        helper.assertTrue(tooltip.stream().filter(line -> containsTranslation(line, LOW_SPEED_TOOLTIP)).count()
                == (expected ? 1 : 0), "unexpected low-speed warning count");
        if (expected) {
            helper.assertTrue(tooltip.size() == 1 && TextColor.fromLegacyFormat(ChatFormatting.RED)
                    .equals(tooltip.getFirst().getStyle().getColor()),
                    "low-speed warning must be red");
        }
    }

    private static void assertAnchorProtectionAndSalvage(GameTestHelper helper, PumpjackHoleBlockEntity hole,
            BlockPos pos) {
        ServerLevel level = helper.getLevel();
        BlockState state = level.getBlockState(pos);
        helper.assertTrue(wrench(helper, pos, false) == InteractionResult.FAIL, "anchored side cannot be toggled");
        helper.assertTrue(wrench(helper, pos, true) == InteractionResult.FAIL, "anchored hole cannot be dismantled");
        helper.assertTrue(level.getBlockState(pos) == state && level.getBlockEntity(pos) == hole,
                "both wrench modes must leave the anchored hole in place");
        helper.assertTrue(!BlockMovementChecks.isMovementAllowed(state, level, pos),
                "Create contraptions must reject the anchored pumpjack");
        helper.assertTrue(!PistonBaseBlock.isPushable(state, level, pos, Direction.EAST, true, Direction.EAST),
                "pistons must reject the anchored pumpjack");

        CompoundTag saved = hole.saveWithoutMetadata(level.registryAccess());
        String legacyCreditKey = "DimBlendFracturingWaterCredit";
        saved.putInt(legacyCreditKey, 8000);
        helper.assertTrue(level.destroyBlock(pos, true), "anchored pumpjack must still be breakable");
        List<ItemStack> drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1),
                ItemEntity::isAlive).stream().map(ItemEntity::getItem).toList();
        assertSalvage(helper, drops);

        helper.setBlock(HOLE, state);
        PumpjackHoleBlockEntity reloaded = (PumpjackHoleBlockEntity) helper.getBlockEntity(HOLE);
        reloaded.loadWithComponents(saved, level.registryAccess());
        helper.assertTrue(PumpjackAnchorEvents.isAnchored(reloaded), "saved anchor must survive a reload");
        helper.assertFalse(reloaded.saveWithoutMetadata(level.registryAccess()).contains(legacyCreditKey),
                "resaved pumpjack must discard legacy fracturing water credit");
        Vec3 center = Vec3.atCenterOf(pos);
        Explosion explosion = new Explosion(level, null, center.x, center.y, center.z,
                4.0F, false, Explosion.BlockInteraction.DESTROY_WITH_DECAY);
        List<ItemStack> blastDrops = new ArrayList<>();
        state.onExplosionHit(level, pos, explosion, (stack, ignored) -> blastDrops.add(stack));
        helper.assertBlockPresent(Blocks.AIR, HOLE);
        assertSalvage(helper, blastDrops);
    }

    private static BlockState verticalPipe(Block pipe) {
        return pipe.defaultBlockState().setValue(BlockStateProperties.UP, true)
                .setValue(BlockStateProperties.DOWN, true);
    }

    private static InteractionResult wrench(GameTestHelper helper, BlockPos pos, boolean sneak) {
        ItemStack wrench = AllItems.WRENCH.asStack();
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.setShiftKeyDown(sneak);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.EAST, pos, false);
        return wrench.getItem().useOn(new UseOnContext(helper.getLevel(), player, InteractionHand.MAIN_HAND, wrench, hit));
    }

    private static boolean hasGoggleLine(PumpjackHoleBlockEntity hole, String key) {
        List<Component> tooltip = new ArrayList<>();
        return hole.addToGoggleTooltip(tooltip, false) && tooltip.stream()
                .anyMatch(line -> containsTranslation(line, TOOLTIP_PREFIX + key));
    }

    private static boolean containsTranslation(Component line, String key) {
        return (line.getContents() instanceof TranslatableContents translation && translation.getKey().equals(key))
                || line.getSiblings().stream().anyMatch(sibling -> containsTranslation(sibling, key));
    }

    private static void assertSalvage(GameTestHelper helper, List<ItemStack> drops) {
        Item copperCasing = AllBlocks.COPPER_CASING.asItem();
        helper.assertTrue(count(drops, copperCasing) == 1 && count(drops, Items.CHAIN) == 2
                && drops.stream().allMatch(stack -> stack.is(copperCasing) || stack.is(Items.CHAIN)),
                "anchored pumpjack must drop only one copper casing and two chains, got " + drops);
    }

    private static int count(List<ItemStack> drops, Item item) {
        return drops.stream().filter(stack -> stack.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    private static FluidStack water(int purity, int amount) {
        CompoundTag data = new CompoundTag();
        data.putInt("Purity", purity);
        FluidStack stack = new FluidStack(Fluids.WATER, amount);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        return stack;
    }

    private Batch1207PumpjackGameTests() {
    }
}
