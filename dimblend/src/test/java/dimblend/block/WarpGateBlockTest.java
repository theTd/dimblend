package dimblend.block;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.monster.Zombie;
import org.junit.jupiter.api.Test;

class WarpGateBlockTest {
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
}
