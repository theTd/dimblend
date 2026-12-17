package dimblend.experience.compat.cookery;

import dimblend.experience.compat.water.WaterFluids;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractCauldronBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/**
 * 热水壶 / 浑浊热水壶的物品形态。
 *
 * <p><b>右键行为：</b></p>
 * <ul>
 *   <li>潜行右键：交给 {@link BlockItem} 正常放置方块（不触发倒水）；</li>
 *   <li>普通右键炼药锅：走 {@link HotKettlePourRules#cauldronAcceptedMb} 折算（空锅 / 水瓶锅，按整档收水）；</li>
 *   <li>普通右键带 {@code Capabilities.FluidHandler.BLOCK} 的方块（储罐、盆、储水桶等）：
 *       {@code fill(SIMULATE)} 问目标愿意收多少 → {@link HotKettlePourRules#plan} 决策 →
 *       {@code fill(EXECUTE)} 真倒；</li>
 *   <li>其余情况（空气、普通方块、没有流体容量的方块）：{@code PASS}，不放置也不倒水（放置要潜行）。</li>
 * </ul>
 *
 * <p><b>倒完后的变化：</b>水里按 YAT 最高纯度（{@code Purity=3}，用 {@link WaterFluids#stamp} 打标）；
 * 手里这摞热水壶换回 {@code kaleidoscope_cookery:teapot}（Cookery 缺席时找不到茶壶物品，
 * 热水壶保持原样不吞物品）；浑浊热水壶额外在脚下掉 1 个泥土（{@code player.drop}，服务端执行）。</p>
 *
 * <p>Q9 开关在 {@link HotKettlePourRules.Options#DEFAULT}（{@code allowCauldron=true},
 * {@code requireAcceptedPositive=true}），要改口径只动那一个常量。类本身不引用 Cookery 的任何类型，
 * 茶壶物品按注册名从 {@code BuiltInRegistries.ITEM} 动态查。</p>
 */
public class HotKettleItem extends BlockItem {
    private final HotKettlePourRules.KettleKind kind;

    public HotKettleItem(Block block, Item.Properties properties, HotKettlePourRules.KettleKind kind) {
        super(block, properties);
        this.kind = kind;
    }

    public HotKettlePourRules.KettleKind kind() {
        return kind;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        // 潜行右键：放置方块（BlockItem 原逻辑），不倒水
        if (player.isSecondaryUseActive()) {
            return super.useOn(context);
        }
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof AbstractCauldronBlock) {
            return this.pourIntoCauldron(context, level, pos, state, player);
        }
        IFluidHandler handler = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, context.getClickedFace());
        if (handler == null) {
            return InteractionResult.PASS;
        }
        return this.pourIntoHandler(context, level, handler, player);
    }

    private InteractionResult pourIntoCauldron(UseOnContext context, Level level, BlockPos pos, BlockState state,
            Player player) {
        boolean waterCauldron = state.is(Blocks.WATER_CAULDRON);
        // 只有空锅和水瓶锅能倒；岩浆锅、细雪锅以及其它模组的炼药锅一律不倒
        if (!waterCauldron && !state.is(Blocks.CAULDRON)) {
            return InteractionResult.PASS;
        }
        int currentLevel = waterCauldron ? state.getValue(LayeredCauldronBlock.LEVEL) : 0;
        int acceptable = HotKettlePourRules.cauldronAcceptedMb(currentLevel, this.kind.capacityMb());
        HotKettlePourRules.PourPlan plan = HotKettlePourRules.plan(this.kind, true, acceptable,
                HotKettlePourRules.Options.DEFAULT);
        if (plan == null) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide()) {
            int levelsFilled = HotKettlePourRules.cauldronLevelsFilled(plan.acceptedMb());
            if (levelsFilled > 0) {
                int newLevel = Math.min(HotKettlePourRules.CAULDRON_MAX_LEVEL, currentLevel + levelsFilled);
                level.setBlockAndUpdate(pos, Blocks.WATER_CAULDRON.defaultBlockState()
                        .setValue(LayeredCauldronBlock.LEVEL, newLevel));
            }
            this.finishPour(context, level, pos, player, plan);
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    private InteractionResult pourIntoHandler(UseOnContext context, Level level, IFluidHandler handler, Player player) {
        int acceptable = handler.fill(purifiedWater(this.kind.capacityMb()), IFluidHandler.FluidAction.SIMULATE);
        HotKettlePourRules.PourPlan plan = HotKettlePourRules.plan(this.kind, false, acceptable,
                HotKettlePourRules.Options.DEFAULT);
        if (plan == null) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide()) {
            if (plan.acceptedMb() > 0) {
                handler.fill(purifiedWater(this.kind.capacityMb()), IFluidHandler.FluidAction.EXECUTE);
            }
            this.finishPour(context, level, context.getClickedPos(), player, plan);
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    /** 服务端：倒水声、浑浊壶掉泥土、手里换空茶壶。 */
    private void finishPour(UseOnContext context, Level level, BlockPos pos, Player player,
            HotKettlePourRules.PourPlan plan) {
        level.playSound(null, pos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 1.0F, 1.0F);
        if (plan.dirtDrops() > 0) {
            player.drop(new ItemStack(Items.DIRT, plan.dirtDrops()), false);
        }
        ItemStack teapot = HotKettleBlocks.teapotStack();
        if (!teapot.isEmpty()) {
            player.setItemInHand(context.getHand(), teapot);
        }
    }

    /** 一壶纯净水：水 + YAT {@code Purity=3}（{@link WaterFluids#stamp} 不引用 YAT 类型，缺席也能用）。 */
    public static FluidStack purifiedWater(int amountMb) {
        FluidStack water = new FluidStack(Fluids.WATER, amountMb);
        WaterFluids.stamp(water, HotKettlePourRules.PURIFIED_WATER_PURITY);
        return water;
    }
}