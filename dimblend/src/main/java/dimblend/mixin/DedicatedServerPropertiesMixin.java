package dimblend.mixin;

import dimblend.server.EmptyPausePropertiesAccess;
import dimblend.server.EmptyServerPauseState;
import java.util.Properties;
import net.minecraft.server.dedicated.DedicatedServerProperties;
import net.minecraft.server.dedicated.Settings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Reads and persists the MC 1.21.2+ {@code pause-when-empty-seconds} property in
 * {@code server.properties} (default {@value EmptyServerPauseState#DEFAULT_PAUSE_SECONDS};
 * {@code <= 0} disables). Applied only on {@code Dist.DEDICATED_SERVER}.
 */
@Mixin(DedicatedServerProperties.class)
public abstract class DedicatedServerPropertiesMixin extends Settings<DedicatedServerProperties>
        implements EmptyPausePropertiesAccess {
    @Unique
    private int dimblend$pauseWhenEmptySeconds = EmptyServerPauseState.DEFAULT_PAUSE_SECONDS;

    protected DedicatedServerPropertiesMixin(Properties properties) {
        super(properties);
    }

    @Inject(method = "<init>(Ljava/util/Properties;)V", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$loadPauseWhenEmptySeconds(Properties properties, CallbackInfo ci) {
        this.dimblend$pauseWhenEmptySeconds = this.get(
                EmptyServerPauseState.PROPERTY_KEY,
                EmptyServerPauseState.DEFAULT_PAUSE_SECONDS);
    }

    @Override
    public int dimblend$pauseWhenEmptySeconds() {
        return this.dimblend$pauseWhenEmptySeconds;
    }
}
