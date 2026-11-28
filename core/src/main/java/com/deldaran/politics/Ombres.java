package com.deldaran.politics;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;

/**
 * Lot L1 : les ombres portées par le soleil.
 *
 * Le masque des ombres a un pixel par pixel du sol (le même cadre que RenduTuiles). Il ne dit pas seulement « ombre ou pas » :
 * il garde, pour chaque point du sol, le PLAFOND de l'ombre, la hauteur jusqu'à laquelle un objet posé là est à l'ombre. Le sol
 * (hauteur 0) est à l'ombre si le plafond est au-dessus de 0 ; un personnage, un mur, un toit le sont jusqu'au plafond. Ainsi
 * l'ombre d'une halle monte sur le mur de la maison voisine, et un passant qui y entre s'assombrit.
 *
 * Chaque chose debout est un prisme (un pied, une hauteur) : on balaie, dans le sens de l'ombre, les arêtes de son pied tournées
 * à l'opposé du soleil. Sur une arête, le plafond vaut la hauteur de la chose ; il descend en ligne droite jusqu'à 0 au bout de
 * l'ombre (là où le rayon rase le haut de la chose). On garde le plus haut plafond (mélange MAX) : deux ombres qui se croisent ne
 * font pas plus noir. Le pied lui-même n'est pas rempli : la face d'une chose tournée vers le soleil reste éclairée.
 *
 * Le masque est posé sur le sol avant les sprites (couleur multipliée par une teinte froide) ; les sprites le lisent eux-mêmes
 * (vegetation.frag). La pente du sol sous un personnage ou une bête raccourcit ou allonge son ombre et la décale à l'écran.
 */
public final class Ombres {
    private static final double RAYON_METRES = com.deldaran.politics.planet.Terrain.RAYON_KM * 1000.0;
    /** L'ombre d'un mètre de haut ne dépasse pas LONGUEUR_MAX mètres (le soleil rasant du matin et du soir). */
    public static final double LONGUEUR_MAX = 3.2;
    /** Le plafond est gardé de 0 à HAUTEUR_MAX mètres (sur 8 bits : 6 cm près). */
    public static final float HAUTEUR_MAX = 16f;
    /** La pénombre : sur PENOMBRE mètres sous le plafond, l'ombre est tramée (le bout des ombres, le haut d'un mur). */
    public static final float PENOMBRE = 0.3f;
    /** La force de l'ombre en plein soleil (0 : rien, 1 : la teinte pure) et sa teinte, froide (bleu-violet). */
    public static final float FORCE = 0.85f;
    public static final float[] TEINTE = { 0.42f, 0.46f, 0.66f };
    /** Le soleil sous SOLEIL_BAS (sinus de sa hauteur) ne fait plus d'ombre ; il en fait pleinement au-dessus de SOLEIL_HAUT. */
    public static final double SOLEIL_BAS = 0.0, SOLEIL_HAUT = 0.14;
    /** Un ciel couvert (0 à 1) efface l'ombre de COUVERT_EFFACE. */
    public static final float COUVERT_EFFACE = 0.5f;
    /** On rentre le pied d'un bâtiment de RETRAIT m : le pied d'un mur à l'ombre tombe dans l'ombre de ce mur. */
    public static final double RETRAIT = 0.12;
    /** Une pente ne peut pas raccourcir une ombre de plus de RACCOURCI_MAX (le rayon rasant qui rencontre un coteau). */
    private static final double RACCOURCI_MAX = 0.25;
    private static final int POINTS_CERCLE = 10;
    /** Les ombres portées sont-elles tracées (pour comparer, ou pour une machine trop lente) ? */
    public static boolean actif = true;
    /** Lot L4 : la teinte des ombres au soleil doré (plus bleue, plus violette : le ciel les éclaire seul). */
    public static final float[] TEINTE_DOREE = { 0.38f, 0.40f, 0.72f };

    // ------------------------------------------------------------ Lot L2 : l'occlusion ambiante
    /**
     * Le sol s'assombrit là où le ciel est caché : au pied des murs, sous les arbres, sous les pieds. Cela ne dépend pas du soleil :
     * on la voit aussi par temps couvert et la nuit. Elle est gardée dans le vert du masque (0 à 1, le plus fort l'emporte).
     */
    public static boolean occlusion = true;
    /** La force de l'occlusion la plus profonde, et sa teinte (un gris un peu froid). */
    public static final float AO_FORCE = 0.45f;
    public static final float[] AO_TEINTE = { 0.5f, 0.5f, 0.58f };
    /** La bande d'occlusion au pied d'un mur (m). */
    public static final double AO_BANDE = 1.1;

    private final ShapeRenderer formes = new ShapeRenderer(5000);
    private final SpriteBatch pinceau = new SpriteBatch();
    private final ShaderProgram poseur;
    private FrameBuffer masque;
    /** Lot L6 : la carte des nuages de l'écran, au 1/PAS_NUAGES, et le shader qui la calcule. */
    private final ShaderProgram calculNuages;
    private FrameBuffer carteNuages;
    private static final int PAS_NUAGES = 8;
    private boolean nuagesPrets;
    private int ecranL, ecranH;

    /** La projection d'un décalage au sol (mètres vers l'est, vers le nord) à l'écran (pixels) ; pixels par mètre d'altitude. */
    private double m00, m01, m10, m11, pixelsAltitude;
    /** Le sens de l'ombre au sol (unitaire) et sa longueur pour un mètre de haut, sur sol plat. */
    private double dirE, dirN, longueur;
    private float force;
    /** La chose en cours : son pied à l'écran, la pente du sol (m par m, vers l'est et le nord) et la longueur de son ombre. */
    private float baseX, baseY;
    private double penteE, penteN, longueurChose;
    private final double[] tangenteE = new double[3], tangenteN = new double[3];

    /** Les triangles de l'image : x, y, plafond (0 à 1) pour chacun des trois coins. */
    private float[] tampon = new float[9 * 4096];
    private int rempli;
    /** Lot L2 : les triangles de l'occlusion : x, y, occlusion (0 à 1) pour chacun des trois coins. */
    private float[] tamponAo = new float[9 * 4096];
    private int rempliAo;
    /** Lot L4 : la teinte des ombres à cette heure (divisée par la couleur du soleil, que l'étalonnage pose sur tout l'écran). */
    private final float[] teinte = { TEINTE[0], TEINTE[1], TEINTE[2] };
    private final float[] lumiere = new float[4];
    /** Lot L6 : le passage des nuages (Ciel.nuages), ou null. */
    public float[] nuages;
    private final double[] cercle = new double[POINTS_CERCLE * 2];
    private final Color c1 = new Color(), c2 = new Color(), c3 = new Color();

    /** Le sinus de la hauteur du soleil et la longueur de l'ombre d'un mètre, à cette image (pour la trace). */
    public double sinusSoleil, longueurOmbre;

    public Ombres() {
        poseur = new ShaderProgram(Gdx.files.internal("shaders/agrandir.vert"), Gdx.files.internal("shaders/ombre.frag"));
        if (!poseur.isCompiled()) throw new IllegalStateException(poseur.getLog());
        pinceau.setShader(poseur);
        calculNuages = new ShaderProgram(Gdx.files.internal("shaders/agrandir.vert"), Gdx.files.internal("shaders/nuage.frag"));
        if (!calculNuages.isCompiled()) throw new IllegalStateException(calculNuages.getLog());
    }

    /** Lot L4 : la teinte des ombres à cette heure. */
    public float[] teinte() {
        return teinte;
    }

    /** La force de l'ombre à cette image (0 : pas d'ombre). */
    public float force() {
        return force;
    }

    /** Le masque de cette image (null s'il n'y a pas d'ombre), pour les sprites qui le lisent. */
    public Texture masque() {
        return force > 0f && masque != null ? masque.getColorBufferTexture() : null;
    }

    /** Où le masque est posé à l'écran : x0, y0, largeur, hauteur (pixels). */
    public final float[] cadre = new float[4];

    /**
     * Au début de l'image. centre : le centre de la vue (sphère unité) ; est, nord : les axes de l'écran (comme Vegetation) ;
     * rayon : pixels par unité de sphère ; soleil : sa direction (sphère unité) ; couvert : 0 ciel clair … 1 couvert ;
     * pixelsAltitude : de combien de pixels le sol monte à l'écran pour un mètre d'altitude.
     */
    public void preparer(double[] centre, double[] est, double[] nord, double rayon, float ecrasement, double[] soleil, float couvert, double pixelsAltitude) {
        rempli = 0;
        rempliAo = 0;
        this.pixelsAltitude = pixelsAltitude;
        double cx = centre[0], cy = centre[1], cz = centre[2];
        double ex = -cy, ey = cx, n = Math.sqrt(ex * ex + ey * ey);
        if (n < 1e-9) {
            ex = 1.0;
            ey = 0.0;
            n = 1.0;
        }
        tangenteE[0] = ex / n;
        tangenteE[1] = ey / n;
        tangenteE[2] = 0.0;
        tangenteN[0] = -cz * tangenteE[1];
        tangenteN[1] = cz * tangenteE[0];
        tangenteN[2] = cx * tangenteE[1] - cy * tangenteE[0];
        double k = rayon / RAYON_METRES;
        m00 = dot(tangenteE, est) * k;
        m01 = dot(tangenteN, est) * k;
        m10 = dot(tangenteE, nord) * k * ecrasement;
        m11 = dot(tangenteN, nord) * k * ecrasement;
        force = 0f;
        sinusSoleil = 0.0;
        longueurOmbre = 0.0;
        // Lot L4 : la teinte des ombres suit l'heure ; elle est divisée par la couleur du soleil, posée ensuite sur tout l'écran.
        Etalonnage.couleur(soleil == null ? -1.0 : soleil[0] * cx + soleil[1] * cy + soleil[2] * cz, couvert, lumiere);
        for (int i = 0; i < 3; i++) teinte[i] = Math.min(1f, (TEINTE[i] + (TEINTE_DOREE[i] - TEINTE[i]) * lumiere[3]) / Math.max(0.3f, lumiere[i]));
        if (soleil == null || !actif) return;
        double sinus = soleil[0] * cx + soleil[1] * cy + soleil[2] * cz;
        double se = dot(soleil, tangenteE), sn = dot(soleil, tangenteN), h = Math.hypot(se, sn);
        sinusSoleil = sinus;
        if (sinus <= SOLEIL_BAS) return;
        if (h < 1e-9) {
            dirE = 0.0;
            dirN = -1.0;
            longueur = 0.0;
        } else {
            dirE = -se / h;
            dirN = -sn / h;
            longueur = Math.min(LONGUEUR_MAX, h / sinus);
        }
        longueurOmbre = longueur;
        double t = Math.max(0.0, Math.min(1.0, (sinus - SOLEIL_BAS) / (SOLEIL_HAUT - SOLEIL_BAS)));
        force = (float) (FORCE * t * t * (3.0 - 2.0 * t)) * (1f - COUVERT_EFFACE * Math.max(0f, Math.min(1f, couvert)));
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    // ------------------------------------------------------------ les formes

    /** La chose suivante : son pied à l'écran et la pente du sol sous elle (mètres par mètre vers l'est et le nord). */
    private void chose(float sx, float sy, double gE, double gN) {
        baseX = sx;
        baseY = sy;
        penteE = gE;
        penteN = gN;
        // Le sol qui monte dans le sens de l'ombre l'arrête plus tôt ; qui descend, l'allonge.
        double monte = gE * dirE + gN * dirN;
        longueurChose = longueur / Math.max(RACCOURCI_MAX, 1.0 + monte * longueur);
    }

    private float ecranX(double e, double n) {
        return (float) (baseX + m00 * e + m01 * n);
    }

    private float ecranY(double e, double n) {
        return (float) (baseY + m10 * e + m11 * n + pixelsAltitude * (penteE * e + penteN * n));
    }

    private void triangle(double e1, double n1, double h1, double e2, double n2, double h2, double e3, double n3, double h3) {
        if (rempli + 9 > tampon.length) tampon = java.util.Arrays.copyOf(tampon, tampon.length * 2);
        tampon[rempli++] = ecranX(e1, n1);
        tampon[rempli++] = ecranY(e1, n1);
        tampon[rempli++] = (float) Math.min(1.0, Math.max(0.0, h1 / HAUTEUR_MAX));
        tampon[rempli++] = ecranX(e2, n2);
        tampon[rempli++] = ecranY(e2, n2);
        tampon[rempli++] = (float) Math.min(1.0, Math.max(0.0, h2 / HAUTEUR_MAX));
        tampon[rempli++] = ecranX(e3, n3);
        tampon[rempli++] = ecranY(e3, n3);
        tampon[rempli++] = (float) Math.min(1.0, Math.max(0.0, h3 / HAUTEUR_MAX));
    }

    /**
     * Le prisme dont le pied est le polygone convexe p (n coins : est, nord, en mètres depuis le pied de la chose), haut de h.
     * On balaie ses arêtes à l'ombre ; plein : on remplit aussi le pied (au plafond h), pour une chose qui flotte (une couronne).
     */
    private void prisme(double[] p, int n, double h, boolean plein) {
        double se = dirE * longueurChose * h, sn = dirN * longueurChose * h;
        // Le sens du polygone (aire signée) : la normale sortante d'une arête en dépend.
        double aire = 0.0;
        for (int k = 0; k < n; k++) {
            int j = (k + 1) % n;
            aire += p[k * 2] * p[j * 2 + 1] - p[j * 2] * p[k * 2 + 1];
        }
        double sens = aire >= 0.0 ? 1.0 : -1.0;
        for (int k = 0; k < n; k++) {
            int j = (k + 1) % n;
            double ae = p[k * 2], an = p[k * 2 + 1], be = p[j * 2], bn = p[j * 2 + 1];
            // La normale sortante (à droite de l'arête pour un polygone dans le sens trigonométrique).
            double ne = (bn - an) * sens, nn = -(be - ae) * sens;
            if (ne * dirE + nn * dirN <= 0.0) continue;
            triangle(ae, an, h, be, bn, h, be + se, bn + sn, 0.0);
            triangle(ae, an, h, be + se, bn + sn, 0.0, ae + se, an + sn, 0.0);
        }
        if (plein) for (int k = 1; k + 1 < n; k++) triangle(p[0], p[1], h, p[k * 2], p[k * 2 + 1], h, p[k * 2 + 2], p[k * 2 + 3], h);
    }

    /** Un cylindre de rayon r, du sol (ou de bas, s'il flotte) jusqu'à haut. */
    private void cylindre(double r, double bas, double haut, boolean plein) {
        // Une couronne qui flotte : son ombre commence là où le rayon passe sous elle ; le plafond y vaut son épaisseur.
        double ce = dirE * longueurChose * bas, cn = dirN * longueurChose * bas;
        for (int k = 0; k < POINTS_CERCLE; k++) {
            double a = 2.0 * Math.PI * k / POINTS_CERCLE;
            cercle[k * 2] = ce + Math.cos(a) * r;
            cercle[k * 2 + 1] = cn + Math.sin(a) * r;
        }
        prisme(cercle, POINTS_CERCLE, haut - bas, plein);
    }

    /**
     * Un arbre de Vegetation (type FEUILLU…ROCHER, taille et mesures tirées de la graine comme dans arbre.frag).
     * sx, sy : son pied à l'écran.
     */
    public void arbre(float sx, float sy, int type, float graine) {
        chose(sx, sy, 0.0, 0.0);
        boolean porte = force > 0f;
        float taille = 0.8f + 0.45f * hasard(graine, 91f);
        switch (type) {
            case Vegetation.FEUILLU:
            case Vegetation.SOMBRE: {
                double hauteur = (2.0 + hasard(graine, 17f) * 1.2) * taille;
                double r = (2.2 + hasard(graine, 23f) * 1.0) * taille * (type == Vegetation.SOMBRE ? 1.15 : 1.0);
                // Sous la couronne, le ciel est caché : le sol y est plus sombre, surtout près du tronc.
                disqueAo(r * 0.75, 0.75);
                if (!porte) break;
                cylindre(0.3 * taille, 0.0, hauteur + r * 0.3, false);
                // La couronne, posée sur le tronc : un peu aplatie.
                cylindre(r * 0.9, hauteur, hauteur + r * 1.3, true);
                break;
            }
            case Vegetation.CONIFERE: {
                double hauteur = (7.0 + hasard(graine, 17f) * 4.0) * taille;
                double r = (1.7 + hasard(graine, 23f) * 0.6) * taille;
                disqueAo(r * 0.9, 0.85);
                if (!porte) break;
                cylindre(0.16 * taille, 0.0, 1.4, false);
                // Le cône : trois étages, de plus en plus étroits.
                double bas = 1.2, pas = (hauteur - bas) / 3.0;
                for (int k = 0; k < 3; k++) cylindre(r * (1.0 - k * 0.3), bas + k * pas, bas + (k + 1) * pas, true);
                break;
            }
            case Vegetation.MORT: {
                double hauteur = (3.5 + hasard(graine, 17f) * 2.0) * taille;
                disqueAo(0.6 * taille, 0.5);
                if (!porte) break;
                cylindre(0.18 * taille, 0.0, hauteur, false);
                cylindre(0.55 * taille, hauteur * 0.6, hauteur, true);
                break;
            }
            case Vegetation.BUISSON: {
                double r = (0.7 + hasard(graine, 23f) * 0.5) * taille;
                disqueAo(r * 1.15, 0.7);
                if (!porte) break;
                cylindre(r * 0.85, 0.0, r * 1.2, true);
                break;
            }
            default: {
                double r = (0.4 + hasard(graine, 23f) * 0.6) * taille;
                disqueAo(r * 1.15, 0.8);
                if (!porte) break;
                cylindre(r * 0.85, 0.0, r * 1.1, true);
                break;
            }
        }
    }

    /** Un corps debout (personnage, bête) de rayon r et haut de h, sur un sol de pente (gE, gN). Il ne s'ombre pas lui-même. */
    public void corps(float sx, float sy, double h, double r, double gE, double gN) {
        chose(sx, sy, gE, gN);
        // Lot L2 : sous les pieds, une petite tache d'occlusion (le corps cache le ciel au sol).
        disqueAo(r * 1.5, 0.8);
        if (force <= 0f) return;
        cylindre(r, 0.0, h, false);
    }

    private final double[] pied = new double[8];

    /**
     * Un bâtiment : ses murs (un prisme, pied rentré de RETRAIT), le faîte du toit (une lame le long du faîtage : la pente du toit
     * à l'ombre tombe dans son ombre quand le soleil est plus bas qu'elle), et la tour. Le plan est dans le repère est-nord local.
     */
    public void maison(float sx, float sy, Batiments.Plan pl) {
        int st = pl.style;
        if (st == Batiments.ARCHE || st == Batiments.PONTON || st == Batiments.AILES || st == Batiments.LOUP || st == Batiments.FEU || st == Batiments.ROUE_EAU) return;
        chose(sx, sy, 0.0, 0.0);
        double c = Math.cos(pl.angle), s = Math.sin(pl.angle);
        // Lot L2 : au pied des murs, une bande d'occlusion (la tour a la sienne).
        double ax = pl.largeur * 0.5, az = pl.profondeur * 0.5;
        boiteAo(c, s, -ax, ax, -az, az, 1.0);
        if (pl.tour) boiteAo(c, s, -ax - 2.9, -ax + 0.3, -1.6, 1.6, 1.0);
        if (force <= 0f) return;
        double dx = Math.max(0.05, pl.largeur * 0.5 - RETRAIT), dz = Math.max(0.05, pl.profondeur * 0.5 - RETRAIT), h = Math.max(0.3, pl.murs);
        boolean toit = st <= Batiments.HALLE || st == Batiments.TENTE;
        boite(c, s, -dx, dx, -dz, dz, h);
        if (toit) {
            double faite = h + pl.profondeur * 0.5 * Math.tan(pl.pente), l = dx + pl.debord;
            boite(c, s, -l, l, -0.08, 0.08, faite);
        }
        if (pl.tour) {
            double t0 = -dx - 2.9, t1 = -dx + 0.3, td = 1.6 - RETRAIT, ht = h + 4.5;
            boite(c, s, t0, t1, -td, td, ht);
            double m = (t0 + t1) * 0.5;
            boite(c, s, m - 0.5, m + 0.5, -0.5, 0.5, ht + 2.5);
        }
    }

    /** Une boîte du bâtiment (x le long de la largeur, z de la profondeur), haute de h. */
    private void boite(double c, double s, double x0, double x1, double z0, double z1, double h) {
        double[] xs = { x0, x1, x1, x0 }, zs = { z0, z0, z1, z1 };
        for (int k = 0; k < 4; k++) {
            pied[k * 2] = xs[k] * c + zs[k] * s;
            pied[k * 2 + 1] = xs[k] * s - zs[k] * c;
        }
        prisme(pied, 4, h, false);
    }

    // ------------------------------------------------------------ Lot L2 : les formes de l'occlusion

    private void triangleAo(double e1, double n1, double g1, double e2, double n2, double g2, double e3, double n3, double g3) {
        if (!occlusion) return;
        if (rempliAo + 9 > tamponAo.length) tamponAo = java.util.Arrays.copyOf(tamponAo, tamponAo.length * 2);
        tamponAo[rempliAo++] = ecranX(e1, n1);
        tamponAo[rempliAo++] = ecranY(e1, n1);
        tamponAo[rempliAo++] = (float) g1;
        tamponAo[rempliAo++] = ecranX(e2, n2);
        tamponAo[rempliAo++] = ecranY(e2, n2);
        tamponAo[rempliAo++] = (float) g2;
        tamponAo[rempliAo++] = ecranX(e3, n3);
        tamponAo[rempliAo++] = ecranY(e3, n3);
        tamponAo[rempliAo++] = (float) g3;
    }

    /** Un disque d'occlusion de rayon r : g au centre, rien au bord. */
    private void disqueAo(double r, double g) {
        for (int k = 0; k < POINTS_CERCLE; k++) {
            double a0 = 2.0 * Math.PI * k / POINTS_CERCLE, a1 = 2.0 * Math.PI * (k + 1) / POINTS_CERCLE;
            triangleAo(0.0, 0.0, g, Math.cos(a0) * r, Math.sin(a0) * r, 0.0, Math.cos(a1) * r, Math.sin(a1) * r, 0.0);
        }
    }

    /** La bande d'occlusion autour d'une boîte (x le long de la largeur, z de la profondeur) : g contre le mur, rien à AO_BANDE. */
    private void boiteAo(double c, double s, double x0, double x1, double z0, double z1, double g) {
        double[] xs = { x0, x1, x1, x0 }, zs = { z0, z0, z1, z1 };
        double[] pe = new double[4], pn = new double[4];
        for (int k = 0; k < 4; k++) {
            pe[k] = xs[k] * c + zs[k] * s;
            pn[k] = xs[k] * s - zs[k] * c;
        }
        // Les normales sortantes des quatre arêtes (dans le repère est-nord).
        double cx = (pe[0] + pe[2]) * 0.5, cn = (pn[0] + pn[2]) * 0.5;
        for (int k = 0; k < 4; k++) {
            int j = (k + 1) % 4;
            double de = pe[j] - pe[k], dn = pn[j] - pn[k], l = Math.hypot(de, dn);
            if (l < 1e-6) continue;
            double ne = dn / l, nn = -de / l;
            if (ne * ((pe[k] + pe[j]) * 0.5 - cx) + nn * ((pn[k] + pn[j]) * 0.5 - cn) < 0.0) {
                ne = -ne;
                nn = -nn;
            }
            double be = ne * AO_BANDE, bn = nn * AO_BANDE;
            triangleAo(pe[k], pn[k], g, pe[j], pn[j], g, pe[j] + be, pn[j] + bn, 0.0);
            triangleAo(pe[k], pn[k], g, pe[j] + be, pn[j] + bn, 0.0, pe[k] + be, pn[k] + bn, 0.0);
            // Le coin suivant : un éventail jusqu'à l'arête d'après.
            int m = (j + 1) % 4;
            double de2 = pe[m] - pe[j], dn2 = pn[m] - pn[j], l2 = Math.hypot(de2, dn2);
            if (l2 < 1e-6) continue;
            double ne2 = dn2 / l2, nn2 = -de2 / l2;
            if (ne2 * ((pe[j] + pe[m]) * 0.5 - cx) + nn2 * ((pn[j] + pn[m]) * 0.5 - cn) < 0.0) {
                ne2 = -ne2;
                nn2 = -nn2;
            }
            triangleAo(pe[j], pn[j], g, pe[j] + be, pn[j] + bn, 0.0, pe[j] + ne2 * AO_BANDE, pn[j] + nn2 * AO_BANDE, 0.0);
        }
        // Sous le bâtiment (caché, mais les coins rentrants restent pleins).
        triangleAo(pe[0], pn[0], g, pe[1], pn[1], g, pe[2], pn[2], g);
        triangleAo(pe[0], pn[0], g, pe[2], pn[2], g, pe[3], pn[3], g);
    }

    // ------------------------------------------------------------ le tracé

    /**
     * Trace les ombres de l'image dans le masque, puis le pose sur le sol (déjà dessiné à l'écran). x0, y0, e : où RenduTuiles
     * pose son cadre de vue et la taille d'un de ses pixels à l'écran ; l, h : sa taille en pixels.
     */
    public void dessiner(float x0, float y0, float e, int l, int h, int largeur, int hauteur) {
        cadre[0] = x0;
        cadre[1] = y0;
        cadre[2] = l * e;
        cadre[3] = h * e;
        nuagesPrets = false;
        if ((force <= 0f && rempliAo == 0) || l <= 0 || h <= 0) return;
        calculerNuages(largeur, hauteur);
        if (masque == null || masque.getWidth() != l || masque.getHeight() != h) {
            if (masque != null) masque.dispose();
            masque = new FrameBuffer(Pixmap.Format.RGBA8888, l, h, false);
            masque.getColorBufferTexture().setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        }
        masque.begin();
        Gdx.gl.glViewport(0, 0, l, h);
        Gdx.gl.glClearColor(0f, 0f, 0f, 0f);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
        // On garde le plus haut plafond : deux ombres qui se croisent ne font pas plus noir.
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_ONE, GL20.GL_ONE);
        Gdx.gl.glBlendEquation(GL_MAX);
        formes.getProjectionMatrix().setToOrtho2D(x0, y0, l * e, h * e);
        formes.updateMatrices();
        formes.begin(ShapeRenderer.ShapeType.Filled);
        for (int i = 0; i + 8 < rempli; i += 9) {
            c1.set(tampon[i + 2], 0f, 0f, 1f);
            c2.set(tampon[i + 5], 0f, 0f, 1f);
            c3.set(tampon[i + 8], 0f, 0f, 1f);
            formes.triangle(tampon[i], tampon[i + 1], tampon[i + 3], tampon[i + 4], tampon[i + 6], tampon[i + 7], c1, c2, c3);
        }
        // Lot L2 : l'occlusion, dans le vert (le mélange MAX la garde à part du plafond, dans le rouge).
        for (int i = 0; i + 8 < rempliAo; i += 9) {
            c1.set(0f, tamponAo[i + 2], 0f, 1f);
            c2.set(0f, tamponAo[i + 5], 0f, 1f);
            c3.set(0f, tamponAo[i + 8], 0f, 1f);
            formes.triangle(tamponAo[i], tamponAo[i + 1], tamponAo[i + 3], tamponAo[i + 4], tamponAo[i + 6], tamponAo[i + 7], c1, c2, c3);
        }
        formes.end();
        Gdx.gl.glBlendEquation(GL20.GL_FUNC_ADD);
        masque.end();
        Gdx.gl.glViewport(0, 0, largeur, hauteur);

        // Posé sur le sol : la couleur multipliée par la teinte de l'ombre.
        pinceau.getProjectionMatrix().setToOrtho2D(0f, 0f, largeur, hauteur);
        pinceau.setBlendFunction(GL20.GL_DST_COLOR, GL20.GL_ZERO);
        pinceau.begin();
        poseur.setUniformf("u_taille", l, h);
        poseur.setUniformf("u_teinte", teinte[0], teinte[1], teinte[2]);
        poseur.setUniformf("u_ao", occlusion ? AO_FORCE : 0f);
        poseur.setUniformf("u_aoTeinte", AO_TEINTE[0], AO_TEINTE[1], AO_TEINTE[2]);
        nuagesDans(poseur, 1);
        poseur.setUniformf("u_force", force);
        poseur.setUniformf("u_hauteurMax", HAUTEUR_MAX);
        poseur.setUniformf("u_penombre", PENOMBRE);
        pinceau.draw(masque.getColorBufferTexture(), x0, y0, l * e, h * e, 0, 0, l, h, false, true);
        pinceau.end();
        pinceau.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
    }

    private static final int GL_MAX = 0x8008;

    /**
     * Lot L6 : la carte des nuages de cette image, au 1/PAS_NUAGES de l'écran (le bruit des nuages ne se calcule qu'une fois par
     * texel, pas pour chaque pixel de chaque sprite). Rien s'il n'y a ni soleil ni nuages.
     */
    private void calculerNuages(int largeur, int hauteur) {
        if (nuages == null || force <= 0f || nuages[11] <= 0.02f) return;
        int l = Math.max(1, (largeur + PAS_NUAGES - 1) / PAS_NUAGES), h = Math.max(1, (hauteur + PAS_NUAGES - 1) / PAS_NUAGES);
        if (carteNuages == null || carteNuages.getWidth() != l || carteNuages.getHeight() != h) {
            if (carteNuages != null) carteNuages.dispose();
            carteNuages = new FrameBuffer(Pixmap.Format.RGBA8888, l, h, false);
            carteNuages.getColorBufferTexture().setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        }
        carteNuages.begin();
        Gdx.gl.glViewport(0, 0, l, h);
        pinceau.setShader(calculNuages);
        pinceau.getProjectionMatrix().setToOrtho2D(0f, 0f, l, h);
        pinceau.disableBlending();
        pinceau.begin();
        float[] n = nuages;
        calculNuages.setUniformf("u_pas", (float) PAS_NUAGES);
        calculNuages.setUniformf("u_nuageA", n[0], n[1], n[2], n[3]);
        calculNuages.setUniformf("u_nuageB", n[4], n[5], n[6], n[7]);
        calculNuages.setUniformf("u_nuageC", n[8], n[9], n[10], n[11]);
        pinceau.draw(blanc(), 0f, 0f, l, h);
        pinceau.end();
        pinceau.enableBlending();
        pinceau.setShader(poseur);
        carteNuages.end();
        Gdx.gl.glViewport(0, 0, largeur, hauteur);
        ecranL = largeur;
        ecranH = hauteur;
        nuagesPrets = true;
    }

    private Texture blanc;

    private Texture blanc() {
        if (blanc == null) {
            Pixmap p = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
            p.setColor(1f, 1f, 1f, 1f);
            p.fill();
            blanc = new Texture(p);
            p.dispose();
        }
        return blanc;
    }

    /** Lot L6 : la carte des nuages pour un shader qui a nuageEn (ombre.frag, vegetation.frag), sur l'unité de texture donnée. */
    public void nuagesDans(ShaderProgram sh, int unite) {
        sh.setUniformi("u_nuages", unite);
        if (!nuagesPrets) {
            sh.setUniformf("u_nuagesEcran", 1f, 1f, 0f);
            return;
        }
        carteNuages.getColorBufferTexture().bind(unite);
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0);
        sh.setUniformf("u_nuagesEcran", ecranL, ecranH, 1f);
    }

    /** Le hasard de arbre.frag (pour retrouver la taille de chaque arbre). */
    private static float hasard(float x, float y) {
        return permute(permute(mod289(x)) + mod289(y)) / 288f;
    }

    private static float mod289(float x) {
        return x - (float) Math.floor(x / 289f) * 289f;
    }

    private static float permute(float x) {
        return mod289((x * 34f + 1f) * x);
    }

    public void dispose() {
        formes.dispose();
        pinceau.dispose();
        poseur.dispose();
        calculNuages.dispose();
        if (masque != null) masque.dispose();
        if (carteNuages != null) carteNuages.dispose();
        if (blanc != null) blanc.dispose();
    }
}
