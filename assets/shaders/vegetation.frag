#ifdef GL_ES
precision highp float;
#endif

uniform sampler2D u_texture;
uniform vec2 u_taille;
uniform float u_echelle;
uniform vec2 u_case;
uniform float u_temps;
uniform float u_vent;
uniform vec2 u_ventDir;
uniform float u_neige;

uniform float u_masque;
uniform vec4 u_silhouette;
uniform vec3 u_feu;

// Lot L1 : les ombres portées reçues. u_ombres : le masque des plafonds (Ombres), posé à l'écran sur u_ombreCadre (x0, y0,
// largeur, hauteur). u_recoit : 0 rien ; 1 un corps debout (son pied à l'écran : u_pied) ; 2 un bâtiment (la hauteur de chaque
// pixel dans u_hauteurs, au dixième de mètre). Un pixel est à l'ombre si le plafond, au point du sol sous lui, le dépasse.
uniform sampler2D u_ombres;
uniform sampler2D u_hauteurs;
uniform vec4 u_ombreCadre;
uniform float u_ombreForce;
uniform vec3 u_ombreTeinte;
uniform float u_ombreMax;
uniform float u_ombrePenombre;
uniform float u_recoit;
uniform float u_pied;
uniform float u_metresEcran;
uniform float u_cosInclinaison;
// Lot L3 : le reflet du soleil sur le bord d'un corps (personnage, bête) : u_soleilEcran, d'où vient le soleil dans l'image du
// sprite (x à droite, y vers le bas) ; u_reflet, sa force ; u_refletCouleur, la couleur du bord éclairé.
uniform vec2 u_soleilEcran;
uniform float u_reflet;
uniform vec3 u_refletCouleur;
// Lot L7 : la nuit, les vitres (vert de u_hauteurs) d'un bâtiment éclairé prennent la couleur u_vitre, à la force u_fenetres.
uniform float u_fenetres;
uniform vec3 u_vitre;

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

varying vec4 v_color;
varying vec2 v_texCoords;

vec4 lire(vec2 p) {
    vec2 base = floor(p);
    vec2 f = clamp((fract(p) - 0.5) * u_echelle + 0.5, 0.0, 1.0);
    return texture2D(u_texture, (base + f + 0.5) / u_taille);
}

float bayer2(vec2 a) {
    a = floor(a);
    return fract(a.x / 2.0 + a.y * a.y * 0.75);
}

float bayer4(vec2 a) {
    return bayer2(0.5 * a) * 0.25 + bayer2(a);
}

// Lot L3 : l'opacité du sprite en q, dans sa case (hors de la case : transparent).
float opaciteCase(vec2 q, vec2 p) {
    vec2 cel = floor((p + 0.5) / u_case);
    vec2 lo = cel * u_case, hi = lo + u_case - 1.0;
    if (q.x < lo.x || q.y < lo.y || q.x > hi.x || q.y > hi.y) return 0.0;
    return texture2D(u_texture, (floor(q) + 0.5) / u_taille).a;
}

// Lot L10 : l'occlusion au bas des murs : hauteur (m) où elle s'efface, force, teinte (celles du sol : Ombres.AO_FORCE, AO_TEINTE).
const float MUR_AO_HAUT = 0.9;
const float MUR_AO_FORCE = 0.45;
const vec3 MUR_AO_TEINTE = vec3(0.5, 0.5, 0.58);

vec4 ombrer(vec4 c, vec2 p) {
    if (u_recoit < 0.5 || u_ombreForce <= 0.0 || c.a < 0.5) return c;
    float z, sol, propre = 0.0;
    if (u_recoit < 1.5) {
        sol = u_pied;
        z = max(0.0, gl_FragCoord.y - u_pied) * u_metresEcran / u_cosInclinaison;
    } else {
        vec4 hv = texture2D(u_hauteurs, (floor(p) + 0.5) / u_taille);
        z = hv.r * 25.5;
        // Lot L9 : l'ombre propre du bâtiment (débord, cheminée, appentis…), tracée en le peignant.
        propre = step(0.5, hv.b);
        sol = gl_FragCoord.y - z * u_cosInclinaison / u_metresEcran;
    }
    vec2 uv = vec2((gl_FragCoord.x - u_ombreCadre.x) / u_ombreCadre.z, (sol - u_ombreCadre.y) / u_ombreCadre.w);
    float v = 0.0, ao = 0.0;
    if (uv.x >= 0.0 && uv.y >= 0.0 && uv.x <= 1.0 && uv.y <= 1.0) {
        vec4 masque = texture2D(u_ombres, uv);
        float plafond = masque.r * u_ombreMax;
        // Lot L10 : le bas des murs prend l'occlusion du sol à son pied (vert du masque), qui s'efface en montant.
        if (u_recoit > 1.5) ao = masque.g * (1.0 - smoothstep(0.0, MUR_AO_HAUT, z));
        float m = clamp((plafond - z) / u_ombrePenombre, 0.0, 1.0);
        v = m > 0.99 ? 1.0 : (m > 0.0 && bayer4(floor(p)) < m ? 1.0 : 0.0);
    }
    bool nuage = nuageEn(vec2(gl_FragCoord.x, sol)) > bayer4(floor(p) + 7.0);
    if (nuage) v = NUAGE_OMBRE;
    v = max(v, propre);
    // Lot L3 : au soleil, le bord d'un corps tourné vers lui s'éclaire ; le bord opposé s'assombrit un peu.
    if (u_recoit < 1.5 && u_reflet > 0.0 && v < 0.5) {
        vec2 d = u_soleilEcran * 1.5;
        if (opaciteCase(p + d, p) < 0.5) c.rgb *= mix(vec3(1.0), u_refletCouleur, u_reflet);
        else if (opaciteCase(p - d, p) < 0.5) c.rgb *= 1.0 - 0.16 * u_reflet;
    }
    c.rgb *= mix(vec3(1.0), u_ombreTeinte, v * u_ombreForce);
    if (ao > 0.0) c.rgb *= mix(vec3(1.0), MUR_AO_TEINTE, floor(ao * MUR_AO_FORCE * 5.0 + bayer4(floor(p) + 3.0)) / 5.0);
    return c;
}

// Lot L7 : la nuit, les vitres d'un bâtiment éclairé (après les ombres : la nuit, il n'y en a pas).
vec4 allumer(vec4 c, vec2 p) {
    if (u_recoit > 1.5 && u_fenetres > 0.0 && c.a > 0.5 && texture2D(u_hauteurs, (floor(p) + 0.5) / u_taille).g > 0.5) {
        // Un peu de lumière qui vacille derrière la vitre, plus claire au milieu.
        float h = fract(sin(dot(floor(p / 4.0), vec2(12.9898, 78.233))) * 43758.5453);
        c.rgb = mix(c.rgb, u_vitre * (0.82 + 0.18 * h) * (0.93 + 0.07 * sin(u_temps * 2.3 + h * 17.0)), u_fenetres);
    }
    return c;
}

vec4 finir(vec4 c) {
    if (u_masque > 0.5 && c.a < 0.5) discard;
    if (u_silhouette.a > 0.0) {
        if (c.a < 0.5) discard;
        return u_silhouette;
    }
    return c;
}

bool cape(vec4 c) {
    return abs(c.a * 255.0 - 254.0) < 0.5;
}

void main() {
    vec2 p = v_texCoords * u_taille - 0.5;
    float force = v_color.g;
    vec2 cellule = floor(v_texCoords * u_taille / u_case);
    if (v_color.b > 0.5) {
        vec2 local = v_texCoords * u_taille - cellule * u_case;
        if (v_color.b > 0.9) {
            float brin = floor(fract(sin(floor(local.x) * 12.9898) * 43758.5453) * 4.0);
            if (local.y > u_case.y - 7.0 - brin) discard;
        }
        float bas = clamp((local.y / u_case.y - 0.3) / 0.6, 0.0, 1.0);
        float phase = v_color.r * 6.2831853;
        float onde = sin(u_temps * (2.2 + u_vent * 0.1) + phase - local.y * 0.12) + 0.4 * sin(u_temps * 5.3 + phase * 3.0 - local.y * 0.3);
        float souffle = clamp(u_vent / 15.0, 0.0, 1.0);
        float pousse = bas * clamp(0.4 + souffle * 1.4 + (0.6 + souffle * 0.8) * onde, -1.5, 3.0);
        vec2 sens = length(u_ventDir) > 0.01 ? u_ventDir : vec2(1.0, 0.0);
        vec2 decalage = floor(vec2(sens.x, -sens.y * 0.6) * pousse + 0.5);
        vec2 q = vec2(clamp(p.x - decalage.x, cellule.x * u_case.x, (cellule.x + 1.0) * u_case.x - 1.0), clamp(p.y - decalage.y, cellule.y * u_case.y, (cellule.y + 1.0) * u_case.y - 1.0));
        vec4 c1 = lire(q);
        vec4 c0 = lire(p);
        vec4 c = cape(c1) ? c1 : cape(c0) ? lire(p + vec2(0.0, u_taille.y * 0.5)) : c0;
        if (c.a > 0.9) c.a = 1.0;
        gl_FragColor = finir(ombrer(vec4(c.rgb, c.a * v_color.a), p));
        return;
    }
    if (force > 0.0) {
        float y = v_texCoords.y * u_taille.y - cellule.y * u_case.y;
        float h = 1.0 - y / u_case.y;
        float phase = v_color.r * 6.2831853;
        float onde = sin(u_temps * (1.1 + u_vent * 0.06) + phase) + 0.35 * sin(u_temps * 2.9 + phase * 2.0);
        float decalage = floor((0.5 + u_vent * 0.18) * force * h * h * onde + 0.5);
        p.x = clamp(p.x - decalage, cellule.x * u_case.x, (cellule.x + 1.0) * u_case.x - 1.0);
    }
    vec2 base = floor(p);
    vec4 c = lire(p);
    if (u_feu.x + u_feu.y + u_feu.z > 0.0 && c.a > 0.0) {
        vec2 px = floor(p);
        float bruit = fract(sin(dot(floor(px / 3.0), vec2(12.9898, 78.233))) * 43758.5453);
        float fin = fract(sin(dot(px, vec2(39.346, 11.135))) * 24634.6345);
        float haut = 1.0 - px.y / u_taille.y;
        float niveau = 1.0 - u_feu.y * 0.45 + (bruit - 0.5) * 0.12 * u_feu.y;
        if (haut > niveau) discard;
        if (haut > niveau - 0.08 && fin < u_feu.y * 0.55) discard;
        if (c.a <= 0.9) c.a *= 1.0 - u_feu.y * 0.6;
        if (c.a > 0.9) {
            float lum = dot(c.rgb, vec3(0.3, 0.55, 0.15));
            vec3 charbon = vec3(0.07, 0.055, 0.05) + lum * vec3(0.22, 0.19, 0.17);
            c.rgb = mix(c.rgb, charbon, clamp(u_feu.x * (0.7 + 0.5 * bruit), 0.0, 1.0));
            float vacille = 0.7 + 0.3 * sin(u_temps * 7.0 + bruit * 30.0);
            float bord = clamp(1.0 - (niveau - haut) * 5.0, 0.0, 1.0) * step(0.45, bruit) * step(0.05, u_feu.y);
            float ardent = clamp(step(1.0 - u_feu.z * 0.07, fin) * step(0.5, bruit) + bord, 0.0, 1.0);
            c.rgb += vec3(1.0, 0.38, 0.06) * u_feu.z * vacille * (0.08 + 0.75 * ardent);
        }
    }
    if (u_neige > 0.0 && force > 0.0 && c.a > 0.5) {
        float a1 = texture2D(u_texture, (base + vec2(0.5, -0.5)) / u_taille).a;
        float a2 = texture2D(u_texture, (base + vec2(0.5, -1.5)) / u_taille).a;
        float a3 = texture2D(u_texture, (base + vec2(0.5, -2.5)) / u_taille).a;
        float couche = a1 < 0.5 ? 1.0 : a2 < 0.5 ? 0.85 : a3 < 0.5 && u_neige > 0.5 ? 0.6 : 0.0;
        c.rgb = mix(c.rgb, vec3(0.9, 0.93, 0.98), couche * clamp(u_neige * 1.5, 0.0, 1.0));
    }
    // Lot L12 : l'opacité du sprite (le fondu d'un bâtiment) après les ombres, qui ne comptent que les pixels pleins.
    vec4 o = allumer(ombrer(c, p), p);
    o.a *= v_color.a;
    gl_FragColor = finir(o);
}
