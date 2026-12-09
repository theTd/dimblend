package dimblend.experience.compat.jei;

import com.simibubi.create.compat.jei.category.animations.AnimatedBlazeBurner;
import com.simibubi.create.foundation.gui.AllGuiTextures;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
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

final class CdgBurnerHeatCategory implements IRecipeCategory<BurnerFuelEntry> {
    static final RecipeType<BurnerFuelEntry> TYPE =
            RecipeType.create("dimblend_experience", "cdg_burner_heat", BurnerFuelEntry.class);
    private static final String LANG = "dimblend_experience.jei.cdg_burner_heat";
    private static final int WIDTH = 177;
    private static final int HEIGHT = 60;

    private final AnimatedBlazeBurner burner = new AnimatedBlazeBurner();
    private final IDrawable icon;
    private final IDrawable slot;

    CdgBurnerHeatCategory(IGuiHelper gui, ItemStack catalyst) {
        icon = gui.createDrawableItemStack(catalyst);
        slot = gui.getSlotDrawable();
    }

    @Override
    public RecipeType<BurnerFuelEntry> getRecipeType() {
        return TYPE;
    }

    @Override
    public Component getTitle() {
        return Component.translatable(LANG);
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
    public ResourceLocation getRegistryName(BurnerFuelEntry recipe) {
        return recipe.id();
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, BurnerFuelEntry recipe, IFocusGroup focuses) {
        var buckets = recipe.fluids().stream().map(fluid -> fluid.getBucket()).distinct()
                .filter(item -> item != Items.AIR).map(ItemStack::new).toList();
        builder.addSlot(RecipeIngredientRole.INPUT, WIDTH / 2 - 36, 3)
                .setBackground(slot, -1, -1).addItemStacks(buckets);
        var fluidSlot = builder.addSlot(RecipeIngredientRole.INPUT, WIDTH / 2 - 16, 3)
                .setBackground(slot, -1, -1).setFluidRenderer(1000, false, 16, 16);
        recipe.fluids().forEach(fluid -> fluidSlot.addFluidStack(fluid, 1000));
    }

    @Override
    public void draw(BurnerFuelEntry recipe, IRecipeSlotsView slots, GuiGraphics graphics,
            double mouseX, double mouseY) {
        AllGuiTextures.JEI_LIGHT.render(graphics, 81, 38);
        AllGuiTextures.JEI_HEAT_BAR.render(graphics, 4, 30);
        var heat = recipe.heatLevel();
        int color = switch (heat) {
            case SMOULDERING -> 0xAFAFAF;
            case FADING -> 0xFFC170;
            case KINDLED -> 0xFF8B41;
            case SEETHING -> 0x66DCFF;
            default -> 0xFFFFFF;
        };
        graphics.drawString(Minecraft.getInstance().font, Component.translatable(LANG + "." + heat.getSerializedName()),
                9, 36, color);
        burner.withHeat(heat).draw(graphics, WIDTH / 2 + 3, 5);
        AllGuiTextures.JEI_DOWN_ARROW.render(graphics, WIDTH / 2 + 3, 8);
    }
}
