package com.deldaran.politics;

import com.deldaran.politics.planet.Terrain;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Lot J2 : les bêtes aux prés. Chaque pré (Villages.PRE) proche de la vue reçoit un troupeau de moutons, de vaches ou de
 * chevaux, selon sa graine ; leur nombre suit la surface du pré. Chaque bête broute, fait quelques pas, s'arrête, se couche
 * à la nuit, s'écarte quand on s'approche, et crie de temps en temps. Rien n'est sauvegardé : un troupeau se refait pareil
 * depuis sa graine quand on revient.
 */
public final class Betes {
    private static final double RAYON_METRES = Terrain.RAYON_KM * 1000.0;
    /** Un troupeau naît quand son pré est à moins de PORTEE m de la vue ; il est oublié au-delà de OUBLI m. */
    static final double PORTEE = 300.0, OUBLI = 450.0;
    /** On cherche les nouveaux prés toutes les RECHERCHE s. */
    static final float RECHERCHE = 1.0f;
    /** Par sorte (mouton, vache, cheval) : la surface de pré pour une bête (m²) et le nombre au plus par pré. */
    static final double[] SURFACE = { 90.0, 260.0, 350.0, 300.0 };
    static final int[] TROUPEAU_MAX = { 14, 8, 6, 4 };
    /** Par sorte : le pas (m/s), la longueur d'un cycle de pas (m), l'écart gardé avec les voisins (m), la distance où l'on fuit le joueur (m). */
    static final double[] VITESSE = { 0.55, 0.75, 0.95, 0.8 }, FOULEE = { 0.55, 1.2, 1.5, 1.0 }, ECART = { 0.75, 1.5, 1.7, 1.3 }, FUITE = { 3.0, 1.6, 2.6, 2.0 };
    /** Par sorte : jusqu'où la bête va chercher sa prochaine herbe (m). */
    static final double[] ERRANCE = { 4.0, 7.0, 12.0, 8.0 };
    /** Entre CRI_MIN et CRI_MAX s entre deux cris d'une même bête. */
    static final float CRI_MIN = 15f, CRI_MAX = 60f;
    /** Les bêtes se couchent quand la nuit dépasse leur seuil (entre NUIT_COUCHER et NUIT_COUCHER + 0,3). */
    static final float NUIT_COUCHER = 0.45f;
    /** Un cri s'entend à moitié à DEMI_CRI m, plus du tout au-delà de PORTEE_CRI m. */
    static final double DEMI_CRI = 14.0, PORTEE_CRI = 70.0;

    /** Le pas d'une bête : moitié de sa force à DEMI_PAS m, plus rien au-delà de PORTEE_PAS m. */
    static final double DEMI_PAS = 5.0, PORTEE_PAS = 22.0;
    /** Par sorte : le rayon (m) qu'une bête occupe ; on ne la traverse pas. */
    static final double[] RAYON = { 0.4, 0.65, 0.65, 0.5 };

    public static final int BROUTE = 0, DEBOUT = 1, MARCHE = 2, COUCHEE = 3;

    public static final class Bete {
        public final int sorte, pelage;
        final Random hasard;
        /** Dans le pré : le long (x) et en travers (z), en mètres depuis son centre ; cap : le sens du regard dans ce repère. */
        double x, z, cap, cibleX, cibleZ;
        public int etat;
        float temps, duree, foulee, cri, seuilNuit, hauteurCri;
        boolean fuit;
        /** Où la dessiner (sur la sphère unité), sa direction à l'écran et l'image de sa planche. */
        public final double[] position = new double[3];
        public int direction, image;
        /** Lot J3 : tenue par un berger (traite, tonte) encore tant de secondes : elle ne bouge pas. Sa place en mètres locaux du village. */
        float retenue;
        double la, lb;

        Bete(int sorte, int pelage, long graine) {
            this.sorte = sorte;
            this.pelage = pelage;
            hasard = new Random(graine);
            seuilNuit = NUIT_COUCHER + hasard.nextFloat() * 0.3f;
            hauteurCri = 0.9f + hasard.nextFloat() * 0.2f;
            cri = CRI_MIN * hasard.nextFloat() + 5f;
        }
    }

    private static final class Troupeau {
        Villages.Village village;
        /** Le pré : centre (a, b en mètres locaux du village), sens (cos, sin), demi-longueur, demi-largeur. */
        double a, b, cl, sl, dl, dw;
        Bete[] betes;
        int vu;
    }

    private final Map<Long, Troupeau> troupeaux = new HashMap<>();
    /** Les bêtes à dessiner à cette image. */
    public final List<Bete> visibles = new ArrayList<>();
    private float recherche;
    private int tour;
    private final double[] tmp = new double[3], local = new double[2];

    /**
     * À chaque image, quand la vue est près du sol. cx, cy, cz : le centre de la vue ; nuit : 0 le jour, 1 en pleine nuit ;
     * joueur : celui dont les bêtes s'écartent (peut être null).
     */
    public void mettreAJour(float delta, Villages villages, double cx, double cy, double cz, float nuit, boolean hiver, Personnage joueur, Bruits bruits) {
        visibles.clear();
        this.hiver = hiver;
        // L'hiver, les bêtes sont à l'étable : les prés restent vides jusqu'au printemps.
        if (villages == null || hiver) return;
        delta = Math.min(delta, 0.1f);
        recherche -= delta;
        if (recherche <= 0f) {
            recherche = RECHERCHE;
            chercher(villages, cx, cy, cz);
        }
        for (Troupeau t : troupeaux.values()) {
            // Le joueur dans le repère du pré.
            double jx = Double.NaN, jz = Double.NaN;
            if (joueur != null) {
                t.village.local(joueur.position[0], joueur.position[1], joueur.position[2], local);
                double da = local[0] - t.a, db = local[1] - t.b;
                jx = da * t.cl + db * t.sl;
                jz = -da * t.sl + db * t.cl;
            }
            for (Bete b : t.betes) {
                float foulee = b.foulee;
                vivre(b, t, delta, nuit, jx, jz);
                placer(b, t);
                visibles.add(b);
                if (b.etat == MARCHE) sabots(b, foulee, bruits);
                b.cri -= delta;
                if (b.cri <= 0f) {
                    b.cri = CRI_MIN + b.hasard.nextFloat() * (CRI_MAX - CRI_MIN);
                    // Couchée, une bête crie rarement.
                    if (bruits != null && (b.etat != COUCHEE || b.hasard.nextFloat() < 0.2f))
                        bruits.entendre(b.position, Peintre.NOMS_BETES[b.sorte], 0.8f, b.hauteurCri, DEMI_CRI, PORTEE_CRI);
                }
            }
        }
    }

    /** Le bruit des pas : quatre par cycle (deux pour un mouton, qui trottine sans bruit). */
    private static void sabots(Bete b, float avant, Bruits bruits) {
        if (bruits == null) return;
        int coups = b.sorte == Peintre.MOUTON ? 2 : 4;
        if ((int) (avant * coups) == (int) (b.foulee * coups) && b.foulee >= avant) return;
        String son = b.sorte == Peintre.MOUTON ? "pas_herbe" : "sabot";
        float hauteur = b.sorte == Peintre.VACHE ? 0.8f : b.sorte == Peintre.ANE ? 1.15f : b.sorte == Peintre.MOUTON ? 1.3f : 1f;
        bruits.entendre(b.position, son, b.sorte == Peintre.MOUTON ? 0.2f : 0.4f, hauteur * (0.95f + b.hasard.nextFloat() * 0.1f), DEMI_PAS, PORTEE_PAS);
    }

    // ------------------------------------------------------------ la monture du joueur

    private Bete monture;
    private final double[] avantMonture = new double[3];
    private boolean hiver;

    /**
     * La monture du joueur (sorte -1 : il va à pied). Elle est sous lui, tournée comme lui ; ses pattes vont selon le chemin
     * parcouru depuis l'image d'avant. À appeler après mettreAJour.
     */
    public void monter(Personnage joueur, int sorte, int pelage, float delta, Bruits bruits) {
        if (joueur == null || sorte < 0) {
            monture = null;
            return;
        }
        if (monture == null || monture.sorte != sorte || monture.pelage != pelage) {
            monture = new Bete(sorte, pelage, 77L);
            System.arraycopy(joueur.position, 0, avantMonture, 0, 3);
        }
        Bete b = monture;
        double dx = joueur.position[0] - avantMonture[0], dy = joueur.position[1] - avantMonture[1], dz = joueur.position[2] - avantMonture[2];
        double d = Math.sqrt(dx * dx + dy * dy + dz * dz) * RAYON_METRES;
        System.arraycopy(joueur.position, 0, avantMonture, 0, 3);
        System.arraycopy(joueur.position, 0, b.position, 0, 3);
        b.direction = joueur.direction;
        float avant = b.foulee;
        // Elle marche si le joueur a vraiment avancé (plus de 0,15 m/s) ; un bond de plus de 5 m est un saut, pas un pas.
        if (d > 0.15 * Math.max(delta, 1e-3) && d < 5.0) {
            b.etat = MARCHE;
            b.foulee = (float) ((b.foulee + d / FOULEE[sorte]) % 1.0);
            b.image = Peintre.IMAGE_MARCHE + (int) (b.foulee * Peintre.PAS_BETE) % Peintre.PAS_BETE;
            sabots(b, avant, bruits);
        } else {
            b.etat = DEBOUT;
            b.image = Peintre.IMAGE_DEBOUT;
        }
        visibles.add(b);
    }

    /** La bête qui porte le joueur (null s'il va à pied). */
    public Bete monture() {
        return monture;
    }

    /** Une bête du pré occupe-t-elle ce point (rayon r m autour) ? La monture ne compte pas. */
    public boolean bloque(double x, double y, double z, double r) {
        if (hiver) return false;
        for (Bete b : visibles) {
            if (b == monture) continue;
            double dx = (b.position[0] - x) * RAYON_METRES, dy = (b.position[1] - y) * RAYON_METRES, dz = (b.position[2] - z) * RAYON_METRES;
            double e = r + RAYON[b.sorte];
            if (dx * dx + dy * dy + dz * dz < e * e) return true;
        }
        return false;
    }

    /** Les prés proches : un troupeau pour chacun ; ceux qui sont loin (ou dont le pré a disparu) sont oubliés. */
    private void chercher(Villages villages, double cx, double cy, double cz) {
        tour++;
        for (int i = 0; i < villages.nombreVillages(); i++) {
            Villages.Village v = villages.village(i);
            if (v == null || v.champs.length == 0) continue;
            if (distance(v.x, v.y, v.z, cx, cy, cz) - v.rayonChamps * RAYON_METRES > OUBLI) continue;
            float[] c = v.champs;
            for (int k = 0; k + Villages.CHAMP - 1 < c.length; k += Villages.CHAMP) {
                if ((int) c[k + 6] != Villages.PRE) continue;
                v.monde(c[k], c[k + 1], tmp);
                double d = distance(tmp[0], tmp[1], tmp[2], cx, cy, cz);
                if (d > OUBLI) continue;
                long cle = melanger(v.ville * 1000003L + Float.floatToIntBits(c[k]) * 31L + Float.floatToIntBits(c[k + 1]));
                Troupeau t = troupeaux.get(cle);
                if (t == null) {
                    if (d > PORTEE) continue;
                    t = nouveau(v, c, k, cle);
                    troupeaux.put(cle, t);
                }
                t.village = v;
                t.vu = tour;
            }
        }
        for (Iterator<Troupeau> it = troupeaux.values().iterator(); it.hasNext();) if (it.next().vu != tour) it.remove();
    }

    /** Un troupeau tiré de la graine du pré : la sorte, le nombre, les pelages, les places de départ. */
    private static Troupeau nouveau(Villages.Village v, float[] c, int k, long cle) {
        Troupeau t = new Troupeau();
        t.village = v;
        t.a = c[k];
        t.b = c[k + 1];
        t.cl = c[k + 2];
        t.sl = c[k + 3];
        t.dl = c[k + 4];
        t.dw = c[k + 5];
        Random r = new Random(cle);
        double tirage = r.nextDouble();
        int sorte = tirage < 0.5 ? Peintre.MOUTON : tirage < 0.82 ? Peintre.VACHE : Peintre.CHEVAL;
        int n = (int) Math.max(2, Math.min(TROUPEAU_MAX[sorte], 4.0 * t.dl * t.dw / SURFACE[sorte]));
        int pelageTroupeau = r.nextInt(Peintre.PELAGES[sorte]);
        t.betes = new Bete[n];
        double mx = r.nextDouble() * 2.0 - 1.0, mz = r.nextDouble() * 2.0 - 1.0;
        for (int q = 0; q < n; q++) {
            int pelage;
            if (sorte == Peintre.MOUTON) {
                double p = r.nextDouble();
                pelage = p < 0.72 ? 0 : p < 0.88 ? 1 : 2;
            } else if (sorte == Peintre.VACHE) pelage = r.nextDouble() < 0.75 ? pelageTroupeau : r.nextInt(Peintre.PELAGES[sorte]);
            else pelage = r.nextInt(Peintre.PELAGES[sorte]);
            Bete b = new Bete(sorte, pelage, r.nextLong());
            // Les moutons partent groupés ; les autres, épars dans le pré.
            double etendue = sorte == Peintre.MOUTON ? 0.35 : 0.85;
            b.x = Math.max(-1.0, Math.min(1.0, (sorte == Peintre.MOUTON ? mx * 0.5 : 0.0) + (r.nextDouble() * 2.0 - 1.0) * etendue)) * (t.dl - 1.0);
            b.z = Math.max(-1.0, Math.min(1.0, (sorte == Peintre.MOUTON ? mz * 0.5 : 0.0) + (r.nextDouble() * 2.0 - 1.0) * etendue)) * (t.dw - 1.0);
            b.cap = r.nextDouble() * Math.PI * 2.0;
            b.etat = r.nextDouble() < 0.7 ? BROUTE : DEBOUT;
            b.duree = 2f + r.nextFloat() * 8f;
            t.betes[q] = b;
        }
        return t;
    }

    /** Une image de la vie d'une bête. jx, jz : le joueur dans le repère du pré (NaN s'il n'y en a pas). */
    private void vivre(Bete b, Troupeau t, float delta, float nuit, double jx, double jz) {
        Random r = b.hasard;
        int s = b.sorte;
        b.temps += delta;
        // Lot J3 : un berger la tient (traite, tonte) : elle reste debout, ou broute, sans bouger.
        if (b.retenue > 0f) {
            b.retenue -= delta;
            if (b.etat == MARCHE || b.etat == COUCHEE) attendre(b, DEBOUT, 4f, 8f);
            b.fuit = false;
            b.image = b.etat == BROUTE ? Peintre.IMAGE_BROUTE + ((int) (b.temps / 0.8f) % 2) : Peintre.IMAGE_DEBOUT;
            return;
        }
        boolean dort = nuit > b.seuilNuit;
        // Le joueur trop près : on se lève et on s'écarte (les vaches, placides, le laissent venir plus près).
        if (!Double.isNaN(jx)) {
            double dx = b.x - jx, dz = b.z - jz, d = Math.hypot(dx, dz);
            if (d < FUITE[s] && !b.fuit) {
                double loin = FUITE[s] * 1.6 + 1.0;
                if (d < 1e-3) {
                    dx = Math.cos(b.cap);
                    dz = Math.sin(b.cap);
                    d = 1.0;
                }
                aller(b, t, b.x + dx / d * loin, b.z + dz / d * loin);
                b.fuit = true;
                if (s == Peintre.MOUTON && r.nextFloat() < 0.3f) b.cri = 0f;
            }
        }
        switch (b.etat) {
            case BROUTE:
                b.image = Peintre.IMAGE_BROUTE + ((int) (b.temps / 0.8f) % 2);
                if (dort) coucher(b);
                else if (b.temps > b.duree) {
                    if (r.nextFloat() < 0.6f) errer(b, t);
                    else attendre(b, DEBOUT, 2f, 5f);
                }
                break;
            case DEBOUT:
                b.image = Peintre.IMAGE_DEBOUT;
                if (dort) coucher(b);
                else if (b.temps > b.duree) {
                    if (r.nextFloat() < 0.7f) attendre(b, BROUTE, 4f, 12f);
                    else errer(b, t);
                }
                break;
            case MARCHE: {
                double dx = b.cibleX - b.x, dz = b.cibleZ - b.z, d = Math.hypot(dx, dz);
                double pas = VITESSE[s] * (b.fuit ? 2.0 : 1.0) * delta;
                if (d <= pas || b.temps > 30f) {
                    b.fuit = false;
                    if (dort) coucher(b);
                    else attendre(b, BROUTE, 4f, 12f);
                    break;
                }
                b.x += dx / d * pas;
                b.z += dz / d * pas;
                b.cap = Math.atan2(dz, dx);
                b.foulee = (float) ((b.foulee + pas / FOULEE[s]) % 1.0);
                b.image = Peintre.IMAGE_MARCHE + (int) (b.foulee * Peintre.PAS_BETE) % Peintre.PAS_BETE;
                break;
            }
            default:
                b.image = Peintre.IMAGE_COUCHEE;
                if (!dort && b.temps > 3f && r.nextFloat() < delta * 0.15f) attendre(b, DEBOUT, 2f, 4f);
                break;
        }
        // Chacun garde ses distances ; le pré a ses bords.
        for (Bete o : t.betes) {
            if (o == b) continue;
            double dx = b.x - o.x, dz = b.z - o.z, d = Math.hypot(dx, dz), e = (ECART[s] + ECART[o.sorte]) * 0.5;
            if (d >= e || d < 1e-6) continue;
            double pousse = (e - d) * Math.min(1.0, delta * 2.0) * 0.5;
            b.x += dx / d * pousse;
            b.z += dz / d * pousse;
        }
        b.x = Math.max(-t.dl + 0.8, Math.min(t.dl - 0.8, b.x));
        b.z = Math.max(-t.dw + 0.8, Math.min(t.dw - 0.8, b.z));
    }

    private static void attendre(Bete b, int etat, float min, float max) {
        b.etat = etat;
        b.temps = 0f;
        b.duree = min + b.hasard.nextFloat() * (max - min);
    }

    private static void coucher(Bete b) {
        b.etat = COUCHEE;
        b.temps = 0f;
    }

    /** Vers une herbe plus loin ; les moutons restent près du troupeau. */
    private static void errer(Bete b, Troupeau t) {
        Random r = b.hasard;
        double ox = b.x, oz = b.z;
        if (b.sorte == Peintre.MOUTON) {
            ox = 0.0;
            oz = 0.0;
            for (Bete o : t.betes) {
                ox += o.x;
                oz += o.z;
            }
            ox = (ox / t.betes.length + b.x) * 0.5;
            oz = (oz / t.betes.length + b.z) * 0.5;
        }
        double a = r.nextDouble() * Math.PI * 2.0, d = (0.3 + 0.7 * r.nextDouble()) * ERRANCE[b.sorte];
        aller(b, t, ox + Math.cos(a) * d, oz + Math.sin(a) * d);
    }

    private static void aller(Bete b, Troupeau t, double x, double z) {
        b.cibleX = Math.max(-t.dl + 1.0, Math.min(t.dl - 1.0, x));
        b.cibleZ = Math.max(-t.dw + 1.0, Math.min(t.dw - 1.0, z));
        b.etat = MARCHE;
        b.temps = 0f;
    }

    /** La place sur la sphère et la direction à l'écran. */
    private void placer(Bete b, Troupeau t) {
        double a = t.a + t.cl * b.x - t.sl * b.z, bb = t.b + t.sl * b.x + t.cl * b.z;
        b.la = a;
        b.lb = bb;
        t.village.monde(a, bb, b.position);
        double hx = Math.cos(b.cap), hz = Math.sin(b.cap);
        b.direction = Personnage.directionEcran(t.cl * hx - t.sl * hz, t.sl * hx + t.cl * hz);
    }

    /** La sorte des bêtes du pré k (indice dans v.champs) de ce village, ou -1 s'il n'a pas (encore) de troupeau. */
    public int sorte(Villages.Village v, int k) {
        float[] c = v.champs;
        Troupeau t = troupeaux.get(melanger(v.ville * 1000003L + Float.floatToIntBits(c[k]) * 31L + Float.floatToIntBits(c[k + 1])));
        return t == null ? -1 : t.betes[0].sorte;
    }

    // ------------------------------------------------------------ Lot J3 : les bergers

    private Troupeau troupeau(Villages.Village v, int k) {
        float[] c = v.champs;
        if (hiver || k < 0 || k + 1 >= c.length) return null;
        return troupeaux.get(melanger(v.ville * 1000003L + Float.floatToIntBits(c[k]) * 31L + Float.floatToIntBits(c[k + 1])));
    }

    /** Le milieu du troupeau du pré k (en mètres locaux du village, dans ou) ; false s'il n'y a pas de troupeau. */
    public boolean centre(Villages.Village v, int k, double[] ou) {
        Troupeau t = troupeau(v, k);
        if (t == null) return false;
        double a = 0.0, b = 0.0;
        for (Bete x : t.betes) {
            a += x.la;
            b += x.lb;
        }
        ou[0] = a / t.betes.length;
        ou[1] = b / t.betes.length;
        return true;
    }

    /**
     * La bête du pré k la plus proche de (a, b), libre et debout, que le berger tient duree secondes (traite, tonte) : elle ne
     * bouge plus. Sa place (mètres locaux) et le sens de son corps (cos, sin) vont dans ou ; null s'il n'y en a pas.
     */
    public Bete tenir(Villages.Village v, int k, double a, double b, float duree, double[] ou) {
        Troupeau t = troupeau(v, k);
        if (t == null) return null;
        Bete meilleure = null;
        double d = Double.MAX_VALUE;
        for (Bete x : t.betes) {
            if (x.retenue > 0f || x.etat == COUCHEE) continue;
            double e = Math.hypot(x.la - a, x.lb - b);
            if (e < d) {
                d = e;
                meilleure = x;
            }
        }
        if (meilleure == null) return null;
        // Elle s'arrête où elle est : le berger la rejoint.
        meilleure.retenue = duree;
        ou[0] = meilleure.la;
        ou[1] = meilleure.lb;
        double hx = Math.cos(meilleure.cap), hz = Math.sin(meilleure.cap);
        ou[2] = t.cl * hx - t.sl * hz;
        ou[3] = t.sl * hx + t.cl * hz;
        return meilleure;
    }

    /** Lot J3 : la bête est lâchée (le berger s'en va). */
    public static void lacher(Bete b) {
        if (b != null) b.retenue = 0f;
    }

    /** Combien de bêtes broutent, sont debout, marchent, sont couchées. */
    public int[] etats() {
        int[] n = new int[4];
        for (Troupeau t : troupeaux.values()) for (Bete b : t.betes) n[b.etat]++;
        return n;
    }

    public int nombre() {
        int n = 0;
        for (Troupeau t : troupeaux.values()) n += t.betes.length;
        return n;
    }

    public int troupeaux() {
        return troupeaux.size();
    }

    private static double distance(double x, double y, double z, double cx, double cy, double cz) {
        double dx = x - cx, dy = y - cy, dz = z - cz;
        return Math.sqrt(dx * dx + dy * dy + dz * dz) * RAYON_METRES;
    }

    private static long melanger(long x) {
        x ^= x >>> 33;
        x *= 0xff51afd7ed558ccdL;
        x ^= x >>> 33;
        x *= 0xc4ceb9fe1a85ec53L;
        x ^= x >>> 33;
        return x;
    }
}
