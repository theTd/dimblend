package dimblend.experience.mixin.client.compat.cdg;

import com.simibubi.create.foundation.item.ItemDescription;
import dimblend.experience.client.cdg.SilencerTooltipRules;
import net.minecraft.client.resources.language.I18n;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 为 CDG 引擎消音器的 Create Shift 概要在第一行（原版去噪说明）之后追加第二行说明：
 * 「但会阻止非大型柴油机顺利启动」。
 */
@Mixin(value = ItemDescription.class, remap = false)
public abstract class SilencerTooltipMixin {

    @Inject(
            method = "fillBuilder(Lcom/simibubi/create/foundation/item/ItemDescription$Builder;Ljava/lang/String;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/simibubi/create/foundation/item/ItemDescription$Builder;addSummary(Ljava/lang/String;)Lcom/simibubi/create/foundation/item/ItemDescription$Builder;",
                    shift = At.Shift.AFTER
            ),
            require = 1,
            allow = 1
    )
    private static void dimblend$appendSilencerSummaryLine2(
            ItemDescription.Builder builder, String translationKey, CallbackInfo ci) {
        if (SilencerTooltipRules.shouldAppendSummaryLine2(translationKey)
                && I18n.exists(SilencerTooltipRules.EXTRA_SUMMARY_LANG_KEY)) {
            builder.addSummary(I18n.get(SilencerTooltipRules.EXTRA_SUMMARY_LANG_KEY));
        }
    }
}
