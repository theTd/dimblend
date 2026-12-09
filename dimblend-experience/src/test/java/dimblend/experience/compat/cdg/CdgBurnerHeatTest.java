package dimblend.experience.compat.cdg;

import static com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HeatLevel.FADING;
import static com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HeatLevel.KINDLED;
import static com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HeatLevel.NONE;
import static com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HeatLevel.SEETHING;
import static com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HeatLevel.SMOULDERING;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.jesz.createdieselgenerators.content.burner.BurnerBlockEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HeatLevel;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class CdgBurnerHeatTest {
    @BeforeAll
    static void bootstrapMinecraft() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void fullValveUsesCdgHeatTiersWithOrWithoutRedstone() {
        // The CDG tier method is independent of the block state and level.
        var burner = new BurnerBlockEntity(BlockEntityType.FURNACE, BlockPos.ZERO, Blocks.FURNACE.defaultBlockState());
        verify(burner, 0.49F, 0.98F, NONE);
        verify(burner, 0.5F, 1.0F, SMOULDERING); // Biodiesel and plant oil
        verify(burner, 0.6F, 1.2F, FADING);     // Diesel
        verify(burner, 0.7F, 1.4F, KINDLED);
        verify(burner, 0.9F, 1.8F, SEETHING);   // Ethanol
        verify(burner, 1.1F, 2.2F, SEETHING);   // Gasoline
    }

    @Test
    void redstoneCannotOpenAClosedOrPartiallyOpenValve() {
        assertEquals(0.0F, CdgBurnerHeat.effectiveValve(0.0F, 60.0F));
        assertEquals(0.25F, CdgBurnerHeat.effectiveValve(0.25F, 60.0F));
    }

    private static void verify(BurnerBlockEntity burner, float strength, float expectedHeat, HeatLevel tier) {
        float heat = CdgBurnerHeat.maxValveHeat(strength);
        assertEquals(expectedHeat, heat);
        assertEquals(tier, burner.calculateHeatLevel(heat));
        for (int power : new int[]{0, 1, 15}) {
            float effectiveValve = CdgBurnerHeat.effectiveValve(1.0F, power * 4.0F);
            assertEquals(heat, (effectiveValve + 1.0F) * strength);
        }
    }
}
