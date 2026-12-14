package dimblend.mixin.sable;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelTrackingSystem;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = SubLevelTrackingSystem.class, remap = false)
public abstract class SubLevelTrackingLightMixin {
    @Inject(method = "sendFullSync(Lnet/minecraft/server/level/ServerPlayer;Ldev/ryanhcode/sable/sublevel/ServerSubLevel;Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V",
            at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$flushPlotLight(ServerPlayer player, ServerSubLevel subLevel,
                                         CustomPacketPayload payload, CallbackInfo ci) {
        if (subLevel == null || subLevel.getPlot() == null) {
            return;
        }
        var engine = subLevel.getPlot().getLightEngine();
        for (int pass = 0; pass < 64 && engine.hasLightWork(); pass++) {
            engine.runLightUpdates();
        }
    }
}
