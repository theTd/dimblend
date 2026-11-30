package dimblend.asyncsave.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dimblend.asyncsave.SaveMode;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;

/** Drain pending writes before a manual save, flush or shutdown and keep the whole call synchronous. */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerSaveMixin {
    @WrapMethod(method = {"saveEverything(ZZZ)Z", "saveAllChunks(ZZZ)Z"}, require = 2, allow = 2)
    private boolean dimblend_asyncsave$save(boolean suppressLog, boolean flush, boolean force,
            Operation<Boolean> original) {
        if (flush || force) {
            return SaveMode.runSync(() -> original.call(suppressLog, flush, force));
        }
        return original.call(suppressLog, flush, force);
    }

    @WrapMethod(method = "stopServer()V", require = 1, allow = 1)
    private void dimblend_asyncsave$stopServer(Operation<Void> original) {
        SaveMode.runSync(() -> {
            original.call();
        });
    }
}
