package dimblend.experience.mixin.client.compat.create;

import com.simibubi.create.content.kinetics.base.ShaftVisual;
import com.simibubi.create.content.kinetics.gauge.GaugeBlockEntity;
import com.simibubi.create.content.kinetics.gauge.GaugeVisual;
import dev.engine_room.flywheel.api.instance.Instance;
import dev.engine_room.flywheel.api.visual.DynamicVisual;
import dev.engine_room.flywheel.api.visualization.VisualizationContext;
import dev.engine_room.flywheel.lib.instance.InstanceTypes;
import dev.engine_room.flywheel.lib.instance.TransformedInstance;
import dev.engine_room.flywheel.lib.model.Models;
import dimblend.experience.client.compat.create.EncasedCogwheelPartialModels;
import dimblend.experience.compat.create.GaugeHalfShaftHelper;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 速度表 / 应力表无转轴一侧的安山机壳木板封堵补片（Flywheel 路径，Batch 1231）：
 * 随 {@link GaugeHalfShaftHelper#shaftDirectionOf(GaugeBlockEntity)} 自动贴在无轴端（{@code shaftDir.getOpposite()}），
 * 扳手翻转轴向时下一帧立即切到新的无轴侧，不留黑孔且保留外圈铁框与四角铆钉。
 */
@Mixin(value = GaugeVisual.class, remap = false)
public abstract class GaugeVisualCapMixin extends ShaftVisual<GaugeBlockEntity> {

    @Unique
    private TransformedInstance dimblend$shaftCap;

    @Unique
    private Direction dimblend$capDir;

    protected GaugeVisualCapMixin(
            VisualizationContext context, GaugeBlockEntity blockEntity, float partialTick) {
        super(context, blockEntity, partialTick);
    }

    @Inject(
            method = "<init>(Ldev/engine_room/flywheel/api/visualization/VisualizationContext;"
                    + "Lcom/simibubi/create/content/kinetics/gauge/GaugeBlockEntity;F)V",
            at = @At("TAIL"),
            require = 1,
            allow = 1
    )
    private void dimblend$initShaftCap(
            VisualizationContext context, GaugeBlockEntity blockEntity, float partialTick, CallbackInfo ci) {
        this.dimblend$shaftCap = this.instancerProvider()
                .instancer(InstanceTypes.TRANSFORMED, Models.partial(EncasedCogwheelPartialModels.GAUGE_SHAFT_CAP))
                .createInstance();
        this.dimblend$updateCapOrientation(true);
    }

    @Inject(
            method = "beginFrame(Ldev/engine_room/flywheel/api/visual/DynamicVisual$Context;)V",
            at = @At("HEAD"),
            require = 1,
            allow = 1
    )
    private void dimblend$refreshCapOnFrame(DynamicVisual.Context ctx, CallbackInfo ci) {
        this.dimblend$updateCapOrientation(false);
    }

    @Inject(method = "updateLight(F)V", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$relightShaftCap(float partialTick, CallbackInfo ci) {
        if (this.dimblend$shaftCap != null) {
            this.relight(this.dimblend$shaftCap);
        }
    }

    @Inject(method = "_delete()V", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$deleteShaftCap(CallbackInfo ci) {
        if (this.dimblend$shaftCap != null) {
            this.dimblend$shaftCap.delete();
        }
    }

    @Inject(
            method = "collectCrumblingInstances(Ljava/util/function/Consumer;)V",
            at = @At("TAIL"),
            require = 1,
            allow = 1
    )
    private void dimblend$collectShaftCapCrumbling(Consumer<Instance> consumer, CallbackInfo ci) {
        if (this.dimblend$shaftCap != null) {
            consumer.accept(this.dimblend$shaftCap);
        }
    }

    @Unique
    private void dimblend$updateCapOrientation(boolean force) {
        if (this.dimblend$shaftCap == null) {
            return;
        }
        Direction capDir = GaugeHalfShaftHelper.shaftDirectionOf(this.blockEntity).getOpposite();
        if (!force && capDir == this.dimblend$capDir) {
            return;
        }
        this.dimblend$capDir = capDir;
        BlockPos visualPos = this.getVisualPosition();
        this.dimblend$shaftCap
                .setIdentityTransform()
                .translate(visualPos.getX() + 0.5f, visualPos.getY() + 0.5f, visualPos.getZ() + 0.5f)
                .rotateTo(Direction.SOUTH, capDir)
                .translate(-0.5f, -0.5f, -0.5f)
                .setChanged();
    }
}
