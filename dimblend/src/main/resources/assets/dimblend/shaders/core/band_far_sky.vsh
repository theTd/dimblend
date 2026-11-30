#version 150

// Full-screen coverage. The fragment shader writes the ray/plane intersection depth.

in vec3 Position;

out vec2 v_Ndc;

void main() {
    v_Ndc = Position.xy;
    gl_Position = vec4(Position.xy, 0.999999, 1.0);
}
