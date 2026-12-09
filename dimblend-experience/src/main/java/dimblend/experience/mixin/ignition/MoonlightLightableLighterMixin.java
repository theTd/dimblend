package dimblend.experience.mixin.ignition;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.cdg.LighterParity;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "net.mehvahdjukaar.moonlight.api.block.ILightable", remap = false)
interface MoonlightLightableLighterMixin {
    @WrapOperation(method = "lightableInteractWithPlayerItem(Lnet/minecraft/world/level/block/state/BlockState;"
            + "Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;"
            + "Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/ItemInteractionResult;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/tags/TagKey;)Z"),
            require = 1, allow = 1)
    private boolean dimblend$gateTaggedLighter(ItemStack stack, TagKey<Item> tag, Operation<Boolean> original,
                                               BlockState state, Level level) {
        return original.call(stack, tag) && (!LighterParity.isLighter(stack) || LighterParity.isLitLighter(stack, level));
    }
}
