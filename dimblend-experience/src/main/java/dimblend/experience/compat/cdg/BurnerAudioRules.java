package dimblend.experience.compat.cdg;

/**
 * 可控燃烧室（CDG {@code BurnerBlockEntity}）的音量钳制口径（2026-11-29）。
 *
 * <p>根因（{@code dimblend-dev} 取证，CDG 1.3.15 的
 * {@code BurnerBlockEntity#tickAudio} 字节码）：{@code playLocalSound(..., heat * 0.3f, pitch, true)}。
 * 红石拉满时 {@code heat = (redstonePower + 1) * multiplier}，最高 {@code 61 * 1.1 = 67.1}，
 * 音量因此到 {@code 20.1}；而原版 {@code SoundEngine} 把
 * {@code max(volume, 1.0) * attenuation_distance} 当<b>最大可听距离</b>（{@code sounds.json} 缺省
 * {@code attenuation_distance = 16}），于是半径被放大到 {@code 20 × 16 ≈ 322} 格——整个视距都能听见，
 * 近场还过载 20 倍。</p>
 *
 * <p>钳到 {@code [0.25, 1.0]} 之后<b>半径恒为 16 格</b>（因为 {@code max(v, 1) = 1}），
 * "越热越响"的近场手感保留（0.25 → 1.0 的响度渐变），只是不再把范围放大——两者没有取舍。
 * 同一套钳制也用于点火音 {@code FLINTANDSTEEL_USE}（原 1.5 → 24 格）；熄火音 0.3 落在区间内、
 * 数值不变。</p>
 */
public final class BurnerAudioRules {

    /** 音量下限：低于它会被原版 {@code max(volume, 1)} 抬到 1（半径不变），只损失近场响度。 */
    public static final float MIN_VOLUME = 0.25F;

    /** 音量上限：1.0 时可闻半径恰为 16 格（{@code sounds.json} 的 {@code attenuation_distance}）。 */
    public static final float MAX_VOLUME = 1.0F;

    /** 把任意上游音量钳进 {@link #MIN_VOLUME}..{@link #MAX_VOLUME}。 */
    public static float clampVolume(float volume) {
        return Math.max(MIN_VOLUME, Math.min(MAX_VOLUME, volume));
    }

    private BurnerAudioRules() {
    }
}
