package dimblend.experience.mixin.client;

import com.mojang.blaze3d.audio.Channel;
import org.lwjgl.openal.AL10;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Channel.class)
public abstract class TrainHornChannelGainMixin {

    @Shadow @Final
    private int source;

    @Unique
    private boolean dimblend$raisedMaxGain;

    @Inject(method = "setVolume(F)V", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$adjustMaxGain(float volume, CallbackInfo ci) {
        if (volume > 1.0F) {
            AL10.alSourcef(this.source, AL10.AL_MAX_GAIN, volume);
            this.dimblend$raisedMaxGain = true;
        } else if (this.dimblend$raisedMaxGain) {
            AL10.alSourcef(this.source, AL10.AL_MAX_GAIN, 1.0F);
            this.dimblend$raisedMaxGain = false;
        }
    }
}
