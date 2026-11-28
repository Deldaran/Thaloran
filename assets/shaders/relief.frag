#ifdef GL_ES
precision highp float;
#endif

uniform sampler2D u_texture;
uniform sampler2D u_palette;
uniform vec2 u_taille;
uniform vec2 u_camera;
uniform float u_temps;
// Lot L10 : l'altitude du cadre (la même que relief.vert), pour l'occlusion des creux et du pied des falaises.
uniform sampler2D u_hauteurs;
uniform float u_metresPixel;

varying vec2 v_plan;
varying float v_valide;
varying float v_pente;
varying float v_rangs;

const float DOUCE = 0.58;
const float FORTE = 1.15;
const float RAIDE = 2.6;
const float CASCADE = 2.0;

float mod289(float x) {
    return x - floor(x / 289.0) * 289.0;
}

float permute(float x) {
    return mod289((x * 34.0 + 1.0) * x);
}

float hasard(vec2 n) {
    return permute(permute(mod289(n.x)) + mod289(n.y)) / 288.0;
}

float bayer2(vec2 a) {
    a = floor(a);
    return fract(a.x / 2.0 + a.y * a.y * 0.75);
}

float bayer4(vec2 a) {
    return bayer2(0.5 * a) * 0.25 + bayer2(a);
}

float altitude(vec2 p) {
    vec4 c = texture2D(u_hauteurs, (p + 0.5) / u_taille);
    vec3 o = floor(c.rgb * 255.0 + 0.5);
    return c.a > 0.5 ? (o.r * 65536.0 + o.g * 256.0 + o.b - 8388608.0) / 256.0 : -1e6;
}

// Lot L10 : la part du ciel cachée par le relief autour (0 à 1) : sur huit directions, à OCC_PRES et OCC_LOIN mètres, la pente
// du sol qui monte (au pied d'une falaise, au fond d'un vallon) ; rien sur une pente régulière ni sur une crête.
const float OCC_PRES = 1.6;
const float OCC_LOIN = 4.5;
const float OCC_FORCE = 0.3;
float occlusion(vec2 f) {
    float h0 = altitude(f);
    float somme = 0.0;
    for (int k = 0; k < 8; k++) {
        float a = float(k) * 0.785398;
        vec2 d = vec2(cos(a), sin(a));
        float e1 = (altitude(f + d * max(1.0, OCC_PRES / u_metresPixel)) - h0) / OCC_PRES;
        float e2 = (altitude(f + d * max(2.0, OCC_LOIN / u_metresPixel)) - h0) / OCC_LOIN;
        float e3 = (h0 - altitude(f - d * max(1.0, OCC_PRES / u_metresPixel))) / OCC_PRES;
        // Ce qui monte plus vite devant que derrière (le creux), pas la pente elle-même.
        somme += clamp(max(e1, e2) - max(e3, 0.0), 0.0, 1.5);
    }
    return clamp(somme / 8.0, 0.0, 1.0);
}

vec3 couleur(float colonne, float ligne) {
    return texture2D(u_palette, vec2((clamp(floor(colonne + 0.5), 0.0, 7.0) + 0.5) / 8.0, (ligne + 0.5) / 24.0)).rgb;
}

void main() {
    if (v_valide < 0.999) discard;
    vec2 f = floor(v_plan);
    vec4 c = texture2D(u_texture, (f + 0.5) / u_taille);
    if (c.a <= 0.0) discard;
    bool eau = mod(floor(c.b * 255.0 + 0.5), 2.0) > 0.5;
    float x = mod(f.x + u_camera.x, 289.0);
    if (eau && v_pente > CASCADE) {
        float filet = hasard(vec2(x, floor((v_rangs - u_temps * 24.0) / 3.0)));
        bool ecume = filet > 0.85;
        gl_FragColor = vec4(couleur(ecume ? 5.0 : 3.0 + filet * 2.5, ecume ? 14.0 : 13.0), 1.0);
        return;
    }
    if (!eau && v_pente > RAIDE) {
        float rang = floor(v_rangs);
        float strate = floor((rang + hasard(vec2(x, 7.0)) * 3.0) / 4.0);
        float bloc = hasard(vec2(floor((x + strate * 3.0) / 5.0), mod289(strate + 11.0)));
        float indice = 1.8 + bloc * 1.8;
        if (hasard(vec2(floor(x / 2.0), mod289(strate + 50.0))) < 0.12) indice -= 1.2;
        gl_FragColor = vec4(couleur(indice, 5.0), 1.0);
        return;
    }
    float teinte = v_pente > FORTE ? 0.8 : v_pente > DOUCE ? 0.9 : 1.0;
    // Lot L10 : le creux du relief s'assombrit (par quarts, tramé), seulement de près.
    if (!eau && u_metresPixel < 1.5) {
        float occ = floor(occlusion(f) * 4.0 + bayer4(f + 5.0)) / 4.0;
        teinte *= 1.0 - OCC_FORCE * occ * clamp((1.5 - u_metresPixel) / 0.7, 0.0, 1.0);
    }
    gl_FragColor = vec4(c.rgb * teinte, 1.0);
}
