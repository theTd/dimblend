package dimblend.experience.mixin.compat.create;

import java.util.List;

import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.foundation.utility.CreateLang;

import dimblend.experience.compat.create.ClutchCouplingAccessor;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 离合器 / 反向离合器转速匹配耦合（2026-12-28）：{@code tick} / {@code read} / {@code write} /
 * {@code addToGoggleTooltip} 都声明在 {@code KineticBlockEntity}（Mixin 不能对继承方法注入），
 * 故这里统一注入 KineticBlockEntity 并在回调里用 {@link ClutchCouplingAccessor} 判定实例是否为
 * 离合器 BE（普通离合器与 create_connected 反向离合器都继承 ClutchBlockEntity 的字段）。
 */
@Mixin(KineticBlockEntity.class)
public abstract class KineticBlockEntityClutchStateMixin {

    @Unique
    private ClutchCouplingAccessor dimblend$clutch() {
        return (Object) this instanceof ClutchCouplingAccessor accessor ? accessor : null;
    }

    @Inject(method = "write(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$writeCouplingState(CompoundTag tag, HolderLookup.Provider registries,
            boolean clientPacket, CallbackInfo ci) {
        ClutchCouplingAccessor clutch = dimblend$clutch();
        if (clutch != null) {
            tag.putBoolean("dimblend:coupling_rejected", clutch.dimblend$isCouplingRejected());
            tag.putInt("dimblend:reject_ticks", clutch.dimblend$getRejectTicks());
        }
    }

    @Inject(method = "read(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$readCouplingState(CompoundTag tag, HolderLookup.Provider registries,
            boolean clientPacket, CallbackInfo ci) {
        ClutchCouplingAccessor clutch = dimblend$clutch();
        if (clutch != null) {
            // 旧存档没有这两个键：默认未拒绝，不破坏兼容
            clutch.dimblend$setCouplingRejected(tag.contains("dimblend:coupling_rejected")
                    && tag.getBoolean("dimblend:coupling_rejected"));
            clutch.dimblend$setRejectTicks(tag.contains("dimblend:reject_ticks")
                    ? tag.getInt("dimblend:reject_ticks") : 0);
        }
    }

    @Inject(method = "tick()V", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$tickCouplingRejection(CallbackInfo ci) {
        ClutchCouplingAccessor clutch = dimblend$clutch();
        if (clutch != null && clutch.dimblend$isCouplingRejected()) {
            dimblend.experience.compat.create.ClutchCouplingLogic.serverTick((KineticBlockEntity) (Object) this);
        }
    }

    /**
     * Create 6.0.10 字节码核实：{@code KineticBlockEntity#addToGoggleTooltip} 有 3 处 {@code ireturn}
     * （偏移 9/26/49），离合器与反向离合器的应力消耗均配置为 0.0，会从偏移 26 提前返回 false。
     * 必须用 {@code @At("RETURN")} 覆盖全部 3 处返回并在拒绝耦合时强制返回 true，护目镜红字才可达。
     */
    @Inject(method = "addToGoggleTooltip(Ljava/util/List;Z)Z",
            at = @At("RETURN"), cancellable = true, require = 3, allow = 3)
    private void dimblend$addMismatchTooltip(List<Component> tooltip, boolean isPlayerSneaking,
            CallbackInfoReturnable<Boolean> cir) {
        ClutchCouplingAccessor clutch = dimblend$clutch();
        if (clutch != null && clutch.dimblend$isCouplingRejected()) {
            if (!cir.getReturnValueZ()) {
                CreateLang.translate("gui.goggles.kinetic_stats").forGoggles(tooltip);
            }
            tooltip.add(Component.translatable("hud.dimblend_experience.clutch_speed_mismatch")
                    .withStyle(ChatFormatting.RED));
            cir.setReturnValue(true);
        }
    }
}