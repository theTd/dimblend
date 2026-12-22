package dimblend.experience.mixin.compat.cookery;

import dimblend.experience.compat.cookery.SteamerInteractionRules;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Locks item interactions on a lidded Kaleidoscope Cookery steamer ({@code HAS_LID=true}).
 *
 * <p>Cookery 1.4.1's {@code SteamerBlock#useItemOn} calls {@code ISteamer#placeFood} and
 * {@code ISteamer#takeFood} without checking {@code HAS_LID}, so a closed steamer could still
 * have food inserted or taken out. Only the vanilla sneak + empty-hand lid toggle is preserved;
 * every other interaction on a lidded steamer is consumed with
 * {@code ItemInteractionResult.CONSUME} (which stops vanilla from falling through to
 * {@code ItemStack#useOn}, avoiding accidental placement/eating of the held item).</p>
 *
 * <p>The mixin reads the {@code has_lid} property by name from the block state so this class
 * never references cookery types directly (safe when the mod is absent; gated in
 * {@code DimBlendMixinPlugin}).</p>
 */
@Pseudo
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.SteamerBlock", remap = false)
public abstract class SteamerBlockLidLockMixin {

    @Inject(
            method = "useItemOn(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/ItemInteractionResult;",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$lockLiddedSteamerInteraction(
            ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
            InteractionHand hand, BlockHitResult hitResult,
            CallbackInfoReturnable<ItemInteractionResult> cir) {
        boolean handEmpty = player.getItemInHand(hand).isEmpty();
        if (SteamerInteractionRules.decide(this.dimblend$hasLid(state),
                player.isSecondaryUseActive(), handEmpty) == SteamerInteractionRules.Action.BLOCK) {
            // CONSUME (not FAIL): consumesAction() is true, so the caller stops before
            // ItemStack#useOn and the held item cannot be placed or eaten.
            cir.setReturnValue(ItemInteractionResult.CONSUME);
        }
    }

    private boolean dimblend$hasLid(BlockState state) {
        for (Map.Entry<Property<?>, Comparable<?>> entry : state.getValues().entrySet()) {
            if (SteamerInteractionRules.HAS_LID_PROPERTY.equals(entry.getKey().getName())) {
                return Boolean.TRUE.equals(entry.getValue());
            }
        }
        return false;
    }
}