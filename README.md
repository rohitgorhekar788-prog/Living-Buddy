# Living Buddy v0.2

Custom Android Home launcher (Kotlin + Jetpack Compose + Room) with autonomous AI buddies.

## Run
1. Android Studio (Koala or newer) -> Open this folder -> let Gradle sync (it generates the wrapper).
2. Run on a device/emulator (API 26+). Press Home -> "Living Buddy" -> Always.

## What is implemented
- Launcher: app grid, dock (first 4 apps), launching apps, wallpaper chooser, Back never closes it.
- Home-only visibility: render loop + speech stop in onPause (another app opened), resume in onResume.
- 6 original buddies (Tinku, Vinu, Gotya, Raka, Mithu, Veer) with personality traits, up to 3 active.
- Brain: mood (12), energy, cooldowns, recency penalty, personality-weighted scheduler, user settings.
- Buddies stand on dock/app icons/ground, walk, hop between icons, sleep, dance, selfie, cry, laugh, fall...
- Buddy-to-buddy: wake up, high-five, push, dance together, argue, gift, steal; relationships
  (Best Friends / Friends / Rivals / Jealous / Angry / Playful) that change with interactions; jealousy.
- Touch: tap (head/hands/body/feet differ), repeated taps -> irritated, double tap = dance,
  drag + drop (lands on icon below; near another buddy -> they interact), hold 3 s -> action menu.
- Rocket launcher: backpack -> aim -> fire, recoil/smoke/explosion particles, target dodges / catches /
  runs / falls (soot, roll, get up), revenge rockets, reload, overheat cooldown, continuous mode, Stop button,
  tap another buddy to choose the target.
- 14 gadgets with backpack animation (Anywhere Door, Holo Computer, Jetpack, Invisibility Cloak, Laser Blaster,
  Shrink Ray, Portal Gun, Giant Hammer, Magic Umbrella, Mini Drone, Bubble Gun, Freeze Ray, Super Jump Shoes,
  Teleport Watch) + random gadget surprises. 6 are listed as "Coming soon".
- Dialogue in Marathi / Hindi / English (offline bank), speech bubbles, Android TTS with per-buddy pitch/rate,
  mood-based voice, synthesized sound effects (no asset files).
- Chat: typed or microphone (only when you tap the mic), offline personality or your secure backend (Gemini).
- Room memory: preferred name + last chats, on/off, clear memory, delete chats.
- Control panel: buddies, sizes (5 presets + slider), customise hair/outfit/accessory/voice pitch, gadgets,
  actions, behaviour/prank/animation sliders, quiet mode, battery saver, voice, privacy, about.

## Not implemented yet (honest list)
- Real rigged 3D humans with facial blendshapes + 5-finger hands + IK (needs Blender/Unity assets).
  Current renderer is a procedural 2D-drawn placeholder behind the same world/brain API.
- Gadgets: Mini Flying Car, Clone Machine, Hologram Projector, Magnetic Gloves, Time Machine, Magic Pencil.
- Lip-sync is mouth open/close while TTS speaks (no visemes). "Hey Buddy" wake word not included.
- Hiding behind icons, pushing icons, holding icons, following the finger, store/unlock of more buddies.
- Not compiled/tested by the author (no Android SDK in the authoring sandbox): expect to fix a few compile errors.

## Backend (optional, for online AI)
See backend/index.js. Deploy to Cloud Run with GEMINI_API_KEY as a secret, then paste the URL in
Control panel -> Settings -> AI conversation. The API key never ships in the APK.
Add Firebase App Check / auth before public release.

## Next: Unity as a Library
Replace the Canvas in BuddyLayer with a transparent UnityPlayer view. Kotlin sends platform rectangles
(world.plats) to Unity; Unity returns tap/hold events. Brain/world logic can be ported 1:1 to C#.
