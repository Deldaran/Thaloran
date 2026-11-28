package com.deldaran.politics;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;

/**
 * Lots L4 et L5 : la couleur de l'heure et les effets d'écran, posés sur le monde (après le ciel, avant l'interface).
 *
 * L4 : la lumière du soleil a une couleur. Haute dans le ciel, elle est presque blanche ; basse (le matin, le soir), elle est
 * dorée. L'écran entier est multiplié par cette couleur ; les ombres, elles, gardent une teinte froide (Ombres divise leur teinte
 * par cette couleur), si bien qu'au soir les pierres au soleil sont chaudes et les ombres bleues. Un ciel couvert ôte l'or et
 * refroidit un peu. La nuit et le crépuscule restent au ciel (Ciel.eclairage), qui n'ajoute plus son voile doré.
 *
 * L5 : un vignettage (les coins assombris) et un léger voile au loin (le haut de l'écran, plus éloigné en vue 3/4), tous deux
 * tramés à la taille des pixels du monde, comme le reste du pixel art. Pas de flou : il effacerait les pixels.
 */
public final class Etalonnage {
    /** Les lots L4 et L5 sont-ils posés (pour comparer) ? */
    public static boolean actif = true;
    /** La lumière d'un soleil haut, et d'un soleil au ras de l'horizon. */
    public static final float[] MIDI = { 1.0f, 0.985f, 0.95f }, DOREE = { 1.0f, 0.78f, 0.56f };
    /** La lumière d'un ciel couvert (un peu froide). */
    public static final float[] GRIS = { 0.93f, 0.95f, 1.0f };
    /** Le sinus de la hauteur du soleil sous lequel la lumière commence à dorer, et celui où elle l'est tout à fait. */
    public static final double DORE_DEBUT = 0.42, DORE_PLEIN = 0.05;
    /** La force du vignettage (dans les coins) et du voile au loin (en haut de l'écran). */
    public static final float VIGNETTE = 0.22f, VOILE = 0.06f;
    /** Le voile commence à cette hauteur de l'écran (0 en bas, 1 en haut) ; etalonnage.frag a la même. */
    private static final float VOILE_BAS = 0.55f;

    private final ShaderProgram shader;
    private final SpriteBatch pinceau = new SpriteBatch();
    private final Texture blanc;
    private final float[] couleur = new float[4];

    public Etalonnage() {
        shader = new ShaderProgram(Gdx.files.internal("shaders/agrandir.vert"), Gdx.files.internal("shaders/etalonnage.frag"));
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        pinceau.setShader(shader);
        Pixmap p = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        p.setColor(1f, 1f, 1f, 1f);
        p.fill();
        blanc = new Texture(p);
        p.dispose();
    }

    /**
     * La couleur de la lumière (r, g, b) et sa part dorée (dans [3], 0 à 1), pour un soleil dont la hauteur a ce sinus (négatif :
     * sous l'horizon) et un ciel couvert de 0 à 1. Sans étalonnage : blanc.
     */
    public static void couleur(double sinus, float couvert, float[] sortie) {
        double dore = lisse(DORE_DEBUT, DORE_PLEIN, sinus);
        // Sous l'horizon, l'or s'éteint (le ciel prend le relais, bleu puis nuit).
        dore *= 1.0 - lisse(0.0, -0.08, sinus);
        float c = Math.max(0f, Math.min(1f, couvert));
        dore *= 1.0 - 0.75 * c;
        for (int k = 0; k < 3; k++) {
            float v = (float) (MIDI[k] + (DOREE[k] - MIDI[k]) * dore);
            v += (GRIS[k] - v) * c * 0.8f;
            sortie[k] = actif ? v : 1f;
        }
        sortie[3] = (float) dore;
    }

    /**
     * Pose l'étalonnage sur l'écran. pixel : la taille d'un pixel du monde à l'écran ; sinus : la hauteur du soleil ; nuit : 0 le
     * jour, 1 la nuit (Ciel) ; brume : le brouillard (épaissit le voile).
     */
    public void dessiner(int largeur, int hauteur, float pixel, double sinus, float couvert, float nuit, float brume) {
        if (!actif) return;
        couleur(sinus, couvert, couleur);
        pinceau.getProjectionMatrix().setToOrtho2D(0f, 0f, largeur, hauteur);
        // La couleur de l'heure et le vignettage : l'écran multiplié.
        pinceau.setBlendFunction(GL20.GL_DST_COLOR, GL20.GL_ZERO);
        pinceau.begin();
        regler(largeur, hauteur, pixel);
        shader.setUniformf("u_mode", 0f);
        shader.setUniformf("u_teinte", couleur[0], couleur[1], couleur[2]);
        shader.setUniformf("u_vignette", VIGNETTE * (1f - 0.4f * nuit));
        pinceau.draw(blanc, 0f, 0f, largeur, hauteur);
        pinceau.end();
        // Le voile au loin : la couleur de l'air (bleutée le jour, dorée le soir, sombre la nuit), posée par-dessus.
        float jour = 1f - nuit;
        float r = (0.62f + 0.3f * couleur[3]) * (0.15f + 0.85f * jour), g = (0.72f + 0.05f * couleur[3]) * (0.15f + 0.85f * jour), b = (0.86f - 0.25f * couleur[3]) * (0.2f + 0.8f * jour);
        pinceau.setBlendFunction(GL20.GL_ONE, GL20.GL_ONE_MINUS_SRC_ALPHA);
        pinceau.begin();
        regler(largeur, hauteur, pixel);
        shader.setUniformf("u_mode", 1f);
        shader.setUniformf("u_voile", r, g, b);
        shader.setUniformf("u_voileForce", Math.min(0.35f, VOILE * (0.6f + 0.4f * jour) + brume * 0.15f));
        // Le voile ne touche que le haut de l'écran (au-dessus de VOILE_BAS) : on ne dessine que là.
        pinceau.draw(blanc, 0f, hauteur * VOILE_BAS, largeur, hauteur * (1f - VOILE_BAS));
        pinceau.end();
        pinceau.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
    }

    private void regler(int largeur, int hauteur, float pixel) {
        shader.setUniformf("u_ecran", largeur, hauteur);
        shader.setUniformf("u_pixel", Math.max(1f, pixel));
    }

    private static double lisse(double a, double b, double x) {
        double t = Math.max(0.0, Math.min(1.0, (x - a) / (b - a)));
        return t * t * (3.0 - 2.0 * t);
    }

    public void dispose() {
        shader.dispose();
        pinceau.dispose();
        blanc.dispose();
    }
}
