package dimblend.experience.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.momosoftworks.coldsweat.common.capability.handler.EntityTempManager;
import com.momosoftworks.coldsweat.common.capability.temperature.PlayerTempCap;
import com.momosoftworks.coldsweat.config.ConfigSettings;
import dimblend.experience.compat.multimeter.MultimeterCharm;
import dimblend.experience.compat.multimeter.MultimeterSeasonPayload;
import dimblend.experience.compat.multimeter.MultimeterSeasonSync;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import org.joml.Vector2i;

/**
 * 万用表 HUD：贴在 ColdSweat 世界温度计右侧的两枚读数——时钟（游戏内时间）与
 * 日历（Serene Seasons 节气）。
 *
 * <p>几何已按 ColdSweat 源码取齐（{@code Overlays.WORLD_TEMP_OVERLAY}，
 * {@code width / 2 + 93 + WORLD_GAUGE_POS.x()} / {@code height - 19 + WORLD_GAUGE_POS.y()}，
 * 量规本体 25×16）：时钟 16×16 落在 {@code x+27}、日历落在 {@code x+45}，与温度计
 * 数字不重叠。**显示条件与原版量规逐项一致**（{@code WORLD_GAUGE_ENABLED}、
 * 高级世界温度模式、非旁观、未按 F1），再叠加「万用表真的在 charm 槽」——高级模式
 * 这一项由 {@code MultimeterThermometerMixin} 在装了万用表时等价为体温计，所以万用表
 * 在场时量规本身就一定会画出来，两枚读数不会凭空挂在空处。</p>
 *
 * <p>日历帧号来自服务端 {@code MultimeterSeasonSync}：只在「同维度 + 合法帧」时贴
 * {@code sereneseasons:textures/item/calendar_XX.png}；缺 Serene Seasons、未收到包、
 * 跨维度瞬间都退回只画时钟，绝不猜帧号。</p>
 *
 * <p>本类只在 {@code cold_sweat} 在场时被注册（{@code DimBlendClient} 守卫），
 * 所以类内的 ColdSweat 引用不会在缺模组时被解析。</p>
 */
public final class MultimeterHud {

    private static final String MOD_SERENE_SEASONS = "sereneseasons";
    /** ColdSweat 世界温度计量规本体宽 25px；两枚读数从 +27 起排。 */
    private static final int GAUGE_OFFSET_X = 93;
    private static final int CLOCK_OFFSET_X = 27;
    private static final int CALENDAR_OFFSET_X = 45;
    private static final int ICON_SIZE = 16;

    private static ResourceKey<Level> syncedDimension;
    private static int syncedFrame = MultimeterSeasonSync.NO_FRAME;
    private static ItemStack clockStack = ItemStack.EMPTY;

    /** 客户端接收槽的 sink（{@code DimBlendClient} 安装）。 */
    public static void acceptSeason(MultimeterSeasonPayload payload) {
        syncedDimension = payload.dimension();
        syncedFrame = MultimeterSeasonPayload.clampFrame(payload.subSeasonFrame());
    }

    /** 断线/回主菜单清缓存（{@code DimBlendClient} 调用）；跨维度由维度比对兜住。 */
    public static void reset() {
        syncedDimension = null;
        syncedFrame = MultimeterSeasonSync.NO_FRAME;
    }

    public static void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.level == null || minecraft.gameMode == null) {
            return;
        }
        if (minecraft.options.hideGui || minecraft.gameMode.getPlayerMode() == GameType.SPECTATOR) {
            return;
        }
        if (!ConfigSettings.WORLD_GAUGE_ENABLED.get()) {
            return;
        }
        if (!showsAdvancedWorldTemperature(player) || !MultimeterCharm.isEquipped(player)) {
            return;
        }

        Vector2i offset = ConfigSettings.WORLD_GAUGE_POS.get();
        int x = graphics.guiWidth() / 2 + GAUGE_OFFSET_X + offset.x();
        int y = graphics.guiHeight() - 19 + offset.y();

        if (clockStack.isEmpty()) {
            clockStack = new ItemStack(Items.CLOCK);
        }
        graphics.renderItem(clockStack, x + CLOCK_OFFSET_X, y);
        renderCalendar(graphics, minecraft, x + CALENDAR_OFFSET_X, y);
    }

    private static void renderCalendar(GuiGraphics graphics, Minecraft minecraft, int x, int y) {
        if (!ModList.get().isLoaded(MOD_SERENE_SEASONS) || minecraft.level == null) {
            return;
        }
        if (syncedDimension == null || !syncedDimension.equals(minecraft.level.dimension())) {
            return;
        }
        if (syncedFrame < MultimeterSeasonPayload.MIN_FRAME || syncedFrame > MultimeterSeasonPayload.MAX_FRAME) {
            return;
        }
        ResourceLocation texture = ResourceLocation.fromNamespaceAndPath(MOD_SERENE_SEASONS,
                String.format("textures/item/calendar_%02d.png", syncedFrame));
        RenderSystem.enableBlend();
        graphics.blit(texture, x, y, 0.0F, 0.0F, ICON_SIZE, ICON_SIZE, ICON_SIZE, ICON_SIZE);
        RenderSystem.disableBlend();
    }

    /**
     * ColdSweat 的「高级世界温度」开关。万用表在场时 mixin 会把它等价为
     * {@code showWorldTemp}，这里仍按原版字段读，避免与量规的显示条件出现分叉。
     */
    private static boolean showsAdvancedWorldTemperature(LocalPlayer player) {
        return EntityTempManager.getTemperatureCap(player)
                .filter(PlayerTempCap.class::isInstance)
                .map(PlayerTempCap.class::cast)
                .map(PlayerTempCap::showAdvancedWorldTemp)
                .orElse(false);
    }

    private MultimeterHud() {
    }
}
