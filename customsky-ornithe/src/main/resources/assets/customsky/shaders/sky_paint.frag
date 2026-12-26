#version 120
// Paints one tile of one side of the sky. Runs a few dozen times a second, not once per frame, so it may be expensive.
// Result: rgb = colour, a = how much of the stars shows through.
uniform vec3 corner;
uniform vec3 across;
uniform vec3 down;
uniform vec3 tone;
uniform float time;
uniform float scale;
uniform float look;
varying vec2 place;

float lattice(vec3 cell) {
    cell = mod(cell, 256.0);
    return fract(sin(dot(cell, vec3(41.31, 289.17, 97.73))) * 15731.743);
}

float smoothNoise(vec3 p) {
    vec3 cell = floor(p), f = p - cell;
    f = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    vec4 low = vec4(lattice(cell), lattice(cell + vec3(1.0, 0.0, 0.0)), lattice(cell + vec3(0.0, 1.0, 0.0)), lattice(cell + vec3(1.0, 1.0, 0.0)));
    vec4 high = vec4(lattice(cell + vec3(0.0, 0.0, 1.0)), lattice(cell + vec3(1.0, 0.0, 1.0)), lattice(cell + vec3(0.0, 1.0, 1.0)), lattice(cell + vec3(1.0, 1.0, 1.0)));
    vec4 slice = mix(low, high, f.z);
    vec2 line = mix(slice.xy, slice.zw, f.y);
    return mix(line.x, line.y, f.x);
}

// Each octave is turned a little, which hides the grid the noise is made on.
vec3 turned(vec3 p) {
    return vec3(0.80 * p.y + 0.60 * p.z, -0.80 * p.x + 0.36 * p.y - 0.48 * p.z, -0.60 * p.x - 0.48 * p.y + 0.64 * p.z);
}

float billows(vec3 p, int octaves) {
    float sum = 0.0, weight = 0.5, total = 0.0;
    for (int i = 0; i < 7; i++) {
        if (i >= octaves) break;
        sum += weight * smoothNoise(p);
        total += weight;
        weight *= 0.52;
        p = turned(p) * 2.03 + 11.7;
    }
    return sum / total;
}

// Thin bright lines where the noise crosses its middle.
float threads(vec3 p, int octaves) {
    float sum = 0.0, weight = 0.5, total = 0.0;
    for (int i = 0; i < 7; i++) {
        if (i >= octaves) break;
        float n = 1.0 - abs(smoothNoise(p) * 2.0 - 1.0);
        sum += weight * n * n;
        total += weight;
        weight *= 0.5;
        p = turned(p) * 2.11 + 5.3;
    }
    return sum / total;
}

// The same brightness in a neighbouring hue.
vec3 neighbour(vec3 c, float angle) {
    float s = sin(angle), k = cos(angle);
    vec3 grey = vec3((c.r + c.g + c.b) / 3.0);
    vec3 side = vec3(c.b - c.g, c.r - c.b, c.g - c.r) * 0.57735;
    return max(grey + (c - grey) * k + side * s, 0.0);
}

vec4 nebula(vec3 d) {
    vec3 p = d * 1.55 * scale;
    vec3 drift = vec3(0.31, -0.17, 0.23) * time;
    vec3 bend = vec3(billows(p + drift, 4), billows(p.yzx + 7.1 - drift, 4), billows(p.zxy + 19.4 + drift.zxy, 4)) - 0.5;
    vec3 q = p + bend * 2.4;
    vec3 curl = vec3(billows(q * 1.2 + 31.0 - drift, 4), billows(q.zxy * 1.2 + 3.7, 4), billows(q.yzx * 1.2 + 47.0 + drift, 4)) - 0.5;
    vec3 r = p + bend * 1.1 + curl * 1.7;
    float gas = billows(r * 1.2 + drift * 0.6, 6);
    float body = smoothstep(0.27, 0.66, gas);
    float veil = threads(r * 0.9 + 13.0, 5);
    float dust = smoothstep(0.48, 0.70, billows(r * 1.7 + 71.0, 5));

    vec3 warm = neighbour(tone, 0.55), cold = neighbour(tone, -0.45);
    vec3 mixed = mix(cold, tone, smoothstep(-0.12, 0.10, bend.x));
    mixed = mix(mixed, warm, smoothstep(0.00, 0.17, curl.y));
    vec3 c = cold * 0.045 + vec3(0.006, 0.007, 0.016);
    c += mixed * body * (0.20 + 0.42 * body);
    c += mix(mixed, vec3(1.0), 0.40) * pow(veil, 6.0) * body * 0.75;
    c += mix(warm, vec3(1.0), 0.55) * pow(smoothstep(0.54, 0.82, gas), 2.0) * 0.85;
    c *= 1.0 - 0.62 * dust;
    return vec4(c, 1.0 - 0.75 * body);
}

// Curtains of light: a stack of flat layers, each with the same thin ribbons, seen from below.
vec4 aurora(vec3 d) {
    float up = clamp(d.y, 0.0, 1.0);
    vec3 c = mix(vec3(0.012, 0.020, 0.040), vec3(0.004, 0.006, 0.016), up) + tone * 0.05 * pow(1.0 - abs(d.y), 5.0);
    float light = 0.0;
    if (d.y > 0.03) {
        vec3 top = neighbour(tone, 1.9);
        vec3 sum = vec3(0.0);
        for (int i = 0; i < 48; i++) {
            float h = (float(i) + 0.5) / 48.0;
            vec2 at = d.xz / (d.y + 0.10) * (1.0 + 0.75 * h) * 0.62 * scale;
            vec2 sway = vec2(smoothNoise(vec3(at * 0.7, time * 0.8)), smoothNoise(vec3(at.yx * 0.7 + 9.0, time * 0.7))) - 0.5;
            float along = smoothNoise(vec3(at.x * 1.15 + sway.x * 2.6, at.y * 0.42 + sway.y * 1.3, time * 0.5 + 3.0));
            float ribbon = max(1.0 - abs(along - 0.5) * 9.0, 0.0);
            float rays = smoothNoise(vec3(at * 9.0 + sway * 9.0, time * 1.8));
            float fade = smoothstep(0.0, 0.10, h) * (1.0 - h) * (1.0 - h);
            sum += mix(tone, top, smoothstep(0.10, 0.75, h)) * ribbon * ribbon * (0.35 + 0.95 * rays) * fade;
        }
        sum *= 0.23 * smoothstep(0.03, 0.30, d.y);
        light = clamp(sum.r + sum.g + sum.b, 0.0, 1.0);
        c += sum;
    }
    return vec4(c, 1.0 - 0.6 * light);
}

vec4 galaxy(vec3 d) {
    vec3 pole = normalize(vec3(0.62, 0.42, -0.66)), heart = normalize(cross(pole, vec3(0.2, 1.0, 0.35)));
    vec3 p = d * 2.4 * scale;
    float slow = time * 0.25;
    vec3 bend = vec3(billows(p + slow, 4), billows(p.yzx + 8.3, 4), billows(p.zxy + 21.0 - slow, 4)) - 0.5;
    float height = dot(d, pole) + bend.x * 0.22;
    float core = pow(max(dot(d, heart), 0.0), 4.0);
    float width = 0.17 + 0.15 * core;
    float far = height * height / (width * width);
    float band = exp(-far), haze = exp(-far * 0.13);
    float clumps = smoothstep(0.24, 0.72, billows(p * 2.0 + bend * 3.0, 7));
    float lanes = smoothstep(0.42, 0.74, threads(p * 0.95 + bend * 2.4 + 37.0, 6)) * exp(-far * 1.6);
    float knots = pow(smoothstep(0.50, 0.78, billows(p * 3.0 + 53.0 + bend * 2.0, 6)), 2.0);
    vec3 warm = mix(neighbour(tone, 0.9), vec3(1.0, 0.80, 0.58), 0.60), cold = mix(tone, neighbour(tone, -0.5), 0.5);
    vec3 c = vec3(0.006, 0.008, 0.018) + cold * 0.10 * haze * (0.5 + clumps);
    c += mix(cold, warm, clamp(core * 1.3 + 0.30 * band, 0.0, 1.0)) * band * (0.25 + clumps) * (0.75 + 1.6 * core);
    c += mix(neighbour(tone, 0.5), vec3(1.0), 0.25) * knots * band * 1.1;
    c *= 1.0 - 0.85 * lanes;
    return vec4(c, 1.0);
}

void main() {
    vec3 d = normalize(corner + across * place.x + down * place.y);
    vec4 sky = look < 0.5 ? nebula(d) : look < 1.5 ? aurora(d) : galaxy(d);
    vec3 c = 1.0 - exp(-sky.rgb * 1.7);
    // stored as a square root: dark skies need the fine steps
    float grain = fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233))) * 43758.5453) - 0.5;
    gl_FragColor = vec4(sqrt(c) + grain / 255.0, sky.a);
}
