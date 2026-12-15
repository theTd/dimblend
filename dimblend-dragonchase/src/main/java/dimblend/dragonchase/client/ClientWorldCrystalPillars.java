package dimblend.dragonchase.client;

import dimblend.dragonchase.entity.WorldCrystalPillars;
import net.minecraft.resources.ResourceLocation;

/**
 * Client cache of the live world-crystal entity ids (see {@link WorldCrystalPillars}).
 * Written on the client thread by the payload handler, read by {@link WorldCrystalPillarRenderer}.
 */
public final class ClientWorldCrystalPillars {
    private static final int[] NONE = new int[0];
    private static volatile ResourceLocation dimension;
    private static volatile int[] ids = NONE;

    public static void accept(WorldCrystalPillars payload) {
        dimension = payload.dimension();
        ids = payload.entityIds();
    }

    public static int[] ids() {
        return ids;
    }

    public static ResourceLocation dimension() {
        return dimension;
    }

    /** Dropped on logout and level unload so a new world never reuses stale entity ids. */
    public static void reset() {
        dimension = null;
        ids = NONE;
    }

    private ClientWorldCrystalPillars() {
    }
}
