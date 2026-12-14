package dimblend.blocks.compat.create.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.fml.loading.LoadingModList;

/**
 * {@link Ingredients} 的三条退路：无 getter 的字段、无参 {@code ingredient()}、
 * 与 {@code getIngredients()} 并列的 {@code carrier()} / {@code soupBase()}。
 *
 * <p>这些访问器的返回值在 {@code kaleidoscopecookery-1.4.1} / {@code kaleidoscopetavern-1.2.0} 上
 * javap 过：{@code carrier()} 一律是 {@code Ingredient}，{@code soupBase()} 是
 * {@code ResourceLocation}（流体 id）。过滤器只认物品，所以"读到流体 id"必须是<b>静默跳过</b>
 * 而不是抛异常——这里用同形状的桩 record 把这条口径钉住。</p>
 */
class IngredientsTest {

    @BeforeAll
    static void bootstrapRegistries() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** 锅/炖锅/酒桶的 {@code carrier()}：返回 {@code Ingredient}，直接收。 */
    @Test
    void carrierReturningIngredientIsCollected() {
        Ingredient bowl = Ingredient.of(Items.BOWL);
        List<Ingredient> out = new ArrayList<>();

        Ingredients.addOptionalAccessors(new CarrierIngredient(bowl), out);

        assertEquals(List.of(bowl), out);
    }

    /** 将来某个版本的 {@code carrier()} 改返回 {@code ItemStack} 时也要能收（单物品 Ingredient）。 */
    @Test
    void carrierReturningItemStackIsConvertedToSingleItemIngredient() {
        List<Ingredient> out = new ArrayList<>();

        Ingredients.addOptionalAccessors(new CarrierStack(new ItemStack(Items.BUCKET)), out);

        assertEquals(1, out.size());
        assertEquals(Items.BUCKET, out.get(0).getItems()[0].getItem());
    }

    /** {@code soupBase()} 返回流体 id：不是物品，必须静默跳过（当成"这条素材不存在"）。 */
    @Test
    void soupBaseReturningResourceLocationIsSkipped() {
        List<Ingredient> out = new ArrayList<>();

        Ingredients.addOptionalAccessors(new SoupBase(ResourceLocation.withDefaultNamespace("water")), out);

        assertTrue(out.isEmpty(), "流体 id 不能变成素材");
    }

    /** 没有任何可选访问器的对象（熔炉/切片这种普通配方）不许抛异常，也不许加料。 */
    @Test
    void objectsWithoutOptionalAccessorsAreIgnoredSilently() {
        List<Ingredient> out = new ArrayList<>();

        Ingredients.addOptionalAccessors(new Object(), out);

        assertTrue(out.isEmpty());
    }

    /** 茶壶的 {@code ingredient()}：无参、返回 {@code Ingredient}。 */
    @Test
    void noArgIngredientAccessorIsRead() {
        Ingredient tea = Ingredient.of(Items.DRAGON_BREATH);

        assertEquals(tea, Ingredients.invokeNoArgIngredient(new TeapotStub(tea)));
        assertNull(Ingredients.invokeNoArgIngredient(new Object()), "没有这个方法时返回 null");
        assertNull(Ingredients.invokeNoArgIngredient(new WrongReturnTypeStub(Items.STONE)),
                "同名但不是 Ingredient 的返回类型不能当成素材");
    }

    /** 锻造配方的 {@code template/base/addition} 是包内字段：按名字反射读。 */
    @Test
    void packagePrivateFieldsAreReadByName() {
        Ingredient template = Ingredient.of(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE);
        Ingredient base = Ingredient.of(Items.DIAMOND_SWORD);
        Ingredient addition = Ingredient.of(Items.NETHERITE_INGOT);
        SmithingStub stub = new SmithingStub(template, base, addition);

        assertEquals(template, Ingredients.readField(stub, "template"));
        assertEquals(base, Ingredients.readField(stub, "base"));
        assertEquals(addition, Ingredients.readField(stub, "addition"));
        assertNull(Ingredients.readField(stub, "nosuchfield"), "字段不存在时返回 null，不抛");
        assertNull(Ingredients.readField(new Object(), "template"), "类型不对时同样返回 null");
    }

    // ------------------------------------------------------------------ 同形状桩（包内可见，反射可访问）

    record CarrierIngredient(Ingredient carrier) {
    }

    record CarrierStack(ItemStack carrier) {
    }

    record SoupBase(ResourceLocation soupBase) {
    }

    record TeapotStub(Ingredient ingredient) {
    }

    record WrongReturnTypeStub(Item value) {

        public Item ingredient() {
            return this.value;
        }
    }

    record SmithingStub(Ingredient template, Ingredient base, Ingredient addition) {
    }
}
