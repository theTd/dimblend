package dimblend.experience.mixin.compat.simulated;

import com.llamalad7.mixinextras.sugar.Local;
import dimblend.experience.compat.simulated.PortableEngineAutomationRules;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 便携式引擎（simulated）拒绝机械手 / FakePlayer 通过方块右键直接存取燃料（2026-12-28，B7）。
 *
 * <p>simulated 1.3.0 字节码核实（{@code PortableEngineBlock#useItemOn}）：
 * 偏移 0–53 判空手+空槽早退，偏移 54–130 处理染料染色，偏移 131 起（{@code AllItems.CREATIVE_BLAZE_CAKE}）
 * 全部为燃料存取逻辑（烈焰蛋糕 / 放入燃料 / 取出燃料）。在偏移 131 之前拦截
 * {@link PortableEngineAutomationRules#isAutomatedPlayer} 并返回 {@code ItemInteractionResult.FAIL}，
 * 既封死 Create 机械手手持燃料插入与空手取出，又完整保留真人手动取放、染色和拆除掉落。</p>
 */
@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.blocks.portable_engine.PortableEngineBlock", remap = false)
public abstract class PortableEngineBlockInteractionMixin {

    @Inject(
            method = "useItemOn(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;"
                    + "Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/ItemInteractionResult;",
            at = @At(
                    value = "FIELD",
                    target = "Lcom/simibubi/create/AllItems;CREATIVE_BLAZE_CAKE:Lcom/tterrag/registrate/util/entry/ItemEntry;",
                    shift = At.Shift.BEFORE),
            cancellable = true,
            require = 1,
            allow = 1)
    private void dimblend$blockAutomatedFuelUse(CallbackInfoReturnable<ItemInteractionResult> cir,
            @Local(argsOnly = true) Player player) {
        if (PortableEngineAutomationRules.isAutomatedPlayer(player)) {
            cir.setReturnValue(ItemInteractionResult.FAIL);
        }
    }
}
