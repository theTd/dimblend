package dimblend.experience.client;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BedBlock;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * 床的「载具休息 / 只回血不跳时间」两条常显灰行。
 *
 * <p>判定口径是 <b>{@link BlockItem} + {@link BedBlock} 的类继承</b>，不是
 * {@code minecraft:beds} 物品标签：标签只有原版 16 色床，{@code tf_dnv:mushroom_bed}
 * 这类第三方床虽然在 {@code minecraft:beds} <b>方块</b>标签里，物品标签却漏登记，
 * 用标签会把这些床的提示静默吞掉。类继承对原版与第三方一视同仁，也没有"新加一个床
 * 就要记得补标签"的维护负担。</p>
 *
 * <p>写法沿用仓库既有物品描述口径（{@link TrainUtilityTooltips}）：{@code ItemTooltipEvent}
 * （游戏总线）+ {@link ChatFormatting#GRAY} + 末尾追加 + <b>多行 = 多条 {@code Component}</b>
 * （不用 {@code "\n"} 塞进一条 literal，第三方 tooltip 重绘时无法保证正确拆分）。</p>
 *
 * <p>本类<b>刻意不挂</b>{@code @EventBusSubscriber}：那种注解在 {@code value} 匹配当前
 * dist 的一端要求类里真有 {@code @SubscribeEvent} 方法，零监听器会以
 * {@code IllegalArgumentException} 崩在 Mod Construction，而单测 / GameTest 全绿也抓不到
 * （见 dimblend-dev §8.86）。注册点由客户端入口
 * {@code DimBlendClient#onClientSetup} 用
 * {@code event.enqueueWork(() -> NeoForge.EVENT_BUS.addListener(BedTooltips::onItemTooltip))}
 * 完成（与 {@code TrainUtilityTooltips} 同一写法）。</p>
 *
 * <p>纯原版类型判定，不解析任何第三方类型，也不需要 mod 在场性门控；监听器只在客户端被
 * 调用（专用服务器没有 tooltip 收集路径）。</p>
 */
public final class BedTooltips {

    /** 床：位于列车 / 载具上时依然可以躺下休息（Sable 子层级上按投影后的世界位置判定时段）。 */
    static final String TRAIN_KEY = "tooltip.dimblend_experience.bed.train";
    /** 床：只回血、不推进时间，4 秒后自动起身（{@code BedRestRules#REST_AUTO_WAKE_TICKS} 80 tick）。 */
    static final String REST_KEY = "tooltip.dimblend_experience.bed.rest";

    public static void onItemTooltip(ItemTooltipEvent event) {
        if (isBed(event.getItemStack())) {
            event.getToolTip().addAll(bedLines());
        }
    }

    /** {@link BlockItem} 且其方块是 {@link BedBlock}；空栈与普通物品一律 false。 */
    public static boolean isBed(ItemStack stack) {
        return stack != null
                && !stack.isEmpty()
                && stack.getItem() instanceof BlockItem blockItem
                && blockItem.getBlock() instanceof BedBlock;
    }

    /** 两条灰字行，一次一条 {@code Component}（顺序固定：载具用法 → 休息效果）。 */
    public static List<Component> bedLines() {
        return List.of(line(TRAIN_KEY), line(REST_KEY));
    }

    private static Component line(String key) {
        return Component.translatable(key).withStyle(ChatFormatting.GRAY);
    }

    private BedTooltips() {
    }
}
