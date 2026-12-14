package dimblend.experience.compat.createsabers;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import dimblend.experience.DimBlend;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;

/**
 * Create Sabers 光剑格挡（{@code q5_block_sfx = ARC}）的<b>纯反射</b>兼容层。
 *
 * <p>不 {@code compileOnly} 依赖 {@code create_sabers}：只用字符串引用两个成员，
 * 缺席时本模块照常编译启动，判据恒为 {@code false}（= 完全不动原版行为）。已核对
 * {@code create_sabers-1.21.1+2.0.1}（{@code javap} 签名 + CFR 反编译）：</p>
 *
 * <ul>
 *   <li>{@code leroidesafk.createsabers.item.SaberBlockState#isBlocking(LivingEntity)}
 *       → {@code public static boolean}；内部是「{@code BLOCKING_UNTIL} 里 4 tick 宽限 +
 *       {@code SaberBlocking#hasLitSaberEquipped}」。</li>
 *   <li>{@code leroidesafk.createsabers.init.CreateSabersModGameRules.SABER_SOUND}
 *       → {@code public static final GameRules.Key<GameRules.BooleanValue>}，
 *       {@code SaberTier#playHitSound} 自己也是先查这条规则再放声。</li>
 * </ul>
 *
 * <h2>为什么要替换 {@code byte 29}</h2>
 * <p>原版 {@code LivingEntity#hurt} 在「这一击被格挡吸收干净」时
 * （{@code flag = amount <= 0}，NeoForge 补丁 1142-1297 行）广播
 * {@code level.broadcastEntityEvent(this, (byte) 29)}，客户端收包后播盾牌格挡音。
 * Create Sabers 的 {@code SaberBlockingHandler#onShieldBlock} 是用
 * {@code LivingShieldBlockEvent#setBlocked(true)} 把光剑格挡塞进同一条原版分支的
 * （{@code LivingShieldBlockEvent} 的 {@code dmgBlocked} 初值就是全伤害，
 * 于是 {@code DamageContainer#setBlockedDamage} 把剩余伤害减到 0、{@code flag} 为真），
 * 所以光剑招架同样会走到 {@code byte 29}——听起来却是「盾牌被敲了一下」。</p>
 *
 * <h2>为什么判据不能读 {@code self.isBlocking()}（R1 审计 P1-2）</h2>
 * <p>{@code LivingEntity#hurt} 里 {@code CommonHooks.onDamageBlock(...)}（源 1164 行）之后
 * 还有两处会把「正在举盾」抹掉的动作，而且都在 {@code byte 29} 广播（源 1232 行）<b>之前</b>：</p>
 * <ul>
 *   <li>{@code hurtCurrentlyUsedShield(...)}（源 1167 行）在盾牌被打爆时调
 *       {@code stopUsingItem()}（{@code Player.java:1004}，Neo 修的 MC-168573）；</li>
 *   <li>{@code blockUsingShield(...)}（源 1172 行）走斧头破盾时调
 *       {@code disableShield()} → {@code stopUsingItem()}（{@code Player.java:1430}）。</li>
 * </ul>
 * <p>于是「举着打爆的盾、副手还亮着一把光剑」会被旧判据当成光剑招架，把原版盾牌音吃掉。
 * 现在改成<b>逐击来源判定</b>：在 {@code onDamageBlock} 返回的同一个栈帧里
 * （{@link #classifyShieldBlockOutcome}）记下「这一击到底是谁挡下的」，
 * 广播时只认这个标记。</p>
 *
 * <p>分流判据 {@link #shouldReplaceShieldBlockEvent} 只替换<b>光剑</b>那一支：
 * 原版盾牌（{@code originalBlocked == true}）在 {@link #classifyShieldBlockOutcome} 里
 * 就已经被排除，{@code create_sabers} 缺席时连 mixin 都不应用。</p>
 */
public final class SaberBlockCompat {

    /** 光剑招架音量：比挥砍（0.38/0.42）略高一点，因为它是「挡住了一下」的正反馈。 */
    public static final float SABER_BLOCK_VOLUME = 0.42F;

    /** 原版盾牌格挡的实体事件 id（{@code LivingEntity#hurt} 里那一处）。 */
    public static final byte SHIELD_BLOCK_ENTITY_EVENT = 29;

    private static final String SABER_BLOCK_STATE_CLASS = "leroidesafk.createsabers.item.SaberBlockState";
    private static final String IS_BLOCKING = "isBlocking";
    private static final String GAME_RULES_CLASS = "leroidesafk.createsabers.init.CreateSabersModGameRules";
    private static final String SABER_SOUND_FIELD = "SABER_SOUND";

    private static volatile Method isBlocking;
    private static volatile boolean isBlockingResolved;
    private static volatile boolean isBlockingFailed;

    private static volatile GameRules.Key<GameRules.BooleanValue> saberSoundRule;
    private static volatile boolean saberSoundResolved;
    private static volatile boolean saberSoundFailed;

    /**
     * 该实体此刻是否处于 Create Sabers 光剑格挡态。缺失类/反射失败一律 {@code false}。
     */
    public static boolean isSaberBlocking(LivingEntity entity) {
        if (entity == null) {
            return false;
        }
        Method method = blockingMethod();
        if (method == null) {
            return false;
        }
        try {
            Object result = method.invoke(null, entity);
            return result instanceof Boolean blocking && blocking;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failed) {
            disableBlockingLookup(failed);
            return false;
        }
    }

    /**
     * 该关卡的 {@code create_sabers} 音效规则是否开着；解析不到这条规则时默认 {@code true}
     * （老版本没有这条 gamerule 时不应该因为「读不到」而静音）。
     */
    public static boolean isSaberSoundEnabled(Level level) {
        if (level == null) {
            return true;
        }
        GameRules.Key<GameRules.BooleanValue> rule = saberSoundRule();
        if (rule == null) {
            return true;
        }
        try {
            return level.getGameRules().getBoolean(rule);
        } catch (RuntimeException failed) {
            return true;
        }
    }

    /**
     * 逐击来源判定（纯函数，可直接单测）：这一击是不是「由光剑挡下的」。
     *
     * <p>三个入参全部取自 {@code CommonHooks.onDamageBlock(...)} 返回的
     * {@code LivingShieldBlockEvent} 与当时的实体状态：</p>
     * <ul>
     *   <li>{@code originalBlocked} = {@code getOriginalBlock()}：原版判定（真举盾且没有破盾类伤害）
     *       是否挡下了这一击。<b>只要它是 true，这一击就属于原版盾牌</b>——哪怕同一 tick 里盾牌
     *       被打爆、{@code isBlocking()} 已经变 false，声音也必须留给原版盾牌路径。</li>
     *   <li>{@code finalBlocked} = {@code getBlocked()}：事件处理完之后是否算格挡。
     *       Create Sabers 的 {@code onShieldBlock} 只在 {@code getBlocked() == false} 时才动手
     *       （反编译可见第一句就是 {@code if (event.getBlocked()) return;}），所以
     *       {@code !originalBlocked && finalBlocked} 恰好就是「有别的来源（光剑）把它挡下了」。</li>
     *   <li>{@code saberBlocking} = {@code SaberBlockState.isBlocking(entity)}：这一 tick 该实体
     *       是否处于 Create Sabers 光剑格挡态。Create Sabers 自己还要判
     *       {@code !DamageTypeTags.BYPASSES_SHIELD} 与 {@code SaberBlocking#isFacingMeleeSource}，
     *       两者没满足时 {@code finalBlocked} 也不会被它置真，所以这里不必重复。</li>
     * </ul>
     *
     * <p>{@code create_sabers} 缺席时 {@code saberBlocking} 恒为 false，于是这条判据恒为 false，
     * 原版行为逐字不变。</p>
     */
    public static boolean classifyShieldBlockOutcome(
            boolean originalBlocked, boolean finalBlocked, boolean saberBlocking) {
        return !originalBlocked && finalBlocked && saberBlocking;
    }

    /**
     * 纯判据（可直接单测）：这次 {@code broadcastEntityEvent} 是不是「光剑招架、要换成 ARC 声」。
     *
     * <p>三条全部成立才算：事件 id 是盾牌格挡、广播实体就是自己、这一击的来源标记
     * （{@link #classifyShieldBlockOutcome}，由 {@code @Share} 在同一个 {@code hurt()} 栈帧里带来）
     * 是光剑。</p>
     *
     * <p><b>不再读 {@code self.isBlocking()}</b>：到了广播这一刻，被打爆/被斧头破掉的盾牌已经
     * {@code stopUsingItem()} 过了，那个读数的语义是「现在还在举盾吗」，答不了「这一击是谁挡的」。</p>
     */
    public static boolean shouldReplaceShieldBlockEvent(
            LivingEntity self, Entity eventEntity, byte eventId, boolean saberParryBlocked) {
        if (self == null) {
            return false;
        }
        if (eventId != SHIELD_BLOCK_ENTITY_EVENT) {
            return false;
        }
        if (eventEntity != self) {
            return false;
        }
        return saberParryBlocked;
    }

    private static Method blockingMethod() {
        Method cached = isBlocking;
        if (cached != null) {
            return cached;
        }
        if (isBlockingFailed) {
            return null;
        }
        synchronized (SaberBlockCompat.class) {
            if (isBlocking != null) {
                return isBlocking;
            }
            if (isBlockingFailed) {
                return null;
            }
            try {
                Class<?> target = Class.forName(SABER_BLOCK_STATE_CLASS, true,
                        SaberBlockCompat.class.getClassLoader());
                Method resolved = target.getMethod(IS_BLOCKING, LivingEntity.class);
                if (!java.lang.reflect.Modifier.isStatic(resolved.getModifiers())
                        || resolved.getReturnType() != boolean.class) {
                    throw new NoSuchMethodException(IS_BLOCKING + " is not a static boolean(LivingEntity)");
                }
                resolved.setAccessible(true);
                isBlocking = resolved;
                isBlockingResolved = true;
                return resolved;
            } catch (ClassNotFoundException | NoSuchMethodException | RuntimeException | LinkageError missing) {
                isBlockingFailed = true;
                DimBlend.LOGGER.debug("[saber] {}#{} unavailable, saber block sound stays vanilla ({})",
                        SABER_BLOCK_STATE_CLASS, IS_BLOCKING, missing.toString());
                return null;
            }
        }
    }

    private static void disableBlockingLookup(Throwable failed) {
        isBlocking = null;
        isBlockingResolved = false;
        isBlockingFailed = true;
        DimBlend.LOGGER.debug("[saber] {}#{} refused to run, saber block sound stays vanilla",
                SABER_BLOCK_STATE_CLASS, IS_BLOCKING, failed);
    }

    @SuppressWarnings("unchecked")
    private static GameRules.Key<GameRules.BooleanValue> saberSoundRule() {
        GameRules.Key<GameRules.BooleanValue> cached = saberSoundRule;
        if (cached != null) {
            return cached;
        }
        if (saberSoundFailed) {
            return null;
        }
        synchronized (SaberBlockCompat.class) {
            if (saberSoundRule != null) {
                return saberSoundRule;
            }
            if (saberSoundFailed) {
                return null;
            }
            try {
                Class<?> target = Class.forName(GAME_RULES_CLASS, true, SaberBlockCompat.class.getClassLoader());
                Field field = target.getField(SABER_SOUND_FIELD);
                Object value = field.get(null);
                if (!(value instanceof GameRules.Key<?> key)) {
                    throw new NoSuchFieldException(SABER_SOUND_FIELD + " is not a GameRules.Key");
                }
                saberSoundRule = (GameRules.Key<GameRules.BooleanValue>) key;
                saberSoundResolved = true;
                return saberSoundRule;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError missing) {
                saberSoundFailed = true;
                DimBlend.LOGGER.debug("[saber] {}#{} unavailable, assuming saber sounds are on ({})",
                        GAME_RULES_CLASS, SABER_SOUND_FIELD, missing.toString());
                return null;
            }
        }
    }

    /** 测试/诊断用：是否已经成功解析到光剑格挡判定。 */
    public static boolean hasSaberBlockingLookup() {
        return isBlockingResolved;
    }

    /** 测试/诊断用：是否已经成功解析到 {@code SABER_SOUND} 规则键。 */
    public static boolean hasSaberSoundRule() {
        return saberSoundResolved;
    }

    /** 测试用：清掉全部反射缓存（生产代码不会调用）。 */
    static void invalidateForTests() {
        synchronized (SaberBlockCompat.class) {
            isBlocking = null;
            isBlockingResolved = false;
            isBlockingFailed = false;
            saberSoundRule = null;
            saberSoundResolved = false;
            saberSoundFailed = false;
        }
    }

    private SaberBlockCompat() {
    }
}
