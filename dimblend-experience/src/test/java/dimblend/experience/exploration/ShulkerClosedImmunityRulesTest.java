package dimblend.experience.exploration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class ShulkerClosedImmunityRulesTest {
    @Test
    void onlyVoidAndGenericKillBypassImmunity() {
        assertTrue(ShulkerClosedImmunityRules.bypassesClosedImmunity(ResourceLocation.parse("minecraft:out_of_world")));
        assertTrue(ShulkerClosedImmunityRules.bypassesClosedImmunity(ResourceLocation.parse("minecraft:generic_kill")));
    }

    @Test
    void bulletsAndOtherDamageAreBlocked() {
        for (String id : new String[] {
                "tacz:bullet", "tacz:bullet_ignore_armor", "tacz:bullet_void", "tacz:bullet_void_ignore_armor",
                "kaleidoscope_grilling:ordinary_skewer", "minecraft:arrow", "minecraft:player_attack",
                "minecraft:explosion", "minecraft:on_fire", "minecraft:magic", "minecraft:fell_out_of_world"
        }) {
            assertFalse(ShulkerClosedImmunityRules.bypassesClosedImmunity(ResourceLocation.parse(id)), id);
        }
        assertFalse(ShulkerClosedImmunityRules.bypassesClosedImmunity(null));
    }

    @Test
    void closureRequiresBothTheTargetAndAnimationToBeShut() {
        assertTrue(ShulkerClosedImmunityRules.isFullyShut(0, 0.0F));
        assertFalse(ShulkerClosedImmunityRules.isFullyShut(0, 0.05F));
        assertFalse(ShulkerClosedImmunityRules.isFullyShut(30, 0.0F));
    }

    @Test
    void closedSoundPlaysAtMostOncePerTick() {
        assertTrue(ShulkerClosedImmunityRules.shouldPlayClosedSound(0L, Long.MIN_VALUE));
        assertFalse(ShulkerClosedImmunityRules.shouldPlayClosedSound(42L, 42L));
        assertTrue(ShulkerClosedImmunityRules.shouldPlayClosedSound(43L, 42L));
    }
}
