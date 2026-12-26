# BindZem

Une seule appli Android pour les flux d'actualité (RSS), les podcasts et les chaînes vidéo (YouTube).

## Télécharger l'APK

L'APK de chaque version est dans **Releases** (`BindZem-<version>.apk`). Chaque envoi de code lance aussi une compilation (onglet **Actions**), dont l'APK est dans l'artefact `BindZem-apk`.

## Publier une version

1. Dans `app/build.gradle.kts`, augmenter `versionCode` (toujours plus grand que le précédent) et `versionName`.
2. Ajouter les nouveautés, en 500 caractères au plus, dans `fastlane/metadata/android/fr-FR/changelogs/<versionCode>.txt` et dans le même fichier sous `en-US`.
3. Envoyer sur `main` : la compilation crée le tag `v<versionName>` et publie l'APK. Sans changement de `versionName`, rien n'est publié.

La fiche de l'appli (textes, icône, captures d'écran) est dans `fastlane/metadata/android/`.

## Ce que fait la version 0.1

- Barre du bas à 5 icônes : Accueil, News, Audio, Vidéo, Feeds (libellé sur l'onglet actif seulement).
- **Accueil** : toutes les nouveautés, tous flux confondus. Balayer à droite = retirer ; balayer à gauche = envoyer dans la liste de lecture de son type (avec « Annuler »). Un toucher sur un podcast ou une vidéo affiche sa présentation (sans lancer la lecture).
- **News / Audio / Vidéo** : la liste de lecture de chaque type. Balayer à droite = retirer ; appui long puis glisser = changer l'ordre. Les doublons (même épisode ajouté deux fois) sont retirés automatiquement.
- **Feeds** : abonnements en grille de 3 colonnes, ordre alphabétique, filtres Tous / News / Audio / Vidéo. Appui sur une vignette : tous les épisodes de l'abonnement (glisser à gauche = liste de lecture). Appui long ou roue dentée : changer le type, activer l'audio seul (chaînes vidéo), se désabonner.
- **Social** (sélecteur en haut) : comptes Mastodon (@nom@instance) et Bluesky (nom.bsky.social), fil de leurs publications. Seuls ces deux réseaux sont pris en charge.
- **Musique** (sélecteur « Media | Social | Musique » en haut) : la musique du téléphone, dans un dossier au choix (menu ⋮). Onglets Morceaux, Artistes, Genres, Playlists (Récemment ajoutés : les 100 derniers morceaux ; Favoris avec étoile). Lecture aléatoire. Appui long sur un morceau : ajouter à une playlist, ou supprimer du téléphone.
- Ajout d'un flux par son adresse, celle d'un site (détection du flux) ou d'une chaîne YouTube ; ou en partageant un lien vers BindZem.
- Import des abonnements (menu ⋮) : OPML, export JSON de NewPipe, CSV Google Takeout des abonnements YouTube, base AntennaPod (.db : abonnements, liste de lecture avec positions, favoris). Export en OPML.
- Lecture audio et vidéo en arrière-plan (Media3), mini-lecteur, sauts de 30 s, enchaînement automatique dans la liste.
- Vue article (contenu du flux), favoris, partage.
- Actualisation manuelle (tirer vers le bas ou bouton ↻). Thème clair/sombre du système, accent vert.

## Ajouté en 0.2 et 0.3

- Tout se lit en streaming. Seuls les favoris (étoile sur chaque élément) sont téléchargés ; retirer l'étoile efface le fichier.
- Dossier de téléchargement au choix (menu ⋮), sinon le dossier de l'appli. Fichiers nommés « Flux - Titre ». Limite 35 Go.
- Lecture YouTube intégrée (NewPipeExtractor) : son seul par défaut, bouton « Afficher la vidéo » (jusqu'en 720p) sur l'écran de lecture. Les favoris YouTube sont téléchargés en son seul.
- SponsorBlock : sponsors et autopromotion sautés automatiquement.
- Chaînes YouTube suivies sans leurs Shorts.

## Ajouté en 0.9

- Interface en huit langues : français, anglais, espagnol, arabe (de droite à gauche), russe, chinois simplifié, hindi et japonais. Choix au premier lancement, puis dans le menu ⋮ > Langue (et dans les réglages d'Android 13 et plus).
- Une langue non traduite affiche l'anglais.
- Démarrage plus rapide des podcasts : l'adresse finale du fichier est retenue après ses redirections, et cherchée dès l'ouverture de la présentation. Un cercle tourne autour du bouton pendant le chargement.
- Pause quand une autre appli joue un son sans prévenir Android (réglage dans le menu ⋮). Une vidéo muette peut aussi la déclencher.

### Traduire

Les textes sont dans `app/src/main/res/values*/strings.xml` : l'anglais, qui sert de référence, dans `values`, le français dans `values-fr`. Pour ajouter une langue, créer son dossier, puis l'ajouter à `Lang.all` et à `res/xml/locales_config.xml`.

### Bouton de dons

Il mène à GitHub Sponsors. Il est masqué tant que la page n'est pas validée : passer ensuite `DONATE_READY` à `true` dans `LanguageScreen.kt`.

## Ajouté en 0.10

- Recherche de vidéos YouTube : dans Feeds, « Chercher en ligne » propose « Podcasts et chaînes » ou « Vidéos ». Une vidéo trouvée peut être lue, ajoutée à la liste de lecture, ou servir à s'abonner à sa chaîne. Les Shorts et les directs ne sont pas proposés.

## Ajouté en 0.11

- Dossiers d'abonnements : filtre de l'Accueil et de Feeds. Un abonnement a un seul dossier. Les dossiers sont exportés et importés en OPML.
- Abonnements endormis (Feeds) : ceux qui n'ont rien publié depuis six mois.
- Tout marquer comme lu : Accueil (ou dossier affiché), liste de lecture, abonnement.
- Mots masqués (menu ⋮) : les titres qui les contiennent sont cachés de l'Accueil et de leur abonnement, sans être effacés.
- Recherche dans les épisodes et articles reçus (loupe de l'Accueil), sans tenir compte des accents.
- Minuterie de sommeil (lune du lecteur) : 15, 30, 60 minutes, ou fin de l'épisode.
- Comptes Bluesky et Mastodon proposés dans la page d'un abonnement, quand son site en indique un. Le site est consulté une fois par mois au plus.
- Statistiques d'écoute (menu ⋮) : temps par abonnement, gardé sur le téléphone.

## Ajouté en 0.12

- La lecture suit toujours la liste de lecture : un épisode lancé de l'Accueil, d'un abonnement, de la recherche ou des favoris est suivi de la liste de son type. Ajouts, retraits et changements d'ordre sont pris en compte pendant la lecture.
- Alerte de nouvelle version : cherchée une fois par jour dans les Releases GitHub, à l'ouverture de l'appli. « Télécharger » ouvre l'APK dans le navigateur. Se coupe dans le menu ⋮. Absente quand BindZem est installée par F-Droid ou un autre magasin, qui la met à jour lui-même (liste `STORES` dans `Updates.kt`).

## Ajouté en 0.13

- Musique, playlists : « Nouvelle playlist » dans l'onglet Playlists. Ajout par appui long (morceau, artiste, genre) ou par cases à cocher avec recherche. Balayer à droite = retirer, sans effacer du téléphone ; appui long puis glisser = changer l'ordre. Un toucher lit la suite dans l'ordre.
- Import et export de playlists au format M3U. À l'import, les morceaux sont retrouvés par leur nom de fichier, puis par artiste et titre.
- Musique, onglet Genres, d'après le genre indiqué dans chaque fichier.

## Prévu ensuite

- Import des abonnements NewPipe (.json) et YouTube (Google Takeout).
- Marquage lu au défilement, articles hors ligne.

Le cahier des charges complet : https://claude.ai/artifact/11GacbU1yEDMqoTsspT3dZ

## Licence

GPL-3.0 (requise par NewPipeExtractor).
