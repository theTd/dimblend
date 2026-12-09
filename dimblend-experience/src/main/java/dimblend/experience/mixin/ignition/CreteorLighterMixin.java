package dimblend.experience.mixin.ignition;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.cdg.LighterParity;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = {
        "cn.leolezury.eternalstarlight.common.entity.living.monster.Creteor",
        "cn.leolezury.eternalstarlight.common.entity.living.monster.TinyCreteor"
}, remap = false)
abstract class CreteorLighterMixin {
    @Unique
    private static final String DIMBLEND_INTERACT = "mobInteract(Lnet/minecraft/world/entity/player/Player;"
            + "Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;";

    @WrapOperation(method = DIMBLEND_INTERACT, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/tags/TagKey;)Z"), require = 1, allow = 1)
    private boolean dimblend$acceptLitLighter(ItemStack held, TagKey<Item> tag, Operation<Boolean> original, Player player) {
        return LighterParity.isLighter(held) ? LighterParity.isLitLighter(held, player.level()) : original.call(held, tag);
    }

    @ModifyExpressionValue(method = DIMBLEND_INTERACT, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;isDamageableItem()Z"), require = 1, allow = 1)
    private boolean dimblend$useIgnitionCost(boolean damageable, Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        return damageable || LighterParity.isLighter(held) || held.is(Items.FLINT_AND_STEEL);
    }
}
