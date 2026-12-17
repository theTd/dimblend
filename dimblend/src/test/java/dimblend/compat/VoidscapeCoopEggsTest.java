package dimblend.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.Test;

/**
 * Voidscape 鸡窝产蛋池的纯函数契约（不 bootstrap 物品注册表，全部用字符串 id 走泛型版）。
 */
class VoidscapeCoopEggsTest {

    private static final String DRAGON_EGG = "minecraft:dragon_egg";
    private static final String EGG = "minecraft:egg";
    private static final String TURTLE_EGG = "minecraft:turtle_egg";
    private static final String SNIFFER_EGG = "minecraft:sniffer_egg";
    private static final String DRAGON_EGG_LIQUID = "kaleidoscope_end:dragon_egg_liquid";
    private static final String OTHER_MOD_EGG = "somemod:strange_egg";

    @Test
    void dragonEggIsAlwaysExcludedEvenWhenTheTagContainsIt() {
        List<String> pool = VoidscapeCoopEggs.buildPool(
                List.of(DRAGON_EGG, EGG, TURTLE_EGG), null, DRAGON_EGG, EGG, id -> id);
        assertFalse(pool.contains(DRAGON_EGG), "龙蛋本体绝不能进产蛋池");
        assertEquals(List.of(EGG, TURTLE_EGG), pool);
    }

    @Test
    void dragonEggLiquidIsIncludedEvenThoughItIsNotInTheTag() {
        List<String> pool = VoidscapeCoopEggs.buildPool(
                List.of(EGG), DRAGON_EGG_LIQUID, DRAGON_EGG, EGG, id -> id);
        assertTrue(pool.contains(DRAGON_EGG_LIQUID), "森罗末地的龙蛋液必须并入产蛋池");
        assertEquals(List.of(DRAGON_EGG_LIQUID, EGG), pool, "按 id 字典序确定");
    }

    @Test
    void poolIsDeduplicatedAndSortedById() {
        List<String> pool = VoidscapeCoopEggs.buildPool(
                List.of(OTHER_MOD_EGG, SNIFFER_EGG, EGG, EGG, OTHER_MOD_EGG, TURTLE_EGG),
                EGG, DRAGON_EGG, EGG, id -> id);
        assertEquals(List.of(EGG, SNIFFER_EGG, TURTLE_EGG, OTHER_MOD_EGG), pool,
                "重复项只留一份，输出按 id 字典序");
        assertEquals(pool.size(), pool.stream().distinct().count(), "池子里不允许有重复条目");
    }

    @Test
    void emptyTagFallsBackToTheEgg() {
        List<String> pool = VoidscapeCoopEggs.buildPool(
                List.of(), null, DRAGON_EGG, EGG, id -> id);
        assertEquals(List.of(EGG), pool, "标签为空时回退到 minecraft:egg，保证池子非空");
    }

    @Test
    void tagWithOnlyTheExcludedDragonEggAlsoFallsBack() {
        List<String> pool = VoidscapeCoopEggs.buildPool(
                List.of(DRAGON_EGG), null, DRAGON_EGG, EGG, id -> id);
        assertEquals(List.of(EGG), pool, "唯一入池项被排除后同样回退");
    }

    @Test
    void pickingIsUniformAcrossTheWholePool() {
        List<String> pool = List.of(EGG, TURTLE_EGG, SNIFFER_EGG, OTHER_MOD_EGG, DRAGON_EGG_LIQUID);
        RandomSource random = RandomSource.create(20261217L);
        int[] counts = new int[pool.size()];
        int draws = 10_000;
        for (int i = 0; i < draws; i++) {
            String picked = VoidscapeCoopEggs.pickFrom(pool, EGG, random);
            int index = pool.indexOf(picked);
            assertTrue(index >= 0, "抽到的必须在池子里：" + picked);
            assertFalse(DRAGON_EGG.equals(picked), "永远抽不到龙蛋");
            counts[index]++;
        }
        int expected = draws / pool.size();
        for (int i = 0; i < pool.size(); i++) {
            assertTrue(Math.abs(counts[i] - expected) <= expected / 4,
                    pool.get(i) + " 的抽取次数应接近均匀分布的 " + expected + "，实际 " + counts[i]);
            assertTrue(counts[i] > 0, pool.get(i) + " 一次都没抽到，说明不是全池均匀");
        }
    }

    @Test
    void emptyPoolPickingReturnsTheFallback() {
        assertEquals(EGG, VoidscapeCoopEggs.pickFrom(List.of(), EGG, RandomSource.create(1L)));
    }
}