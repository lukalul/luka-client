#version 120
varying vec2 place;
varying vec2 spot;
void main() {
    place = gl_MultiTexCoord0.xy;
    // the same place in the map of the stars, which has no rim, in its pixels (see ShaderSky.STARS and RIM)
    vec2 cell = floor(place * vec2(3.0, 2.0));
    spot = (cell + (fract(place * vec2(3.0, 2.0)) * 768.0 - 2.0) / 764.0) * 384.0;
    gl_Position = gl_ModelViewProjectionMatrix * gl_Vertex;
}
