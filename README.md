# BindZem

Une seule appli Android pour les flux d'actualité (RSS), les podcasts et les chaînes vidéo (YouTube).

## Télécharger l'APK

Chaque envoi de code sur `main` lance une compilation (onglet **Actions**). L'APK est publié dans **Releases** (`BindZem-<numéro>.apk`) et dans l'artefact `BindZem-apk` de la compilation.

## Ce que fait la version 0.1

- Barre du bas à 5 icônes : Accueil, News, Audio, Vidéo, Feeds (libellé sur l'onglet actif seulement).
- **Accueil** : toutes les nouveautés, tous flux confondus. Balayer à droite = retirer ; balayer à gauche = envoyer dans la liste de lecture de son type (avec « Annuler »).
- **News / Audio / Vidéo** : la liste de lecture de chaque type. Balayer à droite = retirer.
- **Feeds** : abonnements en grille de 3 colonnes, ordre alphabétique, filtres Tous / News / Audio / Vidéo. Appui sur une vignette : changer le type, activer l'audio seul (chaînes vidéo), se désabonner.
- Ajout d'un flux par son adresse, celle d'un site (détection du flux) ou d'une chaîne YouTube ; ou en partageant un lien vers BindZem.
- Import et export OPML (menu ⋮).
- Lecture audio et vidéo en arrière-plan (Media3), mini-lecteur, sauts de 30 s, enchaînement automatique dans la liste.
- Vue article (contenu du flux), favoris, partage.
- Actualisation manuelle (tirer vers le bas ou bouton ↻). Thème clair/sombre du système, accent vert.

## Ajouté en 0.2

- Téléchargement automatique dès qu'un élément entre dans la liste Audio ou Vidéo (wifi et données mobiles ; vidéos de podcasts en wifi seulement ; limite 35 Go). Fichier effacé quand l'élément est fini ou retiré, sauf favori.
- Lecture YouTube intégrée (NewPipeExtractor) : vidéo jusqu'en 720p, ou son seul (réglage « Audio seul » par chaîne, et automatiquement en données mobiles). Les vidéos YouTube téléchargées ne gardent que le son.
- SponsorBlock : sponsors et autopromotion sautés automatiquement.
- Chaînes YouTube suivies sans leurs Shorts.

## Prévu ensuite

- Import des abonnements NewPipe (.json) et YouTube (Google Takeout).
- Recherche globale, filtre Favoris par onglet, étiquettes, marquage lu au défilement, articles hors ligne.

Le cahier des charges complet : https://claude.ai/artifact/11GacbU1yEDMqoTsspT3dZ

## Licence

GPL-3.0 (requise par NewPipeExtractor, qui sera intégré).
