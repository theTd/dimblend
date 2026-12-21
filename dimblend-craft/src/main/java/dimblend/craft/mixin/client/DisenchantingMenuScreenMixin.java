package dimblend.craft.mixin.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.LanguageManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import dimblend.craft.client.HardcodedL10nRules;

/**
 * 魔咒拆解台界面「经验不足」提示的中文化（2026-12-21，batch 1221）。
 *
 * <p>目标来自整合包实装 jar {@code disenchanting_table-merged-1.21.1-5.0.2.jar}：
 * {@code neoforge.com.cursee.disenchanting_table.client.gui.screens.DisenchantingMenuScreen#renderBg}
 * 在偏移 164-169 直接 {@code Component.literal("Insufficient Experience!")}，不经过翻译键
 * （该 mod 自己的 {@code en_us.json} 只有物品组与方块两条键，也没有硬编码提示的键可覆盖）。
 * 该方法内仅此一处 {@code Component.literal(String)} 调用，故用 {@code @ModifyArg} 只改这个参数，
 * {@code require = 1, allow = 1} 在首次类加载时校验命中数；上游改签名会直接报错而非静默失效。</p>
 *
 * <p>激活条件：客户端当前语言为中文（{@code zh*}）时把原文换成「经验不足！」，
 * 其它语言原样返回。{@code disenchanting_table} 不是本模块的编译依赖，所以目标用字符串
 * {@code targets} + {@code @Pseudo} + {@code remap = false}；该类是否应用由
 * {@code DimBlendCraftMixinPlugin} 按目标类资源是否存在决定（{@code ClassLoader#getResource}，
 * 不用 {@code Class.forName}）。本 mixin 只登记在 {@code dimblend_craft.mixins.json} 的
 * {@code client} 段。</p>
 */
@Pseudo
@Mixin(targets = "neoforge.com.cursee.disenchanting_table.client.gui.screens.DisenchantingMenuScreen",
        remap = false)
public abstract class DisenchantingMenuScreenMixin {

    @ModifyArg(
            method = "renderBg(Lnet/minecraft/client/gui/GuiGraphics;FII)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/network/chat/Component;literal(Ljava/lang/String;)Lnet/minecraft/network/chat/MutableComponent;"),
            index = 0,
            remap = false,
            require = 1,
            allow = 1)
    private String dimblend$localizeInsufficientExperience(String original) {
        if (HardcodedL10nRules.INSUFFICIENT_EXPERIENCE_EN.equals(original)
                && dimblend$isChineseLanguage()) {
            return HardcodedL10nRules.INSUFFICIENT_EXPERIENCE_ZH;
        }
        return original;
    }

    private boolean dimblend$isChineseLanguage() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return false;
        }
        LanguageManager languageManager = minecraft.getLanguageManager();
        return languageManager != null
                && HardcodedL10nRules.isChineseLocale(languageManager.getSelected());
    }
}