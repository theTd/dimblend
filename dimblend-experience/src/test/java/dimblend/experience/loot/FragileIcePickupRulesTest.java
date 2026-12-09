package dimblend.experience.loot;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** {@link FragileIcePickupRules} 的纯单测：生存/创造、精确冰/浮冰/蓝冰/脆冰、脆冰未注册三组边界。 */
class FragileIcePickupRulesTest {

    @Test
    void survivalConvertsOnlyExactNaturalIce() {
        assertTrue(FragileIcePickupRules.shouldConvert(FragileIceLootRules.NATURAL_ICE_ID, true, false),
                "survival players must receive fragile ice instead of natural ice");
        assertFalse(FragileIcePickupRules.shouldConvert("minecraft:packed_ice", true, false),
                "packed ice must never be converted");
        assertFalse(FragileIcePickupRules.shouldConvert("minecraft:blue_ice", true, false),
                "blue ice must never be converted");
        assertFalse(FragileIcePickupRules.shouldConvert(FragileIceLootRules.FRAGILE_ICE_ID, true, false),
                "fragile ice must not be converted into itself");
    }

    @Test
    void creativePlayersKeepNaturalIce() {
        assertFalse(FragileIcePickupRules.shouldConvert(FragileIceLootRules.NATURAL_ICE_ID, true, true),
                "creative players must keep natural ice");
        assertFalse(FragileIcePickupRules.shouldConvert("minecraft:packed_ice", true, true),
                "creative players must keep packed ice");
    }

    @Test
    void missingFragileIceRegistryIsSafeNoOp() {
        assertFalse(FragileIcePickupRules.shouldConvert(FragileIceLootRules.NATURAL_ICE_ID, false, false),
                "a server without dimblend_blocks must keep the original ice item");
        assertFalse(FragileIcePickupRules.shouldConvert(FragileIceLootRules.NATURAL_ICE_ID, false, true),
                "creative players must keep natural ice even without dimblend_blocks");
    }
}
