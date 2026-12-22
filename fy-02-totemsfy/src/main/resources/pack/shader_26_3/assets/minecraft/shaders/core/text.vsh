#version 330
#extension GL_ARB_separate_shader_objects : require

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
#include <minecraft:fog.glsl>
#include <minecraft:sample_lightmap.glsl>
#endif

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
layout(location = 3) in ivec2 UV2;
#endif

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
uniform sampler2D Sampler2;
layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
#endif

layout(location = 2) out vec4 vertexColor;
layout(location = 3) out vec2 texCoord0;

// TotemsFy: text coloured (254, 1, N) becomes the full-screen effect of totem N
layout(location = 4) flat out int tfyId;
layout(location = 5) out vec2 tfyPos;
layout(location = 6) out float tfyFade;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    vertexColor = Color * sample_lightmap(Sampler2, UV2);
#else
    vertexColor = Color;
#endif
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
