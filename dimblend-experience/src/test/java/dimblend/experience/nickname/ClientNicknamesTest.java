package dimblend.experience.nickname;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class ClientNicknamesTest {
    @Test
    void resetDiscardsPreviousServerNicknames() {
        var item = ResourceLocation.fromNamespaceAndPath("minecraft", "stone");
        ClientNicknames.replaceAll(Map.of(item, "First server"));
        try {
            assertEquals("First server", ClientNicknames.get(item));
            ClientNicknames.reset();
            assertEquals("", ClientNicknames.get(item));
            ClientNicknames.replaceAll(Map.of(item, "Second server"));
            assertEquals("Second server", ClientNicknames.get(item));
        } finally {
            ClientNicknames.reset();
        }
    }
}
