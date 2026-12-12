package dimblend.experience.mixin.compat.water;

import java.util.List;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.content.equipment.goggles.GoggleOverlayRenderer;
import com.simibubi.create.content.fluids.FluidTransportBehaviour;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import dev.minhnh.yetanotherthirst.core.purity.WaterPurity;
import dimblend.experience.compat.water.FilterWaterStatus;
import dimblend.experience.compat.water.FireHoseWaterStatus;
import dimblend.experience.compat.water.PipeWaterStatus;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = GoggleOverlayRenderer.class, remap = false)
public abstract class GoggleWaterOverlayMixin {

    @WrapOperation(method = "renderOverlay", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/api/equipment/goggles/IHaveGoggleInformation;addToGoggleTooltip(Ljava/util/List;Z)Z"),
            require = 1, allow = 1)
    private static boolean dimblend$showWaterStatus(IHaveGoggleInformation provider, List<Component> tooltip,
            boolean sneaking, Operation<Boolean> original, @Local BlockHitResult hit) {
        boolean shown = original.call(provider, tooltip, sneaking);
        if (provider instanceof FilterWaterStatus filter && filter.dimblend$isSaturated()) {
            tooltip.add(Component.literal("    ").append(Component.translatable("tooltip.dimblend_experience.filter_saturated")));
            return true;
        }
        // 消防水带用 FireHoseGogglesWaterMixin 的专用文案，通用管线状态不要再叠一行。
        if (provider instanceof FireHoseWaterStatus) {
            return shown;
        }
        if (provider instanceof SmartBlockEntity block
                && block.getBehaviour(FluidTransportBehaviour.TYPE) instanceof PipeWaterStatus pipe) {
            var offset = hit.getLocation().subtract(Vec3.atCenterOf(hit.getBlockPos()));
            Direction port = Direction.getNearest(offset.x, offset.y, offset.z);
            int mask = (1 << port.get3DDataValue()) | (1 << hit.getDirection().get3DDataValue());
            if ((pipe.dimblend$blockedWaterFaces() & mask) != 0) {
                tooltip.add(Component.literal("    ").append(Component.translatable("tooltip.dimblend_experience.dirty_water_clogged")));
                shown = true;
            }
            if (pipe.dimblend$extractedPurity() >= 0) {
                tooltip.add(Component.literal("    ").append(WaterPurity.purityComponent(pipe.dimblend$extractedPurity())));
                shown = true;
            }
        }
        return shown;
    }
}
