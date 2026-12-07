package dimblend.experience.compat.dirtywater;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.dirtywater.BrewingWaterPurity.State;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

/**
 * 药水/灌瓶窗口的水质三态纯函数单测。
 *
 * <p>钉死用户口径：显式 0 拒、显式 1/2/3 收、无 Purity 键是 untagged（既不是 0 也不是非法）、
 * 类型错或越界拒绝且<b>绝不 clamp</b>。这里只构造 {@link CompoundTag}，不碰注册表/YAT，能在
 * 纯 JUnit 里跑。</p>
 */
class BrewingWaterPurityTest {

    @Test
    void absentCustomDataIsUntagged() {
        assertEquals(State.UNTAGGED, BrewingWaterPurity.classifyTag(null));
        assertEquals(State.UNTAGGED, BrewingWaterPurity.classifyTag(new CompoundTag()));
        CompoundTag unrelated = new CompoundTag();
        unrelated.putString("Potion", "minecraft:water");
        assertEquals(State.UNTAGGED, BrewingWaterPurity.classifyTag(unrelated));
    }

    @Test
    void explicitZeroIsDirty() {
        assertEquals(State.DIRTY, BrewingWaterPurity.classifyTag(purity(0)));
        assertEquals(State.DIRTY, BrewingWaterPurity.classifyExplicitPurity(0));
        assertTrue(BrewingWaterPurity.rejectsBrewing(State.DIRTY));
        assertFalse(BrewingWaterPurity.allowsBrewing(State.DIRTY));
    }

    @Test
    void explicitOneToThreeIsValid() {
        for (int purity = 1; purity <= 3; purity++) {
            assertEquals(State.VALID, BrewingWaterPurity.classifyTag(purity(purity)), "purity " + purity);
            assertTrue(BrewingWaterPurity.allowsBrewing(State.VALID));
            assertFalse(BrewingWaterPurity.rejectsBrewing(State.VALID));
        }
    }

    @Test
    void outOfRangeIsInvalidAndNeverClamped() {
        for (int purity : new int[] { -5, -1, 4, 9, Integer.MAX_VALUE, Integer.MIN_VALUE }) {
            assertEquals(State.INVALID, BrewingWaterPurity.classifyTag(purity(purity)), "purity " + purity);
            assertEquals(State.INVALID, BrewingWaterPurity.classifyExplicitPurity(purity), "purity " + purity);
        }
        assertTrue(BrewingWaterPurity.rejectsBrewing(State.INVALID));
    }

    @Test
    void nonIntegerTypesAreInvalid() {
        CompoundTag text = new CompoundTag();
        text.putString(BrewingWaterPurity.PURITY_KEY, "2");
        assertEquals(State.INVALID, BrewingWaterPurity.classifyTag(text));

        CompoundTag floating = new CompoundTag();
        floating.putDouble(BrewingWaterPurity.PURITY_KEY, 2.0D);
        assertEquals(State.INVALID, BrewingWaterPurity.classifyTag(floating));

        CompoundTag nested = new CompoundTag();
        nested.put(BrewingWaterPurity.PURITY_KEY, new CompoundTag());
        assertEquals(State.INVALID, BrewingWaterPurity.classifyTag(nested));
    }

    @Test
    void integralNumericWidthsStayValid() {
        CompoundTag byteTag = new CompoundTag();
        byteTag.putByte(BrewingWaterPurity.PURITY_KEY, (byte) 3);
        assertEquals(State.VALID, BrewingWaterPurity.classifyTag(byteTag));

        CompoundTag longTag = new CompoundTag();
        longTag.putLong(BrewingWaterPurity.PURITY_KEY, 1L);
        assertEquals(State.VALID, BrewingWaterPurity.classifyTag(longTag));
    }

    @Test
    void untaggedIsTheOnlyOtherAcceptedWindowState() {
        assertTrue(BrewingWaterPurity.allowsBrewing(State.UNTAGGED));
        assertFalse(BrewingWaterPurity.rejectsBrewing(State.UNTAGGED));
        // 非水不进入本类判定，两个窗口都不视为"拒收"。
        assertFalse(BrewingWaterPurity.rejectsBrewing(State.NOT_WATER));
        assertFalse(BrewingWaterPurity.allowsBrewing(State.NOT_WATER));
    }

    private static CompoundTag purity(int value) {
        CompoundTag tag = new CompoundTag();
        tag.putInt(BrewingWaterPurity.PURITY_KEY, value);
        return tag;
    }
}
