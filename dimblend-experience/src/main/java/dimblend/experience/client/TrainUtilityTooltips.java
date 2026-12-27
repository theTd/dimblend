package dimblend.experience.client;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * 潮涌核心、信标和机翼的列车用法描述，常显灰行，不用按 Shift。
 *
 * <p>仓库既有口径（全仓 10 处物品描述）：{@code ItemTooltipEvent}（游戏总线）+
 * {@link ChatFormatting#GRAY} + 末尾追加 + <b>多行 = 多条 {@code Component}</b>（没人用
 * {@code "\n"} 塞进一条 literal，第三方 tooltip 重绘时也无法保证正确拆分）。</p>
 *
 * <p>本类<b>刻意不挂</b>{@code @EventBusSubscriber}：那种注解在 {@code value} 匹配当前
 * dist 的一端要求类里真有 {@code @SubscribeEvent} 方法，零监听器会以
 * {@code IllegalArgumentException} 崩在 Mod Construction，而单测 / GameTest 全绿也抓不到
 * （见 dimblend-dev §8.86）。注册点由客户端入口
 * {@code DimBlendClient#onClientSetup} 用
 * {@code event.enqueueWork(() -> NeoForge.EVENT_BUS.addListener(TrainUtilityTooltips::onItemTooltip))}
 * 完成（与 {@code SearchlightTooltips} 同一写法）。</p>
 *
 * <p>原版物品或精确注册 ID 判定，不解析任何第三方类型，也不需要
 * 任何 mod 在场性门控；监听器只在客户端被调用（专用服务器没有 tooltip 收集路径）。</p>
 */
public final class TrainUtilityTooltips {

    /** 潮涌核心：位于列车上使用时不需要浸水、范围全图。 */
    private static final String CONDUIT_TRAIN = "tooltip.dimblend_experience.conduit.train";
    /** 潮涌核心：但还有框架 / 分液池 / 水位这些额外要求（细节看护目镜）。 */
    private static final String CONDUIT_REQUIREMENTS = "tooltip.dimblend_experience.conduit.train.requirements";
    /** 信标：位于列车上时范围全图（地面信标仍是原版半径）。 */
    private static final String BEACON_TRAIN = "tooltip.dimblend_experience.beacon.train";
    /** 信标：重量是个大问题（{@code #sable:super_heavy} 4 kpg）。 */
    private static final String BEACON_WEIGHT = "tooltip.dimblend_experience.beacon.weight";
    private static final String WING_TRAIN = "tooltip.dimblend_experience.wing.train";
    private static final boolean INCLUDE_WINDMILL_SAILS = true;

    static boolean isTrainWing(ResourceLocation id) {
        return switch (id.toString()) {
            case "createpropulsion:wing", "createpropulsion:tempered_wing",
                    "createpropulsion:copycat_wing", "createpropulsion:copycat_wing_8",
                    "createpropulsion:copycat_wing_12" -> true;
            case "create:white_sail", "create:sail_frame" -> INCLUDE_WINDMILL_SAILS;
            default -> false;
        };
    }

    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty()) {
            return;
        }
        if (stack.is(Items.CONDUIT)) {
            add(event, CONDUIT_TRAIN);
            add(event, CONDUIT_REQUIREMENTS);
        } else if (stack.is(Items.BEACON)) {
            add(event, BEACON_TRAIN);
            add(event, BEACON_WEIGHT);
        } else if (isTrainWing(BuiltInRegistries.ITEM.getKey(stack.getItem()))) {
            add(event, WING_TRAIN);
        }
    }

    private static void add(ItemTooltipEvent event, String key) {
        event.getToolTip().add(Component.translatable(key).withStyle(ChatFormatting.GRAY));
    }

    private TrainUtilityTooltips() {
    }
}
