<img src="./baner.png" width="95%">

# Mindustry Skin Mod

A cross-platform client-side visual mod for **Mindustry** (Linux / Desktop & Android) that replaces default player unit visuals with custom character sprites, renders a semi-transparent mining beam underneath the character, supports multiple skins configured via `skins.json`, and allows per-player skin assignment saved by nickname.

[![Releases](https://img.shields.io/badge/Download-Releases-brightgreen?style=for-the-badge&logo=github)](https://github.com/franekk3/mindustry-skin-mod/releases)
[![GitHub](https://img.shields.io/badge/Repo-franekk3%2Fmindustry--skin--mod-181717?style=for-the-badge&logo=github)](https://github.com/franekk3/mindustry-skin-mod)

> **Install directly from Mindustry:** Open **Mods → Import Mod → From GitHub** and enter `franekk3/mindustry-skin-mod` (or download `PlayerSkinMod.jar` from the [Releases](https://github.com/franekk3/mindustry-skin-mod/releases) page).

---

## Features

- **Cross-Platform Support:** Built for both JVM desktop (Linux/Windows/macOS) and Android (includes `classes.dex` for ART compatibility).
- **Multi-Skin Configuration (`skins.json`):** Define any number of custom skins with display names and image paths.
- **Multiplayer Skin Assignment:**
  - Other players default to a random skin from `skins.json` different from your active skin (when more than 1 skin is available; if only 1 skin exists, everyone uses it).
  - **Hold on any player** (or your own unit) in-game to open a quick selection pop-up.
  - Skin choices for other players are saved persistently under their stripped nickname (`Core.settings`).
- **Dynamic Visuals:** Hides base unit sprites and engines on active player units, flips sprite horizontally based on movement direction, and draws a 50% opacity mining beam beneath the player.
- **Mods Menu Integration:** Access the skin selector directly from **Mods → Player Skins**.

---

## Installation

### In-Game (Recommended)
1. Open **Mindustry**.
2. Go to **Mods** → **Import Mod** → **From GitHub**.
3. Enter `franekk3/mindustry-skin-mod` and confirm.
4. Restart Mindustry if prompted.

### Manual Installation
1. Download the latest `PlayerSkinMod.jar` from [GitHub Releases](https://github.com/franekk3/mindustry-skin-mod/releases).
2. Place it in your Mindustry `mods` directory (for example `~/.local/share/Mindustry/mods/` on Linux) or import it via **Mods → Import Mod → Import File**.

---

## Adding Custom Characters (`skins.json`)

Edit `src/main/resources/skins.json` (or place `skins.json` and sprites in the mod folder) to add new skins. The first entry points to `sprites/player-skin.png` as an example:

```json
{
  "skins": [
    {
      "name": "Default (Example)",
      "path": "sprites/player-skin.png"
    },
    {
      "name": "Custom Character 2",
      "path": "sprites/character-2.png"
    }
  ]
}
```

- Put sprite PNG files inside `src/main/resources/sprites/` (or in the mod directory on disk).
- Re-build and package `classes.dex` whenever you bundle new assets inside the `.jar`.

---

## Usage & Controls

- **Change Your Skin (Mods Menu):** Open **Mods** and click **Player Skins** at the bottom bar.
- **Change Skin In-Game (Hold):** Press and hold (~`0.5s`) on **your own unit** or **another player's unit** in-game without dragging.
  - Holding on **another player** opens a pop-up for that player; choosing **Set** saves the skin for their nickname and closes the pop-up automatically.
  - Holding on **your own unit** opens your character selection dialog.

---

## Building from Source (Linux + Android DEX)

Requires Java 17+, Gradle, and Android SDK `build-tools` (`d8`):

```fish
gradle clean jar --offline --rerun-tasks

set D8 /home/frank/Android/Sdk/build-tools/36.0.0/d8
set ANDROID_JAR (find /home/frank/Android/Sdk/platforms -name "android.jar" 2>/dev/null | sort -V | tail -n 1)

rm -rf build/dex
mkdir -p build/dex

if test -n "$ANDROID_JAR"
    and "$D8" --lib "$ANDROID_JAR" --classpath (find libs -name "*.jar" 2>/dev/null) --output build/dex build/libs/PlayerSkinMod.jar
else
    and "$D8" --classpath (find libs -name "*.jar" 2>/dev/null) --output build/dex build/libs/PlayerSkinMod.jar
end

and jar uf build/libs/PlayerSkinMod.jar -C build/dex classes.dex
and jar tf build/libs/PlayerSkinMod.jar | grep -E "classes\.dex|skins\.json"
```

---

## Credits

- **Character Sprites & Artwork:** Credits to the respective creators/authors of each character sprite included in `skins.json` (add specific author names and links here for each added skin).
  - *Monika (`sprites/monika.png`):* [Source link](https://www.reddit.com/r/DDLC/comments/92kre5/updated_hd_monika_chibi_remade_for_reasons/)
  - *Yuri (`sprites/yuri.png`):* [Source link](https://www.reddit.com/r/DDLC/comments/9080xe/hd_yuri_chibi/)
  - *Natsuki (`sprites/natsuki.png`):* [Source link](https://www.reddit.com/r/DDLC/comments/8x509y/hd_natsuki_chibi_by_me/)
  - *Sayori (`sprites/sayori.png`):* [Source link](https://www.reddit.com/r/DDLC/comments/91q45s/hd_sayori_chibi/)
- **Mod & Build Pipeline:** `franekk3`

---

## Links

- **Repository:** [https://github.com/franekk3/mindustry-skin-mod](https://github.com/franekk3/mindustry-skin-mod)
- **Releases & Downloads:** [https://github.com/franekk3/mindustry-skin-mod/releases](https://github.com/franekk3/mindustry-skin-mod/releases)