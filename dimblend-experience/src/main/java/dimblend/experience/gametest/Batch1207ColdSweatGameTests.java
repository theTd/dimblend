package dimblend.experience.gametest;

import com.momosoftworks.coldsweat.api.registry.BlockTempRegistry;
import com.momosoftworks.coldsweat.api.temperature.block_temp.BlockTemp;
import com.momosoftworks.coldsweat.config.ConfigSettings;
import dimblend.experience.DimBlend;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@PrefixGameTestTemplate(false)
public final class Batch1207ColdSweatGameTests {
    @GameTest(template = "empty", templateNamespace = "dimblend_experience", timeoutTicks = 100,
            batch = "batch_1207")
    public static void fragileIceHasColdSweatCoolingAndFuels(GameTestHelper helper) {
        ResourceLocation iceId = ResourceLocation.parse("dimblend_blocks:fragile_ice");
        var ice = BuiltInRegistries.BLOCK.getOptional(iceId).orElseThrow();
        var state = ice.defaultBlockState();
        var stack = new ItemStack(ice);

        helper.assertTrue(ConfigSettings.USE_CUSTOM_ICE_DROPS.get(), "fixture must load Custom Ice Drops = true");
        BlockTemp temp = BlockTempRegistry.getBlockTempsFor(state).iterator().next();
        double cooling = temp.getTemperature(helper.getLevel(), null, state, helper.absolutePos(BlockPos.ZERO), 0);
        helper.assertTrue(Math.abs(cooling - (-10.0 / 45.0)) < 1e-9 && temp.range() == 4,
                "fragile ice must register a -10 F, range-4 BlockTemp ahead of the ice tag default");
        helper.assertTrue(ConfigSettings.ICEBOX_FUEL.get().get(stack.getItem()).stream()
                        .anyMatch(fuel -> fuel.test(stack) && fuel.fuel(stack) == 250),
                "fragile ice must register 250 ticks of Icebox fuel");
        helper.assertTrue(ConfigSettings.HEARTH_FUEL.get().get(stack.getItem()).stream()
                        .anyMatch(fuel -> fuel.test(stack) && fuel.fuel(stack) == -250),
                "fragile ice must register -250 ticks of Hearth fuel");
        DimBlend.LOGGER.info("Cold Sweat GameTest: Custom Ice Drops = true, fragile ice BlockTemp = -10 F "
                + "(range 4), Icebox fuel = 250, Hearth fuel = -250");
        helper.succeed();
    }

    private Batch1207ColdSweatGameTests() {
    }
}
