// Lot L6 : la carte des nuages de l'écran (une texture au 1/PAS de l'écran) : 1 sous un nuage, 0 en plein soleil.
#ifdef GL_ES
precision highp float;
#endif

varying vec4 v_color;
varying vec2 v_texCoords;

uniform sampler2D u_texture;
uniform float u_pas;

// Lot L6 : les nuages qui passent (les mêmes taches que ciel.frag). u_nuageA : décalage (m), rotation ; u_nuageB : mètres par
// pixel, écrasement, taille de l'écran ; u_nuageC : vent (m/s), temps, couverture. Sous un nuage, le soleil ne fait plus
// d'ombre nette : tout prend une demi-ombre (NUAGE_OMBRE), la lumière diffuse.
uniform vec4 u_nuageA;
uniform vec4 u_nuageB;
uniform vec4 u_nuageC;

float n289(float x) {
    return x - floor(x / 289.0) * 289.0;
}

float nPermute(float x) {
    return n289((x * 34.0 + 1.0) * x);
}

float nHasard(vec2 n) {
    return nPermute(nPermute(n289(n.x)) + n289(n.y)) / 288.0;
}

float nBruit(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = nHasard(i), b = nHasard(i + vec2(1.0, 0.0)), c = nHasard(i + vec2(0.0, 1.0)), d = nHasard(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float nFbm(vec2 p) {
    return nBruit(p) * 0.55 + nBruit(p * 2.03 + 17.0) * 0.3 + nBruit(p * 4.01 + 41.0) * 0.15;
}

// 1 : un nuage cache le soleil à ce point de l'écran ; 0 : plein soleil.
float nuageEn(vec2 ecran) {
    if (u_nuageC.w <= 0.02) return 0.0;
    vec2 o = (ecran - u_nuageB.zw * 0.5) * u_nuageB.x / vec2(1.0, u_nuageB.y);
    vec2 w = u_nuageA.xy + vec2(u_nuageA.z * o.x + u_nuageA.w * o.y, -u_nuageA.w * o.x + u_nuageA.z * o.y);
    float passage = nFbm((w - u_nuageC.xy * u_nuageC.z) / 260.0);
    // Un nuage là où le bruit passe le seuil : plus le ciel est couvert, plus le seuil est bas (0,27 de nuages : 4 points sur 10
    // à l'ombre). Le bord est net (la texture, lue adoucie, donne une frange tramée de quelques pixels).
    float seuil = 0.62 - 0.35 * u_nuageC.w;
    return smoothstep(seuil - 0.004, seuil + 0.004, passage) * min(1.0, u_nuageC.w * 6.0);
}

void main() {
    float t = texture2D(u_texture, v_texCoords).a * v_color.a;
    gl_FragColor = vec4(nuageEn(gl_FragCoord.xy * u_pas) * t, 0.0, 0.0, 1.0);
}
