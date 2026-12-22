package dimblend.experience.compat.cookery;

import java.util.Set;

/**
 * Pure interaction rules for Kaleidoscope Cookery's steamer block, fixing cookery 1.4.1's
 * lidded-steamer leak where {@code SteamerBlock#useItemOn} lets players insert or take food
 * while the lid ({@code HAS_LID=true}) is closed.
 *
 * <p>Vanilla {@code SteamerBlock#useItemOn} only reserves one interaction for a lidded steamer:
 * sneaking with an empty hand toggles the lid. Everything else (empty-hand take, food insert,
 * steamer stacking) falls through to {@code ISteamer#placeFood} / {@code ISteamer#takeFood},
 * neither of which checks {@code HAS_LID}. This class decides which interactions stay untouched
 * and which must be consumed.</p>
 */
public final class SteamerInteractionRules {

    /** Name of the cookery {@code SteamerBlock.HAS_LID} boolean property. */
    public static final String HAS_LID_PROPERTY = "has_lid";
    /** Registry id of cookery's steamer block. */
    public static final String COOKERY_STEAMER_BLOCK_ID = "kaleidoscope_cookery:steamer";
    /** Pot / stockpot blocks whose sneaking + non-block-food click must not eat the food instead. */
    public static final Set<String> POT_BLOCK_IDS = Set.of(
            "kaleidoscope_cookery:pot",
            "kaleidoscope_cookery:stockpot",
            "kaleidoscope_twilight:fiery_pot",
            "kaleidoscope_twilight:fiery_stockpot");

    public enum Action {
        /** Let vanilla {@code SteamerBlock#useItemOn} run unchanged. */
        PASS_TO_VANILLA,
        /**
         * Consume the interaction without side effects. The mixin returns
         * {@code ItemInteractionResult.CONSUME}: unlike {@code FAIL}, a consuming result stops
         * {@code ServerPlayerGameMode#useItemOn} / {@code MultiPlayerGameMode#useItemOn} from
         * falling through to {@code ItemStack#useOn}, so held food is not eaten and held block
         * items (including another steamer) are not placed beside the steamer.
         */
        BLOCK
    }

    /**
     * Decides what to do with an item-on-steamer interaction.
     *
     * @param hasLid              current {@code HAS_LID} state of the steamer block
     * @param secondaryUseActive  {@code player.isSecondaryUseActive()} (sneaking)
     * @param handEmpty           whether the interacting hand holds an empty stack
     */
    public static Action decide(boolean hasLid, boolean secondaryUseActive, boolean handEmpty) {
        if (!hasLid) {
            return Action.PASS_TO_VANILLA;
        }
        if (secondaryUseActive && handEmpty) {
            // Vanilla lid toggle (L194-197 of cookery 1.4.1 SteamerBlock): sneaking + empty hand.
            return Action.PASS_TO_VANILLA;
        }
        return Action.BLOCK;
    }

    public static boolean blocksInteraction(boolean hasLid, boolean secondaryUseActive, boolean handEmpty) {
        return decide(hasLid, secondaryUseActive, handEmpty) == Action.BLOCK;
    }

    public static boolean isSteamerBlockId(String blockId) {
        return COOKERY_STEAMER_BLOCK_ID.equals(blockId);
    }

    public static boolean isPotBlockId(String blockId) {
        return blockId != null && POT_BLOCK_IDS.contains(blockId);
    }

    /**
     * Event-stage lidded steamer lock ({@code PlayerInteractEvent.RightClickBlock}): only the
     * vanilla sneak + empty-hand lid toggle passes; everything else is cancelled with CONSUME
     * before either {@code BlockState#useItemOn} or {@code ItemStack#useOn} can run on either side.
     */
    public static boolean shouldCancelLiddedInteraction(
            String blockId, boolean hasLid, boolean secondaryUseActive, boolean handEmpty) {
        return isSteamerBlockId(blockId) && blocksInteraction(hasLid, secondaryUseActive, handEmpty);
    }

    /**
     * Whether a right-click on {@code blockId} with a recognized water container must be handled
     * directly at the event stage (also while sneaking, where NeoForge would skip block use).
     */
    public static boolean shouldInterceptWaterFill(String blockId, boolean recognizedWaterContainer) {
        return recognizedWaterContainer && SteamerCampfireRules.BLOCK_ID_STRING.equals(blockId);
    }

    /**
     * Whether sneaking with a non-block edible item on a pot/stockpot must force cookery's block
     * interaction to run ({@code event.setUseBlock(TriState.TRUE)}): vanilla would otherwise skip
     * {@code PotBlock#useItemOn} and let {@code ItemStack#useOn}/{@code use} eat the food. Block
     * items (including cake) are excluded so normal sneak block placement is never intercepted.
     */
    public static boolean shouldForcePotBlockUseForSneakingFood(
            String blockId,
            boolean secondaryUseActive,
            boolean handEmpty,
            boolean blockItem,
            boolean edible) {
        return isPotBlockId(blockId)
                && secondaryUseActive
                && !handEmpty
                && !blockItem
                && edible;
    }

    private SteamerInteractionRules() {
    }
}