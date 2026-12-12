package dimblend.experience.mixin.compat.water;

import com.mikoalopex.createfirefightingadd.content.blocks.fire_hose.FireHoseBlockEntity;
import dimblend.experience.compat.water.PipeWaterStatus;
import dimblend.experience.compat.water.WaterFluids;
import dimblend.experience.compat.water.WaterRules;
import net.createmod.catnip.math.BlockFace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 消防水带「直接推入相邻容器」的脏水闸门（Slice 1）。
 *
 * <p>水带端点每 tick 走 {@code tryContainerInteraction(back)}：只要相邻方块暴露流体能力，就按泵速
 * 直接推进去，绕开管网的目标白名单（{@code FluidRoutingWaterMixin} 只管管网终点）。这里在真正
 * {@code pushToContainer} 之前补同一道闸：脏水只能推入 {@link WaterRules#acceptsDirtyPipeWater} 认可的
 * 方块，否则在该面登记拒绝并跳过推送。清水与非水液体一律原样放行。</p>
 *
 * <p>拒绝登记到水带自身的位置：水带的 {@code HoseFluidTransferBehaviour} 继承自
 * {@code FluidTransportBehaviour}，而 {@code PipeBehaviourWaterMixin} 已把拒绝表与同步做在基类上。
 * 这里必须走 {@link PipeWaterStatus#rejectDirect} 而不是 {@link PipeWaterStatus#reject}：直推路径在
 * {@code pumpSide == 1}（泵在水带远端、往水带里打）时不驱动 back 面背压，Create 的
 * {@code PipeConnection#hasPressure()} 恒为 false，用受压面口径登记会导致这条构型下护目镜永不报堵塞。
 * 钉死 {@code require = 1, allow = 1}：addon 若改动推送实现，装包期立即报错而不是静默失效
 * （addon 缺席由 {@code DimBlendMixinPlugin} 的 createfirefightingadd 分支整体跳过）。</p>
 */
@Mixin(FireHoseBlockEntity.class)
public abstract class FireHosePushWaterMixin {

    @Inject(method = "tryContainerInteraction(Lnet/minecraft/core/Direction;)V",
            at = @At(value = "INVOKE",
                    target = "Lcom/mikoalopex/createfirefightingadd/content/blocks/fire_hose/FireHoseBlockEntity;"
                            + "pushToContainer(Lnet/neoforged/neoforge/fluids/capability/IFluidHandler;"
                            + "Lnet/neoforged/neoforge/fluids/capability/IFluidHandler;I)V"),
            cancellable = true, require = 1, allow = 1)
    private void dimblend$gateDirtyContainerPush(Direction back, CallbackInfo ci) {
        FireHoseBlockEntity hose = (FireHoseBlockEntity) (Object) this;
        Level level = hose.getLevel();
        if (level == null) {
            return;
        }
        BlockPos hosePos = hose.getBlockPos();
        BlockPos destination = hosePos.relative(back);
        if (!level.isLoaded(destination)
                || WaterRules.acceptsDirtyPipeWater(WaterFluids.blockId(level.getBlockState(destination)))) {
            return;
        }
        IFluidHandler tank = level.getCapability(Capabilities.FluidHandler.BLOCK, hosePos, back);
        if (tank == null || tank.getTanks() == 0 || !WaterFluids.dirty(tank.getFluidInTank(0))) {
            return;
        }
        PipeWaterStatus.rejectDirect(level, new BlockFace(hosePos, back));
        ci.cancel();
    }
}
