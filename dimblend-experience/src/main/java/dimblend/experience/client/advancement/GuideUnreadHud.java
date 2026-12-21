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

    public static void onSync(GuideUnreadSyncPayload payload) {
        long now = Util.getMillis();
        Minecraft minecraft = Minecraft.getInstance();
        boolean hidden = minecraft.player == null || minecraft.level == null
                || minecraft.screen != null || minecraft.options.hideGui;
        STATE.setObscured(now, hidden);
        STATE.sync(payload.unread(), payload.animateReplace(), now);
    }

    public static void setObscured(boolean obscured) {
        STATE.setObscured(Util.getMillis(), obscured);
    }

    public static void onAdvancementsOpened() {
        STATE.onAdvancementsOpened(Util.getMillis());
    }

    public static void reset() {
        STATE.onLogout();
    }

    /**
     * 未读指南卡片的只读快照，最新在前（STATE.unread() 是最旧在前，最新在末尾）。
     * 供成就界面导览会话在 {@link #onAdvancementsOpened()} 清空未读之前取数。
     */
    public static List<ResourceLocation> unreadNewestFirst() {
        List<ResourceLocation> unread = STATE.unread();
        if (unread.isEmpty()) {
            return List.of();
        }
        List<ResourceLocation> reversed = new ArrayList<>(unread);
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
        int keycapWidth = Math.max(12, font.width(keyName) + 6);
        int hintWidth = hintBeforeWidth + keycapWidth + hintAfterWidth;
        // Tab/title rows start at TEXT_X_OFFSET (right of the icon slot); the hint row is left-aligned
        // at HINT_X_OFFSET under the slot (matches hint-a-zh.png).
        int contentWidth = Math.max(
                TEXT_X_OFFSET + Math.max(font.width(tabName), font.width(title)),
                HINT_X_OFFSET + hintWidth);
        int cardWidth = Math.max(MIN_CARD_WIDTH, contentWidth + RIGHT_PADDING);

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
