package dimblend.experience.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dimblend.experience.water.SurvivalWaterlogRules;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;

/**
 * 发射器倾倒水生生物桶（{@code MobBucketItem}）时的余物替换：与玩家手持口径对齐，
 * 鱼放出且不出水后，发射器槽位保留一桶肮脏水质的水桶，而不是原版硬编码的空桶。
 */
@Mixin(DefaultDispenseItemBehavior.class)
public abstract class DispenserMobBucketRemainderMixin {

    @WrapMethod(method = "consumeWithRemainder(Lnet/minecraft/core/dispenser/BlockSource;"
            + "Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)"
            + "Lnet/minecraft/world/item/ItemStack;")
    private ItemStack dimblend$dirtyMobBucketRemainder(BlockSource blockSource, ItemStack stack,
            ItemStack remainder, Operation<ItemStack> original) {
        if (remainder.is(Items.BUCKET)
                && stack.getItem() instanceof BucketItem bucket
                && SurvivalWaterlogRules.suppressesMobBucketWater(bucket, null)) {
            return original.call(blockSource, stack, SurvivalWaterlogRules.dirtyWaterBucket());
        }
        return original.call(blockSource, stack, remainder);
    }
}
