package dimblend.experience.compat.create.stockkeeperrequest.client;

import com.simibubi.create.content.logistics.BigItemStack;
import com.simibubi.create.content.logistics.stockTicker.CraftableBigItemStack;
import dimblend.experience.compat.create.stockkeeperrequest.StockKeeperDraftQueryPayload;
import dimblend.experience.compat.create.stockkeeperrequest.StockKeeperDraftRules;
import dimblend.experience.compat.create.stockkeeperrequest.StockKeeperDraftSavePayload;
import dimblend.experience.compat.create.stockkeeperrequest.StockKeeperDraftSyncPayload;
import dimblend.experience.compat.create.stockkeeperrequest.StockKeeperOrderDraft;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 客户端草稿信箱：按 {@code BlockPos + containerId} 精确匹配菜单会话，
 * 避免高延迟下关闭后快速重开同坐标界面时被上一轮滞后回包串台。
 *
 * <p>同时负责 Create {@code CraftableBigItemStack} 与草稿配方条目（配方 id + 数量）之间的
 * 客户端转换：Create 只在 {@code CraftableBigItemStack.recipe} 里持有 {@code Recipe<?>} 实例，
 * 没有 id 字段，所以保存时按当前 {@code RecipeManager} 的 holder 实例反查 id，恢复时再按 id
 * 取回 recipe 并构造 {@code CraftableBigItemStack}（缺失配方直接跳过）。</p>
 */
public final class StockKeeperDraftClient {

    private static volatile StockKeeperDraftSyncPayload pending;

    /** 最近一次配方实例 → id 映射缓存（仅客户端主线程读写；资源重载换 manager 或换实例后自动重建）。 */
    private static RecipeManager cachedRecipeManager;
    private static int cachedRecipeCount = -1;
    private static IdentityHashMap<Recipe<?>, ResourceLocation> cachedRecipeIds = new IdentityHashMap<>();
    private static final Set<Recipe<?>> unknownRecipes =
            Collections.newSetFromMap(new IdentityHashMap<>());

    private StockKeeperDraftClient() {
    }

    public static void accept(StockKeeperDraftSyncPayload payload) {
        if (payload != null) {
            pending = payload;
        }
    }

    public static void clear() {
        pending = null;
    }

    public static StockKeeperDraftSyncPayload consumeFor(BlockPos pos, int containerId) {
        StockKeeperDraftSyncPayload payload = pending;
        if (payload == null || pos == null || !pos.equals(payload.pos()) || payload.containerId() != containerId) {
            return null;
        }
        pending = null;
        return payload;
    }

    public static void requestDraft(BlockPos pos, int containerId) {
        if (pos == null || !canSend()) {
            return;
        }
        PacketDistributor.sendToServer(new StockKeeperDraftQueryPayload(pos, containerId));
    }

    public static void pushDraft(BlockPos pos, int containerId, Optional<UUID> freqId, List<BigItemStack> entries,
            List<StockKeeperOrderDraft.RecipeEntry> recipes) {
        if (pos == null || !canSend()) {
            return;
        }
        PacketDistributor.sendToServer(new StockKeeperDraftSavePayload(pos, containerId, freqId, entries, recipes));
    }

    /**
     * 把面板当前 {@code recipesToOrder} 转成可落盘的配方条目；反查不到 id 或数量非正的条目跳过。
     */
    public static List<StockKeeperOrderDraft.RecipeEntry> snapshotRecipes(List<CraftableBigItemStack> recipes) {
        if (recipes == null || recipes.isEmpty()) {
            return List.of();
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.level == null) {
            return List.of();
        }
        RecipeManager manager = minecraft.level.getRecipeManager();
        List<StockKeeperOrderDraft.RecipeEntry> entries =
                new ArrayList<>(Math.min(recipes.size(), StockKeeperDraftRules.MAX_ENTRIES));
        for (CraftableBigItemStack entry : recipes) {
            if (entry == null || entry.recipe == null) {
                continue;
            }
            ResourceLocation id = recipeId(manager, entry.recipe);
            if (id == null) {
                continue;
            }
            entries.add(new StockKeeperOrderDraft.RecipeEntry(id, entry.count));
        }
        return StockKeeperOrderDraft.copyRecipes(entries);
    }

    /**
     * 按配方 id 从当前客户端 {@code RecipeManager} 解析回 Create 的 {@code CraftableBigItemStack}；
     * 配方被移除或产物为空时跳过，不抛异常。
     */
    public static List<CraftableBigItemStack> resolveRecipes(List<StockKeeperOrderDraft.RecipeEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.level == null) {
            return List.of();
        }
        ClientLevel level = minecraft.level;
        RecipeManager manager = level.getRecipeManager();
        RegistryAccess registries = level.registryAccess();
        List<CraftableBigItemStack> resolved = new ArrayList<>();
        for (StockKeeperOrderDraft.RecipeEntry entry : entries) {
            if (entry == null || entry.recipeId() == null) {
                continue;
            }
            Optional<RecipeHolder<?>> holder = manager.byKey(entry.recipeId());
            if (holder.isEmpty()) {
                continue;
            }
            Recipe<?> recipe = holder.get().value();
            if (recipe == null) {
                continue;
            }
            ItemStack result = recipe.getResultItem(registries);
            if (result == null || result.isEmpty()) {
                continue;
            }
            int count = StockKeeperDraftRules.clampCount(entry.count());
            if (count <= 0) {
                continue;
            }
            CraftableBigItemStack craftable = new CraftableBigItemStack(result.copy(), recipe);
            craftable.count = count;
            resolved.add(craftable);
        }
        return List.copyOf(StockKeeperDraftRules.clampEntries(resolved));
    }

    private static Map<Recipe<?>, ResourceLocation> recipeIds(RecipeManager manager) {
        if (manager != cachedRecipeManager || manager.getRecipes().size() != cachedRecipeCount) {
            unknownRecipes.clear();
            return buildRecipeIds(manager);
        }
        return cachedRecipeIds;
    }

    private static ResourceLocation recipeId(RecipeManager manager, Recipe<?> recipe) {
        Map<Recipe<?>, ResourceLocation> ids = recipeIds(manager);
        ResourceLocation id = ids.get(recipe);
        if (id != null) {
            return id;
        }
        if (unknownRecipes.contains(recipe)) {
            return null;
        }
        // 资源重载可能在同一个 RecipeManager 上以相同数量替换 recipe 实例：重建一次映射再查
        id = buildRecipeIds(manager).get(recipe);
        if (id == null) {
            unknownRecipes.add(recipe);
        }
        return id;
    }

    private static IdentityHashMap<Recipe<?>, ResourceLocation> buildRecipeIds(RecipeManager manager) {
        Collection<RecipeHolder<?>> recipes = manager.getRecipes();
        IdentityHashMap<Recipe<?>, ResourceLocation> ids = new IdentityHashMap<>(recipes.size());
        for (RecipeHolder<?> holder : recipes) {
            if (holder != null && holder.value() != null && holder.id() != null) {
                ids.putIfAbsent(holder.value(), holder.id());
            }
        }
        cachedRecipeIds = ids;
        cachedRecipeManager = manager;
        cachedRecipeCount = recipes.size();
        return ids;
    }

    private static boolean canSend() {
        return Minecraft.getInstance().getConnection() != null;
    }
}
