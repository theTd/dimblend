package dimblend.experience.compat.cdg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LighterAutoExtinguishRulesTest {

    @Test
    void burnDurationIsTwoMinutesInTicks() {
        assertEquals(2400L, LighterAutoExtinguishRules.BURN_DURATION_TICKS);
    }

    @Test
    void extinguishesExactlyAfterFortySeconds() {
        long ignitedAt = 1000L;
        assertFalse(LighterAutoExtinguishRules.isExpired(ignitedAt, ignitedAt), "just lit must not expire");
        assertFalse(LighterAutoExtinguishRules.isExpired(ignitedAt, ignitedAt + 2399L),
                "2399 ticks is still one tick short of two minutes");
        assertTrue(LighterAutoExtinguishRules.isExpired(ignitedAt, ignitedAt + 2400L),
                "2400 ticks is the exact expiry boundary");
        assertTrue(LighterAutoExtinguishRules.isExpired(ignitedAt, ignitedAt + 2401L),
                "already expired stays expired");
        assertTrue(LighterAutoExtinguishRules.isExpired(0L, 2400L), "works from a zero stamp");
    }

    @Test
    void clockGoingBackwardsIsNotExpiredAndResetsTheStamp() {
        long ignitedAt = 5000L;
        assertFalse(LighterAutoExtinguishRules.isExpired(ignitedAt, ignitedAt - 1L),
                "negative delta must never extinguish");
        assertFalse(LighterAutoExtinguishRules.isExpired(ignitedAt, 0L),
                "a stamp ahead of the world clock must not be treated as expired");
        assertTrue(LighterAutoExtinguishRules.shouldResetStamp(ignitedAt, ignitedAt - 1L),
                "stamp ahead of the clock is re-stamped");
        assertFalse(LighterAutoExtinguishRules.shouldResetStamp(ignitedAt, ignitedAt),
                "an equal timestamp keeps the original stamp");
        assertFalse(LighterAutoExtinguishRules.shouldResetStamp(ignitedAt, ignitedAt + 100L),
                "normal time progression keeps the original stamp");
    }
}