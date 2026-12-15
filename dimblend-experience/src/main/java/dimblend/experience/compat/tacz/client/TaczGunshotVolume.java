package dimblend.experience.compat.tacz.client;

import com.mojang.blaze3d.audio.Channel;
import dimblend.experience.compat.connected.LinkedTransmitterDebugSettings;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * TaCZ 枪声独立音量（{@code c4_gunshot_volume} 核心状态）。
 *
 * <p>目标：在 {@code Options -> Sounds} 里给枪声一条独立滑条（语言键
 * {@code soundCategory.dimblend_experience.gunshot}），与 vanilla 的 Players 分类彻底解耦：</p>
 * <ul>
 *   <li>Players = 0、枪声 = 1.0：枪声照常播放与保持，不被 Players 滑条静音或停掉；</li>
 *   <li>Players = 1、枪声 = 0.0：枪声立刻停止（后续新枪声也不再起播），其他 Players 音效不受影响；</li>
 *   <li>Master = 0：仍走 vanilla 的 listener gain 与 {@code stopAll()}，所有声音包括枪声一起静音；</li>
 *   <li>Extreme Sound Muffler（ESM）链保留：枪声分类增益在
 *       {@code SoundEngine#getVolume(SoundSource)} 里换成独立枪声音量，随后照常经过
 *       {@code calculateVolume(float, SoundSource)} 及 ESM 对 {@code Mth.clamp} 的
 *       {@code @ModifyArg}，再乘 ESM 的消音系数，不是绕过整条音量链。</li>
 * </ul>
 *
 * <h2>标记时机</h2>
 * <p>TaCZ 的 {@code SoundPlayManager#playClientSound} 在返回前就调用
 * {@code SoundManager#play(SoundInstance)}，所以必须在 {@code SoundManager#play} 之前打标：
 * {@code TaczSoundPlayManagerGunshotMixin} 用可嵌套的 {@link #enterGunshotContext()} /
 * {@link #exitGunshotContext()} 包住 {@code playShootSound} / {@code playSilenceSound} /
 * {@code playMessageSound}（仅 {@code shoot_3p}/{@code silence_3p}），并在
 * {@code playClientSound} 的 {@code SoundManager#play} 调用前对当前线程处于枪声上下文里的实例
 * 调用 {@link #markGunshot(SoundInstance)}。</p>
 *
 * <h2>弱引用标记</h2>
 * <p>{@code GunSoundInstance}/{@code EntityTrackingGunSoundInstance} 继承
 * {@code AbstractSoundInstance}，两者都不覆写 {@code equals}/{@code hashCode}（已用 javap 核对），
 * 因此以 {@code WeakHashMap} 按对象身份保存标记；条目在声音对象被 SoundEngine 释放后可回收。
 * 映射用 {@link Collections#synchronizedMap(Map)} 包裹，读写在客户端主线程/渲染线程下都安全。</p>
 *
 * <h2>当前播放声音上下文</h2>
 * <p>{@code SoundEngine#calculateVolume(float, SoundSource)} / {@code getVolume(SoundSource)}
 * 拿不到 {@code SoundInstance}，所以由 {@code TaczGunshotSoundEngineMixin} 在
 * {@code play} 与 {@code calculateVolume(SoundInstance)} 的调用点用
 * {@link #pushActiveSound(SoundInstance)} / {@link #restoreActiveSound(SoundInstance)} 绑定
 * 当前实例，供 {@code getVolume} 判断是否把 PLAYERS 增益换成枪声增益。</p>
 */
public final class TaczGunshotVolume {

    /**
     * {@code SoundEngine} 混入接口：只重算已打标枪声通道的音量（不触碰非枪声通道）。
     * 由 {@code TaczGunshotSoundEngineMixin} 实现并登记到本类。
     */
    public interface ActiveChannels {
        void dimblend$refreshGunshotChannels();
    }

    /** 声音选项界面的滑条标题键（需在 lang 三语补齐）。 */
    public static final String TRANSLATION_KEY = "soundCategory.dimblend_experience.gunshot";

    /** 默认枪声音量：1.0 与原版 Players 音量 100% 等价。 */
    public static final double DEFAULT_VOLUME = LinkedTransmitterDebugSettings.DEFAULT_GUNSHOT_VOLUME;

    /** TaCZ 的 {@code SoundManager} 枪声声音名：本地与第三人称开火/消音开火。 */
    private static final Set<String> GUNSHOT_SOUND_NAMES = Set.of(
            "shoot", "shoot_3p",
            "silence", "silence_3p");

    /** 当前线程的枪声上下文嵌套深度。 */
    private static final ThreadLocal<Integer> GUNSHOT_CONTEXT_DEPTH = new ThreadLocal<>();

    /** 已打标的枪声实例（身份语义；弱键避免长期持有已播完的实例）。 */
    private static final Map<SoundInstance, Boolean> GUNSHOT_SOUNDS =
            Collections.synchronizedMap(new WeakHashMap<>());

    /** 正在被 SoundEngine 计算音量的实例（由 mixin 在调用点压栈/还原）。 */
    private static final ThreadLocal<SoundInstance> ACTIVE_SOUND = new ThreadLocal<>();

    /**
     * 当前客户端 {@code SoundEngine} 的混入回调（弱引用，避免配置类长期持有引擎实例）。
     * 由 {@code TaczGunshotSoundEngineMixin} 在 {@code SoundEngine} 构造结束注入登记。
     */
    private static volatile WeakReference<ActiveChannels> activeChannels;

    /** 滑条在界面里改过但尚未写入 TOML。 */
    private static volatile boolean pendingSave;

    /** {@code ServerMessageSound#getSoundName()} 的反射缓存（TaCZ 不是编译期依赖）。 */
    private static final ClassValue<Optional<Method>> SOUND_NAME_GETTER = new ClassValue<>() {
        @Override
        protected Optional<Method> computeValue(Class<?> type) {
            try {
                return Optional.of(type.getMethod("getSoundName"));
            } catch (ReflectiveOperationException | SecurityException missing) {
                return Optional.empty();
            }
        }
    };

    /**
     * 委托包装器的 {@code public SoundInstance instance} 字段反射缓存。
     * Sable 在 {@code SoundEngine#play} HEAD 把列车子维度里的声音包成
     * {@code MovingSoundInstanceDelegate}，标记挂在原实例上，需要沿该字段解包。
     */
    private static final ClassValue<Optional<Field>> DELEGATE_INSTANCE_FIELD = new ClassValue<>() {
        @Override
        protected Optional<Field> computeValue(Class<?> type) {
            try {
                Field field = type.getField("instance");
                if (Modifier.isStatic(field.getModifiers())
                        || !SoundInstance.class.isAssignableFrom(field.getType())) {
                    return Optional.empty();
                }
                return Optional.of(field);
            } catch (ReflectiveOperationException | SecurityException missing) {
                return Optional.empty();
            }
        }
    };

    /** {@link #isGunshot(SoundInstance)} 沿委托包装器解包的最大跳数。 */
    private static final int MAX_DELEGATE_HOPS = 4;

    // ------------------------------------------------------------------
    // 枪声上下文与标记
    // ------------------------------------------------------------------

    /** 进入枪声播放上下文（可嵌套；异常路径由 mixin 的 try/finally 保证成对退出）。 */
    public static void enterGunshotContext() {
        Integer depth = GUNSHOT_CONTEXT_DEPTH.get();
        GUNSHOT_CONTEXT_DEPTH.set(depth == null ? 1 : depth + 1);
    }

    /** 退出枪声播放上下文；多退不会变成负数（深度归零时移除 ThreadLocal）。 */
    public static void exitGunshotContext() {
        Integer depth = GUNSHOT_CONTEXT_DEPTH.get();
        if (depth == null || depth <= 1) {
            GUNSHOT_CONTEXT_DEPTH.remove();
        } else {
            GUNSHOT_CONTEXT_DEPTH.set(depth - 1);
        }
    }

    /** 当前线程是否处于枪声播放上下文里。 */
    public static boolean isInGunshotContext() {
        Integer depth = GUNSHOT_CONTEXT_DEPTH.get();
        return depth != null && depth > 0;
    }

    /** 给即将交给 {@code SoundManager#play} 的实例打枪声标记。 */
    public static void markGunshot(@Nullable SoundInstance sound) {
        if (sound == null) {
            return;
        }
        GUNSHOT_SOUNDS.put(sound, Boolean.TRUE);
    }

    /**
     * 该实例（或其委托包装链）是否被标记为枪声。
     *
     * <p>Sable 的 {@code SoundEngineMixin} 会在 {@code SoundEngine#play} HEAD 把列车子维度声音包成
     * {@code MovingSoundInstanceDelegate}（持有 {@code public SoundInstance instance} 字段），
     * 标记挂在原实例上，因此沿包装链有限跳数解包；自环/环引用在跳数上限内安全终止。</p>
     */
    public static boolean isGunshot(@Nullable SoundInstance sound) {
        SoundInstance current = sound;
        for (int hops = 0; current != null && hops <= MAX_DELEGATE_HOPS; hops++) {
            if (GUNSHOT_SOUNDS.containsKey(current)) {
                return true;
            }
            if (hops == MAX_DELEGATE_HOPS) {
                break;
            }
            SoundInstance delegate = delegateOf(current);
            if (delegate == null || delegate == current) {
                return false;
            }
            current = delegate;
        }
        return false;
    }

    @Nullable
    private static SoundInstance delegateOf(SoundInstance sound) {
        Optional<Field> cached = DELEGATE_INSTANCE_FIELD.get(sound.getClass());
        if (cached.isEmpty()) {
            return null;
        }
        try {
            Object value = cached.get().get(sound);
            return value instanceof SoundInstance delegate ? delegate : null;
        } catch (ReflectiveOperationException | RuntimeException failed) {
            return null;
        }
    }

    /**
     * TaCZ 枪声声音名判定（供 {@code ServerMessageSound#getSoundName()} 使用）：
     * 只有开火/消音开火算枪声；{@code reload_empty}/{@code dry_fire} 等非枪声返回 false。
     */
    public static boolean isGunshotSoundName(@Nullable String soundName) {
        return soundName != null && GUNSHOT_SOUND_NAMES.contains(soundName);
    }

    /**
     * 反射读取 TaCZ {@code ServerMessageSound#getSoundName()}；TaCZ 不在场或版本改名时返回 null。
     */
    @Nullable
    public static String messageSoundName(@Nullable Object message) {
        if (message == null) {
            return null;
        }
        Optional<Method> getter = SOUND_NAME_GETTER.get(message.getClass());
        if (getter.isEmpty()) {
            return null;
        }
        try {
            Object value = getter.get().invoke(message);
            return value instanceof String soundName ? soundName : null;
        } catch (ReflectiveOperationException | RuntimeException failed) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // SoundEngine 当前声音上下文
    // ------------------------------------------------------------------

    /**
     * 把 {@code sound} 设为当前线程正在计算音量的实例，返回之前的值供 finally 还原。
     */
    @Nullable
    public static SoundInstance pushActiveSound(@Nullable SoundInstance sound) {
        SoundInstance previous = ACTIVE_SOUND.get();
        if (sound == null) {
            ACTIVE_SOUND.remove();
        } else {
            ACTIVE_SOUND.set(sound);
        }
        return previous;
    }

    /** 还原 {@link #pushActiveSound(SoundInstance)} 返回的旧值。 */
    public static void restoreActiveSound(@Nullable SoundInstance previous) {
        if (previous == null) {
            ACTIVE_SOUND.remove();
        } else {
            ACTIVE_SOUND.set(previous);
        }
    }

    /** 当前线程正在计算音量的实例是否是已标记的枪声。 */
    public static boolean isActiveSoundGunshot() {
        SoundInstance active = ACTIVE_SOUND.get();
        return active != null && isGunshot(active);
    }

    // ------------------------------------------------------------------
    // 音量数学
    // ------------------------------------------------------------------

    /** 配置里的枪声音量（0.0 - 1.0）。 */
    public static double currentGunshotVolume() {
        return LinkedTransmitterDebugSettings.gunshotVolume();
    }

    /** {@link #currentGunshotVolume()} 的同义入口（brief 里的 {@code getGunshotVolume()} 名称）。 */
    public static double getGunshotVolume() {
        return currentGunshotVolume();
    }

    /** 夹到 {@code [0, 1]}；非有限值回落默认 1.0（与配置写入同口径）。 */
    public static double clampVolume(double value) {
        if (!Double.isFinite(value)) {
            return DEFAULT_VOLUME;
        }
        return Math.max(0.0D, Math.min(1.0D, value));
    }

    /**
     * 某个分类滑条对声音实例的增益：非枪声返回原分类增益；
     * 枪声忽略 Players 增益，直接使用夹紧后的枪声音量（Players = 0 不影响枪声，枪声 = 0 才静音）。
     */
    public static float effectiveCategoryVolume(boolean gunshot, float playersVolume, double gunshotVolume) {
        if (!gunshot) {
            return playersVolume;
        }
        return clampGunshotGain(gunshotVolume);
    }

    /** 当前枪声分类增益（{@code SoundEngine#getVolume} 用）。 */
    public static float effectiveGunshotGain() {
        return clampGunshotGain(currentGunshotVolume());
    }

    /** 引擎最终音量：{@code clamp(soundVolume * categoryGain, 0, 1)}，非有限一律 0。 */
    public static float effectiveVolume(float soundVolume, boolean gunshot, float playersVolume, double gunshotVolume) {
        float categoryGain = effectiveCategoryVolume(gunshot, playersVolume, gunshotVolume);
        if (!Float.isFinite(soundVolume) || !Float.isFinite(categoryGain)) {
            return 0.0F;
        }
        return Math.max(0.0F, Math.min(1.0F, soundVolume * categoryGain));
    }

    private static float clampGunshotGain(double gunshotVolume) {
        // 与 clampVolume/配置写入保持同一口径：非有限值回落默认 1.0，其余夹到 [0, 1]。
        return (float) clampVolume(gunshotVolume);
    }

    /**
     * {@code SoundEngine#tickNonPaused} 的 tick 门控返回值。
     *
     * <p>已打标枪声始终返回 {@code 1.0F}，避免进入原版 {@code f2 <= 0.0F} 分支——该分支只把实例
     * 从 {@code instanceToChannel} 移除，会泄漏 {@code soundDeleteTime}、{@code instanceBySource}
     * 与 {@code tickingSounds}。枪声归零时由滑条回调先 {@code Channel::stop}，下一 tick 因
     * {@code f2 > 0} 且 {@code channelHandle.isStopped()} 走原版完整清理分支。非枪声原样返回
     * 分类音量。</p>
     */
    public static float tickGateCategoryVolume(boolean gunshot, float vanillaVolume) {
        return gunshot ? 1.0F : vanillaVolume;
    }

    // ------------------------------------------------------------------
    // 声音选项界面
    // ------------------------------------------------------------------

    /**
     * 创建枪声滑条 {@link OptionInstance}，初值取当前配置值。
     *
     * <p>标签格式与 vanilla {@code Options.percentValueOrOffLabel} 一致（0% 显示 OFF，
     * 其余显示 {@code options.percent_value}）；该原版方法是 {@code private static}，
     * 这里在本地复刻同一格式。</p>
     */
    public static OptionInstance<Double> createOption() {
        double initial = clampVolume(currentGunshotVolume());
        return new OptionInstance<>(
                TRANSLATION_KEY,
                OptionInstance.noTooltip(),
                (caption, value) -> percentOrOffLabel(caption, value),
                OptionInstance.UnitDouble.INSTANCE,
                initial,
                value -> onOptionChanged(value));
    }

    private static Component percentOrOffLabel(Component caption, double value) {
        if (value == 0.0D) {
            return Options.genericValueLabel(caption, CommonComponents.OPTION_OFF);
        }
        return Component.translatable("options.percent_value", caption, (int)(value * 100.0D));
    }

    private static void onOptionChanged(double value) {
        LinkedTransmitterDebugSettings.setGunshotVolume(value, false);
        pendingSave = true;
        refreshActiveGunshotChannels();
    }

    /**
     * 只刷新已打标枪声通道的音量：通过 {@link ActiveChannels} 由 {@code SoundEngine} 混入实现
     * 遍历 {@code instanceToChannel}，仅对 {@link #isGunshot(SoundInstance)} 的实例重算
     * {@code calculateVolume(sound)} 并设置/停止对应通道；非枪声通道一个都不碰。
     *
     * <p>引擎尚未登记（客户端启动前 / 单测环境）时静默跳过。</p>
     */
    public static void refreshActiveGunshotChannels() {
        WeakReference<ActiveChannels> ref = activeChannels;
        ActiveChannels channels = ref == null ? null : ref.get();
        if (channels != null) {
            channels.dimblend$refreshGunshotChannels();
        }
    }

    /**
     * {@code TaczGunshotSoundEngineMixin} 在 {@code SoundEngine} 构造完成时登记引擎回调。
     * 供 mixin 调用，不应在业务代码里调用。
     */
    public static void setActiveChannels(@Nullable ActiveChannels channels) {
        activeChannels = channels == null ? null : new WeakReference<>(channels);
        LinkedTransmitterDebugSettings.setGunshotVolumeReloadListener(
                channels == null ? null : TaczGunshotVolume::scheduleRefreshActiveGunshotChannels);
    }

    /** TOML 重载回调：把通道刷新切回客户端主线程执行。 */
    private static void scheduleRefreshActiveGunshotChannels() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) {
            mc.execute(TaczGunshotVolume::refreshActiveGunshotChannels);
        }
    }

    /** 供 {@code SoundEngine} 混入设置通道音量（lambda 留在普通类里，避免 mixin 合成方法）。 */
    public static Consumer<Channel> channelVolumeSetter(float volume) {
        return channel -> channel.setVolume(volume);
    }

    /** 供 {@code SoundEngine} 混入停止通道（lambda 留在普通类里，避免 mixin 合成方法）。 */
    public static Consumer<Channel> channelStopper() {
        return Channel::stop;
    }

    /** 把界面里改过的枪声音量写入 TOML；没改过不动磁盘（保留手写精度）。 */
    public static void flushPendingSave() {
        if (!pendingSave) {
            return;
        }
        pendingSave = false;
        LinkedTransmitterDebugSettings.setGunshotVolume(currentGunshotVolume(), true);
    }

    /**
     * 把枪声滑条插到 {@code PLAYERS} 滑条后面（纯函数，便于单测）。
     *
     * <ul>
     *   <li>原数组保持不动，返回新数组；</li>
     *   <li>{@code playersOption} 存在时插在它紧后面，使 2 列布局配成
     *       {@code (PLAYERS, GUNSHOT)}、{@code (AMBIENT, VOICE)}；</li>
     *   <li>{@code playersOption} 缺失（或不在数组里）时兜底追加到末尾；</li>
     *   <li>原数组已包含同一个 {@code gunshotOption} 时不重复插入；</li>
     *   <li>原数组为 null 时退化为只含枪声滑条的新数组。</li>
     * </ul>
     */
    public static OptionInstance<?>[] insertAfterPlayers(
            OptionInstance<?>[] original,
            @Nullable OptionInstance<?> playersOption,
            @Nullable OptionInstance<?> gunshotOption) {
        if (original == null) {
            return gunshotOption == null
                    ? new OptionInstance<?>[0]
                    : new OptionInstance<?>[] {gunshotOption};
        }
        if (gunshotOption == null) {
            return Arrays.copyOf(original, original.length);
        }
        int playersIndex = -1;
        for (int i = 0; i < original.length; i++) {
            if (original[i] == gunshotOption) {
                return Arrays.copyOf(original, original.length);
            }
            if (playersOption != null && playersIndex < 0 && original[i] == playersOption) {
                playersIndex = i;
            }
        }
        int insertAt = playersIndex >= 0 ? playersIndex + 1 : original.length;
        OptionInstance<?>[] result = new OptionInstance<?>[original.length + 1];
        System.arraycopy(original, 0, result, 0, insertAt);
        result[insertAt] = gunshotOption;
        System.arraycopy(original, insertAt, result, insertAt + 1, original.length - insertAt);
        return result;
    }

    /** 仅测试用：清空上下文深度、当前声音、标记、引擎登记与待保存状态。 */
    public static void resetForTests() {
        GUNSHOT_CONTEXT_DEPTH.remove();
        ACTIVE_SOUND.remove();
        GUNSHOT_SOUNDS.clear();
        activeChannels = null;
        LinkedTransmitterDebugSettings.setGunshotVolumeReloadListener(null);
        pendingSave = false;
    }

    private TaczGunshotVolume() {
    }
}
