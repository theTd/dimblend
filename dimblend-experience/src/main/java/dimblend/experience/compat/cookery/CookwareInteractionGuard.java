package dimblend.experience.compat.cookery;

import dimblend.experience.DimBlend;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * Dual-side {@code PlayerInteractEvent.RightClickBlock} guard that runs at HIGHEST priority, i.e.
 * before NeoForge's {@code ServerPlayerGameMode}/{@code MultiPlayerGameMode#useItemOn} decides
 * between {@code BlockState#useItemOn} and {@code ItemStack#useOn}.
 *
 * <p>Why an event is required: with NeoForge 21.1.249, sneaking while holding any item sets
 * {@code flag1=true} and skips {@code BlockState#useItemOn} completely — held food gets eaten by
 * {@code ItemStack#useOn}/{@code use} and cookery's block-level guards never run.</p>
 *
 * <ul>
 *   <li><b>Lidded cookery steamer</b>: everything except sneak + empty hand toggling the lid is
 *       cancelled with {@link InteractionResult#CONSUME} (no food insert/take, no item use, no
 *       block placement) on both hands.</li>
 *   <li><b>Plain campfire + cookery stockpot (not sneaking)</b>: converts the campfire in place
 *       into the steamer campfire stove via {@link SteamerCampfireConversion#tryConvertAt}, then
 *       consumes the click (and one stockpot server-side unless the player has infinite
 *       materials) so vanilla never places a separate stockpot block beside it.</li>
 *   <li><b>Steamer campfire + water container</b>: even while sneaking, a recognized portable
 *       water container is poured via {@link SteamerCampfireWater#tryFill} and the click consumed
 *       with {@link InteractionResult#sidedSuccess(boolean)}. Non-water items (including sneaking
 *       with the cookery steamer block) are never intercepted, so placing a steamer on top still
 *       works.</li>
 *   <li><b>Pot / stockpot + already holding an ingredient (not stove-heated)</b>: a held second
 *       ingredient type is rejected directly at the event stage with the actionbar「热量不够」and
 *       {@link InteractionResult#CONSUME} — for main and off hand, sneaking or not (cookery's
 *       {@code useItemOn} skips the off hand, and NeoForge skips block use while sneaking, which
 *       otherwise lets the food be eaten or a food block like cake be placed beside the pot).
 *       Empty-hand take, take containers, oil / oil pot, soup base, stockpot lid, kitchen shovel,
 *       the same ingredient and plain non-food block sneak placement stay untouched.</li>
 *   <li><b>Pot / stockpot + sneaking non-block food</b>: when not rejected above, the event is
 *       not cancelled; instead {@code useBlock} is forced to {@link TriState#TRUE} so cookery's
 *       normal {@code PotBlock#useItemOn} path (including the single-ingredient restriction) runs
 *       instead of vanilla eating the food. Non-food BlockItems are never forced, so sneak block
 *       placement (cobblestone, torch, …) stays intact.</li>
 * </ul>
 */
@EventBusSubscriber(modid = DimBlend.MODID)
public final class CookwareInteractionGuard {

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        Level level = event.getLevel();
        BlockPos pos = event.getPos();
        InteractionHand hand = event.getHand();
        ItemStack held = event.getItemStack();
        BlockState state = level.getBlockState(pos);
        String blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();

        if (SteamerInteractionRules.shouldCancelLiddedInteraction(
                blockId, CookwareInteractionGuard.hasLid(state),
                player.isSecondaryUseActive(), held.isEmpty())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.CONSUME);
            return;
        }

        String heldItemId = BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
        if (SteamerCampfireRules.shouldConvertCampfireWithStockpot(
                blockId, heldItemId, player.isSecondaryUseActive())) {
            if (!level.isClientSide) {
                boolean converted = SteamerCampfireConversion.tryConvertAt(level, pos);
                if (converted && !player.hasInfiniteMaterials()) {
                    held.shrink(1);
                }
            }
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
            return;
        }

        if (SteamerInteractionRules.shouldInterceptWaterFill(
                blockId, SteamerCampfireWater.isRecognizedWaterContainer(held))) {
            ItemInteractionResult result = SteamerCampfireWater.tryFill(state, level, pos, player, hand);
            if (result != null) {
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
            }
            return;
        }

        if (CookwareSingleIngredientRules.isPotOrStockpotBlockId(blockId)
                && level.getBlockEntity(pos) instanceof CookwareSingleIngredientAccess access
                && CookwareSingleIngredientGate.shouldRejectPotRightClick(
                        level, pos, state, access.dimblend$getStatusForRule(),
                        access.dimblend$getInputsForRule(), held)) {
            if (!level.isClientSide) {
                CookwareSingleIngredientGate.notifyInsufficientHeat(player);
            }
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.CONSUME);
            return;
        }

        if (SteamerInteractionRules.shouldForcePotBlockUseForSneakingFood(
                blockId,
                player.isSecondaryUseActive(),
                held.isEmpty(),
                held.getItem() instanceof BlockItem,
                held.has(DataComponents.FOOD))) {
            event.setUseBlock(TriState.TRUE);
        }
    }

    private static boolean hasLid(BlockState state) {
        for (Map.Entry<Property<?>, Comparable<?>> entry : state.getValues().entrySet()) {
            if (SteamerInteractionRules.HAS_LID_PROPERTY.equals(entry.getKey().getName())) {
                return Boolean.TRUE.equals(entry.getValue());
            }
        }
        return false;
    }

    private CookwareInteractionGuard() {
    }
}