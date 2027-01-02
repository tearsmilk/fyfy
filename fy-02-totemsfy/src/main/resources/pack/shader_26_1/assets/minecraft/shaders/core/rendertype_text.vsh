#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <minecraft:sample_lightmap.glsl>

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;

uniform sampler2D Sampler2;

out float sphericalVertexDistance;
out float cylindricalVertexDistance;
out vec4 vertexColor;
out vec2 texCoord0;

// TotemsFy: text coloured (254, 1, N) becomes the full-screen effect of totem N
flat out int tfyId;
out vec2 tfyPos;
out float tfyFade;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    vertexColor = Color * sample_lightmap(Sampler2, UV2);
    texCoord0 = UV0;

    tfyId = 0;
    tfyPos = vec2(0.0);
    tfyFade = Color.a;
    ivec3 tfyColor = ivec3(Color.rgb * 255.0 + 0.5);
    if (tfyColor.r == 254 && tfyColor.g == 1) {
        int corner = gl_VertexID % 4;
        tfyId = tfyColor.b;
        tfyPos = vec2(corner < 2 ? -1.0 : 1.0, corner == 0 || corner == 3 ? 1.0 : -1.0);
        gl_Position = vec4(tfyPos * gl_Position.w, gl_Position.zw);
    } else if (tfyColor.r == 63 && tfyColor.g == 0 && tfyColor.b <= 64 && Position.z < 1000.0 && gl_Position.w == 1.0) {
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0); // the drop shadow of that text
    }
}
