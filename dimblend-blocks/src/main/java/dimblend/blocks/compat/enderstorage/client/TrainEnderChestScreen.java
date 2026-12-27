package dimblend.blocks.compat.enderstorage.client;

import dimblend.blocks.compat.enderstorage.TrainEnderChestMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;

final class TrainEnderChestScreen extends AbstractContainerScreen<TrainEnderChestMenu> {
    private static final ResourceLocation BACKGROUND =
            ResourceLocation.withDefaultNamespace("textures/gui/container/generic_54.png");
    private static final Component SPLIT =
            Component.translatable("gui.dimblend_blocks.train_ender_chest.channel_not_same_train");

    private static final Component UNAVAILABLE =
            Component.translatable("gui.dimblend_blocks.train_ender_chest.position_unavailable");

    TrainEnderChestScreen(TrainEnderChestMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageHeight = 114 + menu.rows() * 18;
        inventoryLabelY = imageHeight - 94;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int top = menu.rows() * 18 + 17;
        graphics.blit(BACKGROUND, leftPos, topPos, 0, 0, imageWidth, top);
        graphics.blit(BACKGROUND, leftPos, topPos + top, 0, 126, imageWidth, 96);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        int right = imageWidth - 8;
        Component warning = switch (menu.status()) {
            case NORMAL -> null;
            case CHANNEL_SPLIT -> SPLIT;
            case UNAVAILABLE_POSITION -> UNAVAILABLE;
        };
        if (warning != null) {
            int x = right - font.width(warning);
            graphics.drawString(font, warning, x, 6, 0xB00000, false);
            right = x - 4;
        }
        if (right > titleLabelX) {
            graphics.drawString(font, font.substrByWidth(title, right - titleLabelX).getString(),
                    titleLabelX, titleLabelY, 0x404040, false);
        }
        graphics.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, 0x404040, false);
    }
}
