package dimblend.experience.mixin.client.compat.create;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.AllPartialModels;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityVisual;
import com.simibubi.create.content.kinetics.base.RotatingInstance;
import com.simibubi.create.content.kinetics.base.SingleAxisRotatingVisual;
import com.simibubi.create.content.kinetics.gauge.GaugeBlockEntity;
import dev.engine_room.flywheel.api.instance.InstanceType;
import dev.engine_room.flywheel.api.instance.Instancer;
import dev.engine_room.flywheel.api.instance.InstancerProvider;
import dev.engine_room.flywheel.api.model.Model;
import dev.engine_room.flywheel.api.visual.TickableVisual;
import dev.engine_room.flywheel.api.visualization.VisualizationContext;
import dev.engine_room.flywheel.lib.model.Models;
import dimblend.experience.compat.create.GaugeHalfShaftHelper;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 应力表 / 转速表单端半轴的 Flywheel 视觉适配：
 * <ol>
 *   <li>构造期将 {@link GaugeBlockEntity} 的整根轴替换为 {@link AllPartialModels#SHAFT_HALF}，
 *       并由 {@code Direction.SOUTH} 旋向唯一带轴端；</li>
 *   <li>每次 {@code update}/{@code tick} 检测带轴方向是否被扳手翻转，变动时立即刷新实例朝向。</li>
 * </ol>
 */
@Mixin(value = SingleAxisRotatingVisual.class, remap = false)
public abstract class SingleAxisGaugeVisualMixin extends KineticBlockEntityVisual<KineticBlockEntity> {

    @Shadow
    @Final
    protected RotatingInstance rotatingModel;

    @Unique
    private Direction dimblend$renderedGaugeShaftDir;

    protected SingleAxisGaugeVisualMixin(
            VisualizationContext context, KineticBlockEntity blockEntity, float partialTick) {
        super(context, blockEntity, partialTick);
    }

    @WrapOperation(
            method = "<init>(Ldev/engine_room/flywheel/api/visualization/VisualizationContext;"
                    + "Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;"
                    + "FLnet/minecraft/core/Direction;Ldev/engine_room/flywheel/api/model/Model;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Ldev/engine_room/flywheel/api/instance/InstancerProvider;instancer("
                            + "Ldev/engine_room/flywheel/api/instance/InstanceType;"
                            + "Ldev/engine_room/flywheel/api/model/Model;)"
                            + "Ldev/engine_room/flywheel/api/instance/Instancer;"
            ),
            require = 1,
            allow = 1
    )
    private Instancer<?> dimblend$swapGaugeShaftToHalf(
            InstancerProvider provider, InstanceType<?> type, Model model, Operation<Instancer<?>> original) {
        if (this.blockEntity instanceof GaugeBlockEntity) {
            return original.call(provider, type, Models.partial(AllPartialModels.SHAFT_HALF));
        }
        return original.call(provider, type, model);
    }

    @WrapOperation(
            method = "<init>(Ldev/engine_room/flywheel/api/visualization/VisualizationContext;"
                    + "Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;"
                    + "FLnet/minecraft/core/Direction;Ldev/engine_room/flywheel/api/model/Model;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/simibubi/create/content/kinetics/base/RotatingInstance;rotateToFace("
                            + "Lnet/minecraft/core/Direction;Lnet/minecraft/core/Direction$Axis;)"
                            + "Lcom/simibubi/create/content/kinetics/base/RotatingInstance;"
            ),
            require = 1,
            allow = 1
    )
    private RotatingInstance dimblend$orientGaugeHalfShaft(
            RotatingInstance instance, Direction from, Direction.Axis axis, Operation<RotatingInstance> original) {
        if (this.blockEntity instanceof GaugeBlockEntity gauge) {
            Direction shaftDir = GaugeHalfShaftHelper.shaftDirectionOf(gauge);
            this.dimblend$renderedGaugeShaftDir = shaftDir;
            instance.rotation.identity();
            return instance.rotateToFace(Direction.SOUTH, shaftDir);
        }
        return original.call(instance, from, axis);
    }

    @Inject(method = "update(F)V", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$syncGaugeHalfShaftOnUpdate(float pt, CallbackInfo ci) {
        dimblend$refreshGaugeShaftOrientation();
    }

    @Inject(method = "tick(Ldev/engine_room/flywheel/api/visual/TickableVisual$Context;)V",
            at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$syncGaugeHalfShaftOnTick(TickableVisual.Context context, CallbackInfo ci) {
        dimblend$refreshGaugeShaftOrientation();
    }

    @Unique
    private void dimblend$refreshGaugeShaftOrientation() {
        if (!(this.blockEntity instanceof GaugeBlockEntity gauge)) {
            return;
        }
        Direction shaftDir = GaugeHalfShaftHelper.shaftDirectionOf(gauge);
        if (shaftDir != this.dimblend$renderedGaugeShaftDir) {
            this.dimblend$renderedGaugeShaftDir = shaftDir;
            this.rotatingModel.rotation.identity();
            this.rotatingModel
                    .rotateToFace(Direction.SOUTH, shaftDir)
                    .setup(this.blockEntity)
                    .setPosition(this.getVisualPosition())
                    .setChanged();
        }
    }
}
