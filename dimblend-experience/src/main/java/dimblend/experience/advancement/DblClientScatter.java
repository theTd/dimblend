package dimblend.experience.advancement;

import java.util.Map;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端散点落位：把 DBL 成就树的 DisplayInfo 全部摆到 {@link DblScatterLayout} 算出的格子上。
 *
 * <p>只由 {@code AdvancementTabDblMixin} 在客户端调用；类本身不引用任何 client-only 类型，
 * 因此放在公共包也不会带来专用服务器加载风险。</p>
 */
public final class DblClientScatter {
    private DblClientScatter() {
    }

    public static void centerRoot(AdvancementNode root) {
        setLocation(root, 0.0F, 0.0F);
    }

    public static void placeChild(AdvancementNode node, Map<ResourceLocation, DblScatterLayout.GridPos> layout) {
        DblScatterLayout.GridPos pos = layout.get(node.holder().id());
        if (pos != null) {
            setLocation(node, pos.x(), pos.y());
        }
    }

    private static void setLocation(AdvancementNode node, float x, float y) {
        DisplayInfo display = node.advancement().display().orElse(null);
        if (display != null) {
            display.setLocation(x, y);
        }
    }
}
