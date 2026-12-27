package dimblend.experience.mixin.compat.connected;

import com.llamalad7.mixinextras.sugar.Local;
import dimblend.experience.compat.connected.BasicBurnerFluidVessel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "zeh.createlowheated.content.processing.basicburner.BasicBurnerBlockEntity", remap = false)
public abstract class BasicBurnerFluidVesselMixin {
    // 此处已经排除虚拟世界及工作盆。沿用横罐 updateShape 的热源变化通知和 BoilerHeater 注册表。
    @Inject(method = "isValidBlockAbove()Z", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;getBlock()Lnet/minecraft/world/level/block/Block;"),
            cancellable = true, require = 1, allow = 1)
    private void dimblend$acceptVessel(CallbackInfoReturnable<Boolean> cir, @Local BlockState above) {
        if (BasicBurnerFluidVessel.accepts(above)) {
            cir.setReturnValue(true);
        }
    }
}
