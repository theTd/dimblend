package dimblend.blocks.fragile;

import dimblend.blocks.DimBlendBlocks;
import dimblend.blocks.api.FragileStoneFormedEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * 岩浆遇水生成重定向：把原版圆石/石头结果换成易碎变体。
 *
 * <p>官方收敛口径（NeoForge 21.1.249 实测）：{@code FluidInteractionRegistry}
 * （流动岩浆遇水→圆石/黑曜石）与补丁后的 {@code LavaFluid#spreadTo}
 * （岩浆下流遇水→石头）两条路径都会触发 {@code FluidPlaceBlockEvent}，
 * 且事件在 setBlock 之前触发、可改结果。直接注入
 * {@code LiquidBlock#shouldSpreadLiquid} 不可行——NeoForge 已将其调用点
 * 改为注册表，该方法是生产死代码。</p>
 *
 * <p>判据：结果是圆石且源头是岩浆→易碎圆石；结果是石头且目标格是水→易碎石头。
 * 黑曜石/玄武岩/点火路径原样放行。改写发生在 {@code NORMAL}；成形通知
 * （{@link FragileStoneFormedEvent}）推迟到 {@code LOWEST}，在产物定稿后才发
 * （水桶浇岩浆那条成形路径见 {@link WaterBucketLavaQuench}）。</p>
 */
@EventBusSubscriber(modid = DimBlendBlocks.MODID)
public final class FragileFluidResults {

    @SubscribeEvent
    public static void onFluidPlaceBlock(BlockEvent.FluidPlaceBlockEvent event) {
        BlockState result = event.getNewState();
        BlockState fragile;
        if (result.is(Blocks.COBBLESTONE)
                && event.getLevel().getFluidState(event.getLiquidPos()).is(FluidTags.LAVA)) {
            fragile = FragileStones.FRAGILE_COBBLESTONE.get().defaultBlockState();
        } else if (result.is(Blocks.STONE)
                && event.getLevel().getFluidState(event.getPos()).is(FluidTags.WATER)) {
            fragile = FragileStones.FRAGILE_STONE.get().defaultBlockState();
        } else {
            return;
        }
        event.setNewState(fragile);
    }

    /**
     * 产物定稿后再发成形通知：LOWEST 排在所有改写者之后，且（默认
     * {@code receiveCanceled = false}）被取消的事件根本到不了这里。只有最终产物仍是易碎变体
     * 才发，避免「先改成易碎、又被更高优先级监听者改回原版 / 取消事件」时误报一次成形。
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onFluidPlaceBlockFinalized(BlockEvent.FluidPlaceBlockEvent event) {
        if (!(event.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }
        BlockState state = event.getNewState();
        if (state.is(FragileStones.FRAGILE_COBBLESTONE.get())
                || state.is(FragileStones.FRAGILE_STONE.get())) {
            NeoForge.EVENT_BUS.post(new FragileStoneFormedEvent(serverLevel, event.getPos(), state));
        }
    }

    private FragileFluidResults() {
    }
}
