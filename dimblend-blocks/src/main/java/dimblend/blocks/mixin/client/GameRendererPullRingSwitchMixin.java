package dimblend.blocks.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.blocks.compat.create.pullswitch.client.PullRingSwitchOverhangPick;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public abstract class GameRendererPullRingSwitchMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @WrapOperation(method = "pick(Lnet/minecraft/world/entity/Entity;DDF)Lnet/minecraft/world/phys/HitResult;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;pick(DFZ)Lnet/minecraft/world/phys/HitResult;"),
            require = 1, allow = 1)
    private HitResult dimblend$pickPullRing(Entity camera, double range, float partialTick, boolean fluids,
            Operation<HitResult> original) {
        // GameRenderer still compares this real intersection with its normal entity picking result.
        HitResult normal = original.call(camera, range, partialTick, fluids);
        return PullRingSwitchOverhangPick.extend(minecraft.level, camera, partialTick,
                minecraft.player.blockInteractionRange(), normal);
    }

    @Inject(method = "pick(Lnet/minecraft/world/entity/Entity;DDF)Lnet/minecraft/world/phys/HitResult;",
            at = @At("RETURN"), cancellable = true, require = 1, allow = 1)
    private void dimblend$clampPullRingHit(CallbackInfoReturnable<HitResult> cir) {
        HitResult hit = cir.getReturnValue();
        HitResult clamped = PullRingSwitchOverhangPick.clamp(minecraft.level, hit);
        if (clamped != hit) {
            cir.setReturnValue(clamped);
        }
    }
}
