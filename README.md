# OpenBF2142 for Android

Battlefield 2142 on Android phones, aimed at the Galaxy A25 (Mali-G68: Vulkan 1.1, no BC texture
compression, about 5 GB RAM). It runs [Battlefield-2142-Decomp](https://github.com/ekwoka/Battlefield-2142-Decomp),
a native C++ rewrite of the BF2142 1.51 engine (menus, singleplayer, co-op, conquest and Titan mode with bots,
vehicles, LAN), built for Android with SDL3's GPU API on Vulkan. The app's launcher and touch controls come from
the Battlefield 2 port [open-bf2-android](https://github.com/sami16kazah/open-bf2-android).

**No game files are included.** You need your own Battlefield 2142 (the DVD installer with the 1.50 update and
the 1.51 patch, or an installed 1.51 game).

## Status

- PC test build (x86-64 Linux, Vulkan): main menu, singleplayer with bots on Cerbere Landing, Verdun and the other
  bot maps at 16, 32 and 64 players. The game data import reproduces 1.51 exactly (all archives match DICE's
  content fingerprints).
- APK: builds; the first phone runs are pending (no adb here: the phone's log tells how it went).
- Online: NovGames (see [Online play](#online-play-novgames)); on the PC its server list and its account service's
  greeting work. Logging in needs an account of your own, not tried yet.
- Not done yet: movies (no Bink decoder on Android), voice chat on Android, rendering details that the rewrite
  itself has not finished.

Progress and the reasons behind each change are in [docs/port.md](docs/port.md).

## What is here

- `engine/`: Battlefield-2142-Decomp as a git submodule, kept unmodified. The port's engine changes are
  `patches/0001-openbf2142-android.patch`: the Android build (libmain.so), DXT textures decoded on the CPU for
  GPUs without BC formats, a Vulkan device without the features Mali lacks, a render scale, the player state for
  the touch controls, bot games at every map size, the unlocks switch, Python's home from the environment.
- `tools/isextract/`: the game data import from the retail installer. InstallShield 10.5 cabinets are read with
  [unshield](https://github.com/twogood/unshield) (MIT), the 1.50 update's RTPatch 7 deltas with our own
  applier (format after [rtptool](https://github.com/bwrsandman/rtptool), MIT), the 1.51 patch's cabinets in
  place inside its exe. Nothing from the installer is run. The app and the PC tool share the code.
- `android/`: the app. `SetupActivity.java` (launcher), `GameImport.java` (import), `GameActivity.java` (the
  game, SDL's activity), `FpsPad.java` with `TouchLayout.java` and `LayoutEditor.java` (touch and gamepad
  controls), `MapSizes.java`, `Graphics.java`, `BotSettings.java`. `jni/` holds the native glue.
- `tools/`:
  - `build_apk.sh`: the APK (`out/android/OpenBF2142.apk`), in podman (`tools/android/Containerfile`: Android SDK
    and NDK r27). `build_android_deps.sh`: SDL3, OpenAL Soft, CPython's Android build, the host shader tools.
  - `build_linux.sh`: the PC test build (`out/linux/bin/bf2142`), in a Fedora container.
  - `build_import_tool.sh`: the PC import tool (`out/host/bf2142-import`).
  - `check_content.py`: compares a game folder's archives with DICE's fingerprints (`std_archive.md5`,
    `archive.md5`).
  - `map_sizes.py`: the launcher's map size edit for a PC game folder.
  - `fetch_deps.sh`: the pinned third-party sources, checked by SHA-256.

## Installing

1. Install `OpenBF2142.apk` (open it on the phone and allow installing from that source). Android 9 or newer,
   64-bit (arm64), Vulkan.
2. Copy your Battlefield 2142 to the phone, e.g. to Download:
   - the installer folder (as on the DVD: `Setup` with `data1.hdr`, `data1.cab`, `data2.cab`, plus
     `BF2142_Update_1.50.exe` and `BF2142_Patch_1.51.exe`; about 5.8 GB), or
   - an installed Battlefield 2142 1.51 (the folder holding `mods` and `python`).
3. Start OpenBF2142 and choose that folder. The installer is unpacked and patched to 1.51 (about 2.4 GB, a few
   minutes; nothing in it is run); an installed game is copied without its Windows programs. The import's own
   log is `Android/data/io.github.sami16kazah.openbf2142/files/import.log`.

On a PC, `tools/build_import_tool.sh` and then `out/host/bf2142-import "<installer folder>" out/content` make
the same game folder, which can be copied over USB to
`Android/data/io.github.sami16kazah.openbf2142/files/game` instead.

## In the app

- Launcher options: the game or mod (every folder in the game's `mods` with a `mod.desc`), number of bots and bot
  skill, all weapons and unlocks (off: the kits' own weapons), graphics Low / Medium / High (texture size, the
  game's quality presets, the drawing resolution), the drawing resolution itself, touch controls (shown / auto /
  hidden, look and stick speeds, AIM mode, button size and visibility...), online play (Off, NovGames, OpenSpy)
  and the local player name.
- No account needed offline: with online play off the game signs in at once as a local account (the launcher's
  player name, "Player" by default), made with its soldier the first time, and opens on the main menu, like BF2's
  local profiles.
- Map sizes: singleplayer and co-op list 16, 32 and 64 players on every map with bots, and the launcher's number of
  bots is used for every game the menu starts. DICE's bot navigation covers only each map's 16-player area (on
  the 32/64 conquest layouts bots stand at their bases), so 32 and 64 play the 16-player bot layer with the
  conquest layout's whole combat area added: the whole map is open to you, and the bots fight in the middle.
- Touch controls (from the BF2 port): a floating move stick, drag to look, FIRE, AIM, JUMP, CROUCH, RELOAD, ENTER,
  weapon slots, vehicle sticks, MORE for every other key, EDIT HUD to move and resize controls. In menus a tap
  is a click and KEYS opens the keyboard. Gamepads, mice and keyboards work too.
- LAN: Multiplayer in the game's menu. Phones and PCs on the same Wi-Fi find each other (UDP 29900).
- Log for bug reports: `Android/data/io.github.sami16kazah.openbf2142/files/openbf2142.log` (the run before it is
  `openbf2142.prev.log`; a run that crashed or that Android ended keeps its log as
  `openbf2142.crash-<date>-<time>.log`). The first lines say how the previous run ended (`ApplicationExitInfo`:
  "LOW MEMORY" is Android ending the game). `[crash]` backtraces are symbolised against `out/android/symbols`
  (`eu-addr2line -e out/android/symbols/libmain.so <offset>`).

## Online play (NovGames)

GameSpy and EA ran BF2142's online services; community services run copies of them. OpenSpy's BF2142 hosts
(fesl/gpcm.openspy.net) stopped resolving in December 2026, so the launcher's "Online play" offers
[NovGames](https://2142.novgames.ru/) (the default for online) and OpenSpy.

- NovGames serves EA's account service (FESL) on novgames.ru:18300 over TLS 1.0 with a self-signed certificate,
  GameSpy's presence on 29900 and the master server on 28910, as the NovGames launcher's redirects give the
  retail game. The engine talks to them directly (`BF2142_ONLINE_PROVIDER=novgames`; `BF2142_ONLINE_HOST` names
  another host serving the same). Two differences from OpenSpy needed changes: NovGames' FESL refuses the request
  word 0xC0 and takes 0x80, and its server list ends with the four 0xff bytes alone.
- Account: on the game's login page, CREATE NEW ACCOUNT (or NovGames' website), then log in with it. Use a
  password you use nowhere else: these services store it as they get it.
- PC check: `bf2142 --game <folder> --online --servers` lists NovGames' servers, `--fesl` shows its greeting
  (with `BF2142_ONLINE_PROVIDER=novgames`).

## Building

```bash
git submodule update --init
git -C engine apply ../patches/0001-openbf2142-android.patch
tools/build_apk.sh            # out/android/OpenBF2142.apk
tools/build_linux.sh          # PC test build: out/linux/bin/bf2142
```

The builds run in podman (or docker). The first APK build makes the `bf2142-android-build` image, which downloads
the Android SDK and NDK and accepts the Android SDK license. After changing engine code, save it with
`git -C engine add -A -N && git -C engine diff > patches/0001-openbf2142-android.patch && git -C engine reset -q`.

PC test run (from `engine/`, which holds the console tables in `symbols/`):

```bash
XDG_CONFIG_HOME=$PWD/../out/pc-home ../out/linux/bin/bf2142 --game ../out/content --menu --view
```

`BF2142_DECODE_BC=1 BF2142_TEXTURE_SKIP=1 BF2142_RENDER_SCALE=0.5` takes the phone's texture and drawing path on
a PC.

## Licenses

Third-party parts: Battlefield-2142-Decomp states that its code carries no restrictions; unshield and rtptool
(whose format notes the RTPatch applier follows) are MIT; SDL3 is zlib; OpenAL Soft is LGPL-2.1 (linked
dynamically); CPython is PSF. Battlefield 2142 and its data belong to their owners.

---

Contribution by sami16kazah
