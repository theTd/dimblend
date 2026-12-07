package dimblend.craft.recipe;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import dimblend.craft.DimblendCraft;

/**
 * 脆冰全量配方替换（2026-12-07 批次，需求 7b；口径 {@code full_replace_melt_to_air_both_cool}）。
 *
 * <p>需求：{@code minecraft:ice} 在本包内不再可获得（自然冰丝绸也熔水），所有配方里引用它的
 * 位置统一改成 {@code dimblend_blocks:fragile_ice}。本类在
 * {@link RecipeEditApplicator} 跑完整张规则表<b>之后</b>对 {@link RecipeManager} 的<b>存活配方</b>
 * 逐条做深度 JSON 改写：先 {@link RecipeJsonEditor#encode} 成 JSON，递归替换所有物品 id 写法，
 * 再 {@link RecipeJsonEditor#decode} 回配方实例。已删除的配方不在管理器里，因此不会被复活。</p>
 *
 * <p><b>与 {@link RecipeContentTransform#replaceItemIdDeep} 的三点差异</b>（不能直接复用的原因）：</p>
 * <ol>
 *   <li>还改 block-state 形式的配方（Aether {@code aether:icestone_freezable} 的结果写成
 *       {@code result.block: "minecraft:ice"}）；</li>
 *   <li>还改 1.20 风格的字符串产物（{@code "result": "minecraft:ice"}）；</li>
 *   <li>需要按「命中字段处数」统计并输出一条汇总 INFO，供实机核对替换规模。</li>
 * </ol>
 *
 * <p><b>绝不触碰</b>：{@code tag}（{@code #minecraft:ice} 等保持标签引用，标签成员由数据包维护，
 * 本替换器不负责增删）、{@code fluid}（{@code minecraft:water} 等）、{@code packed_ice} /
 * {@code blue_ice} / {@code frosted_ice}（按完整 id 精确比较，不做前缀匹配），以及其他任何键。</p>
 *
 * <p>守卫：物品注册表里没有 {@code dimblend_blocks:fragile_ice}（开发实例没装
 * {@code dimblend-blocks}，或该批次尚未合入）时整轮跳过，只打一条 INFO，不产生 WARN/ERROR；
 * 命中 0 条时也按汇总行报 0。序列化器本身不可编码的配方保持原样（DEBUG 记账），
 * 改写后解码失败的配方回退原样并 WARN（此时确实可能漏掉一条引用）。</p>
 *
 * <p>两处调用：数据包重载监听器（本轮规则跑完、切石机互转注入之后）与
 * {@link LateRecipeEdits}（补齐上游动态配方之后）。后者是兜底：任何在重载阶段之外动态注入的
 * 配方（如 {@link SentryAmmoRecipes} 恢复的弹药切削配方）若还引用 {@code minecraft:ice}，
 * 会在同一个 {@link RecipeManager} 上再被改写一次；常规情况下第二遍 0 命中、不刷日志。</p>
 */
public final class FragileIceRecipeSwap {

    static final ResourceLocation ICE_ID = ResourceLocation.parse("minecraft:ice");
    static final ResourceLocation FRAGILE_ICE_ID = ResourceLocation.parse("dimblend_blocks:fragile_ice");

    /**
     * 配方 JSON 里可写「物品 / 方块」id 的键。
     *
     * <p>{@code item}（材料与 1.21 产物）、{@code id}（{@code result}/{@code results}/
     * {@code transitional_item} 与方块实体数据里的物品）、{@code block}（block-state 形式的
     * 机器配方，如 Aether 的冰石冻结）。这三个键在本套配方 JSON 里都表示「一个注册表对象」，
     * 不存在同名但含义不同的情况；{@code block_entity_data.id}（方块实体<b>类型</b>）与
     * {@code model_id} 不会等于 {@code minecraft:ice}，因此不受影响。</p>
     */
    private static final Set<String> ICE_REFERENCE_KEYS = Set.of("item", "id", "block");

    /** 1.20 及更早 / 少数上游的产物直写字符串：{@code "result": "minecraft:ice"}。 */
    private static final String LEGACY_RESULT_KEY = "result";

    private FragileIceRecipeSwap() {
    }

    /**
     * 纯 JSON 改写结果：{@code json} 是改写后的 JSON（未命中时为输入实例），{@code hits} 是命中的字段处数。
     */
    record Rewrite(JsonElement json, int hits) {
    }

    /**
     * 深度替换一份配方 JSON 里的 {@code minecraft:ice}。
     *
     * <p>未命中时原样返回输入实例（不深拷贝），调用方可用引用相等快速判「无变化」；
     * 命中时先 {@link JsonElement#deepCopy()} 再原地改写，绝不修改输入。天然幂等：
     * 替换后已无 {@code minecraft:ice} 可命中。</p>
     */
    static Rewrite rewrite(JsonElement recipeJson) {
        if (!containsIce(recipeJson)) {
            return new Rewrite(recipeJson, 0);
        }
        JsonElement copy = recipeJson.deepCopy();
        int[] hits = new int[1];
        replaceInPlace(copy, hits);
        return new Rewrite(copy, hits[0]);
    }

    /**
     * 对整张配方表执行一次替换。
     *
     * @param logSummaryWhenEmpty 命中 0 条时是否也输出汇总行（重载阶段固定 true，晚期兜底阶段 false）
     * @return 被改写的配方条数（不是字段处数）
     */
    public static int apply(RecipeManager recipes, HolderLookup.Provider registries, boolean logSummaryWhenEmpty) {
        if (!BuiltInRegistries.ITEM.containsKey(FRAGILE_ICE_ID)) {
            if (logSummaryWhenEmpty) {
                DimblendCraft.LOGGER.info("[配方] 脆冰替换：跳过（物品注册表缺少 {}，本轮不改写任何配方）",
                        FRAGILE_ICE_ID);
            }
            return 0;
        }

        List<RecipeHolder<?>> keptRecipes = new ArrayList<>(recipes.getRecipes().size());
        List<ResourceLocation> unencodable = new ArrayList<>(0);
        List<ResourceLocation> decodeFailures = new ArrayList<>(0);
        int changedRecipes = 0;
        int changedFields = 0;

        for (RecipeHolder<?> holder : List.copyOf(recipes.getRecipes())) {
            Optional<JsonElement> encoded = RecipeJsonEditor.encode(holder.value(), registries);
            if (encoded.isEmpty()) {
                unencodable.add(holder.id());
                keptRecipes.add(holder);
                continue;
            }
            Rewrite rewrite = rewrite(encoded.get());
            if (rewrite.hits() == 0) {
                keptRecipes.add(holder);
                continue;
            }
            Optional<Recipe<?>> decoded = RecipeJsonEditor.decode(holder.value(), rewrite.json(), registries);
            if (decoded.isEmpty()) {
                decodeFailures.add(holder.id());
                keptRecipes.add(holder);
                continue;
            }
            keptRecipes.add(new RecipeHolder<>(holder.id(), decoded.get()));
            changedRecipes++;
            changedFields += rewrite.hits();
            DimblendCraft.LOGGER.debug("[配方] 脆冰替换：{}（{} 处）", holder.id(), rewrite.hits());
        }

        if (changedRecipes > 0) {
            recipes.replaceRecipes(keptRecipes);
        }
        if (changedRecipes > 0 || logSummaryWhenEmpty) {
            DimblendCraft.LOGGER.info("[配方] 脆冰替换：共改写 {} 条涉及 {} 的配方（命中字段 {} 处）",
                    changedRecipes, ICE_ID, changedFields);
        }
        if (!unencodable.isEmpty()) {
            DimblendCraft.LOGGER.debug("[配方] 脆冰替换：{} 条配方序列化器不可编码，未能检查（{}）",
                    unencodable.size(), sample(unencodable));
        }
        if (!decodeFailures.isEmpty()) {
            DimblendCraft.LOGGER.warn("[配方] 脆冰替换：{} 条配方改写后 JSON 解码失败，已保留原样（{}）",
                    decodeFailures.size(), sample(decodeFailures));
        }
        return changedRecipes;
    }

    private static String sample(List<ResourceLocation> ids) {
        StringBuilder sample = new StringBuilder();
        int shown = Math.min(5, ids.size());
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                sample.append("、");
            }
            sample.append(ids.get(i));
        }
        if (ids.size() > shown) {
            sample.append(" …");
        }
        return sample.toString();
    }

    /** 快速预检：任意深度下是否存在指向 {@code minecraft:ice} 的物品 / 方块 / 字符串产物。 */
    private static boolean containsIce(JsonElement node) {
        if (node.isJsonArray()) {
            for (JsonElement child : node.getAsJsonArray()) {
                if (containsIce(child)) {
                    return true;
                }
            }
            return false;
        }
        if (!node.isJsonObject()) {
            return false;
        }
        JsonObject object = node.getAsJsonObject();
        for (String key : ICE_REFERENCE_KEYS) {
            if (isIce(object.get(key))) {
                return true;
            }
        }
        if (isIce(object.get(LEGACY_RESULT_KEY))) {
            return true;
        }
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            if (containsIce(entry.getValue())) {
                return true;
            }
        }
        return false;
    }

    private static void replaceInPlace(JsonElement node, int[] hits) {
        if (node.isJsonArray()) {
            for (JsonElement child : node.getAsJsonArray()) {
                replaceInPlace(child, hits);
            }
            return;
        }
        if (!node.isJsonObject()) {
            return;
        }
        JsonObject object = node.getAsJsonObject();
        for (String key : ICE_REFERENCE_KEYS) {
            if (isIce(object.get(key))) {
                object.add(key, new JsonPrimitive(FRAGILE_ICE_ID.toString()));
                hits[0]++;
            }
        }
        if (isIce(object.get(LEGACY_RESULT_KEY))) {
            object.add(LEGACY_RESULT_KEY, new JsonPrimitive(FRAGILE_ICE_ID.toString()));
            hits[0]++;
        }
        // add 只替换已有键的值，不改结构，遍历 entrySet 是安全的。
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            replaceInPlace(entry.getValue(), hits);
        }
    }

    private static boolean isIce(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                && ICE_ID.toString().equals(value.getAsString());
    }
}
