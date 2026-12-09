#version 150

// Mirage terrain fragment stage: block texture * baked vertex colour (already lightmapped by the
// baker) with linear fog, plus the same volumetric rift mask the Sodium terrain shader receives
// through GlShaderRiftSourceMixin.
//
// The rift block below is duplicated verbatim in band_far_sky.fsh and in
// SodiumRiftShaderSource (the Sodium chunk shader injection; 1.21.1 resolves #moj_import only
// under minecraft:shaders/include, so a cross-namespace include is not available).
// VolumetricRiftMath is the unit-tested Java mirror of all three: change one, change all four.

uniform sampler2D Sampler0;
uniform sampler2D Sampler2;   // lightmap: the near table for mode 3, the far band's for mode 4
uniform vec4 ColorModulator;

uniform vec4 FogColor;
uniform float FogStart;
uniform float FogEnd;
uniform float u_AlphaCutoff;

// Mirage tableau edge: x = blocks past the seam, y = centre Z (camera relative), z = half width in
// blocks, w = feather width in blocks (0 disables). Filled from the loaded rectangle each draw.
uniform vec4 u_MirageBounds;

in vec4 v_Color;
in vec2 v_TexCoord;
in vec3 v_WorldRel;
flat in vec3 v_SectionCenter;
in float v_FragDistance;
in vec2 v_Light;

out vec4 fragColor;

// ---- dimblend:rift-mask v2 (shared block, do not edit one copy alone) ----------------------
uniform int u_RiftMode;
uniform vec4 u_RiftPlane;   // x = mask-plane normal.x (+-1); yz = SECOND aperture centre, camera
                            //     relative; w = signed distance from the camera to the mask plane
uniform vec4 u_RiftCenter;  // x = second aperture open; yz = primary centre; w = primary open
uniform vec4 u_RiftRadii;   // x = second/primary radius scale; yz = primary radii; w = hole density
uniform vec4 u_RiftStyle;   // xyz = far-lane glow colour; w = real seconds
uniform vec4 u_RiftCam;     // xyz = mod(cameraPos, 64); w = rim width in blocks

float dimblendRiftHash(vec3 p) {
    p = fract(p * 0.1031);
    float spread = dot(p, p.yzx + 33.33);
    p += spread;
    return fract((p.x + p.y) * p.z);
}

float dimblendRiftNoise(vec3 p) {
    vec3 cell = floor(p);
    vec3 f = p - cell;
    vec3 u = f * f * (3.0 - 2.0 * f);
    float n000 = dimblendRiftHash(cell);
    float n100 = dimblendRiftHash(cell + vec3(1.0, 0.0, 0.0));
    float n010 = dimblendRiftHash(cell + vec3(0.0, 1.0, 0.0));
    float n110 = dimblendRiftHash(cell + vec3(1.0, 1.0, 0.0));
    float n001 = dimblendRiftHash(cell + vec3(0.0, 0.0, 1.0));
    float n101 = dimblendRiftHash(cell + vec3(1.0, 0.0, 1.0));
    float n011 = dimblendRiftHash(cell + vec3(0.0, 1.0, 1.0));
    float n111 = dimblendRiftHash(cell + vec3(1.0, 1.0, 1.0));
    float nx00 = mix(n000, n100, u.x);
    float nx10 = mix(n010, n110, u.x);
    float nx01 = mix(n001, n101, u.x);
    float nx11 = mix(n011, n111, u.x);
    return mix(mix(nx00, nx10, u.y), mix(nx01, nx11, u.y), u.z);
}

// Two-octave world-locked voxel fBM for the fracture edge; hitW is on the 1/8-block world grid.
float dimblendRiftWobble(vec3 hitW, float seconds) {
    return 0.68 * dimblendRiftNoise(hitW * 0.20 + vec3(0.0, seconds * 0.18, 0.0))
         + 0.32 * dimblendRiftNoise(hitW * 0.55 + vec3(0.0, seconds * 0.31, 0.0));
}

// One aperture against the already-resolved hit point: (x = 1 inside, y = torn-edge metric).
// Both apertures get the same hit point, the same fracture field and the same vocabulary, so the
// player's half-size peephole and the train's full doorway read as two holes in one tear.
vec2 dimblendRiftHole(float radial, vec3 hitW, float wobble, float open, float glitch,
                      float seconds) {
    float solidScale = smoothstep(0.20, 0.95, open);
    float solidEdge = solidScale * (0.74 + 0.38 * wobble);
    if (radial < solidEdge) {
        return vec2(1.0, abs(radial - solidEdge));
    }
    float fringe = min(1.0, solidEdge + 0.14 * max(solidScale, 0.25));
    if (radial < fringe && glitch > 0.001) {
        vec3 cell = floor(hitW * 12.0);
        float tick = floor(seconds * 10.0);
        float cellHash = dimblendRiftHash(cell + vec3(tick * 7.13, tick * 3.71, tick * 11.17));
        if (cellHash < glitch) {
            return vec2(1.0, 0.055);
        }
    }
    return vec2(0.0, 1.0);
}

// (x = 1 when this fragment is reached through the aperture, y = torn-edge glow weight)
vec2 dimblendEvalRift(vec3 p) {
    if (u_RiftCenter.w <= 0.002 && u_RiftCenter.x <= 0.002) {
        return vec2(0.0);
    }
    float distP = length(p);
    vec3 dir = p / max(distP, 1e-4);
    // The mask plane is the one-block wall's camera-facing face pushed 0.04 blocks towards the
    // camera, so its normal is only ever +-X: multiply it, never dot it. u_RiftPlane.yz therefore
    // carries the second aperture's centre instead of a normal that is always zero.
    float denom = dir.x * u_RiftPlane.x;
    if (denom <= 1e-4) {
        return vec2(0.0);
    }
    float tPlane = u_RiftPlane.w / denom;
    if (tPlane < 0.0 || distP < tPlane) {
        return vec2(0.0);
    }
    vec3 hitRel = dir * tPlane;
    vec2 radiiA = max(u_RiftRadii.yz, vec2(1e-3));
    vec2 radiiB = max(radiiA * max(u_RiftRadii.x, 1e-3), vec2(1e-3));
    vec2 dA = (hitRel.yz - u_RiftCenter.yz) / radiiA;
    vec2 dB = (hitRel.yz - u_RiftPlane.yz) / radiiB;
    float radialSqA = dot(dA, dA);
    float radialSqB = dot(dB, dB);
    bool inA = u_RiftCenter.w > 0.002 && radialSqA < 1.15 * 1.15;
    bool inB = u_RiftCenter.x > 0.002 && radialSqB < 1.15 * 1.15;
    if (!inA && !inB) {
        return vec2(0.0);
    }
    // World-locked 1/8-block voxel point right on the stationary mask plane.
    vec3 hitW = floor((hitRel + u_RiftCam.xyz) * 8.0) * 0.125;
    float wobble = dimblendRiftWobble(hitW, u_RiftStyle.w);
    float glitch = clamp(u_RiftRadii.w, 0.0, 0.35);
    vec2 primary = inA ? dimblendRiftHole(sqrt(radialSqA), hitW, wobble, u_RiftCenter.w, glitch,
                                         u_RiftStyle.w) : vec2(0.0, 1.0);
    vec2 secondary = inB ? dimblendRiftHole(sqrt(radialSqB), hitW, wobble, u_RiftCenter.x, glitch,
                                           u_RiftStyle.w) : vec2(0.0, 1.0);
    if (max(primary.x, secondary.x) < 0.5) {
        return vec2(0.0);
    }
    // Silhouette only. A "just behind the plane" surface term cannot be selective now that a real
    // wall sits 0.04 blocks behind it (it tinted the whole wall), so the rim is the torn edge.
    float silWidth = clamp(u_RiftCam.w * 0.20, 0.02, 0.30);
    float edge = primary.x + secondary.x > 1.5 ? max(primary.y, secondary.y) : min(primary.y, secondary.y);
    float silRim = 1.0 - smoothstep(0.0, silWidth, edge);
    // World-locked 1/16-block pinpricks: the fracture rim twinkles instead of glowing flat.
    float spark = step(0.985, dimblendRiftHash(floor(hitW * 16.0) + vec3(0.0, 0.0, floor(u_RiftStyle.w * 7.0))));
    return vec2(1.0, min(1.0, silRim + spark * silRim * 0.35));
}

bool dimblendRiftKeeps(int mode, bool nearSide, bool other) {
    if (mode == 1) {
        return nearSide && !other;
    }
    if (mode == 2) {
        return !nearSide && other;
    }
    if (mode == 3) {
        return !nearSide && !other;
    }
    if (mode == 4) {
        return nearSide && other;
    }
    return true;
}
// ---- end dimblend:rift-mask v2 -------------------------------------------------------------

void main() {
    // Capture derivatives while the whole quad is live so the mask cannot change atlas LOD
    // along the strip or the torn silhouette. Rejected fragments still skip both texture reads.
    vec2 atlasDx = dFdx(v_TexCoord);
    vec2 atlasDy = dFdy(v_TexCoord);
    vec2 lightDx = dFdx(v_Light);
    vec2 lightDy = dFdy(v_Light);

    // Complement of the Sodium near-real pass. Both bounds are camera-relative and half-open.
    if (u_RiftMode == 3 && (v_WorldRel.z < u_RiftStyle.x || v_WorldRel.z >= u_RiftStyle.y)) discard;
    vec2 rift = vec2(0.0);
    if (u_RiftMode != 0) {
        // Flat section centre first: the mirage is baked per 16-block section, and a section wall
        // coplanar with the mask plane must not flip side through interpolation jitter. The plane
        // normal is +-X only (u_RiftPlane.yz holds the second aperture centre), so x is multiplied.
        float dimblendSecDiff = v_SectionCenter.x * u_RiftPlane.x - u_RiftPlane.w;
        bool nearSide = abs(dimblendSecDiff) >= 7.5
                ? (dimblendSecDiff < 0.0)
                : (v_WorldRel.x * u_RiftPlane.x < u_RiftPlane.w);
        rift = dimblendEvalRift(v_WorldRel);
        if (!dimblendRiftKeeps(u_RiftMode, nearSide, rift.x > 0.5)) {
            discard;
        }
    }

    vec4 color = textureGrad(Sampler0, v_TexCoord, atlasDx, atlasDy) * v_Color * ColorModulator;
    if (u_AlphaCutoff > 0.0 && color.a < u_AlphaCutoff) {
        discard;
    }
    // The baker writes UV2; the lightmap still supplies the world lighting.
    color.rgb *= textureGrad(Sampler2, v_Light, lightDx, lightDy).rgb;

    float factor = v_FragDistance < FogEnd ? smoothstep(FogStart, FogEnd, v_FragDistance) : 1.0;
    // The tableau is an ellipse in (depth past the seam, |lateral Z|): full width right on the
    // seam, full depth straight ahead, invisible corners trimmed. The last blocks fade into the
    // horizon fog colour so the cut never shows, whatever the render distance is. Only the
    // far-side tableau (mode 3) is feathered.
    if (u_RiftMode == 3 && u_MirageBounds.w > 0.0) {
        float depthPastSeam = abs(v_WorldRel.x * u_RiftPlane.x - u_RiftPlane.w);
        float lateralZ = abs(v_WorldRel.z - u_MirageBounds.y);
        float normX = depthPastSeam / max(u_MirageBounds.x, 1.0);
        float normZ = lateralZ / max(u_MirageBounds.z, 1.0);
        float radial = length(vec2(normX, normZ));
        float featherFrac = clamp(u_MirageBounds.w / max(min(u_MirageBounds.x, u_MirageBounds.z), 1.0), 0.02, 0.35);
        float edgeFog = smoothstep(1.0 - featherFrac, 0.99, radial);
        factor = max(factor, edgeFog * edgeFog * (3.0 - 2.0 * edgeFog));
    }
    color.rgb = mix(color.rgb, FogColor.rgb, factor * FogColor.a);

    if ((u_RiftMode == 2 || u_RiftMode == 4) && rift.y > 0.01) {
        // Saturated far-lane colour on the outer ring; only the tight fracture core goes white.
        vec3 hot = mix(u_RiftStyle.rgb, vec3(1.0, 0.97, 0.92), smoothstep(0.75, 1.0, rift.y) * 0.6) * 1.30;
        color.rgb = mix(color.rgb, hot, rift.y * 0.85);
    }
    fragColor = color;
}
