package dimblend.experience.mixin.compat.coldsweat;

import com.momosoftworks.coldsweat.common.blockentity.BoilerBlockEntity;
import com.momosoftworks.coldsweat.common.container.BoilerContainer;
import dimblend.experience.compat.coldsweat.PumpLockedExtractOnlySlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 锅炉菜单（{@link BoilerContainer}）：将物品槽 1..9 包装为 {@link PumpLockedExtractOnlySlot}，
 * 泵驱模式下仅可手动取出，禁止点击/Shift/热键等任何形式放入物品；燃料槽 0 保持不变。
 */
@Mixin(value = BoilerContainer.class, remap = false)
public abstract class BoilerContainerPumpLockMixin {

    @Inject(method = "<init>(ILnet/minecraft/world/entity/player/Inventory;Lcom/momosoftworks/coldsweat/common/blockentity/BoilerBlockEntity;)V",
            at = @At("RETURN"), require = 1, allow = 1)
    private void dimblend$wrapBoilerItemSlots(int windowId, Inventory playerInv, BoilerBlockEntity te,
            CallbackInfo ci) {
        AbstractContainerMenu self = (AbstractContainerMenu) (Object) this;
        for (int i = 1; i < 10 && i < self.slots.size(); i++) {
            Slot orig = self.slots.get(i);
            self.slots.set(i, new PumpLockedExtractOnlySlot(orig, te));
        }
    }
}
