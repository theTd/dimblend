package dimblend.experience.mixin.compat.coldsweat;

import com.momosoftworks.coldsweat.common.blockentity.IceboxBlockEntity;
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
 * 冷冻盒（{@link IceboxBlockEntity}）处于泵驱集中温控模式时的行为隔离（与 {@link BoilerPumpHvacMixin} 对称）。
 */
@Mixin(value = IceboxBlockEntity.class, remap = false)
public abstract class IceboxPumpHvacMixin {

    @Shadow
    private boolean hasItemStacks;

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
                    target = "Lcom/momosoftworks/coldsweat/common/blockentity/IceboxBlockEntity;getFuel()I"),
            cancellable = true, require = 1, allow = 1)
    private void dimblend$skipItemProcessingWhenPumpDriven(Level level, BlockState state, BlockPos pos,
            CallbackInfo ci) {
        if (PumpDrivenHvacAccess.isPumpAttached(this)) {
            this.hasItemStacks = false;
            ci.cancel();
        }
    }

    @Inject(method = "isSmartEnabled()Z", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$disableSmartModeWhenPumpDriven(CallbackInfoReturnable<Boolean> cir) {
        if (PumpDrivenHvacAccess.isPumpAttached(this)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "isUsingColdFuel()Z", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$workingDependsOnlyOnRedstoneAndFuel(CallbackInfoReturnable<Boolean> cir) {
        if (PumpDrivenHvacAccess.isPumpAttached(this)) {
            IceboxBlockEntity self = (IceboxBlockEntity) (Object) this;
            cir.setReturnValue(self.hasSmokestack() && self.isCoolingOn() && self.getColdFuel() > 0);
        }
    }

    @Inject(method = "getSlotsForFace(Lnet/minecraft/core/Direction;)[I",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$sixSidedLogisticsAndPumpLock(Direction side, CallbackInfoReturnable<int[]> cir) {
        // Batch 0101：冷冻盒六个方向均可接入物流；泵驱模式下六个方向均只暴露燃料槽 0，物品槽 1..9 严格封锁。
        cir.setReturnValue(PumpDrivenHvacAccess.isPumpAttached(this)
                ? DIMBLEND_FUEL_ONLY_SLOTS
                : DIMBLEND_ALL_SLOTS);
    }

    @Inject(method = "getOpenNess(F)F", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$cancelLidOpenAnimation(float partialTick, CallbackInfoReturnable<Float> cir) {
        // Batch 0101：取消冷冻盒盖子打开动画，openersCounter 播放开关音效的路径完全保留。
        cir.setReturnValue(0.0F);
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
