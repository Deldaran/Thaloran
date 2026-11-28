package com.deldaran.politics;

import com.deldaran.politics.planet.Terrain;
import java.util.List;

/**
 * Lot K5 : les bruits du monde, autour de ce que montre la caméra.
 * - Les pas : les quelques marcheurs les plus proches font sonner leurs pas, selon le sol (rue, neige, boue, herbe, eau, terre).
 * - Les gestes : une animation qui porte son=NOM@IMAGE (animations.txt) fait partir le son quand elle arrive à cette image.
 * - Les ambiances : vent, pluie, oiseaux le jour, grillons la nuit, feu près d'un incendie ; elles se lèvent et retombent en douceur.
 * Le volume baisse avec la distance (DEMI_DISTANCE, PORTEE) et le son passe à gauche ou à droite selon l'écran.
 */
public final class Bruits {
    private static final double RAYON_METRES = Terrain.RAYON_KM * 1000.0;
    /** À cette distance (m), un bruit n'a plus que la moitié de sa force ; au-delà de PORTEE, on ne l'entend plus. */
    static final double DEMI_DISTANCE = 7.0, PORTEE = 35.0;
    /** La distance (m) où un son est aux trois quarts à gauche ou à droite (le placement s'adoucit sans saturer). */
    static final double LARGEUR_STEREO = 10.0;
    /** Seuls les PAS_MAX marcheurs les plus proches, à moins de PORTEE_PAS mètres, font sonner leurs pas : une foule ne crépite pas. */
    static final int PAS_MAX = 4;
    static final double PORTEE_PAS = 15.0;
    /** Le temps (s) pour qu'une ambiance passe d'un volume à l'autre. */
    static final float LISSAGE = 1.5f;
    /** Les ambiances et leur volume du moment. */
    private static final String[] AMBIANCES = { "amb_vent", "amb_pluie", "amb_oiseaux", "amb_grillons", "amb_feu" };
    private final float[] volumes = new float[AMBIANCES.length];
    private final double[] est = new double[3], nord = new double[3];

    /**
     * À chaque image. cx, cy, cz : le centre de la vue (sur la sphère unité) ; proche : la vue est assez près du sol pour
     * entendre (sinon on coupe tout) ; feux : le nombre de cases qui brûlent autour.
     */
    public void mettreAJour(float delta, double cx, double cy, double cz, boolean proche, List<Personnage> personnages, Villages villages,
                            Meteo.Locale meteo, float nuit, int feux) {
        entend = proche;
        centre[0] = cx;
        centre[1] = cy;
        centre[2] = cz;
        if (!proche) {
            ambiances(delta, new float[AMBIANCES.length]);
            return;
        }
        repere(cx, cy, cz);
        choisirMarcheurs(cx, cy, cz, personnages);
        for (Personnage p : personnages) {
            double dx = (p.position[0] - cx) * RAYON_METRES, dy = (p.position[1] - cy) * RAYON_METRES, dz = (p.position[2] - cz) * RAYON_METRES;
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (d > PORTEE) {
                // Loin : on suit quand même ses pas et ses gestes, pour ne pas tout faire sonner d'un coup en s'approchant.
                p.pasSonne = p.pas();
                p.animationSonnee = p.animation;
                p.imageSonnee = p.animation != null ? p.imageAnimation() : -1;
                continue;
            }
            float force = (float) (1.0 / (1.0 + (d / DEMI_DISTANCE) * (d / DEMI_DISTANCE)));
            float pan = pan(dx, dy, dz);
            if (estMarcheur(p)) pas(p, force, pan, villages, meteo);
            else p.pasSonne = p.pas();
            geste(p, force, pan);
        }
        // Les ambiances : ce qu'on voudrait entendre maintenant.
        float jour = 1f - nuit, calme = 1f - Math.min(1f, meteo.pluie * 1.5f + meteo.orage);
        float vent = (float) Math.sqrt(meteo.ventEst * meteo.ventEst + meteo.ventNord * meteo.ventNord);
        float[] cible = new float[AMBIANCES.length];
        cible[0] = 0.12f + Math.min(0.5f, vent * 0.04f) + meteo.orage * 0.3f;
        cible[1] = Math.min(0.8f, meteo.pluie * 3f + meteo.orage * 0.4f);
        cible[2] = 0.35f * jour * calme * (meteo.temperature > 2f ? 1f : 0.2f);
        cible[3] = 0.3f * nuit * calme * (meteo.temperature > 10f ? 1f : 0f);
        cible[4] = Math.min(0.9f, feux * 0.02f);
        ambiances(delta, cible);
    }

    /** Gauche ou droite (-1 à 1), en douceur, pour un bruit décalé de (dx, dy, dz) mètres du centre de la vue. */
    private float pan(double dx, double dy, double dz) {
        double droite = dx * est[0] + dy * est[1] + dz * est[2], haut = dx * nord[0] + dy * nord[1] + dz * nord[2];
        double r = Personnage.rotationVue;
        double x = Math.cos(r) * droite - Math.sin(r) * haut;
        return (float) (x / Math.sqrt(x * x + LARGEUR_STEREO * LARGEUR_STEREO));
    }

    private boolean entend;
    private final double[] centre = new double[3];

    /**
     * Lot J2 : un bruit posé dans le monde (le cri d'une bête). Il n'a plus que la moitié de sa force à demi mètres, et l'on
     * ne l'entend plus au-delà de portee mètres.
     */
    public void entendre(double[] p, String nom, float volume, float hauteur, double demi, double portee) {
        if (!entend) return;
        double dx = (p[0] - centre[0]) * RAYON_METRES, dy = (p[1] - centre[1]) * RAYON_METRES, dz = (p[2] - centre[2]) * RAYON_METRES;
        double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (d > portee) return;
        float force = (float) (1.0 / (1.0 + (d / demi) * (d / demi)));
        Sons.effet(nom, volume * force, hauteur, pan(dx, dy, dz));
    }

    /** Les marcheurs dont on entend les pas à cette image (les plus proches). */
    private final Personnage[] marcheurs = new Personnage[PAS_MAX];
    private final double[] distances = new double[PAS_MAX];

    private void choisirMarcheurs(double cx, double cy, double cz, List<Personnage> personnages) {
        java.util.Arrays.fill(marcheurs, null);
        java.util.Arrays.fill(distances, Double.MAX_VALUE);
        for (Personnage p : personnages) {
            // Un cavalier ne marche pas : ce sont les sabots de sa monture qu'on entend (Betes).
            if (!p.enMarche || p.hauteurPortee > 0.0) continue;
            double dx = p.position[0] - cx, dy = p.position[1] - cy, dz = p.position[2] - cz;
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz) * RAYON_METRES;
            if (d > PORTEE_PAS || d >= distances[PAS_MAX - 1]) continue;
            // Insertion dans la petite liste triée.
            int k = PAS_MAX - 1;
            while (k > 0 && distances[k - 1] > d) {
                distances[k] = distances[k - 1];
                marcheurs[k] = marcheurs[k - 1];
                k--;
            }
            distances[k] = d;
            marcheurs[k] = p;
        }
    }

    private boolean estMarcheur(Personnage p) {
        for (Personnage m : marcheurs) if (m == p) return true;
        return false;
    }

    private void ambiances(float delta, float[] cible) {
        float pas = Math.min(1f, delta / LISSAGE);
        for (int k = 0; k < AMBIANCES.length; k++) {
            volumes[k] += (cible[k] - volumes[k]) * pas;
            Sons.boucle(AMBIANCES[k], volumes[k]);
        }
    }

    /** Un pas qui touche le sol : le son du sol, un peu plus fort en courant, un peu plus grave pour les grands. */
    private void pas(Personnage p, float force, float pan, Villages villages, Meteo.Locale meteo) {
        if (!p.enMarche) {
            p.pasSonne = p.pas();
            return;
        }
        int n = p.pas();
        if (n == p.pasSonne) return;
        p.pasSonne = n;
        String sol;
        if (p.profondeur > 0.05f) sol = "pas_eau";
        else if (meteo.neigeSol > 0.25f) sol = "pas_neige";
        else if (villages != null && villages.surRue(p.position[0], p.position[1], p.position[2])) sol = "pas_pierre";
        else if (meteo.mouille > 0.5f) sol = "pas_boue";
        else if (p.dansHerbe) sol = "pas_herbe";
        else sol = "pas_terre";
        float hauteur = (p.apparence.enfant ? 1.25f : 1f) * (0.94f + (float) Math.random() * 0.12f);
        Sons.effet(sol, force * 0.55f, hauteur, pan);
    }

    /** Un geste qui arrive à son image sonore (frapper l'enclume, abattre la hache, croiser le fer…). */
    private void geste(Personnage p, float force, float pan) {
        Animations.Animation a = p.animation;
        if (a == null || a.sons.isEmpty()) {
            p.animationSonnee = a;
            p.imageSonnee = -1;
            return;
        }
        int image = p.imageAnimation();
        // On sonne quand l'image change, ou quand une nouvelle animation commence (même à l'image 0).
        if (a == p.animationSonnee && image == p.imageSonnee) return;
        p.animationSonnee = a;
        p.imageSonnee = image;
        String son = a.son(image);
        if (son != null) Sons.effet(son, force, 0.95f + (float) Math.random() * 0.1f, pan);
    }

    /** Le repère local au centre de la vue : l'est et le nord (comme Traces). */
    private void repere(double x, double y, double z) {
        double n = Math.sqrt(x * x + y * y);
        if (n < 1e-9) n = 1e-9;
        est[0] = -y / n;
        est[1] = x / n;
        est[2] = 0.0;
        nord[0] = -z * est[1];
        nord[1] = z * est[0];
        nord[2] = x * est[1] - y * est[0];
    }

    /** En quittant le monde : plus d'ambiance. */
    public void taire() {
        java.util.Arrays.fill(volumes, 0f);
        Sons.silenceAmbiances();
    }
}
