# Video → Audio

Petite application web locale qui extrait la piste audio d'une vidéo (fichier local ou URL) et la télécharge dans le format de ton choix.

## Formats supportés

- **Vidéos en entrée** : tout ce que FFmpeg lit — MP4, MOV, MKV, AVI, WebM, etc.
- **Sources URL** : flux directs (HLS `.m3u8`, DASH `.mpd`, MP4/WebM directs) et liens de plateformes (YouTube, etc.) via `yt-dlp`
- **Audio en sortie** : MP3, WAV, M4A, OGG, FLAC

## Installation

### Sur Android, sans Termux (APK)

Une application Android autonome (Python et FFmpeg embarqués, aucun terminal requis) est
téléchargeable ici : [`apk/Video2Audio-v1.1.2-arm64.apk`](apk/Video2Audio-v1.1.2-arm64.apk) —
ou [lien de téléchargement direct](https://github.com/AlainFR67/Video2audio/raw/main/apk/Video2Audio-v1.1.2-arm64.apk).

Installation : télécharger, puis ouvrir le fichier (autoriser « Installer des apps inconnues »
pour le navigateur si demandé ; si Google Play Protect affiche un avertissement, choisir
« Plus de détails » puis « Installer quand même »). L'application démarre son serveur localement
et ouvre l'interface toute seule — les fichiers audio téléchargés arrivent dans le dossier
Téléchargements. Nécessite un téléphone 64 bits ARM (arm64-v8a), ce qui est le cas de la quasi-
totalité des téléphones récents.

### Sur ordinateur (ou Termux)

```bash
pip install -r requirements.txt
```

FFmpeg est fourni automatiquement par le paquet `imageio-ffmpeg`, rien d'autre à installer.

## Lancement

```bash
python3 app.py
```

Puis ouvre **http://127.0.0.1:5000** dans ton navigateur.

## Sur Android (Termux)

L'application fonctionne sur téléphone avec [Termux](https://f-droid.org/fr/packages/com.termux/) (à installer depuis **F-Droid**, pas le Play Store) :

```bash
pkg update
pkg install python ffmpeg git
git clone https://github.com/AlainFR67/Video2audio.git
cd Video2audio
pip install -r requirements.txt
python app.py
```

Sur Termux, FFmpeg est installé par `pkg install ffmpeg` et utilisé automatiquement (le binaire pip n'existe pas pour Android). Ouvre ensuite Chrome sur le téléphone : **http://127.0.0.1:5000**. Les fichiers audio téléchargés arrivent dans le dossier **Téléchargements** du téléphone.

## Utilisation

1. **Onglet Fichier** : glisse-dépose une vidéo (ou clique pour la parcourir) — 512 Mo max.
2. **Onglet URL** : colle l'adresse d'un flux direct (`.m3u8`, `.mpd`, `.mp4`…) ou le lien d'une page (YouTube, etc.).
3. Choisis le format audio.
4. Clique sur **Extraire le son** : le fichier se télécharge automatiquement.

## Limites du mode URL

- Les flux **chiffrés avec DRM** (Widevine, FairPlay) ne peuvent pas être extraits.
- Un **flux live** est enregistré jusqu'au timeout de 15 minutes maximum.
- Les adresses locales/réservées (localhost, IP privées) sont bloquées par sécurité.
- Certaines plateformes peuvent exiger des cookies ou bloquer l'accès serveur.

Tout se passe en local : la vidéo n'est envoyée qu'à la source indiquée (ou à la plateforme pour `yt-dlp`).

## Nettoyage

Les fichiers temporaires sont supprimés automatiquement après le téléchargement.
