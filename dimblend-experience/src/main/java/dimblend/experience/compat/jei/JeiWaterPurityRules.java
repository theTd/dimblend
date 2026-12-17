package dimblend.experience.compat.jei;

import dimblend.experience.DimBlend;
import dimblend.experience.compat.cookery.HotKettleBlocks;
import dimblend.experience.compat.cookery.TeapotWaterBoilingRules;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * Pure rules for JEI water purity display and the three JEI-only teapot water boiling entries.
 *
 * <p><b>Colors / names</b>: exact match with YetAnotherThirst 1.5.2 water bottles
 * ({@code WaterPurity.purityComponent} colors {@code 11028517 / 7957617 / 6128285 / 2208255},
 * i.e. {@code #A84825 / #796C71 / #5D829D / #21B1FF} for purity {@code 0..3}). Names are our own
 * lang keys whose zh_cn / en_us text is identical to the batch-1217 water-bottle override
 * (肮脏/生水/泉水/纯净, Dirty/Raw/Spring/Purified).</p>
 *
 * <p><b>Explicit-only</b>: only {@code minecraft:water} stacks carrying {@code minecraft:custom_data}
 * with an explicit {@code Purity} int in {@code 0..3} are decorated. Plain water (no tag) or any
 * out-of-range value yields {@link #PURITY_NONE}, so generic water shows no tooltip line / badge.</p>
 *
 * <p><b>Synthetic teapot entries</b>: JEI-only {@code TeapotRecipe} holders registered by
 * {@link WaterPurityJeiPlugin}; their recipe ids encode the source water purity so the
 * {@code TeapotRecipeCategory} mixin can build the layout without touching Cookery types.</p>
 */
public final class JeiWaterPurityRules {

    /** NBT key inside {@code minecraft:custom_data} shared with YAT / {@code WaterFluids}. */
    public static final String PURITY_TAG = "Purity";

    /** Purity is absent or out of range: no tooltip line, no badge. */
    public static final int PURITY_NONE = -1;
    public static final int PURITY_DIRTY = 0;
    public static final int PURITY_RAW = 1;
    public static final int PURITY_SPRING = 2;
    public static final int PURITY_PURIFIED = 3;
    public static final int MIN_PURITY = PURITY_DIRTY;
    public static final int MAX_PURITY = PURITY_PURIFIED;

    /** YAT {@code WaterPurity.purityComponent} colors (0..3), RGB without alpha. */
    public static final int COLOR_DIRTY = 11028517;   // #A84825
    public static final int COLOR_RAW = 7957617;      // #796C71
    public static final int COLOR_SPRING = 6128285;   // #5D829D
    public static final int COLOR_PURIFIED = 2208255; // #21B1FF

    public static final String LANG_PREFIX = "jei." + DimBlend.MODID + ".water_purity.";
    public static final String TOOLTIP_LANG_KEY = LANG_PREFIX + "tooltip";
    public static final String NAME_LANG_PREFIX = LANG_PREFIX + "name.";
    public static final String BADGE_LANG_PREFIX = LANG_PREFIX + "badge.";

    /** JEI display-only recipe ids for plain water boiling inside Cookery's teapot. */
    public static final ResourceLocation TEAPOT_BOILING_RAW_ID =
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "jei_teapot_water_boiling_raw");
    public static final ResourceLocation TEAPOT_BOILING_SPRING_ID =
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "jei_teapot_water_boiling_spring");
    public static final ResourceLocation TEAPOT_BOILING_DIRTY_ID =
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "jei_teapot_water_boiling_dirty");

    /** Water input shown in the synthetic boiling entries (same 1000 mB as a full teapot). */
    public static final int BOILING_FLUID_AMOUNT = 1000;
    /** Boil time shown in the synthetic entries (matches the gameplay rule, 12 s). */
    public static final int BOILING_TICKS = TeapotWaterBoilingRules.BOIL_TICKS;

    /** Visual size of the fluid slots drawn by JEI's fluid renderer (Create uses 16x16 too). */
    public static final int FLUID_SLOT_SIZE = 16;

    public static boolean isExplicitPurity(int purity) {
        return purity >= MIN_PURITY && purity <= MAX_PURITY;
    }

    /**
     * Strict reading of an explicit {@code Purity} tag: absent key, or a value outside {@code 0..3},
     * is treated as "no purity to show" (unlike YAT's gameplay fallback to default purity 2).
     */
    public static int explicitPurity(boolean hasPurityTag, int rawPurity) {
        if (!hasPurityTag || !isExplicitPurity(rawPurity)) {
            return PURITY_NONE;
        }
        return rawPurity;
    }

    /** Purity of a JEI fluid stack, or {@link #PURITY_NONE} for plain / non-water / invalid stacks. */
    public static int purityOf(@Nullable FluidStack stack) {
        if (stack == null || stack.isEmpty() || stack.getFluid() != Fluids.WATER) {
            return PURITY_NONE;
        }
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return PURITY_NONE;
        }
        CompoundTag tag = data.copyTag();
        return explicitPurity(tag.contains(PURITY_TAG), tag.getInt(PURITY_TAG));
    }

    /** YAT water-bottle color for the purity (RGB), white for invalid values. */
    public static int purityColor(int purity) {
        return switch (purity) {
            case PURITY_DIRTY -> COLOR_DIRTY;
            case PURITY_RAW -> COLOR_RAW;
            case PURITY_SPRING -> COLOR_SPRING;
            case PURITY_PURIFIED -> COLOR_PURIFIED;
            default -> 0xFFFFFF;
        };
    }

    /** Opaque ARGB text color for the corner badge (same RGB as YAT's tooltip color). */
    public static int badgeTextColor(int purity) {
        return 0xFF000000 | purityColor(purity);
    }

    @Nullable
    public static String purityNameKey(int purity) {
        return isExplicitPurity(purity) ? NAME_LANG_PREFIX + purity : null;
    }

    @Nullable
    public static String badgeKey(int purity) {
        return isExplicitPurity(purity) ? BADGE_LANG_PREFIX + purity : null;
    }

    /** Tooltip line: gray "水质：" / "Water Purity: " prefix + the purity name in its YAT color. */
    public static Component tooltipLine(int purity) {
        if (!isExplicitPurity(purity)) {
            return Component.empty();
        }
        MutableComponent name = Component.translatable(NAME_LANG_PREFIX + purity)
                .withStyle(style -> style.withColor(purityColor(purity)));
        return Component.translatable(TOOLTIP_LANG_KEY, name).withStyle(ChatFormatting.GRAY);
    }

    /** Single-character corner badge label (肮/生/泉/纯 or D/R/S/P). */
    public static Component badgeLabel(int purity) {
        if (!isExplicitPurity(purity)) {
            return Component.empty();
        }
        return Component.translatable(BADGE_LANG_PREFIX + purity);
    }

    /** Purity of a synthetic JEI teapot boiling recipe id, or {@link #PURITY_NONE}. */
    public static int teapotBoilingPurity(@Nullable ResourceLocation recipeId) {
        if (TEAPOT_BOILING_RAW_ID.equals(recipeId)) {
            return PURITY_RAW;
        }
        if (TEAPOT_BOILING_SPRING_ID.equals(recipeId)) {
            return PURITY_SPRING;
        }
        if (TEAPOT_BOILING_DIRTY_ID.equals(recipeId)) {
            return PURITY_DIRTY;
        }
        return PURITY_NONE;
    }

    /** Recipe id of the synthetic JEI teapot boiling entry for a source purity, or {@code null}. */
    @Nullable
    public static ResourceLocation teapotBoilingRecipeId(int sourcePurity) {
        return switch (sourcePurity) {
            case PURITY_RAW -> TEAPOT_BOILING_RAW_ID;
            case PURITY_SPRING -> TEAPOT_BOILING_SPRING_ID;
            case PURITY_DIRTY -> TEAPOT_BOILING_DIRTY_ID;
            default -> null;
        };
    }

    /** Kettle item id produced by boiling water of that purity, or {@code null}. */
    @Nullable
    public static ResourceLocation teapotBoilingKettleId(int sourcePurity) {
        return switch (sourcePurity) {
            case PURITY_DIRTY -> HotKettleBlocks.MUDDY_HOT_KETTLE_ID;
            case PURITY_RAW, PURITY_SPRING -> HotKettleBlocks.HOT_KETTLE_ID;
            default -> null;
        };
    }

    private JeiWaterPurityRules() {
    }
}