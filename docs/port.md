# OpenBF2142 Android port: design and findings

## Route

- OpenBF2 (the BF2 1.50 reconstruction the BF2 port uses) does not carry over: it rebuilds BF2's own binaries
  function by function, and BF2142's executable is a later Refractor 2 build with Titans, walkers, drop pods,
  EMP, its own HUD, menus and network records. Doing that inside OpenBF2 is a reimplementation of its own.
- [Battlefield-2142-Decomp](https://github.com/ekwoka/Battlefield-2142-Decomp) (2026, AI-written, no use
  restrictions) is a native C++17 rewrite of BF2142 1.51 that already plays offline: the game's Flash menus,
  singleplayer, co-op, conquest and Titan mode with bots, vehicles, the HUD, LAN, voice. macOS/arm64 first, on
  SDL3 + SDL_GPU, OpenAL, embedded Python 3. It builds unchanged on Linux with clang and libc++ (GCC's libstdc++
  misses some transitive includes the code relies on).
- The engine is a submodule at `main` (67cfab7, 2026-11-29). Its `pr4-review-fixes` branch has 477 newer
  commits (to 2026-12-15) not used yet.

## Game data import

The user's copy is the DVD installer (InstallShield 10.5) with `BF2142_Update_1.50.exe` and
`BF2142_Patch_1.51.exe`, all InstallShield "Setup Player" self-extracting exes.

- Cabinets: unshield reads `data1.hdr`. The install folder of each file group is the descriptor's string at
  +0x3a (`<TARGETDIR>\mods\bf2142\Objects` ...). Groups for other languages, PunkBuster, DirectX, the installer
  and Windows programs are skipped.
- Self-extracting exes: after the PE image come entries `name\0 path\0 version\0 decimal-size\0 data`. The 1.51
  patch holds a cabinet set (2 GB data2.cab); the 1.50 update holds a small cabinet set and seven RTPatch files.
- The 1.51 patch is not complete on its own: it replaces the levels and some archives but not Common, Fonts,
  Kits, Soldiers, Shaders, Python game modes, AI and Settings, and it does not bring the Northern Strike
  archives (`*_bp1_*.zip`) that 1.51's `ClientArchives.con` mounts. Those come from the 1.50 update's RTPatch
  chain: `patch_1_05`, `1_06`, `1_10`, `1_20`, `1_25`, `1_40`, `PATCH.RTP` (1.40 to 1.50).
- RTPatch 7.00 (version word 0x02bc) differs from rtptool's 2.09 description: one more u32 in the header
  (cmd_flags at 28, then a combine id = record count), option bit 0x100 adds a directory-index VLI and 0x80 a
  second VLI (no checksum VLI), type 2 records carry a whole new file as the compressed stream itself (no opcode
  program), type 3 records carry no data (files to remove; kept). Each source is checked against the record's
  30-bit rolling checksum before patching, and the result after.
- Result: base + 1.50 + 1.51 give 2.4 GB whose common archives and all 20 levels match DICE's fingerprints
  (`tools/check_content.py`).
- On Android the picked files are SAF documents: the native side reads them through their descriptors
  ("fd:N", duplicated, read with pread/mmap), since scoped storage may refuse opening them by path.

## Engine changes (patches/0001-openbf2142-android.patch)

- Android build: `libmain.so` (the engine's main renamed `bf2142_main`, called by SDL_main in
  `android/jni/AndroidMain.cpp`), `-fsigned-char` (the code was written where char is signed), CPython's
  official Android build as `Python3::Python`, CMake 3.x policies for the script-mode helpers.
- Vulkan device: SDL asks for clip distances, depth clamping and first-instance indirect draws by default; the
  renderer uses none and Mali on Vulkan 1.1 lacks some, so they are not requested (anisotropy is dropped if the
  device refuses it).
- Textures: the GPU has no BC formats, so BC1/2/3 are decoded to RGBA8 when the format is unsupported.
  `BF2142_TEXTURE_SKIP` drops more top mip levels of big textures (the launcher's Low 2 / Medium 1 / High 0),
  since RGBA8 takes 4-8 times the memory (the BF2 port's lesson: Android ends a game that runs out of memory
  without a crash log). `BF2142_DECODE_BC=1` takes this path on a PC.
- `BF2142_RENDER_SCALE`: the frame is drawn into a smaller target and blitted to the screen.
- `BF2142_PYTHON_HOME`: Python's home (the app unpacks the standard library into its files).
- Touch controls: `publishAndroidState` (main.cpp) publishes the player, weapon, seat and context words in the
  BF2 port's layouts, so its FpsPad works unchanged.
- Bot games at every size: a missing gpm_sp / gpm_coop layer at 32 or 64 plays the 16-player one with the
  combat areas of the largest conquest layout up to that size added (PortBotAreas.h; on every layer, 7). Tried
  first: the conquest layout itself with bot areas made from its control points; DICE's navigation covers only
  the 16-player area, so most bots stood at their bases (Verdun 64, 40 bots: 5 kills in 4 minutes, against 18 in
  3 with the bot layer). `MapSizes.java` / `tools/map_sizes.py` list the sizes in the levels' `.desc`, and the
  menu's map scan lists them (the archives stay untouched).
- `BF2142_BIG_MAPS=layout` (the launcher's default "Real 32/64 map"): the conquest layout of the chosen size;
  only the control points from which the navigation reaches the bot layer's first order position (Game/
  PortReach.h) get bot areas and the nearest base's team, and bots spawn only at spawn points that reach it
  (on Verdun 64: Valley Farm and Church, so few bots). The other choice keeps the bot layer with the big combat
  area. A neutral point the bots reach starts with the nearest main base's team, a held one keeps its team, and
  a team left without any gets the one nearest its side (Suez Canal 64: only PAC has main bases and EU holds
  every point; the first rule gave PAC all four, EU's bots never spawned and retried every frame, which froze
  the phone at the spawn screen). Reaching is "on a polygon of the anchor's connected part of the mesh" (a flood fill once per mesh, 1 ms
  on a PC); the first version searched a path per spawn try, which the phone could not keep up with.
- The phone's log: `[load]` lines give the loading's progress, time and memory; a watchdog (android/jni/
  AndroidMain.cpp) logs the game thread's stack and the memory when no frame has gone by for 15 s while the game
  is on screen (frames: Viewer.cpp, the menu screen, the loading steps).
- Touch: an open comm rose (Q / T) keeps the touch controls in play (nativeInGame, HUD mode 3 published from
  Viewer.cpp's pointer reason "comm-rose"); the SPOT / ORDERS finger steers BF2142's rose pointer in screen
  pixels (ROSE_GAIN 2.2) and the entry is sent when Q / T goes up (no click: it would send twice). Vehicle
  pitch, roll and height are published for the tilt mode and altitude hold.
- Frame time (the A25's log on Suez Canal 64 with 20 bots: about 30 fps, CPU-bound, 15 ms of each frame in the
  renderer's `syncObjects`, 10 in the game's ticks, 0.1 waiting for the GPU). On a PC `syncObjects` took 5.3 ms,
  nearly all of it posing the parts of bundled meshes. The work now done there:
  - each template's part tree is flattened once (PartNode: child template, place, pose name, geometry part,
    looks), instead of looking children, settings and looks up by name every frame;
  - an object nothing can pose (`GameWorld::mayPoseParts`: no vehicle, Titan, pod, silo or bones) takes its
    template's rest parts, made once;
  - for a posed object, `partPose` is asked only for the parts whose names its seats, wheels and parts carry
    (`partMayMove`, per instance, redone when the object's flags change); `partBone` only when the object is
    bone-posed or the part is a LookAtObject;
  - `findBody` keeps an index (checked on every hit), which `vehicle()`, `partPose` and `partBone` use.

  The result is 2.9 ms on the PC, with identical part matrices (a check that ran the old walk beside the new one
  over 440,000 poses, worst difference 0).
- `BF2142_FPS_CAP`: the frame loop waits out the rest of each frame (the launcher's limit: 60 by default, which
  keeps a 120 Hz screen from drawing menus at 120 fps). The BC decode splits textures of 256 x 256 and up by
  block rows over up to four threads (output identical).
- The log names the GPU, its driver and the ASTC support (`SDL_GetGPUDeviceProperties`), and the SoC, ABI and
  Vulkan version (`[android] device:`). The launcher warns when Android reports no Vulkan, and shows the last
  run's crash, GPU error or watchdog line.
- LAN: the rewrite's menu played Multiplayer > Create Game as a local game, and its hosted games listen on
  127.0.0.1 only (`HostSetup::loopbackOnly`, never cleared). A menu game in any mode but gpm_sp is now served on
  every interface (`--host-lan` on the command line; `BF2142_LAN_HOST=0` keeps games local). The LAN search
  (`net::browseLan`) takes comma-separated addresses and adds every interface's broadcast to 255.255.255.255: a
  phone on the Wi-Fi answered the PC only at 192.168.81.255. Tested: PC to PC over the network, and the PC
  joining a Titan game the A25 created.
- Bots: up to 255 (BF2142's limit; the BF2 port's 63 came from BF2). All of them join the round; a soldier needs a
  free spawn point, so how many play at once depends on the map: Suez Canal 64 from the menu with 255 had
  224-255 alive with the 16-player bot area, 25-28 on the real layout (only the spawn points the bots' navigation
  reaches). The log has a `[bots]` line every 30 s. On a PC, Suez Canal 64 with 255 bots took
  47 s of CPU for 60 s of play (246 alive at once), so a phone keeps up with a few dozen.
- The tilt flight (the touch controls' default for helicopters, which BF2142's gunships and transports all are):
  it steers to a lean angle from the published attitude in the BF2 port's convention, pitch nose up and roll
  right side down positive. The first version published the rewrite's own angles, which are the other way
  round (a positive pitch lowers the nose), so the controls' corrections fed the lean and flew the aircraft into
  the ground (the A25's log: lean 10, 23, 34, 42, 57 degrees at full input, falling at 50 m/s). The attitude
  now comes from the vehicle's axes as the BF2 port's did.
- The scoreboard: the rewrite's lists always showed their first rows, so with many players the rest were cut off.
  A list now keeps a first row (`HudManager::scrollLists`, the scroll bar's thumb where the rows are), the wheel
  scrolls the open scoreboard instead of changing weapons, and on a phone a swipe on it sends wheel steps (a tap
  still closes it).
- BF2's altitude hold (W / S pulsed to keep a climb rate) is off: BF2142's rotors move their angle of attack
  slowly (us_ag: 2 degrees at rest, 8 on W, -4 on S, 2.5 degrees a second), so the hold's pulses never let S
  lower it and the gunships only climbed (the phone's log: 8 m/s down asked, still rising). The left stick and
  the UP / DOWN pedals press W / S themselves; a part push pulses, which that slow rotor turns into a
  proportional collective.
- Co-op tested on the PC: a LAN co-op game with the host's own player, a PC client and the A25 at once, bots
  fighting, every player spawned.
- Chat: the Enter that sends a line was still down on the next frame and opened the spawn screen too; it is
  ignored until let go. The Android keyboard KEYS opened closes when the game stops taking text.
- The flight stick: the rewrite turns a tick's summed look (5 degrees a full input, 0.15 degrees a count) into
  a gunship's roll and pitch, 1000 counts a second whatever the frame rate; the BF2 port's 11.1 counts a frame
  gave a third of the input.
- After a death the spawn screen frees the pointer, which put the touch controls in menu mode (ESC and KEYS
  only, no SPAWN). The game now publishes that it is in a round, the spawn screen as HUD mode 1 whenever it is
  up, and any other pointer as a HUD screen.
- A joined game's spawn: the server sent each spawn point as a spawn group with the control point's number as its
  id, dropping numbers past 255 (a byte on the wire). Cerbere Landing's co-op points are 301..304 and Suez Canal
  64's 501..508, so a joined player got no spawn groups and could never spawn. Those points now take free ids
  from 1 up (`HostedGame::pointGroupIds`), mapped back on a request. A joined player's spawn screen also starts
  with a point chosen, as a local game's does, and on a phone a tap that hits no marker takes the nearest
  within 28 HUD units.
- Mods: the engine searches the mod first and the base game for loose files and install-relative archives (a
  test mod mounting `mods/bf2142/...` rendered a level exactly like the base game). Mod.activateMod's restart
  (an exec) becomes, on Android, the mod written to the game folder's `.mod`, exit code 75, and the launcher
  starting the game again.
- `BF2142_BOTS` / `BF2142_BOT_SKILL`: the launcher's bots for every game the menu starts (the singleplayer page
  sets 16 itself). `BF2142_SETTINGS_DEFAULTS`: the launcher's graphics as the defaults of a profile made in game.
- The Android keyboard: SDL shows it whenever text input starts, and the engine starts text input whenever a
  menu is up, so it covered every menu; `SDL_HINT_ENABLE_SCREEN_KEYBOARD` 0, KEYS opens it.
- Touch state: E (ENTER near a vehicle with a free seat, EXIT in a seat) and F (a seat with more than one weapon)
  are published, else the touch controls never showed ENTER and EXIT. The menu's ESC and KEYS moved low on the
  left (BF2142's menus fill the width; at the top they lay over BFHQ, MULTIPLAY and the close button).
- `BF2142_UNLOCKS=0`: human players do not own every unlock.
- `--auto-login <name>`: the menu signs in offline at once as a local account (MenuSignIn's direct-start login),
  made with a soldier of its name the first time; online play keeps the login page.
- Online through NovGames (`BF2142_ONLINE_PROVIDER=novgames`): all services at novgames.ru on EA's and
  GameSpy's ports; FESL over TLS 1.0 / AES128-SHA / 1024-bit self-signed (TlsSocket's legacy mode: security
  level 0, no verification); the FESL request word 0x80 instead of 0xC0 (NovGames answers 0xC0 with errorCode
  21 "Unsupported flags"); its master server's list ends with ff ff ff ff without a flags byte and carries empty
  0.0.0.0 entries. OpenSSL on Android comes from CPython's package (libssl_python.so, libcrypto_python.so).
- Singleplayer and co-op list 32 and 64 beside 16 (scanMenuMaps, from the levels' server.zip layers).

## Controls (patches/0002-gamepad-and-touch-state.patch, FpsPad.java, PadMap.java)

- A gamepad is read by the app, not by the engine's own controller bindings: those share one axis between both
  triggers and cannot fire from them, have no dead zone, no defaults and no pointer for the menus. FpsPad does its
  buttons through the touch controls' press engine (minimum holds, checked zoom, reload and seats).
- The left stick goes to the engine as an axis (`bf2142AndroidPadStick`, added to PIThrottle and PIYaw in Viewer.cpp
  where W/A/S/D give 1): the soldier's walk (which squares it), driving, the rotors' collective and the network's
  input words take fractions already. The dead zone is round and the rest of the travel linear.
- The scoreboard and the big map are HUD modes 10 and 41. The game keeps the mouse under both, so a click fires:
  for a finger they are screens that a tap closes (M for the map), for a gamepad play goes on under them. As one
  mode, a held Tab turned the controls into a HUD screen that let go of it a tenth of a second later, and the map
  could not be closed. With the pointer up as well (dead, the end of the round) both are published as any other
  clickable screen.
- The menus' pointer is the system cursor, which Android shows only for a real mouse: the app draws one for a
  gamepad. The commander screen draws the game's own.
- An aircraft's control map is published whatever the seat, so its gunners got the pilot's stick (inverted, and 1.7
  times as fast): only the driver bit makes a pilot.
- The gyroscope: with the display at ROTATION_90 the phone is turned counter-clockwise, so the screen's right is the
  phone's -y and its up the phone's x (SDL's sensor code has the same). The signs were the other way round, in both
  landscape directions.
- A gamepad that goes away sends no "centred": `InputDeviceListener` lets go of everything it held.
- `tools/test_controls.sh` runs the control classes on a PC against a model of the engine's side (which keys it
  samples, and the words it publishes), at 60 and at 20 fps and with those words up to two frames late.

## Phone notes (to be confirmed on the A25)

- SDL_GPU on Mali-G68 / Vulkan 1.1: untested.
- Memory with decoded textures at Medium.
- Touch control keys: BF2142's defaults match BF2's for the keys FpsPad uses (WASD, E, G, R, Space, Ctrl, Z,
  F1-F8, 1-9, Q / T roses, Caps Lock commander, Tab, M). The parachute is kit slot 9 in BF2142.
