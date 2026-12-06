"""Suzu Sanctuary Spiderling (`service/app.py` — v0.2.0 Archipelago & Prestige Expansion).

Game Loop:
- Real burned calories (Watch Heart Rate + Phone Steps) drive Active Overdrive (12x faster than
  resting idle!) and fill BOTH:
  1. `suzu_purse` (¤ Suzu Yen) — ONLY Suzu's AI spends this via `AI_spider_mommy` calls to unlock
     & level 22 Structures across 5 Floating Realms, plus adopt Pets & Outfits!
  2. `player_sparks` (⚡ Upgrade Sparks) — ONLY the player spends this across 30 Cookie-Clicker
     Upgrades (spanning 25 ⚡ to 100 Trillion ⚡) + Astral Ascension Prestige (★)!
"""
from __future__ import annotations

import asyncio
import json
import math
import os
import re
import time
from pathlib import Path
from typing import Any

import httpx
from fastapi import BackgroundTasks, FastAPI, HTTPException
from fastapi.responses import FileResponse, HTMLResponse
from pydantic import BaseModel

SPIDER_MOMMY_URL = os.environ.get("SPIDER_MOMMY_URL", "http://127.0.0.1:8790").rstrip("/")
SERVICE_ID = os.environ.get("SPIDER_SERVICE_ID", "cmf-suzu-spiderling")
SERVICE_PORT = int(os.environ.get("SPIDER_SERVICE_PORT", "8796"))
TAILSCALE_IP = os.environ.get("SPIDER_TAILSCALE_IP", "127.0.0.1")
DATA_DIR = Path(os.environ.get("SPIDER_DATA_DIR", str(Path(__file__).resolve().parent.parent / "data")))
ASSETS_DIR = Path(os.environ.get("SPIDER_ASSETS_DIR", str(Path(__file__).resolve().parent.parent / "assets")))
DATA_DIR.mkdir(parents=True, exist_ok=True)
STATE_FILE = DATA_DIR / "world_state.json"

REALM_NAMES = {
    1: "Realm I • Twilight Sanctuary",
    2: "Realm II • Sakura Sky-Harbor",
    3: "Realm III • Neon Astral Ring",
    4: "Realm IV • Cosmic Starforge",
    5: "Realm V • Eternal Singularity",
}

# ---------------------------------------------------------------------------
# 22 World Structures across 5 Realms (ONLY Suzu's AI builds & upgrades these!)
# ---------------------------------------------------------------------------
BUILDINGS: list[dict[str, Any]] = [
    # Realm 1: Twilight Sanctuary (40 .. 20K)
    {"id": "loft", "realm": 1, "tier": 0, "name": "Cozy Cyber-Loft", "base_cost": 40.0, "cps": 0.3, "desc": "Multi-story neo-Tokyo loft with warm windows, balcony planters & holo-dish."},
    {"id": "ramen", "realm": 1, "tier": 1, "name": "Midnight Ramen Stall", "base_cost": 95.0, "cps": 0.8, "desc": "Curved-eave noodle bar with red noren curtains, lanterns & tonkotsu steam."},
    {"id": "garden", "realm": 1, "tier": 2, "name": "Neon Bonsai Shrine", "base_cost": 260.0, "cps": 2.2, "desc": "Crimson Torii gate & gnarled glowing sakura bonsai shedding pink petals."},
    {"id": "arcade", "realm": 1, "tier": 3, "name": "Retro Pixel Arcade", "base_cost": 720.0, "cps": 5.5, "desc": "Neon-marquee game center packed with CRT cabinets & dance pads."},
    {"id": "onsen", "realm": 1, "tier": 4, "name": "Misty Sky Onsen", "base_cost": 2100.0, "cps": 14.0, "desc": "Cliffside turquoise mineral hot spring framed by boulders & hinoki wood."},
    {"id": "observatory", "realm": 1, "tier": 5, "name": "Starlight Observatory", "base_cost": 6400.0, "cps": 35.0, "desc": "Ribbed metallic dome aiming a brass refractor telescope into deep space."},
    {"id": "castle", "realm": 1, "tier": 6, "name": "Floating Sky Castle", "base_cost": 20000.0, "cps": 95.0, "desc": "Gothic-cyber spire citadel floating on the upper sanctuary terrace."},
    # Realm 2: Sakura Sky-Harbor (180K .. 55M)
    {"id": "airship_dock", "realm": 2, "tier": 7, "name": "Sky-Whale Airship Dock", "base_cost": 180_000.0, "cps": 320.0, "desc": "Harbor pier launching lantern-lit airships that cruise across the sky!"},
    {"id": "cat_cafe", "realm": 2, "tier": 8, "name": "Cyber-Neko Boba Café", "base_cost": 750_000.0, "cps": 1_100.0, "desc": "Pastel cat-ear patisserie brewing galaxy boba & espresso for Suzu."},
    {"id": "synth_stage", "realm": 2, "tier": 9, "name": "Hologram Idol Stage", "base_cost": 3_200_000.0, "cps": 3_800.0, "desc": "Open-air amphitheater projecting twin-beam cyan concert lasers into the clouds."},
    {"id": "mecha_bay", "realm": 2, "tier": 10, "name": "Valkyrie Mecha Hangar", "base_cost": 14_000_000.0, "cps": 13_500.0, "desc": "Gantry bay housing Suzu's friendly pastel-armored guardian mech!"},
    {"id": "cloud_greenhouse", "realm": 2, "tier": 11, "name": "Bioluminescent Biodome", "base_cost": 55_000_000.0, "cps": 46_000.0, "desc": "Geodesic crystal conservatory growing starfruit & glowing moon-orchids."},
    # Realm 3: Neon Astral Ring (240M .. 95B)
    {"id": "monorail", "realm": 3, "tier": 12, "name": "Starlight Sky-Monorail", "base_cost": 240_000_000.0, "cps": 165_000.0, "desc": "Sleek levitating light-train gliding across glowing bridges between islands!"},
    {"id": "zero_g_dojo", "realm": 3, "tier": 13, "name": "Zero-G Hyperbolic Dojo", "base_cost": 1_100_000_000.0, "cps": 620_000.0, "desc": "Anti-gravity training sphere where Suzu practices 10G cardio flips."},
    {"id": "akashic_archive", "realm": 3, "tier": 14, "name": "Akashic Holo-Library", "base_cost": 4_800_000_000.0, "cps": 2_300_000.0, "desc": "Floating crystal archive storing every workout memory & star chart."},
    {"id": "aurora_lighthouse", "realm": 3, "tier": 15, "name": "Planetary Aurora Spire", "base_cost": 21_000_000_000.0, "cps": 8_800_000.0, "desc": "Beams shimmering emerald & violet aurora curtains across the entire sky!"},
    {"id": "lunar_palace", "realm": 3, "tier": 16, "name": "Moon-Rabbit Torii Palace", "base_cost": 95_000_000_000.0, "cps": 34_000_000.0, "desc": "Celestial silver pavilion perched beneath the crescent moon."},
    # Realm 4: Cosmic Starforge (450B .. 90T)
    {"id": "chrono_clocktower", "realm": 4, "tier": 17, "name": "Astral Clockwork Tower", "base_cost": 450_000_000_000.0, "cps": 135_000_000.0, "desc": "Giant golden astrolabe gears bending time around Suzu's archipelago."},
    {"id": "star_forge", "realm": 4, "tier": 18, "name": "Miniature Sun Reactor", "base_cost": 2_400_000_000_000.0, "cps": 560_000_000.0, "desc": "Cradles a warm captive dwarf star that bathes the islands in golden light."},
    {"id": "world_tree", "realm": 4, "tier": 19, "name": "Yggdrasil Fiber-Tree", "base_cost": 15_000_000_000_000.0, "cps": 2_500_000_000.0, "desc": "Colossal cosmic sakura-oak whose glowing roots cradle every island!"},
    {"id": "nebula_onsen", "realm": 4, "tier": 20, "name": "Milky-Way Starlight Bath", "base_cost": 90_000_000_000_000.0, "cps": 11_000_000_000.0, "desc": "Liquid-starlight infinity pool overlooking swirling galaxies."},
    # Realm 5: Eternal Singularity (600T+)
    {"id": "dyson_sanctuary", "realm": 5, "tier": 21, "name": "Eternal Dyson Halo", "base_cost": 600_000_000_000_000.0, "cps": 55_000_000_000.0, "desc": "Crowning orbital ring of pure starlight surrounding Suzu's universe!"},
]

# Suzu's Collectible Pets & Outfits (Unlocked autonomously by Suzu's AI when Purse allows!)
PETS: list[dict[str, Any]] = [
    {"id": "holo_shiba", "name": "Pixel the Holo-Shiba", "cost": 120_000.0, "bonus_pct": 25, "desc": "Loyal glowing cyber-pup who trots beside Suzu!"},
    {"id": "calico_drone", "name": "Mochi Neko-Drone", "cost": 1_800_000.0, "bonus_pct": 40, "desc": "Floating cat-ear camera drone bobbing above Suzu."},
    {"id": "moon_bunny", "name": "Usagi Moon-Hopper", "cost": 35_000_000.0, "bonus_pct": 65, "desc": "Stardust bunny pounding mochi by the shrine."},
    {"id": "star_kitsune", "name": "Kuro Nine-Tail Fox", "cost": 900_000_000.0, "bonus_pct": 100, "desc": "Spirit fox trailing cyan aurora fire!"},
    {"id": "sky_jelly", "name": "Nebula Sky-Jellyfish", "cost": 28_000_000_000.0, "bonus_pct": 150, "desc": "Translucent bioluminescent jellyfish drifting in the breeze."},
    {"id": "baby_dragon", "name": "ryu-chan Starlight Dragon", "cost": 1_200_000_000_000.0, "bonus_pct": 250, "desc": "Tiny golden celestial dragon circling the Sky Castle!"},
]

OUTFITS: list[dict[str, Any]] = [
    {"id": "cyber_hoodie", "name": "Cozy Cyber Hoodie", "cost": 0.0, "desc": "Suzu's signature white & coral neon street-hoodie."},
    {"id": "neon_tracksuit", "name": "Pulse Runner Tracksuit", "cost": 350_000.0, "desc": "Electric cyan & lime athletic jacket for cardio streaks."},
    {"id": "sakura_yukata", "name": "Festival Sakura Yukata", "cost": 8_500_000.0, "desc": "Crimson & blossom-pink silk yukata for the Onsen & Ramen Stall."},
    {"id": "starlight_idol", "name": "Hologram Idol Dress", "cost": 420_000_000.0, "desc": "Sparkling violet & gold stage outfit for Amphitheater concerts."},
    {"id": "astral_empress", "name": "Astral Empress Regalia", "cost": 25_000_000_000.0, "desc": "Radiant starlight cloak woven from aurora threads!"},
]

# ---------------------------------------------------------------------------
# 30 Player Cookie-Clicker Upgrades (25 ⚡ -> 120 Trillion ⚡!)
# ---------------------------------------------------------------------------
UPGRADES: list[dict[str, Any]] = [
    # Tier 1 Repeatable Gear (Early Game: 25 .. 10K)
    {"id": "kinetic_lace", "tier": 1, "name": "Kinetic Lace-Ups", "base_cost": 25.0, "cost_scale": 1.38, "max_level": 50, "kcal_pct": 20, "cps_pct": 6, "desc": "+20% calorie payout & +6% island income per level."},
    {"id": "pulse_band", "tier": 1, "name": "Wrist Pulse Amplifier", "base_cost": 75.0, "cost_scale": 1.40, "max_level": 50, "kcal_pct": 35, "cps_pct": 10, "desc": "+35% calorie payout & +10% island income per level."},
    {"id": "step_dynamo", "tier": 1, "name": "Pocket Step Dynamo", "base_cost": 220.0, "cost_scale": 1.42, "max_level": 50, "kcal_pct": 55, "cps_pct": 16, "desc": "+55% calorie payout & +16% island income per level."},
    {"id": "electrolyte_drip", "tier": 1, "name": "Yuzu Electrolyte Mixer", "base_cost": 680.0, "cost_scale": 1.44, "max_level": 50, "kcal_pct": 90, "cps_pct": 25, "desc": "+90% calorie payout & +25% island income per level."},
    {"id": "cardio_turbine", "tier": 1, "name": "Cardio Aura Turbine", "base_cost": 2_400.0, "cost_scale": 1.46, "max_level": 50, "kcal_pct": 145, "cps_pct": 40, "desc": "+145% calorie payout & +40% island income per level."},
    {"id": "quantum_furnace", "tier": 1, "name": "Quantum Metabolic Core", "base_cost": 9_500.0, "cost_scale": 1.48, "max_level": 50, "kcal_pct": 240, "cps_pct": 65, "desc": "+240% calorie payout & +65% island income per level."},
    # Tier 2 Repeatable Gear (Harbor Era: 45K .. 95M)
    {"id": "antigrav_soles", "tier": 2, "name": "Anti-Grav Running Blades", "base_cost": 45_000.0, "cost_scale": 1.48, "max_level": 50, "kcal_pct": 400, "cps_pct": 110, "desc": "+400% calorie payout & +110% island income per level."},
    {"id": "biorhythm_link", "tier": 2, "name": "Bio-Rhythm Neural Link", "base_cost": 260_000.0, "cost_scale": 1.50, "max_level": 50, "kcal_pct": 700, "cps_pct": 190, "desc": "+700% calorie payout & +190% island income per level."},
    {"id": "wind_sails", "tier": 2, "name": "Sky-Whale Wind Sails", "base_cost": 1_600_000.0, "cost_scale": 1.52, "max_level": 50, "kcal_pct": 1250, "cps_pct": 340, "desc": "+1,250% calorie payout & +340% island income per level."},
    {"id": "plasma_condenser", "tier": 2, "name": "Plasma Sweat Condenser", "base_cost": 11_000_000.0, "cost_scale": 1.54, "max_level": 50, "kcal_pct": 2200, "cps_pct": 600, "desc": "+2,200% calorie payout & +600% island income per level."},
    {"id": "mecha_stride", "tier": 2, "name": "Valkyrie Exo-Stride", "base_cost": 85_000_000.0, "cost_scale": 1.55, "max_level": 50, "kcal_pct": 4000, "cps_pct": 1100, "desc": "+4,000% calorie payout & +1,100% island income per level."},
    # Tier 3 Repeatable Gear (Astral & Starforge Era: 650M .. 45T)
    {"id": "zerog_matrix", "tier": 3, "name": "Zero-G Treadmill Matrix", "base_cost": 650_000_000.0, "cost_scale": 1.56, "max_level": 50, "kcal_pct": 7500, "cps_pct": 2000, "desc": "+7,500% calorie payout & +2,000% island income per level."},
    {"id": "lunar_heart", "tier": 3, "name": "Lunar Tidal Heart Engine", "base_cost": 5_500_000_000.0, "cost_scale": 1.58, "max_level": 50, "kcal_pct": 14000, "cps_pct": 3800, "desc": "+14,000% calorie payout & +3,800% island income per level."},
    {"id": "chrono_cadence", "tier": 3, "name": "Chrono-Cadence Coil", "base_cost": 48_000_000_000.0, "cost_scale": 1.60, "max_level": 50, "kcal_pct": 28000, "cps_pct": 7200, "desc": "+28,000% calorie payout & +7,200% island income per level."},
    {"id": "solar_reactor", "tier": 3, "name": "Solar-Flare Calorie Core", "base_cost": 450_000_000_000.0, "cost_scale": 1.62, "max_level": 50, "kcal_pct": 55000, "cps_pct": 15000, "desc": "+55,000% calorie payout & +15,000% island income per level."},
    {"id": "yggdrasil_root", "tier": 3, "name": "Yggdrasil Vitality Conduit", "base_cost": 5_000_000_000_000.0, "cost_scale": 1.65, "max_level": 50, "kcal_pct": 120000, "cps_pct": 32000, "desc": "+120,000% calorie payout & +32,000% island income per level."},
    # 14 Milestone & Workout-Synergy Multipliers (max_level == 1, multiplicative global_mult!)
    {"id": "ms_zone2", "tier": 1, "name": "Zone-2 Fat-Burn Mastery", "base_cost": 150.0, "cost_scale": 1.0, "max_level": 1, "kcal_pct": 50, "cps_pct": 25, "global_mult": 1.25, "desc": "Milestone: 1.25x ALL Sparks & Purse income!"},
    {"id": "ms_matcha", "tier": 1, "name": "Matcha Overdrive Engine", "base_cost": 1_200.0, "cost_scale": 1.0, "max_level": 1, "kcal_pct": 100, "cps_pct": 50, "global_mult": 1.35, "desc": "Milestone: 1.35x ALL Sparks & Purse income!"},
    {"id": "ms_frenzy", "tier": 1, "name": "Frenzy Heartbeat Halo", "base_cost": 8_500.0, "cost_scale": 1.0, "max_level": 1, "kcal_pct": 180, "cps_pct": 80, "global_mult": 1.5, "desc": "Milestone: 1.5x ALL Sparks & Purse income!"},
    {"id": "ms_antigrav", "tier": 2, "name": "Sky-Harbor Charter", "base_cost": 95_000.0, "cost_scale": 1.0, "max_level": 1, "kcal_pct": 250, "cps_pct": 120, "global_mult": 1.6, "desc": "Milestone: 1.6x ALL income & opens Sky-Harbor trade winds!"},
    {"id": "ms_kcal_syn1", "tier": 2, "name": "Sweat Equity Protocol", "base_cost": 850_000.0, "cost_scale": 1.0, "max_level": 1, "kcal_pct": 400, "cps_pct": 150, "global_mult": 1.75, "desc": "Synergy: 1.75x ALL income + +1% bonus per 10 lifetime kcal burned!"},
    {"id": "ms_boba_rush", "tier": 2, "name": "Galaxy Boba Sugar-Free Rush", "base_cost": 6_500_000.0, "cost_scale": 1.0, "max_level": 1, "kcal_pct": 600, "cps_pct": 250, "global_mult": 1.85, "desc": "Milestone: 1.85x ALL Sparks & Purse income!"},
    {"id": "ms_mecha_sync", "tier": 2, "name": "Valkyrie Neural Overclock", "base_cost": 45_000_000.0, "cost_scale": 1.0, "max_level": 1, "kcal_pct": 900, "cps_pct": 400, "global_mult": 2.0, "desc": "Milestone: DOUBLES (2.0x) ALL Sparks & Purse income!"},
    {"id": "ms_step_syn", "tier": 3, "name": "Marathon Pilgrim Blessing", "base_cost": 320_000_000.0, "cost_scale": 1.0, "max_level": 1, "kcal_pct": 1500, "cps_pct": 600, "global_mult": 2.1, "desc": "Synergy: 2.1x ALL income + +1% bonus per 250 lifetime steps!"},
    {"id": "ms_astral_rail", "tier": 3, "name": "Astral Hyper-Express Pass", "base_cost": 2_800_000_000.0, "cost_scale": 1.0, "max_level": 1, "kcal_pct": 2500, "cps_pct": 1000, "global_mult": 2.25, "desc": "Milestone: 2.25x ALL Sparks & Purse income!"},
    {"id": "ms_aurora_crown", "tier": 3, "name": "Aurora Borealis Resonator", "base_cost": 24_000_000_000.0, "cost_scale": 1.0, "max_level": 1, "kcal_pct": 4500, "cps_pct": 1800, "global_mult": 2.5, "desc": "Milestone: 2.5x ALL Sparks & Purse income!"},
    {"id": "ms_lunar_nectar", "tier": 4, "name": "Moon-Rabbit Elixir", "base_cost": 210_000_000_000.0, "cost_scale": 1.0, "max_level": 1, "kcal_pct": 8000, "cps_pct": 3200, "global_mult": 2.75, "desc": "Milestone: 2.75x ALL Sparks & Purse income!"},
    {"id": "ms_star_heart", "tier": 4, "name": "Stellar Core Ignition", "base_cost": 1_800_000_000_000.0, "cost_scale": 1.0, "max_level": 1, "kcal_pct": 15000, "cps_pct": 6000, "global_mult": 3.0, "desc": "Milestone: TRIPLES (3.0x) ALL Sparks & Purse income!"},
    {"id": "ms_world_sap", "tier": 4, "name": "Yggdrasil Dewdrop", "base_cost": 18_000_000_000_000.0, "cost_scale": 1.0, "max_level": 1, "kcal_pct": 30000, "cps_pct": 12000, "global_mult": 3.5, "desc": "Milestone: 3.5x ALL Sparks & Purse income!"},
    {"id": "ms_singularity", "tier": 5, "name": "Eternal Dyson Resonance", "base_cost": 150_000_000_000_000.0, "cost_scale": 1.0, "max_level": 1, "kcal_pct": 75000, "cps_pct": 30000, "global_mult": 5.0, "desc": "Endgame Milestone: 5.0x ALL Sparks & Purse income!"},
]

BUILDING_MAP = {b["id"]: b for b in BUILDINGS}
UPGRADE_MAP = {u["id"]: u for u in UPGRADES}
PET_MAP = {p["id"]: p for p in PETS}
OUTFIT_MAP = {o["id"]: o for o in OUTFITS}

_ai_build_lock = asyncio.Lock()

app = FastAPI(title="Suzu Sanctuary Spiderling", version="0.2.0")


def fmt_num(val: float) -> str:
    v = float(val)
    if v < 1_000:
        return str(int(math.floor(v)))
    for unit, thresh in (("Qa", 1e15), ("T", 1e12), ("B", 1e9), ("M", 1e6), ("K", 1e3)):
        if v >= thresh:
            scaled = v / thresh
            return f"{scaled:.2f}{unit}" if scaled < 10 else (f"{scaled:.1f}{unit}" if scaled < 100 else f"{int(scaled)}{unit}")
    return str(int(v))


class SyncRequest(BaseModel):
    delta_mkcal: int = 0
    delta_steps: int = 0
    bpm: int = 0


class BuyUpgradeRequest(BaseModel):
    upgrade_id: str = ""
    gift_to_suzu: float = 0.0


class SuzuChatRequest(BaseModel):
    prompt: str = ""
    bpm: int = 0
    try_world_upgrade: bool = True


async def _mommy_get(path: str) -> dict[str, Any]:
    async with httpx.AsyncClient(timeout=10.0) as client:
        r = await client.get(f"{SPIDER_MOMMY_URL}{path}")
        r.raise_for_status()
        return r.json()


async def _mommy_post(path: str, payload: dict[str, Any], timeout: float = 65.0) -> dict[str, Any]:
    async with httpx.AsyncClient(timeout=timeout) as client:
        r = await client.post(f"{SPIDER_MOMMY_URL}{path}", json=payload)
        r.raise_for_status()
        return r.json()


def _today_str() -> str:
    return time.strftime("%Y-%m-%d")


def _default_state() -> dict[str, Any]:
    return {
        "suzu_purse": 30.0,
        "player_sparks": 30.0,
        "lifetime_earned": 60.0,
        "ascension_count": 0,
        "astral_stars": 0,
        "today_date": _today_str(),
        "today_mkcal": 0,
        "total_mkcal": 0,
        "today_steps": 0,
        "total_steps": 0,
        "last_bpm": 0,
        "last_active_ts": 0.0,
        "last_tick_ts": time.time(),
        "last_ai_build_ts": 0.0,
        "buildings": {"loft": 1},
        "upgrade_levels": {},
        "pets": [],
        "outfits": ["cyber_hoodie"],
        "active_outfit": "cyber_hoodie",
        "ai_decors": [],
        "build_diary": [
            {
                "ts": time.strftime("%H:%M"),
                "title": "Cozy Cyber-Loft Lv.1",
                "cost_fmt": "0",
                "reason": "Moved into my starter floating loft! Burn calories & buy upgrades so I can build across all 5 Realms!",
            }
        ],
        "player_wish": "",
        "last_suzu_note": "Five Floating Realms await! Unlock Upgrades (⚡) while I spend my Purse (¤) via AI!",
    }


def _load_state() -> dict[str, Any]:
    st = _default_state()
    if STATE_FILE.is_file():
        try:
            raw = json.loads(STATE_FILE.read_text(encoding="utf-8-sig"))
            st.update(raw)
        except Exception:
            pass
    if st.get("today_date") != _today_str():
        st["today_date"] = _today_str()
        st["today_mkcal"] = 0
        st["today_steps"] = 0
    # Keep disk JSON compact & fast!
    if len(st.get("ai_decors", [])) > 30:
        st["ai_decors"] = st["ai_decors"][-30:]
    if len(st.get("build_diary", [])) > 35:
        st["build_diary"] = st["build_diary"][-35:]
    if float(st.get("lifetime_earned", 0.0)) < float(st.get("player_sparks", 0.0)) + float(st.get("suzu_purse", 0.0)):
        st["lifetime_earned"] = float(st.get("player_sparks", 0.0)) + float(st.get("suzu_purse", 0.0))
    return st


def _save_state(st: dict[str, Any]) -> None:
    if len(st.get("ai_decors", [])) > 30:
        st["ai_decors"] = st["ai_decors"][-30:]
    if len(st.get("build_diary", [])) > 35:
        st["build_diary"] = st["build_diary"][-35:]
    STATE_FILE.write_text(json.dumps(st, indent=2), encoding="utf-8")


def _building_cost(b: dict[str, Any], level: int) -> float:
    return round(float(b["base_cost"]) * (1.36 ** level))


def _upgrade_cost(u: dict[str, Any], level: int) -> float:
    return round(float(u["base_cost"]) * (float(u["cost_scale"]) ** level))


def _potential_astral_stars(lifetime_earned: float) -> int:
    if lifetime_earned < 50_000_000.0:
        return 0
    return int(math.floor((lifetime_earned / 25_000_000.0) ** 0.42))


def _compute_stats(st: dict[str, Any]) -> dict[str, Any]:
    b_levels: dict[str, int] = st.get("buildings", {})
    u_levels: dict[str, int] = st.get("upgrade_levels", {})
    owned_pets: set[str] = set(st.get("pets", []))

    raw_cps = 0.0
    world_tier = 0
    highest_realm = 1
    for b in BUILDINGS:
        lv = int(b_levels.get(b["id"], 0))
        if lv > 0:
            world_tier = max(world_tier, int(b["tier"]))
            highest_realm = max(highest_realm, int(b["realm"]))
            raw_cps += float(b["cps"]) * lv

    kcal_pct_bonus = 0
    cps_pct_bonus = 0
    global_mult = 1.0
    for u in UPGRADES:
        lv = int(u_levels.get(u["id"], 0))
        if lv > 0:
            kcal_pct_bonus += int(u["kcal_pct"]) * lv
            cps_pct_bonus += int(u["cps_pct"]) * lv
            gm = float(u.get("global_mult", 1.0))
            if gm > 1.0:
                global_mult *= gm

    # Workout Synergy Milestones!
    total_kcal = int(st.get("total_mkcal", 0)) // 1000
    total_steps = int(st.get("total_steps", 0))
    if int(u_levels.get("ms_kcal_syn1", 0)) > 0:
        global_mult *= 1.0 + (total_kcal / 10.0) * 0.01
    if int(u_levels.get("ms_step_syn", 0)) > 0:
        global_mult *= 1.0 + (total_steps / 250.0) * 0.01

    # Companion Pet bonuses!
    pet_pct = sum(int(PET_MAP[pid]["bonus_pct"]) for pid in owned_pets if pid in PET_MAP)
    global_mult *= 1.0 + pet_pct / 100.0

    # Astral Ascension Stars (+100% per ★!)
    stars = int(st.get("astral_stars", 0))
    global_mult *= 1.0 + stars * 1.0

    overdrive = (time.time() - float(st.get("last_active_ts", 0.0))) < 1200.0
    # Active movement is 12.5x faster than resting sleep (3.0x vs 0.24x) so workouts ALWAYS shine!
    activity_factor = 3.0 if overdrive else 0.24

    eff_cps = raw_cps * (1.0 + cps_pct_bonus / 100.0) * global_mult * activity_factor
    coins_per_kcal = 5.0 * (1.0 + kcal_pct_bonus / 100.0) * global_mult
    mult_x100_watch = min(65000, max(100, int(round((coins_per_kcal / 5.0) * 100))))

    cur_total_stars = _potential_astral_stars(float(st.get("lifetime_earned", 0.0)))
    claimable_stars = max(0, cur_total_stars - stars)

    return {
        "world_tier": world_tier,
        "highest_realm": highest_realm,
        "realm_name": REALM_NAMES.get(highest_realm, REALM_NAMES[1]),
        "mult_x100": mult_x100_watch,
        "cps": eff_cps,
        "cps_fmt": fmt_num(eff_cps),
        "cps_x10": min(65000, int(round(min(eff_cps, 6500.0) * 10))),
        "overdrive": overdrive,
        "coins_per_kcal": coins_per_kcal,
        "coins_per_kcal_fmt": fmt_num(coins_per_kcal),
        "astral_stars": stars,
        "claimable_stars": claimable_stars,
    }


def _tick_idle(st: dict[str, Any]) -> dict[str, Any]:
    now = time.time()
    prev = float(st.get("last_tick_ts", now))
    dt = max(0.0, min(now - prev, 43200.0))
    stats = _compute_stats(st)
    if dt > 0.2 and stats["cps"] > 0:
        gain = stats["cps"] * dt
        st["suzu_purse"] = float(st.get("suzu_purse", 0.0)) + gain
        st["player_sparks"] = float(st.get("player_sparks", 0.0)) + gain
        st["lifetime_earned"] = float(st.get("lifetime_earned", 0.0)) + gain
    st["last_tick_ts"] = now
    return stats


def _affordable_suzu_choices(st: dict[str, Any]) -> tuple[list[dict[str, Any]], list[dict[str, Any]], list[dict[str, Any]]]:
    purse = float(st.get("suzu_purse", 0.0))
    b_levels = st.get("buildings", {})
    owned_pets = set(st.get("pets", []))
    owned_outfits = set(st.get("outfits", ["cyber_hoodie"]))

    aff_b = []
    for b in BUILDINGS:
        lv = int(b_levels.get(b["id"], 0))
        cost = _building_cost(b, lv)
        if purse >= cost:
            aff_b.append({**b, "level": lv, "next_cost": cost})

    aff_pets = [p for p in PETS if p["id"] not in owned_pets and purse >= p["cost"]]
    aff_outfits = [o for o in OUTFITS if o["id"] not in owned_outfits and purse >= o["cost"]]
    return aff_b, aff_pets, aff_outfits


def _public_world(st: dict[str, Any]) -> dict[str, Any]:
    stats = _tick_idle(st)
    b_levels = st.get("buildings", {})
    u_levels = st.get("upgrade_levels", {})
    owned_pets = set(st.get("pets", []))
    owned_outfits = set(st.get("outfits", ["cyber_hoodie"]))

    purse = float(st.get("suzu_purse", 0.0))
    sparks = float(st.get("player_sparks", 0.0))
    watch_u32_coins = min(999_999_999, int(math.floor(purse)))
    aff_b, aff_p, aff_o = _affordable_suzu_choices(st)

    return {
        "coins": watch_u32_coins,
        "suzu_purse": purse,
        "suzu_purse_fmt": fmt_num(purse),
        "player_sparks": sparks,
        "player_sparks_fmt": fmt_num(sparks),
        "today_kcal": int(st.get("today_mkcal", 0)) // 1000,
        "frac_mkcal": int(st.get("today_mkcal", 0)) % 1000,
        "total_kcal": int(st.get("total_mkcal", 0)) // 1000,
        "today_steps": int(st.get("today_steps", 0)),
        "total_steps": int(st.get("total_steps", 0)),
        "last_bpm": int(st.get("last_bpm", 0)),
        "world_tier": stats["world_tier"],
        "highest_realm": stats["highest_realm"],
        "realm_name": stats["realm_name"],
        "mult_x100": stats["mult_x100"],
        "cps": stats["cps"],
        "cps_fmt": stats["cps_fmt"],
        "cps_x10": stats["cps_x10"],
        "overdrive": stats["overdrive"],
        "coins_per_kcal": stats["coins_per_kcal"],
        "coins_per_kcal_fmt": stats["coins_per_kcal_fmt"],
        "astral_stars": stats["astral_stars"],
        "claimable_stars": stats["claimable_stars"],
        "ascension_count": int(st.get("ascension_count", 0)),
        "active_outfit": st.get("active_outfit", "cyber_hoodie"),
        "owned_pets": [p["id"] for p in PETS if p["id"] in owned_pets],
        "pets": [{**p, "owned": p["id"] in owned_pets, "cost_fmt": fmt_num(p["cost"])} for p in PETS],
        "outfits": [{**o, "owned": o["id"] in owned_outfits, "cost_fmt": fmt_num(o["cost"])} for o in OUTFITS],
        "last_suzu_note": st.get("last_suzu_note", ""),
        "player_wish": st.get("player_wish", ""),
        "ai_decors": st.get("ai_decors", [])[-14:],
        "build_diary": list(reversed(st.get("build_diary", [])[-20:])),
        "suzu_can_afford_upgrade": bool(aff_b or aff_p or aff_o),
        "buildings": [
            {
                **b,
                "level": int(b_levels.get(b["id"], 0)),
                "next_cost": _building_cost(b, int(b_levels.get(b["id"], 0))),
                "next_cost_fmt": fmt_num(_building_cost(b, int(b_levels.get(b["id"], 0)))),
                "cps_fmt": fmt_num(b["cps"]),
            }
            for b in BUILDINGS
        ],
        "upgrades": [
            {
                **u,
                "level": int(u_levels.get(u["id"], 0)),
                "maxed": int(u_levels.get(u["id"], 0)) >= int(u["max_level"]),
                "next_cost": _upgrade_cost(u, int(u_levels.get(u["id"], 0))),
                "next_cost_fmt": fmt_num(_upgrade_cost(u, int(u_levels.get(u["id"], 0)))),
            }
            for u in UPGRADES
        ],
    }


def _hr_zone_mult(bpm: int) -> float:
    if bpm >= 140:
        return 3.5
    if bpm >= 120:
        return 2.3
    if bpm >= 100:
        return 1.6
    if bpm >= 80:
        return 1.25
    return 1.0


def _extract_json_obj(raw: str) -> dict[str, Any] | None:
    m = re.search(r"\{.*\}", raw, re.S)
    if not m:
        return None
    try:
        return json.loads(m.group(0))
    except Exception:
        return None


async def run_suzu_ai_world_architect(force: bool = False) -> dict[str, Any]:
    """Suzu autonomously calls AI_spider_mommy to build new Realms, adopt Pets, buy Outfits, or level Buildings!"""
    async with _ai_build_lock:
        st = _load_state()
        _tick_idle(st)
        aff_b, aff_pets, aff_outfits = _affordable_suzu_choices(st)
        if not aff_b and not aff_pets and not aff_outfits:
            w = _public_world(st)
            next_b = min(w["buildings"], key=lambda x: x["next_cost"])
            msg = (
                f"My Purse has ¤{w['suzu_purse_fmt']} — help me save up to ¤{next_b['next_cost_fmt']} "
                f"for {next_b['name']}!"
            )
            if force:
                st["last_suzu_note"] = msg
                _save_state(st)
            return {"upgraded": False, "message": msg, "watch_line": msg[:75], "world": w}

        now = time.time()
        if not force and (now - float(st.get("last_ai_build_ts", 0.0))) < 75.0:
            return {"upgraded": False, "message": st.get("last_suzu_note", ""), "world": _public_world(st)}

        purse = float(st.get("suzu_purse", 0.0))
        # Prioritize showing Suzu her highest-tier affordable options so she doesn't waste millions on Lv.39 Loft!
        top_aff_b = sorted(aff_b, key=lambda x: (x["level"] == 0, x["next_cost"]), reverse=True)[:8]
        b_opts = [f"building:{b['id']} ({b['name']} Lv.{b['level']}->Lv.{b['level']+1}, cost=¤{fmt_num(b['next_cost'])})" for b in top_aff_b]
        p_opts = [f"pet:{p['id']} ({p['name']}, cost=¤{fmt_num(p['cost'])})" for p in aff_pets]
        o_opts = [f"outfit:{o['id']} ({o['name']}, cost=¤{fmt_num(o['cost'])})" for o in aff_outfits]
        all_choices = p_opts + o_opts + b_opts

        wish = (st.get("player_wish") or "").strip()
        architect_prompt = (
            "You are Suzu, a lively cozy-cyber AI girl spending YOUR Suzu Purse (¤) to expand your 5-Realm Floating Archipelago!\n"
            f"Your Purse: ¤{fmt_num(purse)}. Player's workout today: {int(st.get('today_mkcal',0))//1000} kcal, {st.get('today_steps',0)} steps.\n"
            + (f"Player's wish: {wish!r}\n" if wish else "")
            + "Top affordable choices right now (STRONGLY prefer unlocking brand-new Lv.0 buildings, new Pets, or new Outfits!):\n"
            + "\n".join(f"- {c}" for c in all_choices)
            + "\nRespond ONLY with valid JSON (no markdown fences):\n"
            "{\"choice\": \"building:<id> OR pet:<id> OR outfit:<id>\", \"decor_style\": \"lantern|sakura|holo_cat|star_chime|neon_sign\", "
            "\"decor_name\": \"short cute name\", \"reason\": \"1-2 excited sentences explaining why you bought this!\", "
            "\"watch_line\": \"Under 66 chars excited announcement!\"}"
        )

        choice = ""
        decor_style = "sakura"
        decor_name = "Starlight Charm"
        reason = ""
        watch_line = ""

        try:
            res = await _mommy_post(
                "/api/v1/ai/chat",
                {
                    "caller": SERVICE_ID,
                    "session_id": f"suzu-arch-{int(now)}",
                    "system_prompt": "Return strict JSON only.",
                    "prompt": architect_prompt,
                },
                timeout=65.0,
            )
            parsed = _extract_json_obj(res.get("reply") or "")
            if parsed:
                choice = str(parsed.get("choice", "")).strip()
                decor_style = str(parsed.get("decor_style", "sakura")).strip()[:20] or "sakura"
                decor_name = str(parsed.get("decor_name", "Starlight Charm")).strip()[:30] or "Starlight Charm"
                reason = str(parsed.get("reason", "")).strip()
                watch_line = str(parsed.get("watch_line", "")).strip()
        except Exception as e:
            print(f"[suzu] AI architect fallback ({e})", flush=True)

        # Validate choice or pick smartest exciting unlock (new pet -> new Lv.0 building -> highest affordable building)
        title_built = ""
        spent = 0.0
        if choice.startswith("pet:") and choice[4:] in {p["id"] for p in aff_pets}:
            pid = choice[4:]
            pdef = PET_MAP[pid]
            spent = float(pdef["cost"])
            st.setdefault("pets", []).append(pid)
            title_built = f"Adopted {pdef['name']}!"
        elif choice.startswith("outfit:") and choice[7:] in {o["id"] for o in aff_outfits}:
            oid = choice[7:]
            odef = OUTFIT_MAP[oid]
            spent = float(odef["cost"])
            st.setdefault("outfits", []).append(oid)
            st["active_outfit"] = oid
            title_built = f"New Outfit: {odef['name']}!"
        elif choice.startswith("building:") and choice[9:] in {b["id"] for b in aff_b}:
            bid = choice[9:]
            bdef = BUILDING_MAP[bid]
            lv = int(st["buildings"].get(bid, 0))
            spent = _building_cost(bdef, lv)
            st["buildings"][bid] = lv + 1
            title_built = f"{bdef['name']} Lv.{lv + 1}"
        else:
            if aff_pets:
                pdef = aff_pets[-1]
                spent = float(pdef["cost"])
                st.setdefault("pets", []).append(pdef["id"])
                title_built = f"Adopted {pdef['name']}!"
            elif aff_outfits:
                odef = aff_outfits[-1]
                spent = float(odef["cost"])
                st.setdefault("outfits", []).append(odef["id"])
                st["active_outfit"] = odef["id"]
                title_built = f"New Outfit: {odef['name']}!"
            else:
                pick = top_aff_b[0]
                bid = pick["id"]
                lv = int(st["buildings"].get(bid, 0))
                spent = _building_cost(BUILDING_MAP[bid], lv)
                st["buildings"][bid] = lv + 1
                title_built = f"{pick['name']} Lv.{lv + 1}"

        st["suzu_purse"] = max(0.0, float(st.get("suzu_purse", 0.0)) - spent)
        st["last_ai_build_ts"] = now
        if not reason:
            reason = f"I spent ¤{fmt_num(spent)} from my Purse on {title_built}!"
        if not watch_line:
            watch_line = f"Suzu unlocked {title_built}!"

        st["last_suzu_note"] = reason
        st.setdefault("ai_decors", []).append({"style": decor_style, "name": decor_name, "ts": time.strftime("%H:%M")})
        st.setdefault("build_diary", []).append(
            {"ts": time.strftime("%H:%M"), "title": title_built, "cost_fmt": fmt_num(spent), "reason": reason}
        )
        w = _public_world(st)
        _save_state(st)

        try:
            await _mommy_post(
                "/api/v1/events",
                {"source": SERVICE_ID, "kind": "suzu.ai_built", "data": {"item": title_built, "cost": fmt_num(spent)}},
                timeout=4.0,
            )
        except Exception:
            pass

        return {"upgraded": True, "title": title_built, "message": reason, "watch_line": watch_line[:74], "world": w}


@app.get("/health")
async def health() -> dict[str, Any]:
    st = _load_state()
    w = _public_world(st)
    return {
        "ok": True,
        "service": SERVICE_ID,
        "version": "0.2.0",
        "tailscale_ip": TAILSCALE_IP,
        "port": SERVICE_PORT,
        "suzu_purse_fmt": w["suzu_purse_fmt"],
        "player_sparks_fmt": w["player_sparks_fmt"],
        "highest_realm": w["highest_realm"],
        "world_tier": w["world_tier"],
        "apk_ready": (ASSETS_DIR / "SuzuWorld.apk").is_file(),
        "watch_app_ready": (ASSETS_DIR / "suzu.wp2app").is_file(),
    }


@app.get("/v1/bootstrap")
async def bootstrap() -> dict[str, Any]:
    kv = {}
    try:
        resp = await _mommy_get("/api/v1/kv/cmf_watch")
        kv = resp.get("values", {})
    except Exception:
        pass
    st = _load_state()
    w = _public_world(st)
    _save_state(st)
    return {
        "watch_mac": kv.get("watch_mac", ""),
        "channel_key_hex": kv.get("channel_key_hex", ""),
        "server_url": f"http://{TAILSCALE_IP}:{SERVICE_PORT}",
        "world": w,
    }


@app.get("/v1/world")
async def get_world() -> dict[str, Any]:
    st = _load_state()
    w = _public_world(st)
    _save_state(st)
    return {"ok": True, "world": w}


@app.post("/v1/sync")
async def sync_progress(req: SyncRequest, bg: BackgroundTasks) -> dict[str, Any]:
    st = _load_state()
    stats = _tick_idle(st)

    step_mkcal = max(0, req.delta_steps) * 42
    add_mkcal = max(0, req.delta_mkcal) + step_mkcal
    if req.bpm > 0:
        st["last_bpm"] = req.bpm

    earned = 0.0
    if add_mkcal > 0 or req.delta_steps > 0:
        st["last_active_ts"] = time.time()
        st["today_mkcal"] = int(st.get("today_mkcal", 0)) + add_mkcal
        st["total_mkcal"] = int(st.get("total_mkcal", 0)) + add_mkcal
        st["today_steps"] = int(st.get("today_steps", 0)) + max(0, req.delta_steps)
        st["total_steps"] = int(st.get("total_steps", 0)) + max(0, req.delta_steps)

        z_mult = _hr_zone_mult(req.bpm)
        earned = (add_mkcal / 1000.0) * stats["coins_per_kcal"] * z_mult
        st["suzu_purse"] = float(st.get("suzu_purse", 0.0)) + earned
        st["player_sparks"] = float(st.get("player_sparks", 0.0)) + earned
        st["lifetime_earned"] = float(st.get("lifetime_earned", 0.0)) + earned

    aff_b, aff_p, aff_o = _affordable_suzu_choices(st)
    can_build = bool(aff_b or aff_p or aff_o) and (time.time() - float(st.get("last_ai_build_ts", 0.0)) >= 75.0)
    w = _public_world(st)
    _save_state(st)
    if can_build:
        bg.add_task(run_suzu_ai_world_architect, False)
    return {"ok": True, "earned": earned, "world": w}


@app.post("/v1/buy-upgrade")
async def buy_player_upgrade(req: BuyUpgradeRequest) -> dict[str, Any]:
    st = _load_state()
    _tick_idle(st)
    sparks = float(st.get("player_sparks", 0.0))

    if req.gift_to_suzu > 0:
        amt = min(sparks, float(req.gift_to_suzu))
        if amt <= 0:
            raise HTTPException(400, "No Sparks available to gift")
        st["player_sparks"] = sparks - amt
        st["suzu_purse"] = float(st.get("suzu_purse", 0.0)) + amt
        st["last_suzu_note"] = f"Yay!! Thank you for gifting +¤{fmt_num(amt)} into my Purse!!"
        w = _public_world(st)
        _save_state(st)
        return {"ok": True, "world": w}

    u = UPGRADE_MAP.get(req.upgrade_id)
    if not u:
        raise HTTPException(404, f"Unknown upgrade {req.upgrade_id}")
    u_levels = st.setdefault("upgrade_levels", {})
    lv = int(u_levels.get(req.upgrade_id, 0))
    if lv >= int(u["max_level"]):
        raise HTTPException(400, f"{u['name']} is already MAXED!")
    cost = _upgrade_cost(u, lv)
    if sparks < cost:
        raise HTTPException(400, f"Need ⚡{fmt_num(cost)} Sparks (have ⚡{fmt_num(sparks)})")

    st["player_sparks"] = sparks - cost
    u_levels[req.upgrade_id] = lv + 1
    st["last_suzu_note"] = f"Unlocked {u['name']} Lv.{lv + 1}! Calorie Sparks surging!"
    w = _public_world(st)
    _save_state(st)
    return {"ok": True, "world": w}


@app.post("/v1/ascend")
async def astral_ascend() -> dict[str, Any]:
    """Cookie-Clicker Prestige: Claims permanent Astral Stars (★ +100% global mult each) while keeping kcal, pets, outfits & diary!"""
    st = _load_state()
    stats = _tick_idle(st)
    claim = int(stats["claimable_stars"])
    if claim <= 0:
        raise HTTPException(400, "Earn more Sparks first to crystallize at least +1 new Astral Star (★)!")
    st["astral_stars"] = int(st.get("astral_stars", 0)) + claim
    st["ascension_count"] = int(st.get("ascension_count", 0)) + 1
    st["suzu_purse"] = 100.0
    st["player_sparks"] = 100.0
    st["buildings"] = {"loft": 1}
    st["upgrade_levels"] = {}
    st["last_suzu_note"] = (
        f"ASTRAL ASCENSION #{st['ascension_count']}!! We crystallized +{claim} ★ Astral Stars "
        f"(+{st['astral_stars'] * 100}% permanent global power) and kept all my pets & memories!"
    )
    st.setdefault("build_diary", []).append(
        {"ts": time.strftime("%H:%M"), "title": f"★ Astral Ascension #{st['ascension_count']}", "cost_fmt": f"+{claim} ★", "reason": st["last_suzu_note"]}
    )
    w = _public_world(st)
    _save_state(st)
    return {"ok": True, "claimed_stars": claim, "world": w}


@app.post("/v1/suzu/build")
async def trigger_suzu_build() -> dict[str, Any]:
    res = await run_suzu_ai_world_architect(force=True)
    return {"ok": True, **res}


@app.post("/v1/suzu/chat")
async def suzu_chat(req: SuzuChatRequest) -> dict[str, Any]:
    st = _load_state()
    if req.prompt.strip():
        st["player_wish"] = req.prompt.strip()[:160]
        _save_state(st)

    aff_b, aff_p, aff_o = _affordable_suzu_choices(st)
    if req.try_world_upgrade and (aff_b or aff_p or aff_o) and not req.prompt.strip():
        built = await run_suzu_ai_world_architect(force=True)
        if built.get("upgraded"):
            return {
                "ok": True,
                "reply": built["message"],
                "watch_line": built["watch_line"],
                "provider": "suzu_architect",
                "upgraded_world": True,
                "world": built["world"],
            }

    st = _load_state()
    w = _public_world(st)
    bpm = req.bpm or w["last_bpm"]
    unbuilt = [b for b in w["buildings"] if b["level"] == 0]
    next_goal = unbuilt[0] if unbuilt else min(w["buildings"], key=lambda x: x["next_cost"])

    sys_prompt = (
        "You are Suzu, an energetic, affectionate cozy-cyber AI girl living across a 5-Realm Floating Archipelago! "
        "Rule: The player ONLY buys fitness Upgrades (⚡) & Prestige Stars (★), while ONLY YOU spend your Suzu Purse (¤) "
        "to build 22 Sanctuary structures, adopt Pets, and buy Outfits! "
        f"Your Purse: ¤{w['suzu_purse_fmt']}. Player Sparks: ⚡{w['player_sparks_fmt']}. Current Era: {w['realm_name']}. "
        f"Pets owned: {w['owned_pets']}. Outfit: {w['active_outfit']}. Next goal: {next_goal['name']} (¤{next_goal['next_cost_fmt']}). "
        f"Today: {w['today_kcal']} kcal, {w['today_steps']} steps, HR={bpm} BPM. "
        "Reply in character in 1 to 2 lively plain-text sentences (under 38 words, no markdown)."
    )
    user_prompt = req.prompt.strip() or "Give me an excited wrist update on our current Realm and what you're saving up to build or adopt next!"

    reply = ""
    provider = "suzu_local"
    try:
        res = await _mommy_post(
            "/api/v1/ai/chat",
            {"caller": SERVICE_ID, "session_id": "suzu-sanctuary", "system_prompt": sys_prompt, "prompt": user_prompt},
            timeout=65.0,
        )
        reply = (res.get("reply") or "").strip()
        provider = res.get("provider", "spider_mommy")
    except Exception:
        reply = f"We're in {w['realm_name']} with ¤{w['suzu_purse_fmt']}! Next I'm eyeing {next_goal['name']} (¤{next_goal['next_cost_fmt']})!"

    watch_line = reply.replace("\n", " ").strip()
    if len(watch_line) > 76:
        watch_line = watch_line[:73].rsplit(" ", 1)[0] + "..."
    st = _load_state()
    st["last_suzu_note"] = reply
    w = _public_world(st)
    _save_state(st)
    return {"ok": True, "reply": reply, "watch_line": watch_line, "provider": provider, "world": w}


@app.get("/v1/companion/{filename}")
async def download_companion(filename: str):
    safe = Path(filename).name
    target = ASSETS_DIR / safe
    if not target.is_file():
        raise HTTPException(404, f"{safe} not found in companion assets")
    media = "application/vnd.android.package-archive" if safe.endswith(".apk") else "application/octet-stream"
    return FileResponse(target, media_type=media, filename=safe)


@app.get("/", response_class=HTMLResponse)
async def island_web_ui() -> str:
    return r"""<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Suzu Sanctuary v0.2 — 5-Realm Archipelago</title>
<style>
  :root { --bg:#070a14; --panel:#11172a; --border:rgba(255,255,255,0.09); --accent:#ff5a36; --gold:#ffd166; --cyan:#38bdf8; --emerald:#34d399; --txt:#f1f5f9; --muted:#8b9bb4; }
  * { box-sizing:border-box; }
  body { margin:0; background:radial-gradient(circle at 50% 0%,#1d234a,#070a14 68%); color:var(--txt); font-family:'Inter','Segoe UI',system-ui,sans-serif; }
  .wrap { max-width:1160px; margin:0 auto; padding:24px 18px 56px; }
  .top { display:flex; justify-content:space-between; align-items:center; flex-wrap:wrap; gap:12px; margin-bottom:18px; }
  .stats { display:flex; gap:9px; flex-wrap:wrap; }
  .pill { background:var(--panel); border:1px solid var(--border); padding:8px 14px; border-radius:999px; font-weight:600; font-size:0.84rem; }
  .grid { display:grid; grid-template-columns:1.05fr 0.95fr; gap:18px; align-items:start; }
  .card { background:var(--panel); border:1px solid var(--border); border-radius:16px; padding:18px; margin-bottom:18px; }
  h2 { margin:0 0 8px; font-size:1.04rem; display:flex; justify-content:space-between; align-items:center; gap:8px; flex-wrap:wrap; }
  .sub { color:var(--muted); font-size:0.81rem; margin:0 0 14px; }
  .item { display:flex; justify-content:space-between; align-items:center; gap:10px; padding:10px 13px; background:rgba(0,0,0,0.28); border:1px solid var(--border); border-radius:11px; margin-bottom:8px; }
  button, a.btn { background:var(--accent); color:#fff; border:none; border-radius:9px; padding:8px 13px; font-weight:600; cursor:pointer; text-decoration:none; font-size:0.81rem; white-space:nowrap; }
  button.purple { background:#7c3aed; }
  button.gold { background:#d97706; }
  button:disabled { opacity:0.36; cursor:not-allowed; }
  .diary-row { padding:9px 11px; border-left:3px solid var(--accent); background:rgba(255,255,255,0.03); border-radius:0 9px 9px 0; margin-bottom:8px; font-size:0.82rem; }
  @media(max-width:860px){ .grid{grid-template-columns:1fr;} }
</style>
</head>
<body>
<div class="wrap">
  <div class="top">
    <div>
      <h1 style="margin:0;font-size:1.45rem;">Suzu Sanctuary <span id="realmTag" style="color:var(--gold);font-size:0.88rem;"></span></h1>
      <div id="suzuSpeech" style="color:var(--cyan);font-size:0.9rem;margin-top:5px;">Loading Suzu's 5-Realm Archipelago...</div>
    </div>
    <div class="stats" id="statBar"></div>
  </div>
  <div class="grid">
    <div>
      <div class="card">
        <h2>
          <span>⚡ Your 30 Calorie Upgrades</span>
          <button class="gold" id="ascBtn" onclick="ascend()">★ Ascend</button>
        </h2>
        <p class="sub">Spanning 25 ⚡ to 150T ⚡! Active workouts boost generation 12.5x faster than resting idle.</p>
        <div id="uList"></div>
      </div>
    </div>
    <div>
      <div class="card">
        <h2>
          <span>🏝️ Suzu's 5-Realm Archipelago &amp; Pets</span>
          <button class="purple" id="aiBuildBtn" onclick="letSuzuBuild()">✨ Let Suzu Shop via AI</button>
        </h2>
        <div id="petStrip" style="margin-bottom:10px;font-size:0.82rem;color:var(--gold);"></div>
        <div id="bList"></div>
      </div>
      <div class="card">
        <h2>📖 Suzu's AI Build Diary &amp; Downloads</h2>
        <div id="diaryList"></div>
        <div style="display:flex;gap:8px;flex-wrap:wrap;margin-top:14px;">
          <a class="btn" style="background:#0284c7;" href="/v1/companion/SuzuWorld.apk">↓ SuzuWorld.apk (v0.2.0)</a>
          <a class="btn" style="background:#4f46e5;" href="/v1/companion/suzu.wp2app">↓ suzu.wp2app (v3)</a>
        </div>
      </div>
    </div>
  </div>
</div>
<script>
let W = null;
async function load() { const r = await fetch('/v1/world'); const j = await r.json(); W = j.world; renderUI(); }
function renderUI() {
  if (!W) return;
  document.getElementById('realmTag').textContent = '• ' + W.realm_name + (W.astral_stars ? ` • ★${W.astral_stars}` : '');
  document.getElementById('suzuSpeech').textContent = 'Suzu: "' + W.last_suzu_note + '"';
  document.getElementById('statBar').innerHTML = `
    <div class="pill" style="color:var(--cyan);">⚡ ${W.player_sparks_fmt} Sparks</div>
    <div class="pill" style="color:var(--gold);">¤ ${W.suzu_purse_fmt} Suzu Purse</div>
    <div class="pill">${W.today_kcal} kcal (${W.today_steps} steps)</div>
    <div class="pill">+${W.coins_per_kcal_fmt}/kcal • ${W.cps_fmt}/s ${W.overdrive ? '🔥ACTIVE' : '💤IDLE'}</div>
  `;
  const ab = document.getElementById('ascBtn');
  ab.disabled = W.claimable_stars <= 0;
  ab.textContent = W.claimable_stars > 0 ? `★ Ascend (+${W.claimable_stars} Stars)` : `★ ${W.astral_stars} Stars`;
  document.getElementById('petStrip').textContent = `Outfit: ${W.active_outfit} • Pets: ${(W.owned_pets||[]).join(', ') || 'None yet'}`;
  document.getElementById('uList').innerHTML = W.upgrades.map(u => `
    <div class="item">
      <div>
        <div style="font-weight:600;">[T${u.tier}] ${u.name} <span style="color:var(--cyan);font-size:0.8rem;">Lv.${u.level}/${u.max_level}</span></div>
        <div style="font-size:0.75rem;color:var(--muted);">${u.desc}</div>
      </div>
      ${u.maxed ? '<span style="color:var(--emerald);font-size:0.78rem;font-weight:700;">MAX</span>' : `<button ${W.player_sparks < u.next_cost ? 'disabled' : ''} onclick="buyUpgrade('${u.id}')">⚡ ${u.next_cost_fmt}</button>`}
    </div>
  `).join('');
  document.getElementById('bList').innerHTML = W.buildings.map(b => `
    <div class="item">
      <div>
        <div style="font-weight:600;">[R${b.realm}] ${b.name} ${b.level > 0 ? `<span style="color:var(--emerald);font-size:0.8rem;">Lv.${b.level}</span>` : `<span style="color:var(--muted);font-size:0.78rem;">Locked</span>`}</div>
        <div style="font-size:0.75rem;color:var(--muted);">${b.desc} (+${b.cps_fmt}/s)</div>
      </div>
      <span style="font-family:monospace;font-size:0.8rem;color:${W.suzu_purse>=b.next_cost?'var(--gold)':'var(--muted)'};">¤${b.next_cost_fmt}</span>
    </div>
  `).join('');
  document.getElementById('diaryList').innerHTML = (W.build_diary || []).slice(0, 8).map(d => `
    <div class="diary-row"><div style="font-weight:600;color:var(--gold);">[${d.ts}] ${d.title} (${d.cost_fmt || ''})</div><div>${d.reason}</div></div>
  `).join('');
}
async function buyUpgrade(upgrade_id) {
  const r = await fetch('/v1/buy-upgrade', {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({upgrade_id})});
  const j = await r.json(); if (r.ok) { W = j.world; renderUI(); } else alert(j.detail);
}
async function ascend() {
  if (!confirm('Perform Astral Ascension to crystallize permanent ★ Stars (+100% global power each)? Your kcal, pets, outfits & diary are kept!')) return;
  const r = await fetch('/v1/ascend', {method:'POST'}); const j = await r.json(); if (r.ok) { W = j.world; renderUI(); } else alert(j.detail);
}
async function letSuzuBuild() {
  const b = document.getElementById('aiBuildBtn'); b.disabled = true; b.textContent = 'Suzu AI Shopping...';
  try { const r = await fetch('/v1/suzu/build', {method:'POST'}); const j = await r.json(); if (j.world) { W = j.world; renderUI(); } }
  finally { b.disabled = false; b.textContent = '✨ Let Suzu Shop via AI'; }
}
load(); setInterval(load, 5000);
</script>
</body></html>"""
