package dimblend.experience.mixin.compat.tacz;

import dimblend.experience.compat.tacz.TaczReloadInspect;
import dimblend.experience.compat.tacz.TaczReloadInspectClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * TACZ 右下角枪械 HUD：非检视期间把<b>左侧</b>枪内弹药数隐藏为 {@code ---}，仅检视期间显示真实数字（2026-11-29）。
 *
 * <p>TACZ 1.1.8 {@code GunHudOverlay#render} 的布局：左侧 1.5 倍字号是弹匣内子弹数
 * （{@code ammoCountColor}），右侧 0.8 倍字号是背包备弹（{@code inventoryAmmoCountColor}）。
 * 只替换第一个 {@code GuiGraphics#drawString(Font, String, float, float, int, boolean)} 调用的字符串实参
 * （{@code ordinal = 0} 指该描述符的第一次命中，{@code index = 1} 是 {@code String} 形参；
 * 第二个同描述符调用是右侧备弹）。</p>
 *
 * <p>只改"画出来的字"，不改 {@code currentAmmoCountText} 局部变量：
 * 右侧备弹的 X 位置与火焰模式图标都靠 {@code font.width(currentAmmoCountText) * 1.5}
 * 计算，保持原值就不会因隐藏弹药数而整块 HUD 位移。</p>
 */
@Mixin(targets = "com.tacz.guns.client.gui.overlay.GunHudOverlay", remap = false)
public abstract class TaczGunHudInspectMixin {

    @ModifyArg(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphics;drawString("
                            + "Lnet/minecraft/client/gui/Font;Ljava/lang/String;FFIZ)I",
                    ordinal = 0
            ),
            index = 1,
            require = 1,
            allow = 1
    )
    private String dimblend$hideMagazineOutsideInspect(String original) {
        // 仅检视期间显示真实枪内弹药数，其余时间画成 ---（右侧备弹不受影响）
        return TaczReloadInspect.formatAmmoCountForHud(original, TaczReloadInspectClient.shouldShowAmmoCount());
    }
}
