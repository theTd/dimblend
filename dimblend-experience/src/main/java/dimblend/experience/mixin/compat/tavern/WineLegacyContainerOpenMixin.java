package dimblend.experience.mixin.compat.tavern;

import dimblend.experience.compat.tavern.WineLegacyStacks;
import java.util.OptionalInt;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.MenuProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Spreads the player's own legacy over-count bottles over free inventory slots right before a menu
 * opens, so a saved {@code count = 16} wine stops behaving like one item that needs sixteen
 * right-clicks to empty.
 *
 * <p>Why the player inventory only, and why it is safe to leave chests alone:
 * {@code ItemStack#split} clamps by {@code count}, not by {@code maxStackSize}, and every vanilla
 * transfer path ({@code Slot#getMaxStackSize(ItemStack)}, {@code moveItemStackTo},
 * {@code AbstractContainerMenu#doClick}, quick-move, hopper) re-reads {@code getMaxStackSize()} per
 * item, so an over-count stack inside a block container is merely spread over slots, never deleted.
 * The player's inventory is the one place where nothing forces that spread (the slot keeps the
 * stack as-is), so it gets the proactive split.</p>
 *
 * <p>Timing: {@code ServerPlayer#openMenu(MenuProvider)} is the single funnel for every
 * server-side menu opened by gameplay code (NeoForge's extra
 * {@code openMenu(MenuProvider, Consumer)} overload is only reached by callers that pass extra
 * menu data themselves), and this runs at {@code HEAD}, i.e. before {@code createMenu} and before
 * the menu's content packet. Doing it there avoids the
 * "client shows 16, server has 1" desync a later mutation would cause; the menu is built from the
 * already-normalised inventory. Three containers are normalised per open: the player's main
 * inventory, the ender chest (its menu provider is a {@code SimpleMenuProvider}, so it is not
 * reachable through {@code menu}), and any block container that hands itself out as the
 * {@code MenuProvider} — {@code RandomizableContainerBlockEntity} (chest/barrel/shulker) and the
 * hopper/dispenser family all implement {@code Container}, so {@code menu instanceof Container}
 * covers them without a single per-block-type hook.</p>
 *
 * <p>Non-destructive by construction: {@link WineLegacyStacks#splitIntoFreeSlots} only moves a unit
 * after claiming an empty slot, and stops at {@link WineLegacyStacks#DEFAULT_BUDGET} units so a
 * packed inventory costs no more than a small scan per menu open. Leftover units stay where they
 * were — never clamped, never dropped.</p>
 */
@Mixin(value = ServerPlayer.class, remap = false)
public abstract class WineLegacyContainerOpenMixin {

    @Inject(
            method = "openMenu(Lnet/minecraft/world/MenuProvider;)Ljava/util/OptionalInt;",
            at = @At("HEAD"), remap = false, require = 1, allow = 1)
    private void dimblend$splitLegacyBottles(MenuProvider menu, CallbackInfoReturnable<OptionalInt> cir) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        WineLegacyStacks.splitIntoFreeSlots(self.getInventory(), WineLegacyStacks.DEFAULT_BUDGET);
        WineLegacyStacks.splitIntoFreeSlots(self.getEnderChestInventory(), WineLegacyStacks.DEFAULT_BUDGET);
        if (menu instanceof Container container) {
            WineLegacyStacks.splitIntoFreeSlots(container, WineLegacyStacks.DEFAULT_BUDGET);
        }
    }
}
