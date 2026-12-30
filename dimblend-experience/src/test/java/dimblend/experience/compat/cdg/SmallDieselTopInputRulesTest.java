package dimblend.experience.compat.cdg;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/** 小型柴油机顶部流体输入规则与流体连通器兼容（批次 1229 N2 / 批次 1230 修复）。 */
class SmallDieselTopInputRulesTest {

    @Test
    void onlyHorizontalEnginesAllowTopFluidInputAndHideBox() {
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            assertTrue(SmallDieselTopInputRules.allowsTopFluidInput(dir), "horizontal " + dir);
            assertTrue(SmallDieselTopInputRules.hidesRotationBox(dir, true), "hide box when connected " + dir);
            assertFalse(SmallDieselTopInputRules.hidesRotationBox(dir, false), "show box when disconnected " + dir);
        }
        assertFalse(SmallDieselTopInputRules.allowsTopFluidInput(Direction.UP));
        assertFalse(SmallDieselTopInputRules.allowsTopFluidInput(Direction.DOWN));
        assertFalse(SmallDieselTopInputRules.allowsTopFluidInput(null));
        assertFalse(SmallDieselTopInputRules.hidesRotationBox(Direction.UP, true));
    }

    @Test
    void verticalCommunicatingVesselIsRecognizedAsTopFluidSource() {
        ResourceLocation vessel = ResourceLocation.fromNamespaceAndPath("fluid", "communicating_vessel");
        ResourceLocation other = ResourceLocation.fromNamespaceAndPath("create", "fluid_pipe");

        assertTrue(SmallDieselTopInputRules.isVerticalCommunicatingVessel(vessel, Direction.Axis.Y),
                "竖直流体连通器应被识别为顶部流体源");
        assertFalse(SmallDieselTopInputRules.isVerticalCommunicatingVessel(vessel, Direction.Axis.X),
                "水平 X 轴流体连通器不从底面接入");
        assertFalse(SmallDieselTopInputRules.isVerticalCommunicatingVessel(vessel, Direction.Axis.Z),
                "水平 Z 轴流体连通器不从底面接入");
        assertFalse(SmallDieselTopInputRules.isVerticalCommunicatingVessel(vessel, null));
        assertFalse(SmallDieselTopInputRules.isVerticalCommunicatingVessel(other, Direction.Axis.Y));
        assertFalse(SmallDieselTopInputRules.isVerticalCommunicatingVessel(null, Direction.Axis.Y));
        assertFalse(SmallDieselTopInputRules.isVerticalCommunicatingVessel(null));
    }
}
