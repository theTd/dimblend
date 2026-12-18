package dimblend.mixin.twilight;

import dimblend.compat.MagicMapCharting;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import twilightforest.item.MagicMapItem;
import twilightforest.item.mapdata.TFMagicMapData;

/**
 * Replaces {@link MagicMapItem#update} on the server with {@link MagicMapCharting}.
 *
 * <p>The original loop samples the whole 262,144-biome area eagerly and only knows TF biome
 * colors; the replacement keeps TF's pixel-for-pixel terrain drawing and landmarks inside
 * Twilight columns, charts visited terrain (vanilla map algorithm on loaded chunks only) in
 * non-Twilight columns, and adds spyglass banners. The original guard is mirrored here: when
 * it would do nothing (client, wrong dimension, non-player viewer) the injection returns
 * without cancelling and TF's own no-op body runs.
 */
@Mixin(value = MagicMapItem.class, remap = false)
public abstract class MagicMapItemMixin {

    @Inject(method = "update", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$chartMagicMap(
            Level level, Entity viewer, MapItemSavedData data, CallbackInfo callback) {
        if (!(data instanceof TFMagicMapData magicData)
                || !(viewer instanceof Player player)
                || level.isClientSide
                || level.dimension() != magicData.dimension) {
            return;
        }
        MagicMapCharting.update(level, player, magicData);
        callback.cancel();
    }
}