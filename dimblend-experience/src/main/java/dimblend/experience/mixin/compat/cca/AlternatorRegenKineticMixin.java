package dimblend.experience.mixin.compat.cca;

import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import dimblend.experience.compat.cca.AlternatorRegenAccess;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 交流发电机再生状态的同步与源转速（2026-12-28，Item 8）。目标为 Create 的
 * {@code KineticBlockEntity}（与 {@code AlternatorLatchSyncMixin} 同例），handler 以
 * instanceof {@link AlternatorRegenAccess} 限定 CCA 交流发电机，本类不直接引用 CCA 类。
 */
@Mixin(KineticBlockEntity.class)
public abstract class AlternatorRegenKineticMixin {

    @Unique
    private static final String dimblend$TAG_MOUNTED = "DimblendRegenMounted";
    @Unique
    private static final String dimblend$TAG_ACTIVE = "DimblendRegenActive";
    @Unique
    private static final String dimblend$TAG_RPM = "DimblendRegenRpm";
    @Unique
    private static final String dimblend$TAG_SPEED = "DimblendRegenSpeedMs";

    /** 贴装且正在再生时，getGeneratedSpeed() 返回 regenRpm（否则走原版 0）。 */
    @Inject(method = "getGeneratedSpeed()F", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$regenGeneratedSpeed(CallbackInfoReturnable<Float> cir) {
        if ((Object) this instanceof AlternatorRegenAccess access
                && access.dimblend$isBogeyMounted()
                && access.dimblend$getRegenRpm() > 0.0F) {
            cir.setReturnValue(access.dimblend$getRegenRpm());
        }
    }

    @Inject(method = "write", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$writeRegenToClientPacket(CompoundTag compound, HolderLookup.Provider registries,
            boolean clientPacket, CallbackInfo ci) {
        if (!clientPacket || !((Object) this instanceof AlternatorRegenAccess access)) {
            return;
        }
        compound.putBoolean(dimblend$TAG_MOUNTED, access.dimblend$isBogeyMounted());
        compound.putBoolean(dimblend$TAG_ACTIVE, access.dimblend$isRegenActive());
        compound.putFloat(dimblend$TAG_RPM, access.dimblend$getRegenRpm());
        compound.putDouble(dimblend$TAG_SPEED, access.dimblend$getBogeySpeedMs());
    }

    @Inject(method = "read", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$readRegenFromClientPacket(CompoundTag compound, HolderLookup.Provider registries,
            boolean clientPacket, CallbackInfo ci) {
        if (!clientPacket || !((Object) this instanceof AlternatorRegenAccess access)) {
            return;
        }
        access.dimblend$applyRegenClientSync(compound.getBoolean(dimblend$TAG_MOUNTED),
                compound.getBoolean(dimblend$TAG_ACTIVE), compound.getFloat(dimblend$TAG_RPM),
                compound.getDouble(dimblend$TAG_SPEED));
    }
}