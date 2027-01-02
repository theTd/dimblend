package dimblend.experience.compat.create;

import com.simibubi.create.content.decoration.bracket.BracketedBlockEntityBehaviour;
import com.simibubi.create.content.decoration.encasing.EncasedBlock;
import com.simibubi.create.content.decoration.girder.GirderEncasedShaftBlock;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.content.equipment.wrench.IWrenchableWithBracket;
import com.simibubi.create.content.kinetics.base.IRotate;
import com.simibubi.create.content.kinetics.base.KineticBlock;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.gauge.GaugeBlock;
import com.simibubi.create.content.kinetics.simpleRelays.ICogWheel;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import dimblend.experience.Config;
import dimblend.experience.compat.firefighting.FireFightingWrenchRotation;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

/**
 * Create 动力部件扳手编辑停机守卫运行时入口（2026-12-30 追加需求）。
 * 仅在 {@code create} 在场时由 {@link dimblend.experience.DimBlend} 显式注册。
 */
public final class KineticWrenchGuard {

    private static final KineticWrenchGuardRules DISMANTLE_RULES = new KineticWrenchGuardRules();

    private KineticWrenchGuard() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(KineticWrenchGuard::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(KineticWrenchGuard::onServerStopping);
        NeoForge.EVENT_BUS.addListener(KineticWrenchGuard::onBlockBreak);
        NeoForge.EVENT_BUS.addListener(KineticWrenchGuard::onBlockPlace);
    }

    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        DISMANTLE_RULES.clearPlayer(event.getEntity().getUUID());
    }

    public static void onServerStopping(ServerStoppingEvent event) {
        DISMANTLE_RULES.clearAll();
    }

    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof Level level && !level.isClientSide) {
            DISMANTLE_RULES.invalidateAt(level.dimension(), event.getPos());
        }
    }

    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof Level level && !level.isClientSide) {
            DISMANTLE_RULES.invalidateAt(level.dimension(), event.getPos());
        }
    }

    /**
     * 包裹 {@code WrenchItem#useOn} 对 {@code actor.onWrenched} / {@code actor.onSneakWrenched} 的调用。
     */
    public static InteractionResult handleWrenchUse(
            IWrenchable actor,
            BlockState state,
            UseOnContext context,
            boolean sneaking,
            Supplier<InteractionResult> proceed) {
        Player player = context.getPlayer();
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (player == null) {
            return proceed.get();
        }
        Block block = state.getBlock();

        // 1) 应力表 / 转速表：单端半轴扳手旋转（豁免停机限制）
        if (!sneaking && block instanceof GaugeBlock) {
            return GaugeHalfShaftHelper.handleWrenchRotate(state, context);
        }

        boolean guardEnabled = Config.isLoaded() && Config.KINETIC_PLACEMENT_GUARD.get();
        if (!guardEnabled) {
            return proceed.get();
        }

        BlockEntity be = level.getBlockEntity(pos);
        boolean isKinetic = block instanceof IRotate || block instanceof KineticBlock || be instanceof KineticBlockEntity;
        if (!isKinetic) {
            return proceed.get();
        }

        boolean creativeExempt = KineticPlacementGuardRules.isCreativeExempt(
                player.isCreative(), KineticPlacementGuardRules.ACTIVE_SCOPE_MODE);
        boolean isGauge = block instanceof GaugeBlock;
        boolean selfRotating = be instanceof KineticBlockEntity kbe
                && KineticPlacementGuardRules.isRotating(kbe.getSpeed(), kbe.getTheoreticalSpeed());

        if (!sneaking) {
            // 带支架的普通轴/齿轮非潜行扳手优先只拆支架（不改变旋转轴），放行
            if (block instanceof IWrenchableWithBracket) {
                BracketedBlockEntityBehaviour bracket = BlockEntityBehaviour.get(
                        level, pos, BracketedBlockEntityBehaviour.TYPE);
                if (bracket != null && bracket.getBracket() != null) {
                    return proceed.get();
                }
            }
            // CDG 柴油机装有升级件（消音器/涡轮增压器）时，非潜行扳手仅卸升级件而不旋转方块，放行
            if (ModList.get().isLoaded("createdieselgenerators")
                    && CdgUpgradeWrenchBridge.willRemoveUpgrade(be, context.getClickedFace())) {
                return proceed.get();
            }
            boolean connectsToSpinning = !selfRotating
                    && KineticWrenchGuardRules.BLOCK_ROTATE_INTO_SPINNING_NETWORK
                    && wouldRotateConnectToSpinning(actor, level, pos, state, context.getClickedFace());
            if (KineticWrenchGuardRules.isRotateBlocked(
                    true, creativeExempt, isGauge, selfRotating, connectsToSpinning)) {
                if (!level.isClientSide) {
                    player.displayClientMessage(
                            Component.translatable("message.dimblend_experience.kinetic_wrench.stop_before_edit"),
                            true);
                }
                return InteractionResult.sidedSuccess(level.isClientSide);
            }
            return proceed.get();
        }

        // 潜行扳手拆除
        if (KineticWrenchGuardRules.isDismantleExempt(true, creativeExempt, isGauge) || !selfRotating) {
            if (!level.isClientSide) {
                DISMANTLE_RULES.clearPlayer(player.getUUID());
            }
            return proceed.get();
        }

        boolean isEncased = isCasingOnlySneakWrench(block);
        if (level.isClientSide) {
            // 客户端对非套壳运转部件直接返回 SUCCESS 防止客户端误预测拆除；服务端做权威 4 秒窗口判定
            return isEncased ? proceed.get() : InteractionResult.SUCCESS;
        }

        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(block);
        KineticWrenchGuardRules.DismantleAction action = DISMANTLE_RULES.evaluateDismantle(
                player.getUUID(),
                level.dimension(),
                pos,
                blockId,
                be,
                level.getGameTime(),
                true,
                creativeExempt,
                isGauge,
                selfRotating,
                isEncased);

        return switch (action) {
            case ALLOW_DISMANTLE -> proceed.get();
            case STRIP_CASING_AND_ARM -> {
                InteractionResult stripped = proceed.get();
                if (stripped.consumesAction()) {
                    BlockState afterState = level.getBlockState(pos);
                    ResourceLocation afterId = BuiltInRegistries.BLOCK.getKey(afterState.getBlock());
                    BlockEntity afterBe = level.getBlockEntity(pos);
                    DISMANTLE_RULES.arm(
                            player.getUUID(), level.dimension(), pos, afterId, afterBe, level.getGameTime());
                    player.displayClientMessage(
                            Component.translatable("message.dimblend_experience.kinetic_wrench.stop_before_dismantle"),
                            true);
                } else {
                    DISMANTLE_RULES.clearPlayer(player.getUUID());
                }
                yield stripped;
            }
            case BLOCK_AND_ARM -> {
                player.displayClientMessage(
                        Component.translatable("message.dimblend_experience.kinetic_wrench.stop_before_dismantle"),
                        true);
                yield InteractionResult.CONSUME;
            }
        };
    }

    private static boolean isCasingOnlySneakWrench(Block block) {
        return block instanceof EncasedBlock || block instanceof GirderEncasedShaftBlock;
    }

    private static boolean wouldRotateConnectToSpinning(
            IWrenchable actor, Level level, BlockPos pos, BlockState state, Direction clickedFace) {
        Block block = state.getBlock();
        BlockState rotated = FireFightingWrenchRotation.isTargetBlock(block)
                ? FireFightingWrenchRotation.computeRotatedState(state, clickedFace)
                : actor.getRotatedBlockState(state, clickedFace);
        if (rotated == null || rotated.equals(state) || !(rotated.getBlock() instanceof IRotate rotatedKinetic)) {
            return false;
        }
        Direction.Axis rotatedAxis = rotatedKinetic.getRotationAxis(rotated);
        boolean rotatedSmallCog = ICogWheel.isSmallCog(rotated);
        boolean rotatedLargeCog = ICogWheel.isLargeCog(rotated);

        for (Direction dir : Direction.values()) {
            BlockPos neighborPos = pos.relative(dir);
            if (level.getChunkSource().getChunkNow(neighborPos.getX() >> 4, neighborPos.getZ() >> 4) == null) {
                continue;
            }
            BlockEntity neighborBe = level.getBlockEntity(neighborPos);
            if (!(neighborBe instanceof KineticBlockEntity neighborKbe)) {
                continue;
            }
            if (!KineticPlacementGuardRules.isRotating(neighborKbe.getSpeed(), neighborKbe.getTheoreticalSpeed())) {
                continue;
            }
            BlockState neighborState = level.getBlockState(neighborPos);
            if (!(neighborState.getBlock() instanceof IRotate neighborRotate)) {
                continue;
            }
            // 1) 同轴传动杆连接
            if (rotatedKinetic.hasShaftTowards(level, pos, rotated, dir)
                    && neighborRotate.hasShaftTowards(level, neighborPos, neighborState, dir.getOpposite())) {
                return true;
            }
            // 2) 小齿轮同轴向平行啮合
            if (rotatedSmallCog && ICogWheel.isSmallCog(neighborState)
                    && dir.getAxis() != rotatedAxis
                    && neighborRotate.getRotationAxis(neighborState) == rotatedAxis) {
                return true;
            }
            // 3) 大齿轮对大齿轮同轴向平行啮合
            if (rotatedLargeCog && ICogWheel.isLargeCog(neighborState)
                    && dir.getAxis() != rotatedAxis
                    && neighborRotate.getRotationAxis(neighborState) == rotatedAxis) {
                return true;
            }
        }

        // 4) 对角齿轮啮合：大小齿轮同轴对角（2:1）与双大齿轮异轴直角对角（90°）
        if (rotatedSmallCog || rotatedLargeCog) {
            for (Direction d1 : Direction.values()) {
                for (Direction d2 : Direction.values()) {
                    if (d1.getAxis().ordinal() >= d2.getAxis().ordinal()) {
                        continue;
                    }
                    BlockPos diagPos = pos.relative(d1).relative(d2);
                    if (level.getChunkSource().getChunkNow(diagPos.getX() >> 4, diagPos.getZ() >> 4) == null) {
                        continue;
                    }
                    if (!(level.getBlockEntity(diagPos) instanceof KineticBlockEntity neighborKbe)) {
                        continue;
                    }
                    if (!KineticPlacementGuardRules.isRotating(neighborKbe.getSpeed(), neighborKbe.getTheoreticalSpeed())) {
                        continue;
                    }
                    BlockState neighborState = level.getBlockState(diagPos);
                    if (!(neighborState.getBlock() instanceof IRotate neighborRotate)) {
                        continue;
                    }
                    Direction.Axis neighborAxis = neighborRotate.getRotationAxis(neighborState);
                    boolean neighborSmallCog = ICogWheel.isSmallCog(neighborState);
                    boolean neighborLargeCog = ICogWheel.isLargeCog(neighborState);
                    // 同轴大小齿轮对角啮合（两偏移轴均垂直于旋转轴）
                    if (neighborAxis == rotatedAxis
                            && d1.getAxis() != rotatedAxis && d2.getAxis() != rotatedAxis
                            && ((rotatedLargeCog && neighborSmallCog) || (rotatedSmallCog && neighborLargeCog))) {
                        return true;
                    }
                    // 双大齿轮垂直异轴对角啮合（偏移沿各自轴向组合）
                    if (rotatedLargeCog && neighborLargeCog && neighborAxis != rotatedAxis
                            && ((d1.getAxis() == rotatedAxis && d2.getAxis() == neighborAxis)
                                    || (d2.getAxis() == rotatedAxis && d1.getAxis() == neighborAxis))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** 惰性隔离 CDG 依赖：无 {@code createdieselgenerators} 时永不解析该内部类。 */
    private static final class CdgUpgradeWrenchBridge {
        private static boolean willRemoveUpgrade(BlockEntity be, Direction clickedFace) {
            return dimblend.experience.compat.cdg.CdgSilencerExhaustCompat.willRemoveEngineUpgrade(be, clickedFace);
        }
    }
}
