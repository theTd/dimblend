package dimblend.radio.client;

import java.util.ArrayList;
import java.util.List;

import dimblend.radio.DimBlendRadio;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * 唱片机物品的 4 行灰字说明（2026-12-12 批次 W3）。
 *
 * <p>物品 tooltip 看不到方块状态，这 4 行只能是静态用法说明；判定就是
 * {@code Items.JUKEBOX}，所以任何唱片机物品（含其它 mod 复用原版方块者）都会显示——
 * 与「无红石信号时仍是常规唱片机」的实际行为并不冲突。</p>
 *
 * <p>写法遵循仓库既有口径（全仓 10 处物品描述）：{@code ItemTooltipEvent}（游戏总线）+
 * {@link ChatFormatting#GRAY} + 常显（不需要 Shift）+ 末尾追加 + <b>多行 = 多条
 * {@code Component}</b>；不塞 {@code "\n"}，第三方 tooltip 重绘时无法保证正确拆分。</p>
 *
 * <p>{@code value = Dist.CLIENT} 与会同类其它客户端入口一致（{@code RadioController}、
 * {@code RadioNoteParticles}）：注解只在客户端生效，专用服务器不会加载本类。注意该注解
 * 要求类里真有 {@code @SubscribeEvent} 方法，否则 Mod Construction 阶段以
 * {@code IllegalArgumentException} 崩、单测与 GameTest 全绿也抓不到（见 dimblend-dev §8.86）。</p>
 */
@EventBusSubscriber(modid = DimBlendRadio.MODID, value = Dist.CLIENT)
public final class JukeboxTooltips {

    /**
     * 四行提示的翻译键，顺序即显示顺序：①无信号=常规唱片机 ②顶部信号选台
     * ③侧面信号调音量 ④空手右键开配置。{@code public} 供测试核对 lang 两端齐全。
     */
    public static final List<String> KEYS = List.of(
            "tooltip.dimblend_radio.jukebox.vanilla",
            "tooltip.dimblend_radio.jukebox.station",
            "tooltip.dimblend_radio.jukebox.volume",
            "tooltip.dimblend_radio.jukebox.settings");

    @SubscribeEvent
    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty() || !stack.is(Items.JUKEBOX)) {
            return;
        }
        event.getToolTip().addAll(lines());
    }

    /** 四条灰字行（每次现建，tooltip 事件频率极低；组件本身不可变，调用方只读）。 */
    public static List<Component> lines() {
        List<Component> lines = new ArrayList<>(KEYS.size());
        for (String key : KEYS) {
            lines.add(Component.translatable(key).withStyle(ChatFormatting.GRAY));
        }
        return lines;
    }

    private JukeboxTooltips() {
    }
}
