package dimblend.craft.gametest;

import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import dimblend.craft.DimblendCraft;
import dimblend.craft.recipe.RecipeJsonEditor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * 1204 批次配方规则的运行期验证（需求 11 / 12）：直接对真实 {@link RecipeManager} 断言，
 * 不重放规则表。
 *
 * <p>两支测试各自带前置守卫：普通 {@code runGameTestServer}（没装可选 mod）里直接
 * {@link GameTestHelper#succeed()} 收尾，不产生假失败；只有用
 * {@code -Pbatch1204GameTestModsDir=<TrainTripWorld/mods>} 把必需 jar 提升进 dev 运行、
 * 可选 mod 真正加载时才会执行实际断言。</p>
 *
 * <p>模板命名空间固定为 {@code dimblend_craft}（本模块自己的数据包，见
 * {@code src/main/resources/data/dimblend_craft/structure/empty.nbt}）。这样旧
 * {@code TrainCasingRecipeGameTests}（命名空间 {@code dimblend_chassis}，模板在 experience 模块）
 * 不会被 {@code neoforge.enabledGameTestNamespaces=dimblend_craft} 选进来。</p>
 */
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid = DimblendCraft.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class Batch1204RecipeGameTests {

    private static final ResourceLocation PLAIN_THRUSTER =
            ResourceLocation.parse("createpropulsion:crafting/thruster");
    private static final ResourceLocation VECTOR_THRUSTER =
            ResourceLocation.parse("createpropulsion:crafting/vector_thruster");
    private static final ResourceLocation LIQUID_VECTOR_THRUSTER =
            ResourceLocation.parse("createpropulsion:crafting/liquid_vector_thruster");

    private static final ResourceLocation SOULSPRING_LAMP = ResourceLocation.parse("cold_sweat:soulspring_lamp");
    private static final ResourceLocation ICE_PENDANT = ResourceLocation.parse("aether:ice_pendant");
    private static final ResourceLocation MASON_JAR = ResourceLocation.parse("twilightforest:mason_jar");
    private static final ResourceLocation SOUL_DUST = ResourceLocation.parse("deeperdarker:soul_dust");
    private static final ResourceLocation GLACITE_SHARD = ResourceLocation.parse("eternal_starlight:glacite_shard");
    private static final List<ResourceLocation> SOULSPRING_LAMP_ITEMS =
            List.of(ICE_PENDANT, MASON_JAR, SOUL_DUST, GLACITE_SHARD);

    private Batch1204RecipeGameTests() {
    }

    /** 无条件注册：可选 mod 缺席时由测试体内的守卫收尾，不依赖注册期的 mod 列表。 */
    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(Batch1204RecipeGameTests.class);
        if (Boolean.getBoolean("dimblend.test.batch1207")) {
            event.register(Batch1207RecipeGameTests.class);
        }
    }

    /**
     * 需求 11：两条 Vector Thruster 配方被删干净，普通推进器配方仍在。
     *
     * <p>只有 createpropulsion 真正加载时才有意义；缺它时直接成功返回，
     * 避免把「mod 没装」误报成规则失效。</p>
     */
    @GameTest(template = "empty", templateNamespace = "dimblend_craft", timeoutTicks = 40)
    public static void vectorThrusterRecipesAreRemovedButPlainThrusterRemains(GameTestHelper helper) {
        if (!ModList.get().isLoaded("createpropulsion")) {
            helper.succeed();
            return;
        }
        RecipeManager recipes = helper.getLevel().getRecipeManager();
        helper.assertTrue(recipes.byKey(VECTOR_THRUSTER).isEmpty(),
                "createpropulsion:crafting/vector_thruster 必须被规则整条删除");
        helper.assertTrue(recipes.byKey(LIQUID_VECTOR_THRUSTER).isEmpty(),
                "createpropulsion:crafting/liquid_vector_thruster 必须被规则整条删除");
        helper.assertTrue(recipes.byKey(PLAIN_THRUSTER).isPresent(),
                "普通推进器 createpropulsion:crafting/thruster 是另一条配方，必须保留");
        helper.succeed();
    }

    /**
     * 需求 12：魂火灯配方四个符号都换成新材料，且原版材料不再能合成。
     *
     * <p>守卫条件：cold_sweat 与四样前置物品全部在场（缺任一项时规则按设计跳过、
     * 上游原配方保持原样，测试直接成功返回）。</p>
     */
    @GameTest(template = "empty", templateNamespace = "dimblend_craft", timeoutTicks = 40)
    public static void soulspringLampRequiresFourModdedItems(GameTestHelper helper) {
        if (!ModList.get().isLoaded("cold_sweat")) {
            helper.succeed();
            return;
        }
        for (ResourceLocation item : SOULSPRING_LAMP_ITEMS) {
            if (!BuiltInRegistries.ITEM.containsKey(item)) {
                helper.succeed();
                return;
            }
        }
        RecipeManager recipes = helper.getLevel().getRecipeManager();
        RecipeHolder<?> holder = recipes.byKey(SOULSPRING_LAMP).orElse(null);
        helper.assertTrue(holder != null, "cold_sweat:soulspring_lamp 配方应存在");
        helper.assertTrue(holder.value() instanceof CraftingRecipe,
                "魂火灯必须是合成台配方（crafting_shaped）");
        CraftingRecipe lamp = (CraftingRecipe) holder.value();

        // 规则已生效：key 的四个符号都写成单物品（不是标签，也不是原版材料）。
        JsonElement encoded = RecipeJsonEditor.encode(holder.value(), helper.getLevel().registryAccess())
                .orElse(null);
        helper.assertTrue(encoded != null && encoded.isJsonObject(), "魂火灯配方编码失败，无法核对材料");
        JsonObject key = encoded.getAsJsonObject().getAsJsonObject("key");
        helper.assertTrue(key != null, "魂火灯配方编码结果缺少 key 对象");
        assertKeyItem(helper, key, "G", ICE_PENDANT);
        assertKeyItem(helper, key, "H", MASON_JAR);
        assertKeyItem(helper, key, "C", SOUL_DUST);
        assertKeyItem(helper, key, "I", GLACITE_SHARD);
        for (String legacy : List.of("minecraft:heart_of_the_sea", "minecraft:gold_nugget",
                "minecraft:iron_ingot", "minecraft:chain", "c:chains", "c:nuggets/gold", "c:ingots/iron")) {
            helper.assertTrue(!encoded.toString().contains(legacy),
                    "魂火灯配方仍引用原版材料 " + legacy + "，规则未生效或只改了一部分");
        }

        // 真实合成判定：四样新材料满足，原版金粒 / 海洋之心 / 锁链 / 铁锭不再满足。
        helper.assertTrue(lamp.matches(lampInput(true), helper.getLevel()),
                "四样新材料必须满足魂火灯配方：" + SOULSPRING_LAMP_ITEMS);
        helper.assertTrue(!lamp.matches(lampInput(false), helper.getLevel()),
                "原版金粒 / 海洋之心 / 锁链 / 铁锭不得再满足魂火灯配方");
        helper.succeed();
    }

    /** 断言符号对应的材料精确写成 {@code {"item": id}}。 */
    private static void assertKeyItem(GameTestHelper helper, JsonObject key, String symbol,
            ResourceLocation item) {
        JsonElement entry = key.get(symbol);
        helper.assertTrue(entry != null && entry.isJsonObject(), "魂火灯配方缺少 key." + symbol);
        JsonElement value = entry.getAsJsonObject().get("item");
        helper.assertTrue(value != null && value.getAsString().equals(item.toString()),
                "key." + symbol + " 必须精确等于单物品 " + item + "，实际 " + entry);
    }

    /**
     * 按 {@code " G " / "IHI" / " C "} 摆 3×3 合成输入。
     *
     * @param modded true = 四样新材料；false = 上游原版材料（金粒 / 铁锭 / 海洋之心 / 锁链）
     */
    private static CraftingInput lampInput(boolean modded) {
        return CraftingInput.of(3, 3, List.of(
                ItemStack.EMPTY, stack(modded ? ICE_PENDANT : null, Items.GOLD_NUGGET), ItemStack.EMPTY,
                stack(modded ? GLACITE_SHARD : null, Items.IRON_INGOT), stack(modded ? MASON_JAR : null, Items.HEART_OF_THE_SEA),
                stack(modded ? GLACITE_SHARD : null, Items.IRON_INGOT),
                ItemStack.EMPTY, stack(modded ? SOUL_DUST : null, Items.CHAIN), ItemStack.EMPTY));
    }

    /** 优先按注册名取物品（modded 一侧）；不用注册名时走原版常量。 */
    private static ItemStack stack(ResourceLocation id, net.minecraft.world.item.Item fallback) {
        return id == null ? new ItemStack(fallback) : new ItemStack(BuiltInRegistries.ITEM.get(id));
    }
}
