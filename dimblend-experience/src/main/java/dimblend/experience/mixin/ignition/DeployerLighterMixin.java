package dimblend.experience.mixin.ignition;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.simibubi.create.content.kinetics.deployer.DeployerFakePlayer;
import com.simibubi.create.content.kinetics.deployer.DeployerHandler;
import dimblend.experience.compat.cdg.LighterParity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static dimblend.experience.ignition.IgnitionTargets.FLINT_AND_STEEL;

@Mixin(value = DeployerHandler.class, remap = false)
abstract class DeployerLighterMixin {
    @Unique
    private static final String DIMBLEND_ACTIVATE = "activateInner(Lcom/simibubi/create/content/kinetics/deployer/DeployerFakePlayer;"
            + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/Vec3;"
            + "Lcom/simibubi/create/content/kinetics/deployer/DeployerBlockEntity$Mode;)V";

    @Inject(method = DIMBLEND_ACTIVATE, at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$requireLitLighter(DeployerFakePlayer player, Vec3 origin,
            BlockPos pos, Vec3 direction, @Coerce Object mode, CallbackInfo ci) {
        ItemStack stack = player.getMainHandItem();
        // CDG falls back to its air-use toggle. A closed lighter should stay closed in a deployer.
        if (((Enum<?>) mode).name().equals("USE") && LighterParity.isLighter(stack)
                && !LighterParity.isLitLighter(stack, player.level())) {
            ci.cancel();
        }
    }

    @ModifyExpressionValue(method = DIMBLEND_ACTIVATE,
            at = @At(value = "FIELD", target = FLINT_AND_STEEL), require = 1, allow = 1)
    private static Item dimblend$alignLitLighter(Item flintAndSteel, DeployerFakePlayer player) {
        ItemStack held = player.getMainHandItem();
        return LighterParity.isLitLighter(held, player.level()) ? held.getItem() : flintAndSteel;
    }
}
