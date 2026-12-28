package dimblend.blocks.compat.create.power;

import com.simibubi.create.content.equipment.wrench.IWrenchable;

import dimblend.blocks.power.isotope.IsotopeGeneratorLayout;
import dimblend.blocks.power.isotope.IsotopeGeneratorStructure;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * Create 扳手潜行拆除同位素发电机的共用逻辑：与「玩家用正确工具挖掉任意一格」等价，
 * 走 {@link IsotopeGeneratorStructure} 的原子坍缩（清 27 格、只掉 1 个发电机）。
 */
final class IsotopeWrenchDismantle {
    private IsotopeWrenchDismantle() {
    }

    static InteractionResult dismantle(BlockState state, UseOnContext context, int part) {
        Level world = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Player player = context.getPlayer();
        if (!(world instanceof ServerLevel serverLevel)) {
            return InteractionResult.SUCCESS;
        }
        // R2-3：跨区块部分角点未就绪时暂缓扳手拆除，避免产生跨区块残留或漏掉核心掉落。
        BlockPos corePos = IsotopeGeneratorLayout.corePosOf(pos, part);
        if (!IsotopeGeneratorStructure.areAllChunksLoaded(serverLevel, corePos)) {
            return InteractionResult.FAIL;
        }
        BlockEvent.BreakEvent event = new BlockEvent.BreakEvent(world, pos, world.getBlockState(pos), player);
        NeoForge.EVENT_BUS.post(event);
        if (event.isCanceled()) {
            return InteractionResult.SUCCESS;
        }
        boolean dropItem = player == null || !player.isCreative();
        try {
            IsotopeGeneratorStructure.recordPlayerBreak(pos, dropItem);
            world.destroyBlock(pos, false);
        } finally {
            // 若 destroyBlock 未触发 onRemove（异常/已被替换），清掉残留提示避免影响下一次拆除
            IsotopeGeneratorStructure.clearPlayerBreakHint();
        }
        IWrenchable.playRemoveSound(serverLevel, pos);
        return InteractionResult.SUCCESS;
    }
}