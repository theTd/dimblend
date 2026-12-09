package dimblend.experience.mixin.compat.water;

import com.simibubi.create.content.fluids.PipeConnection;
import dimblend.experience.compat.water.PipeSourceWaterStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = PipeConnection.class, remap = false)
public abstract class PipeSourceWaterMixin implements PipeSourceWaterStatus {

    @Shadow
    private boolean hasOpenEnd() {
        throw new AssertionError();
    }

    @Override
    public boolean dimblend$isOpenWaterSource() {
        return hasOpenEnd();
    }
}
