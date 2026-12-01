package dimblend.experience.exploration;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageTypes;

public final class ShulkerClosedImmunityRules {
    private ShulkerClosedImmunityRules() {}

    public static boolean isFullyShut(int rawPeekAmount, float currentPeekAmount) {
        return rawPeekAmount == 0 && currentPeekAmount <= 0.0F;
    }

    public static boolean bypassesClosedImmunity(ResourceLocation damageTypeId) {
        return DamageTypes.FELL_OUT_OF_WORLD.location().equals(damageTypeId)
                || DamageTypes.GENERIC_KILL.location().equals(damageTypeId);
    }

    public static boolean shouldPlayClosedSound(long currentGameTime, long lastPlayedTick) {
        return currentGameTime != lastPlayedTick;
    }
}
