package dimblend.experience.compat.cdg;

import com.simibubi.create.api.contraption.BlockMovementChecks;
import com.simibubi.create.api.contraption.BlockMovementChecks.CheckResult;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.level.BlockDropsEvent;

public final class PumpjackAnchorEvents {
    private static final ResourceLocation PUMPJACK_HOLE =
            ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "pumpjack_hole");
    private static final ResourceLocation COPPER_CASING =
            ResourceLocation.fromNamespaceAndPath("create", "copper_casing");

    public static void registerMovementCheck() {
        BlockMovementChecks.registerMovementAllowedCheck((state, level, pos) ->
                isPumpjackHole(state) && isAnchored(level.getBlockEntity(pos)) ? CheckResult.FAIL : CheckResult.PASS);
    }

    public static boolean isAnchored(BlockEntity blockEntity) {
        return blockEntity instanceof PumpjackHoleAccess hole && hole.dimblend$isAnchored();
    }

    public static boolean isPumpjackHole(BlockState state) {
        return PUMPJACK_HOLE.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }

    public static List<ItemStack> salvage() {
        return List.of(new ItemStack(BuiltInRegistries.ITEM.get(COPPER_CASING)), new ItemStack(Items.CHAIN, 2));
    }

    public static void onBlockDrops(BlockDropsEvent event) {
        if (!isPumpjackHole(event.getState()) || !isAnchored(event.getBlockEntity())) {
            return;
        }
        BlockPos pos = event.getPos();
        Vec3 center = Vec3.atCenterOf(pos);
        event.getDrops().clear();
        for (ItemStack stack : salvage()) {
            ItemEntity drop = new ItemEntity(event.getLevel(), center.x, center.y, center.z, stack);
            drop.setDefaultPickUpDelay();
            event.getDrops().add(drop);
        }
    }

    private PumpjackAnchorEvents() {
    }
}
