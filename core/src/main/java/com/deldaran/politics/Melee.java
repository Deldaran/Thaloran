package com.deldaran.politics;

import com.deldaran.politics.histoire.Biens;
import com.deldaran.politics.histoire.Fiche;
import com.deldaran.politics.planet.Terrain;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Random;

/**
 * Lot M1 : la mêlée en temps réel. Chaque combattant (le joueur, un villageois, plus tard un brigand ou un loup) a une arme, de
 * l'endurance et un état : au repos, il prépare un coup (le geste part, le coup tombe à l'instant d'impact du geste), il récupère,
 * il pare (tant que l'on tient la garde), il esquive (une roulade, intouchable au début), ou il chancelle (touché, garde brisée,
 * ou sa propre attaque parée au bon moment).
 *
 * À l'impact, le coup cherche un adversaire à portée de l'arme et dans l'angle devant l'attaquant. Esquivé : rien. Paré de face :
 * l'endurance du défenseur paie (moins avec un bouclier) ; paré tout juste à temps (« parade parfaite »), c'est l'attaquant qui
 * chancelle ; sans endurance, la garde se brise. Touché : des dégâts selon l'arme, le rapport des forces et l'armure, et le
 * défenseur chancelle (son coup en préparation est interrompu) et recule.
 *
 * Ce que le coup fait au défenseur (santé, à terre, relations, témoins) est laissé au propriétaire (Suite) : Habitants pour les
 * rixes, plus tard l'écran pour les brigands.
 */
public final class Melee {
    public static final int REPOS = 0, PREPARE = 1, RECUPERE = 2, PARADE = 3, ESQUIVE = 4, CHANCELLE = 5, HORS = 6;

    /** Dégâts d'un coup (la santé va de 1 à 0) avant arme, forces et armure : DEGAT_BASE + DEGAT_HASARD × hasard. */
    public static final float DEGAT_BASE = 0.22f, DEGAT_HASARD = 0.2f;
    /** Chaque point d'armure ôte PROTECTION des dégâts (au plus PROTECTION_MAX). */
    public static final float PROTECTION = 0.05f, PROTECTION_MAX = 0.6f;
    /** Une parade commencée moins de PARADE_PARFAITE s avant l'impact est parfaite : l'attaquant chancelle CHANCELLE_PARADE s. */
    public static final float PARADE_PARFAITE = 0.22f, CHANCELLE_PARADE = 0.75f;
    /** L'endurance que coûte un coup paré (× dégâts de l'arme ; × BOUCLIER_COUT avec un bouclier). */
    public static final float PARADE_COUT = 0.22f, BOUCLIER_COUT = 0.5f;
    /** Garde brisée (plus d'endurance) : on chancelle GARDE_BRISEE s. */
    public static final float GARDE_BRISEE = 0.9f;
    /** Touché : on chancelle CHANCELLE_TOUCHE s et l'on recule de RECUL m. */
    public static final float CHANCELLE_TOUCHE = 0.4f;
    /** Lot M2 : le joueur touché ne chancelle que CHANCELLE_JOUEUR s (sinon, à plusieurs contre lui, il ne reprend jamais la main). */
    public static final float CHANCELLE_JOUEUR = 0.22f;
    public static final double RECUL = 0.35;
    /** L'esquive : DUREE_ESQUIVE s, DISTANCE_ESQUIVE m, intouchable pendant INVULNERABLE s, coûte COUT_ESQUIVE d'endurance. */
    public static final float DUREE_ESQUIVE = 0.55f, INVULNERABLE = 0.35f, COUT_ESQUIVE = 0.25f;
    public static final double DISTANCE_ESQUIVE = 2.2;
    /** L'endurance revient de REPRISE par seconde (REPRISE_GARDE en garde). */
    public static final float REPRISE = 0.3f, REPRISE_GARDE = 0.1f;
    /** Après un coup, on peut enchaîner le suivant pendant ENCHAINEMENT s ; au-delà, l'enchaînement reprend au premier geste. */
    public static final float ENCHAINEMENT = 0.45f;

    /** La manière de se battre d'une arme. */
    public static final class Profil {
        public final String nom;
        /** Portée (m) et cosinus du demi-angle devant l'attaquant où le coup porte. */
        public final double portee, angle;
        /** Temps de récupération après le geste (s), dégâts (× la base), endurance d'un coup. */
        public final float recupere, degats, endurance;
        /** Les gestes de l'enchaînement, et pour chacun l'instant d'impact (s depuis le début du geste). */
        public final String[] gestes;
        public final float[] impacts;

        Profil(String nom, double portee, double angleDegres, float recupere, float degats, float endurance, String[] gestes, float[] impacts) {
            this.nom = nom;
            this.portee = portee;
            this.angle = Math.cos(Math.toRadians(angleDegres));
            this.recupere = recupere;
            this.degats = degats;
            this.endurance = endurance;
            this.gestes = gestes;
            this.impacts = impacts;
        }
    }

    // Les instants d'impact viennent des animations (animations.txt) : la fraction où le bras est au bout, × la durée.
    public static final Profil POING = new Profil("poing", 0.95, 60, 0.15f, 0.7f, 0.08f, new String[] { "coup_de_poing", "coup_de_poing", "coup_de_pied" }, new float[] { 0.25f, 0.25f, 0.3f });
    public static final Profil DAGUE = new Profil("dague", 1.05, 55, 0.1f, 0.85f, 0.09f, new String[] { "attaque_estoc", "attaque_revers", "attaque_estoc" }, new float[] { 0.25f, 0.36f, 0.25f });
    public static final Profil UNE_MAIN = new Profil("une main", 1.45, 65, 0.2f, 1.1f, 0.13f, new String[] { "attaque_taille", "attaque_revers", "attaque_estoc" }, new float[] { 0.42f, 0.36f, 0.25f });
    public static final Profil DEUX_MAINS = new Profil("deux mains", 1.75, 75, 0.35f, 1.5f, 0.2f, new String[] { "coup_haut", "attaque_taille", "attaque_revers" }, new float[] { 0.49f, 0.42f, 0.36f });
    public static final Profil HAST = new Profil("hast", 2.3, 35, 0.25f, 1.05f, 0.14f, new String[] { "attaque_estoc", "attaque_estoc", "attaque_taille" }, new float[] { 0.25f, 0.25f, 0.42f });

    /** Le profil d'une arme (id de Biens, -1 : à mains nues). Les arcs et le jet viendront au lot M2 : en attendant, les poings. */
    public static Profil profil(int arme) {
        Biens.Bien b = arme >= 0 ? Biens.get(arme) : null;
        if (b == null || b.categorie != Biens.ARME || b.valeur <= 0) return POING;
        if (b == Biens.DAGUE) return DAGUE;
        switch (b.competence) {
            case Fiche.UNE_MAIN:
                return UNE_MAIN;
            case Fiche.DEUX_MAINS:
                return DEUX_MAINS;
            case Fiche.HAST:
            case Fiche.JET:
                // Lot M2 : les javelots se lancent de loin (Bataille) ; au corps à corps, on pique avec comme d'une lance.
                return HAST;
            default:
                return POING;
        }
    }

    public static final class Combattant {
        public final Personnage corps;
        /** Les camps : un coup ne cherche que l'autre camp. */
        public int camp;
        public boolean joueur;
        public Profil profil = POING;
        public int arme = -1;
        public boolean bouclier;
        public int protection;
        /** La force au combat (Combat.force : compétence, Vigueur, arme). */
        public float force = 20f;
        /** L'adresse d'un combattant mené par l'ordinateur (0 à 1) : sa chance de parer ou d'esquiver un coup qui vient. */
        public float adresse;
        public boolean ia;
        public int etat = REPOS;
        public float temps, duree, endurance = 1f;
        /** Le geste en cours dans l'enchaînement, l'instant d'impact, et un coup demandé pendant le précédent. */
        public int enchainement;
        public float impact, depuisCoup = 99f;
        public boolean suivant;
        /** Une réaction prévue (parer ou esquiver) dans reaction s, par l'ordinateur. */
        public int reaction = -1;
        public float reactionDans;
        /** Le mouvement de l'esquive ou du recul (m/s), et son temps restant. */
        double vEst, vNord;
        float mouvement;
        /** Pour le propriétaire (Villageois, brigand…). */
        public Object qui;

        Combattant(Personnage corps) {
            this.corps = corps;
        }

        /** Il ne peut pas marcher de lui-même (coup en cours, esquive, chancelle). */
        public boolean immobile() {
            return etat == PREPARE || etat == ESQUIVE || etat == CHANCELLE || etat == HORS;
        }
    }

    /** Ce que le propriétaire fait des coups. */
    public interface Suite {
        /** Les adversaires possibles de a à moins de r m (le propriétaire crée leurs combattants). */
        void autour(Combattant a, double r, List<Combattant> sortie);

        /** a touche d : le propriétaire ôte la santé, met à terre… */
        void touche(Combattant a, Combattant d, float degat);

        /** a est paré par d (parfaite : a chancelle ; brisee : d a perdu sa garde). */
        void pare(Combattant a, Combattant d, boolean parfaite, boolean brisee);
    }

    private final Suite suite;
    private final IdentityHashMap<Personnage, Combattant> combattants = new IdentityHashMap<>();
    private final List<Combattant> proches = new ArrayList<>();
    private final Random hasard = new Random(7);
    public Terrain terrain;
    public Obstacles obstacles;
    private final Terrain.Point point = new Terrain.Point();
    /** Pour l'essai et la trace : le dernier coup (« touche », « paré », « parade parfaite », « esquivé », « manqué »). */
    public String dernier = "";
    public int coups, touches, parades, esquives;

    public Melee(Suite suite) {
        this.suite = suite;
    }

    /** Le combattant de ce corps (créé au besoin). */
    public Combattant de(Personnage corps) {
        Combattant c = combattants.get(corps);
        if (c == null) {
            c = new Combattant(corps);
            combattants.put(corps, c);
        }
        return c;
    }

    public Combattant existant(Personnage corps) {
        return corps == null ? null : combattants.get(corps);
    }

    /** Lot M3 : tous les combattants (pour dire, le temps figé, qui prépare un coup). */
    public java.util.Collection<Combattant> tous() {
        return combattants.values();
    }

    public void oublier(Personnage corps) {
        combattants.remove(corps);
    }

    /** Ce corps ne doit pas changer de geste (un coup ou une réaction en cours). */
    public boolean occupe(Personnage corps) {
        Combattant c = existant(corps);
        return c != null && (c.etat == PREPARE || c.etat == ESQUIVE || c.etat == CHANCELLE || c.etat == PARADE || (c.etat == RECUPERE && c.temps < c.duree - c.profil.recupere));
    }

    public void armer(Combattant c, int arme, boolean bouclier, int protection, float force) {
        c.arme = arme;
        c.profil = profil(arme);
        c.bouclier = bouclier;
        c.protection = protection;
        c.force = force;
    }

    /**
     * Lance un coup (ou le retient pour l'enchaîner, si le précédent n'est pas fini). Le combattant se tourne vers cible (s'il y
     * en a une). Renvoie vrai si un geste part ou est retenu.
     */
    public boolean attaquer(Combattant c, Combattant cible) {
        if (c.etat == HORS || c.etat == CHANCELLE || c.etat == ESQUIVE) return false;
        if (c.etat == PREPARE || (c.etat == RECUPERE && c.temps < c.duree - c.profil.recupere)) {
            c.suivant = true;
            return true;
        }
        if (c.endurance < c.profil.endurance * 0.5f) return false;
        if (cible != null) tourner(c, cible.corps);
        if (c.depuisCoup > c.profil.recupere + ENCHAINEMENT) c.enchainement = 0;
        int g = c.enchainement % c.profil.gestes.length;
        c.enchainement++;
        Animations.Animation a = Animations.toutes().get(c.profil.gestes[g]);
        c.corps.arreter();
        if (a != null) c.corps.jouer(a);
        c.etat = PREPARE;
        c.temps = 0f;
        c.impact = c.profil.impacts[g];
        c.duree = (a != null ? a.duree : c.impact * 2f) + c.profil.recupere;
        c.endurance = Math.max(0f, c.endurance - c.profil.endurance);
        c.suivant = false;
        c.depuisCoup = 0f;
        coups++;
        // Ceux qu'il vise peuvent réagir (l'ordinateur) : parer ou esquiver, avec un temps de réaction.
        proches.clear();
        suite.autour(c, c.profil.portee + 0.6, proches);
        for (Combattant d : proches) {
            if (!d.ia || d.etat != REPOS || d.reaction >= 0) continue;
            float p = hasard.nextFloat();
            if (p < d.adresse * 0.55f) {
                d.reaction = PARADE;
                d.reactionDans = 0.05f + hasard.nextFloat() * Math.max(0.05f, c.impact - 0.05f);
            } else if (p < d.adresse * 0.7f && d.endurance > COUT_ESQUIVE) {
                d.reaction = ESQUIVE;
                d.reactionDans = 0.08f + hasard.nextFloat() * 0.12f;
            }
        }
        return true;
    }

    /** Tenir la garde (vrai) ou la lâcher. */
    public void parer(Combattant c, boolean tenir) {
        if (tenir) {
            if (c.etat != REPOS && !(c.etat == RECUPERE && c.temps >= c.duree - c.profil.recupere)) return;
            c.etat = PARADE;
            c.temps = 0f;
            Animations.Animation a = Animations.toutes().get(c.bouclier ? "bloquer_bouclier" : "parer");
            c.corps.arreter();
            if (a != null) c.corps.jouer(a);
        } else if (c.etat == PARADE) {
            c.etat = REPOS;
            c.corps.arreter();
        }
    }

    /** Esquiver vers (est, nord) (un vecteur nul : en arrière). */
    public boolean esquiver(Combattant c, double est, double nord) {
        if (c.etat == HORS || c.etat == CHANCELLE || c.etat == ESQUIVE || c.etat == PREPARE || c.endurance < COUT_ESQUIVE) return false;
        double l = Math.hypot(est, nord);
        if (l < 1e-6) {
            est = -c.corps.dirEst;
            nord = -c.corps.dirNord;
            l = 1.0;
        }
        c.endurance -= COUT_ESQUIVE;
        c.etat = ESQUIVE;
        c.temps = 0f;
        c.duree = DUREE_ESQUIVE;
        double v = DISTANCE_ESQUIVE / (DUREE_ESQUIVE * 0.8);
        c.vEst = est / l * v;
        c.vNord = nord / l * v;
        c.mouvement = DUREE_ESQUIVE * 0.8f;
        // Une roulade quand on part de côté ou en avant, un pas d'esquive en arrière.
        boolean arriere = est / l * c.corps.dirEst + nord / l * c.corps.dirNord < -0.5;
        Animations.Animation a = Animations.toutes().get(arriere ? "esquiver" : "roulade");
        c.corps.arreter();
        if (!arriere) c.corps.orienter(est, nord);
        if (a != null) c.corps.jouer(a);
        esquives++;
        return true;
    }

    /** Il est hors de combat (à terre, mort) ou y revient (REPOS). */
    public void mettre(Combattant c, int etat) {
        c.etat = etat;
        c.temps = 0f;
        c.reaction = -1;
        c.suivant = false;
        c.mouvement = 0f;
    }

    public void avancer(float delta) {
        for (Combattant c : combattants.values().toArray(new Combattant[0])) {
            c.temps += delta;
            c.depuisCoup += delta;
            if (c.etat == HORS) continue;
            if (c.etat != PREPARE && c.etat != ESQUIVE) c.endurance = Math.min(1f, c.endurance + delta * (c.etat == PARADE ? REPRISE_GARDE : REPRISE));
            if (c.mouvement > 0f) {
                float dt = Math.min(delta, c.mouvement);
                c.mouvement -= dt;
                if (terrain != null) {
                    boolean marche = c.corps.enMarche;
                    if (obstacles != null && c.joueur) c.corps.deplacer(c.vEst * dt, c.vNord * dt, dt, terrain, point, obstacles);
                    else c.corps.deplacer(c.vEst * dt, c.vNord * dt, dt, terrain, point);
                    c.corps.enMarche = marche;
                }
            }
            // La réaction prévue de l'ordinateur.
            if (c.reaction >= 0) {
                c.reactionDans -= delta;
                if (c.reactionDans <= 0f) {
                    int r = c.reaction;
                    c.reaction = -1;
                    if (r == PARADE && c.etat == REPOS) {
                        parer(c, true);
                        c.duree = 0.6f + hasard.nextFloat() * 0.4f;
                    } else if (r == ESQUIVE && c.etat == REPOS) esquiver(c, -c.corps.dirNord * (hasard.nextBoolean() ? 1 : -1), c.corps.dirEst);
                }
            }
            switch (c.etat) {
                case PREPARE:
                    if (c.temps >= c.impact) {
                        frapper(c);
                        if (c.etat == PREPARE) c.etat = RECUPERE;
                    }
                    break;
                case RECUPERE:
                    if (c.suivant && c.temps >= c.duree - c.profil.recupere) {
                        c.etat = REPOS;
                        attaquer(c, null);
                    } else if (c.temps >= c.duree) c.etat = REPOS;
                    break;
                case PARADE:
                    // La garde de l'ordinateur ne dure qu'un temps (duree) ; celle du joueur, tant qu'il la tient.
                    if (c.ia && c.temps >= c.duree) parer(c, false);
                    else if (c.corps.animation == null) {
                        // Le geste de parade fini, on reste en garde.
                        Animations.Animation g = Animations.toutes().get(c.bouclier ? "garde_bouclier" : "garde_combat");
                        if (g != null) c.corps.jouer(g);
                    }
                    break;
                case ESQUIVE:
                case CHANCELLE:
                    if (c.temps >= c.duree) {
                        c.etat = REPOS;
                        c.corps.arreter();
                    }
                    break;
                default:
            }
        }
    }

    /** L'impact : l'adversaire le plus proche à portée et devant ; esquivé, paré ou touché. */
    private void frapper(Combattant a) {
        proches.clear();
        suite.autour(a, a.profil.portee + 0.3, proches);
        Combattant d = null;
        double meilleur = Double.MAX_VALUE;
        double[] e = new double[2];
        for (Combattant x : proches) {
            if (x == a || x.etat == HORS || x.camp == a.camp) continue;
            ecart(a.corps, x.corps, e);
            double dist = Math.hypot(e[0], e[1]);
            if (dist > a.profil.portee + Personnage.RAYON_CORPS) continue;
            double face = dist < 1e-6 ? 1.0 : (e[0] * a.corps.dirEst + e[1] * a.corps.dirNord) / dist;
            if (face < a.profil.angle && dist > 0.45) continue;
            if (dist < meilleur) {
                meilleur = dist;
                d = x;
            }
        }
        if (d == null) {
            dernier = "manqué";
            return;
        }
        if (d.etat == ESQUIVE && d.temps < INVULNERABLE) {
            dernier = "esquivé";
            return;
        }
        ecart(d.corps, a.corps, e);
        double dist = Math.max(1e-6, Math.hypot(e[0], e[1]));
        boolean deFace = (e[0] * d.corps.dirEst + e[1] * d.corps.dirNord) / dist > 0.2;
        if (d.etat == PARADE && deFace) {
            boolean parfaite = d.temps < PARADE_PARFAITE;
            d.endurance -= PARADE_COUT * a.profil.degats * (d.bouclier ? BOUCLIER_COUT : 1f) * (parfaite ? 0.5f : 1f);
            boolean brisee = d.endurance < 0f;
            parades++;
            if (brisee) {
                d.endurance = 0f;
                chanceler(d, GARDE_BRISEE, "chanceler");
                dernier = "garde brisée";
            } else if (parfaite) {
                chanceler(a, CHANCELLE_PARADE, "chanceler");
                dernier = "parade parfaite";
            } else dernier = "paré";
            suite.pare(a, d, parfaite && !brisee, brisee);
            return;
        }
        blesser(a, d, a.profil.degats);
    }

    /**
     * d est touché par a (un coup, ou un trait tiré de loin) : dégâts (DEGAT_BASE + DEGAT_HASARD × hasard) × arme, × la racine du
     * rapport des forces, × l'armure ; d chancelle et recule, loin de a.
     */
    public void blesser(Combattant a, Combattant d, float arme) {
        double[] e = new double[2];
        ecart(d.corps, a.corps, e);
        double dist = Math.max(1e-6, Math.hypot(e[0], e[1]));
        float degat = (DEGAT_BASE + DEGAT_HASARD * hasard.nextFloat()) * arme;
        degat *= (float) Math.sqrt(Math.max(0.25, Math.min(4.0, a.force / Math.max(1f, d.force))));
        degat *= 1f - Math.min(PROTECTION_MAX, PROTECTION * d.protection);
        touches++;
        dernier = "touché";
        chanceler(d, d.joueur ? CHANCELLE_JOUEUR : CHANCELLE_TOUCHE, "etre_touche");
        d.vEst = -e[0] / dist * RECUL / 0.15;
        d.vNord = -e[1] / dist * RECUL / 0.15;
        d.mouvement = 0.15f;
        suite.touche(a, d, degat);
    }

    /**
     * Lot M2 : un trait (flèche, javelot) qui arrive sur d, venu de a. Esquivé pendant l'esquive ; arrêté par une garde de face avec
     * un bouclier (l'endurance paie), dévié une fois sur deux sans bouclier. Renvoie vrai s'il ne touche pas.
     */
    public boolean arreter(Combattant a, Combattant d, float arme) {
        if (d.etat == ESQUIVE && d.temps < INVULNERABLE) {
            dernier = "esquivé";
            return true;
        }
        if (d.etat != PARADE) return false;
        double[] e = new double[2];
        ecart(d.corps, a.corps, e);
        double dist = Math.max(1e-6, Math.hypot(e[0], e[1]));
        if ((e[0] * d.corps.dirEst + e[1] * d.corps.dirNord) / dist <= 0.2) return false;
        if (!d.bouclier && hasard.nextBoolean()) return false;
        d.endurance = Math.max(0f, d.endurance - PARADE_COUT * arme * (d.bouclier ? BOUCLIER_COUT : 1f));
        parades++;
        dernier = "paré";
        suite.pare(a, d, false, false);
        return true;
    }

    private void chanceler(Combattant c, float duree, String geste) {
        c.etat = CHANCELLE;
        c.temps = 0f;
        c.duree = duree;
        c.suivant = false;
        c.reaction = -1;
        Animations.Animation an = Animations.toutes().get(geste);
        c.corps.arreter();
        if (an != null) c.corps.jouer(an);
    }

    /** L'écart de a vers b, en mètres vers l'est et le nord. */
    static void ecart(Personnage a, Personnage b, double[] sortie) {
        FirstScreen.ecart(a.position, b.position, sortie);
    }

    /** Tourne c vers ce corps. */
    public static void tourner(Combattant c, Personnage vers) {
        double[] e = new double[2];
        ecart(c.corps, vers, e);
        c.corps.orienter(e[0], e[1]);
    }
}
