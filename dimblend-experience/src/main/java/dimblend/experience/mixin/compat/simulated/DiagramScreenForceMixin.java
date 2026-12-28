package dimblend.experience.mixin.compat.simulated;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.ryanhcode.sable.api.physics.force.ForceGroup;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dimblend.experience.compat.simulated.DiagramForceDisplayRules;
import java.util.Iterator;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 结构图解：漂浮力 + 气球浮力合并为「浮力」，不列磁力。
 *
 * <p>目标取自 {@code create-aeronautics-bundled-1.21.1-1.3.0.jar} 内嵌的 simulated 1.3.0，
 * {@code javap -p -c} 实测：</p>
 * <ul>
 *   <li>{@code open} 是唯一写入 {@code config} 的地方，且早于 {@code setScreen}/{@code init}；</li>
 *   <li>{@code updateData} 只有一条 {@code putfield serverData}，箭头、计数与提示都读它；</li>
 *   <li>{@code addForceToggleWidgets} 把注册表存成 {@code Iterable}，偏移 17 处唯一一次
 *       {@code java/lang/Iterable.iterator()}，行号在循环体内递增。</li>
 * </ul>
 */
@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.entities.diagram.screen.DiagramScreen", remap = false)
public abstract class DiagramScreenForceMixin {

    @Inject(
            method = "open(Ldev/simulated_team/simulated/content/entities/diagram/DiagramEntity;"
                    + "Ldev/simulated_team/simulated/content/entities/diagram/DiagramConfig;"
                    + "Ldev/ryanhcode/sable/sublevel/SubLevel;)V",
            at = @At("HEAD"), require = 1, allow = 1, remap = false)
    private static void dimblend$normalizeEnabledGroups(@Coerce Object diagram, @Coerce Object config,
            SubLevel subLevel, CallbackInfo ci) {
        DiagramConfigAccessor access = (DiagramConfigAccessor) config;
        List<ResourceLocation> enabled = access.dimblend$enabledForceGroups();
        List<ResourceLocation> normalized = DiagramForceDisplayRules.normalizeEnabledGroups(enabled);
        if (!normalized.equals(enabled)) {
            // 整体替换而非原地修改：从 NBT 解码出来的列表是 List.copyOf 的不可变列表。
            access.dimblend$setEnabledForceGroups(normalized);
        }
    }

    @Inject(
            method = "updateData(Ldev/simulated_team/simulated/network/packets/contraption_diagram/DiagramDataPacket;)V",
            at = @At("HEAD"), require = 1, allow = 1, remap = false)
    private void dimblend$mergeBuoyancy(@Coerce Object data, CallbackInfo ci) {
        DiagramDataPacketAccessor access = (DiagramDataPacketAccessor) data;
        access.dimblend$setForces(DiagramForceDisplayRules.mergeForceData(access.dimblend$forces()));
    }

    @ModifyExpressionValue(
            method = "addForceToggleWidgets(II)V",
            at = @At(value = "INVOKE", target = "Ljava/lang/Iterable;iterator()Ljava/util/Iterator;"),
            require = 1, allow = 1, remap = false)
    private Iterator<ForceGroup> dimblend$skipHiddenGroups(Iterator<ForceGroup> groups) {
        return DiagramForceDisplayRules.visibleGroups(groups);
    }
}
