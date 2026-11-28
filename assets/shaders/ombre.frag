// Lot L1 : les ombres portées par le soleil, posées sur le sol.
// Le masque (rouge) garde le plafond de l'ombre (0 à u_hauteurMax mètres) ; un pixel par pixel du sol. Le sol est à l'ombre
// si le plafond est au-dessus de lui ; sur les u_penombre derniers mètres (le bout des ombres), elle est tramée (Bayer 4x4),
// comme le reste du pixel art. La couleur de l'écran est multipliée par une teinte froide.
#ifdef GL_ES
precision mediump float;
#endif

varying vec4 v_color;
varying vec2 v_texCoords;

uniform sampler2D u_texture;
uniform vec2 u_taille;
uniform vec3 u_teinte;
uniform float u_force;
uniform float u_hauteurMax;
uniform float u_penombre;
// Lot L2 : l'occlusion ambiante (vert du masque, 0 à 1), sa force et sa teinte.
uniform float u_ao;
uniform vec3 u_aoTeinte;

// Lot L6 : les nuages qui passent. Ombres les calcule une fois par image dans une petite texture (u_nuages, rouge : 1 sous un
// nuage, 0 en plein soleil, adouci au bord) ; on la lit à la position de l'écran. Sous un nuage, le soleil ne fait plus d'ombre
// nette : tout prend une demi-ombre (NUAGE_OMBRE), la lumière diffuse.
uniform sampler2D u_nuages;
uniform vec3 u_nuagesEcran;
const float NUAGE_OMBRE = 0.42;

float nuageEn(vec2 ecran) {
    if (u_nuagesEcran.z < 0.5) return 0.0;
    return texture2D(u_nuages, ecran / u_nuagesEcran.xy).r;
}

float bayer2(vec2 a) {
    a = floor(a);
    return fract(a.x / 2.0 + a.y * a.y * 0.75);
}

float bayer4(vec2 a) {
    return bayer2(0.5 * a) * 0.25 + bayer2(a);
}

void main() {
    vec4 masque = texture2D(u_texture, v_texCoords);
    float plafond = masque.r * u_hauteurMax;
    vec2 q = floor(v_texCoords * u_taille);
    float m = clamp(plafond / u_penombre, 0.0, 1.0);
    float v = m > 0.99 ? 1.0 : (m > 0.0 && bayer4(q) < m ? 1.0 : 0.0);
    // Sous un nuage (tramé au bord) : la demi-ombre de la lumière diffuse, au soleil comme à l'ombre.
    if (u_force > 0.0 && nuageEn(gl_FragCoord.xy) > bayer4(q + 7.0)) v = NUAGE_OMBRE;
    float ao = floor(masque.g * u_ao * 5.0 + bayer4(q)) / 5.0;
    gl_FragColor = vec4(mix(vec3(1.0), u_teinte, v * u_force) * mix(vec3(1.0), u_aoTeinte, ao), 1.0);
}
