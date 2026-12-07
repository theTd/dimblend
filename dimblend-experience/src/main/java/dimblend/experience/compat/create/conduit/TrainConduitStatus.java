package dimblend.experience.compat.create.conduit;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

/**
 * 车载潮涌核心的运行状态机。
 *
 * <p><b>判定优先级</b>与 {@code TrainConduitRules#resolve} 一一对应：</p>
 * <ol>
 *   <li>{@link #NO_FRAME} 42 格框架不完整；</li>
 *   <li>{@link #NO_DRAIN} 正下方不是 {@code create:item_drain} 方块实体；</li>
 *   <li>{@link #OBSTRUCTED} 26 格内部有非白名单方块；</li>
 *   <li>{@link #NO_WATER} 分液池水不足 10 mB；</li>
 *   <li>{@link #ACTIVE} 全部满足且本 tick 已付费。</li>
 * </ol>
 *
 * <p><b>声明顺序 / {@link #ordinal()} 与上面的优先级是两套顺序</b>：ordinal 只是
 * {@code getUpdateTag} 的同步编码（仅在本会话内传输，磁盘上不存），所以改判定优先级
 * 时<b>不要</b>重排常量——重排会让混版本会话把提示读反。这个编码一经发布即冻结。</p>
 *
 * <p>护目镜文案集中在本类（{@link #goggleLines(boolean)}），服务端/客户端共用同一份
 * 键名，避免两处各写一套字符串。</p>
 */
public enum TrainConduitStatus {

    NO_FRAME("hud.dimblend_experience.conduit.need_full_frame", ChatFormatting.GRAY),
    OBSTRUCTED("hud.dimblend_experience.conduit.obstructed", ChatFormatting.YELLOW),
    NO_DRAIN("hud.dimblend_experience.conduit.no_drain", ChatFormatting.YELLOW),
    NO_WATER("hud.dimblend_experience.conduit.no_water", ChatFormatting.RED),
    ACTIVE("hud.dimblend_experience.conduit.active", ChatFormatting.GREEN);

    /** Create 护目镜的基线前导（4 空格，给左上角 16×16 图标让位）。 */
    public static final String GUTTER = "    ";
    /** value 行缩进（与 Create label/value 惯例一致，最终前导 6 空格）。 */
    public static final String INDENT = "  ";

    private final String translationKey;
    private final ChatFormatting color;

    TrainConduitStatus(String translationKey, ChatFormatting color) {
        this.translationKey = translationKey;
        this.color = color;
    }

    public String translationKey() {
        return translationKey;
    }

    public ChatFormatting color() {
        return color;
    }

    /** 同步 tag / 存档里的序号；越界或负数一律落回 {@link #NO_FRAME}。 */
    public static TrainConduitStatus fromOrdinal(int ordinal) {
        TrainConduitStatus[] values = values();
        if (ordinal < 0 || ordinal >= values.length) {
            return NO_FRAME;
        }
        return values[ordinal];
    }

    /**
     * 护目镜两行：标题 + 状态。{@code active} 只影响 ACTIVE 行的措辞（「运作中」），
     * 状态机本身已是权威结果。
     */
    public List<Component> goggleLines(boolean active) {
        List<Component> lines = new ArrayList<>(2);
        lines.add(Component.literal(GUTTER)
                .append(Component.translatable("hud.dimblend_experience.conduit.header")
                        .withStyle(ChatFormatting.GRAY)));
        lines.add(Component.literal(GUTTER + INDENT)
                .append(Component.translatable(translationKey).withStyle(color)));
        return lines;
    }
}
