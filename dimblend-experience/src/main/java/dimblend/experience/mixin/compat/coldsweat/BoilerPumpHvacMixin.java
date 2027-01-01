package dimblend.experience.mixin.compat.coldsweat;

import com.momosoftworks.coldsweat.common.blockentity.BoilerBlockEntity;
import dimblend.experience.compat.coldsweat.PumpDrivenHvacAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 锅炉（{@link BoilerBlockEntity}）处于泵驱集中温控模式时的行为隔离：
 * <ul>
 *   <li>不执行锅炉自身的局部烟囱扩散与粒子（热气由高压水泵送入列车加压管道）；</li>
 *   <li>跳过水袋/饮品槽位加热与净化逻辑，工作状态仅由红石信号 + 燃料决定；</li>
 *   <li>物品槽 1..9 禁止任何自动化放入或取出（只能由玩家在 UI 手动取出）。</li>
 * </ul>
 */
@Mixin(value = BoilerBlockEntity.class, remap = false)
public abstract class BoilerPumpHvacMixin {

    @Shadow
    protected boolean hasWaterskins;

    @Shadow
    protected boolean hasDrinkables;

    @Unique
    private static final int[] DIMBLEND_ALL_SLOTS = new int[] { 0, 1, 2, 3, 4, 5, 6, 7, 8, 9 };

    @Unique
    private static final int[] DIMBLEND_FUEL_ONLY_SLOTS = new int[] { 0 };

    @Inject(method = "tickPaths(II)V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$skipLocalSpreadWhenPumpDriven(int firstIndex, int lastIndex, CallbackInfo ci) {
        if (PumpDrivenHvacAccess.isPumpAttached(this)) {
            ci.cancel();
        }
    }

    @Inject(method = "tickParticles()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$skipLocalParticlesWhenPumpDriven(CallbackInfo ci) {
        if (PumpDrivenHvacAccess.isPumpAttached(this)) {
            ci.cancel();
        }
    }

    @Inject(method = "tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)V",
            at = @At(value = "INVOKE",
                    target = "Lcom/momosoftworks/coldsweat/common/blockentity/BoilerBlockEntity;getFuel()I"),
            cancellable = true, require = 1, allow = 1)
    private void dimblend$skipItemProcessingWhenPumpDriven(Level level, BlockState state, BlockPos pos,
            CallbackInfo ci) {
        if (PumpDrivenHvacAccess.isPumpAttached(this)) {
            this.hasWaterskins = false;
            this.hasDrinkables = false;
            ci.cancel();
        }
    }

    @Inject(method = "isSmartEnabled()Z", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$disableSmartModeWhenPumpDriven(CallbackInfoReturnable<Boolean> cir) {
        if (PumpDrivenHvacAccess.isPumpAttached(this)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "isUsingHotFuel()Z", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$workingDependsOnlyOnRedstoneAndFuel(CallbackInfoReturnable<Boolean> cir) {
        if (PumpDrivenHvacAccess.isPumpAttached(this)) {
            BoilerBlockEntity self = (BoilerBlockEntity) (Object) this;
            cir.setReturnValue(self.hasSmokestack() && self.isHeatingOn() && self.getHotFuel() > 0);
        }
    }

    @Inject(method = "getSlotsForFace(Lnet/minecraft/core/Direction;)[I",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$sixSidedLogisticsAndPumpLock(Direction side, CallbackInfoReturnable<int[]> cir) {
        // Batch 0101：锅炉六个方向均可接入物流；泵驱模式下六个方向均只暴露燃料槽 0，物品槽 1..9 严格封锁。
        cir.setReturnValue(PumpDrivenHvacAccess.isPumpAttached(this)
                ? DIMBLEND_FUEL_ONLY_SLOTS
                : DIMBLEND_ALL_SLOTS);
    }

    @Inject(method = "canPlaceItemThroughFace(ILnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/Direction;)Z",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockItemSlotInsert(int slot, ItemStack stack, @Nullable Direction direction,
            CallbackInfoReturnable<Boolean> cir) {
        if (PumpDrivenHvacAccess.isPumpAttached(this) && slot > 0) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "canTakeItemThroughFace(ILnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/Direction;)Z",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockItemSlotAutoExtract(int slot, ItemStack stack, Direction direction,
            CallbackInfoReturnable<Boolean> cir) {
        if (PumpDrivenHvacAccess.isPumpAttached(this) && slot > 0) {
            cir.setReturnValue(false);
        }
    }
}
