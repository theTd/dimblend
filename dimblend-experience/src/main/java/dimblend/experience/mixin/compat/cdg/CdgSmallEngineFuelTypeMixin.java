package dimblend.experience.mixin.compat.cdg;

import com.jesz.createdieselgenerators.content.diesel_engine.EngineTypes;
import com.jesz.createdieselgenerators.fuel_type.FuelType;
import com.jesz.createdieselgenerators.fuel_type.FuelType.PerEngineProperties;
import dimblend.experience.compat.cdg.CdgSmallEngineBalance;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 最小柴油引擎的燃料额定值改为单台模块柴油引擎的一半，对所有燃料（含数据包新增）生效。
 *
 * <p>{@code normal} 字段对外只有三个出口：{@code normal()} 与两个 {@code getGenerated} 重载。
 * CDG 1.3.15 字节码（{@code javap -c}）：{@code normal()} 仅 1 个 {@code areturn}；两个
 * {@code getGenerated} 各有 3 个 {@code areturn}，依次返回 huge（offset 11）/ modular（23）/
 * normal（28），所以用 {@code ordinal = 2} 只改最后的 normal 分支，另两台引擎不受影响。</p>
 */
@Mixin(FuelType.class)
public abstract class CdgSmallEngineFuelTypeMixin {

    @Shadow
    @Final
    private PerEngineProperties normal;

    @Shadow
    @Final
    private PerEngineProperties modular;

    @Inject(method = "normal()Lcom/jesz/createdieselgenerators/fuel_type/FuelType$PerEngineProperties;",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$halveNormal(CallbackInfoReturnable<PerEngineProperties> cir) {
        cir.setReturnValue(CdgSmallEngineBalance.smallEngine(normal, modular));
    }

    @Inject(method = "getGenerated(Lnet/minecraft/world/level/block/entity/BlockEntity;)"
            + "Lcom/jesz/createdieselgenerators/fuel_type/FuelType$PerEngineProperties;",
            at = @At(value = "RETURN", ordinal = 2), cancellable = true, require = 1, allow = 1)
    private void dimblend$halveForBlockEntity(BlockEntity be, CallbackInfoReturnable<PerEngineProperties> cir) {
        cir.setReturnValue(CdgSmallEngineBalance.smallEngine(normal, modular));
    }

    @Inject(method = "getGenerated(Lcom/jesz/createdieselgenerators/content/diesel_engine/EngineTypes;)"
            + "Lcom/jesz/createdieselgenerators/fuel_type/FuelType$PerEngineProperties;",
            at = @At(value = "RETURN", ordinal = 2), cancellable = true, require = 1, allow = 1)
    private void dimblend$halveForEngineType(EngineTypes engine, CallbackInfoReturnable<PerEngineProperties> cir) {
        cir.setReturnValue(CdgSmallEngineBalance.smallEngine(normal, modular));
    }
}
