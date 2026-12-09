package dimblend.client.bandrift;

/**
 * Pure-Java mirror of the volumetric rift mask, shared by the three GLSL implementations
 * ({@code sodium:blocks/block_layer_opaque} after our injection,
 * {@code dimblend:mirage_terrain}, and {@code dimblend:band_far_sky}) and by the unit tests.
 *
 * <p><b>What it decides.</b> The seam at {@code slabX = k * bandSize} carries a one-block wall
 * (the {@code warp_gate} column: {@code biomesoplenty:null_block} with gateway cells for the vault
 * cross-section) plus two complete, symmetric universes: A = real west of the plane plus band-A
 * mirage east of it, B = the mirror image. Two questions are answered per fragment:</p>
 * <ol>
 *   <li>{@link #eval} — did the camera-to-fragment ray pass <em>through the aperture on the
 *       stationary <b>cloak plane</b></em>? A fragment reached through the aperture belongs to the
 *       <em>other</em> universe and is drawn by the second pass; a fragment reached without
 *       crossing it belongs to the near universe. This is a ray/plane intersection inside a fixed
 *       {@code (Y,Z)} ellipse, <b>not</b> a point-inside-shape test: a point far behind the plane
 *       must stay "other", otherwise the far band would be clipped into a fish bowl. And because
 *       the aperture lives on the world-locked plane, walking toward the seam never drags the
 *       glowing opening forward with the camera.</li>
 *   <li>{@link #keeps} — the four exclusive pass masks:
 *       <ul>
 *         <li>{@code mode 1} real near side, {@code mode 3} near-universe mirage on the far side;</li>
 *         <li>{@code mode 2} real far side through the aperture, {@code mode 4} far-universe mirage
 *             through the aperture on the near side. {@code mode 4} is never issued any more: the
 *             aperture sits on the plane, so no near-side fragment can be reached through it.</li>
 *       </ul>
 *       Every {@code (nearSide, other)} pair is kept by exactly one mode, so the four passes
 *       partition space with no overlap and no gaps.</li>
 * </ol>
 *
 * <p><b>The cloak plane.</b> D1 puts a one-block physical wall back at {@code [slabX, slabX + 1]},
 * so the mask plane can no longer sit on the wall's near face: a fragment exactly on it would z-fight
 * with the wall (and with the mirage tableau, which is a mirror about that same face). The plane is
 * therefore pushed {@link #CLOAK_OFFSET} blocks <em>towards the camera</em> — {@code slabX - 0.04}
 * from the west, {@code slabX + 1.04} from the east — which keeps the whole wall column strictly on
 * the far side of the test, so:
 * <ul>
 *   <li>outside the aperture the wall is discarded by the near pass and the near band's mirage
 *       paints its place (a seamless landscape, "the wall is hidden");</li>
 *   <li>inside the aperture the wall / gateway column survives in the far pass and the block
 *       entity renderer sees the doorway.</li>
 * </ul>
 * The 0.04 offset is far below the 7.5-block section-centre margin, so the flat section rule
 * ({@link #nearSideSection}) is unaffected.</p>
 *
 * <p><b>Two apertures.</b> D2 gives the player and every force-loaded Sable sub-level their own
 * spring (see {@code BandRiftSpring.Profile}): the player's hole is half size, the train's is the
 * full vault cross-section. Both are evaluated against the same world-locked hit point and the
 * same fracture noise, then unioned ({@code hit = a || b}, rim = the nearer edge), so a standing
 * player and an approaching train never starve each other and the two holes share one tattered
 * vocabulary.</p>
 *
 * <p><b>No surface glow on the wall.</b> Pre-D1 the "cut surface" rim lit every fragment just
 * behind the plane; with a flat wall 0.04 blocks behind it, that painted the whole wall in the far
 * lane's colour (the reported red wash). The rim is now the <b>silhouette only</b>: a thin band on
 * the torn edge, width derived from {@link #RIM_WIDTH}, nothing on the revealed surface itself.</p>
 *
 * <p>All coordinates are camera-relative block positions (the same space the Sodium vertex
 * shader passes as {@code v_WorldRel}). The math is written in {@code float} with the same
 * operation order as the GLSL so a test failure points at a real divergence.</p>
 */
public final class VolumetricRiftMath {
    public static final int MODE_OFF = 0;
    /** Sodium pass 1: the near universe's real chunks (near side, not through the aperture). */
    public static final int MODE_NEAR_REAL = 1;
    /** Sodium pass 2: the far universe's real chunks (far side, through the aperture). */
    public static final int MODE_FAR_REAL = 2;
    /** Mirage pass 1: the near universe projected onto the far side (not through the aperture). */
    public static final int MODE_NEAR_MIRAGE = 3;
    /** Mirage pass 2: the far universe projected onto the near side. Unused since 07. */
    public static final int MODE_FAR_MIRAGE = 4;

    /** Below this open factor an aperture does not exist at all (no hole, no far-projected geometry). */
    public static final float CLOSED_OPEN = 0.002F;
    /**
     * How far the mask plane sits in front of the wall's camera-facing face, in blocks. Kept well
     * below a block: big enough to kill the z-fight against the wall and the mirrored tableau, far
     * too small to see as a step.
     */
    public static final float CLOAK_OFFSET = 0.04F;
    /** Thickness of the restored {@code warp_gate} wall column, in blocks. */
    public static final float WALL_THICKNESS = 1.0F;
    /** Default width of the silhouette rim, in blocks (the GLSL turns it into a normalised width). */
    public static final float RIM_WIDTH = 0.45F;
    /** {@code solidScale} ramps in over this range of {@code openFactor} (mirror of the GLSL). */
    public static final float SOLID_EDGE_LOW = 0.20F;
    /** Upper edge of the {@code solidScale} ramp (mirror of the GLSL). */
    public static final float SOLID_EDGE_HIGH = 0.95F;
    /** Aperture cutoff in normalised {@code (Y,Z)} units: past this the fragment is near-universe. */
    public static final float APERTURE_LIMIT = 1.15F;
    private static final float APERTURE_LIMIT_SQUARED = APERTURE_LIMIT * APERTURE_LIMIT;
    /**
     * Distance a chunk section's {@code flat} centre must sit from the seam plane before the
     * section rule is trusted over the per-fragment one. Half a section: every 16-aligned seam
     * puts a section centre 8.0 blocks off the plane, so 7.5 leaves 0.5 blocks of slack for
     * non-aligned seams before the fallback takes over.
     */
    public static final float SECTION_CENTER_MARGIN = 7.5F;
    /** Up to this distance from the track the rift aperture is locked to the railway vault. */
    public static final float SHELL_LOCK_RADIUS = 16.0F;
    /** From this distance on the rift aperture is centred on the camera itself. */
    public static final float SHELL_FREE_RADIUS = 28.0F;
    /** {@code openFactor} below which a gateway block entity is never worth drawing. */
    public static final float REVEAL_MIN_OPEN = 0.35F;

    private VolumetricRiftMath() {
    }

    /**
     * One trigger's hole: where it is centred (world {@code Y,Z}, turned camera-relative on the
     * plane), whether it is open, and how big it is relative to the vault cross-section.
     */
    public record Aperture(double centerY, double centerZ, double open, double scale) {
        /** A hole that never opens (the "no second trigger" case). */
        public static final Aperture NONE = new Aperture(0.0, 0.0, 0.0, 1.0);
    }

    /**
     * One frame's two apertures: plane, primary hole, secondary hole and the world-locked
     * noise seed.
     *
     * <p>The six uniform vectors this is published as are packed, because Sodium's chunk program
     * only ever receives the six {@code u_Rift*} uniforms (the mixin that writes them is fixed
     * configuration): {@code u_RiftPlane = (normalX, secCenterY, secCenterZ, planeW)},
     * {@code u_RiftCenter = (secOpen, centerY, centerZ, open)},
     * {@code u_RiftRadii = (secScale, radiusY, radiusZ, glitch)}. The plane normal is always
     * axis-aligned {@code ±X}, so the shader multiplies by {@code u_RiftPlane.x} explicitly instead
     * of dotting with {@code xyz}.</p>
     */
    public record Params(
            float normalX, float planeW,
            float centerY, float centerZ, float open, float radiusY, float radiusZ,
            float secCenterY, float secCenterZ, float secOpen, float secScale,
            float glitch, float seconds, float camX, float camY, float camZ, float rimWidth) {

        /** True when this frame has no hole at all. */
        public boolean closed() {
            return this.open <= CLOSED_OPEN && this.secOpen <= CLOSED_OPEN;
        }

        /** The stronger of the two holes: what the far pass and the red mask gate on. */
        public float openCombined() {
            return Math.max(this.open, this.secOpen);
        }
    }

    /** Mask evaluation for one fragment: {@code hit} = other universe, {@code rim} = glow weight. */
    public record Rim(boolean hit, float rim) {
        public static final Rim MISS = new Rim(false, 0.0F);
    }

    /**
     * World X of the mask plane for a camera at {@code cameraX}: the camera-facing face of the wall
     * column, pushed {@link #CLOAK_OFFSET} blocks towards the camera.
     *
     * @param slabX the wall column ({@code k * bandSize}); the wall occupies {@code [slabX, slabX + 1]}
     */
    public static double cloakPlaneX(int slabX, double cameraX) {
        boolean west = cameraX < slabX;
        double offset = 0.04D;
        return west
                ? (double) slabX - offset
                : (double) slabX + (double) WALL_THICKNESS + offset;
    }

    /**
     * Builds the frame's shell from world-space inputs, full form: primary (player) aperture,
     * secondary (Sable) aperture, and the camera-facing wall face.
     *
     * @param slabX      wall column X ({@code k * bandSize}); the wall is {@code [slabX, slabX+1]}
     * @param cloakX     mask plane X, i.e. {@link #cloakPlaneX}
     * @param primary    the player's hole (its {@code scale} shrinks the canonical radii)
     * @param secondary  the train's hole, or {@link Aperture#NONE}
     * @param radiusY    cross-section half height (blocks), already including the bulge margin
     * @param radiusZ    cross-section half width (blocks), already including the bulge margin
     * @param glitch     random hole density in {@code [0,0.35]}
     */
    public static Params volume(
            int slabX, double cloakX,
            double cameraX, double cameraY, double cameraZ,
            Aperture primary, Aperture secondary,
            double radiusY, double radiusZ, double glitch,
            double seconds, double rimWidth) {
        double direction = cameraX < slabX ? 1.0 : -1.0;
        // Between the two cloak faces the plane is behind the camera in band coordinates.
        // A negative distance keeps the ray test closed while terrain retains its correct side.
        double planeDistance = (cloakX - cameraX) * direction;
        Aperture main = primary == null ? Aperture.NONE : primary;
        Aperture extra = secondary == null ? Aperture.NONE : secondary;
        double primaryScale = Math.max(1.0E-3, main.scale());
        double secScale = Math.max(1.0E-3, extra.scale() / primaryScale);
        return new Params(
                (float) direction, (float) planeDistance,
                (float) (main.centerY() - cameraY), (float) (main.centerZ() - cameraZ),
                (float) Math.max(0.0, Math.min(1.0, main.open())),
                (float) Math.max(1.0E-3, radiusY * primaryScale),
                (float) Math.max(1.0E-3, radiusZ * primaryScale),
                (float) (extra.centerY() - cameraY), (float) (extra.centerZ() - cameraZ),
                (float) Math.max(0.0, Math.min(1.0, extra.open())),
                (float) Math.max(1.0E-3, Math.min(8.0, secScale)),
                (float) Math.max(0.0, glitch),
                (float) seconds,
                modulo64(cameraX), modulo64(cameraY), modulo64(cameraZ),
                (float) Math.max(0.05, rimWidth));
    }

    /**
     * Single-trigger form kept for the pre-D2 call sites and tests: the mask plane sits on the
     * seam itself, the aperture is full size and there is no second hole.
     */
    public static Params volume(
            int slabX,
            double cameraX, double cameraY, double cameraZ,
            double centerWorldY, double centerWorldZ,
            double open, double radiusY, double radiusZ, double glitch,
            double seconds, double rimWidth) {
        return volume(slabX, slabX, cameraX, cameraY, cameraZ,
                new Aperture(centerWorldY, centerWorldZ, open, 1.0), Aperture.NONE,
                radiusY, radiusZ, glitch, seconds, rimWidth);
    }

    /** {@code world % 64} in {@code [0,64)}: keeps the pixel grid world-locked as the camera moves. */
    public static float modulo64(double value) {
        double wrapped = value % 64.0;
        if (wrapped < 0.0) {
            wrapped += 64.0;
        }
        return (float) wrapped;
    }

    /**
     * Pass mask. {@code other} is {@link Rim#hit()} for the same fragment. Exactly one mode keeps
     * each {@code (nearSide, other)} pair; {@code mode 0} keeps everything (normal drawing).
     */
    public static boolean keeps(int mode, boolean nearSide, boolean other) {
        return switch (mode) {
            case MODE_NEAR_REAL -> nearSide && !other;
            case MODE_FAR_REAL -> !nearSide && other;
            case MODE_NEAR_MIRAGE -> !nearSide && !other;
            case MODE_FAR_MIRAGE -> nearSide && other;
            default -> true;
        };
    }

    /** True when the fragment is on the camera's side of the mask plane. */
    public static boolean nearSide(Params p, float x, float y, float z) {
        // The plane normal is always ±X; y/z carry the secondary aperture centre (see Params).
        return p.normalX() * x < p.planeW();
    }

    /**
     * Pass-side test anchored on the fragment's chunk section instead of its own interpolated
     * position.
     *
     * <p><b>Why.</b> A real chunk section whose camera-facing face is coplanar with the mask plane
     * has every vertex on {@code normalX * x == planeW}. Perspective-correct interpolation of a
     * perspective-divided varying is only accurate to a few ULP, so that wall flips between
     * "near" and "far" per pixel and ~half of it leaks into the wrong pass. The section centre is
     * a {@code flat} varying: constant per primitive, exact, and 8 blocks off the plane for a
     * chunk-aligned seam, so the side is read from the section whenever the section is far enough
     * from the plane to be unambiguous.</p>
     *
     * <p>Sections that straddle the plane ({@code |secDiff| < 7.5}, only possible on a seam that
     * is not 16-aligned) fall back to the per-fragment test, which is still the only thing that
     * can split geometry inside one section.</p>
     */
    public static boolean nearSideSection(Params p, float x, float y, float z,
                                          float secCenterX, float secCenterY, float secCenterZ) {
        float secDiff = p.normalX() * secCenterX - p.planeW();
        if (Math.abs(secDiff) >= SECTION_CENTER_MARGIN) {
            return secDiff < 0.0F;
        }
        return nearSide(p, x, y, z);
    }

    /** Off-track blend factor: 0 locked to the railway, 1 fully centred on the camera. */
    public static float shellCenterBlend(float cameraY, float cameraZ, float trackY, float trackZ) {
        float distance = (float) Math.hypot(cameraY - trackY, cameraZ - trackZ);
        return smoothstep(SHELL_LOCK_RADIUS, SHELL_FREE_RADIUS, distance);
    }

    /** Effective {@code (centerY, centerZ)} of the rift shell in world space. */
    public record ShellCenter(double centerY, double centerZ) {
    }

    /**
     * Effective aperture centre. Riding the train or walking the corridor keeps the aperture 100%
     * on the railway vault; the further the camera wanders off the track the more the aperture
     * follows it, so flying at {@code Y=92, Z=-40} still opens the rift right in front of the
     * camera instead of leaving it 40 blocks to the side. Between 16 and 28 blocks it blends
     * smoothly, so crossing never hard-snaps, and climbing a canyon ledge at 12 blocks off the
     * centre line no longer nudges the opening sideways.
     */
    public static ShellCenter shellCenter(double cameraY, double cameraZ, double trackY, double trackZ) {
        float blend = shellCenterBlend((float) cameraY, (float) cameraZ, (float) trackY, (float) trackZ);
        return new ShellCenter(trackY + (cameraY - trackY) * blend, trackZ + (cameraZ - trackZ) * blend);
    }

    /**
     * One aperture against one already-resolved hit point: {@code (hit, edgeMetric)}.
     *
     * <p>{@code edgeMetric} is 1.0 for a miss so that {@code min()} over both apertures picks the
     * hitting one, while overlapping hits use the deeper interior to suppress the inner outline.</p>
     */
    private static float[] holeFor(float radial, float hitWx, float hitWy, float hitWz,
                                   float wobble, float open, float glitch, float seconds) {
        float solidScale = smoothstep(SOLID_EDGE_LOW, SOLID_EDGE_HIGH, open);
        float solidEdge = solidScale * (0.74F + 0.38F * wobble);
        if (radial < solidEdge) {
            return new float[]{1.0F, Math.abs(radial - solidEdge)};
        }
        float fringe = holeFringe(solidScale, solidEdge);
        if (radial < fringe && glitch > 0.001F) {
            float cellX = floor(hitWx * 12.0F);
            float cellY = floor(hitWy * 12.0F);
            float cellZ = floor(hitWz * 12.0F);
            float tick = floor(seconds * 10.0F);
            float cellHash = hash(
                    cellX + tick * 7.13F,
                    cellY + tick * 3.71F,
                    cellZ + tick * 11.17F);
            if (cellHash < glitch) {
                return new float[]{1.0F, 0.055F};
            }
        }
        return MISS_EDGE;
    }

    /** {@code (hit, edgeMetric)} for a miss: edgeMetric 1.0 lets {@code min()} pick the hit. */
    private static final float[] MISS_EDGE = {0.0F, 1.0F};

    private static float radialSquared(float hitY, float hitZ, float centerY, float centerZ,
                                       float radiusY, float radiusZ) {
        float deltaY = (hitY - centerY) / radiusY;
        float deltaZ = (hitZ - centerZ) / radiusZ;
        return deltaY * deltaY + deltaZ * deltaZ;
    }

    /**
     * Evaluates the aperture for one camera-relative fragment position: the mirror of
     * {@code dimblendEvalRift}. The ray is intersected with the stationary mask plane and the
     * intersection point is normalised inside the two fixed {@code (Y,Z)} ellipses, so the opening
     * is pinned in world space instead of being dragged along with the camera.
     */
    public static Rim eval(Params p, float x, float y, float z) {
        if (p.open <= CLOSED_OPEN && p.secOpen <= CLOSED_OPEN) {
            return Rim.MISS;
        }
        float distance = (float) Math.sqrt(x * x + y * y + z * z);
        float invDistance = 1.0F / Math.max(distance, 1.0E-4F);
        float dirX = x * invDistance;
        float dirY = y * invDistance;
        float dirZ = z * invDistance;

        float denom = dirX * p.normalX;
        if (denom <= 1.0E-4F) {
            // The ray runs parallel to the plane (or backwards out of it): no aperture crossing.
            return Rim.MISS;
        }
        float tPlane = p.planeW / denom;
        if (tPlane < 0.0F || distance < tPlane) {
            // The plane is behind the camera, or this fragment sits in front of the opening.
            return Rim.MISS;
        }
        float hitX = dirX * tPlane;
        float hitY = dirY * tPlane;
        float hitZ = dirZ * tPlane;
        float radiusY = Math.max(p.radiusY, 1.0E-3F);
        float radiusZ = Math.max(p.radiusZ, 1.0E-3F);
        float secScale = Math.max(p.secScale, 1.0E-3F);
        float secRadiusY = Math.max(1.0E-3F, radiusY * secScale);
        float secRadiusZ = Math.max(1.0E-3F, radiusZ * secScale);
        float radialSqA = radialSquared(hitY, hitZ, p.centerY, p.centerZ, radiusY, radiusZ);
        float radialSqB = radialSquared(hitY, hitZ, p.secCenterY, p.secCenterZ, secRadiusY, secRadiusZ);
        boolean inA = p.open > CLOSED_OPEN && radialSqA < APERTURE_LIMIT_SQUARED;
        boolean inB = p.secOpen > CLOSED_OPEN && radialSqB < APERTURE_LIMIT_SQUARED;
        if (!inA && !inB) {
            return Rim.MISS;
        }
        // Two-octave world-locked voxel fBM on a 1/8-block grid: the opening is a stable hole
        // punched through the world at the mask plane, so its tattered edge never swims with the
        // camera. Both apertures share the same hit point and the same noise field.
        float hitVx = voxel8(hitX + p.camX);
        float hitVy = voxel8(hitY + p.camY);
        float hitVz = voxel8(hitZ + p.camZ);
        float wobble = edgeWobble(hitVx, hitVy, hitVz, p.seconds);
        float glitch = clamp(p.glitch, 0.0F, 0.35F);
        float[] primary = inA ? holeFor((float) Math.sqrt(radialSqA), hitVx, hitVy, hitVz,
                wobble, p.open, glitch, p.seconds) : MISS_EDGE;
        float[] secondary = inB ? holeFor((float) Math.sqrt(radialSqB), hitVx, hitVy, hitVz,
                wobble, p.secOpen, glitch, p.seconds) : MISS_EDGE;
        if (primary[0] < 0.5F && secondary[0] < 0.5F) {
            return Rim.MISS;
        }
        float edgeMetric = primary[0] + secondary[0] > 1.5F
                ? Math.max(primary[1], secondary[1]) : Math.min(primary[1], secondary[1]);
        float silhouette = 1.0F - smoothstep(0.0F, silhouetteWidth(p.rimWidth), edgeMetric);
        // World-locked 1/16-block pinpricks: the fracture rim twinkles instead of glowing flat.
        float spark = hash(
                floor(hitVx * 16.0F),
                floor(hitVy * 16.0F),
                floor(hitVz * 16.0F) + floor(p.seconds * 7.0F)) >= 0.985F ? 1.0F : 0.0F;
        float rim = silhouette + spark * silhouette * 0.35F;
        return new Rim(true, Math.min(1.0F, rim));
    }

    /**
     * True when a whole block cell must be drawn by its block entity because the aperture reveals
     * it. The camera-relative cell centre is put through exactly the same test the fragment mask
     * runs, so the gateway starfield can never appear outside the hole (outside, its cube is
     * coplanar with the mirage tableau and would win the {@code LEQUAL} depth test).
     */
    public static boolean reveals(Params p, float x, float y, float z) {
        if (p.openCombined() < REVEAL_MIN_OPEN) {
            return false;
        }
        return eval(p, x, y, z).hit();
    }

    /**
     * Radius (in normalised {@code (Y,Z)} aperture units) inside which fracture cells may be
     * punched. Tied to the solid edge so the crack fringe stays a thin tatter on the aperture rim:
     * the offset is {@code 0.14 * max(solidScale, 0.25)}, i.e. at most 0.049 of the radius.
     */
    public static float holeFringe(float solidScale, float solidEdge) {
        return Math.min(1.0F, solidEdge + 0.14F * Math.max(solidScale, 0.25F));
    }

    /** Normalised half-width of the silhouette rim, derived from the block width uniform. */
    public static float silhouetteWidth(float rimWidth) {
        return clamp(rimWidth * 0.20F, 0.02F, 0.30F);
    }

    /**
     * Two-octave world-locked voxel fBM of the fracture edge, the mirror of
     * {@code dimblendRiftWobble}. {@code hit} is already quantized to the 1/8-block world grid.
     */
    public static float edgeWobble(float hitX, float hitY, float hitZ, float seconds) {
        return 0.68F * noise(hitX * 0.20F, hitY * 0.20F + seconds * 0.18F, hitZ * 0.20F)
                + 0.32F * noise(hitX * 0.55F, hitY * 0.55F + seconds * 0.31F, hitZ * 0.55F);
    }

    /** Quantizes a camera-relative coordinate to the 1/8-block world grid the wobble samples. */
    public static float voxel8(float cameraRelative) {
        return floor(cameraRelative * 8.0F) * 0.125F;
    }

    /** GLSL {@code smoothstep}, also accepting descending edges. */
    public static float smoothstep(float edge0, float edge1, float value) {
        if (edge0 == edge1) {
            return value >= edge0 ? 1.0F : 0.0F;
        }
        float t = clamp((value - edge0) / (edge1 - edge0), 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    public static float clamp(float value, float min, float max) {
        return value < min ? min : Math.min(value, max);
    }

    /** GLSL {@code fract}. */
    public static float fract(float value) {
        return value - (float) Math.floor(value);
    }

    /** 3D hash used by both shaders and this mirror; deterministic and allocation free. */
    public static float hash(float x, float y, float z) {
        float px = fract(x * 0.1031F);
        float py = fract(y * 0.1031F);
        float pz = fract(z * 0.1031F);
        float dot = px * (py + 33.33F) + py * (pz + 33.33F) + pz * (px + 33.33F);
        px += dot;
        py += dot;
        pz += dot;
        return fract((px + py) * pz);
    }

    /** Value noise on the 3D integer lattice, trilinearly interpolated with a smooth fade. */
    public static float noise(float x, float y, float z) {
        float cellX = (float) Math.floor(x);
        float cellY = (float) Math.floor(y);
        float cellZ = (float) Math.floor(z);
        float fx = x - cellX;
        float fy = y - cellY;
        float fz = z - cellZ;
        float ux = fx * fx * (3.0F - 2.0F * fx);
        float uy = fy * fy * (3.0F - 2.0F * fy);
        float uz = fz * fz * (3.0F - 2.0F * fz);
        float n000 = hash(cellX, cellY, cellZ);
        float n100 = hash(cellX + 1.0F, cellY, cellZ);
        float n010 = hash(cellX, cellY + 1.0F, cellZ);
        float n110 = hash(cellX + 1.0F, cellY + 1.0F, cellZ);
        float n001 = hash(cellX, cellY, cellZ + 1.0F);
        float n101 = hash(cellX + 1.0F, cellY, cellZ + 1.0F);
        float n011 = hash(cellX, cellY + 1.0F, cellZ + 1.0F);
        float n111 = hash(cellX + 1.0F, cellY + 1.0F, cellZ + 1.0F);
        float nx00 = n000 + (n100 - n000) * ux;
        float nx10 = n010 + (n110 - n010) * ux;
        float nx01 = n001 + (n101 - n001) * ux;
        float nx11 = n011 + (n111 - n011) * ux;
        float nxy0 = nx00 + (nx10 - nx00) * uy;
        float nxy1 = nx01 + (nx11 - nx01) * uy;
        return nxy0 + (nxy1 - nxy0) * uz;
    }

    private static float floor(float value) {
        return (float) Math.floor(value);
    }
}
