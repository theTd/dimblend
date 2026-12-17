package dimblend.experience.mixin.ignition;

import com.jesz.createdieselgenerators.CDGDataComponents;
import com.jesz.createdieselgenerators.content.tools.lighter.LighterItem;
import com.jesz.createdieselgenerators.content.tools.lighter.LighterState;
import dimblend.experience.compat.cdg.LighterAutoExtinguishRules;
import dimblend.experience.compat.cdg.LighterExtinguishData;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Lit CDG lighters burn for two minutes and then extinguish themselves without closing the cap:
 * the state goes {@code OPEN_IGNITED -> OPEN}, the ignition stamp is cleared and a candle-extinguish
 * sound plays. Both the player-inventory tick path and the dropped-item path share the same rule.
 */
@Pseudo
@Mixin(value = LighterItem.class, remap = false)
abstract class LighterAutoExtinguishMixin {

    @Unique
    private void dimblend$autoExtinguishTick(ItemStack stack, Level level, Entity entity) {
        LighterState state = stack.get(CDGDataComponents.LIGHTER_STATE);
        long now = level.getGameTime();
        if (state == LighterState.OPEN_IGNITED) {
            Long ignitedAt = stack.get(LighterExtinguishData.LIGHTER_IGNITED_AT);
            if (ignitedAt == null || LighterAutoExtinguishRules.shouldResetStamp(ignitedAt, now)) {
                stack.set(LighterExtinguishData.LIGHTER_IGNITED_AT, now);
                return;
            }
            if (LighterAutoExtinguishRules.isExpired(ignitedAt, now)) {
                stack.set(CDGDataComponents.LIGHTER_STATE, LighterState.OPEN);
                stack.remove(LighterExtinguishData.LIGHTER_IGNITED_AT);
                level.playSound(null, entity.getX(), entity.getY(), entity.getZ(),
                        SoundEvents.CANDLE_EXTINGUISH, SoundSource.PLAYERS, 0.5F, 1.0F);
            }
            return;
        }
        if (stack.has(LighterExtinguishData.LIGHTER_IGNITED_AT)) {
            stack.remove(LighterExtinguishData.LIGHTER_IGNITED_AT);
        }
    }

    @Unique
    @Inject(method = "inventoryTick", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$autoExtinguishInInventory(ItemStack stack, Level level, Entity entity, int slot,
            boolean selected, CallbackInfo ci) {
        if (level.isClientSide()) {
            return;
        }
        dimblend$autoExtinguishTick(stack, level, entity);
    }

    @Unique
    @Inject(method = "onEntityItemUpdate", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$autoExtinguishItemEntity(ItemStack stack, ItemEntity itemEntity,
            CallbackInfoReturnable<Boolean> cir) {
        Level level = itemEntity.level();
        if (level.isClientSide()) {
            return;
        }
        dimblend$autoExtinguishTick(stack, level, itemEntity);
    }
}