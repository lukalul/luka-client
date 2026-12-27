#version 120
// Shows the painted sky every frame: two pictures blended into each other, and stars drawn sharp on top.
uniform sampler2D before;
uniform sampler2D after;
uniform sampler2D stars;
uniform float blend;
uniform float strength;
uniform float clock;
uniform float pixel;
uniform float bright;
uniform vec3 starLight;
// 1: added to what is there as light, so it carries its own strength
uniform float mixing;
varying vec2 place;
varying vec2 spot;

void main() {
    vec4 sky = mix(texture2D(before, place), texture2D(after, place), blend);
    vec3 c = sky.rgb * sky.rgb * bright;
    // the map holds the star near each of its pixels: the way to it, its size with its layer, its colour
    vec4 star = texture2D(stars, spot / vec2(1152.0, 768.0));
    vec2 off = star.xy * 4.0 - 1.5 - fract(spot);
    float away = dot(off, off);
    if (away < 2.6) {
        bool large = star.z >= 0.5;
        float z = fract(star.z * 1.9999), z2 = z * z;
        float size = (large ? 0.365 : 0.211) * (0.7 + 0.9 * z2);
        float radius = max(size, pixel);
        float shine = (0.10 + 0.90 * z2 * z2 * z2 * z) * (large ? 1.0 : 0.75);
        // a star smaller than a pixel keeps its light, not its size
        shine *= min(1.0, size * size / (radius * radius) + 0.35);
        shine *= 0.82 + 0.18 * sin(clock * (0.7 + 2.3 * fract(star.w * 37.0)) + star.w * 6.2832);
        c += mix(vec3(0.72, 0.83, 1.0), vec3(1.0, 0.86, 0.70), star.w) * starLight * shine * exp(-away / (radius * radius)) * sky.a;
    }
    // less than one step of colour, against bands
    c += (fract(dot(gl_FragCoord.xy, vec2(0.7548777, 0.5698403))) - 0.5) / 255.0;
    gl_FragColor = vec4(mixing > 0.5 ? max(c, 0.0) * strength : c, strength);
}
