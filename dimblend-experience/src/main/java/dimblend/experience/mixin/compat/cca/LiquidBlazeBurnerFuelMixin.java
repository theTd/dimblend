package dimblend.experience.mixin.compat.cca;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.mrh0.createaddition.blocks.liquid_blaze_burner.LiquidBlazeBurnerBlockEntity;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

/**
 * Create Crafts & Additions 的液体烈焰人炉：容量 1000mB、拒绝一切固体燃料。
 *
 * <p>用户口径（2026-11-25）：液体炉既然只烧流体，就别再做「塞固体燃料也能烧」的降级路径——
 * 原版 {@code tryUpdateFuel} 里固体燃料（煤炭/木炭/烈焰蛋糕/热冰…）能改写 {@code activeFuel}
 * 与燃烧时间，等于把液体炉当成普通烈焰人炉用，破坏了「液体燃料专用」的设计。</p>
 *
 * <p>三处改动（{@code javap -p -c} 核实）：</p>
 * <ul>
 *   <li>{@code createInventory}：{@code sipush 4000}（{@code MAX_HEAT_CAPACITY} 被内联）
 *       → {@code 1000}，油箱容量 1000mB；</li>
 *   <li>{@code read} TAIL：老存档里 4000mB 的存量要夹到 1000，否则 tank 的 amount 会超过
 *       新容量（{@code FluidTank} 反序列化不按容量夹）；</li>
 *   <li>{@code tryUpdateFuel} HEAD：整体取消，直接转给 {@code tryUpdateLiquid}
 *       （液体燃料路径）。创造模式烈焰蛋糕在 {@code tryInsert} 里更早处理，不经过这里，
 *       保持原样。</li>
 * </ul>
 *
 * <p>{@code tryUpdateLiquid} 是 {@code private}：用 {@code @Shadow} 拿到（同一目标类内合并后
 * 就是普通 INVOKESPECIAL，不需要反射）。</p>
 */
@Pseudo
@Mixin(value = LiquidBlazeBurnerBlockEntity.class, remap = false)
public abstract class LiquidBlazeBurnerFuelMixin {

    /** 新容量（mB）。 */
    private static final int dimblend$CAPACITY_MB = 1000;

    @Shadow
    protected FluidTank tankInventory;

    @Shadow
    private boolean tryUpdateLiquid(ItemStack stack, boolean simulate) {
        throw new AssertionError("shadow");
    }

    @ModifyConstant(method = "createInventory", constant = @Constant(intValue = 4000),
            remap = false, require = 1, allow = 1)
    private int dimblend$shrinkTankTo1000(int original) {
        return dimblend$CAPACITY_MB;
    }

    @Inject(method = "read", at = @At("TAIL"), remap = false, require = 1, allow = 1)
    private void dimblend$clampLoadedFuel(CompoundTag tag, HolderLookup.Provider registries,
            boolean clientPacket, CallbackInfo ci) {
        if (this.tankInventory == null) {
            return;
        }
        int amount = this.tankInventory.getFluidAmount();
        if (amount > dimblend$CAPACITY_MB) {
            this.tankInventory.drain(amount - dimblend$CAPACITY_MB, IFluidHandler.FluidAction.EXECUTE);
        }
    }

    @Inject(method = "tryUpdateFuel", at = @At("HEAD"), cancellable = true, remap = false,
            require = 1, allow = 1)
    private void dimblend$onlyLiquidFuel(ItemStack stack, boolean doNotConsume, boolean forceOverflow,
            CallbackInfoReturnable<Boolean> cir) {
        // 固体燃料一律走「当液体试一下」：不是液体就是 false，不再改 activeFuel / burnTime。
        cir.setReturnValue(this.tryUpdateLiquid(stack, doNotConsume));
    }
}
