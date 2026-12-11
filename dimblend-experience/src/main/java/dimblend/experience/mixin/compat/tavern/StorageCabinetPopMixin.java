package dimblend.experience.mixin.compat.tavern;

import dimblend.experience.advancement.DblAdvancementTriggers;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopetavern.block.AbstractStorageBlock", remap = false)
abstract class StorageCabinetPopMixin {
    private static final String POP_BOTTLE =
            "popBottle(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V";

    @Inject(method = POP_BOTTLE, at = @At(value = "INVOKE",
            target = "Lcom/github/ysbbbbbb/kaleidoscopetavern/item/DrinkBlockItem;makeThrownPotion"
                    + "(Lnet/minecraft/world/level/Level;DDDILnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;)V",
            shift = At.Shift.AFTER), require = 1, allow = 1)
    private void dimblend$onDrinkThrown(Level level, BlockPos pos, BlockState state, CallbackInfo ci) {
        DblAdvancementTriggers.onCabinetPopBottle(level, pos);
    }

    @Inject(method = POP_BOTTLE, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z",
            shift = At.Shift.AFTER), require = 1, allow = 1)
    private void dimblend$onMolotovThrown(Level level, BlockPos pos, BlockState state, CallbackInfo ci) {
        DblAdvancementTriggers.onCabinetPopBottle(level, pos);
    }
}
