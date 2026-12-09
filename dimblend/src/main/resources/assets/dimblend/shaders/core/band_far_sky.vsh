#version 150

// The quad covers the projected aperture bounds. The fragment shader writes the ray/plane intersection depth.

in vec3 Position;
uniform vec4 u_NdcBounds;

out vec2 v_Ndc;

void main() {
    v_Ndc = mix(u_NdcBounds.xy, u_NdcBounds.zw, Position.xy * 0.5 + 0.5);
    gl_Position = vec4(v_Ndc, 0.999999, 1.0);
}
