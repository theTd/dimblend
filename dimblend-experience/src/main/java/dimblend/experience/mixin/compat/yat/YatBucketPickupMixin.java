package dimblend.experience.mixin.compat.yat;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import dev.minhnh.yetanotherthirst.core.purity.WaterPurity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** YAT 1.5.2 intercepts right click before BucketItem.use and stamps after pickup. */
@Mixin(targets = "dev.minhnh.yetanotherthirst.NeoForgeGameEvents", remap = false)
public abstract class YatBucketPickupMixin {
    @WrapOperation(method = "onRightClickItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/BucketPickup;pickupBlock(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/item/ItemStack;"),
            require = 1, allow = 1)
    private static ItemStack dimblend$before(BucketPickup pickup, Player player, LevelAccessor world, BlockPos pos,
            BlockState state, Operation<ItemStack> original, @Share("grade") LocalIntRef grade) {
        grade.set(WaterPurity.getBlockPurity((Level) world, pos));
        return original.call(pickup, player, world, pos, state);
    }

    @WrapOperation(method = "onRightClickItem", at = @At(value = "INVOKE", ordinal = 0,
            target = "Ldev/minhnh/yetanotherthirst/core/purity/WaterPurity;addPurity(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/item/ItemStack;"),
            require = 1, allow = 1)
    private static ItemStack dimblend$after(ItemStack filled, Level level, BlockPos pos,
            Operation<ItemStack> original, @Share("grade") LocalIntRef grade) {
        return WaterPurity.addPurity(filled, grade.get());
    }
}
