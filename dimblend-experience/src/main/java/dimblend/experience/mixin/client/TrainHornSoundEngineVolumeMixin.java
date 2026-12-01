package dimblend.experience.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dimblend.experience.client.TrainHornSoundInstance;
import dimblend.experience.compat.create.HornPlaybackMath;
import javax.annotation.Nullable;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.sounds.SoundSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SoundEngine.class)
public abstract class TrainHornSoundEngineVolumeMixin {

    @Shadow
    private float getVolume(@Nullable SoundSource category) {
        throw new AssertionError();
    }

    @WrapOperation(method = "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/sounds/SoundEngine;calculateVolume(FLnet/minecraft/sounds/SoundSource;)F"),
            require = 1, allow = 1)
    private float dimblend$initialHornVolume(SoundEngine engine, float volumeMultiplier, SoundSource source,
            Operation<Float> original, @Local(argsOnly = true) SoundInstance sound) {
        if (sound instanceof TrainHornSoundInstance) {
            return HornPlaybackMath.engineVolume(volumeMultiplier, this.getVolume(source));
        }
        return original.call(engine, volumeMultiplier, source);
    }

    @Inject(method = "calculateVolume(Lnet/minecraft/client/resources/sounds/SoundInstance;)F",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$updatedHornVolume(SoundInstance sound, CallbackInfoReturnable<Float> cir) {
        if (sound instanceof TrainHornSoundInstance) {
            cir.setReturnValue(HornPlaybackMath.engineVolume(sound.getVolume(), this.getVolume(sound.getSource())));
        }
    }
}
