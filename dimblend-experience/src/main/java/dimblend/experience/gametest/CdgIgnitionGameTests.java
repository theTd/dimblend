package dimblend.experience.gametest;

import com.jesz.createdieselgenerators.CDGBlocks;
import com.jesz.createdieselgenerators.CDGDataComponents;
import com.jesz.createdieselgenerators.CDGFluids;
import com.jesz.createdieselgenerators.CDGItems;
import com.jesz.createdieselgenerators.content.canister.CanisterBlock;
import com.jesz.createdieselgenerators.content.canister.CanisterBlockEntity;
import com.jesz.createdieselgenerators.content.tools.lighter.LighterState;
import dimblend.experience.compat.cdg.ExplosiveCanisters;
import dimblend.experience.compat.cdg.LighterSkinRecipe;
import dimblend.experience.compat.cdg.PrimedCanisterEntity;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.CraftingInput;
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
import net.neoforged.neoforge.network.connection.ConnectionType;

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
        helper.assertTrue(entity.getBlockState() == state && entity.getFuse() == 308 && entity.getOwner() == player,
                "7000 mB of gasoline preserves the block state, owner and 308-tick direct fuse");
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
        helper.assertTrue(fuse >= 38 && fuse <= 112, "15.4 blast radius rescales TNT's 10–29 tick chain fuse");
        entity.discard();
        helper.succeed();
    }

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience")
    public static void savedCanisterKeepsLargeRadiusAndClampsAt32(GameTestHelper helper) {
        var entity = ExplosiveCanisters.PRIMED_CANISTER.get().create(helper.getLevel());
        var tag = entity.saveWithoutId(new CompoundTag());
        tag.putFloat("ExplosionRadius", 19.8F);
        entity.load(tag);
        helper.assertTrue(entity.saveWithoutId(new CompoundTag()).getFloat("ExplosionRadius") == 19.8F,
                "an upgraded canister keeps its full radius when loaded");
        tag.putFloat("ExplosionRadius", 44.0F);
        entity.load(tag);
        helper.assertTrue(entity.saveWithoutId(new CompoundTag()).getFloat("ExplosionRadius") == 32.0F,
                "loaded canisters use the same 32-block cap as ignition");
        helper.succeed();
    }

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience")
    public static void craftedLighterSkinPreservesCdgComponents(GameTestHelper helper) {
        var level = helper.getLevel();
        var willows = (LighterSkinRecipe) level.getRecipeManager()
                .byKey(ResourceLocation.fromNamespaceAndPath("dimblend_experience", "lighter_skin/willows"))
                .orElseThrow().value();
        var oakInput = CraftingInput.of(2, 1, List.of(new ItemStack(Items.OAK_SAPLING), lighter(250, LighterState.CLOSED)));
        helper.assertTrue(willows.matches(oakInput, level), "the willows recipe resolves #minecraft:saplings for an oak sapling");
        var cherryInput = CraftingInput.of(2, 1, List.of(new ItemStack(Items.CHERRY_SAPLING), lighter(250, LighterState.CLOSED)));
        helper.assertTrue(willows.matches(cherryInput, level), "the willows recipe resolves #minecraft:saplings for a cherry sapling");
        var recipeId = ResourceLocation.fromNamespaceAndPath("dimblend_experience", "lighter_skin/fire");
        var recipe = (LighterSkinRecipe) level.getRecipeManager().byKey(recipeId).orElseThrow().value();
        var stack = lighter(250, LighterState.OPEN_IGNITED);
        var capacity = ResourceKey.create(Registries.ENCHANTMENT, ResourceLocation.fromNamespaceAndPath("create", "capacity"));
        stack.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(capacity), 3);
        stack.set(LighterSkinRecipe.LIGHTER_SKIN, "glass");
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Sussy"));

        var input = CraftingInput.of(2, 1, List.of(new ItemStack(Items.BLAZE_POWDER), stack));
        helper.assertTrue(recipe.matches(input, level), "the shapeless recipe accepts a fueled, renamed, skinned lighter");
        var crafted = recipe.assemble(input, level.registryAccess());
        var preview = recipe.getResultItem(level.registryAccess());
        helper.assertTrue(crafted.is(CDGItems.LIGHTER.get()) && crafted.getCount() == 1
                && "fire".equals(crafted.get(LighterSkinRecipe.LIGHTER_SKIN))
                && !crafted.has(DataComponents.CUSTOM_NAME)
                && crafted.getHoverName().equals(preview.getHoverName())
                && "fire".equals(preview.get(LighterSkinRecipe.LIGHTER_SKIN)), "preview and crafted lighter share the new skin and name");
        helper.assertTrue(crafted.get(CDGDataComponents.FLUID_CONTENTS).equals(stack.get(CDGDataComponents.FLUID_CONTENTS))
                && crafted.get(CDGDataComponents.LIGHTER_STATE) == LighterState.OPEN_IGNITED
                && crafted.getEnchantments().equals(stack.getEnchantments()), "crafting preserves fuel, flame state and Capacity");
        var codec = recipe.getSerializer().streamCodec();
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess(), ConnectionType.NEOFORGE);
        try {
            codec.encode(buffer, recipe);
            var synced = codec.decode(buffer);
            helper.assertTrue(ItemStack.matches(preview, synced.getResultItem(level.registryAccess())),
                    "the recipe synced to clients preserves the skinned output preview");
        } finally {
            buffer.release();
        }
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
