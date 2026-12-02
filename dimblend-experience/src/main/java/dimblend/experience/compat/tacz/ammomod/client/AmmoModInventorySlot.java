package dimblend.experience.compat.tacz.ammomod.client;

import com.mojang.blaze3d.systems.RenderSystem;
import javax.annotation.Nonnull;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/** 「弹种」槽展开后的背包候选格，外观照抄原版 {@code InventoryAttachmentSlot}。 */
public class AmmoModInventorySlot extends Button {

    private final int slotIndex;
    private final Inventory inventory;

    public AmmoModInventorySlot(int x, int y, int slotIndex, Inventory inventory, OnPress onPress) {
        super(x, y, 18, 18, Component.empty(), onPress, Button.DEFAULT_NARRATION);
        this.slotIndex = slotIndex;
        this.inventory = inventory;
    }

    public int getSlotIndex() {
        return this.slotIndex;
    }

    private ItemStack stack() {
        return 0 <= this.slotIndex && this.slotIndex < this.inventory.getContainerSize()
                ? this.inventory.getItem(this.slotIndex)
                : ItemStack.EMPTY;
    }

    @Override
    public void renderWidget(@Nonnull GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        int x = this.getX();
        int y = this.getY();
        if (this.isHoveredOrFocused()) {
            graphics.blit(AmmoModClientSupport.SLOT_TEXTURE, x, y, 0.0F, 0.0F,
                    this.width, this.height, 18, 18);
        } else {
            graphics.blit(AmmoModClientSupport.SLOT_TEXTURE, x + 1, y + 1, 1.0F, 1.0F,
                    this.width - 2, this.height - 2, 18, 18);
        }
        ItemStack stack = stack();
        graphics.renderItem(stack, x + 1, y + 1);
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();

        if (this.isHoveredOrFocused() && !stack.isEmpty()) {
            Font font = Minecraft.getInstance().font;
            graphics.renderTooltip(font, stack, mouseX, mouseY);
        }
    }
}
