package dimblend.client;

import dimblend.DimBlendRegistries;
import dimblend.band.BandTrainMath;
import dimblend.worldgen.BandLayout;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;

/**
 * Progress bar tracking how far the player has travelled through the current
 * dimblend band, rendered to the left of the vanilla hotbar and snapped to the
 * bottom of the screen: exactly as wide as the vanilla armor row (10 icon slots
 * at an 8px step plus the 9px sprite width of the last icon). It sits in the
 * bottom strip next to the hotbar with a small hotbar-style edge margin
 * (3px off the screen bottom, 6px off the hotbar), so it never overlaps the
 * armor/health rows. While the player is on the track corridor (|z| &lt; 16),
 * two centered lines sit right above the bar: "编号-当前区域名" over
 * "前方到达：…" (random-drawn neighbors show 未知, except for creative players
 * who get the real next lane; names come from {@code BandLaneSync} pushes,
 * mapped by {@link BandLaneNames}); off the corridor the lines hide. Wherever
 * the player is, the two ends of the train pushed by the server (see
 * {@link ClientBandTrain} and {@code dimblend.band.BandTrainLocator}) are drawn as
 * 1px pixel glyphs over the bar — {@code >} at the head, {@code [} at the tail — so
 * the player can see where the train is; they are white normally and collapse into
 * one red vertical bar while {@link dimblend.api.BandTrainMarker} overrides the
 * target with {@code alert} (the dragon-chase nest); when the train is in another
 * band each glyph clamps to the bar edge on that end's side. The position must come
 * from the server — force-load tickets are server-only and Sable drops
 * sub-levels beyond its 320-block network tracking range — and the client keeps
 * the last received value, so the marker stays put instead of vanishing while
 * the player is far from the train.
 *
 * <p>Visible in survival, adventure and creative; hidden in spectator
 * (vanilla {@code canHurtPlayer} is survival/adventure-only, so the gate
 * explicitly excludes spectator instead).
 *
 * <p>Invoked from the wrapper around {@code VanillaGuiLayers.HOTBAR}
 * immediately after the vanilla hotbar renders, so the bar always tracks the
 * hotbar-anchored bottom area.
 */
public final class BandProgressHud {
    private static final int BAR_WIDTH = 81; // armor row: 10 icons * 8px step, last sprite 9px wide
    private static final int BAR_HEIGHT = 5;
    private static final int HOTBAR_HALF_WIDTH = 91; // vanilla hotbar is 182px wide, centered
    private static final int OFFHAND_SLOT_WIDTH = 29; // vanilla offhand slot parked left of the hotbar
    private static final int GAP_FROM_HOTBAR = 6;
    private static final int BOTTOM_MARGIN = 3;
    private static final int MIN_LEFT_MARGIN = 2;
    private static final int BACKGROUND_COLOR = 0xA0000000;
    private static final int FILL_COLOR = 0xFFE0A020;
    private static final int TRAIN_MARKER_COLOR = 0xFFFFFFFF;
    /** 警戒白线（龙巢目标，{@link dimblend.api.BandTrainMarker.Marker#alert()}）：需求 §3.3 白线变红。 */
    private static final int ALERT_MARKER_COLOR = 0xFFFF3030;
    /** 车头字形 {@code >}：3×5 位图，1 像素一列，与 5px 高的进度条同高。 */
    private static final int[][] HEAD_GLYPH = {
        {1, 0, 0},
        {1, 1, 0},
        {1, 1, 1},
        {1, 1, 0},
        {1, 0, 0},
    };
    /** 车尾字形 {@code [}：竖笔 + 上下两横。 */
    private static final int[][] TAIL_GLYPH = {
        {1, 1, 0},
        {1, 0, 0},
        {1, 0, 0},
        {1, 0, 0},
        {1, 1, 0},
    };
    /**
     * 两行区域文字的显示半宽（|z| &lt; 16，轨道走廊）。与白线的列车走廊
     * {@link dimblend.band.BandTrainMath#TRAIN_HALF_WIDTH}（7）是两个独立口径：
     * 白线只认 ±7 内且有 force-load 票据的 sable，文字仍按 16 显隐。
     */
    private static final int TEXT_TRACK_HALF_WIDTH = 16;

    private BandProgressHud() {
    }

    /** Must be called right after the vanilla HOTBAR layer rendered this frame. */
    public static void render(GuiGraphics graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui) {
            return;
        }
        if (mc.level == null || mc.gameMode == null) {
            return;
        }
        // 创造也显示；旁观隐藏。
        if (mc.gameMode.getPlayerMode() == GameType.SPECTATOR) {
            return;
        }
        if (!mc.level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)) {
            return;
        }
        int bandSize = ClientBandProgress.bandSize();
        if (bandSize <= 0) {
            return;
        }
        Entity camera = mc.getCameraEntity();
        if (!(camera instanceof Player player)) {
            return;
        }

        int hotbarLeft = graphics.guiWidth() / 2 - HOTBAR_HALF_WIDTH;
        // Snap to the screen bottom with a small hotbar-style edge margin,
        // parked in the gap left of the hotbar. When the offhand slot is shown
        // it occupies the 29px directly left of the hotbar, so anchor further
        // left to avoid painting over it. Clamped so narrow windows never push
        // the bar off-screen.
        int anchorRight = hotbarLeft;
        if (!player.getOffhandItem().isEmpty()) {
            anchorRight -= OFFHAND_SLOT_WIDTH;
        }
        int left = Math.max(MIN_LEFT_MARGIN, anchorRight - GAP_FROM_HOTBAR - BAR_WIDTH);
        int barTop = graphics.guiHeight() - BOTTOM_MARGIN - BAR_HEIGHT;

        graphics.fill(left, barTop, left + BAR_WIDTH, barTop + BAR_HEIGHT, BACKGROUND_COLOR);
        int blockX = player.getBlockX();
        int region = BandLayout.regionOfBlockX(blockX, bandSize);
        float progress = Math.floorMod(blockX, bandSize) / (float) bandSize;
        int fillWidth = Math.round(progress * (BAR_WIDTH - 2));
        if (fillWidth > 0) {
            graphics.fill(left + 1, barTop + 1, left + 1 + fillWidth, barTop + BAR_HEIGHT - 1, FILL_COLOR);
        }

        // 区段序号只出现在上方文字行里，不再重复画在进度条上。
        if (Math.abs(player.getBlockZ()) < TEXT_TRACK_HALF_WIDTH) {
            // 区域名两行居中挂在进度条正上方：上 = 当前「编号-区域名」，下 = 「前方到达：…」；
            // 前方区域为随机抽选（或服务端尚未推送）时显示「未知」
            int centerX = left + BAR_WIDTH / 2;
            String nextLane = ClientBandLane.nextLane();
            String nextText = "前方到达：" + (nextLane.isEmpty() ? "未知" : BandLaneNames.display(nextLane));
            int nextY = barTop - 2 - mc.font.lineHeight;
            graphics.drawCenteredString(mc.font, region + "-" + BandLaneNames.display(ClientBandLane.lane()),
                    centerX, nextY - mc.font.lineHeight, 0xFFFFFFFF);
            graphics.drawCenteredString(mc.font, nextText, centerX, nextY, 0xFFFFFFFF);
        }
        // 火车标记不分是否在轨道走廊内都画：沿轨道步行找车时同样需要。
        drawTrainMarker(graphics, mc, left, barTop, bandSize, region);
    }

    /**
     * 列车两端各一个 1px 像素字形：车头画 {@code >}、车尾画 {@code [}（需求 A16）。列车不在玩家
     * 当前区段时，各自钉在指向车头的更远那一侧边缘，提示往回走的方向。警戒（龙巢）时只画一条
     * 红色的 1px 竖杠，两个列车字形都不画——龙巢不是列车，标两个端点会误导。
     *
     * <p>为什么是像素字形而不是文字：进度条只有 5px 高，{@code mc.font} 的 8px 行高会把字挤
     * 到条外面；3×5 字形按位图逐像素 {@code fill} 出来，与条同高，也不受字体与 GUI scale 的
     * 字形度量影响。字形宽 3px，因此左端被夹在 {@code [left+1, left+BAR_WIDTH-3]}，永远不越出
     * 进度条的描边内框。</p>
     */
    private static void drawTrainMarker(GuiGraphics graphics, Minecraft mc, int left, int barTop,
            int bandSize, int region) {
        Optional<BandTrainMath.Selection> extent = ClientBandTrain.extent(mc.level);
        if (extent.isEmpty()) {
            return;
        }
        BandTrainMath.Selection both = extent.get();
        if (ClientBandTrain.alert(mc.level)) {
            // 警戒目标只有一个点：沿用旧版的 1px 红竖杠（条外上下各溢出 1px，便于在边缘也能看到）。
            int markerX = markerColumn(both.headX(), left, bandSize, region, 1);
            graphics.fill(markerX, barTop - 1, markerX + 1, barTop + BAR_HEIGHT + 1, ALERT_MARKER_COLOR);
            return;
        }
        drawGlyph(graphics, HEAD_GLYPH, markerColumn(both.headX(), left, bandSize, region, 3),
                barTop, TRAIN_MARKER_COLOR);
        drawGlyph(graphics, TAIL_GLYPH, markerColumn(both.tailX(), left, bandSize, region, 3),
                barTop, TRAIN_MARKER_COLOR);
    }

    /** 世界 X → 字形最左侧像素列；字形以标记点为中心，并按字形宽度夹在条内。 */
    private static int markerColumn(double worldX, int left, int bandSize, int region, int glyphWidth) {
        int blockX = (int) Math.floor(worldX);
        int trainRegion = BandLayout.regionOfBlockX(blockX, bandSize);
        int column = BandTrainMath.markerColumn(blockX, trainRegion, region, bandSize, left, BAR_WIDTH);
        if (glyphWidth <= 1) {
            return column;
        }
        return Mth.clamp(column - (glyphWidth - 1) / 2, left + 1, left + BAR_WIDTH - glyphWidth - 1);
    }

    /** 把 3×5 位图逐像素画到条上；{@code x} 是字形最左侧像素列。 */
    private static void drawGlyph(GuiGraphics graphics, int[][] pattern, int x, int barTop, int color) {
        for (int row = 0; row < pattern.length; row++) {
            for (int col = 0; col < pattern[row].length; col++) {
                if (pattern[row][col] == 0) {
                    continue;
                }
                int px = x + col;
                graphics.fill(px, barTop + row, px + 1, barTop + row + 1, color);
            }
        }
    }
}
