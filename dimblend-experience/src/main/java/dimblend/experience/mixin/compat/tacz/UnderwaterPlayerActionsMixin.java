package dimblend.experience.mixin.compat.tacz;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 双端玩家动作的空手视图：攻击、采掘速度、工具判定与攻速。
 *
 * <p>这些方法在 {@code @WrapMethod} 里开作用域，因此方法体内任何
 * {@code getMainHandItem}/{@code getWeaponItem}/{@code getDestroySpeed} 的读取都按空手跑。
 * 属性修饰不会因为"读手为空"自动消失：{@link UnderwaterGunHands#adjustAttribute}
 * 只在同作用域内剔除被隐藏那只手贡献的 {@code ATTRIBUTE_MODIFIERS}，并按住原版计算顺序重算。</p>
 *
 * <p>{@code Inventory#getDestroySpeed} 与 {@code Inventory#getSelected} 直接读原始槽位，
 * 所以额外用 {@code @WrapOperation} 替换成空手物品；否则"拿枪挖石头"仍会拿到枪的采集速度。</p>
 */
@Mixin(Player.class)
public abstract class UnderwaterPlayerActionsMixin {

    @WrapMethod(method = "attack(Lnet/minecraft/world/entity/Entity;)V", require = 1, allow = 1)
    private void dimblend$attackWithEmptyHands(Entity target, Operation<Void> original) {
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter((Player) (Object) this);
        try {
            original.call(target);
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }

    @WrapOperation(
            method = "attack(Lnet/minecraft/world/entity/Entity;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/player/Player;"
                            + "getAttributeValue(Lnet/minecraft/core/Holder;)D"),
            require = 2,
            allow = 2)
    private double dimblend$attackDamageWithoutGun(Player player, Holder<Attribute> attribute,
            Operation<Double> original) {
        return UnderwaterGunHands.adjustAttribute(player, attribute, original.call(player, attribute));
    }

    @WrapMethod(
            method = "getDestroySpeed(Lnet/minecraft/world/level/block/state/BlockState;)F",
            require = 1,
            allow = 1)
    private float dimblend$destroySpeedWithEmptyHands(BlockState state, Operation<Float> original) {
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter((Player) (Object) this);
        try {
            return original.call(state);
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }

    @WrapMethod(
            method = "interactOn(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/InteractionHand;)"
                    + "Lnet/minecraft/world/InteractionResult;",
            require = 1,
            allow = 1)
    private InteractionResult dimblend$interactOnWithEmptyHands(Entity entity, InteractionHand hand,
            Operation<InteractionResult> original) {
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter((Player) (Object) this);
        try {
            return original.call(entity, hand);
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }

    @WrapMethod(
            method = "getDigSpeed(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)F",
            require = 1,
            allow = 1)
    private float dimblend$digSpeedWithEmptyHands(BlockState state, BlockPos pos, Operation<Float> original) {
        Player player = (Player) (Object) this;
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter(player);
        try {
            return original.call(state, pos);
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }

    @WrapOperation(
            method = "getDigSpeed(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)F",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/player/Inventory;"
                            + "getDestroySpeed(Lnet/minecraft/world/level/block/state/BlockState;)F"),
            require = 1,
            allow = 1)
    private float dimblend$emptyHandDestroySpeed(Inventory inventory, BlockState state, Operation<Float> original) {
        if (UnderwaterGunHands.hidesMainHandInScope((Player) (Object) this)) {
            return ItemStack.EMPTY.getDestroySpeed(state);
        }
        return original.call(inventory, state);
    }

    @WrapOperation(
            method = "getDigSpeed(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)F",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/player/Player;"
                            + "getAttributeValue(Lnet/minecraft/core/Holder;)D"),
            require = 2,
            allow = 2)
    private double dimblend$digAttributesWithoutGun(Player player, Holder<Attribute> attribute,
            Operation<Double> original) {
        return UnderwaterGunHands.adjustAttribute(player, attribute, original.call(player, attribute));
    }

    @WrapMethod(
            method = "hasCorrectToolForDrops(Lnet/minecraft/world/level/block/state/BlockState;)Z",
            require = 1,
            allow = 1)
    private boolean dimblend$toolCheckWithEmptyHands(BlockState state, Operation<Boolean> original) {
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter((Player) (Object) this);
        try {
            return original.call(state);
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }

    @WrapOperation(
            method = "hasCorrectToolForDrops(Lnet/minecraft/world/level/block/state/BlockState;)Z",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/player/Inventory;getSelected()"
                            + "Lnet/minecraft/world/item/ItemStack;"),
            require = 1,
            allow = 1)
    private ItemStack dimblend$emptySelectedStack(Inventory inventory, Operation<ItemStack> original) {
        if (UnderwaterGunHands.hidesMainHandInScope((Player) (Object) this)) {
            return ItemStack.EMPTY;
        }
        return original.call(inventory);
    }

    @WrapMethod(method = "getCurrentItemAttackStrengthDelay()F", require = 1, allow = 1)
    private float dimblend$attackSpeedWithEmptyHands(Operation<Float> original) {
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter((Player) (Object) this);
        try {
            return original.call();
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }

    @WrapOperation(
            method = "getCurrentItemAttackStrengthDelay()F",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/player/Player;"
                            + "getAttributeValue(Lnet/minecraft/core/Holder;)D"),
            require = 1,
            allow = 1)
    private double dimblend$attackSpeedAttributesWithoutGun(Player player, Holder<Attribute> attribute,
            Operation<Double> original) {
        return UnderwaterGunHands.adjustAttribute(player, attribute, original.call(player, attribute));
    }
}
