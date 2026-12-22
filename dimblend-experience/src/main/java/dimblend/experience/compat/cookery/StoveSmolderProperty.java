package dimblend.experience.compat.cookery;

import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/**
 * Shared state property and state-transition helpers for all five Kaleidoscope stoves:
 * extinguished ({@code lit=false, smoldering=false}), smoldering ({@code lit=false, smoldering=true}),
 * and fueled/lit ({@code lit=true, smoldering=false}).
 *
 * <p>Kept outside the mixin package per Mixin discipline so callers, Jade providers, and tests
 * can safely reference {@link #SMOLDERING} without touching mixin classes.</p>
 */
public final class StoveSmolderProperty {

    public static final BooleanProperty SMOLDERING = BooleanProperty.create("smoldering");

    public static final int LIGHT_EXTINGUISHED = 0;
    public static final int LIGHT_SMOLDERING = 3;
    public static final int LIGHT_LIT = 13;

    public static final ResourceLocation COOKERY_STOVE_ID = ResourceLocation.parse("kaleidoscope_cookery:stove");
    public static final ResourceLocation NETHER_STOVE_ID = ResourceLocation.parse("kaleidoscope_nether:nether_stove");
    public static final ResourceLocation DEEPSLATE_STOVE_ID = ResourceLocation.parse("kaleidoscope_sculk:deepslate_stove");
    public static final ResourceLocation TWILIGHT_STOVE_ID = ResourceLocation.parse("kaleidoscope_twilight:twilight_stove");
    public static final ResourceLocation END_STOVE_ID = ResourceLocation.parse("kaleidoscope_end:end_stove");
    /** Stove-equivalent campfire block (steamer campfire); NOT one of the five real stoves. */
    public static final ResourceLocation STEAMER_CAMPFIRE_ID =
            ResourceLocation.fromNamespaceAndPath("dimblend_experience", "steamer_campfire");

    public static final Set<ResourceLocation> STOVE_IDS = Set.of(
            COOKERY_STOVE_ID,
            NETHER_STOVE_ID,
            DEEPSLATE_STOVE_ID,
            TWILIGHT_STOVE_ID,
            END_STOVE_ID);

    public static boolean isStoveId(ResourceLocation id) {
        return id != null && STOVE_IDS.contains(id);
    }

    public static boolean isStove(BlockState state) {
        return state != null && isStoveId(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }

    public static boolean isSteamerCampfireId(ResourceLocation id) {
        return STEAMER_CAMPFIRE_ID.equals(id);
    }

    public static boolean isSteamerCampfire(BlockState state) {
        return state != null && isSteamerCampfireId(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }

    /** Five real stoves plus the steamer campfire (shares fuel tracking and smoldering behavior). */
    public static boolean isStoveLike(BlockState state) {
        return isStove(state) || isSteamerCampfire(state);
    }

    public static boolean isLitStoveLike(BlockState state) {
        return isStoveLike(state) && isLit(state);
    }

    public static boolean isLit(BlockState state) {
        return state != null
                && state.hasProperty(BlockStateProperties.LIT)
                && state.getValue(BlockStateProperties.LIT);
    }

    public static boolean isSmoldering(BlockState state) {
        return state != null
                && state.hasProperty(SMOLDERING)
                && state.getValue(SMOLDERING);
    }

    public static boolean isActive(BlockState state) {
        return isLit(state) || isSmoldering(state);
    }

    public static boolean isLitStove(BlockState state) {
        return isStove(state) && isLit(state);
    }

    public static boolean isRainWaterImmune(BlockState state) {
        if (state == null) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return TWILIGHT_STOVE_ID.equals(id) || END_STOVE_ID.equals(id);
    }

    public static int lightEmission(boolean lit, boolean smoldering) {
        if (lit) {
            return LIGHT_LIT;
        }
        return smoldering ? LIGHT_SMOLDERING : LIGHT_EXTINGUISHED;
    }

    public static int lightEmission(BlockState state) {
        return lightEmission(isLit(state), isSmoldering(state));
    }

    public static BlockState toSmoldering(BlockState state) {
        BlockState next = state;
        if (next.hasProperty(BlockStateProperties.LIT)) {
            next = next.setValue(BlockStateProperties.LIT, Boolean.FALSE);
        }
        if (next.hasProperty(SMOLDERING)) {
            next = next.setValue(SMOLDERING, Boolean.TRUE);
        }
        return next;
    }

    public static BlockState toLit(BlockState state) {
        BlockState next = state;
        if (next.hasProperty(BlockStateProperties.LIT)) {
            next = next.setValue(BlockStateProperties.LIT, Boolean.TRUE);
        }
        if (next.hasProperty(SMOLDERING)) {
            next = next.setValue(SMOLDERING, Boolean.FALSE);
        }
        return next;
    }

    public static BlockState toExtinguished(BlockState state) {
        BlockState next = state;
        if (next.hasProperty(BlockStateProperties.LIT)) {
            next = next.setValue(BlockStateProperties.LIT, Boolean.FALSE);
        }
        if (next.hasProperty(SMOLDERING)) {
            next = next.setValue(SMOLDERING, Boolean.FALSE);
        }
        return next;
    }

    /** Subtle top-only smoke wisps for smoldering stoves (no flames or crackle). */
    public static void spawnSmolderingParticles(Level level, BlockPos pos, RandomSource random) {
        if (random.nextInt(3) != 0) {
            return;
        }
        double x = pos.getX() + 0.5 + (random.nextDouble() - 0.5) * 0.45;
        double y = pos.getY() + 1.02 + random.nextDouble() * 0.12;
        double z = pos.getZ() + 0.5 + (random.nextDouble() - 0.5) * 0.45;
        level.addParticle(ParticleTypes.SMOKE, x, y, z, 0.0, 0.015, 0.0);
    }

    private StoveSmolderProperty() {
    }
}
