package dimblend.experience.compat.jade;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyControlMode;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyOptions;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;

import dimblend.experience.DimBlend;
import dimblend.experience.compat.simurail.BogeyJadeStatus;
import dimblend.experience.compat.simurail.ClientBogeyJadeStatus;
import dimblend.experience.compat.simurail.ClientDeadmanLatch;
import dimblend.experience.compat.simurail.ClientMinimumSpeedState;

import java.util.UUID;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.config.IPluginConfig;

/**
 * 物理转向架 Jade 状态行（一行彩色文字）。
 *
 * <p>取数顺序：</p>
 * <ol>
 *   <li><b>服务端权威快照</b>（{@link ClientBogeyJadeStatus}，由 {@code BogeyJadeStatusSync} 按维度
 *       整包下发 / 变化时才发）：覆盖所有 Sable 子层级里的转向架，红石、整列编组被动刹车、
 *       锁存、最低速推车、选项与转速全是服务端口径；</li>
 *   <li><b>本地兜底</b>（{@link #computeLocal}）：服务端快照里没有该坐标时——非 Sable 落地转向架
 *       （服务端快照只收子层级里的转向架），或首次快照到达前的转向架。被动刹车与锁存只能看
 *       客户端同步的 {@link ClientDeadmanLatch} / {@link ClientMinimumSpeedState}，
 *       无法判断同编组其它转向架是否在刹车，按无被动刹车处理。</li>
 * </ol>
 *
 * <p>文案 key = {@code jade.dimblend_experience.bogey.status.<状态名>}，颜色：过载刹车深紫、
 * 主动刹车红、被动刹车金、驱动绿、被推动青、闲置灰。</p>
 */
public final class PhysicsBogeyJadeProvider implements IBlockComponentProvider {

    public static final PhysicsBogeyJadeProvider INSTANCE = new PhysicsBogeyJadeProvider();

    /** Jade 设置项的 uid（{@code config.jade.plugin_dimblend_experience.physics_bogey_status}）。 */
    private static final ResourceLocation UID =
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "physics_bogey_status");

    private PhysicsBogeyJadeProvider() {
    }

    @Override
    public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
        Level level = accessor.getLevel();
        BlockPos pos = accessor.getPosition();
        if (level == null || pos == null) {
            return;
        }
        BogeyJadeStatus status = ClientBogeyJadeStatus.get(level, pos);
        if (status == null) {
            if (!(accessor.getBlockEntity() instanceof PhysicsBogeyBlockEntity bogey)) {
                return;
            }
            status = computeLocal(level, bogey);
        }
        tooltip.add(Component.translatable(status.translationKey()).withStyle(colorOf(status)));
    }

    /**
     * 客户端本地兜底判定（只读客户端已同步的字段，绝不写状态）。
     *
     * <p>不加被动刹车判定：客户端拿不到「同编组其它转向架是否在刹车」的服务端权威事实；
     * 锁存与最低速推车分别读 {@link ClientDeadmanLatch} / {@link ClientMinimumSpeedState}
     * 这两个和锁存粒子/推车粒子同源的客户端镜像。</p>
     */
    static BogeyJadeStatus computeLocal(Level level, PhysicsBogeyBlockEntity bogey) {
        PhysicsBogeyOptions options = bogey.getOptions();
        boolean enabled = options == null || options.enabled;
        PhysicsBogeyControlMode simurailMode = options == null ? null : options.controlMode;
        BogeyJadeStatus.ControlMode mode =
                BogeyJadeStatus.controlModeOf(simurailMode == null ? null : simurailMode.name());
        double controlStrength = bogey.getControlStrength();
        boolean active = BogeyJadeStatus.activeRedstoneBrake(mode, controlStrength);

        SubLevel subLevel = Sable.HELPER.getContaining(bogey);
        UUID carriageId = subLevel == null ? null : subLevel.getUniqueId();
        boolean overload = carriageId != null && ClientProbe.latched(level, carriageId);
        boolean minSpeed = carriageId != null && ClientProbe.minSpeedActive(level, carriageId);

        int facingStep = bogey.getFacing() == null ? 0 : bogey.getFacing().getAxisDirection().getStep();
        // STRENGTH / STRENGTH_INVERTED 有效强度为 0 时没有真实驱动力（与 BogeyJadeStatusSync 同一口径）
        int driveDir = BogeyJadeStatus.driveDirection(enabled, bogey.getSpeed(), facingStep,
                mode, controlStrength);
        return BogeyJadeStatus.resolve(
                new BogeyJadeStatus.Input(enabled, overload, active, false, driveDir, minSpeed));
    }

    static ChatFormatting colorOf(BogeyJadeStatus status) {
        return switch (status) {
            case OVERLOAD_BRAKE -> ChatFormatting.DARK_PURPLE;
            case ACTIVE_BRAKE -> ChatFormatting.RED;
            case PASSIVE_BRAKE -> ChatFormatting.GOLD;
            case DRIVING_FORWARD, DRIVING_BACKWARD -> ChatFormatting.GREEN;
            case MIN_SPEED_PUSH -> ChatFormatting.AQUA;
            case IDLE -> ChatFormatting.GRAY;
        };
    }

    @Override
    public ResourceLocation getUid() {
        return UID;
    }

    /**
     * 客户端镜像查询的惰性壳：{@link ClientMinimumSpeedState} 带 {@code @OnlyIn(Dist.CLIENT)}，
     * 专用服务器上会被裁掉；本 provider 所在的 {@code compat/jade} 类在专用服务器上也可能被
     * Jade 扫描加载，把引用收进内部类里避免类校验期触达被裁类型。
     */
    private static final class ClientProbe {

        private ClientProbe() {
        }

        static boolean latched(Level level, UUID carriageId) {
            return ClientDeadmanLatch.isLatched(level.dimension(), carriageId);
        }

        static boolean minSpeedActive(Level level, UUID carriageId) {
            return ClientMinimumSpeedState.isActive(level, carriageId);
        }
    }
}