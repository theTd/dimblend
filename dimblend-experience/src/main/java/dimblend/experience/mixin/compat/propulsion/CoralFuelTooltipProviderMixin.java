package dimblend.experience.mixin.compat.propulsion;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 清除 createpropulsion 的珊瑚燃料物品提示（2026-12-28，Item 7）：Shift 展开的
 * 旧 FE/mB 换算表来自 {@code CoralFuelTooltipProvider}，燃料电池重做后不再用珊瑚流体的
 * 换算速率，整个 {@code addText} 直接取消（保留模组本体其它 tooltip 逻辑）。
 * 客户端类：plugin 按 {@code createpropulsion} 在场 + 目标类字节码存在性双门控；
 * 专用服务端类不在场时该 mixin 不应用。
 */
@Pseudo
@Mixin(targets = "dev.propulsionteam.propulsionsimulated.client.tooltip.CoralFuelTooltipProvider", remap = false)
public abstract class CoralFuelTooltipProviderMixin {

    @Inject(
            method = "addText(Lnet/neoforged/neoforge/event/entity/player/ItemTooltipEvent;Ljava/util/List;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1)
    private void dimblend$suppressLegacyCoralRates(ItemTooltipEvent event, List<Component> tooltip,
            CallbackInfo ci) {
        ci.cancel();
    }
}