package dimblend.experience.gametest;

import com.jesz.createdieselgenerators.CDGBlocks;
import com.jesz.createdieselgenerators.CDGDataComponents;
import com.jesz.createdieselgenerators.CDGFluids;
import com.jesz.createdieselgenerators.CDGItems;
import com.jesz.createdieselgenerators.content.canister.CanisterBlock;
import com.jesz.createdieselgenerators.content.canister.CanisterBlockEntity;
import com.jesz.createdieselgenerators.content.tools.lighter.LighterState;
import dimblend.experience.compat.cdg.PrimedCanisterEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.SimpleFluidContent;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

@PrefixGameTestTemplate(false)
public final class CdgIgnitionGameTests {
    private static final BlockPos MIDDLE = new BlockPos(1, 1, 1);

    private CdgIgnitionGameTests() {}

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience")
    public static void lastMillibucketLightsCampfireAndExtinguishesLighter(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(MIDDLE);
        helper.setBlock(MIDDLE, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false));
        var stack = lighter(1, LighterState.OPEN_IGNITED);
        var player = playerWith(helper, pos, stack);
        helper.assertTrue(stack.canPerformAction(ItemAbilities.FIRESTARTER_LIGHT), "lit lighter has igniter ability");
        stack.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit(pos)));
        helper.assertTrue(level.getBlockState(pos).getValue(CampfireBlock.LIT), "campfire lights through useOn");
        helper.assertTrue(stack.getCount() == 1 && stack.get(CDGDataComponents.LIGHTER_STATE) == LighterState.OPEN
                && stack.get(CDGDataComponents.FLUID_CONTENTS).isEmpty(), "last charge keeps an open, empty lighter");
        helper.assertTrue(!stack.canPerformAction(ItemAbilities.FIRESTARTER_LIGHT), "empty lighter loses igniter ability");
        helper.succeed();
    }

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience")
    public static void capacityCanisterPreservesRenderedStateAndScalesDirectFuse(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(MIDDLE);
        var state = placeFueledCanister(helper);
        var held = lighter(2, LighterState.CLOSED);
        var player = playerWith(helper, pos, held);
        state.useItemOn(held, level, player, InteractionHand.MAIN_HAND, hit(pos));
        helper.assertTrue(level.getBlockState(pos) == state && primedAt(helper).isEmpty(),
                "a closed lighter cannot prime a canister");
        held.set(CDGDataComponents.LIGHTER_STATE, LighterState.OPEN_IGNITED);
        state.useItemOn(held, level, player, InteractionHand.MAIN_HAND, hit(pos));
        var primed = primedAt(helper);
        helper.assertTrue(primed.size() == 1 && level.getBlockState(pos).isAir(), "the canister converts to one entity");
        var entity = primed.getFirst();
        helper.assertTrue(entity.getBlockState() == state && entity.getFuse() == 154 && entity.getOwner() == player,
                "7000 mB of gasoline preserves the block state, owner and 154-tick direct fuse");
        helper.assertTrue(held.get(CDGDataComponents.FLUID_CONTENTS).getAmount() == 1
                && held.get(CDGDataComponents.LIGHTER_STATE) == LighterState.OPEN_IGNITED, "direct ignition spends one mB");
        entity.discard();
        helper.succeed();
    }

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience")
    public static void chainIgnitionReadsCanisterBeforeBlockEntityRemoval(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(MIDDLE);
        var state = placeFueledCanister(helper);
        var explosion = new Explosion(level, null, pos.getX(), pos.getY(), pos.getZ(),
                4.0F, false, Explosion.BlockInteraction.DESTROY);
        state.onExplosionHit(level, pos, explosion, (stack, dropPos) -> helper.fail("a chain-primed canister dropped loot"));
        var primed = primedAt(helper);
        helper.assertTrue(primed.size() == 1 && level.getBlockEntity(pos) == null,
                "chain ignition should replace the filled block and its block entity");
        var entity = primed.getFirst();
        int fuse = entity.getFuse();
        helper.assertTrue(fuse >= 19 && fuse <= 56, "7.7 blast radius rescales TNT's 10–29 tick chain fuse");
        entity.discard();
        helper.succeed();
    }

    private static BlockState placeFueledCanister(GameTestHelper helper) {
        var pos = helper.absolutePos(MIDDLE);
        var state = CDGBlocks.CANISTER.get().defaultBlockState().setValue(CanisterBlock.FACING, Direction.EAST)
                .setValue(CanisterBlock.ENCHANTED, true);
        helper.setBlock(MIDDLE, state);
        var be = (CanisterBlockEntity) helper.getLevel().getBlockEntity(pos);
        be.setCapacityEnchantLevel(3);
        var tank = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, pos, null);
        helper.assertTrue(tank != null && tank.fill(new FluidStack(CDGFluids.GASOLINE.get(), 7000),
                IFluidHandler.FluidAction.EXECUTE) == 7000, "Capacity III must admit 7000 mB");
        return state;
    }

    private static List<PrimedCanisterEntity> primedAt(GameTestHelper helper) {
        return helper.getLevel().getEntitiesOfClass(PrimedCanisterEntity.class, new AABB(helper.absolutePos(MIDDLE)).inflate(1));
    }

    private static ItemStack lighter(int amount, LighterState state) {
        var stack = new ItemStack(CDGItems.LIGHTER.get());
        stack.set(CDGDataComponents.LIGHTER_STATE, state);
        stack.set(CDGDataComponents.FLUID_CONTENTS, SimpleFluidContent.copyOf(new FluidStack(CDGFluids.GASOLINE.get(), amount)));
        return stack;
    }

    private static ServerPlayer playerWith(GameTestHelper helper, BlockPos pos, ItemStack stack) {
        var player = GameTestPlayers.create(helper, GameType.SURVIVAL, Vec3.atCenterOf(pos));
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        return player;
    }

    private static BlockHitResult hit(BlockPos pos) {
        return new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
    }
}
