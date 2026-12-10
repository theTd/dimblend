package dimblend.experience.compat.water;

import dimblend.experience.compat.dirtywater.DirtyWaterFeedback;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.common.util.FakePlayer;

public final class WaterItems {

    public static boolean dirty(ItemStack stack) {
        if (!stack.is(Items.WATER_BUCKET) && !(stack.is(Items.POTION)
                && stack.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY).is(Potions.WATER))) {
            return false;
        }
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).getUnsafe();
        return WaterRules.isDirtyContainer(true, tag.contains("Purity"), tag.getInt("Purity"));
    }

    public static void reject(Player player) {
        if (!player.hasInfiniteMaterials() && player instanceof ServerPlayer && !(player instanceof FakePlayer)) {
            DirtyWaterFeedback.notifyNow(player);
        }
    }

    private WaterItems() {
    }
}
