package dimblend.experience.exploration;

import dev.ryanhcode.sable.Sable;
import dimblend.experience.Config;
import dimblend.experience.DimBlend;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * G2 只有 sable 结构上的床可交互（服务端右键拦截）：
 * rotating 内对床方块的右键使用——床自身不在 sable 子层级内一律取消
 * （不睡、不设重生点、不爆炸）。只拦使用不拦破坏（左键/挖掘走原版）；
 * 创造模式豁免；村民 AI 睡觉（非右键路径）不管。
 *
 * <p>Batch 0101 补充：右键放置在列车以外且有村民正在睡觉的床时，可以叫醒床上的村民
 * （{@link Villager#stopSleeping()}），但依然阻止玩家本人入睡、设重生点或引爆床。</p>
 *
 * <p>sable 缺席时守卫直接放行（fail-open，避免无结构维度睡不了觉）。
 * 对 {@code Sable.HELPER} 的引用只在守卫通过后触达，JVM 惰性解析，
 * 缺失时不加载本类——与 {@code SimurailBlocksHolder} 同型。</p>
 */
@EventBusSubscriber(modid = DimBlend.MODID)
public final class StructureBedGuard {

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !RotatingDimension.is(level)) {
            return;
        }
        if (!Config.STRUCTURE_BED.get()) {
            return;
        }
        BlockPos clickedPos = event.getPos();
        BlockState clickedState = level.getBlockState(clickedPos);
        if (!(clickedState.getBlock() instanceof BedBlock)) {
            return;
        }
        Player player = event.getEntity();
        if (player.isCreative()) {
            return;
        }
        if (!ModList.get().isLoaded("sable")) {
            return;
        }
        if (Sable.HELPER.getContaining(level, (Vec3i) clickedPos) == null) {
            if (wakeSleepingVillagerOnBed(level, clickedPos, clickedState)) {
                event.setCancellationResult(InteractionResult.SUCCESS);
            }
            event.setCanceled(true);
        }
    }

    /** 根据点击的是床头还是床尾，解析床头方块坐标（纯坐标换算，单测可直接覆盖）。 */
    public static BlockPos resolveBedHead(BlockPos clickedPos, BlockState clickedState) {
        if (clickedState.hasProperty(BedBlock.PART)
                && clickedState.hasProperty(BedBlock.FACING)
                && clickedState.getValue(BedBlock.PART) != BedPart.HEAD) {
            return clickedPos.relative(clickedState.getValue(BedBlock.FACING));
        }
        return clickedPos;
    }

    private static boolean wakeSleepingVillagerOnBed(ServerLevel level, BlockPos clickedPos, BlockState clickedState) {
        BlockPos headPos = resolveBedHead(clickedPos, clickedState);
        BlockState headState = headPos.equals(clickedPos) ? clickedState : level.getBlockState(headPos);
        if (!(headState.getBlock() instanceof BedBlock)
                || !headState.hasProperty(BedBlock.OCCUPIED)
                || !headState.getValue(BedBlock.OCCUPIED)) {
            return false;
        }
        List<Villager> sleepers = level.getEntitiesOfClass(Villager.class, new AABB(headPos),
                villager -> villager.isAlive() && villager.isSleeping());
        if (sleepers.isEmpty()) {
            return false;
        }
        for (Villager villager : sleepers) {
            villager.stopSleeping();
        }
        return true;
    }

    private StructureBedGuard() {
    }
}
