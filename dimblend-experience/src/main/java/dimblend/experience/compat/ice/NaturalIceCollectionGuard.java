package dimblend.experience.compat.ice;

import java.util.List;

import dimblend.experience.DimBlend;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockDropsEvent;

/**
 * 自然冰收集闸门的第二道保险：任何走 {@code Block#dropResources} 的破坏路径
 * （玩家、Sable 脆裂回调、Create contraption 反装配、其它模组调用）都会发
 * {@code BlockDropsEvent}；这里把 {@code minecraft:ice} 的掉落表整体清空。
 *
 * <p>第一道是 {@code NaturalIceDropGuardMixin}（{@code getDrops} 直接空表），
 * 对爆炸这种 {@code getDrops + popResource}、不发事件的路径也生效。两道都保留：
 * mixin 可能因加载顺序被 Cold Sweat 的 HEAD 替换压过，事件层则能兜住
 * “别处 override getDrops 后仍走 dropResources”的模组冰方块。</p>
 */
@EventBusSubscriber(modid = DimBlend.MODID)
public final class NaturalIceCollectionGuard {

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlockDrops(BlockDropsEvent event) {
        if (!event.getState().is(Blocks.ICE)) {
            return;
        }
        List<ItemEntity> drops = event.getDrops();
        if (!drops.isEmpty()) {
            drops.clear();
        }
    }

    private NaturalIceCollectionGuard() {
    }
}
