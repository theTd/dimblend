package dimblend.experience.compat.create;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.api.packager.unpacking.UnpackingHandler;
import com.simibubi.create.content.logistics.stockTicker.PackageOrderWithCrafts;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;

/**
 * 包装机对着机械手拆包时，整包收下或整包拒收。
 *
 * <p>Create 6.0.10 的 {@code DefaultUnpackingHandler} 模拟时逐叠单独询问，执行时却逐叠真放、
 * 并丢弃放不下的余量，而 {@code PackagerBlockEntity#unwrapBox} 仍当作成功消耗包裹：
 * 手持 7 个收到 {@code [1, 1]} 时，第二叠会凭空消失。</p>
 */
public enum DeployerUnpackingHandler implements UnpackingHandler {
    INSTANCE;

    /** 与 Create 自己的登记（{@code AllUnpackingHandlers}）一样，在 common setup 的主线程队列里调用。 */
    public static void register() {
        UnpackingHandler.REGISTRY.register(AllBlocks.DEPLOYER.get(), INSTANCE);
    }

    @Override
    public boolean unpack(Level level, BlockPos pos, BlockState state, Direction side, List<ItemStack> items,
            @Nullable PackageOrderWithCrafts orderContext, boolean simulate) {
        IItemHandler deployer = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, state, null, side);
        return deployer != null && DeployerRestockRules.unpackAtomically(deployer, items, simulate);
    }
}
