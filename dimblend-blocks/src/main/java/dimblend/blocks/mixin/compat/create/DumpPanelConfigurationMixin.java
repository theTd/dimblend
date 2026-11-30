package dimblend.blocks.mixin.compat.create;

import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlockEntity;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelConfigurationPacket;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelPosition;
import dimblend.blocks.compat.deployer.DumpPanelBehaviour;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Create's factory panel screen packet writes fields directly, outside the value-settings hooks. */
@Mixin(value = FactoryPanelConfigurationPacket.class, remap = false)
public abstract class DumpPanelConfigurationMixin {
    @Shadow @Final
    private FactoryPanelPosition position;

    @Inject(method = "applySettings(Lnet/minecraft/server/level/ServerPlayer;Lcom/simibubi/create/content/logistics/factoryBoard/FactoryPanelBlockEntity;)V",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend_blocks$validateDumpPanel(ServerPlayer player, FactoryPanelBlockEntity blockEntity,
            CallbackInfo ci) {
        if (blockEntity.panels.get(this.position.slot()) instanceof DumpPanelBehaviour panel
                && !panel.canConfigure(player)) {
            ci.cancel();
        }
    }
}
