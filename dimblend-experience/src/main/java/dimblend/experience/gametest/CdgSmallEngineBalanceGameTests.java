package dimblend.experience.gametest;

import com.jesz.createdieselgenerators.CDGBlocks;
import com.jesz.createdieselgenerators.CDGRegistries;
import com.jesz.createdieselgenerators.content.diesel_engine.EngineTypes;
import com.jesz.createdieselgenerators.fuel_type.FuelType;
import com.jesz.createdieselgenerators.fuel_type.FuelType.PerEngineProperties;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * {@code CdgSmallEngineFuelTypeMixin} 运行时验证：FuelType 三个出口都返回折半值，另两台引擎不变。
 * 需要 {@code -PwithCdg}；不加 {@code @GameTestHolder}，只由 DimBlend 在 CDG 在场时注册。
 */
@PrefixGameTestTemplate(false)
public final class CdgSmallEngineBalanceGameTests {

    private static final BlockPos SMALL = new BlockPos(0, 1, 1);
    private static final BlockPos MODULAR = new BlockPos(2, 1, 1);

    private static final Map<String, PerEngineProperties> TARGETS = Map.of(
            "biodiesel", new PerEngineProperties(48.0F, 3072.0F, 0.025F),
            "diesel", new PerEngineProperties(48.0F, 4096.0F, 0.025F),
            "ethanol", new PerEngineProperties(48.0F, 1536.0F, 0.025F),
            "gasoline", new PerEngineProperties(48.0F, 3072.0F, 0.025F),
            "plantoil", new PerEngineProperties(37.0F, 1280.0F, 0.025F));

    private CdgSmallEngineBalanceGameTests() {
    }

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience", timeoutTicks = 40)
    public static void smallEngineRunsAtHalfOfOneModularEngine(GameTestHelper helper) {
        helper.setBlock(SMALL, CDGBlocks.DIESEL_ENGINE.get().defaultBlockState());
        helper.setBlock(MODULAR, CDGBlocks.MODULAR_DIESEL_ENGINE.get().defaultBlockState());
        var small = helper.getBlockEntity(SMALL);
        var modular = helper.getBlockEntity(MODULAR);
        var fuels = helper.getLevel().registryAccess().lookupOrThrow(CDGRegistries.FUEL_TYPE).listElements()
                .filter(fuel -> TARGETS.containsKey(fuel.key().location().getPath())).toList();
        helper.assertTrue(fuels.size() == TARGETS.size(), "expected all bundled fuels, got " + fuels);
        for (var holder : fuels) {
            String id = holder.key().location().getPath();
            FuelType fuel = holder.value();
            var target = TARGETS.get(id);
            expect(helper, id + " normal()", target, fuel.normal());
            expect(helper, id + " getGenerated(NORMAL)", target, fuel.getGenerated(EngineTypes.NORMAL));
            expect(helper, id + " getGenerated(small engine)", target, fuel.getGenerated(small));
            expect(helper, id + " getGenerated(MODULAR)", fuel.modular(), fuel.getGenerated(EngineTypes.MODULAR));
            expect(helper, id + " getGenerated(modular engine)", fuel.modular(), fuel.getGenerated(modular));
            expect(helper, id + " getGenerated(HUGE)", fuel.huge(), fuel.getGenerated(EngineTypes.HUGE));
            helper.assertTrue(fuel.modular().speed() == target.speed() * 2, id + " modular rating must not change");
            helper.assertTrue(fuel.isFlammable(), id + " must stay flammable");
        }
        helper.assertFalse(FuelType.EMPTY.isFlammable(), "the empty fuel must stay non-flammable");
        helper.succeed();
    }

    private static void expect(GameTestHelper helper, String what, PerEngineProperties expected,
            PerEngineProperties actual) {
        helper.assertTrue(expected.equals(actual), what + ": expected " + expected + ", got " + actual);
    }
}
