package dimblend.experience.mixin.compat.connected;

import com.hlysine.create_connected.content.inventoryaccessport.InventoryAccessPortBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Create: Connected 物品存取口（inventory access port）免疫红石（Batch 1217 #8）。
 *
 * <p>1.2.2 字节码：{@code updateConnectedInventory} 里唯一的
 * {@code level.hasNeighborSignal(worldPosition)} 写回 {@code powered}。redirect 恒返
 * {@code false}；{@code read} 的 TAIL 把老存档读回的 {@code Powered} 清回 false。</p>
 */
@Mixin(value = InventoryAccessPortBlockEntity.class, remap = false)
public abstract class InventoryAccessPortRedstoneMixin {

    @Shadow
    private boolean powered;

    @Redirect(
            method = "updateConnectedInventory",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;hasNeighborSignal(Lnet/minecraft/core/BlockPos;)Z"),
            require = 1,
            allow = 1)
    private boolean dimblend$ignoreRedstone(Level level, BlockPos pos) {
        return false;
    }

    @Inject(
            method = "read(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
            at = @At("TAIL"),
            require = 1,
            allow = 1)
    private void dimblend$clearLegacyPowered(
            CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket, CallbackInfo ci) {
        this.powered = false;
    }
}