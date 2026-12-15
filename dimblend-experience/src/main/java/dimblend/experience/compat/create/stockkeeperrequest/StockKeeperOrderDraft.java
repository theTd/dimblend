package dimblend.experience.compat.create.stockkeeperrequest;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.simibubi.create.content.logistics.BigItemStack;
import com.simibubi.create.content.logistics.packager.InventorySummary;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * 一台仓库管理员的订货草稿快照：主键（维度 + 坐标 + 物流频率）+ 订货条目 + 合成配方条目。
 *
 * <p>草稿只存在于服务端玩家的 NBT 附件里（{@code stock_keeper_order_draft}），客户端拿到的是
 * 同一结构的一次性同步副本。两处都用本 record，避免「服务端存一份、客户端存另一份」的结构漂移。
 *
 * <p>构造器就是净化器：空物品、非正数量、超过 {@link StockKeeperDraftRules#MAX_ENTRIES} 条的
 * 尾巴、以及超过 {@code BigItemStack.INF} 的数量都会在这里被裁掉，所以任何来源（网包、NBT、
 * 面板实时列表）进来的草稿都已经是可直接渲染的形状。条目会被深拷贝，之后改面板列表不会
 * 反向污染快照——这是「库存夹取后仍显示缓存横幅」的前提。
 *
 * <p>配方条目（{@code recipes}）只保存配方 id 与 Create 面板里的 {@code count}，由客户端按
 * {@code RecipeManager} 解析成 {@code CraftableBigItemStack}；旧存档没有 {@code recipes} 字段，
 * 解析时默认空表（向后兼容）。
 */
public record StockKeeperOrderDraft(ResourceKey<Level> dimension, BlockPos pos, Optional<UUID> freqId,
        List<BigItemStack> entries, List<RecipeEntry> recipes) {

    /** 空草稿：主键为原点的空壳，只用于「没有缓存」的默认值。 */
    public static final StockKeeperOrderDraft EMPTY =
            new StockKeeperOrderDraft(Level.OVERWORLD, BlockPos.ZERO, Optional.empty(), List.of(), List.of());

    public static final Codec<StockKeeperOrderDraft> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ResourceKey.codec(Registries.DIMENSION).fieldOf("dimension").forGetter(StockKeeperOrderDraft::dimension),
            BlockPos.CODEC.fieldOf("pos").forGetter(StockKeeperOrderDraft::pos),
            UUIDUtil.CODEC.optionalFieldOf("freq").forGetter(StockKeeperOrderDraft::freqId),
            BigItemStack.CODEC.listOf().fieldOf("entries").forGetter(StockKeeperOrderDraft::entries),
            RecipeEntry.CODEC.listOf().optionalFieldOf("recipes", List.<RecipeEntry>of())
                    .forGetter(StockKeeperOrderDraft::recipes)
    ).apply(instance, StockKeeperOrderDraft::new));

    public StockKeeperOrderDraft {
        freqId = freqId == null ? Optional.empty() : freqId;
        entries = copyEntries(entries);
        recipes = copyRecipes(recipes);
    }

    /** 以「某台方块」为主键构造只带主键的空草稿。 */
    public static StockKeeperOrderDraft keyOf(Level level, BlockPos pos, UUID freqId) {
        if (level == null || pos == null) {
            return EMPTY;
        }
        return new StockKeeperOrderDraft(level.dimension(), pos.immutable(), Optional.ofNullable(freqId),
                List.of(), List.of());
    }

    /** 同时换订货条目与配方条目，主键沿用本体。 */
    public StockKeeperOrderDraft withOrders(List<BigItemStack> newEntries, List<RecipeEntry> newRecipes) {
        return new StockKeeperOrderDraft(dimension, pos, freqId, newEntries, newRecipes);
    }

    /**
     * 深拷贝并净化订货条目：丢掉空物品与非正数量，最多保留 {@link StockKeeperDraftRules#MAX_ENTRIES}
     * 条，数量夹到 {@link StockKeeperDraftRules#MAX_COUNT}。
     *
     * <p>返回的 {@code BigItemStack} 是新建对象，{@code ItemStack} 也是 {@code copy()} 出来的，
     * 所以快照与面板列表彻底解耦。
     */
    public static List<BigItemStack> copyEntries(List<BigItemStack> source) {
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        List<BigItemStack> sanitized = new ArrayList<>(Math.min(source.size(), StockKeeperDraftRules.MAX_ENTRIES));
        for (BigItemStack entry : source) {
            if (entry == null || entry.stack == null || entry.stack.isEmpty()) {
                continue;
            }
            int count = StockKeeperDraftRules.clampCount(entry.count);
            if (count <= 0) {
                continue;
            }
            sanitized.add(new BigItemStack(entry.stack.copy(), count));
        }
        // 条目上限统一由规则层收口，单测覆盖 clampEntries 即覆盖这里
        return List.copyOf(StockKeeperDraftRules.clampEntries(sanitized));
    }

    /**
     * 净化配方条目：丢掉空 id 与非正数量，最多保留 {@link StockKeeperDraftRules#MAX_ENTRIES} 条。
     */
    public static List<RecipeEntry> copyRecipes(List<RecipeEntry> source) {
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        List<RecipeEntry> sanitized = new ArrayList<>(Math.min(source.size(), StockKeeperDraftRules.MAX_ENTRIES));
        for (RecipeEntry entry : source) {
            if (entry == null || entry.recipeId() == null) {
                continue;
            }
            int count = StockKeeperDraftRules.clampCount(entry.count());
            if (count <= 0) {
                continue;
            }
            sanitized.add(new RecipeEntry(entry.recipeId(), count));
        }
        return List.copyOf(StockKeeperDraftRules.clampEntries(sanitized));
    }

    /** 主键是否指向同一台仓库管理员（维度 + 坐标 + 物流频率）。 */
    public boolean matches(ResourceKey<Level> currentDimension, BlockPos currentPos, Optional<UUID> currentFrequency) {
        return StockKeeperDraftRules.sameKeeper(dimension, pos, freqId, currentDimension, currentPos, currentFrequency);
    }

    /** 是否有订货条目或配方条目（空草稿不写盘、不显示横幅）。 */
    public boolean hasEntries() {
        return !entries.isEmpty() || !recipes.isEmpty();
    }

    /** 与另一份草稿的订货内容是否一致（物品 + 组件 + 数量 + 顺序，以及配方条目）。 */
    public boolean sameEntries(StockKeeperOrderDraft other) {
        return other != null
                && StockKeeperDraftRules.sameEntries(views(entries), views(other.entries))
                && recipes.equals(other.recipes);
    }

    /** 与另一份草稿的配方条目是否一致（配方 id + 数量 + 顺序）。 */
    public boolean sameRecipes(StockKeeperOrderDraft other) {
        return other != null && recipes.equals(other.recipes);
    }

    /**
     * 用库存快照判定「当前订单是不是上一版被库存夹取的结果」。
     *
     * <p>{@code getCountOf} 对无限库存返回 {@code BigItemStack.INF}，在
     * {@link StockKeeperDraftRules#isInventoryClamp} 里被 {@code min} 自然吃掉。
     */
    public static boolean isInventoryClamp(List<BigItemStack> previous, List<BigItemStack> current,
            InventorySummary summary) {
        if (summary == null) {
            return false;
        }
        return StockKeeperDraftRules.isInventoryClamp(views(previous), views(current),
                view -> summary.getCountOf(((DraftEntryView) view).stack()));
    }

    /** 把 {@code BigItemStack} 列表包成规则层认得的只读视图。 */
    public static List<StockKeeperDraftRules.EntryView> views(List<BigItemStack> source) {
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        List<StockKeeperDraftRules.EntryView> views = new ArrayList<>(source.size());
        for (BigItemStack entry : source) {
            if (entry != null) {
                views.add(new DraftEntryView(entry.stack, entry.count));
            }
        }
        return views;
    }

    /**
     * 一条合成配方订货：配方 id + Create 面板 {@code CraftableBigItemStack.count}。
     *
     * <p>只存 id 而不是序列化整个 {@code Recipe}；恢复时按当前客户端的 {@code RecipeManager}
     * 重新匹配，配方被移除/改版时直接跳过，不影响其它条目恢复。
     */
    public record RecipeEntry(ResourceLocation recipeId, int count) {

        public static final Codec<RecipeEntry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("recipe").forGetter(RecipeEntry::recipeId),
                Codec.INT.fieldOf("count").forGetter(RecipeEntry::count)
        ).apply(instance, RecipeEntry::new));

        public static final StreamCodec<ByteBuf, RecipeEntry> STREAM_CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC, RecipeEntry::recipeId,
                ByteBufCodecs.VAR_INT, RecipeEntry::count,
                RecipeEntry::new);

        public RecipeEntry {
            count = StockKeeperDraftRules.clampCount(count);
        }
    }

    /** 草稿条目的只读视图：只暴露规则层需要的「同物品」与「数量」。 */
    private record DraftEntryView(ItemStack stack, int count) implements StockKeeperDraftRules.EntryView {

        @Override
        public int draftCount() {
            return count;
        }

        @Override
        public boolean sameDraftItem(StockKeeperDraftRules.EntryView other) {
            return other instanceof DraftEntryView view && ItemStack.isSameItemSameComponents(stack, view.stack);
        }
    }
}
