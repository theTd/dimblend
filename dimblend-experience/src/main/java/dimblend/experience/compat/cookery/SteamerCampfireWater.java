package dimblend.experience.compat.cookery;

import dimblend.experience.compat.dirtywater.DirtyWaterCompat;
import dimblend.experience.compat.yat.WaterItemPurity;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandlerItem;

/**
 * Right-click water filling for {@link SteamerCampfireBlock}: water bucket (1000 mB), water bottle
 * (250 mB), YAT water bowls (250 mB), dimblend hot kettles (750 / 250 mB, purified), and any
 * generic {@code Capabilities.FluidHandler.ITEM} container holding water. This is the ONLY way to
 * add water (no block fluid capability / pipe / tap auto-fill).
 *
 * <p>Recognition ({@link #isRecognizedWaterContainer(ItemStack)}) is side-effect free: generic
 * containers are only probed with {@code SIMULATE} drains on a single-item copy (first un-targeted
 * {@code drain(int)}, then targeted {@code drain(FluidStack)} per water tank for multi-tank
 * containers whose slot 0 holds another fluid). A real {@code EXECUTE} drain happens only in
 * {@link #tryFill} on the server, after purity and strict whole-amount space validation passed, and
 * then exactly once via {@link SteamerCampfireGenericFill#attempt}. Successful drains are judged by
 * {@link SteamerCampfireGenericFill.Result#executed()} rather than by a non-empty remainder:
 * consumable single-item containers (e.g. {@code FluidHandlerItemStack.Consumable}) empty to
 * nothing, so in survival exactly one held item is consumed ({@code held.shrink(1)}: stacks 3 → 2,
 * single item 1 → empty) while the tank still receives the water; creative mode keeps the held
 * item unchanged.</p>
 *
 * <p>Dirty water ({@code purity < MIN_WATER_PURITY}) is rejected with an actionbar message and
 * never consumes the container. The strict full-amount space gate of
 * {@link SteamerCampfireRules#decideFill(int, int, int)} also rejects without consuming the
 * container whenever the tank cannot fit the whole amount (e.g. a 1000 mB bucket while
 * {@code waterMb > 500}, or a 2000 mB container on an empty 1500 mB tank); that rejection is
 * silent ({@code CONSUME}-like result), never spilling water on the ground. No new translation
 * key is introduced for it.</p>
 */
public final class SteamerCampfireWater {

    private record ExplicitFill(ItemStack emptyContainer, int amountMb, int purity, boolean dropDirt) {
    }

    private sealed interface Offer permits ExplicitOffer, GenericOffer {
    }

    private record ExplicitOffer(ExplicitFill fill) implements Offer {
    }

    private record GenericOffer(
            ItemStack singleStack,
            IFluidHandlerItem handler,
            SteamerCampfireGenericFill.Probe probe,
            int purity) implements Offer {
    }

    @Nullable
    private static Offer probeOffer(ItemStack held) {
        if (held == null || held.isEmpty()) {
            return null;
        }
        if (held.is(Items.WATER_BUCKET)) {
            int purity = resolvePurity(held, new FluidStack(Fluids.WATER, SteamerCampfireRules.WATER_BUCKET_MB),
                    TeapotWaterBoilingRules.PURITY_RAW);
            return new ExplicitOffer(new ExplicitFill(
                    new ItemStack(Items.BUCKET), SteamerCampfireRules.WATER_BUCKET_MB, purity, false));
        }
        if (held.is(Items.POTION)) {
            PotionContents contents = held.get(DataComponents.POTION_CONTENTS);
            if (contents == null || !contents.is(Potions.WATER)) {
                return null;
            }
            int purity = resolvePurity(held, new FluidStack(Fluids.WATER, SteamerCampfireRules.POTION_MB),
                    TeapotWaterBoilingRules.PURITY_RAW);
            return new ExplicitOffer(new ExplicitFill(
                    new ItemStack(Items.GLASS_BOTTLE), SteamerCampfireRules.POTION_MB, purity, false));
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(held.getItem());
        String itemId = id.toString();
        if (SteamerCampfireRules.YAT_TERRACOTTA_WATER_BOWL_ID.equals(itemId)) {
            Item emptyItem = BuiltInRegistries.ITEM.get(ResourceLocation.parse(SteamerCampfireRules.YAT_TERRACOTTA_BOWL_ID));
            if (emptyItem == Items.AIR) {
                return null;
            }
            int purity = resolvePurity(held, new FluidStack(Fluids.WATER, SteamerCampfireRules.YAT_BOWL_MB),
                    TeapotWaterBoilingRules.PURITY_RAW);
            return new ExplicitOffer(new ExplicitFill(
                    new ItemStack(emptyItem), SteamerCampfireRules.YAT_BOWL_MB, purity, false));
        }
        if (SteamerCampfireRules.YAT_WOODEN_WATER_BOWL_ID.equals(itemId)) {
            int purity = resolvePurity(held, new FluidStack(Fluids.WATER, SteamerCampfireRules.YAT_BOWL_MB),
                    TeapotWaterBoilingRules.PURITY_RAW);
            return new ExplicitOffer(new ExplicitFill(
                    new ItemStack(Items.BOWL), SteamerCampfireRules.YAT_BOWL_MB, purity, false));
        }
        if (SteamerCampfireRules.HOT_KETTLE_ID.equals(itemId)) {
            ItemStack teapot = HotKettleBlocks.teapotStack();
            if (teapot.isEmpty()) {
                return null;
            }
            return new ExplicitOffer(new ExplicitFill(teapot.copy(), SteamerCampfireRules.HOT_KETTLE_MB,
                    TeapotWaterBoilingRules.PURITY_PURIFIED, false));
        }
        if (SteamerCampfireRules.MUDDY_HOT_KETTLE_ID.equals(itemId)) {
            ItemStack teapot = HotKettleBlocks.teapotStack();
            if (teapot.isEmpty()) {
                return null;
            }
            return new ExplicitOffer(new ExplicitFill(teapot.copy(), SteamerCampfireRules.MUDDY_HOT_KETTLE_MB,
                    TeapotWaterBoilingRules.PURITY_PURIFIED, true));
        }
        return probeGenericOffer(held);
    }

    /** Whether {@code held} is one of the supported portable water containers (simulate-only probe). */
    public static boolean isRecognizedWaterContainer(ItemStack held) {
        return probeOffer(held) != null;
    }

    @Nullable
    private static GenericOffer probeGenericOffer(ItemStack held) {
        if (held.getCount() <= 0) {
            return null;
        }
        // Probe a single-item copy: stacked containers must consume exactly one item via
        // ItemUtils.createFilledResult, and a misbehaving handler can be abandoned before the
        // player's real stack is touched.
        ItemStack single = held.copyWithCount(1);
        IFluidHandlerItem handler = single.getCapability(Capabilities.FluidHandler.ITEM);
        if (handler == null) {
            return null;
        }
        SteamerCampfireGenericFill.Probe probe = SteamerCampfireGenericFill.probe(handler);
        if (probe == null) {
            return null;
        }
        int purity = resolveGenericPurity(single, probe.simulated(), handler.getTanks());
        return new GenericOffer(single, handler, probe, purity);
    }

    /**
     * Purity of a generic water container, read from the SAME {@code simulated} stack that will be
     * drained. Component purity ({@code custom_data "Purity"}) carried by that stack is
     * authoritative; only a single-tank handler without component purity falls back to the
     * original single-item-stack YAT purity. Untagged multi-tank water never borrows tank 0's or
     * the item's purity for another tank's drain (it defaults to dirty with YAT present, clean
     * without YAT, matching the rest of the water compatibility layer).
     */
    static int resolveGenericPurity(ItemStack singleStack, FluidStack simulated, int tankCount) {
        int componentPurity = SteamerCampfireGenericFill.componentPurity(simulated);
        if (componentPurity != SteamerCampfireGenericFill.NO_COMPONENT_PURITY) {
            return TeapotWaterBoilingRules.clampWaterPurity(componentPurity);
        }
        if (tankCount == 1) {
            return resolvePurity(singleStack, simulated, TeapotWaterBoilingRules.PURITY_RAW);
        }
        return DirtyWaterCompat.purityAvailable()
                ? TeapotWaterBoilingRules.PURITY_DIRTY
                : TeapotWaterBoilingRules.clampWaterPurity(TeapotWaterBoilingRules.PURITY_RAW);
    }

    /**
     * Testable generic-container pipeline: one simulate probe, purity from that same simulated
     * stack, validation, and (only when {@code allowExecute} and accepted) exactly one exact-match
     * {@code EXECUTE} drain. Used by {@link #tryFill}; unit tests drive it with a fake
     * {@code IFluidHandlerItem}.
     */
    static SteamerCampfireGenericFill.Result attemptGenericFill(
            IFluidHandlerItem handler, ItemStack singleStack, int currentWaterMb, boolean allowExecute) {
        SteamerCampfireGenericFill.Probe probe = SteamerCampfireGenericFill.probe(handler);
        if (probe == null) {
            return new SteamerCampfireGenericFill.Result(
                    SteamerCampfireGenericFill.Outcome.NOT_WATER, 0, false, ItemStack.EMPTY);
        }
        int purity = resolveGenericPurity(singleStack, probe.simulated(), handler.getTanks());
        return SteamerCampfireGenericFill.attempt(handler, probe, currentWaterMb, purity, allowExecute);
    }

    /**
     * Resolves water purity of a container. Without YAT, all water is treated as clean (returns the
     * fallback). With YAT, untagged water defaults to dirty (0), matching the teapot convention.
     */
    public static int resolvePurity(ItemStack held, FluidStack fluid, int fallbackWithoutYat) {
        if (!DirtyWaterCompat.purityAvailable()) {
            return TeapotWaterBoilingRules.clampWaterPurity(fallbackWithoutYat);
        }
        int itemPurity = WaterItemPurity.read(held);
        if (itemPurity >= 0) {
            return TeapotWaterBoilingRules.clampWaterPurity(itemPurity);
        }
        int inputPurity = TeapotWaterPurityBridge.extractInputWaterPurity(held);
        if (inputPurity >= 0) {
            return TeapotWaterBoilingRules.clampWaterPurity(inputPurity);
        }
        int stackOrFluid = TeapotWaterPurityBridge.extractWaterPurityFromStackOrFluid(held, fluid);
        if (stackOrFluid >= 0) {
            return TeapotWaterBoilingRules.clampWaterPurity(stackOrFluid);
        }
        int fluidPurity = TeapotWaterPurityBridge.extractFluidPurity(fluid);
        if (fluidPurity >= 0) {
            return TeapotWaterBoilingRules.clampWaterPurity(fluidPurity);
        }
        return TeapotWaterBoilingRules.PURITY_DIRTY;
    }

    /**
     * Attempts to pour the held container into the stove's tank. Returns {@code null} when the held
     * item is not a supported water container (so other interactions may proceed).
     */
    @Nullable
    public static ItemInteractionResult tryFill(
            BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        Offer offer = probeOffer(held);
        if (offer == null) {
            return null;
        }
        if (!(level.getBlockEntity(pos) instanceof SteamerCampfireBlockEntity be)) {
            return null;
        }

        if (offer instanceof GenericOffer generic) {
            SteamerCampfireGenericFill.Result result = SteamerCampfireGenericFill.attempt(
                    generic.handler(), generic.probe(), be.getWaterMb(), generic.purity(), !level.isClientSide);
            if (result.outcome() == SteamerCampfireGenericFill.Outcome.REJECT_DIRTY) {
                if (!level.isClientSide) {
                    player.displayClientMessage(Component.translatable(SteamerCampfireRules.KEY_TOO_DIRTY), true);
                }
                return ItemInteractionResult.sidedSuccess(level.isClientSide);
            }
            if (!result.accepted()) {
                return ItemInteractionResult.sidedSuccess(level.isClientSide);
            }
            if (level.isClientSide) {
                return ItemInteractionResult.sidedSuccess(true);
            }
            if (!result.executed()) {
                return ItemInteractionResult.sidedSuccess(false);
            }
            // R3 Blocking #2: executed success may legitimately come with no remainder item
            // (consumable containers such as FluidHandlerItemStack.Consumable empty to nothing).
            ItemStack resultContainer = result.remainder();
            if (!resultContainer.isEmpty() && ItemStack.isSameItemSameComponents(resultContainer, held)) {
                return ItemInteractionResult.sidedSuccess(false);
            }
            return applyAcceptedFill(
                    level, pos, player, hand, held, be, result.amountMb(), resultContainer, false);
        }

        ExplicitFill container = ((ExplicitOffer) offer).fill();
        SteamerCampfireRules.FillDecision decision = SteamerCampfireRules.decideFill(
                be.getWaterMb(), container.amountMb(), container.purity());
        if (decision == SteamerCampfireRules.FillDecision.REJECT_DIRTY) {
            if (!level.isClientSide) {
                player.displayClientMessage(Component.translatable(SteamerCampfireRules.KEY_TOO_DIRTY), true);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (decision != SteamerCampfireRules.FillDecision.ACCEPT) {
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (level.isClientSide) {
            return ItemInteractionResult.sidedSuccess(true);
        }
        return applyAcceptedFill(
                level, pos, player, hand, held, be, container.amountMb(), container.emptyContainer(),
                container.dropDirt());
    }

    private static ItemInteractionResult applyAcceptedFill(
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            ItemStack held,
            SteamerCampfireBlockEntity be,
            int amountMb,
            ItemStack emptyContainer,
            boolean dropDirt) {
        int added = be.addWater(amountMb);
        if (added > 0) {
            if (!player.isCreative()) {
                if (dropDirt) {
                    player.drop(new ItemStack(Items.DIRT, 1), false);
                }
                if (emptyContainer.isEmpty()) {
                    // Consumable container drained to nothing: consume exactly one held item
                    // (single item 1 → empty; stacks shrink by one, e.g. 3 → 2) and still fill.
                    consumeHeldItemForEmptyRemainder(held);
                    if (held.isEmpty()) {
                        player.setItemInHand(hand, ItemStack.EMPTY);
                    }
                } else {
                    player.setItemInHand(hand, ItemUtils.createFilledResult(held, player, emptyContainer, true));
                }
            }
            level.playSound(null, pos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 1.0F, 1.0F);
        }
        return ItemInteractionResult.sidedSuccess(false);
    }

    /**
     * Consumes exactly one item from {@code held} when a successful drain returned no container
     * item (e.g. {@code FluidHandlerItemStack.Consumable} reduced its single-item container to
     * zero): a stack shrinks by one (3 → 2) and a single item becomes empty (1 → 0).
     */
    static ItemStack consumeHeldItemForEmptyRemainder(ItemStack held) {
        held.shrink(1);
        return held;
    }

    private SteamerCampfireWater() {
    }
}