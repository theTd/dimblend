package dimblend.experience.mixin.client;

import dimblend.experience.client.advancement.AdvancementTabOrdering;
import java.util.Collection;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementTree;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 客户端成就树根节点定序：{@code addAll} 的入参先重排，再交给原版插入。
 *
 * <p>页签顺序由根节点插入序决定（{@code AdvancementTree#setListener} 按 {@code roots} 的插入序
 * 回放给 {@code AdvancementsScreen}），而插入序来自服务端 {@code HashSet} 的迭代序——哈希桶序，
 * 不能静态推导。重排后 DBL 根落在 index 0、5 个指定页签落在最后（第二页），其余页签保序。
 * 详见 {@link AdvancementTabOrdering}。</p>
 *
 * <p>本 mixin 只列在 {@code dimblend_experience.mixins.json} 的 {@code client} 段：服务端也建
 * {@code AdvancementTree}，但服务端不关心页签顺序，不应用即零影响。</p>
 */
@Mixin(AdvancementTree.class)
public abstract class AdvancementTreeOrderMixin {

    @ModifyVariable(
            method = "addAll(Ljava/util/Collection;)V",
            at = @At("HEAD"),
            argsOnly = true,
            require = 1,
            allow = 1
    )
    private Collection<AdvancementHolder> dimblend$reorderRoots(Collection<AdvancementHolder> added) {
        return AdvancementTabOrdering.reorderHolders(added);
    }
}
