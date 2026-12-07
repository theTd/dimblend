package dimblend.craft.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import dimblend.craft.recipe.SentryAmmoStonecutting.Plan;
import dimblend.craft.recipe.SentryAmmoStonecutting.Source;

/**
 * 待加工弹壳石切机镜像的纯逻辑自检（2026-12-05 批次，需求 23，口径 {@code mirror_24_keep_saw}）。
 *
 * <p>生产代码把「读配方 / 读组件 / 写回」留在 {@link SentryAmmoStonecutting#apply}，判断全部收在
 * {@link SentryAmmoStonecutting#plan} / {@code isDefaultGunPackAmmo} / {@code isAmmoCuttingRecipe} /
 * {@code stonecuttingId} / {@code ammoIdOf(CompoundTag)} 这些纯函数里。本类不引导
 * {@code Bootstrap}，直接用现场 30 条 {@code ammo_cutting} 配方的真实 ID 与真实 {@code AmmoId}
 * 覆盖它们（与 {@link RecipeEditRulesTest} 一样只依赖 {@code ResourceLocation} 与 Gson）。</p>
 *
 * <p>不在这里构造 {@code ItemStack}：{@code Items} / {@code DataComponents} 需要
 * {@code Bootstrap.bootStrap()}（会 {@code freeze()} 注册表），而本条的产物组件保真是靠
 * 「{@code getResultItem(...).copy()} 不重建裸栈」的代码形状 + 实机 {@code [配方] 弹药石切机镜像}
 * 日志与切石机界面确认。</p>
 */
class SentryAmmoStonecuttingTest {

    // —— 现场实际注入的 30 条 sentrymechanicalarm:ammo_cutting/*（TrainTripWorld/logs/latest.log:22277-22306） ——

    /** TaCZ 默认枪包 24 种：tacz/tacz_default_gun/data/tacz/index/ammo 下 24 个 json 的文件名。 */
    private static final List<String> DEFAULT_GUN_PACK_AMMO = List.of(
            "12g", "22wmr", "308", "30_06", "338", "357mag", "40mm", "45acp", "45_70", "46x30",
            "500mag", "50ae", "50bmg", "545x39", "556x45", "57x28", "58x42", "68x51fury",
            "762x25", "762x39", "762x54", "792x57", "9mm", "rpg_rocket");

    /** 追加枪包 Create Armorer v1.2.0.1 的 6 种：data/create_armorer/index/ammo 下 6 个 json。 */
    private static final List<String> CREATE_ARMORER_AMMO = List.of(
            "40mmhe", "gas_pistol_ammo", "gernade", "melee_weapon", "rbapb", "slap");

    /**
     * 核心口径：30 条来源里只有默认枪包（{@code tacz}）的 24 条进 pending，
     * {@code create_armorer} 的 6 条一条都不能镜像；生成 ID 是
     * {@code dimblend_craft:ammo_stonecutting/<弹药 path>}。
     */
    @Test
    void mirrorsOnlyTheDefaultGunPackAndKeepsTheAmmoPathAsSuffix() {
        Plan plan = SentryAmmoStonecutting.plan(fieldSources(), Set.of());

        assertEquals(24, plan.pending().size(), "需求 23：只镜像默认枪包的 24 种，不能把 create_armorer 也带上");
        assertEquals(6, plan.foreign().size(), "6 条 create_armorer 必须全部被命名空间过滤掉");
        assertTrue(plan.taken().isEmpty(), "空表上不该有「已占用」跳过");

        List<String> expected = DEFAULT_GUN_PACK_AMMO.stream()
                .map(path -> "dimblend_craft:ammo_stonecutting/" + path)
                .toList();
        assertEquals(expected, plan.pending().stream()
                .map(source -> SentryAmmoStonecutting.stonecuttingId(source.cuttingId()).toString())
                .toList(), "生成 ID 必须是 dimblend_craft:ammo_stonecutting/<弹药 path>，顺序跟随来源");
        assertEquals(DEFAULT_GUN_PACK_AMMO, plan.pending().stream()
                .map(source -> source.cuttingId().getPath()
                        .substring(SentryAmmoStonecutting.SOURCE_PATH_PREFIX.length()))
                .toList(), "pending 里只能有默认枪包的 24 个弹药 path");
    }

    /**
     * 幂等：同一个 {@code RecipeManager} 上再跑一遍时，上一轮生成的 24 个 ID 已在表里，
     * 全部走「已占用」分支，pending 为空、返回 0 条新增。
     */
    @Test
    void secondRunOnTheSameManagerAddsNothing() {
        Plan first = SentryAmmoStonecutting.plan(fieldSources(), Set.of());
        Set<ResourceLocation> occupied = new LinkedHashSet<>();
        for (Source source : first.pending()) {
            occupied.add(SentryAmmoStonecutting.stonecuttingId(source.cuttingId()));
        }

        Plan second = SentryAmmoStonecutting.plan(fieldSources(), occupied);

        assertTrue(second.pending().isEmpty(), "重复调用不能重复追加（replaceRecipes 的 ImmutableMap 遇重复键会抛异常）");
        assertEquals(24, second.taken().size(), "这 24 条应当都被「已占用」拦下");
        assertEquals(6, second.foreign().size(), "非默认枪包仍按命名空间跳过，与轮次无关");
    }

    /** {@code AmmoId} 只按命名空间判定；缺失 / 无分隔符 / 空路径都算「不镜像」。 */
    @Test
    void ammoNamespaceGateRejectsEverythingButTacz() {
        for (String path : DEFAULT_GUN_PACK_AMMO) {
            assertTrue(SentryAmmoStonecutting.isDefaultGunPackAmmo("tacz:" + path),
                    "默认枪包 " + path + " 必须镜像");
        }
        for (String path : CREATE_ARMORER_AMMO) {
            assertFalse(SentryAmmoStonecutting.isDefaultGunPackAmmo("create_armorer:" + path),
                    "追加枪包 " + path + " 不能镜像");
        }
        assertFalse(SentryAmmoStonecutting.isDefaultGunPackAmmo("minecraft:arrow"));
        assertFalse(SentryAmmoStonecutting.isDefaultGunPackAmmo("taczs:9mm"));
        assertFalse(SentryAmmoStonecutting.isDefaultGunPackAmmo("tacz:"));
        assertFalse(SentryAmmoStonecutting.isDefaultGunPackAmmo(":9mm"));
        assertFalse(SentryAmmoStonecutting.isDefaultGunPackAmmo("9mm"));
        assertFalse(SentryAmmoStonecutting.isDefaultGunPackAmmo(null));
    }

    /** 来源判定只认 {@code sentrymechanicalarm:ammo_cutting/*}：assembly / pressing 与别的 namespace 都不算。 */
    @Test
    void onlySentryAmmoCuttingRecipesAreSources() {
        assertTrue(SentryAmmoStonecutting.isAmmoCuttingRecipe(id("sentrymechanicalarm:ammo_cutting/9mm")));
        assertFalse(SentryAmmoStonecutting.isAmmoCuttingRecipe(id("sentrymechanicalarm:ammo_assembly/9mm")));
        assertFalse(SentryAmmoStonecutting.isAmmoCuttingRecipe(id("sentrymechanicalarm:ammo_pressing/9mm")));
        assertFalse(SentryAmmoStonecutting.isAmmoCuttingRecipe(id("sentrymechanicalarm:ammo_cutting_extra/9mm")));
        assertFalse(SentryAmmoStonecutting.isAmmoCuttingRecipe(id("othermod:ammo_cutting/9mm")));
    }

    /** 生成 ID 取 cutting ID 的后缀；上游已把弹药 path 里的 {@code /} 换成 {@code _}，后缀直接可用。 */
    @Test
    void generatedIdKeepsTheCuttingPathSuffix() {
        assertEquals(id("dimblend_craft:ammo_stonecutting/9mm"),
                SentryAmmoStonecutting.stonecuttingId(id("sentrymechanicalarm:ammo_cutting/9mm")));
        assertEquals(id("dimblend_craft:ammo_stonecutting/30_06"),
                SentryAmmoStonecutting.stonecuttingId(id("sentrymechanicalarm:ammo_cutting/30_06")));
    }

    /**
     * 键名与格式取自反编译源码：{@code DynamicRecipeManager.java:108-114} 写
     * {@code tag.putString("AmmoId", ammoId.toString())}（同时写 {@code CopperSheets}/{@code GunpowderAdded}），
     * {@code UnfinishedAmmoItem.java:65-71} 用同一个键读回。格式是 {@code namespace:path} 的字符串。
     */
    @Test
    void ammoIdIsTheStringFieldOfSentryCustomData() {
        CompoundTag tag = new CompoundTag();
        tag.putString("AmmoId", "tacz:9mm");
        tag.putInt("CopperSheets", 0);
        tag.putBoolean("GunpowderAdded", false);

        assertEquals("tacz:9mm", SentryAmmoStonecutting.ammoIdOf(tag));

        CompoundTag empty = new CompoundTag();
        assertNull(SentryAmmoStonecutting.ammoIdOf(empty), "没有组件就不能镜像（不能按路径猜弹药类型）");
        assertNull(SentryAmmoStonecutting.ammoIdOf((CompoundTag) null));

        CompoundTag wrongType = new CompoundTag();
        wrongType.putInt("AmmoId", 7);
        assertNull(SentryAmmoStonecutting.ammoIdOf(wrongType), "AmmoId 必须是字符串（TAG_String）");

        CompoundTag blank = new CompoundTag();
        blank.putString("AmmoId", "");
        assertNull(SentryAmmoStonecutting.ammoIdOf(blank));
    }

    // —— helpers ——

    /** 现场 30 条来源：24 条 tacz + 6 条 create_armorer，ID 用上游注入出来的实际路径。 */
    private static List<Source> fieldSources() {
        List<Source> sources = new ArrayList<>(30);
        DEFAULT_GUN_PACK_AMMO.forEach(path -> sources.add(new Source(
                id("sentrymechanicalarm:ammo_cutting/" + path), "tacz:" + path)));
        CREATE_ARMORER_AMMO.forEach(path -> sources.add(new Source(
                id("sentrymechanicalarm:ammo_cutting/" + path), "create_armorer:" + path)));
        return sources;
    }

    private static ResourceLocation id(String value) {
        return ResourceLocation.parse(value);
    }
}
