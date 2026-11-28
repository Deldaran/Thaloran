// Lots L4 et L5 : la couleur de l'heure et le vignettage (u_mode 0, l'écran multiplié), le voile au loin (u_mode 1, posé
// par-dessus). Tramés (Bayer 4x4) à la taille des pixels du monde (u_pixel), comme le reste du pixel art.
#ifdef GL_ES
precision mediump float;
#endif

varying vec4 v_color;
varying vec2 v_texCoords;

uniform sampler2D u_texture;
uniform vec2 u_ecran;
uniform float u_pixel;
uniform float u_mode;
uniform vec3 u_teinte;
uniform float u_vignette;
uniform vec3 u_voile;
uniform float u_voileForce;

float bayer2(vec2 a) {
    a = floor(a);
    return fract(a.x / 2.0 + a.y * a.y * 0.75);
}

float bayer4(vec2 a) {
    return bayer2(0.5 * a) * 0.25 + bayer2(a);
}

void main() {
    vec2 a = floor(gl_FragCoord.xy / u_pixel);
    // La texture est blanche : on la lit pour que le shader garde u_texture (SpriteBatch le règle).
    float t = texture2D(u_texture, v_texCoords).a * v_color.a;
    if (u_mode < 0.5) {
        vec2 d = (gl_FragCoord.xy / u_ecran - 0.5) * vec2(u_ecran.x / u_ecran.y, 1.0);
        float v = u_vignette * smoothstep(0.42, 1.05, length(d));
        float vq = floor(v * 10.0 + bayer4(a)) / 10.0;
        gl_FragColor = vec4(mix(vec3(1.0), u_teinte * (1.0 - vq), t), 1.0);
    } else {
        float y = gl_FragCoord.y / u_ecran.y;
        float h = u_voileForce * smoothstep(0.55, 1.0, y);
        float hq = floor(h * 16.0 + bayer4(a)) / 16.0;
        gl_FragColor = vec4(u_voile * hq, hq) * t;
    }
}
