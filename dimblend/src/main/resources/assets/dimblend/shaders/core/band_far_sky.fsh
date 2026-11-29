#version 150

// Far-band sky fragment stage. u_InvViewProj is the inverse of projection * (rotation-only)
// model-view, so unprojecting NDC (xy, 1, 1) gives a camera-relative world direction. The same
// rift block as mirage_terrain.fsh decides which pixels belong to the far universe; the rest are
// discarded so the near sky shows through untouched.

uniform mat4 u_InvViewProj;
uniform vec3 u_Zenith;
uniform vec3 u_Horizon;
uniform float u_Stars;

in vec2 v_Ndc;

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
vec2 dimblendRiftHole(vec2 hitYZ, vec3 hitW, float wobble, float open, float glitch,
                      vec2 centre, vec2 radii, float seconds) {
    if (open <= 0.002) {
        return vec2(0.0, 1.0);
    }
    float radial = length((hitYZ - centre) / radii);
    if (radial >= 1.15) {
        return vec2(0.0, 1.0);
    }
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
    vec2 radiiB = radiiA * max(u_RiftRadii.x, 1e-3);
    // World-locked 1/8-block voxel point right on the stationary mask plane.
    vec3 hitW = floor((hitRel + u_RiftCam.xyz) * 8.0) * 0.125;
    float wobble = dimblendRiftWobble(hitW, u_RiftStyle.w);
    float glitch = clamp(u_RiftRadii.w, 0.0, 0.35);
    vec2 primary = dimblendRiftHole(hitRel.yz, hitW, wobble, u_RiftCenter.w, glitch,
                                    u_RiftCenter.yz, radiiA, u_RiftStyle.w);
    vec2 secondary = dimblendRiftHole(hitRel.yz, hitW, wobble, u_RiftCenter.x, glitch,
                                      u_RiftPlane.yz, radiiB, u_RiftStyle.w);
    if (max(primary.x, secondary.x) < 0.5) {
        return vec2(0.0);
    }
    // Silhouette only. A "just behind the plane" surface term cannot be selective now that a real
    // wall sits 0.04 blocks behind it (it tinted the whole wall), so the rim is the torn edge.
    float silWidth = clamp(u_RiftCam.w * 0.20, 0.02, 0.30);
    float silRim = 1.0 - smoothstep(0.0, silWidth, min(primary.y, secondary.y));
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
    vec4 farPoint = u_InvViewProj * vec4(v_Ndc, 1.0, 1.0);
    if (abs(farPoint.w) < 1e-6) {
        discard;
    }
    vec3 dir = normalize(farPoint.xyz / farPoint.w);
    vec2 rift = dimblendEvalRift(dir * 512.0);
    if (rift.x < 0.5) {
        discard;
    }

    float up = clamp(dir.y * 0.5 + 0.5, 0.0, 1.0);
    vec3 color = mix(u_Horizon, u_Zenith, up * up);
    if (u_Stars > 0.001) {
        // World-locked 1/220-radian star bins: rotating the camera never makes them slide.
        vec3 cell = floor(dir * 220.0);
        float star = pow(dimblendRiftHash(cell), 26.0);
        float twinkle = 0.65 + 0.35 * sin(u_RiftStyle.w * 1.7 + cell.x * 0.7 + cell.z * 1.3);
        color += vec3(0.85, 0.90, 1.0) * star * u_Stars * 2.2 * twinkle;
    }
    if (rift.y > 0.01) {
        // Saturated far-lane colour on the outer ring; only the tight fracture core goes white.
        vec3 hot = mix(u_RiftStyle.rgb, vec3(1.0, 0.97, 0.92), smoothstep(0.75, 1.0, rift.y) * 0.6) * 1.30;
        color = mix(color, hot, rift.y * 0.85);
    }
    fragColor = vec4(color, 1.0);
}
