package dimblend.experience.jump;

import dimblend.experience.advancement.DblAdvancements;
import dimblend.experience.advancement.GuideAdvancements;
import dimblend.experience.advancement.guide.GuideTriggerRules;
import dimblend.experience.compat.sable.SableWorldPosition;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 空中二段跳的服务端侧：注册 C2S（携带客户端重置前下落高度）、每滞空一次性标记的附件，
 * 以及滞空重置。客户端位移是权威的；这里只清零 {@code fallDistance}、广播 cloud，
 * 并在服务端确认接受这次二段跳时授予指南「二段跳」/「落地喷射」。
 */
public final class MidAirJumpNetwork {

    private static final String DOUBLE_JUMP_CARD = "guide/survival/double_jump";
    private static final String FALL_JET_CARD = "guide/survival/fall_jet";

    /**
     * 网络协议版本。{@code "1"} → {@code "2"}：{@code MidAirJumpPayload} 的线格式从 0 字节
     * {@code StreamCodec.unit} 改为 4 字节 {@code ByteBufCodecs.FLOAT}（{@code fallDistance}），
     * 旧客户端/服务端混连必须被 NeoForge 握手拒掉，不能按旧版本收发。
     */
    public static final String PROTOCOL_VERSION = "2";

    public static void register(IEventBus modEventBus) {
        MidAirJumpAttachments.ATTACHMENTS.register(modEventBus);
        modEventBus.addListener(MidAirJumpNetwork::onRegisterPayloads);
        NeoForge.EVENT_BUS.addListener(MidAirJumpNetwork::onPlayerTickPre);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, MidAirJumpNetwork::onLivingFall);
        NeoForge.EVENT_BUS.addListener(MidAirJumpNetwork::onDimensionChange);
        NeoForge.EVENT_BUS.addListener(MidAirJumpNetwork::onPlayerDeath);
    }

    private static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar(PROTOCOL_VERSION).playToServer(MidAirJumpPayload.TYPE, MidAirJumpPayload.STREAM_CODEC,
                MidAirJumpNetwork::handleServer);
    }

    /**
     * 落地/入流体/攀爬/乘骑/飞行/鞘翅都重新装满一次空中跳；高空二段跳后存活落地时结算
     * 「落地喷射」与 DBL 专属成就「落地二段跳 pro max」。
     */
    private static void onPlayerTickPre(PlayerTickEvent.Pre event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        double playerY = projectedWorldY(player);
        if (!player.hasData(MidAirJumpAttachments.SERVER_STATE.get())) {
            if (!Double.isFinite(playerY) || playerY < MidAirJumpRules.HIGH_FALL_DOUBLE_JUMP_MIN_Y) {
                return;
            }
        }
        boolean inFluid = inFluid(player);
        boolean onGround = player.onGround();
        boolean nonGroundReset = inFluid || player.onClimbable() || player.isPassenger()
                || player.getAbilities().flying || player.isFallFlying();
        boolean recharge = MidAirJumpRules.shouldRecharge(onGround, inFluid,
                player.onClimbable(), player.isPassenger(), player.getAbilities().flying, player.isFallFlying());
        MidAirJumpServerState state = player.getData(MidAirJumpAttachments.SERVER_STATE.get());
        boolean invalidLandingState = !player.isAlive() || player.isDeadOrDying()
                || player.isSpectator() || nonGroundReset;
        if (state.hasPendingFallJet()) {
            if (invalidLandingState) {
                state.clearPendingFallJet();
            } else if (onGround && state.consumePendingFallJet()) {
                GuideAdvancements.grant(player, GuideAdvancements.id(FALL_JET_CARD));
            }
        }
        if (state.hasPendingHighFallDoubleJump()) {
            if (invalidLandingState) {
                state.clearPendingHighFallDoubleJump();
            } else if (onGround) {
                if (FallCushionBlocks.isLandingOnCushion(player)) {
                    state.clearPendingHighFallDoubleJump();
                } else if (state.consumePendingHighFallDoubleJump()) {
                    DblAdvancements.award(player,
                            DblAdvancements.LANDING_DOUBLE_JUMP_PRO_MAX,
                            DblAdvancements.CRITERION_HIGH_FALL_DOUBLE_JUMP);
                }
            } else if (FallCushionBlocks.isTouchingAirCushion(player)) {
                state.clearPendingHighFallDoubleJump();
            }
        }
        state.observeHeight(playerY, recharge);
        if (state.tick(player.server.getTickCount(),
                recharge, onGround, eligibleExceptGround(player, inFluid))) {
            // 宽限期接受：用 request 时保存的下落高度与滞空峰值，而不是当前 tick 的玩家状态。
            acknowledge(player, state, state.acceptedFallDistance());
        }
    }

    private static void onLivingFall(LivingFallEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !player.hasData(MidAirJumpAttachments.SERVER_STATE.get())) {
            return;
        }
        MidAirJumpServerState state = player.getData(MidAirJumpAttachments.SERVER_STATE.get());
        if (state.hasPendingHighFallDoubleJump()
                && FallCushionRules.isFallEventCushioned(event.getDamageMultiplier())) {
            state.clearPendingHighFallDoubleJump();
        }
    }

    private static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            player.removeData(MidAirJumpAttachments.SERVER_STATE.get());
        }
    }

    private static void onPlayerDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player
                && player.hasData(MidAirJumpAttachments.SERVER_STATE.get())) {
            MidAirJumpServerState state = player.getData(MidAirJumpAttachments.SERVER_STATE.get());
            state.clearPendingLandingRewards();
            state.resetHeightTracking();
        }
    }

    /**
     * 玩家真实世界 Y 坐标：经 {@link SableWorldPosition#project} 投出 Sable 子层级，避免在
     * 世界 y≥1000 的载具甲板上拿到低值局部坐标或在高局部坐标 plot 误触发。
     */
    static double projectedWorldY(ServerPlayer player) {
        Vec3 raw = player.position();
        Vec3 projected = SableWorldPosition.project(player.level(), raw);
        if (projected != null && Double.isFinite(projected.y)) {
            return projected.y;
        }
        return raw.y;
    }

    private static boolean inFluid(ServerPlayer player) {
        return MidAirJumpRules.blocksForFluid(
                player.isInWater(), player.isInLava(), player.isInFluidType(), player.isSwimming());
    }

    private static boolean eligibleExceptGround(ServerPlayer player, boolean inFluid) {
        return MidAirJumpRules.eligible(false, player.getAbilities().flying, player.isFallFlying(),
                player.isPassenger(), player.isSpectator(), inFluid, player.onClimbable(),
                player.hasEffect(MobEffects.LEVITATION), !player.isAlive());
    }

    private static void acknowledge(ServerPlayer player, MidAirJumpServerState state, float fallDistance) {
        player.resetFallDistance();
        MidAirJumpEffects.broadcastServerCloudToOthers(player);
        grantJumpCards(player, state, fallDistance);
    }

    /**
     * 服务端确认接受一次二段跳：总是授予「二段跳」；重置前下落超过 16 格时登记待存活落地授予
     * 「落地喷射」；若本次滞空自 {@code y >= 1000} 下落超过 16 格，额外登记待存活落地授予
     * DBL 专属成就「落地二段跳 pro max」。
     */
    private static void grantJumpCards(ServerPlayer player, MidAirJumpServerState state, float fallDistance) {
        GuideAdvancements.grant(player, GuideAdvancements.id(DOUBLE_JUMP_CARD));
        if (GuideTriggerRules.qualifiesForLandingBoost(fallDistance)) {
            state.armFallJet();
        }
        if (MidAirJumpRules.qualifiesForHighFallDoubleJump(state.acceptedPeakAirY(), fallDistance)) {
            state.armHighFallDoubleJump();
        }
    }

    /**
     * 不做任何速度/位置修正，也不置 {@code hurtMarked}：服务端速度包会覆写客户端
     * 预测，正是旧第三方兼容「跳跃抖动/回弹」的根因。只清零下落高度并广播粒子。
     */
    private static void handleServer(MidAirJumpPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            MidAirJumpServerState state = player.getData(MidAirJumpAttachments.SERVER_STATE.get());
            if (state.request(player.server.getTickCount(),
                    player.onGround(), eligibleExceptGround(player, inFluid(player)),
                    payload.fallDistance(), projectedWorldY(player))) {
                acknowledge(player, state, payload.fallDistance());
            }
        });
    }

    private MidAirJumpNetwork() {
    }
}