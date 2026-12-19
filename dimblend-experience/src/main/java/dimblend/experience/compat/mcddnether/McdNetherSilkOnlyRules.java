package dimblend.experience.compat.mcddnether;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceLocation;

/**
 * {@code mcd_d_nether}（1.3.3）装饰植物「仅精准采集掉落」的纯函数口径（批次 1220 R3-C）。
 *
 * <p>需求原话：「mcd_d_nether 其下的所有装饰植物 改为 只有精准采集破坏才掉落」。</p>
 *
 * <p><b>方块集合（默认 31 个，命名空间 {@code mcd_d_nether}）</b>：{@code factpack-r3.md} §C2 表 A 的
 * 28 个明确装饰植物 + 边界植物 3 个（{@code crimson_ivy} 结果态掉自身、双格疣盖
 * {@code moonlight_mould} / {@code midnight_mould} 的 {@code half=lower} 掉自身）。</p>
 *
 * <p><b>明确不改的</b>：{@code midnight_wart_block}（整块疣皮，类比原版 {@code warped_wart_block}）、
 * 建筑石/砖/柱/栅栏/锁链/尖刺、{@code ash}（雪片层）、{@code ashy_basalt}、{@code warped_trunk}、
 * 2 个盆栽 {@code potted_warped_blossom}/{@code potted_crimson_sprouts}、以及本来就没有掉落表的
 * {@code warping_vines}/{@code warping_vines_plant}/{@code warped_wart_hanging}。后续若玩家改口径，
 * 只改 {@link #SILK_ONLY_PLANTS} 或 {@link #SHEARS_ACCEPTED} 即可。</p>
 *
 * <p><b>工具口径</b>：只有物品上的 {@code minecraft:silk_touch} 附魔算「精准采集」；空手、无精准的
 * 任意工具、剪刀（默认 {@link #SHEARS_ACCEPTED} = false）、爆炸/活塞（工具为空）一律拦截。</p>
 */
public final class McdNetherSilkOnlyRules {

    public static final String NAMESPACE = "mcd_d_nether";

    /**
     * 剪刀是否等同于精准采集放行。默认 {@code false}：按玩家原话「只有精准采集破坏才掉落」，
     * 剪刀/空手/无精准工具一律不掉；保留此开关便于后续按决策切换。
     */
    public static final boolean SHEARS_ACCEPTED = false;

    /** 31 个仅精准采集才掉落的 {@code mcd_d_nether} 装饰植物（固定插入顺序，不可变）。 */
    public static final Set<ResourceLocation> SILK_ONLY_PLANTS = Collections.unmodifiableSet(buildPlants());

    private static Set<ResourceLocation> buildPlants() {
        Set<ResourceLocation> ids = new LinkedHashSet<>();
        // A. 明确装饰植物（28 个：单格花草/真菌/芽/刷状植物/双格茎，loot 表仅掉自身）
        add(ids,
                "warped_blossom",
                "crimson_sprouts",
                "warped_wart_fluff",
                "nether_wart_fluff",
                "warped_stalk",
                "crimson_stalk",
                "shy_succulent",
                "moonlight_mildew",
                "midnight_mildew",
                "fluorescent_flower",
                "fluorescent_flower_inv",
                "fluorescent_fig",
                "fluorescent_fungus",
                "feeler_flower",
                "frog_flower",
                "fungal_fern",
                "siphon_stalk",
                "nether_wall_flower",
                "bloodthorn_blossom",
                "gaseous_glob",
                "observer_orchids",
                "stoutshroom",
                "red_brush",
                "teal_brush",
                "sporangium",
                "tall_sporangium",
                "warped_filament",
                "crimson_filament");
        // B. 边界植物（3 个）：crimson_ivy（fruit=true 掉自身）、双格疣盖的底座（half=lower 掉自身）
        add(ids,
                "crimson_ivy",
                "moonlight_mould",
                "midnight_mould");
        return ids;
    }

    private static void add(Set<ResourceLocation> ids, String... paths) {
        for (String path : paths) {
            ids.add(ResourceLocation.fromNamespaceAndPath(NAMESPACE, path));
        }
    }

    /** 该方块 id 是否属于「仅精准采集掉落」的装饰植物集合。 */
    public static boolean isSilkOnlyPlant(@Nullable ResourceLocation blockId) {
        return blockId != null && SILK_ONLY_PLANTS.contains(blockId);
    }

    /**
     * 本次破坏是否应清空掉落：目标在集合内，且工具既没有精准采集、也不满足（默认关闭的）剪刀豁免。
     */
    public static boolean shouldSuppressDrops(@Nullable ResourceLocation blockId, boolean hasSilkTouch,
            boolean hasShears) {
        if (!isSilkOnlyPlant(blockId)) {
            return false;
        }
        if (hasSilkTouch) {
            return false;
        }
        return !(SHEARS_ACCEPTED && hasShears);
    }

    private McdNetherSilkOnlyRules() {
    }
}