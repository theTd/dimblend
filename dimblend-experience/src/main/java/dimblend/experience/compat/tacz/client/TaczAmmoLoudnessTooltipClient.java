package dimblend.experience.compat.tacz.client;

import dimblend.experience.compat.tacz.TaczAmmoLoudnessRegistry;
import dimblend.experience.compat.tacz.TaczAmmoLoudnessRules;
import dimblend.experience.tuning.TuningSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * TaCZ 弹药「响度等级」物品描述（批次 1220；批次 0102b 接入全局原始响度倍率实时同步，
 * 客户端仅注册于 {@code ModList.isLoaded("tacz")} 之下）。
 *
 * <p>监听 {@link ItemTooltipEvent}：若物品是 TaCZ 弹药
 * （{@link TaczAmmoLoudnessRegistry#ammoIdOf} 非空）且当前客户端 {@code level.getRecipeManager()}
 * 的配方索引里查得原始响度按当前 {@code /dbx tune gunshot_loudness_percent} 倍率缩放后
 * （未计消音、未封顶）{@code > 0}，追加一行
 * {@code tooltip.dimblend_experience.ammo_loudness}（如 50% 下 {@code .50BMG} 显示
 * {@code 响度等级:267}）。无配方、火药为 0 或倍率调为 0% 时不加描述。</p>
 *
 * <p>客户端配方表由原版 {@code ClientPacketListener#handleUpdateRecipes} 全量同步（含
 * {@code tacz:gun_smith_table_crafting}），{@link TaczAmmoLoudnessRegistry} 按 {@code RecipeManager}
 * 实例身份缓存，重载/换世界自动失效，热路径 O(1)。TaCZ 不在场时 {@link #register()} 不会被调用。</p>
 */
public final class TaczAmmoLoudnessTooltipClient {

    /** 物品描述语言键（zh_cn「响度等级:%s」/ zh_tw「響度等級:%s」/ en_us「Loudness Level:%s」）。 */
    public static final String TRANSLATION_KEY = "tooltip.dimblend_experience.ammo_loudness";

    private TaczAmmoLoudnessTooltipClient() {
    }

    /** 由 {@code DimBlendClient} 在客户端初始化阶段调用（仅 TaCZ 在场时）。 */
    public static void register() {
        NeoForge.EVENT_BUS.addListener(TaczAmmoLoudnessTooltipClient::onItemTooltip);
    }

    public static void onItemTooltip(ItemTooltipEvent event) {
        if (event.getEntity() == null) {
            // 启动/资源重载构建搜索树时会用 null 玩家收集 tooltip，不往搜索树里塞枪声文案。
            return;
        }
        ItemStack stack = event.getItemStack();
        if (stack == null || stack.isEmpty()) {
            return;
        }
        ResourceLocation ammoId = TaczAmmoLoudnessRegistry.ammoIdOf(stack);
        if (ammoId == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        int rawLoudness = TaczAmmoLoudnessRegistry.rawLoudnessFor(minecraft.level.getRecipeManager(), ammoId);
        if (rawLoudness <= 0) {
            return;
        }
        int displayedLoudness = TaczAmmoLoudnessRules.scaledRawLoudness(
                rawLoudness, TuningSettings.gunshotLoudnessPercent());
        if (displayedLoudness <= 0) {
            return;
        }
        event.getToolTip().add(Component.translatable(TRANSLATION_KEY, displayedLoudness));
    }
}