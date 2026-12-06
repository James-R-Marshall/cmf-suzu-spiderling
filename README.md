# Suzu Sanctuary (`cmf-suzu-spiderling`)

Cozy Cyber-Sanctuary **Calorie-Burning Cookie Clicker & AI Companion** for **CMF Watch Pro 2** + **Android**, managed and supervised by [`AI_spider_mommy`](https://github.com/James-R-Marshall/AI_spider_mommy).

## How It Works
1. **CMF Watch Pro 2 (`suzu.wp2app`, Slot 3)**:
   - Interactive 15 FPS animated **Suzu** on her floating sky-island.
   - Reads live 1 Hz **Heart Rate (`HEART`)** to convert real workout calories into **Suzu Sparks (`$`)** with HR-Zone multipliers (`LIGHT 1.25x`, `WARM 1.6x`, `CARDIO 2.3x`, `FRENZY 3.5x`) + Hype combos (`CHEER`) + live **Suzu AI** wrist check-ins (`SUZU AI`).
   - As you build structures on your phone, miniature versions (`Ramen Stall`, `Neon Bonsai`, `Pixel Arcade`, `Onsen`, `Observatory`, `Sky Castle`) appear behind Suzu on your watch!
2. **Android Companion (`SuzuWorld.apk`)**:
   - Animated Floating Cyber-Island viewer showing every unlocked building, drifting clouds, waterfall, and Suzu wandering her sanctuary.
   - Tracks passive all-day walking steps (`TYPE_STEP_COUNTER`) + syncs live Watch HR calories over BLE **Channel Key `K`** (coexisting peacefully alongside Nothing X and `VoxBridge`).
   - Full Cookie-Clicker progression shop (7 upgradeable Sanctuary Buildings + 6 Kinetic Gear multipliers) + Suzu AI chat + 1-Tap Watch `.wp2app` BLE installer.
3. **Spider Mommy Backend (`service/app.py`, Port `8796`)**:
   - Zero hardcoded credentials or LLM dependencies — routes Suzu AI chat and Watch Vault bootstrap through `AI_spider_mommy`.
