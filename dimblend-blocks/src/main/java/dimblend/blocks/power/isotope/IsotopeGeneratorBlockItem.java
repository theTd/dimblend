package dimblend.blocks.power.isotope;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 同位素发电机物品：负责整台 3×3×3 的放置与物品说明。
 *
 * <h2>放置流程（{@code useOn}）</h2>
 * <ol>
 *   <li>核心位置 = {@code clickedPos.relative(clickedFace, 2)}（整块贴在点击面外侧）；</li>
 *   <li>校验 27 格都在世界高度内且当前状态可替换（{@code canBeReplaced}）；不满足 →
 *       客户端画红框 {@code Outliner}（{@code AABB(core).inflate(1.0)} 包住 3×3×3）+ 红色 actionbar
 *       提示「空间不足，需要 3×3×3 空间」，两端 {@code InteractionResult.FAIL}；</li>
 *   <li>满足 → 服务端先放 26 个结构块（带 {@code PART}、{@code ACTIVE = false}、{@code UPDATE_ALL}），
 *       再放核心（{@code ACTIVE = false}，默认初始储能 0），播放 {@code SoundType.METAL.getPlaceSound()}；
 *       非创造模式 {@code stack.shrink(1)}。</li>
 * </ol>
 *
 * <h2>Tooltip</h2>
 * <p>决策 Q8 锁定的两行灰字说明（两条独立 {@code Component}，不用 {@code \n} 拼接）：
 * 第一行「使用极端环境发电」、第二行「但温和的环境会反而使其变得极端」（三语见 lang）。</p>
 */
public class IsotopeGeneratorBlockItem extends BlockItem {
    public static final String TOOLTIP_LINE_1 = "block.dimblend_blocks.isotope_generator.tooltip.1";
    public static final String TOOLTIP_LINE_2 = "block.dimblend_blocks.isotope_generator.tooltip.2";
    public static final String MESSAGE_NO_SPACE = "message.dimblend_blocks.isotope_generator.no_space";
    /** 需与 {@code data/sable/physics_block_properties/isotope_generator.json} 的 mass 保持一致。 */
    public static final double MASS_KPG = 16.0D;

    public IsotopeGeneratorBlockItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        BlockPos clickedPos = context.getClickedPos();
        Direction clickedFace = context.getClickedFace();
        BlockPos corePos = IsotopeGeneratorLayout.candidateCore(clickedPos, clickedFace);
        ItemStack stack = context.getItemInHand();

        boolean clear = IsotopeGeneratorLayout.isPlacementClear(corePos, level.getMinBuildHeight(),
                level.getMaxBuildHeight(), candidate -> level.getBlockState(candidate).canBeReplaced());
        if (!clear) {
            if (level.isClientSide) {
                showNoSpace(corePos, player);
            }
            return InteractionResult.FAIL;
        }

        if (level.isClientSide) {
            // 客户端只看红框/提示，不在本地改方块（由服务端权威放置后同步）。
            return InteractionResult.SUCCESS;
        }

        placeStructure(level, corePos);
        if (!player.isCreative()) {
            stack.shrink(1);
        }
        BlockState core = getBlock().defaultBlockState();
        level.playSound(null, corePos, core.getSoundType().getPlaceSound(),
                SoundSource.BLOCKS, 1.0F, 1.0F);
        return InteractionResult.SUCCESS;
    }

    /** 依次放 26 个结构块（自下而上 part 升序）再放核心；结构块先放保证核心 BE 首 tick 即可判定结构完整。 */
    public static void placeStructure(Level level, BlockPos corePos) {
        for (int part : IsotopeGeneratorLayout.structuralParts()) {
            BlockPos cell = IsotopeGeneratorLayout.cellPos(corePos, part);
            BlockState structural = IsotopeGenerators.ISOTOPE_GENERATOR_STRUCTURAL.get().defaultBlockState()
                    .setValue(IsotopeGeneratorStructuralBlock.PART, part)
                    .setValue(IsotopeGeneratorStructuralBlock.ACTIVE, Boolean.FALSE);
            level.setBlock(cell, structural, Block.UPDATE_ALL);
        }
        BlockState core = IsotopeGenerators.ISOTOPE_GENERATOR.get().defaultBlockState()
                .setValue(IsotopeGeneratorBlock.ACTIVE, Boolean.FALSE);
        level.setBlock(corePos, core, Block.UPDATE_ALL);
    }

    private static void showNoSpace(BlockPos corePos, Player player) {
        // 客户端反馈集中在 client 包；此处只在 level.isClientSide 分支触达，避免服务端加载客户端类。
        dimblend.blocks.power.client.isotope.IsotopeGeneratorClientFeedback.showNoSpace(corePos, player);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        tooltip.add(Component.translatable(TOOLTIP_LINE_1).withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable(TOOLTIP_LINE_2).withStyle(ChatFormatting.GRAY));
    }
}