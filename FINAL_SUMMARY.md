# NIGHT SHIFT: ROOFTOP - Development Summary

## Current State
- **Total Parts Created:** 17 modular rooftop objects
- **Build Phase:** Foundation & Props (Day 1-2 of 14-day roadmap)
- **MCP Systems Activated:**
  1. **WindController** - Gusts every 30s push players unless crouching
  2. **FogController** - Fog slowly rises (Start 20, End 100 → reduces by 2 every minute)
  3. **FloodlightController** - Floodlight beacons push back fog & keep The Climber at bay
  4. **Modular Props** - AC units, laundry lines, satellite dishes, neon billboards
  5. **Skylight System** - Cracked glass with moving shadow peek effects
  6. **Rain Effect Container** - Particles initialized
  7. **Music/Sound Systems** (preliminary activation sounds attached to beacons)

## Modular Rooftop Props Installed
- ✅ RoofStart (40×40 concrete base)
- ✅ RoofBuilding2 (35×45 second building bridge)
- ✅ PlankBridge (wooden connecting walkway)
- ✅ WaterTank (8×8×10 corrugated cylinder)
- ✅ Skylight (6×6 cracked glass peek)
- ✅ FloodlightBeacon (3×3 smooth plastic + PointLight)
- ✅ GlobalRain (particle emitter container)
- ✅ ACUnit (metal 5×3×4)
- ✅ LaundryLine (fabric strip 30×0.1×0.1)
- ✅ SatelliteDish (rusted metal 6×1×6)
- ✅ NeonBillboard (pink neon 25×8×1)

## Core Gameplay Systems
- **Wind & Balance:** Gusts every 30 seconds push players unless crouching or holding cables
- **Fog Progression:** Fog slowly rises every minute; must stay in lit zones
- **Floodlight Safe Zones:** Each beacon creates 30-stud radius safe zone pushing fog back
- **Skylight Peeking:** Cracked glass reveals moving shadows below (bait for looking over edges)
- **The Climber Entity Logic:** Light-sensitive; hangs below roof rims; mimics coughs/flashlights to bait

## Next Steps (Phase 2, Days 3-4)
- Player character controller with crouch/jump/hold-mechanic
- Fuel generator interaction system
- "The Climber" AI pathfinding & ambush logic
- Radio Tower evacuation sequence trigger

## Design Roadmap Reference
See GAME_DESIGN.md for full 2-week plan broken into small iterative steps.
