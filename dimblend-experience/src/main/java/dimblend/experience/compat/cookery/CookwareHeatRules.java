package dimblend.experience.compat.cookery;

import java.util.Set;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * Strict heat-source whitelist for Kaleidoscope Cookery cookware plus the steamer campfire.
 *
 * <p><b>铁锅 / 汤锅（Pot / Stockpot）：</b>five stoves with {@code lit=true} (never a smoldering
 * stove), Create's lit blaze burner ({@code create:blaze_burner} /
 * {@code createaddition:liquid_blaze_burner} whose {@code blaze} property is {@code fading},
 * {@code kindled} or {@code seething}), ONLY the plain vanilla campfire ({@code minecraft:campfire}
 * with {@code lit=true}; {@code minecraft:soul_campfire} is deliberately excluded), and our
 * {@code dimblend_experience:steamer_campfire} with {@code lit=true}. Twilight's fiery pot / fiery
 * stockpot stay exempt (same as Twilight's own HEAD mixin).</p>
 *
 * <p><b>茶壶（Teapot）：</b>five stoves with {@code lit=true} and the burning blaze burners above;
 * campfires (plain or soul) are not a teapot heat source.</p>
 *
 * <p><b>蒸笼（Steamer）：</b>only a lit {@code steamer_campfire} that still holds water
 * ({@code waterMb > 0}); the five stoves, blaze burners and plain campfires do NOT heat a steamer.</p>
 *
 * <p>Blaze burners are read without a compile-time Create dependency: their shared block-state
 * property is literally named {@code "blaze"} ({@code BlazeBurnerBlock.HEAT_LEVEL}, a Create
 * {@code EnumProperty<HeatLevel>} also used by Create Addition's liquid blaze burner). The
 * serialized {@code HeatLevel} names are {@code none}, {@code smouldering}, {@code fading},
 * {@code kindled} and {@code seething}; only the last three mean "burning with a blaze inside" and
 * {@code create:lit_blaze_burner} (flame without a blaze) is never listed.</p>
 *
 * <p>Pure core methods take block-id strings and booleans so unit tests need no block bootstrap;
 * the {@code BlockState}/{@code Level} overloads are thin runtime wrappers.</p>
 */
public final class CookwareHeatRules {

    public static final ResourceLocation STEAMER_CAMPFIRE_ID =
            ResourceLocation.fromNamespaceAndPath("dimblend_experience", "steamer_campfire");
    public static final String STEAMER_CAMPFIRE_ID_STRING = STEAMER_CAMPFIRE_ID.toString();

    public static final String CAMPFIRE_ID = "minecraft:campfire";
    /** Explicitly NOT a heat source and NOT converted (decision #3: plain vanilla campfire only). */
    public static final String SOUL_CAMPFIRE_ID = "minecraft:soul_campfire";
    public static final Set<String> CAMPFIRE_IDS = Set.of(CAMPFIRE_ID);

    /** Reuses the five stove ids that drive smoldering behavior. */
    public static final Set<ResourceLocation> STOVE_IDS = StoveSmolderProperty.STOVE_IDS;
    public static final Set<String> STOVE_ID_STRINGS = STOVE_IDS.stream()
            .map(ResourceLocation::toString)
            .collect(Collectors.toUnmodifiableSet());

    public static final String BLAZE_BURNER_ID = "create:blaze_burner";
    public static final String LIQUID_BLAZE_BURNER_ID = "createaddition:liquid_blaze_burner";
    public static final Set<String> BLAZE_BURNER_IDS = Set.of(BLAZE_BURNER_ID, LIQUID_BLAZE_BURNER_ID);
    /** Block-state property name of {@code BlazeBurnerBlock.HEAT_LEVEL} (property name {@code "blaze"}). */
    public static final String BLAZE_PROPERTY = "blaze";
    /** {@code HeatLevel} serialized names that are burning (excludes {@code none} / {@code smouldering}). */
    public static final Set<String> BLAZE_LIT_HEAT_VALUES = Set.of("fading", "kindled", "seething");

    public static final String FIERY_POT_ID = "kaleidoscope_twilight:fiery_pot";
    public static final String FIERY_STOCKPOT_ID = "kaleidoscope_twilight:fiery_stockpot";
    public static final Set<String> FIERY_POT_IDS = Set.of(FIERY_POT_ID, FIERY_STOCKPOT_ID);
    /** Twilight's fiery pot / fiery stockpot keep their self-sustaining heat (exempt). */
    public static final boolean TWILIGHT_FIERY_POT_EXEMPT = true;

    // ---------------------------------------------------------------- pure rules

    public static boolean isStove(String blockId) {
        return blockId != null && STOVE_ID_STRINGS.contains(blockId);
    }

    public static boolean isBlazeBurner(String blockId) {
        return blockId != null && BLAZE_BURNER_IDS.contains(blockId);
    }

    /** A blaze burner counts as a lit stove only while its {@code blaze} heat level is burning. */
    public static boolean isBlazeBurnerLit(String blockId, @Nullable String blazeValue) {
        return isBlazeBurner(blockId)
                && blazeValue != null
                && BLAZE_LIT_HEAT_VALUES.contains(blazeValue);
    }

    public static boolean isPlainCampfire(String blockId) {
        return blockId != null && CAMPFIRE_IDS.contains(blockId);
    }

    public static boolean isSteamerCampfire(String blockId) {
        return STEAMER_CAMPFIRE_ID_STRING.equals(blockId);
    }

    public static boolean isFieryPot(String blockId) {
        return TWILIGHT_FIERY_POT_EXEMPT && blockId != null && FIERY_POT_IDS.contains(blockId);
    }

    /** A stove only heats while {@code lit=true} and not smoldering. */
    public static boolean isStoveHeat(String blockId, boolean lit, boolean smoldering) {
        return isStove(blockId) && lit && !smoldering;
    }

    public static boolean isPlainCampfireHeat(String blockId, boolean lit) {
        return isPlainCampfire(blockId) && lit;
    }

    public static boolean isLitSteamerCampfire(String blockId, boolean lit, boolean smoldering) {
        return isSteamerCampfire(blockId) && lit && !smoldering;
    }

    /** Steamer campfire heats a steamer only when lit, not smoldering, and still has water. */
    public static boolean isSteamerCampfireHeated(String blockId, boolean lit, boolean smoldering, int waterMb) {
        return isLitSteamerCampfire(blockId, lit, smoldering) && waterMb > 0;
    }

    /**
     * Lit stove used by the single-ingredient gate and every cookware heat check: one of the five
     * stoves ({@code lit=true, smoldering=false}) or a burning blaze burner.
     */
    public static boolean isLitStove(String blockId, boolean lit, boolean smoldering, @Nullable String blazeValue) {
        return isStoveHeat(blockId, lit, smoldering) || isBlazeBurnerLit(blockId, blazeValue);
    }

    public static boolean isLitStove(String blockId, boolean lit, boolean smoldering) {
        return isLitStove(blockId, lit, smoldering, null);
    }

    public static boolean isHeatSourceForPot(
            String blockId, boolean lit, boolean smoldering, @Nullable String blazeValue) {
        return isStoveHeat(blockId, lit, smoldering)
                || isBlazeBurnerLit(blockId, blazeValue)
                || isPlainCampfireHeat(blockId, lit)
                || isLitSteamerCampfire(blockId, lit, smoldering);
    }

    public static boolean isHeatSourceForPot(String blockId, boolean lit, boolean smoldering) {
        return isHeatSourceForPot(blockId, lit, smoldering, null);
    }

    public static boolean isHeatSourceForStockpot(
            String blockId, boolean lit, boolean smoldering, @Nullable String blazeValue) {
        return isHeatSourceForPot(blockId, lit, smoldering, blazeValue);
    }

    public static boolean isHeatSourceForStockpot(String blockId, boolean lit, boolean smoldering) {
        return isHeatSourceForStockpot(blockId, lit, smoldering, null);
    }

    public static boolean isHeatSourceForTeapot(
            String blockId, boolean lit, boolean smoldering, @Nullable String blazeValue) {
        return isLitStove(blockId, lit, smoldering, blazeValue);
    }

    public static boolean isHeatSourceForTeapot(String blockId, boolean lit, boolean smoldering) {
        return isHeatSourceForTeapot(blockId, lit, smoldering, null);
    }

    /** Steamers only accept a lit, non-smoldering steamer campfire with water (never blaze burners). */
    public static boolean isHeatSourceForSteamer(String blockId, boolean lit, boolean smoldering, int waterMb) {
        return isSteamerCampfireHeated(blockId, lit, smoldering, waterMb);
    }

    /** Stove-only heat flag used by the non-stove single-ingredient restriction. */
    public static boolean isStoveHeatForSingleIngredient(
            String blockId, boolean lit, boolean smoldering, @Nullable String blazeValue) {
        return isLitStove(blockId, lit, smoldering, blazeValue);
    }

    public static boolean isStoveHeatForSingleIngredient(String blockId, boolean lit, boolean smoldering) {
        return isStoveHeatForSingleIngredient(blockId, lit, smoldering, null);
    }

    // ---------------------------------------------------------------- runtime wrappers

    public static String blockId(BlockState state) {
        if (state == null) {
            return "";
        }
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
    }

    private static boolean lit(BlockState state) {
        return state != null
                && state.hasProperty(BlockStateProperties.LIT)
                && state.getValue(BlockStateProperties.LIT);
    }

    private static boolean smoldering(BlockState state) {
        return state != null
                && state.hasProperty(StoveSmolderProperty.SMOLDERING)
                && state.getValue(StoveSmolderProperty.SMOLDERING);
    }

    /**
     * Reads the {@code "blaze"} block-state property (Create {@code BlazeBurnerBlock.HEAT_LEVEL} /
     * Create Addition liquid blaze burner) as its serialized enum name
     * ({@code none}/{@code smouldering}/{@code fading}/{@code kindled}/{@code seething}), or
     * {@code null} for any other block. String-only so there is no compile-time Create dependency.
     */
    @Nullable
    public static String blazeValue(BlockState state) {
        if (state == null || !isBlazeBurner(blockId(state))) {
            return null;
        }
        for (Property<?> property : state.getProperties()) {
            if (BLAZE_PROPERTY.equals(property.getName())) {
                return serializedName(state, property);
            }
        }
        return null;
    }

    private static <T extends Comparable<T>> String serializedName(BlockState state, Property<T> property) {
        T value = state.getValue(property);
        if (value instanceof StringRepresentable representable) {
            return representable.getSerializedName();
        }
        return value == null ? null : value.toString();
    }

    public static boolean isStove(BlockState state) {
        return state != null && isStove(blockId(state));
    }

    public static boolean isBlazeBurner(BlockState state) {
        return state != null && isBlazeBurner(blockId(state));
    }

    public static boolean isPlainCampfire(BlockState state) {
        return state != null && isPlainCampfire(blockId(state));
    }

    public static boolean isLitStove(BlockState state) {
        return state != null
                && isLitStove(blockId(state), lit(state), smoldering(state), blazeValue(state));
    }

    public static boolean isLitSteamerCampfire(BlockState state) {
        return state != null && isLitSteamerCampfire(blockId(state), lit(state), smoldering(state));
    }

    public static boolean isSteamerCampfireHeated(BlockState state, int waterMb) {
        return state != null && isSteamerCampfireHeated(blockId(state), lit(state), smoldering(state), waterMb);
    }

    public static boolean isFieryPotBlock(BlockState state) {
        return state != null && isFieryPot(blockId(state));
    }

    public static boolean hasHeatForPot(Level level, BlockPos pos) {
        return isHeatSourceForPot(level.getBlockState(pos.below()));
    }

    public static boolean hasHeatForStockpot(Level level, BlockPos pos) {
        return isHeatSourceForStockpot(level.getBlockState(pos.below()));
    }

    public static boolean hasHeatForTeapot(Level level, BlockPos pos) {
        return isHeatSourceForTeapot(level.getBlockState(pos.below()));
    }

    public static boolean hasHeatForSteamer(Level level, BlockPos pos) {
        BlockPos belowPos = pos.below();
        BlockState below = level.getBlockState(belowPos);
        if (!isLitSteamerCampfire(below)) {
            return false;
        }
        return readSteamerWater(level, belowPos) > 0;
    }

    public static boolean isHeatSourceForPot(BlockState below) {
        return below != null
                && isHeatSourceForPot(blockId(below), lit(below), smoldering(below), blazeValue(below));
    }

    public static boolean isHeatSourceForStockpot(BlockState below) {
        return below != null
                && isHeatSourceForStockpot(blockId(below), lit(below), smoldering(below), blazeValue(below));
    }

    public static boolean isHeatSourceForTeapot(BlockState below) {
        return below != null
                && isHeatSourceForTeapot(blockId(below), lit(below), smoldering(below), blazeValue(below));
    }

    public static int readSteamerWater(Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof SteamerCampfireBlockEntity steamer
                ? steamer.getWaterMb()
                : 0;
    }

    private CookwareHeatRules() {
    }
}