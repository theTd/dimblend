package dimblend.experience.mixin.compat.water;

import java.util.List;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.simibubi.create.content.fluids.hosePulley.HosePulleyBlockEntity;
import com.simibubi.create.content.fluids.hosePulley.HosePulleyFluidHandler;
import dev.minhnh.yetanotherthirst.core.purity.WaterPurity;
import dimblend.experience.compat.water.HoseWaterSource;
import dimblend.experience.compat.water.WaterFluids;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = HosePulleyBlockEntity.class, remap = false)
public abstract class HoseGogglesWaterMixin {

    @Shadow
    private HosePulleyFluidHandler handler;

    @Unique
    private int dimblend$observedPurity = -1;

    @Inject(method = "write", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$saveSourceData(CompoundTag tag, HolderLookup.Provider registries,
            boolean packet, CallbackInfo ci) {
        if (packet) {
            var drawn = handler.getFluidInTank(0);
            tag.putInt("DimBlendHoseSourcePurity", drawn.is(Fluids.WATER) ? WaterFluids.purity(drawn) : -1);
        } else if (handler instanceof HoseWaterSource source && source.dimblend$hasWorldWaterRemainder()) {
            tag.putBoolean("DimBlendHoseWorldWater", true);
        }
    }

    @Inject(method = "read", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$loadSourceData(CompoundTag tag, HolderLookup.Provider registries,
            boolean packet, CallbackInfo ci) {
        if (packet) {
            dimblend$observedPurity = tag.contains("DimBlendHoseSourcePurity") ? tag.getInt("DimBlendHoseSourcePurity") : -1;
        } else if (handler instanceof HoseWaterSource source) {
            source.dimblend$setWorldWaterRemainder(tag.getBoolean("DimBlendHoseWorldWater"));
        }
    }

    @ModifyReturnValue(method = "addToGoggleTooltip", at = @At("RETURN"), require = 1, allow = 1)
    private boolean dimblend$hosePurity(boolean shown, List<Component> tooltip, boolean sneaking) {
        if (dimblend$observedPurity >= 0) {
            tooltip.add(Component.literal("    ").append(WaterPurity.purityComponent(dimblend$observedPurity)));
            return true;
        }
        return shown;
    }
}
