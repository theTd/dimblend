package dimblend.experience.mixin.compat.cdg;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.cdg.PumpjackAnchorEvents;
import java.util.List;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BlockBehaviour.class)
public abstract class PumpjackExplosionDropsMixin {
    // Explosions use their own drop consumer and bypass NeoForge's BlockDropsEvent.
    @WrapOperation(method = "onExplosionHit", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/level/block/state/BlockState;getDrops("
                    + "Lnet/minecraft/world/level/storage/loot/LootParams$Builder;)Ljava/util/List;"),
            require = 1, allow = 1)
    private List<ItemStack> dimblend$anchoredPumpjackSalvage(BlockState state, LootParams.Builder loot,
            Operation<List<ItemStack>> original) {
        if (PumpjackAnchorEvents.isPumpjackHole(state)
                && PumpjackAnchorEvents.isAnchored(loot.getOptionalParameter(LootContextParams.BLOCK_ENTITY))) {
            return PumpjackAnchorEvents.salvage();
        }
        return original.call(state, loot);
    }
}
