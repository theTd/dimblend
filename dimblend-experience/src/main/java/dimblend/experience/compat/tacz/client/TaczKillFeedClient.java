package dimblend.experience.compat.tacz.client;

import dimblend.experience.DimBlend;
import dimblend.experience.compat.tacz.killfeed.KillFeedBroadcastPayload;
import dimblend.experience.compat.tacz.killfeed.KillFeedRules;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;

/**
 * 击杀信息全局广播的客户端接收端（仅客户端；批次 1219）。
 *
 * <p>收到 {@link KillFeedBroadcastPayload} 后按上游 {@code tacz_kill_feed} 1.0.0 的同一套排版
 * （见 {@link KillFeedRules}）拼出本地那一行，直接塞进上游的 {@code FeedState.add(Component)}，
 * 由上游自己的 HUD 渲染器画出来 —— 不另起一套 HUD，也不改上游的配置语义。</p>
 *
 * <p>「自己击杀」的 Aqua 高亮按 payload 里的 {@code attackerUuid} 与本地玩家 UUID 比对
 * （等价于上游的 {@code attacker == mc.player}）。上游的 {@code FeedConfig} 过滤开关
 * （{@code enabled / showPlayerKills / showMobKills / showWeapon / showDistance / showHeadshots}）
 * 在这里照旧生效。</p>
 *
 * <p>对 {@code tacz_kill_feed} 与 TaCZ 的引用全部是 {@code Class.forName} 反射 + 字符串字段名，
 * 类缺失或版本改名时静默丢弃（只记一条 warn），不抛异常、不影响其他功能。</p>
 */
public final class TaczKillFeedClient {

    private static boolean warned;

    /** Called on the client main thread through {@code KillFeedNetwork.BROADCAST_RECEIVER}. */
    public static void receive(KillFeedBroadcastPayload payload) {
        if (ModList.get() == null || !ModList.get().isLoaded("tacz_kill_feed")) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) {
            return;
        }
        try {
            if (!KillFeedAccess.ensureReady()) {
                return;
            }
            if (!KillFeedAccess.enabled()) {
                return;
            }
            boolean showPlayerKills = KillFeedAccess.showPlayerKills();
            boolean showMobKills = KillFeedAccess.showMobKills();
            if (!KillFeedRules.shouldShow(payload.victimIsPlayer(), showPlayerKills, showMobKills)) {
                return;
            }
            boolean showWeapon = KillFeedAccess.showWeapon();
            boolean showDistance = KillFeedAccess.showDistance();
            boolean showHeadshots = KillFeedAccess.showHeadshots();
            boolean attackerIsSelf = payload.attackerUuid() != null
                    && payload.attackerUuid().equals(player.getUUID());
            Component weapon = showWeapon ? gunName(payload.gunId()) : null;
            MutableComponent line = KillFeedRules.buildLine(
                    payload.attackerName(),
                    attackerIsSelf,
                    payload.victimName(),
                    payload.headshot(),
                    showHeadshots,
                    weapon,
                    showWeapon,
                    payload.distance(),
                    showDistance);
            KillFeedAccess.add(line);
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                DimBlend.LOGGER.warn("[dimblend_experience] Kill-feed broadcast could not be shown ({})",
                        t.toString());
            }
        }
    }

    /**
     * 上游 {@code TimelessAPI.getCommonGunIndex(gunId).map(index -> translatable(index.getPojo().getName()))
     * .orElse(literal(gunId.getPath()))}。全反射，取不到翻译键就退回 {@code gunId.getPath()} 的 literal。
     */
    static Component gunName(@Nullable ResourceLocation gunId) {
        if (gunId == null) {
            return Component.literal("");
        }
        try {
            String key = GunIndexAccess.nameKey(gunId);
            return KillFeedRules.weaponName(gunId, key);
        } catch (Throwable ignored) {
            return KillFeedRules.weaponName(gunId, null);
        }
    }

    /** Lazily resolves {@code TimelessAPI.getCommonGunIndex(ResourceLocation)} → {@code getPojo().getName()}. */
    private static final class GunIndexAccess {
        private static boolean resolved;
        private static Method getCommonGunIndex;

        @Nullable
        private static String nameKey(ResourceLocation gunId) throws Exception {
            if (!resolved) {
                resolved = true;
                try {
                    Class<?> timeless = Class.forName("com.tacz.guns.api.TimelessAPI");
                    getCommonGunIndex = timeless.getMethod("getCommonGunIndex", ResourceLocation.class);
                } catch (Throwable t) {
                    getCommonGunIndex = null;
                }
            }
            if (getCommonGunIndex == null) {
                return null;
            }
            Object optional = getCommonGunIndex.invoke(null, gunId);
            if (!(optional instanceof java.util.Optional<?> opt) || opt.isEmpty()) {
                return null;
            }
            Object index = opt.get();
            Object pojo = index.getClass().getMethod("getPojo").invoke(index);
            Object name = pojo.getClass().getMethod("getName").invoke(pojo);
            return name instanceof String s && !s.isEmpty() ? s : null;
        }
    }

    /**
     * {@code com.samir.taczkillfeed.FeedConfig} / {@code FeedState} 的反射门面。
     * 只有 {@code tacz_kill_feed} 在场才会走到这里。
     */
    private static final class KillFeedAccess {
        private static boolean attempted;
        private static boolean ready;
        private static Field enabled;
        private static Field showMobKills;
        private static Field showPlayerKills;
        private static Field showWeapon;
        private static Field showDistance;
        private static Field showHeadshots;
        private static Method add;

        private static boolean ensureReady() throws Exception {
            if (attempted) {
                return ready;
            }
            attempted = true;
            Class<?> config = Class.forName("com.samir.taczkillfeed.FeedConfig");
            Class<?> state = Class.forName("com.samir.taczkillfeed.FeedState");
            enabled = config.getField("enabled");
            showMobKills = config.getField("showMobKills");
            showPlayerKills = config.getField("showPlayerKills");
            showWeapon = config.getField("showWeapon");
            showDistance = config.getField("showDistance");
            showHeadshots = config.getField("showHeadshots");
            add = state.getMethod("add", Component.class);
            // Upstream's onKill is cancelled at HEAD when global mode is on, so its own
            // FeedConfig.load(...) never ran: read the user's properties file ourselves first.
            Path configDir = FMLPaths.CONFIGDIR.get();
            config.getMethod("load", Path.class).invoke(null, configDir);
            ready = true;
            return true;
        }

        private static boolean flag(Field field) throws IllegalAccessException {
            return field.getBoolean(null);
        }

        private static boolean enabled() throws IllegalAccessException {
            return flag(enabled);
        }

        private static boolean showMobKills() throws IllegalAccessException {
            return flag(showMobKills);
        }

        private static boolean showPlayerKills() throws IllegalAccessException {
            return flag(showPlayerKills);
        }

        private static boolean showWeapon() throws IllegalAccessException {
            return flag(showWeapon);
        }

        private static boolean showDistance() throws IllegalAccessException {
            return flag(showDistance);
        }

        private static boolean showHeadshots() throws IllegalAccessException {
            return flag(showHeadshots);
        }

        private static void add(Component line) throws Exception {
            add.invoke(null, line);
        }

        private KillFeedAccess() {
        }
    }

    private TaczKillFeedClient() {
    }
}