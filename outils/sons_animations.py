"""
Lot K5 : pose les bruitages sur les gestes de assets/animations/animations.txt (option son=NOM@IMAGE).
On donne le moment du choc dans le geste (t entre 0 et 1, comme les poses clés) ; le script en tire le numéro d'image
selon le nombre d'images et le mode (en boucle : t × images ; une fois : t × (images − 1)).
Relancer ce script remplace les anciens son= : on peut régler ici et relancer.
Lancer :  py outils/sons_animations.py
"""
import os

FICHIER = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'assets', 'animations', 'animations.txt')

# geste : [(son, moment du choc), ...]
SONS = {
    # le bois
    'couper_bois': [('hache', 0.6)], 'abattre_arbre': [('hache', 0.5)], 'fendre_buche': [('hache', 0.5)],
    'scier': [('scie', 0.0), ('scie', 0.5)], 'scier_deux': [('scie', 0.0), ('scie', 0.5)],
    'clouer': [('marteau_bois', 0.5)], 'raboter': [('scie', 0.3)],
    # la forge
    'forger': [('enclume', 0.5)], 'actionner_soufflet': [('soufflet', 0.5)], 'ferrer_cheval': [('marteau_bois', 0.5)],
    'aiguiser_lame': [('ciseau_pierre', 0.5)],
    # la pierre et la terre
    'piocher': [('pioche', 0.5)], 'tailler_pierre': [('ciseau_pierre', 0.5)], 'pelleter': [('pelle', 0.0)],
    'truelle': [('pelle', 0.5)],
    # les champs
    'faucher': [('faux', 0.3)], 'moissonner': [('faux', 0.5)], 'battre_ble': [('bois_clac', 0.5)], 'labourer': [('pelle', 0.5)],
    # les ateliers
    'tisser': [('bois_clac', 0.5)], 'couper_legumes': [('bois_clac', 0.5)], 'decouper_viande': [('coup', 0.5)],
    # l'eau
    'puiser_eau': [('eau_verse', 0.6)], 'tirer_seau_puits': [('eau_verse', 0.8)], 'laver_linge': [('eau_verse', 0.5)],
    'verser_eau_chaude': [('eau_verse', 0.5)], 'lancer_filet': [('plouf', 0.7)], 'arroser': [('eau_verse', 0.3)],
    # l'argent, la cloche
    'compter_pieces': [('pieces', 0.0)], 'encaisser': [('pieces', 0.6)], 'sonner_cloche': [('cloche', 0.5)],
    # le combat
    'attaque_taille': [('lame_air', 0.6)], 'attaque_revers': [('lame_air', 0.6)], 'attaque_estoc': [('lame_air', 0.5)],
    'coup_haut': [('lame_air', 0.6)], 'coup_de_poing': [('lame_air', 0.5)], 'coup_de_pied': [('lame_air', 0.5)],
    'parer': [('epee_choc', 0.5)], 'bloquer_bouclier': [('bouclier', 0.5)], 'etre_touche': [('coup', 0.2)],
    'tirer_arc': [('arc', 1.0)], 'tomber_au_sol': [('chute', 1.0)], 'mourir': [('chute', 0.8)], 'etre_projete': [('chute', 0.8)],
    'lacher_arme': [('bois_clac', 0.6)],
    # les objets
    'ouvrir_porte': [('porte_ouvre', 0.3)], 'fermer_porte': [('porte_ferme', 0.7)], 'frapper_porte': [('toc', 0.0)],
    'fouiller_coffre': [('coffre', 0.0)], 'allumer_feu': [('feu_allume', 0.7)],
}


def image(t, images, mode):
    if mode == 'boucle':
        return int(round(t * images)) % images
    # Un geste joué une fois s'arrête à l'instant où il atteint sa dernière image : on ne la verrait jamais sonner.
    derniere = images - 1 if mode == 'tenir' else images - 2
    return max(0, min(derniere, int(round(t * (images - 1)))))


lignes = open(FICHIER, encoding='utf-8').read().split('\n')
poses, inconnus = 0, set(SONS)
for i, ligne in enumerate(lignes):
    mots = ligne.split()
    if len(mots) < 6 or mots[0] != 'anim':
        continue
    # On retire les anciens son= (on peut relancer le script).
    mots = [m for m in mots if not m.startswith('son=')]
    nom = mots[1]
    if nom in SONS:
        inconnus.discard(nom)
        images, mode = int(mots[3]), mots[5]
        for son, t in SONS[nom]:
            mots.append('son=%s@%d' % (son, image(t, images, mode)))
            poses += 1
    lignes[i] = ' '.join(mots)
open(FICHIER, 'w', encoding='utf-8', newline='').write('\n'.join(lignes))
print(poses, 'sons posés ; gestes introuvables :', sorted(inconnus) or 'aucun')
