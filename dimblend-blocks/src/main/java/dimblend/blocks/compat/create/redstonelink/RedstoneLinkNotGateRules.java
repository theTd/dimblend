package dimblend.blocks.compat.create.redstonelink;

import net.minecraft.core.Direction;

/**
 * Pure rules for the Create wireless redstone link mini-torch NOT-gate mode.
 *
 * <p>State model (route B): the four {@code RedstoneLinkBlockEntity} behaviours are untouched; the only custom
 * state is the BE boolean {@code MiniTorch} (see {@code RedstoneLinkBlockEntityMiniTorchMixin}). The receiver
 * side's existing {@code POWERED} blockstate property already mirrors {@code receivedSignal > 0} (Create's
 * {@code RedstoneLinkBlockEntity#tick}), so both the NOT-gate truth table and the three lamp colours are pure
 * functions of the vanilla blockstate plus the mini-torch flag.</p>
 *
 * <p>Geometry mirrors Create's antenna to the opposite side ({@code x -> 16 - x}) and removes its six brown
 * shaft pixels: only a 3x3x2 indicator block remains, sitting flush on the transceiver's base surface
 * (model y = 3) instead of standing on a 6-pixel stalk. The blockstate rotation parameters are copied from
 * {@code RedstoneLinkGenerator#getXRotation/#getYRotation} (Create 6.0.10) so the lamp aligns with the base
 * for all six facings.</p>
 */
public final class RedstoneLinkNotGateRules {

    /** NBT key read/written by the BE mixin (old saves without it read as false). */
    public static final String MINI_TORCH_NBT_KEY = "MiniTorch";

    /** NOT gate output when no same-frequency signal is received. */
    public static final int NOT_GATE_OUTPUT_SIGNAL = 15;

    /** Top plane of the Create base/body in model pixels; the indicator rests on it. */
    public static final float BASE_SURFACE_Y = 3.0F;

    public static final int TEXTURE_SIZE = 16;

    /** Top lens face layout in the 16x16 texture. */
    public static final UvRect LENS_UV = new UvRect(0, 0, 3, 3);

    /** Side face layout (3 wide x 2 tall) in the 16x16 texture. */
    public static final UvRect SIDE_UV = new UvRect(4, 0, 7, 2);

    /** Bottom face layout (3 x 3) in the 16x16 texture; visible where the lamp overhangs the base. */
    public static final UvRect BASE_UV = new UvRect(8, 0, 11, 3);

    /**
     * Pure logic NOT: any received signal (1..15) drives the output to 0; no signal drives it to 15.
     */
    public static int notGateSignal(int receivedSignal) {
        return receivedSignal > 0 ? 0 : NOT_GATE_OUTPUT_SIGNAL;
    }

    /**
     * Route B cannot inspect the block entity from {@code isSignalSource(BlockState)}, so every receiver is
     * treated as a signal source (matches vanilla diode blocks). Non-receivers keep Create's original false.
     */
    public static boolean isSignalSource(boolean receiver) {
        return receiver;
    }

    /**
     * Three-state lamp colour:
     * <ul>
     *   <li>transmitter ({@code receiver == false}): gray, dormant;</li>
     *   <li>receiver without a same-frequency signal ({@code powered == false}): bright red, full bright,
     *       outputting 15;</li>
     *   <li>receiver with a same-frequency signal ({@code powered == true}): dark red, outputting 0.</li>
     * </ul>
     */
    public static LampState lampState(boolean receiver, boolean powered) {
        if (!receiver) {
            return LampState.GRAY;
        }
        return powered ? LampState.DARK_RED : LampState.BRIGHT_RED;
    }

    /**
     * Model-space lamp box (in 1/16 block pixels) plus the blockstate X/Y rotations from
     * {@code RedstoneLinkGenerator}. Flat mount (UP/DOWN) uses the mirrored flat antenna box
     * {@code [13,3,3]..[16,5,6]}; wall mounts use the mirrored vertical box {@code [10,3,1]..[13,5,4]}.
     */
    public static LampGeometry lampGeometry(Direction facing) {
        return switch (facing) {
            case UP -> new LampGeometry(0, 180, 13.0F, BASE_SURFACE_Y, 3.0F, 16.0F, 5.0F, 6.0F);
            case DOWN -> new LampGeometry(180, 180, 13.0F, BASE_SURFACE_Y, 3.0F, 16.0F, 5.0F, 6.0F);
            case SOUTH -> new LampGeometry(270, 0, 10.0F, BASE_SURFACE_Y, 1.0F, 13.0F, 5.0F, 4.0F);
            case WEST -> new LampGeometry(270, 90, 10.0F, BASE_SURFACE_Y, 1.0F, 13.0F, 5.0F, 4.0F);
            case NORTH -> new LampGeometry(270, 180, 10.0F, BASE_SURFACE_Y, 1.0F, 13.0F, 5.0F, 4.0F);
            case EAST -> new LampGeometry(270, 270, 10.0F, BASE_SURFACE_Y, 1.0F, 13.0F, 5.0F, 4.0F);
        };
    }

    private RedstoneLinkNotGateRules() {
    }

    /** Three visual states of the mini torch indicator. */
    public enum LampState {
        GRAY("mini_torch_gray", false),
        BRIGHT_RED("mini_torch_bright_red", true),
        DARK_RED("mini_torch_dark_red", false);

        private final String textureFileName;
        private final boolean fullBright;

        LampState(String textureFileName, boolean fullBright) {
            this.textureFileName = textureFileName;
            this.fullBright = fullBright;
        }

        /** Full resource path passed to {@code RenderType.entityCutout(ResourceLocation)}. */
        public String texturePath() {
            return "textures/block/redstone_link/" + textureFileName + ".png";
        }

        /** Whether the lamp is drawn with {@code LightTexture.FULL_BRIGHT}. */
        public boolean fullBright() {
            return fullBright;
        }
    }

    /** UV rectangle in 16x16 texture pixels. */
    public record UvRect(int u0, int v0, int u1, int v1) {
        public float minU() {
            return u0 / (float) TEXTURE_SIZE;
        }

        public float minV() {
            return v0 / (float) TEXTURE_SIZE;
        }

        public float maxU() {
            return u1 / (float) TEXTURE_SIZE;
        }

        public float maxV() {
            return v1 / (float) TEXTURE_SIZE;
        }
    }

    /** Model-space indicator box (pixels 0..16) and the blockstate rotation pair (degrees). */
    public record LampGeometry(int xRot, int yRot, float minX, float minY, float minZ,
            float maxX, float maxY, float maxZ) {
    }
}
