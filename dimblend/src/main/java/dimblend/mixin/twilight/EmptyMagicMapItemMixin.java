package dimblend.mixin.twilight;

import dimblend.compat.MagicMapChartingRules;
import net.minecraft.core.Holder;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import twilightforest.item.EmptyMagicMapItem;

/**
 * Lets an empty magic map be used in every dimension and every rotating band, not only inside
 * Twilight, and places the new map's center at the Sable-projected world position of the player.
 *
 * <p>TF gates {@code use} on the dimension type's {@code allows_magic_map_charting} tag. Every
 * location is either Twilight (native dimension already carries the tag) or non-Twilight (which
 * must also be allowed), so the check answers {@code true} unconditionally. Scale, canvas size
 * and {@code getMagicMapCenter} stay exactly as TF wrote them.
 */
@Mixin(value = EmptyMagicMapItem.class, remap = false)
public abstract class EmptyMagicMapItemMixin {

    @Redirect(
            method = "use",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/core/Holder;is(Lnet/minecraft/tags/TagKey;)Z",
                    remap = true
            ),
            require = 1,
            allow = 1
    )
    private boolean dimblend$allowMagicMapEverywhere(
            Holder<?> holder, TagKey<?> tag, Level level, Player player, InteractionHand hand) {
        return true;
    }

    @Redirect(
            method = "use",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;floor(D)I", ordinal = 0, remap = true),
            require = 1,
            allow = 1
    )
    private int dimblend$projectedCenterX(double value, Level level, Player player, InteractionHand hand) {
        Vec3 world = MagicMapChartingRules.projectedWorldPosition(level, player);
        return Mth.floor(world.x);
    }

    @Redirect(
            method = "use",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;floor(D)I", ordinal = 1, remap = true),
            require = 1,
            allow = 1
    )
    private int dimblend$projectedCenterZ(double value, Level level, Player player, InteractionHand hand) {
        Vec3 world = MagicMapChartingRules.projectedWorldPosition(level, player);
        return Mth.floor(world.z);
    }
}