package dimblend.mixin.sable;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.sublevel.storage.HoldingSubLevel;
import dev.ryanhcode.sable.sublevel.storage.holding.GlobalSavedSubLevelPointer;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunkMap;
import dimblend.coop.TrainRelogSable;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** {@code saveAll} is the only place where an already unloaded train gets a new pointer. */
@Mixin(value = SubLevelHoldingChunkMap.class, remap = false)
public abstract class SubLevelHoldingChunkMapPointerMixin {
    @Shadow
    @Final
    private ServerLevel level;

    @WrapOperation(method = "saveAll()V",
            at = @At(value = "INVOKE", target = "Ldev/ryanhcode/sable/sublevel/storage/HoldingSubLevel;setPointer("
                    + "Ldev/ryanhcode/sable/sublevel/storage/holding/GlobalSavedSubLevelPointer;)V"),
            require = 1, allow = 1)
    private void dimblend$updatePointsWithoutPointer(HoldingSubLevel train, GlobalSavedSubLevelPointer pointer,
                                                     Operation<Void> original) {
        original.call(train, pointer);
        TrainRelogSable.onFirstSave(this.level, train.data().uuid(), pointer);
    }
}
