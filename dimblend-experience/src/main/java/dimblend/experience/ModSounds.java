package dimblend.experience;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 全部自定义音效事件（E2-E4 列车音效 + D4/D7 马达音效）。
 * 注册无条件：SoundEvent 本身对缺失的模组无副作用，
 * 播放侧由 mixin 插件的条件加载与 Config 开关双重门控。
 */
public final class ModSounds {
    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(Registries.SOUND_EVENT, DimBlend.MODID);

    /** E2：转向架行进声（每秒一条脉冲，速度映射音量/音调）。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> BOGEY_TRACK_LOOP =
            register("bogey_track_loop");
    /** E3：施加刹车（刹车强度 0→正 沿）；批次 1204 起素材换成普通刹车 `train_break_normal.ogg`，音量/音调 1.0。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> TRAIN_BRAKE =
            register("train_brake");
    /** 批次 1204：龙追刹车车厢钩挂播报（沿用旧 `train_brake.ogg`，只由 `playGlobalNormalBrakeSound` 使用）。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> BRAKE_CAR_COUPLE =
            register("brake_car_couple");
    /**
     * 批次 1204：末影刹车播报（素材 `train_break_ender.ogg`，全服、无速度门、1.0 音调）。
     * 批次 1207：素材降混为单声道（−13.7 LUFS / −6.4 dBTP / 5.011 s），播报改走
     * {@code GlobalTrainSoundPayload} 的 {@code Attenuation.NONE} 听者相对播放，
     * 不再被列车速度甩出线性衰减半径。
     */
    public static final DeferredHolder<SoundEvent, SoundEvent> ENDER_BRAKE =
            register("ender_brake");
    /** E4：松闸泄气（刹车强度 正→0 沿）。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> BRAKE_RELEASE =
            register("brake_release");
    /** D4：电动马达运转循环（|面板|>64rpm 且运转时）。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> ELECTRIC_MOTOR_LOOP =
            register("electric_motor_loop");
    /** D4：电动马达启动（进入运转态单次播放，与循环同时起、盖住循环头）。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> ELECTRIC_MOTOR_STARTUP =
            register("electric_motor_startup");
    /** D4：电动马达停转（离开运转态单次播放）。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> ELECTRIC_MOTOR_STOPPING =
            register("electric_motor_stopping");
    /** D7：电动马达过载锁存警报（|面板|>64rpm 且 kinetic 过载锁存期间，服务端每秒一次）。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> ELECTRIC_MOTOR_OVERSTRESS =
            register("motor_overstress");
    /** B6：柴油机过载警告（过载确认累计首 tick 服务端单次播放；点引信前解除过载即掐掉，点引信后播完，再 4 秒自毁；素材长 6.005 秒 ≈120 tick，2 秒确认 + 4 秒引信刚好在爆炸瞬间播完）。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> DIESEL_OVERSTRESS =
            register("diesel_overstress");
    /** H：蒸汽引擎过载警告（过载 8 秒窗口内服务端每秒 1 次，解除即停）。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> STEAM_OVERSTRESS =
            register("steam_overstress");
    /** H：蒸汽引擎断轴排气（满 8 秒过载断轴时服务端 1 次，此后 32 秒持续喷气云粒子）。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> STEAM_EXHAUST =
            register("steam_exhaust");
    /** 列车汽笛·蒸汽（汽笛六面邻接蒸汽引擎、红石上升沿触发，单次；自定义客户端实例做 256/512 距离曲线）。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> TRAIN_HORN_STEAM =
            register("train_horn_steam");
    /** 列车汽笛·柴油（邻接 CDG 三种柴油机任一）。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> TRAIN_HORN_DIESEL =
            register("train_horn_diesel");
    /** 列车汽笛·电动（邻接 CCA 电动马达/模块化电池）。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> TRAIN_HORN_ELEC =
            register("train_horn_elec");

    /*
     * Create Sabers 光剑音效组（q1_preset=A TeensySF / q4_hit_sfx=NEW / q5_block_sfx=ARC）。
     * 素材为 44.1 kHz 单声道 Vorbis，母带电平见 settings：hum −18.0 LUFS、swing −16.0/−15.9/−16.0、
     * block −15.0。全部无条件注册（`SoundEvent` 对缺失的模组无副作用），播放侧由
     * `SaberHumClient`（客户端常驻循环）与 `SaberMeleeBlockSoundMixin`（条件门控）负责。
     */

    /** 光剑常亮嗡鸣（4.000 s 无缝循环；客户端按持械手数与距离开关）。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> SABER_HUM =
            register("saber_hum");
    /** Better Combat 第一段挥砍（HORIZONTAL_PLANE / 0.75 倍伤害）。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> SABER_SWING_1 =
            register("saber_swing_1");
    /** Better Combat 第二段挥砍（FORWARD_BOX 突刺 / 1.0 倍伤害）。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> SABER_SWING_2 =
            register("saber_swing_2");
    /** Better Combat 第三段挥砍（VERTICAL_PLANE 劈砸 / 1.25 倍伤害）。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> SABER_SWING_3 =
            register("saber_swing_3");
    /** 光剑格挡招架（替换原版盾牌 `byte 29` 的盾牌格挡音，仅限光剑格挡）。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> SABER_BLOCK =
            register("saber_block");

    private static DeferredHolder<SoundEvent, SoundEvent> register(String name) {
        return SOUNDS.register(name, () ->
                SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, name)));
    }

    private ModSounds() {
    }
}
