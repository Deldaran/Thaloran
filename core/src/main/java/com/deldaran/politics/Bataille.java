package com.deldaran.politics;

import com.deldaran.politics.histoire.Biens;
import com.deldaran.politics.histoire.Combat;
import com.deldaran.politics.histoire.Fiche;
import com.deldaran.politics.histoire.Joueur;
import com.deldaran.politics.planet.Terrain;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Lot M2 : la bataille contre les brigands, jouée en direct sur le moteur de mêlée (Melee) au lieu d'être tirée d'avance puis
 * rejouée. Le joueur se bat lui-même (F ou clic gauche, clic droit, Ctrl) ; l'ordinateur mène chacun des autres, sa bande comme
 * les brigands : il choisit l'adversaire le plus proche, approche, frappe quand il est à portée et que sa pause est finie, tourne
 * autour en attendant, s'écarte des siens ; les arcs tirent de loin, les javelots se lancent deux fois puis piquent comme des
 * lances. Chaque homme tombé (à terre ou mort, selon Combat.SURVIE_*) fait baisser le moral de son camp (Combat.perte) ; sous
 * Combat.MORAL_FUITE, les survivants de ce camp s'enfuient.
 *
 * La bataille finit quand un camp n'a plus personne debout, quand le joueur s'éloigne de tous les brigands (il rompt le combat),
 * ou, le joueur tombé ou la bataille trop longue, quand Combat.poursuivre tire le reste. Le résultat (états, santé, vainqueur)
 * nourrit l'après-bataille de Brigands, qui ne change pas.
 */
final class Bataille {
    /** L'ordinateur : il frappe après une pause de PAUSE_MIN + PAUSE_HASARD × hasard s (moins s'il est adroit). */
    static final float PAUSE_MIN = 0.7f, PAUSE_HASARD = 1.5f;
    /** Au plus ASSAILLANTS adversaires frappent le joueur en même temps (les tireurs ne comptent pas). */
    static final int ASSAILLANTS = 2;
    /** Allures (m/s) : la course vers un adversaire lointain, le pas de combat, le pas de côté en attendant. */
    static final double COURSE = 3.8, PAS_COMBAT = 1.8, PAS_COTE = 0.7;
    /** Les siens à moins de ECARTEMENT m le repoussent (de POUSSEE m/s par mètre de trop) ; à plusieurs sur un même adversaire,
     *  chacun prend son côté (ENCERCLER : la part de l'allure qui tourne autour de lui). */
    static final double ECARTEMENT = 1.3, POUSSEE = 3.0, ENCERCLER = 0.9;
    /** Les traits : portée (m) et vitesse (m/s) de l'arc et du javelot, flèches et javelots de chacun, instant où le trait part du geste. */
    static final double PORTEE_ARC = 16.0, PORTEE_JET = 10.0, VITESSE_ARC = 26.0, VITESSE_JET = 15.0, TIR_MIN = 3.5;
    static final int FLECHES = 10, JAVELOTS = 2;
    static final float DEPART_ARC = 0.85f, DEPART_JET = 0.45f, RECHARGE_ARC = 1.6f, RECHARGE_JET = 1.4f;
    /** Dégâts d'un trait (× la base, comme Melee.Profil.degats) ; un trait touche à moins de RAYON_TRAIT m. */
    static final float DEGATS_ARC = 1.0f, DEGATS_JET = 1.2f;
    /** Les coups que le joueur reçoit sont multipliés par BLESSURE_JOUEUR : le héros tient plus longtemps qu'un homme de la bande. */
    static final float BLESSURE_JOUEUR = 0.6f;
    static final double RAYON_TRAIT = 0.55;
    /** Le joueur vise à moins de VISEE m (VISEE_TIR m pour un tir). */
    static final double VISEE = 2.6, VISEE_TIR = 18.0;
    /** Le joueur rompt le combat à plus de FUITE m de tout brigand debout. */
    static final double FUITE = 30.0;
    /** Le joueur à terre : le reste est tiré au bout de A_TERRE s ; la bataille est tirée au bout de DUREE_MAX s ; attente finale. */
    static final float A_TERRE = 3f, DUREE_MAX = 150f, ATTENTE_FIN = 1.6f;

    /** Un trait en vol (flèche ou javelot). */
    static final class Trait {
        final double[] position = new double[3];
        double est, nord, reste;
        int tireur;
        boolean javelot;
    }

    final FirstScreen e;
    final Combat.Resultat r;
    final Melee melee;
    final int n;
    final Personnage[] corps;
    final Melee.Combattant[] mc;
    final int[] cible, tirs, tirCible;
    final float[] attente, recible, pose, tirDans, cote;
    final List<Trait> traits = new ArrayList<>();
    private final Random hasard;
    private final Terrain.Point point = new Terrain.Point();
    private final double[] ec = new double[2];
    float temps, fin = -1f, aTerre;
    /** Pour l'essai : traits tirés, traits au but. */
    int tires, auBut;

    private Bataille(FirstScreen e, Combat.Resultat r) {
        this.e = e;
        this.r = r;
        this.hasard = new Random(r.graine);
        n = r.tous.size();
        corps = new Personnage[n];
        mc = new Melee.Combattant[n];
        cible = new int[n];
        tirs = new int[n];
        tirCible = new int[n];
        attente = new float[n];
        recible = new float[n];
        pose = new float[n];
        tirDans = new float[n];
        cote = new float[n];
        java.util.Arrays.fill(cible, -1);
        java.util.Arrays.fill(pose, -1f);
        java.util.Arrays.fill(tirDans, -1f);
        melee = new Melee(new Melee.Suite() {
            @Override
            public void autour(Melee.Combattant a, double rayon, List<Melee.Combattant> sortie) {
                for (Melee.Combattant x : mc) {
                    if (x == null || x == a || x.camp == a.camp || x.etat == Melee.HORS) continue;
                    FirstScreen.ecart(a.corps.position, x.corps.position, ec);
                    if (Math.hypot(ec[0], ec[1]) <= rayon) sortie.add(x);
                }
            }

            @Override
            public void touche(Melee.Combattant a, Melee.Combattant d, float degat) {
                int i = (Integer) d.qui;
                Combat.Combattant x = r.tous.get(i);
                // La santé du joueur est celle de son corps (elle se voit dans le bandeau).
                if (x.joueur) x.sante = e.joueur.sante = Math.max(0f, e.joueur.sante - degat * BLESSURE_JOUEUR);
                else x.sante -= degat;
                if (x.sante <= 0f) tomber(i);
            }

            @Override
            public void pare(Melee.Combattant a, Melee.Combattant d, boolean parfaite, boolean brisee) {
            }
        });
        melee.terrain = e.terrain;
        melee.obstacles = e.obstacles;
    }

    /** La bataille en direct, ou null si aucun brigand n'a de corps à l'écran (la bataille est alors tirée et rejouée comme avant). */
    static Bataille commencer(FirstScreen e, Combat.Resultat r) {
        Bataille b = new Bataille(e, r);
        int eux = 0;
        int[] portes = e.histoire.joueur.portes;
        boolean bouclier = false;
        if (portes != null) for (int id : portes) bouclier |= id == Biens.BOUCLIER.id || id == Biens.ECU.id;
        for (int i = 0; i < b.n; i++) {
            Combat.Combattant x = r.tous.get(i);
            Personnage c = e.corpsDe(x, r);
            b.corps[i] = c;
            if (c == null || x.etat != Combat.DEBOUT) continue;
            if (x.camp == Combat.EUX) eux++;
            if (x.joueur) x.sante = c.sante;
            Melee.Combattant m = b.melee.de(c);
            m.qui = i;
            m.camp = x.camp;
            m.joueur = x.joueur;
            m.ia = !x.joueur;
            b.melee.armer(m, x.arme, x.joueur && bouclier, Combat.protection(x.armure), x.force + r.tactique[x.camp]);
            // L'adresse : sa chance de parer ou d'esquiver, selon sa force.
            m.adresse = Math.max(0.08f, Math.min(0.6f, 0.1f + (x.force - 20f) / 80f));
            b.mc[i] = m;
            Biens.Bien a = x.arme >= 0 ? Biens.get(x.arme) : null;
            if (a != null && (a.competence == Fiche.ARC || a.competence == Fiche.ARBALETE)) b.tirs[i] = FLECHES;
            else if (a != null && a.competence == Fiche.JET) b.tirs[i] = JAVELOTS;
            b.attente[i] = 0.3f + b.hasard.nextFloat() * 1.2f;
            b.cote[i] = b.hasard.nextBoolean() ? 1f : -1f;
            if (!x.joueur) {
                c.arreter();
                Animations.Animation an = Animations.toutes().get(x.camp == Combat.EUX && x.brigand == 0 ? "cri_de_guerre" : b.hasard.nextBoolean() ? "cri_de_guerre" : "garde_combat");
                if (an != null) c.jouer(an);
            }
        }
        if (eux == 0) {
            Combat.poursuivre(r, r.graine);
            r.direct = false;
            return null;
        }
        for (FirstScreen.Brigand g : e.brigandsVus) if (g.repaire == r.repaire && g.etat == FirstScreen.B_CAMP) g.reste = 999f;
        return b;
    }

    private boolean debout(int i) {
        return i >= 0 && r.tous.get(i).etat == Combat.DEBOUT;
    }

    private boolean enJeu(int i) {
        return debout(i) && mc[i] != null && mc[i].etat != Melee.HORS;
    }

    private double distance(int a, int b) {
        FirstScreen.ecart(corps[a].position, corps[b].position, ec);
        return Math.hypot(ec[0], ec[1]);
    }

    /** L'adversaire debout le plus proche de i (ou -1). */
    private int plusProche(int i, double max) {
        int m = -1;
        double dm = max;
        for (int q = 0; q < n; q++) {
            if (!enJeu(q) || r.tous.get(q).camp == r.tous.get(i).camp) continue;
            double d = distance(i, q);
            if (d < dm) {
                dm = d;
                m = q;
            }
        }
        return m;
    }

    private int joueur() {
        for (int i = 0; i < n; i++) if (r.tous.get(i).joueur) return i;
        return -1;
    }

    private static void geste(Personnage c, String nom) {
        Animations.Animation a = Animations.toutes().get(nom);
        c.arreter();
        if (a != null) c.jouer(a);
    }

    // ---------------------------------------------------------------- Le joueur

    /** F ou clic gauche : un coup vers l'adversaire le plus proche (ou un tir, avec un arc ou des javelots, s'il est loin). */
    void frapper() {
        int i = joueur();
        if (!enJeu(i)) return;
        if (tirs[i] > 0) {
            int q = plusProche(i, VISEE_TIR);
            if (q >= 0 && distance(i, q) > TIR_MIN && mc[i].etat == Melee.REPOS && tirDans[i] < 0f) {
                tirer(i, q);
                return;
            }
        }
        int q = plusProche(i, VISEE);
        melee.attaquer(mc[i], q >= 0 ? mc[q] : null);
    }

    void garde(boolean tenir) {
        int i = joueur();
        if (i >= 0 && mc[i] != null) melee.parer(mc[i], tenir);
    }

    void esquiver(double est, double nord) {
        int i = joueur();
        if (i >= 0 && mc[i] != null) melee.esquiver(mc[i], est, nord);
    }

    // ---------------------------------------------------------------- Chaque image

    void avancer(float delta) {
        temps += delta;
        melee.terrain = e.terrain;
        melee.obstacles = e.obstacles;
        melee.avancer(delta);
        if (fin < 0f) {
            for (int i = 0; i < n; i++) {
                if (corps[i] == null) continue;
                Combat.Combattant x = r.tous.get(i);
                if (x.etat == Combat.FUI && !x.joueur) fuir(i, delta);
                else if (!x.joueur && enJeu(i)) mener(i, delta);
                // Un tir qui part du geste.
                if (tirDans[i] >= 0f) {
                    tirDans[i] -= delta;
                    if (!enJeu(i) || mc[i].etat == Melee.CHANCELLE) tirDans[i] = -1f;
                    else if (tirDans[i] < 0f) lacher(i);
                }
            }
            voler(delta);
            juger(delta);
        }
        // Les poses au sol, après la chute.
        for (int i = 0; i < n; i++) {
            if (pose[i] >= 0f && temps >= pose[i] && corps[i] != null) {
                pose[i] = -1f;
                geste(corps[i], r.tous.get(i).etat == Combat.MORT ? "mort_au_sol" : "a_terre_assomme");
            }
        }
        if (fin >= 0f && temps >= fin) finir();
    }

    /** L'ordinateur mène i : un adversaire, la distance, le tir, le coup, le pas de côté. */
    private void mener(int i, float delta) {
        Melee.Combattant c = mc[i];
        Personnage p = corps[i];
        attente[i] -= delta;
        recible[i] -= delta;
        if (!enJeu(cible[i]) || recible[i] <= 0f) {
            cible[i] = plusProche(i, 1e9);
            recible[i] = 1f + hasard.nextFloat();
        }
        int q = cible[i];
        if (q < 0 || c.immobile() || c.etat == Melee.PARADE || tirDans[i] >= 0f) return;
        FirstScreen.ecart(p.position, corps[q].position, ec);
        double d = Math.max(1e-6, Math.hypot(ec[0], ec[1]));
        double ue = ec[0] / d, un = ec[1] / d;
        boolean libre = p.animation == null || p.animation.mobile || p.animation.mode == Animations.BOUCLE;
        // Le tireur : à bonne distance, il tire ; trop loin, il approche ; trop près, il se bat.
        if (tirs[i] > 0 && d > TIR_MIN) {
            double portee = javelot(i) ? PORTEE_JET : PORTEE_ARC;
            if (d <= portee) {
                p.orienter(ue, un);
                if (attente[i] <= 0f && c.etat == Melee.REPOS && libre) tirer(i, q);
                return;
            }
        }
        double voulu = c.profil.portee * 0.8;
        double est = 0.0, nord = 0.0;
        if (d > voulu + 0.15) {
            double v = d > 4.0 ? COURSE : PAS_COMBAT;
            est = ue * v;
            nord = un * v;
            // Près du but, ceux qui visent le même adversaire se répartissent autour de lui (chacun de son côté).
            if (d < 4.0) {
                int rang = 0, nb = 0;
                for (int k = 0; k < n; k++) {
                    if (cible[k] != q || !enJeu(k) || r.tous.get(k).camp != r.tous.get(i).camp) continue;
                    if (k < i) rang++;
                    nb++;
                }
                if (nb > 1) {
                    double tour = (rang - (nb - 1) / 2.0) * ENCERCLER * (4.0 - d) / 4.0;
                    est += -un * tour * v;
                    nord += ue * tour * v;
                }
            }
        } else {
            if (d < voulu * 0.55) {
                est = -ue * PAS_COMBAT * 0.5;
                nord = -un * PAS_COMBAT * 0.5;
            } else if (attente[i] > 0.3f) {
                // En attendant son coup, il tourne autour (et change parfois de sens).
                if (hasard.nextFloat() < delta * 0.4f) cote[i] = -cote[i];
                est = -un * cote[i] * PAS_COTE;
                nord = ue * cote[i] * PAS_COTE;
            }
            // Contre le joueur, ASSAILLANTS au plus frappent à la fois ; les autres attendent leur tour en tournant autour.
            if (attente[i] <= 0f && r.tous.get(q).joueur && assaillants(q, i) >= ASSAILLANTS) attente[i] = 0.25f + hasard.nextFloat() * 0.3f;
            if (attente[i] <= 0f && c.etat == Melee.REPOS && melee.attaquer(c, mc[q])) {
                attente[i] = PAUSE_MIN + hasard.nextFloat() * PAUSE_HASARD * (1.2f - c.adresse);
                return;
            }
        }
        // Les siens trop près le repoussent.
        for (int k = 0; k < n; k++) {
            if (k == i || corps[k] == null || !debout(k) || r.tous.get(k).camp != r.tous.get(i).camp) continue;
            FirstScreen.ecart(corps[k].position, p.position, ec);
            double dk = Math.hypot(ec[0], ec[1]);
            if (dk < ECARTEMENT && dk > 1e-6) {
                est += ec[0] / dk * (ECARTEMENT - dk) * POUSSEE;
                nord += ec[1] / dk * (ECARTEMENT - dk) * POUSSEE;
            }
        }
        if (libre && (est != 0.0 || nord != 0.0)) p.deplacer(est * delta, nord * delta, delta, e.terrain, point, e.obstacles);
        if (d <= voulu + 1.0) p.orienter(ue, un);
    }

    /** Ceux (autres que i) qui sont en train de frapper q : leur coup est parti ou vient de tomber. */
    private int assaillants(int q, int i) {
        int nb = 0;
        for (int k = 0; k < n; k++) {
            if (k == i || cible[k] != q || mc[k] == null) continue;
            if (mc[k].etat == Melee.PREPARE || (mc[k].etat == Melee.RECUPERE && mc[k].temps < mc[k].duree - mc[k].profil.recupere * 0.5f)) nb++;
        }
        return nb;
    }

    private void fuir(int i, float delta) {
        FirstScreen.ecart(e.joueur.position, corps[i].position, ec);
        double l = Math.max(0.1, Math.hypot(ec[0], ec[1]));
        if (l > 45.0) return;
        corps[i].deplacer(ec[0] / l * COURSE * delta, ec[1] / l * COURSE * delta, delta, e.terrain, point, e.obstacles);
        if (corps[i].animation == null) geste(corps[i], "fuir_debandade");
    }

    private boolean javelot(int i) {
        Combat.Combattant x = r.tous.get(i);
        return x.arme >= 0 && Biens.get(x.arme).competence == Fiche.JET;
    }

    /** Le geste du tir commence ; le trait part DEPART_* s plus tard (lacher). */
    private void tirer(int i, int q) {
        boolean jet = javelot(i);
        FirstScreen.ecart(corps[i].position, corps[q].position, ec);
        corps[i].orienter(ec[0], ec[1]);
        geste(corps[i], jet ? "lancer_javelot" : "tirer_arc");
        tirDans[i] = jet ? DEPART_JET : DEPART_ARC;
        tirCible[i] = q;
        attente[i] = (jet ? RECHARGE_JET : RECHARGE_ARC) + (jet ? DEPART_JET : DEPART_ARC) + hasard.nextFloat() * 0.8f;
    }

    private void lacher(int i) {
        int q = tirCible[i];
        tirDans[i] = -1f;
        if (!enJeu(q)) return;
        boolean jet = javelot(i);
        Trait t = new Trait();
        t.tireur = i;
        t.javelot = jet;
        System.arraycopy(corps[i].position, 0, t.position, 0, 3);
        // Il vise là où l'adversaire sera, à peu près, avec une erreur selon son adresse.
        FirstScreen.ecart(corps[i].position, corps[q].position, ec);
        double d = Math.max(1e-6, Math.hypot(ec[0], ec[1]));
        double v = jet ? VITESSE_JET : VITESSE_ARC;
        double erreur = (hasard.nextDouble() - 0.5) * (0.35 - 0.3 * mc[i].adresse);
        double a = Math.atan2(ec[1], ec[0]) + erreur;
        t.est = Math.cos(a) * v;
        t.nord = Math.sin(a) * v;
        t.reste = d + 2.0;
        traits.add(t);
        tirs[i]--;
        tires++;
        corps[i].orienter(ec[0], ec[1]);
    }

    /** Les traits volent ; le premier adversaire qu'ils croisent est touché (ou les arrête). */
    private void voler(float delta) {
        for (java.util.Iterator<Trait> it = traits.iterator(); it.hasNext(); ) {
            Trait t = it.next();
            double pas = Math.hypot(t.est, t.nord) * delta;
            Personnage.decaler(t.position, t.est * delta, t.nord * delta, t.position);
            t.reste -= pas;
            int camp = r.tous.get(t.tireur).camp;
            int touche = -1;
            for (int q = 0; q < n; q++) {
                if (!enJeu(q) || r.tous.get(q).camp == camp) continue;
                FirstScreen.ecart(t.position, corps[q].position, ec);
                if (Math.hypot(ec[0], ec[1]) < RAYON_TRAIT) {
                    touche = q;
                    break;
                }
            }
            if (touche >= 0) {
                float arme = t.javelot ? DEGATS_JET : DEGATS_ARC;
                Melee.Combattant a = mc[t.tireur] != null ? mc[t.tireur] : mc[touche];
                if (!melee.arreter(a, mc[touche], arme)) {
                    melee.blesser(a, mc[touche], arme);
                    auBut++;
                }
                it.remove();
            } else if (t.reste <= 0.0) it.remove();
        }
    }

    /** i tombe : à terre ou mort, le moral de son camp baisse ; sous le seuil, ce camp s'enfuit. */
    private void tomber(int i) {
        Combat.Combattant x = r.tous.get(i);
        x.sante = 0f;
        float survie = x.camp == Combat.NOUS ? Combat.SURVIE_NOUS : Combat.SURVIE_EUX;
        x.etat = x.joueur || hasard.nextFloat() < survie ? Combat.A_TERRE : Combat.MORT;
        Combat.perte(r, x);
        if (mc[i] != null) melee.mettre(mc[i], Melee.HORS);
        tirDans[i] = -1f;
        if (corps[i] != null) {
            geste(corps[i], x.etat == Combat.MORT ? "mourir" : "tomber_au_sol");
            pose[i] = temps + 1.0f;
        }
        if (x.joueur) aTerre = temps;
        if (r.moral[x.camp] < Combat.MORAL_FUITE) deroute(x.camp);
    }

    /** Le camp s'enfuit (le joueur, lui, reste maître de ses pas). */
    private void deroute(int camp) {
        for (int i = 0; i < n; i++) {
            Combat.Combattant x = r.tous.get(i);
            if (x.camp != camp || x.joueur || x.etat != Combat.DEBOUT) continue;
            x.etat = Combat.FUI;
            if (mc[i] != null) melee.mettre(mc[i], Melee.HORS);
            tirDans[i] = -1f;
            if (corps[i] != null) geste(corps[i], "fuir_debandade");
        }
    }

    /** Qui a gagné ? Un camp sans personne debout perd ; le joueur loin de tout brigand rompt ; à terre ou trop long : la suite est tirée. */
    private void juger(float delta) {
        int[] debout = new int[2];
        for (int i = 0; i < n; i++) if (corps[i] != null && debout(i)) debout[r.tous.get(i).camp]++;
        int j = joueur();
        Combat.Combattant moi = j >= 0 ? r.tous.get(j) : null;
        if (debout[Combat.EUX] == 0) r.vainqueur = Combat.NOUS;
        else if (debout[Combat.NOUS] == 0) r.vainqueur = Combat.EUX;
        else if (moi != null && moi.etat == Combat.DEBOUT && plusProche(j, FUITE) < 0) {
            // Le joueur s'est éloigné : il rompt le combat, sa bande le suit.
            moi.etat = Combat.FUI;
            deroute(Combat.NOUS);
            r.vainqueur = Combat.EUX;
        } else if ((moi != null && moi.etat != Combat.DEBOUT && temps > aTerre + A_TERRE) || temps > DUREE_MAX) {
            Combat.poursuivre(r, r.graine + 1L);
            for (int i = 0; i < n; i++) {
                Combat.Combattant x = r.tous.get(i);
                if (corps[i] == null || mc[i] == null || mc[i].etat == Melee.HORS) continue;
                melee.mettre(mc[i], Melee.HORS);
                if (x.etat == Combat.A_TERRE || x.etat == Combat.MORT) {
                    geste(corps[i], x.etat == Combat.MORT ? "mourir" : "tomber_au_sol");
                    pose[i] = temps + 1.0f;
                } else if (x.etat == Combat.FUI) geste(corps[i], "fuir_debandade");
            }
            if (r.vainqueur < 0) r.vainqueur = Combat.EUX;
        }
        if (r.vainqueur >= 0) {
            fin = temps + ATTENTE_FIN;
            traits.clear();
            // Les vaincus encore debout (sans corps à l'écran) s'enfuient.
            for (Combat.Combattant x : r.tous) if (x.etat == Combat.DEBOUT && x.camp != r.vainqueur) x.etat = Combat.FUI;
        }
    }

    /** L'écran garde la trace (brigands à terre, morts, en fuite ; compagnons morts au sol), puis l'après-bataille de Brigands. */
    private void finir() {
        Joueur j = e.histoire.joueur;
        for (int i = 0; i < n; i++) {
            Combat.Combattant x = r.tous.get(i);
            Personnage c = corps[i];
            if (c == null) continue;
            if (x.camp == Combat.EUX) {
                for (FirstScreen.Brigand b : e.brigandsVus) {
                    if (b.corps != c) continue;
                    b.etat = x.etat == Combat.MORT ? FirstScreen.B_MORT : x.etat == Combat.A_TERRE ? FirstScreen.B_A_TERRE : x.etat == Combat.FUI ? FirstScreen.B_FUITE : FirstScreen.B_CAMP;
                    b.reste = b.etat == FirstScreen.B_FUITE ? 5f : 2f;
                }
            } else if (x.etat == Combat.MORT) e.cadavres.add(c);
            else if (x.etat == Combat.A_TERRE) geste(c, "se_relever");
            else if (c != e.joueur) c.arreter();
        }
        int moi = joueur();
        if (r.vainqueur == Combat.NOUS && moi >= 0 && r.tous.get(moi).etat == Combat.DEBOUT) geste(e.joueur, "cri_de_guerre");
        // Jouée : l'écran ne la recommence pas en attendant que l'après-bataille la retire (Joueur.bataille).
        e.batailleJouee = r;
        e.bataille = null;
        e.jouer(() -> j.brigands().apresBataille());
    }
}
