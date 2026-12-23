# OpenBF2142 for Android

Battlefield 2142 on Android phones. The port is aimed at the Samsung Galaxy A25: Mali-G68 GPU, Vulkan 1.1, no
BC texture compression, about 5 GB of RAM.

It runs [Battlefield-2142-Decomp](https://github.com/ekwoka/Battlefield-2142-Decomp), a native C++17 rewrite of
the Battlefield 2142 1.51 engine. The rewrite plays the game's own Flash menus, singleplayer, co-op, conquest
and Titan mode with bots, vehicles, the HUD and LAN.

This repository adds what the phone needs:
- the engine built for Android, on SDL3's GPU API over Vulkan;
- a texture path for GPUs without DXT;
- an import of the game data from your own installer;
- a launcher;
- touch controls, taken from the Battlefield 2 port [open-bf2-android](https://github.com/sami16kazah/open-bf2-android);
- bot games on every map size;
- online play through a community server.

**No game files are included, and none are downloaded.** You need your own Battlefield 2142: either the DVD
installer with the 1.50 update and the 1.51 patch, or an installed 1.51 game.

---

## Contents

- [Status](#status)
- [Features](#features)
- [Installing](#installing)
- [The launcher](#the-launcher)
- [Touch controls](#touch-controls)
- [Controller](#controller)
- [Map sizes and bots](#map-sizes-and-bots)
- [Online play (NovGames)](#online-play-novgames)
- [Logs and bug reports](#logs-and-bug-reports)
- [How it works](#how-it-works)
- [Building](#building)
- [Publishing an APK](#publishing-an-apk)
- [What is left to be fully ported](#what-is-left-to-be-fully-ported)
- [Licenses](#licenses)

---

## Status

| Area | PC test build (Linux, Vulkan) | Galaxy A25 (Android 16) |
| --- | --- | --- |
| Game data import (installer → 1.51) | ✅ every archive matches DICE's fingerprints | ✅ |
| Main menu, offline local account | ✅ | ✅ about 118 fps (Low) |
| Singleplayer with bots, 16 players | ✅ | ✅ |
| Singleplayer 32 / 64, "16-player bot area" mode | ✅ | ✅ 30–50 fps with 20 bots (Low) |
| Singleplayer 32 / 64, "real 32/64 map" mode | ✅ | ✅ Suez Canal 64 with 20 bots, about 30 fps (Low), before the frame-time work below |
| Sound (OpenAL Soft), Python game modes | ✅ | ✅ |
| Touch controls, menus, comm roses | — | 🔧 being tuned from phone reports (spawn screen, scoreboard, chat and flight fixed) |
| Gamepad | — | ❔ tested with simulated input (`tools/test_controls.sh`), not on a phone yet |
| Gunships and transports (helicopter flight) | ✅ | 🔧 tilt flight no longer dives, climbs and descends; feel still being tuned |
| Co-op | ✅ LAN co-op with three players and bots | ✅ the phone joined a PC's co-op game |
| Titan mode | ✅ (rewrite) | ✅ the phone hosted a Titan game the PC joined; started with bots |
| LAN | ✅ host and join over the network | ✅ both ways: the PC joined the phone's game, the phone joined the PC's |
| Online (NovGames) | ✅ server list and account service answer | ❔ login with an account not tried |
| Intro and loading movies (Bink) | ✅ with FFmpeg | ❌ off on Android |
| Voice chat | ✅ (rewrite, loopback) | ❌ not wired up on Android |

The reasons behind each change and the findings along the way are in [docs/port.md](docs/port.md).

## Features

- **Your own game data, imported on the phone.** The importer works from either source:
  - the DVD installer: InstallShield cabinets, then the 1.50 update's RTPatch deltas, then the 1.51 patch;
  - an installed game folder.

  Nothing from the installer is ever run. The result is checked to be byte-identical to retail 1.51.
- **A launcher** with these settings:
  - the game or mod;
  - number of bots and bot skill;
  - all unlocks;
  - graphics presets and drawing resolution;
  - every touch-control setting;
  - online play;
  - player name.
- **No account needed offline.** The game signs in at once as a local account and opens on the main menu, like
  BF2's local profiles.
- **Bots on 16, 32 and 64-player maps** in singleplayer and co-op, with the launcher's number of bots (up to 255).
- **Mods:** "Add a mod" in the launcher, or a copy over USB into the game's `mods` folder. Switching mods in the
  game's own menu works too (the game restarts with the mod).
- **Gyroscope aiming** on foot and in turrets: always, or only while zoomed.
- **Touch controls** from the BF2 port, with layouts that follow what you are doing (on foot, driver,
  gunner, pilot, menus, comm roses), plus mouse and keyboard support.
- **A gamepad for everything:** analog sticks, buttons you can change (on foot and in vehicles apart), a pointer
  for the menus and the spawn screen, and MORE for every rare key.
- **Phone-friendly rendering:**
  - DXT textures are decoded on the CPU, with smaller mip levels on Low and Medium;
  - the game can draw at a lower resolution and scale up;
  - the Vulkan device doesn't ask for features Mali lacks.
- **Online play** through [NovGames](https://2142.novgames.ru/), since OpenSpy's BF2142 servers are down.
- **A log file you can send:** the engine's whole output, crash backtraces, the loading timeline, and a watchdog
  that notes where the game stopped if it ever stops drawing.

## Installing

1. Get the APK from this repository's Releases (or [build it](#building)) and install it. On the phone, open it
   and allow installing from that source. You need Android 9 or newer, 64-bit (arm64), with Vulkan.
2. Copy your Battlefield 2142 to the phone, for example to `Download`. Either:
   - the installer folder, as on the DVD: `Setup` with `data1.hdr`, `data1.cab` and `data2.cab`, plus
     `BF2142_Update_1.50.exe` and `BF2142_Patch_1.51.exe` (about 5.8 GB), or
   - an installed Battlefield 2142 1.51: the folder holding `mods` and `python`.
3. Start OpenBF2142 and choose that folder.
   - The installer is unpacked and patched to 1.51: about 2.4 GB, a few minutes.
   - An installed game is copied without its Windows programs.
   - The import's own log is `Android/data/io.github.sami16kazah.openbf2142/files/import.log`.

On a PC you can make the same game folder:
1. Run `tools/build_import_tool.sh`.
2. Run `out/host/bf2142-import "<installer folder>" out/content`.
3. Copy the result over USB to `Android/data/io.github.sami16kazah.openbf2142/files/game`.

## The launcher

| Section | Options |
| --- | --- |
| Game | the game or mod: every folder in the game's `mods` that has a `mod.desc`; "Add a mod" copies a mod's folder in |
| Bots | number of bots (0–255, BF2142's own limit; a phone keeps up with about 20–40; on a real 32/64 layout only a few dozen play at once, as bots spawn only where their navigation leads), bot skill (75 % by default); how 32 and 64-player maps are played (see [Map sizes and bots](#map-sizes-and-bots)); all weapons and unlocks (off: the kits' own weapons) |
| Graphics | Very low / Low / Medium / High: texture size, the game's quality presets, view distance, bloom, drawing resolution (Very low: an eighth of the texture memory, the game's lowest settings, 40 % resolution, for older phones). Also the drawing resolution on its own (0 = the preset's), and a frame rate limit: 30, 45, 60 (default) or off |
| Touch controls | shown / auto / hidden; look and zoomed-look speed; gyroscope aiming (off / always / only while zoomed) with its speed and up-down inversion; turret and flight stick speeds; pedals for land vehicles, jets and gunships; tilt steering and lean; AIM mode; weapon tap; EXIT hold; shortest key press; button size and visibility; a left FIRE button in gunner and passenger seats; reset EDIT HUD |
| Controller | what each button does, on foot and in vehicles; look speed, stick dead zone, held or toggled aim, inverted look |
| Multiplayer | online play: Off (offline and LAN), NovGames, or OpenSpy; the local player name |
| Play | starts the game |

"Import the game files again" redoes the import, for example after copying a different version. The game you have
stays until a folder with a game in it is chosen; Back leaves everything as it is.

## Touch controls

- **On foot:**
  - a floating move stick on the left; drag anywhere on the right to look;
  - FIRE, AIM, JUMP, CROUCH / PRONE, RELOAD, weapon slots and the kit's items;
  - SPOT and ORDERS open BF2142's comm roses: keep the finger down, slide to an entry, and lift to send it.
- **In vehicles:** ENTER appears near a vehicle with a free seat, and EXIT appears while seated. The layout
  changes for driver, gunner and pilot:
  - tank and walker turrets have their own stick;
  - aircraft get a flight stick, and pedals if you choose them. In tilt steering (the default) the flight stick
    sets a lean and the controls hold it; the left stick or the UP / DOWN pedals work the collective (W / S):
    up climbs, down sinks, a part push climbs or sinks gently. BF2142's rotors react slowly, so give it a
    moment;
  - BOOST (hold) appears where the game has one: light vehicles, and walkers, which run.
- **Big map:** tap the minimap. A tap anywhere, or CLOSE, closes it.
- **Questions** (squad invites, orders, votes): YES and NO appear while one waits.
- **Spawn screen:** after a death it opens as a screen you tap: tap a spawn point (a tap near one picks the
  nearest) and DONE. In a game you joined, a spawn point is already chosen, so DONE alone spawns you. When the
  screen is closed, SPAWN (Enter) opens it again.
- **Scoreboard:** SCORE (in MORE) keeps it open; swipe up or down to scroll through the players, tap to close it.
- **Chat:** ALL, TEAM or SQUAD (in MORE) opens the chat line and the Android keyboard; Enter sends, and the
  keyboard closes with the line.
- **Gyroscope aiming** (launcher option): turn and tilt the phone to aim, on foot and in turrets, always or
  only while zoomed.
- **Everywhere:**
  - MORE holds every other key: map, scoreboard, commander, chat, weapon slots, seats;
  - EDIT HUD moves and resizes every control;
  - in menus a tap is a click, ESC is Escape, and KEYS opens the Android keyboard.
- **Other devices:** a mouse and a keyboard work as on a PC; for gamepads see [Controller](#controller).

## Controller

Any gamepad Android knows works, over Bluetooth or USB. Using it hides the touch controls; a touch, or switching the
gamepad off, brings them back. The names are an Xbox pad's, with a PlayStation pad's in brackets:

| | On foot | In vehicles |
| --- | --- | --- |
| Left stick | walk (a part push walks slowly) | steer, drive, climb |
| Right stick | look | aim, fly |
| RT (R2) / LT (L2) | fire / aim while held | fire / second weapon or zoom |
| A (Cross) | jump; opens the parachute in a fall | boost, a walker runs (hold) |
| B (Circle) | crouch | free look, a walker crouches (hold) |
| X (Square) | reload | flares or smoke |
| Y (Triangle) | use, enter a vehicle | leave the vehicle |
| RB (R1) | next weapon | next weapon |
| LB (L1) | radio: hold it, point with the right stick, let go | the same |
| Left stick click | sprint until you stop; steadies a stabilised scope | boost (hold) |
| Right stick click | previous weapon | camera |
| D-pad up / down | lie down / pick up or drop a kit | next / previous free seat |
| D-pad left / right | squad orders, like the radio / big map | the same |
| View (Select, Share) | tap: MORE; hold: scoreboard, the d-pad scrolls it | the same |
| Menu (Start, Options) | game menu | the same |

- **MORE:** the d-pad or the left stick picks, A chooses: seats, weapon slots, chat, the squad rose, the commander
  screen, yes and no (it opens on YES while a question waits). B closes it.
- **Menus and the spawn screen:** the left stick moves a pointer and A clicks; B goes back, X is Enter, the right
  stick scrolls. Y opens the Android keyboard in menus, and right-clicks on the spawn and commander screens.
- **Commander screen:** RB and LB zoom, the d-pad moves the zoomed view, Y gives orders, B closes it.
- The launcher's Controller section changes any button, the look speed and the dead zone.

## Map sizes and bots

The retail levels ship their singleplayer and co-op layers at **16 players only**. DICE's bot navigation (the
navigation meshes and strategic areas) also covers only that 16-player part of each map.

The port lists 16, 32 and 64 in the singleplayer and co-op menus for every map that has bots. It plays the bigger
sizes in one of two ways, chosen in the launcher:

- **Real 32/64 map** (default):
  - the level's own conquest layout of that size, with its control points, main bases, vehicles and spawn points;
  - bots spawn only where their navigation leads to the 16-player bot area;
  - control points the bots can reach become their objectives, and each team starts with at least one of them;
  - on some maps that is only a few points, so fewer bots are in play. On Verdun 64 it is two points.
- **16-player bot area with the whole map open:**
  - the 16-player bot layer, with the conquest layout's combat area added;
  - you can go anywhere, and every bot fights around the middle of the map.

The archives are never changed. The 32 and 64 entries are added to the levels' `.desc` files at start
(`MapSizes.java`, `tools/map_sizes.py` for a PC game folder), and the layouts are built in memory.

## Online play (NovGames)

GameSpy and EA ran BF2142's online services, and community servers now run copies of them. OpenSpy's BF2142
hosts (fesl/gpcm.openspy.net) stopped resolving in December 2026. The launcher therefore offers
[NovGames](https://2142.novgames.ru/), and OpenSpy in case it comes back.

What NovGames serves, all at novgames.ru:
- EA's account service (FESL) on port 18300, over TLS 1.0 with a self-signed certificate;
- GameSpy presence on 29900;
- the master server on 28910.

The engine talks to them directly (`BF2142_ONLINE_PROVIDER=novgames`; `BF2142_ONLINE_HOST` names another host
serving the same). Three things differ from OpenSpy and needed engine changes:
- legacy TLS: security level 0, no certificate check;
- the FESL request word 0x80 instead of 0xC0;
- the server list ends with the four 0xff bytes alone and carries empty 0.0.0.0 entries.

To get an account, use CREATE NEW ACCOUNT on the game's login page (or NovGames' website), then log in with it.
**Use a password you use nowhere else:** these services store it as they get it.

LAN works without any of this. A game made with Multiplayer > Create Game is served to the local network (game
port 17567, LAN query port 29900); singleplayer games stay on the phone. Other phones and PCs on the same Wi-Fi
find it in Multiplayer's LOCAL list. The search goes to each network's own broadcast address as well as
255.255.255.255: some routers don't pass the latter between Wi-Fi and cable. On a PC, `--host-lan` serves a game
to the network and `--lan-servers` prints what the LOCAL list would find.

## Logs and bug reports

All logs are in `Android/data/io.github.sami16kazah.openbf2142/files/`:

| File | What |
| --- | --- |
| `openbf2142.log` | the current or last run: the engine's whole output |
| `openbf2142.prev.log` | the run before it |
| `openbf2142.crash-<date>-<time>.log` | a run that crashed or that Android ended |
| `import.log` | the game data import |

To report a bug or a test on your phone, use the
[Bug or device report](https://github.com/sami16kazah/open-bf2142-adnroid/issues/new?template=device-report.yml)
form and attach `openbf2142.log`. If the last game crashed, could not open the GPU or stopped drawing, the
launcher says so at the top.

What to look for in them:
- **First lines:** the build, the phone, free memory, the launcher's settings, and how the previous run ended
  (`ApplicationExitInfo`; "LOW MEMORY" means Android ended the game).
- **`[android] device:` and `gpu:`:** the SoC, CPU ABI, Vulkan version, GPU name and driver.
- **`[load]`:** the loading's progress, time and memory.
- **`frame-stats`:** the frame rate and where the time goes, every 10 s.
- **`[watchdog]`:** the game thread's stack, written when no frame has been drawn for 15 s while the game is on screen.
- **`[crash]`:** a backtrace. Symbolise it against the unstripped libraries in `out/android/symbols`:
  `eu-addr2line -e out/android/symbols/libmain.so <offset>`.

## How it works

```
 APK (io.github.sami16kazah.openbf2142)
 ├── SetupActivity     launcher, settings, first-start import (GameImport → libbf2142import.so)
 └── GameActivity      SDL3's activity in its own process, touch controls (FpsPad) over the game
       └── libmain.so  the BF2142 rewrite + port patch, started as bf2142_main(--game … --menu --view …)
             ├── SDL3 (window, input, SDL_GPU on Vulkan)
             ├── OpenAL Soft (sound)
             ├── CPython 3.14 (the game's Python game modes; OpenSSL from the same package for online TLS)
             └── game data in Android/data/<package>/files/game (imported from your copy)
```

- **`engine/`:** Battlefield-2142-Decomp as a git submodule, pinned and unmodified. `tools/apply_patches.sh` puts
  the engine changes on it. `patches/0002-gamepad-and-touch-state.patch` is this fork's: a gamepad's left stick as
  an axis, and more of the published player state. The rest is in `patches/0001-openbf2142-android.patch`:
  - the Android build of `libmain.so`;
  - CPU decoding of BC1/2/3 textures and the texture skip;
  - a Vulkan device without clip distance, depth clamp or first-instance;
  - the render scale;
  - the published player state for the touch controls (`Main/AndroidState.cpp`);
  - bot games at every map size (`Main/PortBotAreas.h`, `Game/PortReach.h`);
  - the launcher's bot, unlock and graphics settings;
  - the automatic offline login;
  - the NovGames protocol differences;
  - the loading log.
- **`tools/isextract/`:** the game data import, shared by the app and the PC tool.
  - InstallShield 10.5 cabinets are read with [unshield](https://github.com/twogood/unshield).
  - InstallShield "Setup Player" exes are read in place.
  - The 1.50 update's RTPatch 7.00 deltas go through our own applier, which follows
    [rtptool](https://github.com/bwrsandman/rtptool)'s format notes. Version 7 differs from those notes; see
    [docs/port.md](docs/port.md).
  - The patch chain is base → 1.05 → 1.06 → 1.10 → 1.20 → 1.25 → 1.40 → 1.50, then the 1.51 cabinets.
- **`android/`:** the app.
  - `SetupActivity` is the launcher; `GameImport` reads your files through Android's file picker (SAF).
  - `GameActivity` runs the game.
  - `FpsPad`, `PadMap` (the gamepad's buttons), `TouchLayout`, `LayoutEditor` and `TouchSettings` are the controls.
  - `Graphics`, `BotSettings`, `ProfileFiles` and `MapSizes` handle the game's settings.
  - `jni/` holds the native glue: the log, crash reports, the watchdog, and the import's JNI.
- **`tools/`:** the build and check scripts:
  - `apply_patches.sh`: the engine patches;
  - `test_controls.sh`: tests the touch and gamepad controls on a computer, in seconds (`tests/controls`; needs
    only a JDK);
  - `build_apk.sh` and `build_android_deps.sh`: the APK and its dependencies, in a podman container with the
    Android SDK and NDK r27;
  - `build_linux.sh`: the PC test build;
  - `build_import_tool.sh`: the PC import tool;
  - `check_apk.sh`: looks into the finished APK (the build runs it): every part, page sizes, signature;
  - `check_content.py`: compares a game folder with DICE's fingerprints;
  - `map_sizes.py`: the launcher's map size edit, for a PC game folder;
  - `fetch_deps.sh`: pinned third-party sources, checked by SHA-256.

## Building

Requirements: git, podman (or docker), and about 10 GB of disk for the build images and build trees.

```bash
git clone --recursive https://github.com/Russianranger/open-bf2142-adnroid
cd open-bf2142-adnroid
tools/apply_patches.sh        # the port's changes, on the engine submodule
tools/build_apk.sh            # out/android/OpenBF2142.apk
tools/build_linux.sh          # PC test build: out/linux/bin/bf2142
```

The first APK build makes the `bf2142-android-build` image. That image downloads the Android SDK and NDK and
accepts the Android SDK license. The third-party sources pinned by `tools/fetch_deps.sh` are:
- SDL3 3.4.20;
- OpenAL Soft 1.24.3;
- CPython 3.14.2's official Android build;
- glslang;
- SPIRV-Cross;
- unshield;
- Speex 1.2.1.

After changing engine code, save it back into this fork's patch (`apply_patches.sh` leaves 0001 staged, so the diff
holds only what is on top of it):

```bash
git -C engine add -A -N && git -C engine diff > patches/0002-gamepad-and-touch-state.patch
```

To test on a PC, run from `engine/`, which holds the console tables in `symbols/`:

```bash
XDG_CONFIG_HOME=$PWD/../out/pc-home ../out/linux/bin/bf2142 --game ../out/content --menu --view
```

Adding `BF2142_DECODE_BC=1 BF2142_TEXTURE_SKIP=1 BF2142_RENDER_SCALE=0.5` makes the PC take the phone's texture
and drawing path.

## Publishing an APK

GitHub builds it (`.github/workflows/apk.yml`): on every pull request and push to `main` as a file kept with the run
(Actions > the run > Artifacts), and as a release when you ask for one. Once, before the first release:

1. **Actions** tab: turn the workflows on (GitHub keeps them off in a new fork).
2. **Settings > Secrets and variables > Actions > New repository secret:** name `SIGNING_KEY`, value the whole text of
   your key file. The key file is a keystore as base64 text:

   ```bash
   keytool -genkeypair -keystore key.p12 -storetype PKCS12 -alias androiddebugkey -storepass android \
       -keyalg RSA -keysize 3072 -validity 18250 -dname "CN=your name"
   base64 key.p12 > SIGNING_KEY.txt
   ```

   Keep it private, and keep a copy: Android installs an update only over an app signed with the same key.

Then, for each release: **Actions > APK > Run workflow**, type the version (`1.0`), Run. About half an hour later the
APK is under Releases, with its checksum and the licences of the parts it carries. Pushing a tag `v1.0` does the same.

## What is left to be fully ported

The game is playable on the phone: menus, singleplayer and co-op at every size with bots, Titan mode, vehicles
and aircraft, sound, and LAN games with PCs and other phones. Before it can be called fully ported, these are
still open, most important first.

### Port (this repository)

1. **Bots on the whole 32/64-player maps.** This is the biggest gap. DICE's bot navigation covers only each
   map's 16-player area, so on the real big layouts bots can use only the control points that connect to it.
   - A full solution needs new navigation meshes for the whole map, generated from the levels' collision meshes
     (for example with Recast), plus strategic areas for every control point.
   - Until then the launcher offers the two modes above.
   - Where few points connect, many bots wait for a free spawn point: with 255 bots on Suez Canal 64, 25-28
     play at once on the real layout, against 224-255 on the 16-player bot area.
2. **More phones.** Only the Galaxy A25 (Exynos 1280, Mali-G68) has been tested. Adreno (Snapdragon),
   PowerVR, Xclipse and other Mali drivers each have their own Vulkan quirks, and the logs from those phones are
   what will show them (the log names the SoC, GPU, driver and Vulkan version; see the issue form).
   - Only arm64 is built. An x86_64 build (emulators, Chromebooks) is possible: CPython ships an official
     x86_64 Android build too. 32-bit ARM is not planned: there is no official CPython for it, and 2.4 GB of
     game data in a 32-bit address space is too tight.
   - Phones without a Vulkan driver cannot run it. SDL's GPU API has no OpenGL ES backend; the launcher warns
     when Android reports no Vulkan.
3. **Control tuning from real play.**
   - The gamepad on a phone: the sticks' speeds, and pads whose drivers report their axes in unusual places (the
     log's `[pad]` line says what was found).
   - Flying the gunships and transports: the collective's feel with BF2142's slow rotors, and a hover that drifts
     up a little with the stick centred.
   - Steering tanks and walkers, and the turret stick speed.
   - The comm roses (SPOT / ORDERS) on the phone.
   - Titan-specific controls: the Titan's guns, drop pods, the commander's screen.
   - Menus where BF2142's small buttons are hard to hit.
4. **Performance.** On the A25 at Low with 20 bots on a 64-player map the game ran at about 30 fps, held back
   by the CPU, not the GPU. Per frame, posing the objects for drawing took about 15 ms and bots and physics
   about 10 ms. Done so far:
   - posing for drawing cut by about 45 % (5.3 → 2.9 ms on a PC);
   - the CPU texture decode spread over four cores;
   - a frame rate limit;
   - a Very low preset.

   Still to do:
   - the bots' and physics' time;
   - Medium and High are untested on the phone;
   - transcoding textures to ASTC or ETC2 instead of decoding to RGBA8 would cut memory and loading time;
   - loading what new soldiers, weapons and vehicles show before the round instead of when they first appear
     (the remaining hitches);
   - a dynamic resolution for busy fights.
5. **Movies.** The intro and loading movies are Bink. On the PC they play through FFmpeg; the APK is built
   without it (`BF2142_MOVIES=OFF`). Adding them needs an FFmpeg (or Bink-only) build for Android.
6. **Voice chat on Android.** The rewrite has BF2142's voice chat (Speex, push-to-talk). It still needs
   Android's microphone permission, an audio-capture path and a touch push-to-talk button.
7. **Online play end to end.** NovGames' server list and account service answer, but these are untested:
   - logging in, joining a server, ranked stats and online unlocks, with a real account;
   - hosting an internet server from a phone.

   LAN works between phones and PCs both ways.
8. **Longer play tests on the phone.** Co-op (over LAN) and Titan mode work on the A25, but only short sessions
   have been played: whole rounds, round changes and map rotation are still to try.
9. **Rewrite updates.** The submodule is pinned to the rewrite's `main` (67cfab7). Its `pr4-review-fixes` branch
   has hundreds of newer commits that have not been taken in; the patch will need rebasing when they are.
10. **More state for the controls.** The engine does not publish that a kit is in reach, or that the soldier falls or
    hangs from a parachute, so PICKUP and CHUTE never show (G in MORE, and JUMP held in a fall, do their work). The
    commander screen does not open in a joined game yet; newer versions of the rewrite have it.

### Engine (the rewrite itself, upstream)

These come from Battlefield-2142-Decomp's own state and are best fixed there:

- **Console methods.** Most of the game's 2,449 script methods are not implemented yet. A level load logs
  thousands of "Unknown object or method" calls, so some scripted details do nothing.
- **Rendering details.** Some are still in progress upstream, for example distant overgrowth billboards, water
  reflections and some effects.
- **Retail data gaps.** A few sounds and HUD files that the scripts ask for are missing from the retail data
  itself: BF2 leftovers and renamed voice files. The original game hits these too.

## Licenses

Third-party parts:
- Battlefield-2142-Decomp states that its code carries no restrictions.
- unshield, and rtptool (whose format notes the RTPatch applier follows), are MIT.
- SDL3 is zlib.
- OpenAL Soft is LGPL-2.1, linked dynamically.
- CPython is PSF.

Battlefield 2142 and its data belong to their owners. This project contains no game code or assets.

---

Contribution by sami16kazah
