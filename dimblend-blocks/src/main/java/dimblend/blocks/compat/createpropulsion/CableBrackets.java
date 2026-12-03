package dimblend.blocks.compat.createpropulsion;

import com.simibubi.create.content.decoration.bracket.BracketBlockItem;

import dev.propulsionteam.propulsionsimulated.content.cable.fe.FeCableBlock;

import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * cable 支架的交互入口：在 {@code PlayerInteractEvent.RightClickBlock} 上接管支架物品的右键。
 *
 * <p><b>为什么不能只靠方块自己的 {@code useItemOn}：</b>潜行右键在原版
 * {@code ServerPlayerGameMode#useItemOn} 里会跳过 {@code BlockState#useItemOn}，
 * 直接走 {@code Item#useOn} → {@code BracketBlockItem#useOn}，而这条路径对 cable 静默失败。
 * 加压管道已经用"方块 {@code useItemOn} + 事件兜潜行"两条腿解决同一问题（{@code TrainTubes}），
 * 这里只保留事件一条腿：cable 是第三方方块，加不了 {@code useItemOn}，而事件在
 * 普通与潜行右键、客户端与服务端都会触发，覆盖完整。</p>
 *
 * <p>过滤顺序照抄 {@code TrainTubes#onRightClickBlock}：已取消 → 旁观者 → 空 face →
 * 非 {@code BracketBlockItem} → 非 cable；命中后按 {@code tryInstallBracket} 的结果
 * 映射回交互结果（{@code SUCCESS} 取消、{@code FAIL} 取消并失败、其余不插手）。</p>
 */
public final class CableBrackets {

    private CableBrackets() {
    }

    /** 由 {@code DimBlendBlocks} 在 Create + Create Propulsion 同时在场时调用一次。 */
    public static void register() {
        NeoForge.EVENT_BUS.addListener(CableBrackets::onRightClickBlock);
    }

    private static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.isCanceled()) {
            return;
        }
        Player player = event.getEntity();
        if (player.isSpectator()) {
            return;
        }
        Direction face = event.getFace();
        if (face == null) {
            return;
        }
        ItemStack stack = event.getItemStack();
        if (!(stack.getItem() instanceof BracketBlockItem)) {
            return;
        }
        Level level = event.getLevel();
        BlockState state = level.getBlockState(event.getPos());
        if (!(state.getBlock() instanceof FeCableBlock)) {
            return;
        }
        ItemInteractionResult result =
                CableBracketSupport.tryInstallBracket(stack, state, level, event.getPos(), player, face);
        if (result == ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(result == ItemInteractionResult.SUCCESS
                ? InteractionResult.sidedSuccess(level.isClientSide)
                : InteractionResult.FAIL);
    }
}
