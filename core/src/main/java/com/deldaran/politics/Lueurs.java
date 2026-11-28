package com.deldaran.politics;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;

/**
 * Lot L7 : les lumières de la nuit, hors incendies (qui ont les leurs). Les fenêtres s'allument au crépuscule, maison par maison,
 * selon l'heure : presque toutes le soir, de moins en moins dans la nuit, quelques-unes avant l'aube. La vitre allumée est peinte
 * dans le sprite du bâtiment (vegetation.frag, u_fenetres : elle reste cachée derrière un arbre ou un passant) ; son halo, flou,
 * est posé après le ciel et l'étalonnage, en lumière ajoutée (comme celui des incendies), pour briller dans le noir. Les feux de
 * camp ont aussi leur halo, qui vacille.
 *
 * Vegetation relève, en dessinant, les bâtiments éclairés et les feux (retenir) ; FirstScreen pose les halos (dessiner).
 */
final class Lueurs {
    /** La part des maisons éclairées selon l'heure (heure, part), interpolée. */
    static final float[][] PARTS = { { 0f, 0.15f }, { 4.5f, 0.08f }, { 6f, 0.35f }, { 7.5f, 0.1f }, { 17f, 0.6f }, { 19f, 0.85f }, { 22f, 0.75f }, { 23.5f, 0.3f }, { 24f, 0.15f } };
    /** Les fenêtres s'allument quand la nuit (Ciel.nuit) dépasse NUIT_DEBUT, pleinement à NUIT_PLEINE. */
    static final float NUIT_DEBUT = 0.05f, NUIT_PLEINE = 0.5f;
    /** La couleur des vitres et de leur halo, la force du halo ; le halo d'un feu de camp : rayon (m), couleurs, force. */
    static final float[] VITRE = { 1f, 0.7f, 0.34f }, HALO_FENETRE = { 1f, 0.6f, 0.25f };
    static final float FORCE_FENETRE = 0.4f;
    static final float RAYON_FEU = 8f, FORCE_FEU = 0.55f;

    private final SpriteBatch pinceau = new SpriteBatch(256);
    private Texture rond;
    /** Les halos de l'image : x, y, largeur, hauteur, force, sorte (0 fenêtres : texture[k] ; 1 feu). */
    private float[] halos = new float[64 * 6];
    private Texture[] textures = new Texture[64];
    private int n;
    private float temps;
    /** Ciel.nuit et l'heure locale, réglés avant le dessin des sprites. */
    float nuit;
    double heure;
    /** Pour l'essai : fenêtres et feux posés à la dernière image. */
    int fenetresVues, feuxVus;

    /** La force des fenêtres de ce bâtiment (0 : éteintes) : la nuit, et si la maison est de celles qui veillent à cette heure. */
    float fenetres(Batiments.Plan p) {
        if (p == null || p.ruine || p.style > Batiments.HALLE) return 0f;
        float k = Math.max(0f, Math.min(1f, (nuit - NUIT_DEBUT) / (NUIT_PLEINE - NUIT_DEBUT)));
        if (k <= 0f) return 0f;
        long g = p.graine * 0x9E3779B97F4A7C15L;
        g ^= g >>> 31;
        float tirage = (g >>> 40) / (float) (1L << 24);
        return tirage < part(heure) ? k : 0f;
    }

    static float part(double heure) {
        float h = (float) (((heure % 24.0) + 24.0) % 24.0);
        for (int i = 1; i < PARTS.length; i++) {
            if (h <= PARTS[i][0]) {
                float t = (h - PARTS[i - 1][0]) / (PARTS[i][0] - PARTS[i - 1][0]);
                return PARTS[i - 1][1] + (PARTS[i][1] - PARTS[i - 1][1]) * t;
            }
        }
        return PARTS[0][1];
    }

    void commencer(float delta) {
        temps = (temps + delta) % 1000f;
        n = 0;
        fenetresVues = 0;
        feuxVus = 0;
    }

    /** Un bâtiment dessiné en (x, y, l, h) à l'écran (échelle ep : pixels d'écran par pixel d'image), au pied (xs, ys). */
    void retenir(Batiments.Plan p, Batiments.Image im, float x, float y, float l, float h, float ep, float xs, float ys, double metresEcran) {
        if (nuit <= NUIT_DEBUT || p == null) return;
        if (p.style == Batiments.FEU) {
            float r = (float) (RAYON_FEU / metresEcran);
            ajouter(xs - r, ys - r * 0.65f + (float) (0.25 / metresEcran), r * 2f, r * 1.3f, FORCE_FEU, 1, null);
            feuxVus++;
            return;
        }
        float f = im.lueur != null ? fenetres(p) : 0f;
        if (f <= 0f) return;
        float m = Batiments.LUEUR_MARGE * ep;
        ajouter(x - m, y - m, l + 2f * m, h + 2f * m, f * FORCE_FENETRE, 0, im.lueur);
        fenetresVues++;
    }

    private void ajouter(float x, float y, float l, float h, float force, int sorte, Texture t) {
        if ((n + 1) * 6 > halos.length) {
            halos = java.util.Arrays.copyOf(halos, halos.length * 2);
            textures = java.util.Arrays.copyOf(textures, textures.length * 2);
        }
        float[] a = halos;
        a[n * 6] = x;
        a[n * 6 + 1] = y;
        a[n * 6 + 2] = l;
        a[n * 6 + 3] = h;
        a[n * 6 + 4] = force;
        a[n * 6 + 5] = sorte;
        textures[n] = t;
        n++;
    }

    /** Les halos, en lumière ajoutée, sur l'écran déjà étalonné. */
    void dessiner() {
        if (n == 0) return;
        if (rond == null) rond = disque();
        pinceau.getProjectionMatrix().setToOrtho2D(0f, 0f, Gdx.graphics.getBackBufferWidth(), Gdx.graphics.getBackBufferHeight());
        pinceau.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE);
        pinceau.begin();
        for (int i = 0; i < n; i++) {
            float x = halos[i * 6], y = halos[i * 6 + 1], l = halos[i * 6 + 2], h = halos[i * 6 + 3], f = halos[i * 6 + 4];
            if (halos[i * 6 + 5] == 0f) {
                float souffle = 0.92f + 0.08f * (float) Math.sin(temps * 1.3f + i * 2.1f);
                pinceau.setColor(HALO_FENETRE[0], HALO_FENETRE[1], HALO_FENETRE[2], f * souffle);
                pinceau.draw(textures[i], x, y, l, h, 0, 0, textures[i].getWidth(), textures[i].getHeight(), false, false);
            } else {
                float vacille = 0.82f + 0.18f * (float) (Math.sin(temps * 8.7 + i) * Math.sin(temps * 5.1 + i * 3.0));
                float k = Math.min(1f, (nuit - NUIT_DEBUT) / (NUIT_PLEINE - NUIT_DEBUT)) * vacille;
                pinceau.setColor(1f, 0.5f, 0.16f, f * k);
                pinceau.draw(rond, x, y, l, h);
                pinceau.setColor(1f, 0.72f, 0.35f, f * 0.8f * k);
                pinceau.draw(rond, x + l * 0.3f, y + h * 0.3f, l * 0.4f, h * 0.4f);
            }
        }
        pinceau.end();
        pinceau.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
    }

    /** Un disque blanc dont l'opacité tombe doucement vers le bord. */
    private static Texture disque() {
        int t = 64;
        Pixmap p = new Pixmap(t, t, Pixmap.Format.RGBA8888);
        p.setBlending(Pixmap.Blending.None);
        for (int j = 0; j < t; j++) {
            for (int i = 0; i < t; i++) {
                double d = Math.hypot(i + 0.5 - t / 2.0, j + 0.5 - t / 2.0) / (t / 2.0);
                double a = Math.max(0.0, 1.0 - d);
                p.drawPixel(i, j, 0xFFFFFF00 | (int) Math.round(a * a * 255.0));
            }
        }
        Texture x = new Texture(p);
        x.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        p.dispose();
        return x;
    }

    void dispose() {
        pinceau.dispose();
        if (rond != null) rond.dispose();
    }
}
