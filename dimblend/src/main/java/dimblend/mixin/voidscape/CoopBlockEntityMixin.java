package dimblend.mixin.voidscape;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dimblend.compat.VoidscapeCoopEggs;
import dimblend.compat.VoidscapeTankRules;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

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

    /** 构造器里 {@code new FluidTank(10000, ...)} 的容量实参（offset 38，全类唯一一处 10000）：10000 → 1000。 */
    @ModifyConstant(
            method = "<init>(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V",
            constant = @Constant(intValue = 10000),
            remap = false,
            require = 1,
            allow = 1)
    private int dimblend$shrinkFluidTankCapacity(int original) {
        return VoidscapeTankRules.SHRUNK_CAPACITY_MB;
    }

    /** 旧存档里超过 1000 mB 的存量在 {@code readFromNBT} 之后抽掉，避免超容 {@code fill} 返回负数。 */
    @Inject(
            method = "loadAdditional(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V",
            at = @At("TAIL"),
            remap = false,
            require = 1,
            allow = 1)
    private void dimblend$clampLoadedFluid(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        VoidscapeTankRules.clampLoadedFluid(this);
    }
}