package dimblend.experience.mixin.compat.create.stockkeeperrequest;

import com.simibubi.create.content.logistics.stockTicker.StockKeeperRequestScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * 仓库管理员订货界面（{@code StockKeeperRequestScreen}）：按住 Ctrl 时的数量步进由 10 改为 8
 * （批次 1220 R2-D，用户原话「在仓库管理员处下单时 按住ctrl键时 数量增减由10改为8」）。
 *
 * <p>常量面（整合包 {@code create-1.21.1-6.0.10.jar} {@code javap -p -c} 复核；与 Create 6.0.11
 * 源码 L1207 / L1278 行号对齐）：</p>
 * <ul>
 *   <li>{@code mouseClicked(DDI)Z}：{@code hasShiftDown() ? maxStackSize : hasControlDown() ? 10 : 1}
 *       ——方法体内唯一 {@code bipush 10}（偏移 1003），Ctrl 点击一次 +8；</li>
 *   <li>{@code mouseScrolled(DDDD)Z}：{@code Mth.ceil(abs(scrollY)) * (hasControlDown() ? 10 : 1)}
 *       ——方法体内唯一 {@code bipush 10}（偏移 321），Ctrl 滚一格 ±8，多格仍按原倍率相乘；</li>
 * </ul>
 * <p>两方法各自 {@code require = 1, allow = 1} 钉死匹配数：Create 若改写法/常量，加载期即抛
 * {@code InjectionError} 暴露，不静默失效。只动这两处字面量，Shift 点击最大堆叠与其它界面不受影响。</p>
 */
@Mixin(StockKeeperRequestScreen.class)
public abstract class StockKeeperRequestScreenCtrlStepMixin {

    @ModifyConstant(method = "mouseClicked(DDI)Z", constant = @Constant(intValue = 10), require = 1, allow = 1)
    private int dimblend$ctrlClickStep(int original) {
        return 8;
    }

    @ModifyConstant(method = "mouseScrolled(DDDD)Z", constant = @Constant(intValue = 10), require = 1, allow = 1)
    private int dimblend$ctrlScrollStep(int original) {
        return 8;
    }
}