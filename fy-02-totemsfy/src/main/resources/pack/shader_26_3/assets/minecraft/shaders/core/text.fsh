#version 330
#extension GL_ARB_separate_shader_objects : require

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
#include <minecraft:fog.glsl>
#endif

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:oit.glsl>

uniform sampler2D Sampler0;

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
#endif

layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec2 texCoord0;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

vec4 calculateFinalColor(vec4 color) {
    #ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
    #endif

    #if !defined(IS_SEE_THROUGH) && !defined(IS_GUI)

    #ifdef OIT_ACCUMULATE
    vec4 fogColor = vec4(FogColor.rgb * color.a, FogColor.a);
    #else
    vec4 fogColor = FogColor;
    #endif

    color = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, fogColor);
    #endif

    return color;
}

layout(location = 4) flat in int tfyId;
layout(location = 5) in vec2 tfyPos;
layout(location = 6) in float tfyFade;

vec3 tfyTheme(int id, int k) {
    if (id == 1) return k == 0 ? vec3(0.549, 1.000, 0.690) : vec3(0.071, 0.631, 0.314); // spring
    if (id == 2) return k == 0 ? vec3(0.490, 0.976, 1.000) : vec3(0.051, 0.498, 0.820); // wave
    if (id == 3) return k == 0 ? vec3(1.000, 1.000, 1.000) : vec3(0.961, 0.773, 0.259); // blessing
    if (id == 4) return k == 0 ? vec3(1.000, 0.604, 0.353) : vec3(0.761, 0.094, 0.027); // detonation
    if (id == 5) return k == 0 ? vec3(1.000, 0.882, 0.302) : vec3(0.878, 0.325, 0.122); // power
    if (id == 6) return k == 0 ? vec3(1.000, 0.961, 0.541) : vec3(0.357, 0.373, 0.937); // storm
    if (id == 7) return k == 0 ? vec3(0.910, 0.984, 1.000) : vec3(0.310, 0.659, 0.878); // frost
    if (id == 8) return k == 0 ? vec3(1.000, 0.824, 0.247) : vec3(0.890, 0.090, 0.039); // phoenix
    if (id == 9) return k == 0 ? vec3(0.816, 0.545, 1.000) : vec3(0.169, 0.039, 0.369); // singularity
    if (id == 10) return k == 0 ? vec3(0.486, 1.000, 0.796) : vec3(0.118, 0.349, 0.271); // ender
    if (id == 11) return k == 0 ? vec3(1.000, 0.812, 0.600) : vec3(0.627, 0.322, 0.176); // hearth
    if (id == 12) return k == 0 ? vec3(0.949, 1.000, 0.976) : vec3(0.561, 0.812, 0.753); // wind
    if (id == 13) return k == 0 ? vec3(1.000, 0.361, 0.478) : vec3(0.361, 0.000, 0.067); // vampire
    if (id == 14) return k == 0 ? vec3(0.902, 0.878, 0.831) : vec3(0.420, 0.357, 0.294); // pack
    if (id == 15) return k == 0 ? vec3(0.957, 0.945, 0.918) : vec3(0.612, 0.420, 0.290); // guardian
    if (id == 16) return k == 0 ? vec3(0.914, 0.933, 1.000) : vec3(0.478, 0.525, 0.722); // ghost
    if (id == 17) return k == 0 ? vec3(1.000, 0.702, 0.961) : vec3(0.482, 0.176, 0.545); // mirror
    if (id == 18) return k == 0 ? vec3(0.718, 1.000, 0.416) : vec3(0.231, 0.420, 0.071); // retribution
    if (id == 19) return k == 0 ? vec3(1.000, 0.780, 0.561) : vec3(0.353, 0.373, 0.400); // smith
    if (id == 20) return k == 0 ? vec3(0.788, 0.714, 1.000) : vec3(0.294, 0.231, 0.659); // gravity
    if (id == 21) return k == 0 ? vec3(0.776, 0.945, 0.208) : vec3(0.247, 0.357, 0.071); // plague
    if (id == 22) return k == 0 ? vec3(1.000, 0.937, 0.659) : vec3(0.541, 0.427, 0.106); // time
    if (id == 23) return k == 0 ? vec3(0.604, 0.420, 1.000) : vec3(0.043, 0.024, 0.125); // void
    if (id == 24) return k == 0 ? vec3(0.659, 1.000, 0.471) : vec3(0.122, 0.620, 0.239); // luck
    if (id == 25) return k == 0 ? vec3(0.969, 0.906, 0.757) : vec3(0.478, 0.290, 0.118); // archer
    if (id == 26) return k == 0 ? vec3(0.557, 0.549, 0.639) : vec3(0.078, 0.071, 0.122); // darkness
    return vec3(1.0);
}

// A burst: rays and a ring run outwards while the title fades out.
vec4 tfyEffect() {
    float r = length(tfyPos);
    float a = atan(tfyPos.y, tfyPos.x);
    float gone = 1.0 - clamp(tfyFade, 0.0, 1.0);
    float rays = pow(abs(sin(a * float(5 + tfyId % 7) + r * 2.0)), 6.0);
    float ring = smoothstep(0.22, 0.0, abs(r - gone * 1.5));
    float edge = smoothstep(0.55, 1.45, r);
    float strength = (edge * (0.65 + 0.35 * rays) + ring * 0.6) * clamp(tfyFade * 1.4, 0.0, 1.0);
    return vec4(mix(tfyTheme(tfyId, 1), tfyTheme(tfyId, 0), clamp(rays * 0.6 + ring, 0.0, 1.0)), clamp(strength, 0.0, 0.85));
}

void main() {
    if (tfyId > 0) {
        vec4 tfy = tfyEffect();
        if (tfy.a < 0.004) {
            discard;
        }
        #ifdef OIT_ALPHA_ONLY
        discard;
        #else
        fragColor = tfy;
        #endif
        return;
    }
    #ifdef IS_GRAYSCALE
    vec4 texColor = texture(Sampler0, texCoord0).rrrr;
    #else
    vec4 texColor = texture(Sampler0, texCoord0);
    #endif

    vec4 color = texColor * vertexColor * ColorModulator;

    if (color.a < 0.1) {
        discard;
    }

    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
    #else
    fragColor = calculateFinalColor(color);
    #endif
}
