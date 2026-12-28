package dimblend.mixin;

import dimblend.DimBlend;
import dimblend.server.DedicatedServerEmptyPause;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.network.protocol.status.ServerStatus;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hooks {@link MinecraftServer#isPaused()} and {@link MinecraftServer#tickServer(BooleanSupplier)}
 * on dedicated servers to pause all world/level/Sable ticks when no players are online, while
 * keeping network logins, console input, server status pings, RCON, and watchdogs alive.
 * Applied only on {@code Dist.DEDICATED_SERVER}; {@code GameTestServer} is filtered out at runtime
 * via {@code instanceof DedicatedServer}.
 */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerEmptyPauseMixin {
    @Shadow
    private long lastServerStatus;

    @Shadow
    private ServerStatus status;

    @Shadow
    @Final
    private List<Runnable> tickables;

    @Shadow
    private ServerStatus buildServerStatus() {
        throw new AssertionError();
    }

    @Shadow
    private void resetStatusCache(ServerStatus status) {
        throw new AssertionError();
    }

    @Inject(method = "isPaused()Z", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$isPaused(CallbackInfoReturnable<Boolean> cir) {
        MinecraftServer self = (MinecraftServer) (Object) this;
        if (DimBlend.emptyPause().isPaused(self)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(
            method = "tickServer(Ljava/util/function/BooleanSupplier;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1)
    private void dimblend$tickServerEmptyPause(BooleanSupplier hasTimeLeft, CallbackInfo ci) {
        MinecraftServer self = (MinecraftServer) (Object) this;
        boolean cancelTick = DimBlend.emptyPause().onTickServerHead(
                self,
                this::dimblend$refreshStatus,
                this::dimblend$refreshStatusIfExpired,
                this::dimblend$runTickables);
        if (cancelTick) {
            ci.cancel();
        }
    }

    @Unique
    private void dimblend$refreshStatus(long nowNanos) {
        this.lastServerStatus = nowNanos;
        this.status = this.buildServerStatus();
        this.resetStatusCache(this.status);
    }

    @Unique
    private void dimblend$refreshStatusIfExpired(long nowNanos) {
        if (nowNanos - this.lastServerStatus >= DedicatedServerEmptyPause.STATUS_EXPIRE_NANOS) {
            this.dimblend$refreshStatus(nowNanos);
        }
    }

    @Unique
    private void dimblend$runTickables() {
        for (int i = 0; i < this.tickables.size(); i++) {
            this.tickables.get(i).run();
        }
    }
}
