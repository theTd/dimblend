package dimblend.block;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class WarpGateBlockTest {
    /**
     * Same vanilla-block bootstrap the other pure unit tests use: {@code Blocks.AIR} triggers the
     * vanilla block registry, but {@code Bootstrap.bootStrap()} itself reads data files the test
     * classpath does not ship, so only the completion flag is set.
     */
    @BeforeAll
    static void prepareVanillaBlocks() throws ReflectiveOperationException {
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        SharedConstants.tryDetectVersion();
        Field bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);
        assertNotNull(Blocks.AIR, "原版方块表应已注册");
    }

    @Test
    void allPlayerGameModesUseTheOpenCollisionShape() {
        assertTrue(WarpGateBlock.collisionShapeForType(ServerPlayer.class).isEmpty());
    }

    @Test
    void mobsAreBlockedWhileContraptionsAndTheEmptyContextStayOpen() {
        assertFalse(WarpGateBlock.collisionShapeForType(Zombie.class).isEmpty());
        assertTrue(WarpGateBlock.collisionShapeForType(AbstractContraptionEntity.class).isEmpty());
        assertTrue(WarpGateBlock.collisionShapeFor(null).isEmpty());
    }

    /**
     * Regression for requirement 1. Vanilla answers {@code age < 200} and, with the gate's ticker
     * gone, {@code age} freezes at 0 — so the unmodified block entity reports "still spawning"
     * forever and the renderer keeps drawing the beam. Both predicates must be hard false.
     *
     * <p>NeoForge's {@code BlockEntity} constructor validates the state through the virtual
     * {@code getType()}, and the production type is a {@code DeferredHolder} that a unit test never
     * binds. The anonymous subclass answers with {@code BlockEntityType.END_GATEWAY} only for that
     * lookup, so the real {@code isSpawning()/isCoolingDown()} overrides are the ones under test.
     */
    @Test
    void theBlockEntityReportsNeitherSpawningNorCoolingDown() {
        // END_GATEWAY only accepts Blocks.END_GATEWAY in BlockEntityType#isValid, so AIR would be
        // rejected by the constructor even with the substituted type.
        BlockState gatewayState = Blocks.END_GATEWAY.defaultBlockState();
        WarpGateBlockEntity gate = new WarpGateBlockEntity(BlockPos.ZERO, gatewayState) {
            @Override
            public BlockEntityType<?> getType() {
                return BlockEntityType.END_GATEWAY;
            }
        };
        assertFalse(gate.isSpawning(), "折越门 must not report a spawn beam");
        assertFalse(gate.isCoolingDown(), "折越门 must not report a cooldown beam");
    }

    /**
     * Requirement 1 removes both ticker ends. The block returns {@code null} without touching the
     * level or the block-entity type, so the test can pass {@code null} for both instead of
     * binding a registry holder that unit tests never populate.
     */
    @Test
    void noTickerOnEitherSide() {
        WarpGateBlock block = new WarpGateBlock(WarpGateBlock.createProperties());
        assertNull(block.getTicker(null, Blocks.AIR.defaultBlockState(), null),
                "no ticker means the gate never advances age/cooldown on client or server");
    }
}
