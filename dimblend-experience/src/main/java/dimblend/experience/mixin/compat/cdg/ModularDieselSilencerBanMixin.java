package dimblend.experience.mixin.compat.cdg;

import com.jesz.createdieselgenerators.content.diesel_engine.EngineUpgrades;
import com.jesz.createdieselgenerators.content.diesel_engine.modular.ModularDieselEngineBlock;
import com.jesz.createdieselgenerators.content.diesel_engine.modular.ModularDieselEngineBlockEntity;
import dimblend.experience.compat.cdg.DieselSculkRules;
import dimblend.experience.compat.cdg.DieselSculkRules.EngineKind;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 批次 1229 N6（玩家决策页细则）：消音器只允许装在小型、单台模块化与大型柴油机上，
 * 禁止装在连组模块化柴油机（{@code height > 1}）上。
 */
@Mixin(ModularDieselEngineBlock.class)
public abstract class ModularDieselSilencerBanMixin {

    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$rejectSilencerOnLinkedModular(
            ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
            InteractionHand hand, BlockHitResult hitResult, CallbackInfoReturnable<ItemInteractionResult> cir) {
        if (stack.isEmpty() || !EngineUpgrades.SILENCER.getItem().is(stack.getItem())) {
            return;
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof ModularDieselEngineBlockEntity modular)) {
            return;
        }
        ModularDieselEngineBlockEntity controller = modular.getControllerBE();
        int length = controller != null ? controller.getHeight() : modular.getHeight();
        if (!DieselSculkRules.canInstallSilencer(EngineKind.MODULAR, length)) {
            cir.setReturnValue(ItemInteractionResult.FAIL);
        }
    }
}
