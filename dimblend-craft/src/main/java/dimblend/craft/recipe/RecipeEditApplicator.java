package dimblend.craft.recipe;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.ShapedRecipe;

import com.google.gson.JsonElement;

import dimblend.craft.DimblendCraft;

/**
 * 配方编辑执行器：对 {@link RecipeManager} 做单趟「删除 / 网格修改 / 字段修改 / 排序」
 * 处理，最后经原版 {@link RecipeManager#replaceRecipes} 原子生效。
 *
 * <p>调用点有两个阶段：数据包重载（{@link RecipeEditReloadListener}，初始加载与
 * /reload）与动态配方就绪后（{@link LateRecipeEdits}）；两个阶段各传各的规则子集。
 * 执行器本身无状态：规则是纯数据，
 * 每次应用都从零重放，天然幂等。目标 mod 缺失的规则不产生任何改动，只输出未命中告警。</p>
 *
 * <p>除规则表之外，重载阶段还会顺带跑一次 {@link TaczGunRecipeEditor}（TACZ 枪械工作台
 * 配方追加精密构件）：它是反射改写而非规则行，只在重载阶段启用，见
 * {@link #apply(RecipeManager, HolderLookup.Provider, List, boolean)}。</p>
 */
public final class RecipeEditApplicator {

    private RecipeEditApplicator() {
    }

    public static void apply(RecipeManager recipeManager, HolderLookup.Provider registries,
            List<RecipeEdit> edits) {
        apply(recipeManager, registries, edits, false);
    }

    /**
     * 同上，并决定本轮是否顺带跑「枪械工作台配方追加精密构件」。
     *
     * <p>它是反射改写（不依赖规则表），只在数据包重载阶段跑一次：tacz 会在重载末尾的
     * {@code TagsUpdatedEvent} 里初始化产物，而重跑一遍会把材料数量加成 2（见
     * {@link TaczGunRecipeEditor} 类注释）。因此动态配方的晚期规则
     * 走三参数重载，恒为 false。</p>
     *
     * @param appendGunCrafts 是否执行 {@link TaczGunRecipeEditor}
     */
    public static void apply(RecipeManager recipeManager, HolderLookup.Provider registries,
            List<RecipeEdit> edits, boolean appendGunCrafts) {
        Map<RecipeEdit, Stats> statsByIdentity = new IdentityHashMap<>();
        edits.forEach(edit -> statsByIdentity.put(edit, new Stats()));
        // 规则声明了 requiredItems 但物品注册表里缺席时，只跳过该规则；这里按规则实例
        // 记下缺席物品，整轮结束后降级为一条 INFO，而不是让「未命中任何配方」刷假 WARN。
        Map<RecipeEdit, Set<ResourceLocation>> missingItemsByIdentity = new IdentityHashMap<>();
        // 物品前置判定走真实注册表；单测可注入自己的 Predicate（见 matchingFieldModify）。
        Predicate<ResourceLocation> itemPresent = BuiltInRegistries.ITEM::containsKey;
        // 通用内容替换规则（材料 / 产物）与配方 ID 无关，先取出避免内层循环反复做类型判断。
        List<RecipeEdit.ContentEdit> contentEdits = new ArrayList<>(2);
        for (RecipeEdit edit : edits) {
            if (edit instanceof RecipeEdit.ContentEdit contentEdit) {
                contentEdits.add(contentEdit);
            }
        }

        List<RecipeHolder<?>> keptRecipes = new ArrayList<>(recipeManager.getRecipes().size());
        int removedCount = 0;
        int modifiedCount = 0;
        int gunCraftCount = 0;
        // 通用内容替换需要把配方编码成 JSON 才能看清材料/产物写法；少数序列化器不可编码时
        // 在这里记账，整轮结束后汇总一条 WARN，避免每条配方刷一条错误日志。
        List<ResourceLocation> unencodableRecipes = new ArrayList<>(0);

        for (RecipeHolder<?> holder : List.copyOf(recipeManager.getRecipes())) {
            Recipe<?> recipe = holder.value();
            // 原料删除：命中原料且配方 ID 不在豁免集合内才删除；豁免配方保持原样继续走后续规则。
            // 同类规则当前只有一条，豁免日志按「首个命中的豁免规则」记一条。
            RecipeEdit.DeleteByIngredientId ingredientDeletion = null;
            RecipeEdit.DeleteByIngredientId exemptDeletion = null;
            for (RecipeEdit edit : edits) {
                if (!(edit instanceof RecipeEdit.DeleteByIngredientId delete)
                        || !RecipeInputMatcher.consumes(recipe, delete.ingredientId(), registries)) {
                    continue;
                }
                if (!delete.isExempt(holder.id())) {
                    ingredientDeletion = delete;
                    break;
                }
                if (exemptDeletion == null) {
                    exemptDeletion = delete;
                }
            }
            if (ingredientDeletion != null) {
                statsByIdentity.get(ingredientDeletion).matchedIds.add(holder.id());
                removedCount++;
                DimblendCraft.LOGGER.info("[配方] 删除 {}（规则：{}）", holder.id(), ingredientDeletion.label());
                continue;
            }
            if (exemptDeletion != null) {
                DimblendCraft.LOGGER.info("[配方] 保留 {}（规则：{}，配方 ID 在豁免集合内）",
                        holder.id(), exemptDeletion.label());
            }
            // 产物解析失败（如某下游配方 getResultItem 抛异常）时保留该配方、仅告警，
            // 避免单条异常配方中断整轮 apply。
            ResourceLocation resultId;
            try {
                resultId = resultIdOf(recipe, registries);
            } catch (Exception e) {
                DimblendCraft.LOGGER.warn("[配方] 解析配方 {} 的产物失败，保留原样", holder.id(), e);
                keptRecipes.add(holder);
                continue;
            }

            RecipeEdit deletion = matchingDelete(holder.id(), resultId, recipe, edits);
            if (deletion != null) {
                Stats stats = statsByIdentity.get(deletion);
                stats.matchedIds.add(holder.id());
                removedCount++;
                DimblendCraft.LOGGER.info("[配方] 删除 {}（规则：{}）", holder.id(), deletion.label());
                continue;
            }

            RecipeEdit.FieldModify fieldModify = matchingFieldModify(holder.id(), edits, itemPresent,
                    missingItemsByIdentity);
            if (fieldModify != null) {
                Stats stats = statsByIdentity.get(fieldModify);
                RecipeHolder<?> edited = applyFieldModify(holder, recipe, fieldModify, registries, stats);
                if (edited != null) {
                    modifiedCount++;
                    keptRecipes.add(edited);
                    continue;
                }
            }

            if (recipe instanceof ShapedRecipe shaped) {
                RecipeEdit.ModifyShapedGrid modify = matchingModify(resultId, edits);
                if (modify != null) {
                    Stats stats = statsByIdentity.get(modify);
                    RecipeHolder<?> edited = applyModify(holder, shaped, modify, registries, stats);
                    if (edited != null) {
                        modifiedCount++;
                        keptRecipes.add(edited);
                        continue;
                    }
                }
            }

            // 枪械工作台配方追加精密构件（反射改写，与规则表无关；只在重载阶段启用）。
            // 必须排在通用内容替换之前：GunSmithTableResult 不可编码，落到内容替换只会
            // 被记进「无法检查」名单，永远改不动。
            if (appendGunCrafts) {
                Optional<Recipe<?>> gunEdited = TaczGunRecipeEditor.edit(holder);
                if (gunEdited.isPresent()) {
                    gunCraftCount++;
                    modifiedCount++;
                    keptRecipes.add(new RecipeHolder<>(holder.id(), gunEdited.get()));
                    continue;
                }
            }

            if (!contentEdits.isEmpty()) {
                RecipeHolder<?> edited = applyContentEdits(holder, recipe, contentEdits, registries,
                        statsByIdentity, unencodableRecipes);
                if (edited != null) {
                    modifiedCount++;
                    keptRecipes.add(edited);
                    continue;
                }
            }

            keptRecipes.add(holder);
        }

        int movedCount = 0;
        for (RecipeEdit edit : edits) {
            if (edit instanceof RecipeEdit.MoveRecipeBefore move
                    && applyMove(keptRecipes, move, statsByIdentity.get(move))) {
                movedCount++;
            }
        }

        if (removedCount > 0 || modifiedCount > 0 || movedCount > 0) {
            recipeManager.replaceRecipes(keptRecipes);
            DimblendCraft.LOGGER.info("[配方] 本轮编辑完成：删除 {} 条，修改 {} 条，排序 {} 条",
                    removedCount, modifiedCount, movedCount);
        }
        if (gunCraftCount > 0) {
            DimblendCraft.LOGGER.info("[配方] {}：{} 条（含在「修改」计数内）",
                    GunSmithTableMechanism.LABEL, gunCraftCount);
        }
        warnUnmatched(edits, statsByIdentity, missingItemsByIdentity);
        warnUnencodable(unencodableRecipes);
    }

    /** 汇总无法编码的配方：只有需要逐条检查材料/产物写法的通用内容替换会受影响。 */
    private static void warnUnencodable(List<ResourceLocation> unencodableRecipes) {
        if (unencodableRecipes.isEmpty()) {
            return;
        }
        StringBuilder sample = new StringBuilder();
        int shown = Math.min(5, unencodableRecipes.size());
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                sample.append("、");
            }
            sample.append(unencodableRecipes.get(i));
        }
        DimblendCraft.LOGGER.warn("[配方] 通用内容替换无法检查 {} 条配方（序列化器编码失败；"
                + "若目标配方在列，对应替换不会生效）：{}{}", unencodableRecipes.size(), sample,
                unencodableRecipes.size() > shown ? " …" : "");
    }

    /**
     * 应用排序规则：把目标配方移到锚点配方之前。目标或锚点缺失时输出告警并保持原序
     * （目标 mod 缺失属预期空转，不升级为错误）。
     */
    private static boolean applyMove(List<RecipeHolder<?>> keptRecipes, RecipeEdit.MoveRecipeBefore move,
            Stats stats) {
        int recipeIndex = indexOfRecipe(keptRecipes, move.recipeId());
        int anchorIndex = indexOfRecipe(keptRecipes, move.anchorId());
        if (recipeIndex < 0 || anchorIndex < 0) {
            DimblendCraft.LOGGER.warn("[配方] 规则「{}」无法应用：配方 {} 或锚点 {} 未加载", move.label(),
                    move.recipeId(), move.anchorId());
            return false;
        }
        RecipeHolder<?> holder = keptRecipes.remove(recipeIndex);
        if (recipeIndex < anchorIndex) {
            anchorIndex--;
        }
        keptRecipes.add(anchorIndex, holder);
        stats.matchedIds.add(move.recipeId());
        DimblendCraft.LOGGER.info("[配方] 排序 {} 移至 {} 之前（规则：{}）",
                move.recipeId(), move.anchorId(), move.label());
        return true;
    }

    private static int indexOfRecipe(List<RecipeHolder<?>> recipes, ResourceLocation recipeId) {
        for (int i = 0; i < recipes.size(); i++) {
            if (recipes.get(i).id().equals(recipeId)) {
                return i;
            }
        }
        return -1;
    }

    /** 规则删除命中判定：按配方 ID（任意类型）→ 按产物 ID（合成台配方 + 规则额外指定的配方类型）。 */
    private static RecipeEdit matchingDelete(ResourceLocation recipeId, ResourceLocation resultId,
            Recipe<?> recipe, List<RecipeEdit> edits) {
        for (RecipeEdit edit : edits) {
            if (edit instanceof RecipeEdit.DeleteByRecipeId delete && delete.recipeIds().contains(recipeId)) {
                return edit;
            }
            if (edit instanceof RecipeEdit.DeleteByResultId delete
                    && resultId != null
                    && delete.resultIds().matches(resultId)
                    && matchesType(recipe, delete.recipeTypeIds())) {
                return edit;
            }
        }
        return null;
    }

    /**
     * 产物删除规则的类型命中判定：合成台配方恒匹配（沿用原语义，含机械合成等实现类），
     * 其余类型按配方类型注册表键匹配，避免编译期依赖上游 mod 类。
     */
    private static boolean matchesType(Recipe<?> recipe, Set<ResourceLocation> recipeTypeIds) {
        if (recipe instanceof CraftingRecipe) {
            return true;
        }
        if (recipeTypeIds.isEmpty()) {
            return false;
        }
        ResourceLocation typeKey = BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType());
        return typeKey != null && recipeTypeIds.contains(typeKey);
    }

    /**
     * 选出命中该配方 ID 的第一条字段规则。
     *
     * <p>带 {@code requiredItems} 的规则先核对物品注册表：任一前置物品缺席（典型是开发实例
     * 没装对应 mod）就<b>只跳过这一条规则</b>（继续看后面的规则），配方保持原样。
     * 这样既不会把不存在的物品 ID 写进 JSON 造成整条配方解码失败，也不会因为缺依赖
     * 把同一配方上其它可用的规则一起吞掉。</p>
     *
     * <p>{@code itemPresent} 由调用方注入：生产用 {@code BuiltInRegistries.ITEM}，
     * 单测不引导游戏也能验证「缺一件即跳过」。</p>
     */
    static RecipeEdit.FieldModify matchingFieldModify(ResourceLocation recipeId, List<RecipeEdit> edits,
            Predicate<ResourceLocation> itemPresent) {
        return matchingFieldModify(recipeId, edits, itemPresent, null);
    }

    private static RecipeEdit.FieldModify matchingFieldModify(ResourceLocation recipeId,
            List<RecipeEdit> edits, Predicate<ResourceLocation> itemPresent,
            Map<RecipeEdit, Set<ResourceLocation>> missingItemsByIdentity) {
        for (RecipeEdit edit : edits) {
            if (!(edit instanceof RecipeEdit.FieldModify modify) || !modify.matchesId(recipeId)) {
                continue;
            }
            if (modify instanceof RecipeEdit.ModifyRecipeFields fields && !fields.requiredItems().isEmpty()) {
                Set<ResourceLocation> missing = new LinkedHashSet<>(0);
                for (ResourceLocation required : fields.requiredItems()) {
                    if (!itemPresent.test(required)) {
                        missing.add(required);
                    }
                }
                if (!missing.isEmpty()) {
                    if (missingItemsByIdentity != null) {
                        missingItemsByIdentity.computeIfAbsent(edit, key -> new LinkedHashSet<>(0))
                                .addAll(missing);
                    }
                    continue;
                }
            }
            return modify;
        }
        return null;
    }

    private static RecipeEdit.ModifyShapedGrid matchingModify(ResourceLocation resultId,
            List<RecipeEdit> edits) {
        if (resultId == null) {
            return null;
        }
        for (RecipeEdit edit : edits) {
            if (edit instanceof RecipeEdit.ModifyShapedGrid modify && modify.resultTargets().contains(resultId)) {
                return modify;
            }
        }
        return null;
    }

    private static RecipeHolder<?> applyModify(RecipeHolder<?> holder, ShapedRecipe shaped,
            RecipeEdit.ModifyShapedGrid modify, HolderLookup.Provider registries, Stats stats) {
        if (modify.slotEdits().isEmpty()) {
            ShapedRecipe edited = ShapedGridEditor.withResultCount(shaped, modify.newResultCount(), registries);
            stats.matchedIds.add(holder.id());
            DimblendCraft.LOGGER.info("[配方] 修改 {}：产物数量 -> {}（规则：{}）",
                    holder.id(), modify.newResultCount(), modify.label());
            return new RecipeHolder<>(holder.id(), edited);
        }
        Optional<ShapedRecipe> edited = ShapedGridEditor.edit(shaped, modify.slotEdits(), modify.newResultCount(),
                registries);
        if (edited.isEmpty()) {
            DimblendCraft.LOGGER.error("[配方] 规则「{}」无法应用于配方 {}（材料在物品注册表中不存在，"
                    + "或原图案超出 3×3），配方保持原样", modify.label(), holder.id());
            return null;
        }
        stats.matchedIds.add(holder.id());
        DimblendCraft.LOGGER.info("[配方] 修改 {}：{}（规则：{}）",
                holder.id(), describeSlotEdits(modify), modify.label());
        return new RecipeHolder<>(holder.id(), edited.get());
    }

    private static RecipeHolder<?> applyFieldModify(RecipeHolder<?> holder, Recipe<?> recipe,
            RecipeEdit.FieldModify modify, HolderLookup.Provider registries, Stats stats) {
        Optional<Recipe<?>> edited = RecipeJsonEditor.edit(recipe, modify.fieldEdits(), registries);
        if (edited.isEmpty()) {
            DimblendCraft.LOGGER.error("[配方] 规则「{}」无法应用于配方 {}（JSON 往返编辑失败："
                    + "序列化编码失败、字段路径与结构不符或解码失败），配方保持原样", modify.label(), holder.id());
            return null;
        }
        stats.matchedIds.add(holder.id());
        DimblendCraft.LOGGER.info("[配方] 修改 {}：{}（规则：{}）",
                holder.id(), describeFieldEdits(modify), modify.label());
        return new RecipeHolder<>(holder.id(), edited.get());
    }

    /**
     * 应用通用内容替换规则：一条配方可能同时命中多条（例如同一配方既用森罗面粉当材料、
     * 又产出森罗面粉），按规则表顺序依次变换，最后对整段 JSON 解码一次。
     *
     * <p>命中与否用「变换前后 JSON 是否相等」判断；未命中任何规则时不产生新配方对象。
     * 解码失败保留原配方并告警，命中统计也只在解码成功后记账。</p>
     */
    private static RecipeHolder<?> applyContentEdits(RecipeHolder<?> holder, Recipe<?> recipe,
            List<RecipeEdit.ContentEdit> contentEdits, HolderLookup.Provider registries,
            Map<RecipeEdit, Stats> statsByIdentity, List<ResourceLocation> unencodableRecipes) {
        Optional<JsonElement> encoded = RecipeJsonEditor.encode(recipe, registries);
        if (encoded.isEmpty()) {
            unencodableRecipes.add(holder.id());
            return null;
        }
        JsonElement current = encoded.get();
        List<RecipeEdit.ContentEdit> changed = new ArrayList<>(contentEdits.size());
        for (RecipeEdit.ContentEdit edit : contentEdits) {
            JsonElement transformed = edit.transform(current);
            // 未命中时变换原样返回输入实例（不做深拷贝），先比引用再比内容。
            if (transformed == current || transformed.equals(current)) {
                continue;
            }
            changed.add(edit);
            current = transformed;
        }
        if (changed.isEmpty()) {
            return null;
        }
        Optional<Recipe<?>> decoded = RecipeJsonEditor.decode(recipe, current, registries);
        if (decoded.isEmpty()) {
            DimblendCraft.LOGGER.error("[配方] 规则「{}」无法应用于配方 {}（内容替换后 JSON 解码失败），"
                    + "配方保持原样", describeContentRuleLabels(changed), holder.id());
            return null;
        }
        for (RecipeEdit.ContentEdit edit : changed) {
            statsByIdentity.get(edit).matchedIds.add(holder.id());
        }
        DimblendCraft.LOGGER.info("[配方] 修改 {}：{}（规则：{}）",
                holder.id(), describeContentEdits(changed), describeContentRuleLabels(changed));
        return new RecipeHolder<>(holder.id(), decoded.get());
    }

    private static String describeContentEdits(List<RecipeEdit.ContentEdit> edits) {
        StringBuilder description = new StringBuilder();
        for (RecipeEdit.ContentEdit edit : edits) {
            if (description.length() > 0) {
                description.append("；");
            }
            description.append(edit.describe());
        }
        return description.toString();
    }

    private static String describeContentRuleLabels(List<RecipeEdit.ContentEdit> edits) {
        StringBuilder labels = new StringBuilder();
        for (RecipeEdit.ContentEdit edit : edits) {
            if (labels.length() > 0) {
                labels.append("、");
            }
            labels.append(edit.label());
        }
        return labels.toString();
    }

    private static String describeFieldEdits(RecipeEdit.FieldModify modify) {
        StringBuilder description = new StringBuilder();
        modify.fieldEdits().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> {
                    if (description.length() > 0) {
                        description.append("，");
                    }
                    description.append(entry.getKey()).append(" -> ").append(entry.getValue());
                });
        return description.toString();
    }

    private static String describeSlotEdits(RecipeEdit.ModifyShapedGrid modify) {
        StringBuilder description = new StringBuilder();
        modify.slotEdits().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> {
                    if (description.length() > 0) {
                        description.append("，");
                    }
                    description.append("槽位 ").append(entry.getKey()).append(" -> ")
                            .append(entry.getValue().describe());
                });
        if (modify.newResultCount() != null) {
            description.append("，产物数量 -> ").append(modify.newResultCount());
        }
        return description.toString();
    }

    private static ResourceLocation resultIdOf(Recipe<?> recipe, HolderLookup.Provider registries) {
        ItemStack result = recipe.getResultItem(registries);
        return result.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(result.getItem());
    }

    private static void warnUnmatched(List<RecipeEdit> edits, Map<RecipeEdit, Stats> statsByIdentity,
            Map<RecipeEdit, Set<ResourceLocation>> missingItemsByIdentity) {
        for (RecipeEdit edit : edits) {
            if (!statsByIdentity.get(edit).matchedIds.isEmpty()) {
                continue;
            }
            Set<ResourceLocation> missingItems = missingItemsByIdentity.get(edit);
            if (missingItems != null && !missingItems.isEmpty()) {
                // 前置物品缺席（开发实例没装对应 mod）不是规则失效：配方保持上游原样，
                // 整合包里依赖齐备时规则会正常命中，所以只报一条 INFO。
                DimblendCraft.LOGGER.info("[配方] 规则「{}」跳过：物品注册表缺少 {}（对应 mod 未安装），"
                        + "配方保持原样", edit.label(), describeIds(missingItems));
                continue;
            }
            if (isDefensive(edit)) {
                DimblendCraft.LOGGER.info("[配方] 防御性规则「{}」未命中任何配方（属预期；"
                        + "若上游更新后出现对应配方将被自动处理）", edit.label());
            } else {
                DimblendCraft.LOGGER.warn("[配方] 规则「{}」未命中任何配方，整合包更新可能导致规则失效，"
                        + "请核对 docs/配方修改需求.md", edit.label());
            }
        }
    }

    /** 物品 ID 集合的可读形式（最多列 5 个，避免日志过长）。 */
    private static String describeIds(Set<ResourceLocation> ids) {
        StringBuilder description = new StringBuilder();
        int shown = 0;
        for (ResourceLocation id : ids) {
            if (shown == 5) {
                description.append(" 等 ").append(ids.size()).append(" 个");
                break;
            }
            if (description.length() > 0) {
                description.append("、");
            }
            description.append(id);
            shown++;
        }
        return description.toString();
    }

    /** 防御性规则：当前无命中属预期（产物当前不存在 / 配方带加载条件未加载 / 上游以后才新增）。 */
    private static boolean isDefensive(RecipeEdit edit) {
        return edit instanceof RecipeEdit.DeleteByResultId byResult && byResult.defensive()
                || edit instanceof RecipeEdit.DeleteByRecipeId byRecipeId && byRecipeId.defensive()
                || edit instanceof RecipeEdit.ContentEdit content && content.defensive();
    }

    /** 单条规则的命中记录（以规则实例为 IdentityHashMap 键，规则实例唯一）。 */
    private static final class Stats {
        private final Set<ResourceLocation> matchedIds = new HashSet<>(4);
    }
}
