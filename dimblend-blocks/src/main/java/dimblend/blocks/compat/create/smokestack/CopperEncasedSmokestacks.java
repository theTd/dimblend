package dimblend.blocks.compat.create.smokestack;

import com.simibubi.create.AllBlocks;

import dimblend.blocks.DimBlendBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.registries.DeferredBlock;

/**
 * 铜机壳烟囱的注册与右键套壳入口（仅在 {@code create} 在场时由 {@link DimBlendBlocks} 触发）。
 */
public final class CopperEncasedSmokestacks {

    public static final DeferredBlock<CopperEncasedSmokestackBlock> COPPER_ENCASED_SMOKESTACK =
            DimBlendBlocks.BLOCKS.register("copper_encased_smokestack",
                    () -> new CopperEncasedSmokestackBlock(BlockBehaviour.Properties.of()
                            .mapColor(MapColor.COLOR_ORANGE)
                            .sound(SoundType.COPPER)
                            .strength(2.0f, 10.0f)
                            .noOcclusion()));

    private CopperEncasedSmokestacks() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(CopperEncasedSmokestacks::onRightClickBlock);
    }

    public static boolean isCopperEncasedSmokestack(BlockState state) {
        return state != null && state.is(COPPER_ENCASED_SMOKESTACK.get());
    }

    private static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        if (player == null || player.isShiftKeyDown()) {
            return;
        }
        ItemStack held = event.getItemStack();
        if (held.isEmpty() || !AllBlocks.COPPER_CASING.isIn(held)) {
            return;
        }
        Level level = event.getLevel();
        BlockPos pos = event.getPos();
        BlockState target = level.getBlockState(pos);
        if (!CopperEncasedSmokestackBlock.COLD_SWEAT_SMOKESTACK_ID
                .equals(BuiltInRegistries.BLOCK.getKey(target.getBlock()))) {
            return;
        }
        String facingName = CopperEncasedSmokestackBlock.readPropertySerializedName(target, "facing");
        boolean cobblestoneEncased = CopperEncasedSmokestackBlock.readBooleanProperty(target, "encased");
        if (!CopperEncasedSmokestackRules.isBareSmokestack(facingName, cobblestoneEncased)) {
            return;
        }
        Direction facing = Direction.byName(facingName);
        if (facing == null) {
            return;
        }
        boolean end = CopperEncasedSmokestackBlock.readBooleanProperty(target, "end");
        boolean base = CopperEncasedSmokestackBlock.readBooleanProperty(target, "base");
        boolean waterlogged = CopperEncasedSmokestackBlock.readBooleanProperty(target, "waterlogged");

        if (!level.isClientSide) {
            BlockState encasedState = COPPER_ENCASED_SMOKESTACK.get().defaultBlockState()
                    .setValue(CopperEncasedSmokestackBlock.FACING, facing)
                    .setValue(CopperEncasedSmokestackBlock.END, end)
                    .setValue(CopperEncasedSmokestackBlock.BASE, base)
                    .setValue(CopperEncasedSmokestackBlock.WATERLOGGED, waterlogged);
            level.setBlock(pos, encasedState, Block.UPDATE_ALL);
            level.playSound(null, pos, AllBlocks.COPPER_CASING.getDefaultState().getSoundType().getPlaceSound(),
                    SoundSource.BLOCKS, 0.9f, 1.0f);
            if (CopperEncasedSmokestackRules.CONSUME_AND_DROP_CASING && !player.isCreative()) {
                held.shrink(1);
            }
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
    }
}
