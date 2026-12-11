package com.fluidflow.app.render

/**
 * GLSL ES 3.00 shader sources for the fluid simulation.
 *
 * Every effect renders one full-screen quad. The vertex shader hands the
 * fragment stage the centre UV plus the four neighbour UVs used by the
 * Jacobi-style stencil operations.
 */
internal object Shaders {

    const val VERTEX = """#version 300 es
precision highp float;

layout(location = 0) in vec2 aPosition;

out vec2 vUv;
out vec2 vL;
out vec2 vR;
out vec2 vT;
out vec2 vB;

uniform vec2 uTexelSize;

void main() {
    vUv = aPosition * 0.5 + 0.5;
    vL = vUv - vec2(uTexelSize.x, 0.0);
    vR = vUv + vec2(uTexelSize.x, 0.0);
    vT = vUv + vec2(0.0, uTexelSize.y);
    vB = vUv - vec2(0.0, uTexelSize.y);
    gl_Position = vec4(aPosition, 0.0, 1.0);
}
"""

    const val SPLAT = """#version 300 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uTarget;
uniform float uAspect;
uniform vec3 uColor;
uniform vec2 uPoint;
uniform float uRadius;

void main() {
    vec2 p = vUv - uPoint;
    p.x *= uAspect;
    float falloff = exp(-dot(p, p) / max(uRadius, 1e-7));
    vec3 base = texture(uTarget, vUv).xyz;
    fragColor = vec4(base + uColor * falloff, 1.0);
}
"""

    const val ADVECTION = """#version 300 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uVelocity;
uniform sampler2D uSource;
uniform vec2 uVelocityTexelSize;
uniform float uDt;
uniform float uDissipation;

void main() {
    vec2 velocity = texture(uVelocity, vUv).xy;
    vec2 coord = vUv - uDt * velocity * uVelocityTexelSize;
    vec4 result = texture(uSource, coord);
    fragColor = result / (1.0 + uDissipation * uDt);
}
"""

    const val DIVERGENCE = """#version 300 es
precision highp float;

in vec2 vUv;
in vec2 vL;
in vec2 vR;
in vec2 vT;
in vec2 vB;
out vec4 fragColor;

uniform sampler2D uVelocity;

void main() {
    float L = texture(uVelocity, vL).x;
    float R = texture(uVelocity, vR).x;
    float T = texture(uVelocity, vT).y;
    float B = texture(uVelocity, vB).y;
    vec2 C = texture(uVelocity, vUv).xy;

    // Wall boundaries: reflect the velocity into the solid cell.
    if (vL.x < 0.0) { L = -C.x; }
    if (vR.x > 1.0) { R = -C.x; }
    if (vT.y > 1.0) { T = -C.y; }
    if (vB.y < 0.0) { B = -C.y; }

    float divergence = 0.5 * (R - L + T - B);
    fragColor = vec4(divergence, 0.0, 0.0, 1.0);
}
"""

    const val CURL = """#version 300 es
precision highp float;

in vec2 vUv;
in vec2 vL;
in vec2 vR;
in vec2 vT;
in vec2 vB;
out vec4 fragColor;

uniform sampler2D uVelocity;

void main() {
    float L = texture(uVelocity, vL).y;
    float R = texture(uVelocity, vR).y;
    float T = texture(uVelocity, vT).x;
    float B = texture(uVelocity, vB).x;
    float vorticity = R - L - T + B;
    fragColor = vec4(0.5 * vorticity, 0.0, 0.0, 1.0);
}
"""

    const val VORTICITY = """#version 300 es
precision highp float;

in vec2 vUv;
in vec2 vL;
in vec2 vR;
in vec2 vT;
in vec2 vB;
out vec4 fragColor;

uniform sampler2D uVelocity;
uniform sampler2D uCurl;
uniform float uCurlStrength;
uniform float uDt;

void main() {
    float L = texture(uCurl, vL).x;
    float R = texture(uCurl, vR).x;
    float T = texture(uCurl, vT).x;
    float B = texture(uCurl, vB).x;
    float C = texture(uCurl, vUv).x;

    vec2 force = 0.5 * vec2(abs(T) - abs(B), abs(R) - abs(L));
    force /= length(force) + 1e-4;
    force *= uCurlStrength * C;
    force.y *= -1.0;

    vec2 velocity = texture(uVelocity, vUv).xy;
    velocity += force * uDt;
    velocity = clamp(velocity, vec2(-1000.0), vec2(1000.0));
    fragColor = vec4(velocity, 0.0, 1.0);
}
"""

    const val PRESSURE = """#version 300 es
precision highp float;

in vec2 vUv;
in vec2 vL;
in vec2 vR;
in vec2 vT;
in vec2 vB;
out vec4 fragColor;

uniform sampler2D uPressure;
uniform sampler2D uDivergence;

void main() {
    float L = texture(uPressure, vL).x;
    float R = texture(uPressure, vR).x;
    float T = texture(uPressure, vT).x;
    float B = texture(uPressure, vB).x;
    float divergence = texture(uDivergence, vUv).x;
    float pressure = (L + R + B + T - divergence) * 0.25;
    fragColor = vec4(pressure, 0.0, 0.0, 1.0);
}
"""

    const val GRADIENT_SUBTRACT = """#version 300 es
precision highp float;

in vec2 vUv;
in vec2 vL;
in vec2 vR;
in vec2 vT;
in vec2 vB;
out vec4 fragColor;

uniform sampler2D uPressure;
uniform sampler2D uVelocity;

void main() {
    float L = texture(uPressure, vL).x;
    float R = texture(uPressure, vR).x;
    float T = texture(uPressure, vT).x;
    float B = texture(uPressure, vB).x;
    vec2 velocity = texture(uVelocity, vUv).xy;
    velocity -= vec2(R - L, T - B);
    fragColor = vec4(velocity, 0.0, 1.0);
}
"""

    const val DISPLAY = """#version 300 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uTexture;

void main() {
    vec3 dye = texture(uTexture, vUv).rgb;
    // Soft filmic roll-off keeps bright trails from clipping to white.
    dye = 1.0 - exp(-dye * 1.45);

    vec2 centered = vUv - 0.5;
    float vignette = 1.0 - dot(centered * 1.05, centered * 1.05) * 1.15;
    vignette = clamp(vignette, 0.0, 1.0);

    vec3 background = mix(
        vec3(0.012, 0.016, 0.026),
        vec3(0.035, 0.048, 0.070),
        smoothstep(0.0, 1.0, vUv.y)
    );

    vec3 color = background + dye * vignette;
    // Slight ordered dither removes banding in the dark gradient.
    float noise = fract(sin(dot(vUv, vec2(12.9898, 78.233))) * 43758.5453);
    color += (noise - 0.5) * (1.0 / 255.0);

    fragColor = vec4(max(color, vec3(0.0)), 1.0);
}
"""
}
