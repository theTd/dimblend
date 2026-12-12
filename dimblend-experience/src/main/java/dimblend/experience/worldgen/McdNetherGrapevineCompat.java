package dimblend.experience.worldgen;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate;

/**
 * {@code mcd_d_nether} 的菌盖覆盖层与 {@code kaleidoscope_dim_wine} 葡萄藤扫描的兼容（FP1 §3）。
 *
 * <p>mcd 覆盖了 {@code minecraft:warped_fungus}：每顶诡异/绯红菌盖下方几乎每格都放
 * {@code mcd_d_nether:warped_wart_hanging} / {@code warped_wart_fluff} / {@code nether_wart_fluff}。
 * kaleidoscope 的 {@code environment_scan} 只把 air/lava/netherrack/nylium/glowstone 视为可穿透，
 * 扫描一进 hanging 就 break，绝大多数列根本到不了上方的 wart 方块 → 葡萄藤不生成。</p>
 *
 * <p>本类只放宽 <b>allowed_search_condition</b>：target 仍是 wart 方块，扫描的循环语义、origin
 * 位置和 {@code random_offset -1} 全部保持原版。放宽只在"上扫 + target 正是 wart 方块 +
 * mcd 的覆盖方块真的注册了"三条同时成立时发生；mcd 不在场时 {@code getOptional} 为空，
 * 返回 null，调用方保持原值——所以这个兼容在无 mcd 的 dev/GameTest 环境里是零行为变化。</p>
 *
 * <p>为什么不走 4 个 placed_feature JSON 覆盖：NeoForge 的 {@code RegistryDataLoader} 给每个
 * 注册表条目套了 {@code ConditionalOps}，条件是"整个条目跳过"而不是"回退到低优先级数据包"。
 * 一旦 {@code dimblend_experience} 的数据包赢得同路径覆盖、而条件因 mcd 缺席不成立，placed
 * feature 会直接缺失，kaleidoscope 的 biome modifier 引用它会硬失败；数据包之间谁赢又取决于
 * 模组加载顺序。代码侧一次性放宽没有这两个风险。</p>
 */
public final class McdNetherGrapevineCompat {

    private static final List<ResourceLocation> WARPED_COVER = List.of(
            ResourceLocation.fromNamespaceAndPath("mcd_d_nether", "warped_wart_hanging"),
            ResourceLocation.fromNamespaceAndPath("mcd_d_nether", "warped_wart_fluff"));
    private static final List<ResourceLocation> CRIMSON_COVER = List.of(
            ResourceLocation.fromNamespaceAndPath("mcd_d_nether", "nether_wart_fluff"));

    /** {@code MatchingBlocksPredicate#blocks}（类与字段都是包内私有，读一次缓存）。 */
    private static final Field MATCHING_BLOCKS = matchingBlocksField();

    /**
     * 需要放宽时返回"原 allowed ∪ mcd 覆盖方块"的新谓词；否则返回 null。
     *
     * <p>只处理 {@code direction_of_search = up} 且 target 是 {@code matching_blocks} 的扫描。
     * 目标用方块标签（{@code #...}）或组合谓词表达时保守返回 null——kaleidoscope 的 4 个
     * 葡萄藤 placed feature 都是单方块 {@code matching_blocks}。</p>
     */
    @Nullable
    public static BlockPredicate widenAllowedSearch(
            @Nullable Direction direction, @Nullable BlockPredicate target, @Nullable BlockPredicate allowed) {
        if (allowed == null || direction != Direction.UP) {
            return null;
        }
        HolderSet<Block> targets = matchingBlocks(target);
        if (targets == null) {
            return null;
        }
        List<Block> extra = new ArrayList<>(2);
        if (containsBlock(targets, Blocks.WARPED_WART_BLOCK)) {
            addRegistered(extra, WARPED_COVER);
        }
        if (containsBlock(targets, Blocks.NETHER_WART_BLOCK)) {
            addRegistered(extra, CRIMSON_COVER);
        }
        if (extra.isEmpty()) {
            return null;
        }
        return BlockPredicate.anyOf(allowed, BlockPredicate.matchesBlocks(extra));
    }

    @Nullable
    private static HolderSet<Block> matchingBlocks(@Nullable BlockPredicate predicate) {
        if (predicate == null || MATCHING_BLOCKS == null
                || !MATCHING_BLOCKS.getDeclaringClass().isInstance(predicate)) {
            return null;
        }
        try {
            return castBlocks(MATCHING_BLOCKS.get(predicate));
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    @Nullable
    private static HolderSet<Block> castBlocks(@Nullable Object value) {
        return value instanceof HolderSet<?> ? (HolderSet<Block>) value : null;
    }

    private static boolean containsBlock(HolderSet<Block> blocks, Block block) {
        for (Holder<Block> holder : blocks) {
            if (holder.value() == block) {
                return true;
            }
        }
        return false;
    }

    private static void addRegistered(List<Block> out, List<ResourceLocation> ids) {
        for (ResourceLocation id : ids) {
            BuiltInRegistries.BLOCK.getOptional(id).ifPresent(out::add);
        }
    }

    @Nullable
    private static Field matchingBlocksField() {
        try {
            Field field = Class.forName(
                            "net.minecraft.world.level.levelgen.blockpredicates.MatchingBlocksPredicate",
                            false, McdNetherGrapevineCompat.class.getClassLoader())
                    .getDeclaredField("blocks");
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            return null;
        }
    }

    private McdNetherGrapevineCompat() {
    }
}
