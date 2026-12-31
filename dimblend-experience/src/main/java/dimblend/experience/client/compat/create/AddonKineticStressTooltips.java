package dimblend.experience.client.compat.create;

import com.simibubi.create.content.equipment.armor.BacktankItem;
import com.simibubi.create.content.kinetics.base.IRotate;
import com.simibubi.create.content.kinetics.steamEngine.SteamEngineBlock;
import com.simibubi.create.foundation.item.KineticStats;
import com.simibubi.create.infrastructure.config.AllConfigs;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import org.jetbrains.annotations.Nullable;

/**
 * 为未挂接 Create {@link KineticStats} 的 Create 附属模组机械（例如消防高压水泵/抽水机/多功能背罐/管路涡轮、
 * 集蛋器、光剑装配台、哨兵动力臂、推进附属机械、液压调节器等）自动按 Create 原生格式补齐应力需求/容量提示（Batch 1231）。
 *
 * <p>以 {@link EventPriority#LOW} 监听 {@link ItemTooltipEvent}（排在 Create 本体 {@code ClientEvents#addToItemTooltip}
 * 之后）：先递归检查当前提示列表是否已包含 {@code create.tooltip.stressImpact} 或
 * {@code create.tooltip.capacityProvided}，已存在时直接跳过，彻底杜绝重复行；缺失时直接调用 Create 原生
 * {@link KineticStats#getKineticStats(Block, net.minecraft.world.entity.player.Player)} 渲染，
 * 保证进度条、配色、工程师护目镜精确倍率以及 {@code hideStressImpact()} 语义与 Create 原版 100% 一致。</p>
 */
public final class AddonKineticStressTooltips {

    public static final String KEY_STRESS_IMPACT = "create.tooltip.stressImpact";
    public static final String KEY_CAPACITY_PROVIDED = "create.tooltip.capacityProvided";

    /**
     * 决策页 Q4（Batch 1231）：是否在补齐「应力影响（消耗）」的同时，按 Create 原生口径一并补齐「应力容量（产出）」。
     * 已按决策页拍板设为 {@code false}：仅补齐「应力影响（消耗）」，过滤掉「应力容量」段落。
     */
    public static volatile boolean INCLUDE_STRESS_CAPACITY = false;

    private AddonKineticStressTooltips() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, AddonKineticStressTooltips::onItemTooltip);
    }

    public static void onItemTooltip(ItemTooltipEvent event) {
        if (!AllConfigs.client().tooltips.get() || event.getEntity() == null) {
            return;
        }
        List<Component> tooltip = event.getToolTip();
        if (alreadyHasCreateStressTooltip(tooltip)) {
            return;
        }
        Block kineticBlock = resolveKineticBlock(event.getItemStack().getItem());
        if (kineticBlock == null) {
            return;
        }
        List<Component> stats = KineticStats.getKineticStats(kineticBlock, event.getEntity());
        if (!INCLUDE_STRESS_CAPACITY) {
            stats = stripCapacitySection(stats);
        }
        if (stats.isEmpty()) {
            return;
        }
        tooltip.add(CommonComponents.EMPTY);
        tooltip.addAll(stats);
    }

    @Nullable
    public static Block resolveKineticBlock(@Nullable Item item) {
        Block block = null;
        if (item instanceof BlockItem blockItem) {
            block = blockItem.getBlock();
        } else if (item instanceof BacktankItem backtankItem) {
            block = backtankItem.getBlock();
        }
        if (block instanceof IRotate || block instanceof SteamEngineBlock) {
            return block;
        }
        return null;
    }

    /** 递归检查已有 tooltip 是否已含 Create 原生应力影响或应力容量翻译键。 */
    public static boolean alreadyHasCreateStressTooltip(@Nullable List<Component> tooltip) {
        if (tooltip == null || tooltip.isEmpty()) {
            return false;
        }
        for (Component line : tooltip) {
            if (containsAnyKey(line, KEY_STRESS_IMPACT, KEY_CAPACITY_PROVIDED)) {
                return true;
            }
        }
        return false;
    }

    /** 当仅显示消耗项时，从 {@link KineticStats#getKineticStats} 输出中裁掉「应力容量」小节。 */
    public static List<Component> stripCapacitySection(@Nullable List<Component> stats) {
        if (stats == null || stats.isEmpty()) {
            return List.of();
        }
        List<Component> out = new ArrayList<>(stats.size());
        for (Component line : stats) {
            if (containsAnyKey(line, KEY_CAPACITY_PROVIDED)) {
                break;
            }
            out.add(line);
        }
        return out;
    }

    private static boolean containsAnyKey(@Nullable Component component, String... keys) {
        if (component == null) {
            return false;
        }
        if (component.getContents() instanceof TranslatableContents tc) {
            String key = tc.getKey();
            for (String target : keys) {
                if (target.equals(key)) {
                    return true;
                }
            }
            for (Object arg : tc.getArgs()) {
                if (arg instanceof Component nested && containsAnyKey(nested, keys)) {
                    return true;
                }
            }
        }
        for (Component sibling : component.getSiblings()) {
            if (containsAnyKey(sibling, keys)) {
                return true;
            }
        }
        return false;
    }
}
