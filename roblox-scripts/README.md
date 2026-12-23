# NIGHT SHIFT: ROOFTOP - Roblox Lua Scripts

## Available Scripts

### WindController.lua
- Triggers strong gusts every 30 seconds
- Pushes players sideways unless crouching (LeftControl)
- Duration: 5 seconds per gust
- Applied to HumanoidRootPart via ApplyImpulse

### GeneratorSystem.lua
- Fuel generators placed on rooftops
- Requires 3 fuel units to activate
- When activated: creates safe zone (50 stud radius), pushes fog back
- Uses ProximityPrompt for player interaction

### PlayerController.lua
- Crouch mechanic (LeftControl) reduces wind push
- Walk speed adjustment when crouching
- Can be extended with jump/ledge-grab mechanics

### FogProgression.lua
- Fog slowly rises every minute
- Floodlight beacons push fog back
- Game over if fog reaches final ledge

### SkylightSystem.lua
- Cracked glass skylights on rooftops
- Moving shadows below simulate hiding entities
- Visual bait for players to avoid looking over edges

## Usage
1. Place parts in Workspace under folder "NightingShiftRooftop"
2. Scripts auto-initialize via ServerScriptService
3. Floodlight beacons require fuel generators to be refueled (3 units)
4. Fog rises until player reaches evacuation tower

## Development Roadmap
See GAME_DESIGN.md for the full 2-week iterative plan.
