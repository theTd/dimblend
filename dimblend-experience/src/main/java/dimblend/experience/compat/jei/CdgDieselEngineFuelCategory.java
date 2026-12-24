package dimblend.experience.compat.jei;

import com.simibubi.create.foundation.gui.AllGuiTextures;
import java.util.EnumMap;
import java.util.Map;
import java.util.OptionalDouble;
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
import net.minecraft.world.item.Items;

/** 一台柴油引擎的燃料页：左侧「燃料槽 → 箭头 → 引擎」，右侧三行单台额定值。 */
final class CdgDieselEngineFuelCategory implements IRecipeCategory<DieselEngineFuelEntry> {
    private static final Map<CdgDieselEngineKind, RecipeType<DieselEngineFuelEntry>> TYPES =
            new EnumMap<>(CdgDieselEngineKind.class);

    static {
        for (CdgDieselEngineKind kind : CdgDieselEngineKind.values()) {
            TYPES.put(kind, RecipeType.create("dimblend_experience", kind.id, DieselEngineFuelEntry.class));
        }
    }

    private static final int WIDTH = 177;
    private static final int HEIGHT = 60;

    // 左列以 x = 28 为中轴：槽位 9..47，箭头 15..33（贴图箭尖偏右，尖端对准中轴），引擎 16..40，底影 2..54
    private static final int BUCKET_X = 10;
    private static final int FLUID_X = 30;
    private static final int SLOT_Y = 3;
    private static final int ARROW_X = 15;
    private static final int ARROW_Y = 20;
    private static final int SHADOW_X = 2;
    private static final int SHADOW_Y = 48;
    private static final int ENGINE_X = 16;
    private static final int ENGINE_Y = 34;
    private static final float ENGINE_SCALE = 1.5F;
    private static final int ENGINE_SIZE = 24;

    private static final int TEXT_X = 60;
    private static final int TEXT_Y = 10;
    private static final int LINE_STEP = 16;
    private static final int TEXT_WIDTH = WIDTH - TEXT_X - 3;
    /** JEI 浅灰底上的深灰字，不带阴影。 */
    private static final int TEXT_COLOR = 0xFF404040;

    private final CdgDieselEngineKind kind;
    private final Supplier<OptionalDouble> turboMultiplier;
    private final IDrawable engine;
    private final IDrawable slot;

    CdgDieselEngineFuelCategory(CdgDieselEngineKind kind, IGuiHelper gui, ItemStack catalyst,
            Supplier<OptionalDouble> turboMultiplier) {
        this.kind = kind;
        this.turboMultiplier = turboMultiplier;
        engine = gui.createDrawableItemStack(catalyst);
        slot = gui.getSlotDrawable();
    }

    static RecipeType<DieselEngineFuelEntry> type(CdgDieselEngineKind kind) {
        return TYPES.get(kind);
    }

    @Override
    public RecipeType<DieselEngineFuelEntry> getRecipeType() {
        return type(kind);
    }

    @Override
    public Component getTitle() {
        return Component.translatable(kind.titleKey());
    }

    @Override
    public IDrawable getIcon() {
        return engine;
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
    public ResourceLocation getRegistryName(DieselEngineFuelEntry recipe) {
        return recipe.id();
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, DieselEngineFuelEntry recipe, IFocusGroup focuses) {
        var buckets = recipe.fluids().stream().map(fluid -> fluid.getBucket()).distinct()
                .filter(item -> item != Items.AIR).map(ItemStack::new).toList();
        builder.addSlot(RecipeIngredientRole.INPUT, BUCKET_X, SLOT_Y)
                .setBackground(slot, -1, -1).addItemStacks(buckets);
        var fluidSlot = builder.addSlot(RecipeIngredientRole.INPUT, FLUID_X, SLOT_Y)
                .setBackground(slot, -1, -1).setFluidRenderer(1000, false, 16, 16);
        recipe.fluids().forEach(fluid -> fluidSlot.addFluidStack(fluid, 1000));
    }

    @Override
    public void draw(DieselEngineFuelEntry recipe, IRecipeSlotsView slots, GuiGraphics graphics,
            double mouseX, double mouseY) {
        AllGuiTextures.JEI_DOWN_ARROW.render(graphics, ARROW_X, ARROW_Y);
        AllGuiTextures.JEI_SHADOW.render(graphics, SHADOW_X, SHADOW_Y);
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(ENGINE_X, ENGINE_Y, 0);
        pose.scale(ENGINE_SCALE, ENGINE_SCALE, ENGINE_SCALE);
        engine.draw(graphics);
        pose.popPose();

        drawLine(graphics, 0, Component.translatable(CdgDieselEngineJeiFormatting.STRESS_KEY,
                CdgDieselEngineJeiFormatting.stress(recipe.strength())));
        drawLine(graphics, 1, Component.translatable(CdgDieselEngineJeiFormatting.SPEED_KEY,
                CdgDieselEngineJeiFormatting.speed(recipe.speed())));
        drawLine(graphics, 2, Component.translatable(CdgDieselEngineJeiFormatting.BURN_RATE_KEY,
                CdgDieselEngineJeiFormatting.burnRate(recipe.burnPerTick())));
    }

    /** 比文字区宽的行（长译名、双单位）等比缩小，不越出卡片。 */
    private static void drawLine(GuiGraphics graphics, int line, Component text) {
        var font = Minecraft.getInstance().font;
        float scale = Math.min(1.0F, TEXT_WIDTH / (float) Math.max(1, font.width(text)));
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(TEXT_X, TEXT_Y + line * LINE_STEP + font.lineHeight * (1.0F - scale) / 2.0F, 0);
        pose.scale(scale, scale, 1.0F);
        graphics.drawString(font, text, 0, 0, TEXT_COLOR, false);
        pose.popPose();
    }

    @Override
    public void getTooltip(ITooltipBuilder tooltip, DieselEngineFuelEntry recipe, IRecipeSlotsView slots,
            double mouseX, double mouseY) {
        boolean overEngine = mouseX >= ENGINE_X && mouseX < ENGINE_X + ENGINE_SIZE
                && mouseY >= ENGINE_Y && mouseY < ENGINE_Y + ENGINE_SIZE;
        boolean overText = mouseX >= TEXT_X && mouseX < WIDTH && mouseY >= 0 && mouseY < HEIGHT;
        if (!overEngine && !overText) {
            return;
        }
        tooltip.add(Component.translatable(kind.ratedHintKey()));
        if (!kind.acceptsTurbocharger) {
            tooltip.add(Component.translatable(CdgDieselEngineJeiFormatting.NO_TURBO_KEY));
            return;
        }
        OptionalDouble multiplier = turboMultiplier.get();
        tooltip.add(multiplier.isPresent()
                ? Component.translatable(CdgDieselEngineJeiFormatting.TURBO_MULTIPLIER_KEY,
                        CdgDieselEngineJeiFormatting.multiplier(multiplier.getAsDouble()))
                : Component.translatable(CdgDieselEngineJeiFormatting.TURBO_KEY));
    }
}
