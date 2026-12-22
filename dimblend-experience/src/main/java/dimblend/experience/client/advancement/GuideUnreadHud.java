package dimblend.experience.client.advancement;

import dimblend.experience.advancement.GuideAdvancements;
import dimblend.experience.advancement.guide.GuideUnreadSyncPayload;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.Util;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientAdvancements;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.client.DeltaTracker;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Permanent top-left HUD card for unread page-1 Excel guide achievements.
 * See {@code stack-a-zh.png} / {@code hint-a-zh.png} for the approved look.
 */
public final class GuideUnreadHud {
    private static final GuideToastHudState STATE = new GuideToastHudState();

    private static final int CARD_X = 8;
    private static final int CARD_Y = 8;
    private static final int CARD_HEIGHT = 50;
    private static final int MIN_CARD_WIDTH = 140;
    private static final int TEXT_X_OFFSET = 30;
    private static final int HINT_X_OFFSET = 6;
    private static final int RIGHT_PADDING = 10;
    private static final int ICON_SLOT_SIZE = 22;
    private static final int KEYCAP_HEIGHT = 12;
    private static final int BADGE_HEIGHT = 14;

    private static final int COLOR_BLACK = 0xFF000000;
    private static final int COLOR_BG = 0xEE281F15;
    private static final int COLOR_GOLD = 0xFFE2B44A;
    private static final int COLOR_GOLD_HIGH = 0xFFF6D77A;
    private static final int COLOR_GOLD_LOW = 0xFFB08832;
    private static final int COLOR_INNER = 0xFF7A5F2A;
    private static final int COLOR_SLOT_BG = 0xFF1D160F;
    private static final int COLOR_SLOT_BORDER = 0xFFC99A42;
    private static final int COLOR_TAB = 0xFFF2C94C;
    private static final int COLOR_TITLE = 0xFFFFFFFF;
    private static final int COLOR_HINT = 0xFFDBD6BF;
    private static final int COLOR_KEYCAP_BG = 0xFF3A3A40;
    private static final int COLOR_KEYCAP_BORDER = 0xFFB9B4A8;
    private static final int COLOR_KEYCAP_TEXT = 0xFFE6E4DE;
    private static final int COLOR_BADGE_BG = 0xFFE8A828;
    private static final int COLOR_BADGE_BORDER = 0xFF1B1208;
    private static final int COLOR_BADGE_TEXT = 0xFF1F1206;

    private GuideUnreadHud() {
    }

    /**
     * S2C {@code guide_unread_sync}：先更新 HUD 状态机，再把服务端同步按语义水合到导览聚焦状态：
     * <ul>
     *   <li>{@code animateReplace == true}（刚解锁新卡，含成就界面正开着时）：{@link GuideAdvancementFocusState#mergeUnlocked}
     *       把新卡（最新在前）合并前插进 {@code unseenHighlights}，立刻出现高亮与页签标记；</li>
     *   <li>{@code animateReplace == false}（登录 / 重生 / 换维度 / 撤销 / 单卡确认回包）：{@link GuideAdvancementFocusState#syncFromServer}
     *       用服务端列表替换 {@code unseenHighlights}，重连后未悬停确认的卡全部恢复标记与自动跳转，被撤销的卡干净移除。</li>
     * </ul>
     * Blocking #4：服务端尚未处理某张旧卡的 ack 时发来的过期新解锁列表可能仍含该卡；聚焦状态与 HUD 状态机
     * 在更新前都会过滤掉 {@link GuideAdvancementFocusState#isPendingAck(ResourceLocation)} 为真的卡，
     * 绝不让刚确认的旧卡复活。{@code animateReplace == false} 的确认回包是静默权威同步：界面打开/隐藏时
     * 只更新 HUD 内存列表（obscured 分支），不会把已收起的 HUD 重新弹出或触发替换动画。
     */
    public static void onSync(GuideUnreadSyncPayload payload) {
        long now = Util.getMillis();
        Minecraft minecraft = Minecraft.getInstance();
        boolean hidden = minecraft.player == null || minecraft.level == null
                || minecraft.screen != null || minecraft.options.hideGui;
        STATE.setObscured(now, hidden);
        List<ResourceLocation> newestFirst = newestFirst(payload.unread());
        if (payload.animateReplace()) {
            GuideAdvancementFocusState.mergeUnlocked(newestFirst);
        } else {
            GuideAdvancementFocusState.syncFromServer(newestFirst);
        }
        STATE.sync(GuideAdvancementFocusState.withoutPendingAcks(payload.unread()),
                payload.animateReplace(), now);
    }

    public static void setObscured(boolean obscured) {
        STATE.setObscured(Util.getMillis(), obscured);
    }

    /** 打开成就界面：只收起左上 HUD（不发全清服务端未读包）。 */
    public static void onAdvancementsOpened() {
        STATE.onAdvancementsOpened(Util.getMillis());
    }

    /** 单卡悬停确认：从 HUD 未读列表移除该卡，防止重开前残留。 */
    public static void onCardAcknowledged(@Nullable ResourceLocation cardId) {
        STATE.acknowledge(cardId, Util.getMillis());
    }

    public static void reset() {
        STATE.onLogout();
    }

    /**
     * 未读指南卡片的只读快照，最新在前（STATE.unread() 是最旧在前，最新在末尾）。
     * 供成就界面导览会话在 {@link #onAdvancementsOpened()} 收起 HUD 之前取数。
     */
    public static List<ResourceLocation> unreadNewestFirst() {
        return newestFirst(STATE.unread());
    }

    /** 把最旧在前的列表翻转为最新在前的只读快照（纯函数，便于单测核查）。 */
    static List<ResourceLocation> newestFirst(@Nullable List<ResourceLocation> oldestFirst) {
        if (oldestFirst == null || oldestFirst.isEmpty()) {
            return List.of();
        }
        List<ResourceLocation> reversed = new ArrayList<>(oldestFirst);
        Collections.reverse(reversed);
        return Collections.unmodifiableList(reversed);
    }

    public static void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        Minecraft minecraft = Minecraft.getInstance();
        long now = Util.getMillis();
        boolean hidden = minecraft.player == null || minecraft.level == null
                || minecraft.screen != null || minecraft.options.hideGui;
        STATE.setObscured(now, hidden);
        if (hidden) {
            return;
        }
        STATE.update(now);
        ResourceLocation id = STATE.current();
        if (id == null || STATE.phase() == GuideToastHudState.Phase.NONE) {
            return;
        }

        Font font = minecraft.font;
        ClientPacketListener connection = minecraft.getConnection();
        ClientAdvancements advancements = connection == null ? null : connection.getAdvancements();
        AdvancementHolder holder = advancements == null ? null : advancements.get(id);
        DisplayInfo display = holder == null ? null : holder.value().display().orElse(null);
        String tab = GuideAdvancements.cardTabOf(id);
        Component tabName = tab == null
                ? Component.empty()
                : Component.translatable("advancement.dimblend_experience.guide." + tab + ".root.title");
        Component title = display != null
                ? display.getTitle()
                : Component.translatable("advancement.dimblend_experience."
                        + id.getPath().replace('/', '.') + ".title");
        ItemStack icon = display != null ? display.getIcon() : ItemStack.EMPTY;

        Component hintBefore = Component.translatable("hud.dimblend_experience.guide_unread.hint_before");
        Component hintAfter = Component.translatable("hud.dimblend_experience.guide_unread.hint_after");
        Component keyName = minecraft.options.keyAdvancements.getTranslatedKeyMessage();
        int hintBeforeWidth = font.width(hintBefore);
        int hintAfterWidth = font.width(hintAfter);
        int keycapWidth = keycapWidthFor(font.width(keyName));
        int cardWidth = cardWidthFor(font.width(tabName), font.width(title),
                hintBeforeWidth, keycapWidth, hintAfterWidth);

        int badgeCount = STATE.badgeCount();
        int badgeWidth = badgeWidth(font, badgeCount);
        // The +N pill protrudes badgeWidth / 2 past the card's right edge; include it so the pill
        // slides completely offscreen at fraction == -1.0F.
        int slideDistance = CARD_X + cardWidth + (badgeCount >= 1 ? badgeWidth / 2 + 2 : 0);
        float fraction = STATE.horizontalFraction(now);
        int slideOffset = Math.round(fraction * slideDistance);
        graphics.pose().pushPose();
        graphics.pose().translate(slideOffset, 0.0F, 0.0F);
        try {
            drawCard(graphics, font, CARD_X, CARD_Y, cardWidth, tabName, title, icon,
                    hintBefore, hintAfter, keyName, hintBeforeWidth, keycapWidth, hintAfterWidth,
                    badgeCount, badgeWidth);
        } finally {
            graphics.pose().popPose();
        }
    }

    /** 按键帽宽度：至少容纳 12px，键名文字两侧各留 3px，确保键名字形不贴边、不越出键帽。 */
    static int keycapWidthFor(int keyNameWidth) {
        return Math.max(12, keyNameWidth + 6);
    }

    /**
     * 卡片宽度（纯函数，便于单测核查）：取三行中最宽的一行再加右侧留白，且不小于最小宽度。
     * <ul>
     *   <li>页签行 / 标题行从 {@code TEXT_X_OFFSET}（图标槽右侧）开始；</li>
     *   <li>提示行（底行）从 {@code HINT_X_OFFSET}（图标槽下方，与设计稿 hint-a-zh.png 对齐）开始，依次画
     *       {@code hintBefore}、按键帽、{@code hintAfter}，总宽 = {@code hintBeforeWidth + keycapWidth + hintAfterWidth}。</li>
     * </ul>
     * 因此 {@code hintBefore} 文案变长时会直接撑宽卡片（{@code HINT_X_OFFSET + 底行总宽 + RIGHT_PADDING}），
     * 不会发生文字裁切，也不会与按键帽重叠：按键帽紧跟在 {@code hintBefore} 的实测宽度之后绘制，
     * {@code hintAfter} 紧跟在按键帽右侧之后绘制。
     */
    static int cardWidthFor(int tabWidth, int titleWidth, int hintBeforeWidth, int keycapWidth,
                            int hintAfterWidth) {
        int hintWidth = hintBeforeWidth + keycapWidth + hintAfterWidth;
        int contentWidth = Math.max(
                TEXT_X_OFFSET + Math.max(tabWidth, titleWidth),
                HINT_X_OFFSET + hintWidth);
        return Math.max(MIN_CARD_WIDTH, contentWidth + RIGHT_PADDING);
    }

    private static int badgeWidth(Font font, int badgeCount) {
        return badgeCount >= 1 ? Math.max(20, font.width("+" + badgeCount) + 8) : 0;
    }

    private static void drawCard(GuiGraphics graphics, Font font, int x, int y, int width,
                                 Component tabName, Component title, ItemStack icon,
                                 Component hintBefore, Component hintAfter, Component keyName,
                                 int hintBeforeWidth, int keycapWidth, int hintAfterWidth,
                                 int badgeCount, int badgeWidth) {
        // Outer black outline -> bright gold frame with bevel -> dark gold inner frame -> warm backdrop.
        graphics.fill(x, y, x + width, y + CARD_HEIGHT, COLOR_BLACK);
        graphics.fill(x + 1, y + 1, x + width - 1, y + CARD_HEIGHT - 1, COLOR_GOLD);
        graphics.fill(x + 1, y + 1, x + width - 1, y + 2, COLOR_GOLD_HIGH);
        graphics.fill(x + 1, y + 1, x + 2, y + CARD_HEIGHT - 1, COLOR_GOLD_HIGH);
        graphics.fill(x + 1, y + CARD_HEIGHT - 2, x + width - 1, y + CARD_HEIGHT - 1, COLOR_GOLD_LOW);
        graphics.fill(x + width - 2, y + 1, x + width - 1, y + CARD_HEIGHT - 1, COLOR_GOLD_LOW);
        graphics.fill(x + 2, y + 2, x + width - 2, y + CARD_HEIGHT - 2, COLOR_INNER);
        graphics.fill(x + 3, y + 3, x + width - 3, y + CARD_HEIGHT - 3, COLOR_BG);

        // Left icon slot (22x22 dark well with a thin gold border, 16x16 item centered).
        int slotX = x + 4;
        int slotY = y + 5;
        graphics.fill(slotX, slotY, slotX + ICON_SLOT_SIZE, slotY + ICON_SLOT_SIZE, COLOR_SLOT_BORDER);
        graphics.fill(slotX + 1, slotY + 1, slotX + ICON_SLOT_SIZE - 1, slotY + ICON_SLOT_SIZE - 1,
                COLOR_SLOT_BG);
        if (icon != null && !icon.isEmpty()) {
            graphics.renderFakeItem(icon, slotX + 3, slotY + 3);
        }

        int textX = x + TEXT_X_OFFSET;
        graphics.drawString(font, tabName, textX, y + 7, COLOR_TAB, true);
        graphics.drawString(font, title, textX, y + 18, COLOR_TITLE, true);

        // Divider and key hint row (left-aligned under the icon slot, matching hint-a-zh.png).
        graphics.fill(x + 3, y + 31, x + width - 3, y + 32, COLOR_INNER);
        int keycapY = y + 35;
        int hintTextY = keycapY + 2;
        int hintX = x + HINT_X_OFFSET;
        graphics.drawString(font, hintBefore, hintX, hintTextY, COLOR_HINT, true);
        int keycapX = hintX + hintBeforeWidth;
        fillRounded(graphics, keycapX, keycapY, keycapWidth, KEYCAP_HEIGHT, 3, COLOR_KEYCAP_BORDER);
        fillRounded(graphics, keycapX + 1, keycapY + 1, keycapWidth - 2, KEYCAP_HEIGHT - 2, 2,
                COLOR_KEYCAP_BG);
        int keyWidth = font.width(keyName);
        // No drop shadow on the keycap glyph: it would land on the bottom 1px keycap border.
        graphics.drawString(font, keyName, keycapX + (keycapWidth - keyWidth) / 2, hintTextY,
                COLOR_KEYCAP_TEXT, false);
        graphics.drawString(font, hintAfter, keycapX + keycapWidth, hintTextY, COLOR_HINT, true);

        // Unread badge: amber capsule straddling the top-right corner, only when there are 2+ unread.
        if (badgeCount >= 1) {
            Component badgeText = Component.literal("+" + badgeCount);
            int badgeX = x + width - badgeWidth / 2;
            int badgeY = y - BADGE_HEIGHT / 2;
            fillRounded(graphics, badgeX, badgeY, badgeWidth, BADGE_HEIGHT, BADGE_HEIGHT / 2,
                    COLOR_BADGE_BORDER);
            fillRounded(graphics, badgeX + 1, badgeY + 1, badgeWidth - 2, BADGE_HEIGHT - 2,
                    (BADGE_HEIGHT - 2) / 2, COLOR_BADGE_BG);
            int textX2 = badgeX + (badgeWidth - font.width(badgeText)) / 2;
            graphics.drawString(font, badgeText, textX2, badgeY + 3, COLOR_BADGE_TEXT, false);
        }
    }

    private static void fillRounded(GuiGraphics graphics, int x, int y, int width, int height,
                                    int radius, int color) {
        if (width <= 0 || height <= 0) {
            return;
        }
        int r = Math.min(radius, Math.min(width, height) / 2);
        if (r <= 0) {
            graphics.fill(x, y, x + width, y + height, color);
            return;
        }
        for (int row = 0; row < height; row++) {
            int inset = 0;
            if (row < r) {
                double dy = r - (row + 0.5D);
                inset = (int) Math.round(r - Math.sqrt(Math.max(0.0D, (double) r * r - dy * dy)));
            } else if (row >= height - r) {
                double dy = row + 0.5D - (height - r);
                inset = (int) Math.round(r - Math.sqrt(Math.max(0.0D, (double) r * r - dy * dy)));
            }
            if (inset * 2 < width) {
                graphics.fill(x + inset, y + row, x + width - inset, y + row + 1, color);
            }
        }
    }
}
