package dimblend.blocks.compat.create.filter;

import java.util.ArrayList;
import java.util.List;

import com.simibubi.create.content.logistics.filter.FilterItemStack;
import com.simibubi.create.content.logistics.filter.ListFilterItem;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * 配方过滤器：右键一个手工工作站，把它的<b>全部输入素材</b>记成一张白名单，之后塞进 Create 的
 * 过滤槽（漏斗 / 溜槽 / 机械臂 / 打包机 …）就能按"这个站点要的材料"过滤物品。
 *
 * <p>口径（1207 锁定）：</p>
 * <ul>
 *   <li>继承 Create 的 {@link ListFilterItem}（{@code abstraction_level = 0}），因此 Create 的
 *       过滤槽、{@code ItemCopyingRecipe}（复制过滤器）都按原样工作；</li>
 *   <li>数据挂在自有组件 {@code dimblend_blocks:recipe_filter} 上，<b>不写</b> Create 的
 *       {@code create:filter_items}（那个只装 18 个 ItemStack，装不下上百条 Ingredient）；</li>
 *   <li>匹配只看物品（忽略 NBT），白名单语义，不认流体；</li>
 *   <li>空白过滤器与 Create 空白 {@code create:filter} 同口径（放行一切）；</li>
 *   <li><b>锁定不覆盖</b>：采过一次之后再右键工作站只打开只读清单，想换站点得先用无形状清除
 *       配方把组件洗掉（与 {@code create:filter} 的 clear 同型）；</li>
 *   <li>绑定过之后右键空气打开<b>只读</b>清单（2×9 网格 + 滚动），屏里不能编辑。</li>
 * </ul>
 */
public class RecipeFilterItem extends ListFilterItem {

    public static final String LANG_UNBOUND_HINT = "item.dimblend_blocks.recipe_filter.hint.unbound";
    public static final String LANG_OPEN_HINT = "item.dimblend_blocks.recipe_filter.hint.open";
    public static final String LANG_REJECT_AUTOMATED = "item.dimblend_blocks.recipe_filter.reject.automated";
    public static final String LANG_REJECT_TOO_MANY = "item.dimblend_blocks.recipe_filter.reject.too_many";
    public static final String LANG_REJECT_EMPTY = "item.dimblend_blocks.recipe_filter.reject.empty";
    public static final String LANG_BOUND = "item.dimblend_blocks.recipe_filter.bound";
    public static final String LANG_TOOLTIP_HEADER = "item.dimblend_blocks.recipe_filter.tooltip.header";
    public static final String LANG_TOOLTIP_MORE = "item.dimblend_blocks.recipe_filter.tooltip.more";
    public static final String LANG_VARIANTS = "item.dimblend_blocks.recipe_filter.tooltip.variants";
    public static final String LANG_READ_ONLY = "item.dimblend_blocks.recipe_filter.read_only";
    public static final String LANG_SCREEN_TITLE = "dimblend_blocks.recipe_filter.title";

    /** 提示里最多列几条素材名，再多就折成"还有 N 项"。 */
    private static final int TOOLTIP_PREVIEW = 4;

    public RecipeFilterItem(Properties properties) {
        super(properties);
    }

    @Override
    public DataComponentType<?> getComponentType() {
        return RecipeFilterItems.dataComponent();
    }

    /**
     * 匹配器：有数据用配方素材表，没有数据退回 Create 的 18 槽清单语义（空白 = 放行一切）。
     */
    @Override
    public FilterItemStack makeStackWrapper(ItemStack filter) {
        return filter.has(RecipeFilterItems.dataComponent())
                ? new RecipeFilterItemStack(filter)
                : super.makeStackWrapper(filter);
    }

    /** 右键方块：先判站点，再看要不要打开只读清单。 */
    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || context.getHand() != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
        RecipeFilterWorkstations.Kind kind = RecipeFilterWorkstations.classify(blockId);

        // 锁定不覆盖：已采集过就只认只读清单，重新采集必须先用清除配方洗掉组件
        if (stack.has(RecipeFilterItems.dataComponent())) {
            return kind == RecipeFilterWorkstations.Kind.MANUAL
                    ? openReadOnly(level, player, stack)
                    // 其余方块一律让回给方块本身，否则绑定过的过滤器塞不进 Create 的过滤槽
                    : InteractionResult.PASS;
        }
        return switch (kind) {
            case MANUAL -> bind(level, player, stack, blockId, pos);
            case AUTOMATED_CREATE -> {
                message(level, player, Component.translatable(LANG_REJECT_AUTOMATED));
                yield InteractionResult.SUCCESS;
            }
            case TOO_MANY_RECIPES -> {
                message(level, player, Component.translatable(LANG_REJECT_TOO_MANY));
                yield InteractionResult.SUCCESS;
            }
            // 不认识的方块：按需求显示「右键一个工作站设置过滤」，同时返回 PASS 不吞普通方块交互
            case UNSUPPORTED -> {
                if (!level.isClientSide) {
                    player.displayClientMessage(Component.translatable(LANG_UNBOUND_HINT).withStyle(ChatFormatting.GRAY), true);
                }
                yield InteractionResult.PASS;
            }
        };
    }

    /** 右键空气：绑过就打开清单，没绑过提示去右键工作站。 */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResultHolder.pass(stack);
        }
        if (stack.has(RecipeFilterItems.dataComponent())) {
            openReadOnly(level, player, stack);
            return InteractionResultHolder.success(stack);
        }
        if (!level.isClientSide) {
            player.displayClientMessage(Component.translatable(LANG_UNBOUND_HINT).withStyle(ChatFormatting.GRAY), true);
        }
        return InteractionResultHolder.success(stack);
    }

    /** 只读清单不能由物品栏快捷键打开（没有可编辑状态），{@link #use} 会带数据走。 */
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        return new RecipeFilterMenu(containerId, inventory, player.getMainHandItem());
    }

    // ------------------------------------------------------------------ 绑定

    private static InteractionResult bind(Level level, Player player, ItemStack stack, ResourceLocation blockId,
            BlockPos pos) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.SUCCESS;
        }
        // 坐标必须带下去：TaCZ 的配件台/枪械台共用一个方块 id，只有根方块实体的索引 id 分得开
        RecipeFilterWorkstations.Capture capture = RecipeFilterWorkstations.capture(serverLevel, pos, blockId);
        if (!capture.bound()) {
            Component reason = capture.kind() == RecipeFilterWorkstations.Kind.TOO_MANY_RECIPES
                    ? Component.translatable(LANG_REJECT_TOO_MANY)
                    : Component.translatable(LANG_REJECT_EMPTY);
            player.displayClientMessage(reason.copy().withStyle(ChatFormatting.RED), true);
            return InteractionResult.SUCCESS;
        }
        RecipeFilterData data = capture.data();
        if (stack.getCount() > 1) {
            ItemStack single = stack.copyWithCount(1);
            single.set(RecipeFilterItems.dataComponent(), data);
            stack.shrink(1);
            player.getInventory().placeItemBackInInventory(single);
        } else {
            stack.set(RecipeFilterItems.dataComponent(), data);
        }
        player.displayClientMessage(
                Component.translatable(LANG_BOUND, data.workstationName(), data.size()).withStyle(ChatFormatting.GREEN),
                true);
        return InteractionResult.SUCCESS;
    }

    private static InteractionResult openReadOnly(Level level, Player player, ItemStack stack) {
        if (level instanceof ServerLevel) {
            player.openMenu(
                    new SimpleMenuProvider((containerId, inventory, p) -> new RecipeFilterMenu(containerId, inventory, stack),
                            Component.translatable(LANG_SCREEN_TITLE)),
                    buffer -> ItemStack.STREAM_CODEC.encode(buffer, stack));
        }
        return InteractionResult.SUCCESS;
    }

    private static void message(Level level, Player player, Component text) {
        if (!level.isClientSide) {
            player.displayClientMessage(text.copy().withStyle(ChatFormatting.RED), true);
        }
    }

    // ------------------------------------------------------------------ 提示

    @Override
    public List<Component> makeSummary(ItemStack filter) {
        RecipeFilterData data = filter.get(RecipeFilterItems.dataComponent());
        if (data == null) {
            return List.of(Component.translatable(LANG_UNBOUND_HINT).withStyle(ChatFormatting.GRAY));
        }
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable(LANG_TOOLTIP_HEADER, data.workstationName(), data.size())
                .withStyle(ChatFormatting.GOLD));
        appendIngredientPreview(data, lines);
        return lines;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        RecipeFilterData data = stack.get(RecipeFilterItems.dataComponent());
        if (data == null) {
            tooltip.add(Component.translatable(LANG_UNBOUND_HINT).withStyle(ChatFormatting.GRAY));
            return;
        }
        tooltip.add(Component.translatable(LANG_TOOLTIP_HEADER, data.workstationName(), data.size())
                .withStyle(ChatFormatting.GOLD));
        appendIngredientPreview(data, tooltip);
        tooltip.add(Component.translatable(LANG_OPEN_HINT).withStyle(ChatFormatting.DARK_GRAY));
    }

    private static void appendIngredientPreview(RecipeFilterData data, List<Component> lines) {
        int shown = 0;
        for (Ingredient ingredient : data.ingredients()) {
            if (shown >= TOOLTIP_PREVIEW) {
                break;
            }
            ItemStack[] items = ingredient.getItems();
            if (items.length == 0) {
                continue;
            }
            Component line = Component.literal("· ").append(items[0].getHoverName()).withStyle(ChatFormatting.GRAY);
            if (items.length > 1) {
                line = line.copy().append(Component.translatable(LANG_VARIANTS, items.length)
                        .withStyle(ChatFormatting.DARK_GRAY));
            }
            lines.add(line);
            shown++;
        }
        if (data.size() > shown) {
            lines.add(Component.translatable(LANG_TOOLTIP_MORE, data.size() - shown).withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    // ------------------------------------------------------------------ 18 槽视图（Create 兼容）

    /**
     * Create 侧（复制配方、蓝图预览、{@code ListFilterItemStack}）只认"18 个 ItemStack"。
     *
     * <p>这里把每条 Ingredient 的第一个候选物品摊进 18 槽：既让空白过滤器的语义与
     * {@code create:filter} 一致，也让别家代码能"看到"这份清单的大概样子。真正的过滤判定走
     * {@link RecipeFilterItemStack}，不读这个视图。</p>
     */
    @Override
    public ItemStackHandler getFilterItemHandler(ItemStack stack) {
        NonNullList<ItemStack> slots = NonNullList.withSize(18, ItemStack.EMPTY);
        RecipeFilterData data = stack.get(RecipeFilterItems.dataComponent());
        if (data != null) {
            int slot = 0;
            for (Ingredient ingredient : data.ingredients()) {
                if (slot >= slots.size()) {
                    break;
                }
                ItemStack[] items = ingredient.getItems();
                slots.set(slot++, items.length == 0 ? ItemStack.EMPTY : items[0]);
            }
        }
        return new ItemStackHandler(slots);
    }
}
