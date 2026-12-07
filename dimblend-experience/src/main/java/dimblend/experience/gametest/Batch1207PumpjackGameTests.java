package dimblend.experience.gametest;

import com.jesz.createdieselgenerators.CDGBlocks;
import com.jesz.createdieselgenerators.content.pumpjack.PumpjackHoleBlockEntity;
import com.jesz.createdieselgenerators.world.OilChunksSavedData;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.api.contraption.BlockMovementChecks;
import dimblend.experience.compat.cdg.PumpjackAnchorEvents;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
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
            helper.assertTrue(port.getFluidInTank(1).getAmount() == 1000 && !hasGoggleLine(hole, "water_with_credit"),
                    "idle pumpjack must retain the water in its visible tank");
            hole.pumpjackRotation(false);
            helper.assertTrue(port.getFluidInTank(0).getAmount() == 500 && port.getFluidInTank(1).getAmount() == 500,
                    "a 500 mB CDG stroke must spend exactly 500 mB of water");
            helper.assertTrue(port.drain(500, FluidAction.EXECUTE).getAmount() == 500
                    && port.drain(500, FluidAction.EXECUTE).isEmpty() && port.getFluidInTank(1).getAmount() == 500,
                    "the port must drain oil while leaving the input water intact");
            helper.assertTrue(OilChunksSavedData.getChunkOilAmount(level, oilChunk) == 19_500,
                    "the deposit must lose the amount actually inserted");
            helper.assertTrue(PumpjackAnchorEvents.isAnchored(hole) && hasGoggleLine(hole, "anchored"),
                    "first production must anchor the pumpjack and update its goggles");
            helper.assertBlockPresent(nativePipe, HOLE.below());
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
        helper.assertTrue(level.destroyBlock(pos, true), "anchored pumpjack must still be breakable");
        List<ItemStack> drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1),
                ItemEntity::isAlive).stream().map(ItemEntity::getItem).toList();
        assertSalvage(helper, drops);

        helper.setBlock(HOLE, state);
        PumpjackHoleBlockEntity reloaded = (PumpjackHoleBlockEntity) helper.getBlockEntity(HOLE);
        reloaded.loadWithComponents(saved, level.registryAccess());
        helper.assertTrue(PumpjackAnchorEvents.isAnchored(reloaded), "saved anchor must survive a reload");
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
