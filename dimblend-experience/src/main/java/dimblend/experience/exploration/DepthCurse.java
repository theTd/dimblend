package dimblend.experience.exploration;

import dimblend.experience.Config;
import dimblend.experience.DimBlend;
import dimblend.experience.advancement.GuideAdvancements;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * A3/A4 远行诅咒：|z| 每跨过 256 的整数倍边界，生命上限 ×0.75 乘算叠加
 * （下限 1 点），跨界瞬间对该玩家播放 angry_villager 并在快捷栏提示一次
 * （{@code message.dimblend_experience.depth_curse.max_health}，一次跨多级也只提示 1 条）；回到 |z|≤128 完全恢复并播放
 * happy_villager；128~256 为僵持区——不恢复也不加重；回退跨过 256 边界
 * 同样不降档（严格口径：层级只增不减，仅 |z|≤128 清零）。
 *
 * <p>层级即 z256 进度条的“已满次数”：变更、登录、重生、切维度时经
 * {@link FarCurseTierPayload} 下发客户端，条按 {@code (|z| − 256×层级) / 256} 显示。
 * 层级计数在旋转维度内常开，{@code depthCurse} 开关只管扣上限与粒子。</p>
 *
 * <p>层级状态存实体附件（持久化）：离开旋转维度只摘修饰符不清层级，回来原样续上；
 * 层级纯由位置推导，死亡重生后按新位置重算，无需 copyOnDeath
 * （2026-09-22 拍板维持现状：死亡重算不视为违规清零，严格口径仅约束存活移动）。</p>
 */
@EventBusSubscriber(modid = DimBlend.MODID)
public final class DepthCurse {

    public static final int BOUNDARY = 256;
    public static final int HOLD_BAND = 128;
    public static final double CURSE_FACTOR = 0.75D;
    public static final double BASE_MAX_HEALTH = 20.0D;
    public static final double MIN_MAX_HEALTH = 1.0D;

    private static final ResourceLocation CURSE_MODIFIER_ID =
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "far_curse_max_health");
    /** 上限乘数下限，使 BASE_MAX_HEALTH × factor ≥ MIN_MAX_HEALTH（=0.05）。0.75^11 < 0.05，即 tier≥11 起钳定。 */
    private static final double MIN_FACTOR = MIN_MAX_HEALTH / BASE_MAX_HEALTH;
    private static final int TICK_INTERVAL = 10;
    /** 扣上限瞬间的快捷栏提示（lang 键由 PM 统一加）。 */
    private static final String LOSS_MESSAGE_KEY = "message.dimblend_experience.depth_curse.max_health";
    /** 指南卡片「远行限制II」（隐藏卡，首杀末影龙后揭示并解锁）。 */
    public static final ResourceLocation TRAVEL_LIMIT_2_CARD =
            GuideAdvancements.id("guide/survival/travel_limit_2");

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) {
            return;
        }
        if (player.tickCount % TICK_INTERVAL != 0) {
            return;
        }
        if (!RotatingDimension.is(player)) {
            // 规则只在 rotating 维度生效：摘修饰符（层级保留）
            removeModifier(player);
            return;
        }

        double absZ = Math.abs(player.getZ());

        // 层级计数常开（z256 进度条读它），开关只管扣上限与粒子。
        int current = player.getData(ExplorationAttachments.FAR_CURSE_TIER.get());
        int target = targetTier(absZ);
        // 严格口径：仅 |z|≤128（target==0）清零；其余一律只增不减——
        // 回退跨过 256 边界（target < current）保持现状，不恢复部分生命上限。
        // target==-1（僵持区）同样被 max 接住（current 恒≥0），无需单独分支。
        int held = target == 0 ? 0 : Math.max(target, current);
        boolean curseOn = Config.DEPTH_CURSE.get();
        boolean skipFirst = shouldSkipFirstPenalty(player);
        int prevEffective = DepthCurseRules.effectiveCurseTier(current, skipFirst);
        int nextEffective = DepthCurseRules.effectiveCurseTier(held, skipFirst);
        if (held != current) {
            player.setData(ExplorationAttachments.FAR_CURSE_TIER.get(), held);
            FarCurseTierPayload.sendTo(player, held);
            if (curseOn && DepthCurseRules.shouldNotifyPenaltyIncrease(prevEffective, nextEffective)) {
                // 只在真正扣上限这一支提示：开关关闭、被首杀末影龙豁免的第 1 层、恢复上限都不发；
                // 一次跨多级（传送）本分支也只进一次，所以只发 1 条。
                player.displayClientMessage(Component.translatable(LOSS_MESSAGE_KEY), true);
                player.serverLevel().sendParticles(player, ParticleTypes.ANGRY_VILLAGER, false,
                        player.getX(), player.getY() + player.getEyeHeight(), player.getZ(), 8, 0.5D, 0.5D, 0.5D, 0.02D);
            }
            if (curseOn && DepthCurseRules.shouldNotifyRecovery(prevEffective, nextEffective)) {
                player.serverLevel().sendParticles(player, ParticleTypes.HAPPY_VILLAGER, false,
                        player.getX(), player.getY() + player.getEyeHeight(), player.getZ(), 12, 0.5D, 0.5D, 0.5D, 0.05D);
            }
        }
        if (curseOn) {
            ensureModifier(player, nextEffective);
        } else {
            removeModifier(player);
        }
    }

    /** 原版末影龙击杀监听（直接 {@code kill()} / {@code EndDragonFight#setDragonKilled} 与追逐末影龙各走专用钩子汇聚到同一幂等结算入口）。 */
    @SubscribeEvent
    public static void onEnderDragonDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof EnderDragon dragon)
                || !DepthCurseRules.isVanillaEnderDragonType(dragon.getType())
                || !(dragon.level() instanceof ServerLevel level)) {
            return;
        }
        List<ServerPlayer> recipients = event.getSource().getEntity() instanceof ServerPlayer killer
                ? List.of(killer)
                : level.players();
        onEnderDragonDefeated(level, recipients);
    }

    /**
     * 首次（或再次）击败末影龙的统一结算入口（原版末影龙与追逐末影龙共用）：
     * 持久化世界首杀标记、授予指南隐藏卡「远行限制II」，并立刻刷新在线玩家的远行血量上限修饰符。
     */
    public static void onEnderDragonDefeated(@Nullable ServerLevel level, @Nullable List<ServerPlayer> recipients) {
        if (level == null || level.getServer() == null) {
            return;
        }
        MinecraftServer server = level.getServer();
        DragonSlainSavedData.markSlain(server);
        List<ServerPlayer> targets = DepthCurseRules.SCOPE == DepthCurseRules.FirstKillScope.WORLD_SHARED
                ? server.getPlayerList().getPlayers()
                : (recipients != null && !recipients.isEmpty() ? recipients : level.players());
        for (ServerPlayer player : targets) {
            player.setData(ExplorationAttachments.ENDER_DRAGON_SLAIN.get(), true);
            GuideAdvancements.grant(player, TRAVEL_LIMIT_2_CARD);
            refreshModifierNow(player);
        }
    }

    /** 登录：把持久化层级下发给客户端进度条，并在世界共享模式下补发「远行限制II」。 */
    @SubscribeEvent
    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            if (DepthCurseRules.SCOPE == DepthCurseRules.FirstKillScope.WORLD_SHARED
                    && DragonSlainSavedData.isSlain(player.server)) {
                player.setData(ExplorationAttachments.ENDER_DRAGON_SLAIN.get(), true);
                GuideAdvancements.grant(player, TRAVEL_LIMIT_2_CARD);
            }
            syncTier(player);
            refreshModifierNow(player);
        }
    }

    private static boolean shouldSkipFirstPenalty(ServerPlayer player) {
        boolean worldSlain = DragonSlainSavedData.isSlain(player.server);
        boolean playerSlain = player.getData(ExplorationAttachments.ENDER_DRAGON_SLAIN.get())
                || GuideAdvancements.isDone(player, TRAVEL_LIMIT_2_CARD);
        return DepthCurseRules.shouldSkipFirstPenalty(worldSlain, playerSlain, DepthCurseRules.SCOPE);
    }

    private static void refreshModifierNow(ServerPlayer player) {
        if (!RotatingDimension.is(player) || !Config.DEPTH_CURSE.get()) {
            removeModifier(player);
            return;
        }
        int held = player.getData(ExplorationAttachments.FAR_CURSE_TIER.get());
        int effective = DepthCurseRules.effectiveCurseTier(held, shouldSkipFirstPenalty(player));
        ensureModifier(player, effective);
    }

    /** 重生：新实体附件回到默认 0（层级按新位置重算），先把 0 下发，免得客户端沿用死前层级。 */
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            syncTier(player);
        }
    }

    @SubscribeEvent
    public static void onDimensionChanged(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            removeModifier(player);
            syncTier(player);
        }
    }

    private static void syncTier(ServerPlayer player) {
        FarCurseTierPayload.sendTo(player, player.getData(ExplorationAttachments.FAR_CURSE_TIER.get()));
    }

    /**
     * 目标层级：|z|≥256 时为跨越的边界数；|z|≤128 完全恢复（0）；
     * 中间僵持区返回 -1 表示保持现状。注意调用侧严格口径：返回值小于
     * 当前层级时同样保持现状（不降档），仅 0 允许清零。
     */
    private static int targetTier(double absZ) {
        if (absZ <= HOLD_BAND) {
            return 0;
        }
        if (absZ < BOUNDARY) {
            return -1;
        }
        return (int) (absZ / BOUNDARY);
    }

    private static double factorFor(int tier) {
        return Math.max(Math.pow(CURSE_FACTOR, tier), MIN_FACTOR);
    }

    private static void ensureModifier(ServerPlayer player, int tier) {
        AttributeInstance maxHealth = player.getAttribute(Attributes.MAX_HEALTH);
        if (maxHealth == null) {
            return;
        }
        if (tier <= 0) {
            removeModifier(player);
            return;
        }
        double amount = factorFor(tier) - 1.0D;
        AttributeModifier existing = maxHealth.getModifier(CURSE_MODIFIER_ID);
        if (existing == null) {
            maxHealth.addTransientModifier(new AttributeModifier(CURSE_MODIFIER_ID, amount, Operation.ADD_MULTIPLIED_TOTAL));
        } else if (existing.amount() != amount) {
            maxHealth.removeModifier(CURSE_MODIFIER_ID);
            maxHealth.addTransientModifier(new AttributeModifier(CURSE_MODIFIER_ID, amount, Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    private static void removeModifier(Player player) {
        AttributeInstance maxHealth = player.getAttribute(Attributes.MAX_HEALTH);
        if (maxHealth != null) {
            maxHealth.removeModifier(CURSE_MODIFIER_ID);
        }
    }

    private DepthCurse() {
    }
}
