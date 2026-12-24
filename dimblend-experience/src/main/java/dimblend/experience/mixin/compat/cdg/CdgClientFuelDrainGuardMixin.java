package dimblend.experience.mixin.compat.cdg;

import com.jesz.createdieselgenerators.content.diesel_engine.IEngine;
import com.jesz.createdieselgenerators.content.diesel_engine.huge.HugeDieselEngineBlockEntity;
import com.jesz.createdieselgenerators.content.diesel_engine.modular.ModularDieselEngineBlockEntity;
import com.jesz.createdieselgenerators.content.diesel_engine.normal.DieselEngineBlockEntity;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * 三款柴油机的扣油只在服务端生效。
 *
 * <p>CDG 1.3.15 的 {@code tick()} 双端都会 {@code drain(1, EXECUTE)}，客户端会把自己那份油箱副本
 * 提前烧空，于是护目镜误报缺油、运转音淡出。客户端改成 {@code SIMULATE}：油量只由服务端同步；
 * {@code fuelDebt} 照常在循环里减 1，不会累积。</p>
 *
 * <p>字节码（javap -c）：三个 {@code tick()} 各 1 处 {@code drain(int, FluidAction)}，返回值都被丢弃；
 * 接收者类型不同（巨型/普通是 {@code SmartFluidTank}，组合式是 {@code FluidTank}），
 * 所以 target 不写 owner，并且只改 action 实参。</p>
 */
@Mixin({HugeDieselEngineBlockEntity.class, DieselEngineBlockEntity.class, ModularDieselEngineBlockEntity.class})
public abstract class CdgClientFuelDrainGuardMixin {

    @ModifyArg(
            method = "tick()V",
            at = @At(
                    value = "INVOKE",
                    target = "drain(ILnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/neoforged/neoforge/fluids/FluidStack;"),
            index = 1, require = 1, allow = 1)
    private IFluidHandler.FluidAction dimblend$drainOnServerOnly(IFluidHandler.FluidAction action) {
        Level level = ((IEngine) (Object) this).self().getLevel();
        return level == null || level.isClientSide ? IFluidHandler.FluidAction.SIMULATE : action;
    }
}
