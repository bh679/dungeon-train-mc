#version 150

// The perk sky's tear along hidden blocks (ConstellationTearMask). Sampler0 is the mask: red where a
// hidden block was cut away, green where a block shows, black for sky and night. Every green pixel
// next to red gets the sky tear's white line; sparks gather just outside it. Keep the numbers in
// step with ConstellationTearMask.

uniform sampler2D Sampler0;
uniform vec2 ScreenSize;
uniform float LinePx;
uniform float SparkPx;
uniform float Time;
uniform float Alpha;
uniform float Solid; // above 0: one solid line this many line widths wide, and no sparks

in vec2 texCoord;

out vec4 fragColor;

const int DIRS = 8;
const float BAND = 3.5;      // how far out sparks reach, in line widths
const float MIDDLE = 1.5;    // where they are thickest, in line widths from the cut
const float FOCUS = 1.2;     // how fast they thin out, in line widths
const float SPARSEST = 0.04; // the share still lit at the band's outside
const float FLOW_RATE = 1.2; // trips a second
const float TRAVEL = 1.5;    // how far a spark drifts in one trip, in line widths

bool cutAt(vec2 px) {
    return textureLod(Sampler0, px / ScreenSize, 0.0).r > 0.5;
}

// The nearest cut pixel from px, looking out to reach in rings step apart; a big number when none.
float nearestCut(vec2 px, float reach, float step) {
    for (float r = step; r <= reach + 0.01; r += step) {
        for (int i = 0; i < DIRS; i++) {
            float a = 6.2831853 * (float(i) + 0.5 * mod(r / step, 2.0)) / float(DIRS);
            if (cutAt(px + r * vec2(cos(a), sin(a)))) return r;
        }
    }
    return 1.0e9;
}

float hash(vec2 p, float s) {
    return fract(sin(dot(p, vec2(12.9898, 78.233)) + s * 37.719) * 43758.5453);
}

void main() {
    vec4 m = textureLod(Sampler0, texCoord, 0.0);
    if (m.g < 0.5 || m.r > 0.5) discard;
    // Quick out: the mask's mip levels average the cut. At a level whose texels are at least twice a
    // band across, the box a band round this pixel touches at most 2x2 texels, one under each of its
    // corners: no cut in any of them, nothing to draw here.
    // No "?:" in this file: Veil reprints shaders without the brackets round one, which changes the sum.
    float band = BAND * LinePx;
    if (Solid > 0.0) band = Solid * LinePx;
    float lvl = ceil(log2(max(2.0, 2.0 * band)));
    bool near = false;
    for (int dx = -1; dx <= 1; dx += 2) {
        for (int dy = -1; dy <= 1; dy += 2) {
            if (textureLod(Sampler0, (gl_FragCoord.xy + vec2(dx, dy) * band) / ScreenSize, lvl).r > 0.0) near = true;
        }
    }
    if (!near) discard;

    if (Solid > 0.0) {
        if (nearestCut(gl_FragCoord.xy, band, max(1.0, band / 3.0)) > 1.0e8) discard;
        fragColor = vec4(1.0, 1.0, 1.0, Alpha);
        return;
    }

    float a = 0.0;
    if (nearestCut(gl_FragCoord.xy, LinePx, max(1.0, LinePx / 2.0)) < 1.0e8) {
        a = 1.0;
    } else {
        // sparks: one square per cell, all its pixels judged from the cell's middle
        vec2 cell = floor(gl_FragCoord.xy / SparkPx);
        float d = nearestCut((cell + 0.5) * SparkPx, BAND * LinePx, max(1.0, LinePx));
        if (d < 1.0e8) {
            float out_ = d / LinePx;
            float f = (out_ - MIDDLE) / FOCUS;
            float keep = max(SPARSEST, exp(-f * f));
            float trip = Time * FLOW_RATE - out_ / TRAVEL + hash(cell, 41.0);
            float k = floor(trip);
            if (hash(cell, 151.0 + k) < keep) a = sin(3.14159265 * (trip - k));
        }
    }
    if (a <= 0.0) discard;
    fragColor = vec4(1.0, 1.0, 1.0, a * Alpha);
}
