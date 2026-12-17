package dimblend.compat;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeMap;
import java.util.function.Function;
import javax.annotation.Nullable;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Voidscape 鸡窝（{@code voidscape:machine_coop}）的产蛋池：原版 {@code tick} 在产蛋时写死
 * {@code new ItemStack(Items.EGG)}，这里换成从「所有蛋类」里等概率随机挑一件。
 *
 * <p><b>池子口径</b>（按 id 字典序确定，去重，不缓存）：</p>
 * <ul>
 *   <li>{@code #c:eggs} 物品标签里的全部蛋（{@code minecraft:egg}、海龟蛋、嗅探兽蛋、模组蛋……）；</li>
 *   <li>额外加入 {@code kaleidoscope_end:dragon_egg_liquid}（森罗末地联动物品，不在标签里）；</li>
 *   <li><b>永远排除 {@code minecraft:dragon_egg}</b>——龙蛋不是普通蛋，不允许鸡窝产出；</li>
 *   <li>标签为空（数据包被改坏/尚未同步）时回退到 {@code minecraft:egg}，保证池子非空；</li>
 *   <li>池子每次产蛋时现算：{@code /reload} 之后标签变化立即生效。</li>
 * </ul>
 *
 * <p>逻辑放这里而不是 mixin 里：AGENTS.md 要求 {@code dimblend.mixin.*} 只放 mixin 类；
 * 池子构建与抽取是纯数据函数，单测直接钉「排除龙蛋、纳入龙蛋液、去重、空标签回退、等概率」。</p>
 */
public final class VoidscapeCoopEggs {

    /** {@code #c:eggs}：跨 mod 的蛋类物品标签（NeoForge 常见标签）。 */
    public static final ResourceLocation EGGS_TAG_ID = ResourceLocation.fromNamespaceAndPath("c", "eggs");

    public static final TagKey<Item> EGGS_TAG = TagKey.create(Registries.ITEM, EGGS_TAG_ID);

    /** 森罗末地（kaleidoscope_end）的龙蛋液，作为可产出的额外蛋类。 */
    public static final ResourceLocation DRAGON_EGG_LIQUID_ID =
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_end", "dragon_egg_liquid");

    /** 允许放入鸡窝、也会被随机产出的池子（当前注册表与数据包状态）。 */
    public static List<Item> pool() {
        List<Item> tagEggs = new ArrayList<>();
        for (Holder<Item> holder : BuiltInRegistries.ITEM.getTagOrEmpty(EGGS_TAG)) {
            tagEggs.add(holder.value());
        }
        Item dragonEggLiquid = BuiltInRegistries.ITEM.getOptional(DRAGON_EGG_LIQUID_ID).orElse(null);
        return buildPool(tagEggs, dragonEggLiquid, Items.DRAGON_EGG, Items.EGG, VoidscapeCoopEggs::itemId);
    }

    /** 池子构建（物品版）：见 {@link #buildPool(Collection, Object, Object, Object, Function)}。 */
    public static List<Item> buildPool(
            Collection<Item> tagEggs,
            @Nullable Item dragonEggLiquid,
            @Nullable Item excludedDragonEgg,
            @Nullable Item fallbackEgg) {
        return buildPool(tagEggs, dragonEggLiquid, excludedDragonEgg, fallbackEgg, VoidscapeCoopEggs::itemId);
    }

    /**
     * 纯函数版池子构建：去重（按 id）、按 id 字典序排序、排除 {@code excluded}；
     * {@code extraIncluded}（龙蛋液）即使在标签外也会并入；过滤后为空时回退到 {@code fallback}。
     * 泛型 + {@code idOf} 让单测不必 bootstrap 物品注册表。
     */
    static <T> List<T> buildPool(
            Collection<T> tagEggs,
            @Nullable T extraIncluded,
            @Nullable T excluded,
            @Nullable T fallback,
            Function<T, String> idOf) {
        TreeMap<String, T> byId = new TreeMap<>();
        if (tagEggs != null) {
            for (T egg : tagEggs) {
                if (egg == null || egg.equals(excluded)) {
                    continue;
                }
                byId.put(idOf.apply(egg), egg);
            }
        }
        if (extraIncluded != null && !extraIncluded.equals(excluded)) {
            byId.put(idOf.apply(extraIncluded), extraIncluded);
        }
        if (byId.isEmpty() && fallback != null && !fallback.equals(excluded)) {
            byId.put(idOf.apply(fallback), fallback);
        }
        return List.copyOf(byId.values());
    }

    /**
     * 鸡窝槽位是否接受这件物品：只收池内的蛋，永不接受龙蛋本体。
     * {@code Items.EGG} 恒为接受（标签缺失时的兜底）。
     */
    public static boolean isPoolEgg(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        Item item = stack.getItem();
        if (item == Items.DRAGON_EGG) {
            return false;
        }
        return item == Items.EGG || pool().contains(item);
    }

    /** 产蛋时等概率挑一件。池子为空（理论上不会发生）时回退到鸡蛋。 */
    public static Item pick(RandomSource random) {
        return pickFrom(pool(), Items.EGG, random);
    }

    /** 等概率抽取（纯函数版）。 */
    static <T> T pickFrom(List<T> pool, T fallback, RandomSource random) {
        if (pool == null || pool.isEmpty()) {
            return fallback;
        }
        return pool.get(random.nextInt(pool.size()));
    }

    private static String itemId(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    private VoidscapeCoopEggs() {
    }
}