package dimblend.mixin;

import dimblend.DimBlendRegistries;
import dimblend.coop.WarpGateReturnHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EndGatewayBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Turns wild end gateways in the rotating dimension into return-to-spawn gates.
 *
 * <p>A naturally generated {@code minecraft:end_gateway} in an End band carries an exit of
 * {@code (100, 50, 0)} with {@code exact=true} (vanilla {@code end_gateway_return}), so
 * untouched it teleports the player across the rotating dimension to whatever happens to be at
 * the origin band's {@code (100, 50, 0)} — possibly inside solid terrain. Both halves of the
 * vanilla chain are therefore rewritten:</p>
 * <ul>
 *   <li>{@code entityInside} no longer arms the vanilla portal at all. Instead it hands the
 *       contact to {@link WarpGateReturnHandler#onWildGatewayContact}, which routes a
 *       {@link net.minecraft.server.level.ServerPlayer} (walking, crawling or gliding — game
 *       mode and Sable sub-levels are ignored, because a wild gateway is pearl-only in
 *       practice and reaching one is a deliberate request) and an ender pearl thrown by a
 *       player in the same level into the shared {@code WarpGateReturnHandler} return path,
 *       discards an accepted pearl immediately and arms the gateway's own 40-tick cooldown.
 *       Vanilla then stays cancelled for every entity — mobs, items, cooling gateways and
 *       rejected pearls included — so the hardcoded exit can never run in this dimension.</li>
 *   <li>{@code getPortalDestination} still resolves to {@code null} as a second safety net for
 *       any entity that reached a portal process before this patch (or through another mod).</li>
 * </ul>
 *
 * <p>Native {@code minecraft:the_end} gateways are untouched: both injections return early
 * unless the level is {@code dimblend:rotating}.</p>
 */
@Mixin(EndGatewayBlock.class)
public abstract class EndGatewayBlockMixin {
    @Inject(method = "entityInside", at = @At("HEAD"), cancellable = true)
    private void dimblend$blockWildGatewayInRotating(
            BlockState state, Level level, BlockPos pos, Entity entity, CallbackInfo ci) {
        if (!level.isClientSide && level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)) {
            if (level instanceof ServerLevel serverLevel) {
                WarpGateReturnHandler.onWildGatewayContact(serverLevel, pos, state, entity);
            }
            // Always cancel, whatever the routing decided: vanilla's hardcoded
            // end_gateway_return must never run in dimblend:rotating.
            ci.cancel();
        }
    }

    @Inject(method = "getPortalDestination", at = @At("HEAD"), cancellable = true)
    private void dimblend$noWildGatewayDestinationInRotating(
            ServerLevel level, Entity entity, BlockPos pos, CallbackInfoReturnable<DimensionTransition> cir) {
        if (level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)) {
            cir.setReturnValue(null);
        }
    }
}
