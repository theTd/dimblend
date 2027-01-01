package dimblend.experience.compat.jei;

import com.simibubi.create.foundation.gui.AllGuiTextures;
import java.util.Optional;
import java.util.function.Supplier;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Cold Sweat 裁缝台隔热材料 JEI 页面（柴油机/燃料电池同款布局）：
 * 左侧「隔热材料槽 → 箭头 → 裁缝台」，右侧四行清晰展示类型、防寒/耐热/自适应效果、占用槽位与剪刀拆下方式。
 */
final class ColdSweatSewingJeiCategory implements IRecipeCategory<SewingInsulationEntry> {

    private static final int WIDTH = 177;
    private static final int HEIGHT = 72;

    // 与 CdgDieselEngineFuelCategory / FuelCellJeiCategory 保持同一 x = 28 左列中轴：
    // 单槽 19..37（内框 x = 20）、箭头 15..33、裁缝台 16..40、底影 2..54。
    private static final int INPUT_X = 20;
    private static final int INPUT_Y = 3;
    private static final int ARROW_X = 15;
    private static final int ARROW_Y = 20;
    private static final int SHADOW_X = 2;
    private static final int SHADOW_Y = 48;
    private static final int TABLE_X = 16;
    private static final int TABLE_Y = 34;
    private static final float TABLE_SCALE = 1.5F;
    private static final int TABLE_SIZE = 24;

    private static final int TEXT_X = 60;
    private static final int TEXT_Y = 6;
    private static final int LINE_STEP = 14;
    private static final int TEXT_WIDTH = WIDTH - TEXT_X - 3;

    private final RecipeType<SewingInsulationEntry> type;
    private final IDrawable icon;
    private final IDrawable slot;
    private final Supplier<Optional<int[]>> staticArmorSlots;

    ColdSweatSewingJeiCategory(
            RecipeType<SewingInsulationEntry> type,
            IGuiHelper gui,
            ItemStack catalyst,
            Supplier<Optional<int[]>> staticArmorSlots) {
        this.type = type;
        this.icon = gui.createDrawableItemStack(catalyst);
        this.slot = gui.getSlotDrawable();
        this.staticArmorSlots = staticArmorSlots;
    }

    @Override
    public RecipeType<SewingInsulationEntry> getRecipeType() {
        return type;
    }

    @Override
    public Component getTitle() {
        return Component.translatable(ColdSweatSewingJeiFormatting.TITLE_KEY);
    }

    @Override
    public IDrawable getIcon() {
        return icon;
    }

    @Override
    public int getWidth() {
        return WIDTH;
    }

    @Override
    public int getHeight() {
        return HEIGHT;
    }

    @Override
    public ResourceLocation getRegistryName(SewingInsulationEntry recipe) {
        return recipe.id();
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, SewingInsulationEntry recipe, IFocusGroup focuses) {
        builder.addSlot(RecipeIngredientRole.INPUT, INPUT_X, INPUT_Y)
                .setBackground(slot, -1, -1)
                .addItemStacks(recipe.items());
    }

    @Override
    public void draw(SewingInsulationEntry recipe, IRecipeSlotsView slots, GuiGraphics graphics,
            double mouseX, double mouseY) {
        AllGuiTextures.JEI_DOWN_ARROW.render(graphics, ARROW_X, ARROW_Y);
        AllGuiTextures.JEI_SHADOW.render(graphics, SHADOW_X, SHADOW_Y);
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(TABLE_X, TABLE_Y, 0);
        pose.scale(TABLE_SCALE, TABLE_SCALE, TABLE_SCALE);
        icon.draw(graphics);
        pose.popPose();

        var spec = recipe.spec();
        drawLine(graphics, 0, Component.translatable(spec.kind().labelKey), spec.kind().color);
        drawLine(graphics, 1, effectComponent(spec), ColdSweatSewingJeiFormatting.COLOR_BODY);
        drawLine(graphics, 2, Component.translatable(ColdSweatSewingJeiFormatting.SLOTS_KEY, spec.slotCost()),
                ColdSweatSewingJeiFormatting.COLOR_BODY);
        drawLine(graphics, 3, Component.translatable(ColdSweatSewingJeiFormatting.REMOVE_SHORT_KEY),
                ColdSweatSewingJeiFormatting.COLOR_BODY);
    }

    private static Component effectComponent(ColdSweatSewingJeiFormatting.GroupedMaterial spec) {
        return switch (spec.kind()) {
            case COLD -> Component.translatable(ColdSweatSewingJeiFormatting.EFFECT_COLD_KEY,
                    ColdSweatSewingJeiFormatting.signed(spec.cold()));
            case HEAT -> Component.translatable(ColdSweatSewingJeiFormatting.EFFECT_HEAT_KEY,
                    ColdSweatSewingJeiFormatting.signed(spec.heat()));
            case NEUTRAL -> Component.translatable(ColdSweatSewingJeiFormatting.EFFECT_NEUTRAL_KEY,
                    ColdSweatSewingJeiFormatting.signed(spec.cold()),
                    ColdSweatSewingJeiFormatting.signed(spec.heat()));
            case ADAPTIVE -> Component.translatable(ColdSweatSewingJeiFormatting.EFFECT_ADAPTIVE_KEY,
                    ColdSweatSewingJeiFormatting.signed(
                            ColdSweatSewingJeiFormatting.adaptiveMaxSide(spec.adaptiveValue())));
            case MIXED -> Component.translatable(ColdSweatSewingJeiFormatting.EFFECT_MIXED_KEY,
                    ColdSweatSewingJeiFormatting.signed(spec.cold()),
                    ColdSweatSewingJeiFormatting.signed(spec.heat()),
                    ColdSweatSewingJeiFormatting.number(spec.adaptiveValue()));
        };
    }

    /** 超出卡片右栏宽度的长译名自动等比缩小，避免越界或重叠。 */
    private static void drawLine(GuiGraphics graphics, int line, Component text, int color) {
        var font = Minecraft.getInstance().font;
        float scale = Math.min(1.0F, TEXT_WIDTH / (float) Math.max(1, font.width(text)));
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(TEXT_X, TEXT_Y + line * LINE_STEP + font.lineHeight * (1.0F - scale) / 2.0F, 0);
        pose.scale(scale, scale, 1.0F);
        graphics.drawString(font, text, 0, 0, color, false);
        pose.popPose();
    }

    @Override
    public void getTooltip(ITooltipBuilder tooltip, SewingInsulationEntry recipe, IRecipeSlotsView slots,
            double mouseX, double mouseY) {
        boolean overTable = mouseX >= TABLE_X && mouseX < TABLE_X + TABLE_SIZE
                && mouseY >= TABLE_Y && mouseY < TABLE_Y + TABLE_SIZE;
        boolean overText = mouseX >= TEXT_X && mouseX < WIDTH && mouseY >= 0 && mouseY < HEIGHT;
        if (!overTable && !overText) {
            return;
        }
        var spec = recipe.spec();
        tooltip.add(Component.translatable(ColdSweatSewingJeiFormatting.TOOLTIP_APPLY_KEY));
        tooltip.add(Component.translatable(ColdSweatSewingJeiFormatting.TOOLTIP_REMOVE_KEY));
        if (Math.abs(spec.adaptiveValue()) > 1e-6D) {
            tooltip.add(Component.translatable(ColdSweatSewingJeiFormatting.TOOLTIP_ADAPTIVE_DETAIL_KEY,
                    ColdSweatSewingJeiFormatting.number(spec.adaptiveValue()),
                    ColdSweatSewingJeiFormatting.signed(
                            ColdSweatSewingJeiFormatting.adaptiveNeutralSide(spec.adaptiveValue())),
                    ColdSweatSewingJeiFormatting.signed(
                            ColdSweatSewingJeiFormatting.adaptiveMaxSide(spec.adaptiveValue())),
                    ColdSweatSewingJeiFormatting.number(spec.adaptSpeed())));
        }
        staticArmorSlots.get().ifPresent(armorSlots -> {
            if (armorSlots.length == 4) {
                tooltip.add(Component.translatable(ColdSweatSewingJeiFormatting.TOOLTIP_ARMOR_SLOTS_KEY,
                        armorSlots[0], armorSlots[1], armorSlots[2], armorSlots[3]));
            }
        });
        if (spec.hintKey() != null) {
            tooltip.add(Component.translatable(spec.hintKey()));
        } else if (spec.hintLiteral() != null) {
            tooltip.add(Component.literal(spec.hintLiteral()));
        }
    }
}
