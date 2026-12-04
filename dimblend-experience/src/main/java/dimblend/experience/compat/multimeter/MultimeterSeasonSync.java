package dimblend.experience.compat.multimeter;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import dimblend.experience.DimBlend;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 万用表日历读数的服务端同步。
 *
 * <p>触发口径：<b>装备即发、换维度重发、帧号变化重发、登录首 tick 自然覆盖</b>；
 * 卸下/登出清掉该玩家的服务端快照缓存（下次装上按「首个包」重发）。每 tick 只在
 * 服务器级别读取一次季节（同 tick 多玩家共用一次 memo），季节读取走
 * {@link SeasonProbe} 的缓存句柄，**不改 Serene Seasons 的 {@code seasons.toml}
 * 维度白名单**——日历只在万用表上显示，不参与任何世界季节计算。</p>
 *
 * <p>未装 Serene Seasons 时直接不发包（客户端也就永远没有帧号，日历贴图不出现）；
 * 未装 ColdSweat/Curios 时 {@link MultimeterCharm#isEquipped} 恒假，同样不发。</p>
 */
@EventBusSubscriber(modid = DimBlend.MODID)
public final class MultimeterSeasonSync {

    private static final String MOD_SERENE_SEASONS = "sereneseasons";
    /** 未知/未装 Serene Seasons 的哨兵值（合法帧号只有 0..11）。 */
    public static final int NO_FRAME = -1;

    private static final Map<UUID, Signature> SENT = new HashMap<>();
    private static long memoServerTick = Long.MIN_VALUE;
    private static int memoFrame = NO_FRAME;

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        UUID id = player.getUUID();
        if (!MultimeterCharm.isEquipped(player)) {
            SENT.remove(id);
            return;
        }
        int frame = currentFrame(server);
        if (frame < MultimeterSeasonPayload.MIN_FRAME || frame > MultimeterSeasonPayload.MAX_FRAME) {
            SENT.remove(id);
            return;
        }
        Signature signature = new Signature(player.level().dimension(), frame);
        Signature previous = SENT.get(id);
        if (previous != null && previous.equals(signature)) {
            return;
        }
        SENT.put(id, signature);
        PacketDistributor.sendToPlayer(player, new MultimeterSeasonPayload(signature.dimension(), frame));
    }

    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        SENT.remove(event.getEntity().getUUID());
        if (SENT.isEmpty()) {
            memoServerTick = Long.MIN_VALUE;
        }
    }

    /** 同 tick 只读一次季节（各维度玩家共用）；跨 tick 才重新取值。 */
    private static int currentFrame(MinecraftServer server) {
        long tick = server.getTickCount();
        if (tick == memoServerTick) {
            return memoFrame;
        }
        memoServerTick = tick;
        memoFrame = SeasonProbe.frameOf(server.overworld());
        return memoFrame;
    }

    private record Signature(ResourceKey<Level> dimension, int frame) {
    }

    private MultimeterSeasonSync() {
    }

    /**
     * Serene Seasons 的反射桥：{@code SeasonHelper.getSeasonState(Level).getSubSeason().ordinal()}。
     * Serene Seasons 是 {@code compileOnly}（且经验模块的 compileOnly 依赖里根本没有它），
     * 所以按类名绑定一次句柄；类只有在 {@code sereneseasons} 在场时才会被解析。
     */
    private static final class SeasonProbe {

        private static MethodHandle getSeasonState;
        private static MethodHandle getSubSeason;

        static int frameOf(Level level) {
            if (!ModList.get().isLoaded(MOD_SERENE_SEASONS)) {
                return NO_FRAME;
            }
            try {
                if (getSeasonState == null) {
                    bind();
                }
                Object seasonState = getSeasonState.invokeWithArguments(level);
                if (seasonState == null) {
                    return NO_FRAME;
                }
                Object subSeason = getSubSeason.invokeWithArguments(seasonState);
                if (!(subSeason instanceof Enum<?> value)) {
                    return NO_FRAME;
                }
                // SubSeason 的 ordinal 就是 calendar_00..11 的编号。
                return value.ordinal();
            } catch (Throwable t) {
                DimBlend.LOGGER.warn("[multimeter] 读取 Serene Seasons 季节失败，本次不发日历帧", t);
                getSeasonState = null;
                getSubSeason = null;
                return NO_FRAME;
            }
        }

        private static void bind() throws ReflectiveOperationException {
            ClassLoader loader = MultimeterSeasonSync.class.getClassLoader();
            Class<?> seasonHelper = Class.forName("sereneseasons.api.season.SeasonHelper", false, loader);
            Class<?> seasonState = Class.forName("sereneseasons.api.season.ISeasonState", false, loader);
            Class<?> subSeason = Class.forName("sereneseasons.api.season.Season$SubSeason", false, loader);
            MethodHandles.Lookup lookup = MethodHandles.lookup();
            getSeasonState = lookup.findStatic(seasonHelper, "getSeasonState",
                    MethodType.methodType(seasonState, Level.class));
            getSubSeason = lookup.findVirtual(seasonState, "getSubSeason",
                    MethodType.methodType(subSeason));
        }

        private SeasonProbe() {
        }
    }
}
