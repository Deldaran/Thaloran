"""
Lot K5 : les bruitages de Thaloran, fabriqués par synthèse (aucun enregistrement).
Lancer :  py outils/bruitages.py      ->  assets/sons/*.wav  (44,1 kHz, 16 bits, mono)

Chaque son est une petite recette physique :
- métal : une somme de résonances inharmoniques qui s'éteignent (enclume, épée, pièces, cloche) ;
- bois et chair : un choc sourd (bruit filtré bas, très court) et quelques modes graves ;
- souffles : du bruit filtré dont la bande glisse (lame qui fend l'air, soufflet, faux) ;
- grincements : un frottement (impulsions irrégulières) dans un résonateur (porte, coffre) ;
- ambiances en boucle : vent, pluie, feu, oiseaux, grillons ; la fin se fond dans le début.
Les variantes (nom_1, nom_2…) changent un peu chaque coup : le jeu en tire une au hasard.
"""
import os
import zlib
import numpy as np
from scipy import signal
from scipy.io import wavfile

TAUX = 44100
SORTIE = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'assets', 'sons')


# ---------------------------------------------------------------- outils

def temps(duree):
    return np.arange(int(duree * TAUX)) / TAUX


def bruit(duree, r):
    return r.standard_normal(int(duree * TAUX))


def filtre(x, bas=None, haut=None, ordre=2):
    """Passe-bande (bas, haut en Hz) ; l'un des deux peut manquer."""
    if bas and haut:
        sos = signal.butter(ordre, [bas, haut], 'bandpass', fs=TAUX, output='sos')
    elif bas:
        sos = signal.butter(ordre, bas, 'highpass', fs=TAUX, output='sos')
    else:
        sos = signal.butter(ordre, haut, 'lowpass', fs=TAUX, output='sos')
    return signal.sosfilt(sos, x)


def enveloppe(n, attaque, chute, courbe=1.0):
    """Montée linéaire puis chute exponentielle (chute = temps pour perdre 60 dB, en s)."""
    t = np.arange(n) / TAUX
    e = np.exp(-6.9 * t / max(chute, 1e-4)) ** courbe
    a = int(attaque * TAUX)
    if a > 0:
        e[:a] *= np.linspace(0, 1, a)
    return e


def modes(duree, frequences, chutes, amplitudes, r=None, desaccord=0.0):
    """Résonances : des sinus qui s'éteignent chacun à son rythme."""
    t = temps(duree)
    x = np.zeros_like(t)
    for f, c, a in zip(frequences, chutes, amplitudes):
        if r is not None and desaccord:
            f *= 1.0 + r.uniform(-desaccord, desaccord)
        phase = r.uniform(0, 2 * np.pi) if r is not None else 0.0
        x += a * np.sin(2 * np.pi * f * t + phase) * np.exp(-6.9 * t / c)
    return x


def choc(duree, r, bas, haut, chute):
    """Un choc : un bruit très court, filtré."""
    x = bruit(duree, r)
    x = filtre(x, bas, haut)
    return x * enveloppe(len(x), 0.0005, chute)


def placer(fond, son, debut):
    i = int(debut * TAUX)
    fin = min(len(fond), i + len(son))
    fond[i:fin] += son[:fin - i]
    return fond


def melange(*sons):
    """Additionne des sons de longueurs différentes (le plus court est complété par du silence)."""
    n = max(len(x) for x in sons)
    sortie = np.zeros(n)
    for x in sons:
        sortie[:len(x)] += x
    return sortie


def boucle(x, fondu=1.0):
    """La fin se fond dans le début : on peut répéter le son sans couture."""
    f = int(fondu * TAUX)
    debut, fin = x[:f], x[-f:]
    m = np.linspace(0, 1, f)
    corps = x[f:-f] if len(x) > 2 * f else x[f:]
    raccord = fin * (1 - m) + debut * m
    return np.concatenate([corps, raccord])


def ecrire(nom, x, niveau=0.8):
    """Normalise (crête à « niveau ») et écrit en 16 bits ; un petit fondu évite les clics aux bords."""
    x = np.asarray(x, dtype=np.float64)
    x = x - np.mean(x)
    n = min(len(x) // 4, int(0.004 * TAUX))
    if n > 0 and not nom.startswith('amb_'):
        x[-n:] *= np.linspace(1, 0, n)
    crete = np.max(np.abs(x)) or 1.0
    x = x / crete * niveau
    wavfile.write(os.path.join(SORTIE, nom + '.wav'), TAUX, (x * 32767).astype(np.int16))


def variantes(nom, combien, recette, niveau=0.8):
    for k in range(combien):
        r = np.random.default_rng(zlib.crc32(nom.encode()) % 100000 + k * 7919)
        ecrire('%s_%d' % (nom, k + 1), recette(r), niveau)


# ---------------------------------------------------------------- interface

def clic(r):
    # Un petit déclic de bois sec, avec un corps grave : doux à l'oreille, répété souvent.
    x = choc(0.06, r, 1800, 6000, 0.012) * 0.6 + modes(0.06, [620, 1340], [0.03, 0.02], [0.5, 0.25], r)
    return x


def survol(r):
    return choc(0.04, r, 3000, 9000, 0.008) * 0.5 + modes(0.04, [1900], [0.015], [0.3], r)


def page(r):
    # Une page qu'on tourne : un frottement de papier qui enfle puis retombe.
    d = 0.32
    x = filtre(bruit(d, r), 1500, 9000)
    t = temps(d)
    e = np.sin(np.pi * np.clip(t / d, 0, 1)) ** 1.5 * (1 + 0.4 * np.sin(2 * np.pi * 23 * t))
    return x * e + choc(d, r, 800, 3000, 0.02) * 0.3


def valider(r):
    # Une note grave de luth pincée, puis sa quinte : « c'est fait ».
    x = np.zeros(int(0.7 * TAUX))
    for debut, f in ((0.0, 220.0), (0.09, 330.0)):
        corde = modes(0.6, [f, 2 * f, 3 * f, 4.1 * f], [0.5, 0.35, 0.25, 0.12], [1, 0.5, 0.25, 0.1], r)
        placer(x, corde * enveloppe(len(corde), 0.002, 0.6), debut)
    return x


def pieces(r):
    # Quelques pièces qui tintent en tombant l'une sur l'autre.
    x = np.zeros(int(0.6 * TAUX))
    t0 = 0.0
    for k in range(r.integers(4, 7)):
        f = r.uniform(2800, 4200)
        p = modes(0.25, [f, f * 1.47, f * 2.09, f * 2.76], [0.18, 0.12, 0.08, 0.06], [1, 0.6, 0.4, 0.2], r, 0.01)
        p += choc(0.25, r, 4000, 12000, 0.005) * 0.4
        placer(x, p * r.uniform(0.4, 1.0), t0)
        t0 += r.uniform(0.03, 0.09)
    return x


# ---------------------------------------------------------------- pas

def pas_terre(r):
    return choc(0.18, r, 60, 900, 0.06) + choc(0.18, r, 900, 3500, 0.02) * 0.35


def pas_herbe(r):
    # Le choc est amorti, les brins frottent un peu plus longtemps.
    x = choc(0.25, r, 60, 600, 0.05) * 0.7
    froissement = filtre(bruit(0.25, r), 2500, 9000) * enveloppe(int(0.25 * TAUX), 0.01, 0.12)
    return x + froissement * 0.5


def pas_pierre(r):
    # Pavés : un claquement plus sec, un peu de gravier.
    x = choc(0.15, r, 200, 2500, 0.03) + modes(0.15, [r.uniform(700, 1100)], [0.04], [0.3], r)
    gravier = np.zeros(int(0.15 * TAUX))
    for k in range(6):
        placer(gravier, choc(0.02, r, 3000, 9000, 0.004) * r.uniform(0.1, 0.3), r.uniform(0.0, 0.06))
    return x + gravier


def pas_neige(r):
    # La neige crisse : de petits craquements serrés.
    d = 0.3
    x = np.zeros(int(d * TAUX))
    for k in range(40):
        placer(x, choc(0.01, r, 1500, 7000, 0.003) * r.uniform(0.2, 1.0), r.uniform(0.0, 0.18) ** 1.4)
    return x + choc(d, r, 60, 400, 0.08) * 0.5


def pas_boue(r):
    # La boue fait ventouse : un choc gras, puis un petit bruit de succion qui monte.
    d = 0.35
    x = choc(d, r, 50, 500, 0.08)
    t = temps(d)
    succion = filtre(bruit(d, r), 300, 1500) * np.exp(-((t - 0.16) / 0.04) ** 2)
    return x + succion * 0.6


def pas_eau(r):
    d = 0.45
    x = filtre(bruit(d, r), 400, 6000) * enveloppe(int(d * TAUX), 0.005, 0.25)
    for k in range(8):
        f = r.uniform(600, 1800)
        goutte = modes(0.08, [f], [0.05], [0.3], r)
        placer(x, goutte, r.uniform(0.05, 0.3))
    return x + choc(d, r, 80, 600, 0.08) * 0.6


# ---------------------------------------------------------------- travail

def hache(r):
    # La lame mord le bois : un choc sourd, un éclat qui craque, une résonance de bûche.
    x = choc(0.4, r, 80, 1200, 0.1) + choc(0.4, r, 1500, 6000, 0.03) * 0.6
    x += modes(0.4, [r.uniform(160, 220), r.uniform(420, 520)], [0.12, 0.06], [0.6, 0.3], r)
    return x


def enclume(r):
    # Marteau sur le fer chaud : une sonnerie claire, très inharmonique.
    f = r.uniform(1050, 1200)
    x = modes(1.4, [f, f * 2.76, f * 5.40, f * 8.93, f * 1.59], [1.1, 0.7, 0.4, 0.25, 0.8], [1, 0.6, 0.35, 0.2, 0.4], r, 0.004)
    return x + choc(1.4, r, 2000, 10000, 0.01) * 0.8


def marteau_bois(r):
    # Un clou qu'on enfonce : choc mat et un tintement court de clou.
    return choc(0.25, r, 100, 2000, 0.05) + modes(0.25, [r.uniform(2400, 2900)], [0.06], [0.35], r)


def scie(r):
    # Un aller de scie : des dents qui raclent, à la cadence du geste.
    d = 0.55
    t = temps(d)
    x = filtre(bruit(d, r), 1500, 6500)
    dents = 0.55 + 0.45 * np.sign(np.sin(2 * np.pi * (140 + 60 * t / d) * t))
    geste = np.sin(np.pi * np.clip(t / d, 0, 1)) ** 0.8
    return x * dents * geste


def pioche(r):
    # La pointe sur la pierre : un claquement aigu, des éclats qui retombent.
    x = choc(0.35, r, 800, 8000, 0.02) + modes(0.35, [r.uniform(1800, 2600), r.uniform(4200, 5200)], [0.05, 0.03], [0.4, 0.2], r)
    for k in range(8):
        placer(x, choc(0.02, r, 3000, 9000, 0.004) * r.uniform(0.1, 0.3), r.uniform(0.05, 0.25))
    return x


def ciseau_pierre(r):
    # Le ciseau du tailleur : un tic métallique plus fin.
    return choc(0.2, r, 2000, 9000, 0.01) + modes(0.2, [r.uniform(3000, 3600)], [0.05], [0.3], r)


def pelle(r):
    # La pelle entre dans la terre : un frottement granuleux.
    d = 0.4
    x = filtre(bruit(d, r), 150, 2500) * enveloppe(int(d * TAUX), 0.02, 0.25)
    return x + choc(d, r, 60, 500, 0.06) * 0.6


def souffle(r, bas, haut, d, montee=0.35):
    """Du bruit dont la bande glisse vers le haut puis retombe (une lame, une faux, un soufflet)."""
    n = int(d * TAUX)
    x = bruit(d, r)
    sortie = np.zeros(n)
    pas = 512
    for i in range(0, n, pas):
        u = i / n
        centre = bas + (haut - bas) * np.sin(np.pi * u) ** 2
        bloc = filtre(x[max(0, i - 2048):i + pas], centre * 0.7, min(centre * 1.4, TAUX / 2 - 100))
        sortie[i:i + pas] = bloc[-len(sortie[i:i + pas]):]
    t = temps(d)
    e = np.where(t < d * montee, (t / (d * montee)) ** 2, np.exp(-6 * (t - d * montee) / d))
    return sortie * e


def faux(r):
    return souffle(r, 900, 4500, 0.4)


def soufflet(r):
    return souffle(r, 150, 700, 0.7, 0.5)


def eau_verse(r):
    d = 0.9
    x = filtre(bruit(d, r), 500, 5000) * enveloppe(int(d * TAUX), 0.05, 0.9)
    for k in range(25):
        f = r.uniform(500, 2200)
        placer(x, modes(0.06, [f], [0.04], [0.25], r), r.uniform(0.0, 0.7))
    return x


def plouf(r):
    return melange(pas_eau(r), choc(0.5, r, 50, 300, 0.15))


def cloche(r):
    # Une grosse cloche de chapelle : fondamentale, tierce mineure, quinte, octave, longue traîne.
    f = r.uniform(196, 205)
    return modes(4.5, [f * 0.5, f, f * 1.19, f * 1.5, f * 2.0, f * 2.52, f * 2.66],
                 [4.0, 3.2, 2.5, 2.2, 1.8, 1.2, 1.0], [0.6, 1.0, 0.5, 0.4, 0.5, 0.25, 0.2], r, 0.002) * enveloppe(int(4.5 * TAUX), 0.003, 5.0)


def bois_clac(r):
    # Le battant d'un métier à tisser, une poterie qu'on pose : un clac de bois.
    return choc(0.15, r, 400, 3000, 0.02) + modes(0.15, [r.uniform(800, 1100), r.uniform(1900, 2300)], [0.05, 0.03], [0.5, 0.25], r)


# ---------------------------------------------------------------- combat

def lame_air(r):
    return souffle(r, 1200, 5500, 0.28, 0.45)


def epee_choc(r):
    # Deux lames qui se rencontrent : un éclat métallique bref et une vibration.
    f = r.uniform(2300, 2900)
    x = modes(0.9, [f, f * 1.73, f * 2.41, f * 3.88, f * 0.61], [0.6, 0.4, 0.3, 0.15, 0.5], [1, 0.7, 0.5, 0.25, 0.4], r, 0.006)
    return x + choc(0.9, r, 2500, 12000, 0.012) * 1.2


def coup(r):
    # Un coup qui porte sur un corps : un choc mat et grave.
    return choc(0.25, r, 50, 700, 0.06) * 1.2 + choc(0.25, r, 700, 3000, 0.02) * 0.4


def bouclier(r):
    return choc(0.3, r, 60, 1500, 0.07) + modes(0.3, [r.uniform(140, 180), r.uniform(330, 380)], [0.12, 0.08], [0.6, 0.3], r)


def arc(r):
    # La corde relâchée : un « twang » grave qui vibre et s'amortit vite.
    d = 0.5
    t = temps(d)
    f = r.uniform(95, 115)
    corde = np.sin(2 * np.pi * f * t + 3 * np.exp(-t * 30) * np.sin(2 * np.pi * f * 2 * t)) * np.exp(-t * 12)
    return corde + souffle(r, 800, 3000, d, 0.1) * 0.25


def chute(r):
    # Un corps qui tombe : un gros choc sourd, puis l'équipement qui frotte.
    x = choc(0.6, r, 40, 400, 0.12) * 1.3
    x += filtre(bruit(0.6, r), 1000, 5000) * enveloppe(int(0.6 * TAUX), 0.02, 0.3) * 0.25
    return x


# ---------------------------------------------------------------- objets

def grincement(r, d, f0, f1):
    """Un frottement : des impulsions irrégulières (leur cadence fait la note) dans quelques résonances."""
    n = int(d * TAUX)
    t = temps(d)
    cadence = f0 + (f1 - f0) * np.sin(np.pi * t / d * 0.5) + r.normal(0, 4, n).cumsum() / 200
    phase = np.cumsum(cadence / TAUX)
    impulsions = (np.diff(np.floor(phase), prepend=0) > 0).astype(float) * r.uniform(0.6, 1.0, n)
    x = np.zeros(n)
    for f, q in ((r.uniform(600, 800), 0.01), (r.uniform(1400, 1700), 0.006), (r.uniform(2600, 3000), 0.004)):
        b, a = signal.iirpeak(f, f / (f * q * 10), fs=TAUX)
        x += signal.lfilter(b, a, impulsions)
    return x * np.sin(np.pi * np.clip(t / d, 0, 1)) ** 0.6


def porte_ouvre(r):
    return grincement(r, 0.9, 40, 90) + choc(0.9, r, 60, 500, 0.08) * 0.3


def porte_ferme(r):
    return choc(0.5, r, 40, 600, 0.12) * 1.2 + modes(0.5, [r.uniform(90, 120)], [0.2], [0.5], r) + choc(0.5, r, 1500, 5000, 0.02) * 0.3


def toc(r):
    # Trois coups à une porte.
    x = np.zeros(int(0.8 * TAUX))
    for k in range(3):
        placer(x, choc(0.15, r, 150, 2000, 0.04) + modes(0.15, [r.uniform(180, 220)], [0.06], [0.5], r), k * 0.22 + r.uniform(0, 0.02))
    return x


def coffre(r):
    return melange(grincement(r, 0.5, 60, 120) * 0.7, bois_clac(r) * 0.6)


def feu_allume(r):
    return souffle(r, 200, 1500, 0.8, 0.3) + feu_crepite(r, 0.8) * 0.6


def feu_crepite(r, d):
    x = filtre(bruit(d, r), 100, 900) * 0.25
    for k in range(int(d * 18)):
        placer(x, choc(0.03, r, 1500, 9000, 0.006) * r.uniform(0.2, 1.0), r.uniform(0, d))
    return x


# ---------------------------------------------------------------- ambiances (boucles)

def amb_vent(r):
    d = 12.0
    t = temps(d + 1.0)
    x = filtre(bruit(d + 1.0, r), 80, 900, 1)
    rafales = 0.55 + 0.45 * np.sin(2 * np.pi * t / 6.5 + 1.0) * np.sin(2 * np.pi * t / 2.9)
    sifflement = filtre(bruit(d + 1.0, r), 600, 1400, 2) * (0.5 + 0.5 * np.sin(2 * np.pi * t / 4.1)) * 0.3
    return boucle(x * rafales + sifflement)


def amb_pluie(r):
    d = 10.0
    x = filtre(bruit(d + 1.0, r), 800, 9000) * 0.5
    for k in range(int(d * 90)):
        f = r.uniform(1500, 5000)
        placer(x, modes(0.03, [f], [0.015], [r.uniform(0.05, 0.25)], r), r.uniform(0, d + 0.9))
    return boucle(x)


def amb_feu(r):
    return boucle(feu_crepite(r, 9.0) + filtre(bruit(9.0, r), 40, 200) * 0.4)


def chant_oiseau(r):
    """Une petite phrase : quelques notes qui glissent, comme un merle ou une mésange."""
    x = np.array([])
    for k in range(r.integers(2, 6)):
        d = r.uniform(0.05, 0.14)
        t = temps(d)
        f0, f1 = r.uniform(2200, 4500), r.uniform(2200, 5500)
        f = f0 + (f1 - f0) * (t / d) ** r.uniform(0.5, 2.0)
        note = np.sin(2 * np.pi * np.cumsum(f) / TAUX) * np.sin(np.pi * t / d) ** 2
        x = np.concatenate([x, note, np.zeros(int(r.uniform(0.02, 0.08) * TAUX))])
    return x


def amb_oiseaux(r):
    d = 14.0
    x = filtre(bruit(d + 1.0, r), 200, 1200) * 0.05
    t0 = 0.3
    while t0 < d:
        placer(x, chant_oiseau(r) * r.uniform(0.15, 0.5), t0)
        t0 += r.uniform(0.6, 2.5)
    return boucle(x)


def amb_grillons(r):
    d = 10.0
    t = temps(d + 1.0)
    x = np.zeros_like(t)
    for k in range(5):
        f = r.uniform(4200, 5200)
        stridule = 0.5 + 0.5 * np.sign(np.sin(2 * np.pi * r.uniform(28, 40) * t))
        phrase = (np.sin(2 * np.pi * t / r.uniform(0.8, 1.4) + r.uniform(0, 6)) > 0.2).astype(float)
        x += np.sin(2 * np.pi * f * t) * stridule * phrase * r.uniform(0.15, 0.35)
    return boucle(filtre(x, 3000, 8000) + filtre(bruit(d + 1.0, r), 100, 600) * 0.03)


# ---------------------------------------------------------------- lot J2 : les cris des bêtes

def voix(r, f0, formants, env, souffle=0.04, rauque=0.0):
    """Une voix : une suite d'impulsions à la hauteur f0 (qui varie dans le temps, avec un peu d'irrégularité),
    passée dans des résonances fixes (les formants, qui font la voyelle), plus un peu de souffle."""
    n = len(f0)
    f = f0 * (1.0 + r.normal(0.0, 0.006, n))
    phase = np.cumsum(f) / TAUX
    source = 2.0 * (phase % 1.0) - 1.0
    source = filtre(source, None, 3500, 1) + rauque * filtre(r.standard_normal(n), 200, 2000)
    x = np.zeros(n)
    for fc, largeur, gain in formants:
        x += gain * filtre(source, fc - largeur / 2.0, fc + largeur / 2.0)
    x += souffle * filtre(r.standard_normal(n), 400, 5000)
    return x * env


def courbe(d, points):
    """Une courbe dans le temps qui passe par ces points (t de 0 à 1, valeur)."""
    t = np.linspace(0.0, 1.0, int(d * TAUX))
    return np.interp(t, [p[0] for p in points], [p[1] for p in points])


def mouton(r):
    """Le bêlement : « bêêê », une voix haute qui chevrote (la force tremble à ~8 Hz)."""
    d = r.uniform(0.65, 1.0)
    f0 = courbe(d, [(0, 300), (0.15, 380), (0.8, 350), (1, 300)]) * r.uniform(0.85, 1.15)
    t = temps(d)
    tremble = 0.6 + 0.4 * np.sin(2 * np.pi * r.uniform(7, 10) * t)
    env = courbe(d, [(0, 0), (0.06, 1), (0.8, 0.8), (1, 0)]) * tremble
    return voix(r, f0, [(750, 300, 1.0), (1600, 400, 0.6), (2700, 500, 0.3)], env, 0.05, 0.15)


def vache(r):
    """Le meuglement : « mmmeuh », grave, la bouche fermée puis ouverte, la hauteur qui monte puis retombe."""
    d = r.uniform(1.3, 1.9)
    f0 = courbe(d, [(0, 105), (0.3, 140), (0.7, 135), (1, 95)]) * r.uniform(0.9, 1.1)
    ferme = voix(r, f0, [(250, 150, 1.0), (500, 200, 0.3)], np.ones(len(f0)), 0.01)
    ouvert = voix(r, f0, [(450, 200, 1.0), (850, 300, 0.7), (2300, 400, 0.15)], np.ones(len(f0)), 0.03, 0.1)
    ouvre = courbe(d, [(0, 0), (0.25, 0), (0.45, 1), (1, 1)])
    env = courbe(d, [(0, 0), (0.08, 0.7), (0.4, 1), (0.85, 0.8), (1, 0)])
    return (ferme * (1 - ouvre) + ouvert * ouvre) * env


def cheval(r):
    """Le hennissement : une voix aiguë qui tremble fort et redescend, puis quelques souffles par les naseaux."""
    d = r.uniform(1.0, 1.4)
    t = temps(d)
    f0 = courbe(d, [(0, 950), (0.3, 850), (0.7, 600), (1, 420)]) * r.uniform(0.9, 1.1)
    f0 = f0 * (1.0 + 0.08 * np.sin(2 * np.pi * r.uniform(13, 18) * t))
    env = courbe(d, [(0, 0), (0.05, 1), (0.6, 0.8), (1, 0)]) * (0.75 + 0.25 * np.sin(2 * np.pi * r.uniform(13, 18) * t))
    x = voix(r, f0, [(1100, 500, 1.0), (2200, 600, 0.5), (3200, 600, 0.2)], env, 0.08, 0.2)
    fin = np.zeros(int((d + 0.6) * TAUX))
    placer(fin, x, 0.0)
    for k in range(r.integers(2, 4)):
        s = filtre(bruit(0.12, r), 200, 1200) * enveloppe(int(0.12 * TAUX), 0.01, 0.12)
        placer(fin, s * 0.5, d + 0.05 + k * 0.15)
    return fin


def ane(r):
    """Le braiment : « hi-han » répété, l'aspiration aiguë et soufflée, l'expiration grave et rauque."""
    n = r.integers(3, 5)
    fin = np.zeros(int((n * 0.75 + 0.4) * TAUX))
    t0 = 0.0
    for k in range(n):
        dh = r.uniform(0.28, 0.36)
        hi = voix(r, courbe(dh, [(0, 750), (1, 850)]) * r.uniform(0.9, 1.1), [(1300, 600, 1.0), (2600, 800, 0.4)],
                  courbe(dh, [(0, 0), (0.2, 1), (0.8, 0.8), (1, 0)]), 0.25, 0.4)
        db = r.uniform(0.32, 0.42)
        han = voix(r, courbe(db, [(0, 260), (0.4, 230), (1, 170)]) * r.uniform(0.9, 1.1), [(600, 300, 1.0), (1100, 400, 0.6), (2400, 500, 0.2)],
                   courbe(db, [(0, 0), (0.1, 1), (0.7, 0.9), (1, 0)]), 0.05, 0.3)
        placer(fin, hi * 0.7, t0)
        placer(fin, han, t0 + dh)
        t0 += dh + db + r.uniform(0.02, 0.08)
    return fin


def sabot(r):
    """Un sabot sur la terre : un choc sourd et creux, un peu de terre qui roule."""
    d = 0.2
    corne = modes(d, [r.uniform(320, 420), r.uniform(700, 900)], [0.05, 0.03], [1.0, 0.4], r, 0.05)
    sol = choc(d, r, 80, 900, 0.06)
    terre = filtre(bruit(d, r), 1500, 5000) * enveloppe(int(d * TAUX), 0.002, 0.08) * 0.15
    return melange(corne * 0.6, sol, terre)


# ---------------------------------------------------------------- tout

if __name__ == '__main__':
    os.makedirs(SORTIE, exist_ok=True)
    r = np.random.default_rng(5)
    for nom, f, niveau in (('clic', clic, 0.5), ('survol', survol, 0.25), ('page', page, 0.4), ('valider', valider, 0.5),
                           ('cloche', cloche, 0.7), ('porte_ouvre', porte_ouvre, 0.6), ('porte_ferme', porte_ferme, 0.7),
                           ('toc', toc, 0.7), ('coffre', coffre, 0.6), ('feu_allume', feu_allume, 0.6), ('arc', arc, 0.7),
                           ('soufflet', soufflet, 0.5), ('eau_verse', eau_verse, 0.5), ('plouf', plouf, 0.6)):
        ecrire(nom, f(np.random.default_rng(zlib.crc32(nom.encode()) % 100000)), niveau)
    for nom, f, n, niveau in (('pieces', pieces, 3, 0.6), ('pas_terre', pas_terre, 4, 0.5), ('pas_herbe', pas_herbe, 4, 0.45),
                              ('pas_pierre', pas_pierre, 4, 0.5), ('pas_neige', pas_neige, 4, 0.45), ('pas_boue', pas_boue, 4, 0.5),
                              ('pas_eau', pas_eau, 3, 0.5), ('hache', hache, 3, 0.8), ('enclume', enclume, 3, 0.7),
                              ('marteau_bois', marteau_bois, 3, 0.7), ('scie', scie, 2, 0.5), ('pioche', pioche, 3, 0.7),
                              ('ciseau_pierre', ciseau_pierre, 3, 0.6), ('pelle', pelle, 2, 0.6), ('faux', faux, 2, 0.5),
                              ('bois_clac', bois_clac, 3, 0.6), ('lame_air', lame_air, 3, 0.6), ('epee_choc', epee_choc, 3, 0.8),
                              ('coup', coup, 3, 0.85), ('bouclier', bouclier, 2, 0.8), ('chute', chute, 2, 0.85),
                              ('mouton', mouton, 4, 0.6), ('vache', vache, 3, 0.7), ('cheval', cheval, 3, 0.6),
                              ('ane', ane, 2, 0.6), ('sabot', sabot, 4, 0.5)):
        variantes(nom, n, f, niveau)
    for nom, f in (('amb_vent', amb_vent), ('amb_pluie', amb_pluie), ('amb_feu', amb_feu), ('amb_oiseaux', amb_oiseaux),
                   ('amb_grillons', amb_grillons)):
        ecrire(nom, f(np.random.default_rng(zlib.crc32(nom.encode()) % 100000)), 0.6)
    print('bruitages écrits dans', os.path.abspath(SORTIE), ':', len(os.listdir(SORTIE)), 'fichiers')
