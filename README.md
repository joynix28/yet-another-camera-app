<h1 align="center">Yet Another Camera</h1>
<p align="center">Un appareil photo Android qui te dit quoi faire.<br><i>An Android camera that tells you what to do.</i> · <a href="#english">English</a></p>

Appli caméra **libre**, en **français et en anglais**, sans pub, sans compte, sans mouchard. Pensée pour le **Xiaomi 15**, elle marche sur les autres Xiaomi, Redmi et POCO, et en principe sur tout Android 10 ou plus récent.

> [!WARNING]
> **Préversion.** Elle a été essayée sur émulateur, pas encore sur un vrai Xiaomi 15. La qualité des photos, la double caméra et les FPS réels dépendent du pilote du téléphone.

## Installer

1. Ouvre [la dernière compilation](https://github.com/joynix28/yet-another-camera-app/releases/tag/latest-build) depuis ton téléphone et télécharge `ya-camera.apk`.
2. Autorise l'installation, puis ouvre **YA Camera**.

Elle s'installe **à côté** de l'appli de Xiaomi et ne la modifie pas. Ni root, ni Shizuku.

## Les modes

| Mode | Pour quoi faire |
|---|---|
| **Photo** | Tout. Appui long sur le déclencheur : rafale. |
| **Portrait** | Fond flou, détourage calculé sur le téléphone |
| **Nuit** | 8 à 13 photos alignées et fusionnées en une seule, claire et propre |
| **Contre-jour** | Garde le ciel *et* les visages |
| **Mouvement** | Enfants, animaux : 8 photos rapides, garde la plus nette |
| **Vidéo** | Jusqu'au maximum de l'objectif, photo pendant le film, pause |
| **Double** | Deux caméras en même temps : incrustée, haut/bas, côte à côte. Un film, deux films séparés, ou les trois |
| **360°** et **Panorama** | Suis les points, l'appli déclenche seule. Se regarde en tournant le téléphone |
| **Pose longue** | Traînées de phares, eau soyeuse |
| **Macro**, **Haute déf.**, **Ralenti**, **Accéléré**, **Document** | Affichés si le téléphone en est capable |
| **Pro** | Chaque objectif au choix, ISO, durée, netteté, blancs, RAW |

## L'aide

- **Conseils instantanés**, sans internet : horizon penché, contre-jour, visage coupé, objectif sale…
- **Coach Gemini** : regarde le viseur et dit en une phrase quoi changer.
- **Parler avec Gemini** : il voit ce que tu vois, répond à voix haute et commande l'appareil.
- **Après la photo** : « comment faire mieux ? », traduire, copier un texte, reconnaître un lieu ; retouches (enlever les passants, lumière, ciel…).

Il faut une clé [Google AI Studio](https://aistudio.google.com/apikey), jusqu'à **10** : quand une est épuisée, la suivante prend le relais. Elles sont chiffrées sur le téléphone. Wi-Fi seulement ou Wi-Fi et mobile, au choix. Les retouches d'image demandent une clé avec facturation.

## Vie privée

Rien ne quitte le téléphone, sauf vers Google et avec ta clé, quand tu utilises le coach, la voix ou les questions sur une photo, après ton accord. Avec une clé gratuite, Google peut réutiliser ce qui est envoyé.

## Aider

*Réglages → Auscultation des caméras* crée un fichier qui dit ce que le pilote de ton téléphone accepte. Joins-le à une [issue](https://github.com/joynix28/yet-another-camera-app/issues). Ce que l'appli de Xiaomi demande au pilote est décrit dans [docs/XIAOMI.md](docs/XIAOMI.md).

---

## English

Free camera app in **French and English**, no ads, no account, no tracking. Made with the **Xiaomi 15** in mind; other Xiaomi, Redmi and POCO phones, and in principle any phone on Android 10 or later, should work. **Preview**: tested on an emulator, not yet on a real Xiaomi 15.

Install `ya-camera.apk` from [the latest build](https://github.com/joynix28/yet-another-camera-app/releases/tag/latest-build). It sits beside the stock app. No root, no Shizuku.

Modes: photo and bursts, portrait, night, backlight, action, video, two cameras at once, 360° and panorama, long exposure, macro, full size, slow motion, time-lapse, document, pro with RAW. Offline tips, and optional Gemini coaching, live voice, questions and editing with up to ten of your own keys.

## Compiler / Build

    ./gradlew :app:assembleRelease      # JDK 21, NDK 27.0.12077973, CMake 3.22.1
    ./gradlew :app:testDebugUnitTest    # logic
    tools/native/run.sh                 # photo lab, on your computer

GPL-3.0-or-later. Icons: Phosphor (MIT). People model: MediaPipe selfie segmentation (Apache 2.0). Libraries: AndroidX, OkHttp, TensorFlow Lite, ZXing (Apache 2.0). Not made, approved or supported by Xiaomi, Leica or Google.
