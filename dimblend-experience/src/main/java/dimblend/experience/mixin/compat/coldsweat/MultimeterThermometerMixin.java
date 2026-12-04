package dimblend.experience.mixin.compat.coldsweat;

import com.momosoftworks.coldsweat.common.capability.temperature.PlayerTempCap;
import dimblend.experience.compat.multimeter.MultimeterCharm;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 万用表 = 体温计等价（2026-12-04）。
 *
 * <p>ColdSweat 的热键「显示世界温度」由 {@code PlayerTempCap#calculateHudVisibility}
 * 每客户端 tick 重算：体温计在 Curios {@code charm} 槽（或特定配置下主手）才把
 * {@code showWorldTemp} 置真。这里在它算完后补一刀：万用表在 charm 槽时同样置真，
 * 于是世界温度量规与万用表 HUD 一起出现（HUD 的几何就挂在量规右侧）。
 * <b>只动 {@code showWorldTemp}</b>，不动 {@code showBodyTemp}、不改 ColdSweat 的
 * 配置选项、不去碰 Serene Seasons 的季节白名单。</p>
 *
 * <p>{@code calculateHudVisibility} 是目标类自己的 public 方法、单出口
 * {@code return}，{@code @At("TAIL")} 安全；{@code remap = false} 因为目标是
 * third-party 类（ColdSweat 未做 official mapping）。类加载由 mixin JSON 分桶 +
 * 插件 {@code cold_sweat && curios} 双门守卫。</p>
 */
@Pseudo
@Mixin(value = PlayerTempCap.class, remap = false)
public abstract class MultimeterThermometerMixin {

    @Inject(method = "calculateHudVisibility(Lnet/minecraft/world/entity/player/Player;)V",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$multimeterCountsAsThermometer(Player player, CallbackInfo ci) {
        if (MultimeterCharm.isEquipped(player)) {
            ((PlayerTempCap) (Object) this).showWorldTemp = true;
        }
    }
}
