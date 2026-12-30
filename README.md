<h1 align="center">Yet Another Camera</h1>
<p align="center">Un appareil photo Android qui te dit quoi faire.<br><i>An Android camera that tells you what to do.</i> · <a href="#english">English</a></p>

Appli caméra **libre**, en **français et en anglais**, sans pub, sans compte, sans mouchard. Pensée pour le **Xiaomi 15**, elle marche sur les autres Xiaomi, Redmi et POCO, et en principe sur tout Android 10 ou plus récent.

> [!WARNING]
> **Préversion.** Elle est testée sur émulateur à chaque changement, et les premiers essais sur un Xiaomi 15 sont en cours. La qualité des photos, la double caméra et les FPS réels dépendent du pilote du téléphone.

## Installer

1. Ouvre [la dernière compilation](https://github.com/joynix28/yet-another-camera-app/releases/tag/latest-build) depuis ton téléphone et télécharge `ya-camera.apk`.
2. Autorise l'installation, puis ouvre **YA Camera**.

Elle s'installe **à côté** de l'appli de Xiaomi et ne la modifie pas. Ni root, ni Shizuku. *Réglages → Débloquer* cherche ce que le téléphone cache aux applis (capteur entier, 4K à 60, rendus de la marque) et ajoute ce qui marche ; Shizuku, si tu l'as, l'aide à chercher.

Ensuite, *Réglages → Mise à jour* dit s'il y a plus récent. Si Android refuse d'installer par-dessus, désinstalle l'ancienne version d'abord : tes photos restent, tes réglages et tes clés non.

## Les modes

Quatre sous le pouce : **Vidéo**, **Photo**, **Portrait**, **Nuit**. La Photo s'adapte seule au contre-jour, au mouvement et à l'obscurité ; appui long pour une rafale. Le reste est rangé dans **Plus** :

- **Vidéo** : Cinéma (24 i/s, 2.39:1, flou), Deux caméras en même temps, Ralenti, Accéléré
- **Tout autour** : 360°, Panorama
- **Créer** : Pose longue, Macro, Document
- **Précision** : Pro, Ultra HD (50 millions de points reconstruits)

Un mode que le téléphone ne permet pas n'est pas affiché. La barre se compose à ton goût dans les réglages, jusqu'à sept modes.

## Les objectifs et le zoom

Zoom continu jusqu'à 50× en photo. L'objectif actif est toujours affiché ; on peut en imposer un, avec ses mégapixels, depuis le panneau du haut : il reste alors choisi quels que soient le zoom et le mode. En RAW, les images viennent de l'objectif qui voit le mieux, demandé par son nom, et la partie zoomée est dessinée sur une grille jusqu'à deux fois plus fine que le capteur.

## Les effets

Le bouton palette, sur l'image, ouvre tout ce qui se voit en direct, en photo comme en vidéo :

- **Style** : 42 styles rangés en couleurs, pellicules, cinéma, ambiances et noir et blanc, plus ta propre table `.cube`
- **Visage** : 478 points repérés sur chaque visage, jusqu'à quatre à la fois. Peau, 12 maquillages montrés sur le tien, rouges à lèvres, couleur des yeux, dents, sourire, forme, 16 accessoires
- **Fond** : ce qu'il y a derrière une personne, un animal ou un objet, cheveux compris : flou, studio, néon, autocollant, aurore, espace, feu d'artifice, clones, ta propre photo… 19 en tout
- **Ouverture** (Portrait et Cinéma) : de f/1 à f/16, flou rond, hexagonal, ovale ou en tourbillon
- **Jeu** : 36 effets, du miroir au dessin (BD, magazine, peinture, aquarelle, néon), du décor (neige, pluie, confettis, lucioles, sous l'eau) à la personne elle-même (hologramme, or, statue, fantôme)
- **Cadre** : bande avec ta signature et les réglages, instantané, bord blanc, date à l'ancienne
- **Looks** : tes propres réglages, gardés sous un nom
- **Lumière** : exposition, ombres, clairs, contraste, saturation, chaleur

Les mêmes effets s'ajoutent après coup, depuis les photos prises, à n'importe quelle photo ou vidéo du téléphone. L'originale n'est jamais modifiée.

Ce que font les autres appareils photo est comparé dans [docs/COMPARATIF.md](docs/COMPARATIF.md).

## La qualité

| Réglage | Ce qui se passe |
|---|---|
| **Xiaomi** (ou ta marque) | Le traitement du fabricant, quand Android le prête aux autres applis |
| **Rapide** | Une image, finie par le téléphone |
| **Fusion** | 4 à 8 images du téléphone alignées et réunies |
| **RAW** | 4 à 13 images prises directement au capteur, réunies au sous-pixel, puis développées avec la lumière et les couleurs du viseur |

Une image seule, RAW fusionné, RAW avec le rendu final, et l'original. Mesuré sur de vraies photos passées dans un capteur simulé, pas sur un téléphone :

![Comparaison du moteur RAW](docs/moteur-raw.jpg)

## L'aide

- **Conseils instantanés**, sans internet : horizon penché, contre-jour, visage coupé, objectif sale…
- **Photo au sourire** : la photo part quand tout le monde sourit ; et l'appli prévient quand quelqu'un a les yeux fermés. Dans *Réglages → Photo*.
- **Coach Gemini** : regarde le viseur et dit en une phrase quoi changer.
- **Parler avec Gemini** : il voit ce que tu vois, répond à voix haute et commande l'appareil.
- **Après la photo** : « comment faire mieux ? », traduire, copier un texte, reconnaître un lieu ; retouches (enlever les passants, lumière, ciel…).

Il faut une clé [Google AI Studio](https://aistudio.google.com/apikey), jusqu'à **10** : quand une est épuisée, la suivante prend le relais. Elles sont chiffrées sur le téléphone. Wi-Fi seulement ou Wi-Fi et mobile, au choix. Les retouches d'image demandent une clé avec facturation.

## Vie privée

Rien ne quitte le téléphone, sauf vers Google et avec ta clé, quand tu utilises le coach, la voix ou les questions sur une photo, après ton accord. Avec une clé gratuite, Google peut réutiliser ce qui est envoyé.

Toucher *Mise à jour* demande à GitHub le numéro de la dernière version. L'appli ne le fait jamais toute seule.

## Aider

*Réglages → Tout essayer* fait passer au téléphone chaque mode, effet et objectif : l'appli regarde ce qui s'affiche et ce qui est enregistré, puis efface ses essais. Trois à cinq minutes.

*Réglages → Auscultation des caméras* crée un fichier qui dit ce que le pilote de ton téléphone accepte. Joins-le à une [issue](https://github.com/joynix28/yet-another-camera-app/issues). Ce que l'appli de Xiaomi demande au pilote est décrit dans [docs/XIAOMI.md](docs/XIAOMI.md).

---

## English

Free camera app in **French and English**, no ads, no account, no tracking. Made with the **Xiaomi 15** in mind; other Xiaomi, Redmi and POCO phones, and in principle any phone on Android 10 or later, should work. **Preview**: tested on an emulator at every change; first trials on a Xiaomi 15 are under way.

Install `ya-camera.apk` from [the latest build](https://github.com/joynix28/yet-another-camera-app/releases/tag/latest-build). It sits beside the stock app. No root, no Shizuku. *Settings → Unlock* looks for what the phone keeps from apps (the whole sensor, 4K at 60, the maker's finishes) and adds what works; Shizuku helps it if you have it, and is never needed. *Settings → Update* asks GitHub for a newer build, only when touched; Google is only reached with your own Gemini key, after you agree.

Video, photo, portrait and night in sight; two cameras at once, slow motion, time-lapse, 360°, panorama, long exposure, macro, document, pro and full size behind More. Photos join several frames, straight from the raw sensor when the phone allows it. A smile can take the photo, and closed eyes are pointed out. Offline tips, and optional Gemini coaching, live voice, questions and editing with up to ten of your own keys.

## Compiler / Build

    ./gradlew :app:assembleRelease      # JDK 21, NDK 27.0.12077973, CMake 3.22.1
    ./gradlew :app:testDebugUnitTest    # logic
    tools/native/run.sh                 # photo lab, on your computer

GPL-3.0-or-later. Icons: Phosphor (MIT). People and faces: MediaPipe models (Apache 2.0). Cutting out: Robust Video Matting (GPL-3.0) and U²-Net (Apache 2.0). Libraries: AndroidX, OkHttp, TensorFlow Lite, ZXing (Apache 2.0). Not made, approved or supported by Xiaomi, Leica or Google.
