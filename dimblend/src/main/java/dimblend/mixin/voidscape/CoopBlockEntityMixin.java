package dimblend.mixin.voidscape;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dimblend.compat.VoidscapeCoopEggs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Voidscape 鸡窝产蛋随机化：{@code CoopBlockEntity.tick} 里唯一一处
 * {@code new ItemStack(Items.EGG)}（构造器 {@code ItemStack(ItemLike)}，Voidscape 1.9.588
 * 字节码已核对）换成从 {@link VoidscapeCoopEggs#pick} 的产蛋池里等概率取一件。
 *
 * <p>用 MixinExtras {@code @WrapOperation} 包 {@code NEW}：原来的 {@code new} 会被替换成
 * handler 返回的实例，原构造参数（{@code Items.EGG}）作为 {@code itemLike} 传入但不再参与；
 * 方法名与描述符钉死、{@code require = 1, allow = 1}，目标一改就是启动期硬失败。</p>
 *
 * <p>目标在 {@code localRuntime} 里、编译期不可见，故用 {@code targets} 字符串 +
 * {@code remap = false}。</p>
 */
@Mixin(targets = "tamaized.voidscape.block.entity.CoopBlockEntity", remap = false)
public abstract class CoopBlockEntityMixin {

    @WrapOperation(
            method = "tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/entity/BlockEntity;)V",
            at = @At(
                    value = "NEW",
                    target = "(Lnet/minecraft/world/level/ItemLike;)Lnet/minecraft/world/item/ItemStack;"),
            require = 1,
            allow = 1)
    private static ItemStack dimblend$producePoolEgg(
            ItemLike itemLike,
            Operation<ItemStack> original,
            @Local(argsOnly = true) Level level) {
        return original.call(VoidscapeCoopEggs.pick(level.getRandom()));
    }
}