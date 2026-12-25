package dimblend.experience.jump;

import dimblend.experience.advancement.GuideAdvancements;
import dimblend.experience.advancement.guide.GuideTriggerRules;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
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
        NeoForge.EVENT_BUS.addListener(MidAirJumpNetwork::onDimensionChange);
    }

    private static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar(PROTOCOL_VERSION).playToServer(MidAirJumpPayload.TYPE, MidAirJumpPayload.STREAM_CODEC,
                MidAirJumpNetwork::handleServer);
    }

    /** 落地/入流体/攀爬/乘骑/飞行/鞘翅都重新装满一次空中跳。 */
    private static void onPlayerTickPre(PlayerTickEvent.Pre event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (!player.hasData(MidAirJumpAttachments.SERVER_STATE.get())) {
            return;
        }
        boolean inFluid = inFluid(player);
        boolean recharge = MidAirJumpRules.shouldRecharge(player.onGround(), inFluid,
                player.onClimbable(), player.isPassenger(), player.getAbilities().flying, player.isFallFlying());
        MidAirJumpServerState state = player.getData(MidAirJumpAttachments.SERVER_STATE.get());
        if (state.tick(player.server.getTickCount(),
                recharge, player.onGround(), eligibleExceptGround(player, inFluid))) {
            // 宽限期接受：用 request 时保存的下落高度，而不是当前 tick 的玩家状态。
            acknowledge(player, state.acceptedFallDistance());
        }
    }

    private static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            player.removeData(MidAirJumpAttachments.SERVER_STATE.get());
        }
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

    private static void acknowledge(ServerPlayer player, float fallDistance) {
        player.resetFallDistance();
        MidAirJumpEffects.broadcastServerCloudToOthers(player);
        grantJumpCards(player, fallDistance);
    }

    /** 服务端确认接受一次二段跳：总是授予「二段跳」；重置前下落超过 16 格再授予「落地喷射」。 */
    private static void grantJumpCards(ServerPlayer player, float fallDistance) {
        GuideAdvancements.grant(player, GuideAdvancements.id(DOUBLE_JUMP_CARD));
        if (GuideTriggerRules.qualifiesForLandingBoost(fallDistance)) {
            GuideAdvancements.grant(player, GuideAdvancements.id(FALL_JET_CARD));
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
            if (player.getData(MidAirJumpAttachments.SERVER_STATE.get()).request(player.server.getTickCount(),
                    player.onGround(), eligibleExceptGround(player, inFluid(player)), payload.fallDistance())) {
                acknowledge(player, payload.fallDistance());
            }
        });
    }

    private MidAirJumpNetwork() {
    }
}