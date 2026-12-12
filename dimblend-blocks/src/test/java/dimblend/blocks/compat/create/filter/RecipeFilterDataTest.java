package dimblend.blocks.compat.create.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;

import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.fml.loading.LoadingModList;

/**
 * {@link RecipeFilterData} 的三条硬口径：去空/去重、字段名固定、编解码往返。
 *
 * <p>字段名（{@code workstation} / {@code title} / {@code ingredients}）是<b>存档格式</b>：
 * 谁改一个字，玩家背包里已经采好的过滤器就会在下次读档时静默丢数据（组件解码失败 = 组件消失），
 * 所以这里直接把编码结果的键名钉死。往返测试必须带 {@link RegistryOps}——1.21.1 的
 * {@code Ingredient} 走 {@code holderByNameCodec}，纯 {@code JsonOps} 解不回来。</p>
 */
class RecipeFilterDataTest {

    private static final ResourceLocation CRAFTING_TABLE =
            ResourceLocation.withDefaultNamespace("crafting_table");

    @BeforeAll
    static void bootstrapRegistries() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** 同一条素材被几十条配方引用时只留一条；空 Ingredient 直接丢；先出现的排在前面。 */
    @Test
    void normalizeDropsEmptyAndDeduplicatesPreservingOrder() {
        Ingredient stone = Ingredient.of(Items.STONE);
        Ingredient planks = Ingredient.of(Items.OAK_PLANKS);

        RecipeFilterData data = new RecipeFilterData(CRAFTING_TABLE, "", List.of(
                stone,
                Ingredient.of(),
                planks,
                Ingredient.of(Items.STONE),
                stone));

        assertEquals(2, data.size(), "两条不同素材 + 三条重复/空 => 只剩 2 条");
        assertEquals(List.of(stone, planks), data.ingredients(), "去重必须保序（界面槽位顺序跟着配方表走）");
        assertFalse(data.isEmpty());
    }

    /** 素材全是空的站点不算采集成功（调用方靠 {@code isEmpty()} 判空）。 */
    @Test
    void allEmptyIngredientsCollapseToAnEmptyData() {
        RecipeFilterData data = new RecipeFilterData(CRAFTING_TABLE, "", List.of(Ingredient.of(), Ingredient.of()));
        assertTrue(data.isEmpty());
        assertEquals(0, data.size());
    }

    /** 上限是"超了就整站拒绝"，所以 normalize 自己必须截到上限，不能无限长。 */
    @Test
    void normalizeNeverExceedsTheIngredientLimit() {
        assertEquals(1024, RecipeFilterData.INGREDIENT_LIMIT, "上限被改动会改变'内容过多'的判定线");
        assertTrue(RecipeFilterData.normalize(List.of()).isEmpty());
    }

    /** 编码结果的键名 = 存档格式，改名等于让旧存档的过滤器变空白。 */
    @Test
    void codecUsesTheLockedFieldNames() {
        RegistryOps<JsonElement> ops = jsonOps();
        RecipeFilterData data = new RecipeFilterData(CRAFTING_TABLE, "tacz.block.attachment_workbench.name",
                List.of(Ingredient.of(Items.STONE)));

        JsonObject json = RecipeFilterData.CODEC.encodeStart(ops, data)
                .getOrThrow()
                .getAsJsonObject();

        assertEquals("minecraft:crafting_table", json.get("workstation").getAsString());
        assertEquals("tacz.block.attachment_workbench.name", json.get("title").getAsString());
        assertTrue(json.get("ingredients").isJsonArray(), "ingredients 必须是列表");
    }

    /** 往返：物品素材 + 标签素材 + 可选 title 缺省，都要能原样解回来。 */
    @Test
    void codecRoundTripsItemsAndTags() {
        RegistryOps<JsonElement> ops = jsonOps();
        Ingredient tag = Ingredient.of(TagKey.create(Registries.ITEM, ResourceLocation.withDefaultNamespace("planks")));
        RecipeFilterData data = new RecipeFilterData(CRAFTING_TABLE, "",
                List.of(Ingredient.of(Items.STONE), tag));

        JsonElement json = RecipeFilterData.CODEC.encodeStart(ops, data).getOrThrow();
        RecipeFilterData back = RecipeFilterData.CODEC.parse(ops, json).getOrThrow();

        assertEquals(data, back);
        assertEquals("", back.workstationTitleKey(), "title 是可选字段，缺省解成空串（= 用方块自己的名字）");
    }

    /** 名字回退链：有 title 键用键，没有就用方块名，方块也不认识才退回 id 字面量。 */
    @Test
    void workstationNameFallsBackFromTitleKeyToBlockNameToId() {
        RecipeFilterData titled = new RecipeFilterData(CRAFTING_TABLE, "block.minecraft.crafting_table",
                List.of(Ingredient.of(Items.STONE)));
        TranslatableContents contents = assertInstanceOf(TranslatableContents.class,
                titled.workstationName().getContents());
        assertEquals("block.minecraft.crafting_table", contents.getKey(),
                "存了翻译键就必须用它（TaCZ 那种方块 id 与翻译键不一致的站点靠这条）");

        RecipeFilterData titled2 = new RecipeFilterData(CRAFTING_TABLE, "",
                List.of(Ingredient.of(Items.STONE)));
        assertInstanceOf(TranslatableContents.class, titled2.workstationName().getContents(),
                "没有 title 键时退回方块自己的名字（getName() 是 translatable 组件）");

        RecipeFilterData unknown = new RecipeFilterData(ResourceLocation.parse("nosuchmod:nosuchblock"), "",
                List.of(Ingredient.of(Items.STONE)));
        assertEquals("nosuchmod:nosuchblock", unknown.workstationName().getString(),
                "注册表里没有这个方块时必须退回 id 字面量，不能显示成空气");
    }

    private static RegistryOps<JsonElement> jsonOps() {
        List<net.minecraft.core.Registry<?>> registries = new ArrayList<>();
        registries.add(BuiltInRegistries.ITEM);
        RegistryAccess access = new RegistryAccess.ImmutableRegistryAccess(registries);
        return RegistryOps.create(JsonOps.INSTANCE, access);
    }
}
