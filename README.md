# Architect Villager (Minecraft 1.21.1, Fabric)

Status: core logic (blacklist, plan parsing, offline designer, config, AI request handling
against a mock server) is tested by test/CoreTest.java. The Minecraft-facing code has NOT
been compiled or run in game.

## Build (needs JDK 21 and internet)
    Linux/macOS:  chmod +x gradlew && ./gradlew build
    Windows:      gradlew.bat build
Use `build/libs/architectvillager-1.0.0.jar` (NOT the -sources jar).

## Install
1. Install Fabric Loader for 1.21.1.
2. Put the mod jar and Fabric API 0.116.19+1.21.1 (or newer 1.21.1 build) in `mods/`.
3. Multiplayer: both server and clients need the mod.
4. Start once, then edit `config/architectvillager.json` and restart.

## Config
provider: none (offline cottages/towers, no pictures), gemini, openai, ollama.
The key may instead be set as environment variable ARCHITECT_API_KEY.
Defaults when "model" is empty: gemini-3.8-flash, gpt-6-luna, gemma3.
The key stays on the server. All players share it, so you pay for their requests.

## Play
Find a village with a bell and wait up to 30 s, or craft a Drafting Table
(paper + red dye on top, two planks below) next to an unemployed villager.
Sneak + right-click (empty hand is best) the red-robed villager.
Face flat, open ground and press Build.

## Known limits
- Builds in progress are lost if the server stops or you log out.
- Claim-protection mods are only respected if they hook vanilla block-modify checks.
- Free building still yields ordinary materials that players can mine back.
  Raise buildCooldownSeconds or use extraBlacklist on survival servers.

## Test checklist
[ ] Client and dedicated server (`./gradlew runServer`) both start
[ ] Red texture shows; Sneak + right-click opens the screen
[ ] Text design, then Build; doors, panes and stairs look right from all 4 facings
[ ] Image upload (needs AI); a text file renamed .png is rejected
[ ] "diamond house" reports substitutions
[ ] Chest inside the target area: builder picks another spot
[ ] Stand in the area: building pauses
[ ] Kill the villager mid-build: it stops with a message
