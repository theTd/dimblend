package dimblend.experience.compat.connected;

import dimblend.experience.DimBlend;
import javax.annotation.Nullable;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * 客户端配置（{@code config/dimblend_experience-client.toml}）。
 *
 * <p>本来只装「联动传导器排障日志」一项；Create Sabers 光剑常亮嗡鸣的两项
 * （{@code saberHumEnabled} / {@code saberHumVolume}，q2_hum = R16_SLIDER）也挂在这里，
 * 复用的是 {@code DimBlend} 构造器里早就注册好的那一份
 * {@code ModConfig.Type.CLIENT} 配置，不再新增第二个客户端配置文件。原有
 * {@code linkedTransmitterDiagnostics} 的键名、默认值与 {@link #enabled()} /
 * {@link #setEnabled(boolean)} API 逐字未动。</p>
 *
 * <p>读取侧一律走 volatile 缓存（{@code SaberHumClient} 每 tick 读），
 * 只有 {@code Loading}/{@code Reloading}/{@code Unloading} 事件里才重新解包 spec：
 * 客户端 tick 线程读配置值不走 night-config 的同步块。</p>
 *
 * <p>写入侧（{@code Mods -&gt; DimBlend Experience -&gt; Config} 的界面）分两档：
 * {@link #setSaberHumVolume(double, boolean)} 的 {@code save = false} 只改缓存，
 * 玩家拖着滑条就能听到实时变化；松手 / Done / Esc / Reset 才写 TOML。
 * 这样一次拖动不会按像素刷盘，而键盘方向键调整（不经过 {@code onRelease}）也能靠
 * 界面关闭时的那一次保存落盘。</p>
 */
@EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class LinkedTransmitterDebugSettings {

    /** 光剑嗡鸣默认音量（与 q2 试听的 30% 滑条一致）。 */
    public static final double DEFAULT_SABER_HUM_VOLUME = 0.30D;
    /** 光剑嗡鸣默认开关。 */
    public static final boolean DEFAULT_SABER_HUM_ENABLED = true;
    /** TaCZ 枪声独立音量默认值（1.0 = 与 PLAYERS 滑条原样一致）。 */
    public static final double DEFAULT_GUNSHOT_VOLUME = 1.0D;
    /** 日志里用的配置文件名（写盘失败时提示去哪儿看）。 */
    private static final String CONFIG_FILE_NAME = "config/dimblend_experience-client.toml";

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
    private static final ModConfigSpec.BooleanValue SABLE_PLAYER_DYNAMIC_LIGHT = BUILDER
            .comment("Mirror your dynamic light inside the current Sable carriage. Disable to reduce section rebuilds.",
                    "让本机玩家的动态光源照亮所在的 Sable 车厢。关闭可减少区段重建。默认开启。")
            .define("sablePlayerDynamicLight", true);
    private static final ModConfigSpec.BooleanValue ENABLED = BUILDER
            .comment("Record linked transmitter interaction and player pose diagnostics in the game log. Also toggled by /dbx linkeddiag.")
            .define("linkedTransmitterDiagnostics", false);
    private static final ModConfigSpec.BooleanValue SABER_HUM_ENABLED = BUILDER
            .comment("Play the continuous light saber idle hum while a lit Create Sabers saber is held.",
                    "Only applies when Create Sabers is installed. Default: true.")
            .define("saberHumEnabled", DEFAULT_SABER_HUM_ENABLED);
    private static final ModConfigSpec.DoubleValue SABER_HUM_VOLUME = BUILDER
            .comment("Light saber idle hum volume slider (0.0 - 1.0).",
                    "Default: 0.30. The hum is mixed ~8 dB under the ignition sound at this value; 0.0 silences it.",
                    "Applies live; set saberHumEnabled to false to remove the hum entirely.")
            .defineInRange("saberHumVolume", DEFAULT_SABER_HUM_VOLUME, 0.0D, 1.0D);
    private static final ModConfigSpec.DoubleValue GUNSHOT_VOLUME = BUILDER
            .comment("Independent volume slider for TaCZ gunshot sounds (0.0 - 1.0).",
                    "Default: 1.0. Decoupled from the vanilla Players slider: Players = 0 no longer silences gunshots,",
                    "and 0.0 silences gunshots without affecting other Players-category sounds.",
                    "Shown in Options -> Sounds right after the Players slider while TaCZ is installed.")
            .defineInRange("gunshotVolume", DEFAULT_GUNSHOT_VOLUME, 0.0D, 1.0D);
    public static final ModConfigSpec SPEC = BUILDER.build();

    private static volatile boolean enabled;
    private static volatile boolean sablePlayerDynamicLight = true;
    private static volatile boolean saberHumEnabled = DEFAULT_SABER_HUM_ENABLED;
    private static volatile double saberHumVolume = DEFAULT_SABER_HUM_VOLUME;
    private static volatile double gunshotVolume = DEFAULT_GUNSHOT_VOLUME;
    /** TOML 重载导致 {@code gunshotVolume} 变化时的客户端刷新回调（避免 common 类依赖客户端类）。 */
    private static volatile Runnable gunshotVolumeReloadListener;

    public static boolean enabled() {
        return enabled;
    }

    public static boolean sablePlayerDynamicLight() {
        return sablePlayerDynamicLight;
    }

    /** Create Sabers 光剑嗡鸣总开关；配置未加载时回落到 {@code true}。 */
    public static boolean saberHumEnabled() {
        return saberHumEnabled;
    }

    /** Create Sabers 光剑嗡鸣音量系数（0.0 - 1.0）；配置未加载时回落到 {@code 0.30}。 */
    public static double saberHumVolume() {
        return saberHumVolume;
    }

    /** TaCZ 枪声独立音量（0.0 - 1.0）；配置未加载时回落到 {@code 1.0}。 */
    public static double gunshotVolume() {
        return gunshotVolume;
    }

    /** 注册/清除 TOML 重载后的枪声音量刷新回调；传 {@code null} 清除。 */
    public static void setGunshotVolumeReloadListener(@Nullable Runnable listener) {
        gunshotVolumeReloadListener = listener;
    }

    public static void setEnabled(boolean value) {
        synchronized (LinkedTransmitterDebugSettings.class) {
            if (!SPEC.isLoaded()) {
                throw new IllegalStateException("Linked transmitter debug config is not loaded");
            }
            ENABLED.set(value);
        }
        try {
            SPEC.save();
        } finally {
            refresh();
        }
    }

    /**
     * 光剑嗡鸣总开关（Mods -&gt; Config 界面的 ON/OFF 开关）。
     *
     * <p>先写 volatile 缓存再落盘：{@code SaberHumSound#tick} 每 tick 都读缓存，
     * 点下开关的下一 tick 就该生效。{@code SPEC} 未加载时（换存档、配置热重载的时间窗）
     * 只改内存不碰磁盘——那条路径上 {@code ConfigValue#set} 会抛，{@code SPEC.save} 会 NPE。</p>
     */
    public static void setSaberHumEnabled(boolean value) {
        synchronized (LinkedTransmitterDebugSettings.class) {
            saberHumEnabled = value;
            if (!SPEC.isLoaded()) {
                return;
            }
            SABER_HUM_ENABLED.set(value);
        }
        saveQuietly();
    }

    /**
     * 光剑嗡鸣音量（0.0 - 1.0），写入 TOML。
     *
     * @see #setSaberHumVolume(double, boolean)
     */
    public static void setSaberHumVolume(double value) {
        setSaberHumVolume(value, true);
    }

    /**
     * 光剑嗡鸣音量。
     *
     * @param value 0.0 - 1.0；非有限值回落默认 0.30，有限值夹到 {@code [0.0, 1.0]}
     * @param save  {@code false} = 只改内存（滑条拖动中的实时试听，不每个像素写一次磁盘）；
     *              {@code true} = 同时写 TOML（松手 / Done / Esc / Reset）
     */
    public static void setSaberHumVolume(double value, boolean save) {
        double clamped = clampVolume(value);
        synchronized (LinkedTransmitterDebugSettings.class) {
            saberHumVolume = clamped;
            if (save && SPEC.isLoaded()) {
                SABER_HUM_VOLUME.set(clamped);
            }
        }
        if (save) {
            saveQuietly();
        }
    }

    /** 恢复默认（开关 ON + 滑条 30%）并落盘。界面的「Reset Defaults (30%)」按钮走这条。 */
    public static void resetSaberHumDefaults() {
        synchronized (LinkedTransmitterDebugSettings.class) {
            saberHumEnabled = DEFAULT_SABER_HUM_ENABLED;
            saberHumVolume = DEFAULT_SABER_HUM_VOLUME;
            if (!SPEC.isLoaded()) {
                return;
            }
            SABER_HUM_ENABLED.set(DEFAULT_SABER_HUM_ENABLED);
            SABER_HUM_VOLUME.set(DEFAULT_SABER_HUM_VOLUME);
        }
        saveQuietly();
    }

    /** TaCZ 枪声独立音量（0.0 - 1.0），写入 TOML。 */
    public static void setGunshotVolume(double value) {
        setGunshotVolume(value, true);
    }

    /**
     * TaCZ 枪声独立音量。
     *
     * <p>与 {@link #setSaberHumVolume(double, boolean)} 同款两档写入：滑条拖动中只改
     * volatile 缓存（{@code save = false}），声音选项界面 {@code removed()} 时再由
     * {@code TaczGunshotVolume.flushPendingSave()} 落盘；非有限值回落默认 1.0。</p>
     */
    public static void setGunshotVolume(double value, boolean save) {
        double clamped = clampGunshotVolume(value);
        synchronized (LinkedTransmitterDebugSettings.class) {
            gunshotVolume = clamped;
            if (save && SPEC.isLoaded()) {
                GUNSHOT_VOLUME.set(clamped);
            }
        }
        if (save) {
            saveQuietly();
        }
    }

    /**
     * 写盘失败不该把界面/游戏带崩：volatile 缓存已经是新值，玩家听到的就是他刚选的，
     * 顶多下次启动回到旧值。
     */
    private static void saveQuietly() {
        if (!SPEC.isLoaded()) {
            return;
        }
        try {
            SPEC.save();
        } catch (RuntimeException failed) {
            DimBlend.LOGGER.warn("[dimblend_experience] failed to save {}", CONFIG_FILE_NAME, failed);
        }
    }

    private static double clampVolume(double value) {
        if (!Double.isFinite(value)) {
            return DEFAULT_SABER_HUM_VOLUME;
        }
        return Math.max(0.0D, Math.min(1.0D, value));
    }

    private static double clampGunshotVolume(double value) {
        if (!Double.isFinite(value)) {
            return DEFAULT_GUNSHOT_VOLUME;
        }
        return Math.max(0.0D, Math.min(1.0D, value));
    }

    @SubscribeEvent
    public static void loaded(ModConfigEvent.Loading event) {
        if (event.getConfig().getSpec() == SPEC) {
            refresh();
        }
    }

    @SubscribeEvent
    public static void reloaded(ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() == SPEC) {
            refresh();
        }
    }

    @SubscribeEvent
    public static synchronized void unloaded(ModConfigEvent.Unloading event) {
        if (event.getConfig().getSpec() == SPEC) {
            double previousGunshotVolume = gunshotVolume;
            enabled = false;
            sablePlayerDynamicLight = true;
            // 卸载后回到安全默认值：嗡鸣按默认 30% 继续工作，而不是突然静音或残留旧滑条。
            saberHumEnabled = DEFAULT_SABER_HUM_ENABLED;
            saberHumVolume = DEFAULT_SABER_HUM_VOLUME;
            gunshotVolume = DEFAULT_GUNSHOT_VOLUME;
            if (Double.compare(previousGunshotVolume, gunshotVolume) != 0) {
                notifyGunshotVolumeReloaded();
            }
        }
    }

    private static synchronized void refresh() {
        double previousGunshotVolume = gunshotVolume;
        enabled = SPEC.isLoaded() && ENABLED.get();
        sablePlayerDynamicLight = readBoolean(SABLE_PLAYER_DYNAMIC_LIGHT, true);
        saberHumEnabled = readBoolean(SABER_HUM_ENABLED, DEFAULT_SABER_HUM_ENABLED);
        saberHumVolume = readDouble(SABER_HUM_VOLUME, DEFAULT_SABER_HUM_VOLUME);
        gunshotVolume = clampGunshotVolume(readDouble(GUNSHOT_VOLUME, DEFAULT_GUNSHOT_VOLUME));
        if (Double.compare(previousGunshotVolume, gunshotVolume) != 0) {
            notifyGunshotVolumeReloaded();
        }
    }

    private static void notifyGunshotVolumeReloaded() {
        Runnable listener = gunshotVolumeReloadListener;
        if (listener != null) {
            listener.run();
        }
    }

    /**
     * spec 未加载时 {@code ConfigValue#get()} 抛 {@link IllegalStateException}
     * （换存档、配置热重载的时间窗里会出现），这里统一回落到默认值而不是把异常抛到事件总线。
     */
    private static boolean readBoolean(ModConfigSpec.BooleanValue value, boolean fallback) {
        if (!SPEC.isLoaded()) {
            return fallback;
        }
        try {
            return value.get();
        } catch (RuntimeException notUsableYet) {
            return fallback;
        }
    }

    private static double readDouble(ModConfigSpec.DoubleValue value, double fallback) {
        if (!SPEC.isLoaded()) {
            return fallback;
        }
        try {
            double read = value.get();
            return Double.isFinite(read) ? read : fallback;
        } catch (RuntimeException notUsableYet) {
            return fallback;
        }
    }

    private LinkedTransmitterDebugSettings() {
    }
}
