package dimblend.experience.compat.coldsweat;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * 坐在 Create 坐垫上的玩家持续获得 Cold Sweat「恩典」（4 秒，起身后自然走完）。
 *
 * <p><b>零硬依赖 Cold Sweat：</b>效果按注册名 {@code cold_sweat:grace} 走
 * {@code BuiltInRegistries.MOB_EFFECT.getHolder(ResourceLocation)} 取 {@link Holder}，
 * 不 import {@code com.momosoftworks.*} 的任何一个类。Cold Sweat 缺席时查表为空、本监听器整条空转，
 * 不会 {@code NoClassDefFoundError}。</p>
 *
 * <p><b>为什么必须 {@code ModList.isLoaded("create")} 门控在注册期：</b>{@link CreateSeatLookup}
 * 直接引用 Create 的 {@code SeatEntity} / {@code AbstractContraptionEntity}。Create 缺席时
 * 连"调用它再判空"都不行——方法体第一次执行就会在类型解析上抛 {@code NoClassDefFoundError}。
 * 所以门控放在 {@link #register()} 里，缺席时连事件监听器都不挂，tick 开销为零。</p>
 *
 * <p><b>为什么 {@code PlayerTickEvent.Post} 而不是每 tick 扫全部实体：</b>Create 的座位不会给
 * 玩家任何"已入座"标记，但 {@code Entity#getVehicle()} 是 O(1) 字段读取。服务端每 tick 每个玩家
 * 一次判空 + 一次 {@code instanceof}，绝大多数 tick 在这两步就结束，不会走到 Create 的
 * {@code Contraption#getSeatOf}（那次是 HashMap 查表）以外的东西。</p>
 *
 * <p><b>效果标志 {@code (false, false, true)}</b> 与 Cold Sweat 2.4.2 原生首次进服恩典逐字节一致
 * （{@code ApplyPotionEffects#onPlayerJoin} 的 {@code new MobEffectInstance(GRACE, GRACE_LENGTH, 0, false, false, true)}）：
 * 环境效果关、粒子关、图标显示。同一效果的两次施加在客户端不会叠出两行图标。</p>
 */
public final class SeatGraceHandler {

    /** 类初始化时判一次即可：模组在场性在运行期不会变，而类只由 {@code DimBlend} 主动触发加载。 */
    private static final boolean CREATE_PRESENT = ModList.get().isLoaded("create");

    /** 注册名查表结果（注册表冻结后不会变），首次命中后缓存；为 null 时下次重查。 */
    private static volatile Holder<MobEffect> graceEffect;

    /** 规则层只留字符串；{@code ResourceLocation} 在这里才解析一次（本类只在模组构造期被加载）。 */
    private static final ResourceLocation GRACE_EFFECT_ID = ResourceLocation.parse(SeatGraceRules.GRACE_EFFECT_ID);

    private SeatGraceHandler() {
    }

    /** 只在 {@code ModList.get().isLoaded("create") && ModList.get().isLoaded("cold_sweat")} 时由主控调用。 */
    public static void register() {
        if (!CREATE_PRESENT) {
            return;
        }
        NeoForge.EVENT_BUS.addListener(SeatGraceHandler::onPlayerTick);
    }

    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!CREATE_PRESENT) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (!SeatGraceRules.isEligible(player.isAlive(), player.isSpectator())) {
            return;
        }
        Entity vehicle = player.getVehicle();
        if (vehicle == null) {
            return;
        }
        if (!CreateSeatLookup.isSittingOnCreateSeat(vehicle, player.getUUID())) {
            return;
        }
        applyGrace(player);
    }

    /**
     * 施加/续期本体：拆出来是为了让将来的 GameTest 能直接喂一个已坐好的 {@link ServerPlayer}，
     * 不必依赖"玩家真被服务器 tick 到"这种只有真实连接才建立的运行时状态。
     *
     * @return true = 这次真的写了一次 {@code addEffect}
     */
    static boolean applyGrace(ServerPlayer player) {
        Holder<MobEffect> grace = graceEffect();
        if (grace == null) {
            return false;
        }
        MobEffectInstance existing = player.getEffect(grace);
        if (!SeatGraceRules.shouldRefresh(existing == null ? null : existing.getDuration())) {
            return false;
        }
        return player.addEffect(new MobEffectInstance(grace, SeatGraceRules.GRACE_TICKS, 0, false, false, true));
    }

    private static Holder<MobEffect> graceEffect() {
        Holder<MobEffect> cached = graceEffect;
        if (cached != null) {
            return cached;
        }
        Holder<MobEffect> found = BuiltInRegistries.MOB_EFFECT.getHolder(GRACE_EFFECT_ID).orElse(null);
        if (found != null) {
            graceEffect = found;
        }
        return found;
    }
}
