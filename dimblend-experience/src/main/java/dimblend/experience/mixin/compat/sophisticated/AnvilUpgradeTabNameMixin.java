package dimblend.experience.mixin.compat.sophisticated;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.sophisticated.SophisticatedWrapperBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/**
 * 铁砧升级页的名称输入框：值没变就别写，挡住光标跳位。
 *
 * <p>上游两处 {@code TextBox#setValue}（构造里写初始名称、{@code nameChangeListener} 每次同步回填）
 * 都会走到 {@code EditBox#setValue} 的"截断 + moveCursorToEnd + onValueChange"，
 * 于是每 tick 一次回包就把光标甩到末尾。这里：</p>
 *
 * <ul>
 *   <li>值等于输入框当前文本 → 直接跳过这次调用，光标与选区原样保留；</li>
 *   <li>值确实不同（首次填充、槽位换了物品）→ 走 {@code setValueWithoutNotification}，
 *       正常写值并重置游标，但不触发 responder，避免"程序回填"被当成用户输入再发一次包。</li>
 * </ul>
 *
 * <p>只作用于铁砧升级页的这一处输入框；{@code TextBox} 全局语义不动（其他升级共用它）。</p>
 */
@Pseudo
@Mixin(targets = "net.p3pp3rf1y.sophisticatedbackpacks.upgrades.anvil.AnvilUpgradeTab", remap = false)
public abstract class AnvilUpgradeTabNameMixin {

    /** 构造器里 {@code itemNameTextBox.setValue(container.getItemName())}。 */
    @WrapOperation(
            method = "<init>(Lnet/p3pp3rf1y/sophisticatedbackpacks/upgrades/anvil/AnvilUpgradeContainer;"
                    + "Lnet/p3pp3rf1y/sophisticatedcore/client/gui/utils/Position;"
                    + "Lnet/p3pp3rf1y/sophisticatedcore/client/gui/StorageScreenBase;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/p3pp3rf1y/sophisticatedcore/client/gui/controls/TextBox;setValue(Ljava/lang/String;)V"),
            remap = false,
            require = 1,
            allow = 1)
    private void dimblend$setNameOnInit(@Coerce Object textBox, String value, Operation<Void> original) {
        dimblend$applyName(textBox, value, original);
    }

    /** {@code nameChangeListener} 内的同名回填：{@code lambda$new$0()V}。 */
    @WrapOperation(
            method = "lambda$new$0()V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/p3pp3rf1y/sophisticatedcore/client/gui/controls/TextBox;setValue(Ljava/lang/String;)V"),
            remap = false,
            require = 1,
            allow = 1)
    private void dimblend$setNameFromListener(@Coerce Object textBox, String value, Operation<Void> original) {
        dimblend$applyName(textBox, value, original);
    }

    @Unique
    private void dimblend$applyName(Object textBox, String value, Operation<Void> original) {
        String current = SophisticatedWrapperBridge.getTextValue(textBox);
        if (current != null && current.equals(value)) {
            // 同值：不写，光标与选区都留在原处。
            return;
        }
        if (current == null) {
            // 读不到当前文本（目标结构异常）：退回上游写法，至少值是对的。
            original.call(textBox, value);
            return;
        }
        SophisticatedWrapperBridge.setTextValueSilently(textBox, value);
    }
}
