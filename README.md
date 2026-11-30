# ParamEQ

ParamEQ est une application Android d'equalisation paramétrique globale avec visualiseur audio, controleur de lecture et synchronisation Bluetooth.

## Fonctionnalites

- Equaliseur parametrique jusqu'a 24 bandes
- Types de filtre : cloche, plateau grave/aigu, passe-bas, passe-haut, coupe-bande et passe-bande
- Reglage de la frequence, du gain, du facteur Q et activation individuelle de chaque bande
- Preampli manuel, anti-saturation, limiteur et balance gauche/droite
- Application du traitement au systeme audio Android via `DynamicsProcessing`
- Import/export des profils compatibles AutoEQ et EqualizerAPO
- Prereglages integres et prereglages personnels persistants
- Courbe EQ affichee en temps reel
- Titre en cours, pochette, progression et commandes de lecture
- Visualiseur en barres, onde ou cercle
- Compensation du decalage Bluetooth pour le visualiseur
- Quatre methodes de calibration : estimation Android, tapotement, alignement micro, alignement visuel
- Informations Bluetooth : codec, echantillonnage, profondeur de bits, debit LDAC et codecs disponibles

## Prerequis

- Android 9 ou plus recent (`minSdk 28`)
- Android Studio avec JDK 17
- Android SDK 36
- Gradle 8.13 via le wrapper fourni
- Pour le Bluetooth : un casque ou une enceinte compatible A2DP

## Obtenir l'APK

### Android Studio

1. Ouvrir le dossier du projet dans Android Studio.
2. Laisser Gradle synchroniser avec le wrapper fourni.
3. Selectionner **Build > Build App Bundle(s)/APK(s) > Build APK(s)**.
4. Recuperer l'APK dans `app/build/outputs/apk/debug/app-debug.apk`.

### Ligne de commande

Depuis la racine du projet :

```bash
./gradlew assembleDebug
```

L'APK est genere dans `app/build/outputs/apk/debug/app-debug.apk`.

Pour construire une version release :

```bash
./gradlew assembleRelease
```

La configuration actuelle utilise la cle de signature debug pour la version release et desactive le minify.

## Installation

Sur le telephone :

1. Autoriser l'installation depuis le navigateur ou le gestionnaire de fichiers utilise.
2. Installer `app-debug.apk`.
3. Au premier lancement, accorder les autorisations demandees.

Sur Android 13 ou plus, une application installee hors du Play Store peut necessiter que les parametres restreints soient autorises avant d'activer l'acces aux notifications.

## Premier lancement

1. Dans l'onglet **Equaliseur**, demarrer le moteur.
2. Dans l'onglet **Lecture**, autoriser l'acces aux notifications pour voir les informations multimedia.
3. Autoriser l'acces au microphone si le visualiseur ou la methode de calibration micro est utilise.
4. Dans l'onglet **Synchro**, mesurer le delai Bluetooth puis appliquer la correction.

Le microphone est utilise pour analyser le son local du visualiseur. L'application ne fournit pas d'enregistrement audio permanent ni de service d'enregistrement en tant que tel.

## Architecture

- `EqModel.kt` : modeles, preselection, courbe de reponse et calculs DSP
- `EqEngine.kt` : effet Android `DynamicsProcessing` et service de premier plan
- `Visualizer.kt` : capture FFT/forme d'onde et compensation du delai
- `NowPlaying.kt` : suivi des sessions media et metadonnees
- `Bleutooth.kt` : informations codec et profils Bluetooth
- `Calibrator.kt` : estimation et mesures de latence
- `App.kt` : stockage, parametres et profils
- `MainActivity.kt` : interface Jetpack Compose

## Autorisations

L'application declare notamment :

- `MODIFY_AUDIO_SETTINGS` pour le controle du traitement audio
- `RECORD_AUDIO` pour le visualiseur et certaines mesures
- `POST_NOTIFICATIONS` pour l'execution en premier plan
- `BLUETOOTH_CONNECT` pour lire les informations du casque
- acces au service d'écoute des notifications pour les metadonnees de lecture

## Limitations Android

- Certains fabricants bloquent ou limitent `DynamicsProcessing` sur certains appareils.
- Un egaliseur systeme deja actif peut avoir une priorite sur ParamEQ.
- Le traitement fonctionne pour les sessions audio prises en charge, mais pas necessairement pour tout audio protege par DRM.
- Le codec Bluetooth est principalement lisible. Son changement peut etre reserve aux applications systeme ou aux options developpeur.
- Les filtres tres etroits avec un facteur Q eleve peuvent etre moins precis apres conversion vers les bandes internes du systeme.
- Le microphone peut ne pas capturer correctement le haut-parleur sur certains appareils ou dans certaines configurations acoustiques.
- Desactiver l'optimisation de batterie pour ParamEQ evite que le moteur soit interrompu en arriere-plan.

## Stack technique

- Kotlin
- Jetpack Compose
- Material 3
- AndroidX
- Coroutines Kotlin
- Android `DynamicsProcessing`
- Gradle Kotlin DSL

## Licence

Aucune licence n'est declaree dans ce depot. Ajoutez un fichier de licence avant une redistribution publique ou commerciale.
