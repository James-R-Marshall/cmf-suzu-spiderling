"""Suzu Sanctuary Spiderling (`service/app.py` — v0.1.1).

Game Loop:
- Real burned calories (Watch Heart Rate + Phone Steps) earn BOTH:
  1. `suzu_purse` (¤ Suzu Yen) — ONLY Suzu's AI spends this via `AI_spider_mommy` AI calls
     to autonomously choose, build, and upgrade structures & decorations in her world!
  2. `player_sparks` (⚡ Upgrade Sparks) — ONLY the player spends this to unlock Cookie-Clicker
     Upgrades & Multipliers that crank up how much money every calorie earns!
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

# ---------------------------------------------------------------------------
# Suzu's World Structures (ONLY Suzu's AI can build & upgrade these!)
# ---------------------------------------------------------------------------
BUILDINGS: list[dict[str, Any]] = [
    {
        "id": "loft",
        "tier": 0,
        "name": "Cozy Cyber-Loft",
        "base_cost": 40,
        "cps": 0.25,
        "desc": "Suzu's floating apartment with fairy lights, beanbags, holo-plants & lofi vinyls.",
    },
    {
        "id": "ramen",
        "tier": 1,
        "name": "Midnight Ramen Stall",
        "base_cost": 95,
        "cps": 0.7,
        "desc": "Lantern-lit noodle bar serving steaming tonkotsu bowls after big calorie burns.",
    },
    {
        "id": "garden",
        "tier": 2,
        "name": "Neon Bonsai Garden",
        "base_cost": 260,
        "cps": 2.0,
        "desc": "Bioluminescent cyber-sakura trees whose pink petals drift across the sky cliff.",
    },
    {
        "id": "arcade",
        "tier": 3,
        "name": "Retro Pixel Arcade",
        "base_cost": 720,
        "cps": 5.2,
        "desc": "CRT rhythm cabinets, claw machines & neon dance pads in the island plaza.",
    },
    {
        "id": "onsen",
        "tier": 4,
        "name": "Misty Sky Onsen",
        "base_cost": 2100,
        "cps": 13.0,
        "desc": "Cloud-edge mineral hot spring bath with healing steam & bamboo lanterns.",
    },
    {
        "id": "observatory",
        "tier": 5,
        "name": "Starlight Observatory",
        "base_cost": 6400,
        "cps": 32.0,
        "desc": "Brass-and-neon telescope dome charting constellations & orbital comets.",
    },
    {
        "id": "castle",
        "tier": 6,
        "name": "Floating Sky Castle",
        "base_cost": 20000,
        "cps": 85.0,
        "desc": "Towering anti-gravity crystal citadel crowning Suzu's dream sanctuary!",
    },
]

# ---------------------------------------------------------------------------
# Player Cookie-Clicker Upgrades (ONLY the Player buys these to boost money!)
# Mix of Repeatable Gear (max_level > 1) and Milestone Multipliers (max_level == 1)
# ---------------------------------------------------------------------------
UPGRADES: list[dict[str, Any]] = [
    {
        "id": "kinetic_lace",
        "name": "Kinetic Lace-Ups",
        "base_cost": 25,
        "cost_scale": 1.35,
        "max_level": 25,
        "kcal_pct": 18,
        "cps_pct": 5,
        "desc": "Repeatable gear: +18% money per kcal & +5% passive income per level.",
    },
    {
        "id": "pulse_band",
        "name": "Wrist Pulse Amplifier",
        "base_cost": 65,
        "cost_scale": 1.40,
        "max_level": 25,
        "kcal_pct": 32,
        "cps_pct": 10,
        "desc": "Repeatable sensor tune: +32% money per kcal & +10% passive income per level.",
    },
    {
        "id": "step_dynamo",
        "name": "Pocket Step Dynamo",
        "base_cost": 160,
        "cost_scale": 1.42,
        "max_level": 20,
        "kcal_pct": 50,
        "cps_pct": 18,
        "desc": "Repeatable kinetic coil: +50% money per kcal & +18% passive income per level.",
    },
    {
        "id": "electrolyte_drip",
        "name": "Yuzu Electrolyte Mixer",
        "base_cost": 420,
        "cost_scale": 1.45,
        "max_level": 20,
        "kcal_pct": 85,
        "cps_pct": 30,
        "desc": "Repeatable fuel upgrade: +85% money per kcal & +30% passive income per level.",
    },
    {
        "id": "cardio_turbine",
        "name": "Cardio Aura Turbine",
        "base_cost": 1200,
        "cost_scale": 1.48,
        "max_level": 15,
        "kcal_pct": 140,
        "cps_pct": 50,
        "desc": "Repeatable HR harvester: +140% money per kcal & +50% passive income per level.",
    },
    {
        "id": "quantum_furnace",
        "name": "Quantum Metabolic Core",
        "base_cost": 3800,
        "cost_scale": 1.52,
        "max_level": 15,
        "kcal_pct": 260,
        "cps_pct": 90,
        "desc": "Repeatable endgame rig: +260% money per kcal & +90% passive income per level.",
    },
    {
        "id": "ms_zone2",
        "name": "Zone-2 Fat-Burn Mastery",
        "base_cost": 120,
        "cost_scale": 1.0,
        "max_level": 1,
        "kcal_pct": 50,
        "cps_pct": 25,
        "desc": "Milestone unlock: Permanently boosts calorie payout by +50% & island output +25%.",
    },
    {
        "id": "ms_matcha",
        "name": "Matcha Overdrive Engine",
        "base_cost": 550,
        "cost_scale": 1.0,
        "max_level": 1,
        "kcal_pct": 100,
        "cps_pct": 60,
        "desc": "Milestone unlock: +100% calorie payout & +60% island passive income.",
    },
    {
        "id": "ms_frenzy",
        "name": "Frenzy Heartbeat Halo",
        "base_cost": 2400,
        "cost_scale": 1.0,
        "max_level": 1,
        "kcal_pct": 180,
        "cps_pct": 100,
        "desc": "Milestone unlock: +180% calorie payout & +100% island passive income.",
    },
    {
        "id": "ms_antigrav",
        "name": "Sky-Sanctuary Singularity",
        "base_cost": 9000,
        "cost_scale": 1.0,
        "max_level": 1,
        "kcal_pct": 350,
        "cps_pct": 200,
        "desc": "Milestone unlock: +350% calorie payout & +200% island passive income!",
    },
]

BUILDING_MAP = {b["id"]: b for b in BUILDINGS}
UPGRADE_MAP = {u["id"]: u for u in UPGRADES}

_ai_build_lock = asyncio.Lock()

app = FastAPI(title="Suzu Sanctuary Spiderling", version="0.1.1")


class SyncRequest(BaseModel):
    delta_mkcal: int = 0
    delta_steps: int = 0
    bpm: int = 0


class BuyUpgradeRequest(BaseModel):
    upgrade_id: str
    gift_to_suzu: int = 0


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
        "ai_decors": [],
        "build_diary": [
            {
                "ts": time.strftime("%H:%M"),
                "title": "Cozy Cyber-Loft Lv.1",
                "cost": 0,
                "reason": "Moved into my starter floating loft! Burn calories & buy upgrades so I can save up to expand my island!",
            }
        ],
        "player_wish": "",
        "last_suzu_note": "You unlock Upgrades to boost our Spark rate, and I'll spend my Purse via AI to build my dream island!",
    }


def _load_state() -> dict[str, Any]:
    st = _default_state()
    if STATE_FILE.is_file():
        try:
            raw = json.loads(STATE_FILE.read_text(encoding="utf-8-sig"))
            # Migrate v0.1.0 `coins` / `upgrades` cleanly if present
            if "coins" in raw and "suzu_purse" not in raw:
                c = float(raw.get("coins", 30.0))
                raw["suzu_purse"] = max(30.0, c)
                raw["player_sparks"] = max(30.0, c)
            if isinstance(raw.get("upgrades"), list) and "upgrade_levels" not in raw:
                raw["upgrade_levels"] = {}
            st.update(raw)
        except Exception:
            pass
    if st.get("today_date") != _today_str():
        st["today_date"] = _today_str()
        st["today_mkcal"] = 0
        st["today_steps"] = 0
    return st


def _save_state(st: dict[str, Any]) -> None:
    STATE_FILE.write_text(json.dumps(st, indent=2), encoding="utf-8")


def _building_cost(b: dict[str, Any], level: int) -> int:
    return int(round(b["base_cost"] * (1.38 ** level)))


def _upgrade_cost(u: dict[str, Any], level: int) -> int:
    return int(round(u["base_cost"] * (float(u["cost_scale"]) ** level)))


def _compute_stats(st: dict[str, Any]) -> dict[str, Any]:
    b_levels: dict[str, int] = st.get("buildings", {})
    u_levels: dict[str, int] = st.get("upgrade_levels", {})

    raw_cps = 0.0
    world_tier = 0
    for b in BUILDINGS:
        lv = int(b_levels.get(b["id"], 0))
        if lv > 0:
            world_tier = max(world_tier, int(b["tier"]))
            raw_cps += b["cps"] * lv

    kcal_pct_bonus = 0
    cps_pct_bonus = 0
    for u in UPGRADES:
        lv = int(u_levels.get(u["id"], 0))
        if lv > 0:
            kcal_pct_bonus += int(u["kcal_pct"]) * lv
            cps_pct_bonus += int(u["cps_pct"]) * lv

    mult_x100 = 100 + kcal_pct_bonus
    overdrive = (time.time() - float(st.get("last_active_ts", 0.0))) < 900.0
    eff_cps = raw_cps * (1.0 + cps_pct_bonus / 100.0) * (2.5 if overdrive else 1.0)
    return {
        "world_tier": world_tier,
        "mult_x100": mult_x100,
        "cps": round(eff_cps, 2),
        "cps_x10": min(65000, int(round(eff_cps * 10))),
        "overdrive": overdrive,
        "coins_per_kcal": max(1.0, round(5.0 * (mult_x100 / 100.0), 1)),
    }


def _tick_idle(st: dict[str, Any]) -> dict[str, Any]:
    now = time.time()
    prev = float(st.get("last_tick_ts", now))
    dt = max(0.0, min(now - prev, 86400.0))
    stats = _compute_stats(st)
    if dt > 0.2 and stats["cps"] > 0:
        gain = stats["cps"] * dt
        st["suzu_purse"] = float(st.get("suzu_purse", 0.0)) + gain
        st["player_sparks"] = float(st.get("player_sparks", 0.0)) + gain * 0.85
    st["last_tick_ts"] = now
    return stats


def _affordable_buildings(st: dict[str, Any]) -> list[dict[str, Any]]:
    purse = float(st.get("suzu_purse", 0.0))
    b_levels = st.get("buildings", {})
    out = []
    for b in BUILDINGS:
        lv = int(b_levels.get(b["id"], 0))
        cost = _building_cost(b, lv)
        if purse >= cost:
            out.append({**b, "level": lv, "next_cost": cost})
    return out


def _public_world(st: dict[str, Any]) -> dict[str, Any]:
    stats = _tick_idle(st)
    b_levels = st.get("buildings", {})
    u_levels = st.get("upgrade_levels", {})
    suzu_purse_int = int(math.floor(float(st.get("suzu_purse", 0.0))))
    sparks_int = int(math.floor(float(st.get("player_sparks", 0.0))))

    return {
        "coins": suzu_purse_int,  # Watch S1S displays Suzu's Purse
        "suzu_purse": suzu_purse_int,
        "player_sparks": sparks_int,
        "today_kcal": int(st.get("today_mkcal", 0)) // 1000,
        "frac_mkcal": int(st.get("today_mkcal", 0)) % 1000,
        "total_kcal": int(st.get("total_mkcal", 0)) // 1000,
        "today_steps": int(st.get("today_steps", 0)),
        "total_steps": int(st.get("total_steps", 0)),
        "last_bpm": int(st.get("last_bpm", 0)),
        "world_tier": stats["world_tier"],
        "mult_x100": stats["mult_x100"],
        "cps": stats["cps"],
        "cps_x10": stats["cps_x10"],
        "overdrive": stats["overdrive"],
        "coins_per_kcal": stats["coins_per_kcal"],
        "last_suzu_note": st.get("last_suzu_note", ""),
        "player_wish": st.get("player_wish", ""),
        "ai_decors": st.get("ai_decors", [])[-12:],
        "build_diary": list(reversed(st.get("build_diary", [])[-20:])),
        "suzu_can_afford_upgrade": len(_affordable_buildings(st)) > 0,
        "buildings": [
            {
                **b,
                "level": int(b_levels.get(b["id"], 0)),
                "next_cost": _building_cost(b, int(b_levels.get(b["id"], 0))),
            }
            for b in BUILDINGS
        ],
        "upgrades": [
            {
                **u,
                "level": int(u_levels.get(u["id"], 0)),
                "maxed": int(u_levels.get(u["id"], 0)) >= int(u["max_level"]),
                "next_cost": _upgrade_cost(u, int(u_levels.get(u["id"], 0))),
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
    """Suzu autonomously inspects her Purse and calls AI_spider_mommy to upgrade her world!"""
    async with _ai_build_lock:
        st = _load_state()
        _tick_idle(st)
        affordable = _affordable_buildings(st)
        if not affordable:
            w = _public_world(st)
            next_b = min(w["buildings"], key=lambda x: x["next_cost"])
            msg = (
                f"I have ¤{w['suzu_purse']} in my Purse right now — burn a few more calories "
                f"so I reach ¤{next_b['next_cost']} to upgrade {next_b['name']}!"
            )
            if force:
                st["last_suzu_note"] = msg
                _save_state(st)
            return {"upgraded": False, "message": msg, "watch_line": msg[:75], "world": _public_world(st)}

        now = time.time()
        if not force and (now - float(st.get("last_ai_build_ts", 0.0))) < 45.0:
            return {"upgraded": False, "message": st.get("last_suzu_note", ""), "world": _public_world(st)}

        purse = int(st.get("suzu_purse", 0.0))
        b_levels = st.get("buildings", {})
        all_summary = [
            f"- id={b['id']} ({b['name']}): current Lv.{b_levels.get(b['id'], 0)}, next_cost=¤{_building_cost(b, int(b_levels.get(b['id'], 0)))}"
            for b in BUILDINGS
        ]
        aff_ids = [b["id"] for b in affordable]
        wish = (st.get("player_wish") or "").strip()
        hour_str = time.strftime("%I:%M %p")

        architect_prompt = (
            "You are Suzu, a lively cozy-cyber AI girl deciding how to spend YOUR Suzu Purse (¤) "
            "to upgrade your floating sky-island! Only YOU can build or upgrade structures in your world.\n"
            f"Current local time: {hour_str}. Your Purse: ¤{purse}. "
            f"Player's workout today: {int(st.get('today_mkcal', 0))//1000} kcal, {st.get('today_steps', 0)} steps, HR={st.get('last_bpm', 0)} BPM.\n"
            + (f"Player's recent hint/wish to you: {wish!r}\n" if wish else "")
            + "All island buildings:\n" + "\n".join(all_summary) + "\n"
            + f"Affordable building IDs right now: {aff_ids}.\n"
            "Choose ONE affordable building_id from the affordable list to build/upgrade right now (prefer unlocking Lv.0->Lv.1 new buildings when affordable, or upgrading your favorite!). "
            "Also pick one cute bonus micro-decoration style from: [\"lantern\", \"sakura\", \"holo_cat\", \"star_chime\", \"neon_sign\"] with a short name.\n"
            "Respond ONLY with a single valid JSON object (no markdown fences):\n"
            "{\"building_id\": \"...\", \"decor_style\": \"lantern\", \"decor_name\": \"...\", "
            "\"reason\": \"1-2 playful sentences explaining why you built this!\", "
            "\"watch_line\": \"Under 68 chars excited announcement for the smartwatch!\"}"
        )

        chosen_id = ""
        decor_style = "lantern"
        decor_name = "Cyber Lantern"
        reason = ""
        watch_line = ""

        try:
            res = await _mommy_post(
                "/api/v1/ai/chat",
                {
                    "caller": SERVICE_ID,
                    "session_id": f"suzu-architect-{int(now)}",
                    "system_prompt": "Return strict JSON only.",
                    "prompt": architect_prompt,
                },
                timeout=65.0,
            )
            parsed = _extract_json_obj(res.get("reply") or "")
            if parsed:
                cand = str(parsed.get("building_id", "")).strip()
                if cand in aff_ids:
                    chosen_id = cand
                decor_style = str(parsed.get("decor_style", "lantern")).strip()[:20] or "lantern"
                decor_name = str(parsed.get("decor_name", "Glowing Charm")).strip()[:32] or "Glowing Charm"
                reason = str(parsed.get("reason", "")).strip()
                watch_line = str(parsed.get("watch_line", "")).strip()
        except Exception as e:
            print(f"[suzu] AI architect fallback ({e})", flush=True)

        # Smart fallback if model returned non-JSON or timed out: prefer newly affordable unbuilt building!
        if not chosen_id:
            unbuilt_aff = [b for b in affordable if b["level"] == 0]
            pick = unbuilt_aff[-1] if unbuilt_aff else affordable[-1]
            chosen_id = pick["id"]
            reason = f"I saved up ¤{pick['next_cost']} from your calories and decided to build {pick['name']} Lv.{pick['level'] + 1}!"
            watch_line = f"I built {pick['name']} Lv.{pick['level'] + 1}!!"

        b_def = BUILDING_MAP[chosen_id]
        cur_lv = int(st["buildings"].get(chosen_id, 0))
        cost = _building_cost(b_def, cur_lv)
        if float(st.get("suzu_purse", 0.0)) < cost:
            return {"upgraded": False, "message": "Not enough Purse", "world": _public_world(st)}

        st["suzu_purse"] = float(st["suzu_purse"]) - cost
        new_lv = cur_lv + 1
        st["buildings"][chosen_id] = new_lv
        st["last_ai_build_ts"] = now
        if not reason:
            reason = f"I spent ¤{cost} to upgrade {b_def['name']} to Lv.{new_lv}!"
        if not watch_line:
            watch_line = f"Suzu built {b_def['name']} Lv.{new_lv}!"

        st["last_suzu_note"] = reason
        st.setdefault("ai_decors", []).append(
            {"style": decor_style, "name": decor_name, "building": chosen_id, "ts": time.strftime("%H:%M")}
        )
        st.setdefault("build_diary", []).append(
            {
                "ts": time.strftime("%H:%M"),
                "title": f"{b_def['name']} Lv.{new_lv} (+ {decor_name})",
                "cost": cost,
                "reason": reason,
            }
        )
        w = _public_world(st)
        _save_state(st)

        try:
            await _mommy_post(
                "/api/v1/events",
                {
                    "source": SERVICE_ID,
                    "kind": "suzu.ai_upgraded_world",
                    "data": {"building": f"{b_def['name']} Lv.{new_lv}", "cost": cost, "decor": decor_name},
                },
                timeout=4.0,
            )
        except Exception:
            pass

        return {
            "upgraded": True,
            "building_id": chosen_id,
            "new_level": new_lv,
            "cost": cost,
            "message": reason,
            "watch_line": watch_line[:75],
            "world": w,
        }


@app.get("/health")
async def health() -> dict[str, Any]:
    st = _load_state()
    w = _public_world(st)
    return {
        "ok": True,
        "service": SERVICE_ID,
        "version": "0.1.1",
        "tailscale_ip": TAILSCALE_IP,
        "port": SERVICE_PORT,
        "suzu_purse": w["suzu_purse"],
        "player_sparks": w["player_sparks"],
        "today_kcal": w["today_kcal"],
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
        earned = (add_mkcal / 1000.0) * 5.0 * (stats["mult_x100"] / 100.0) * z_mult
        st["suzu_purse"] = float(st.get("suzu_purse", 0.0)) + earned
        st["player_sparks"] = float(st.get("player_sparks", 0.0)) + earned

    can_build = len(_affordable_buildings(st)) > 0 and (
        time.time() - float(st.get("last_ai_build_ts", 0.0)) >= 45.0
    )
    w = _public_world(st)
    _save_state(st)

    # Automatically dispatch Suzu's AI Architect in the background when she has saved enough!
    if can_build:
        bg.add_task(run_suzu_ai_world_architect, False)

    return {"ok": True, "earned": round(earned, 2), "world": w}


@app.post("/v1/buy-upgrade")
async def buy_player_upgrade(req: BuyUpgradeRequest) -> dict[str, Any]:
    """Player ONLY buys Upgrades (or tips Sparks to Suzu's Purse). Buildings are strictly Suzu-AI-only!"""
    st = _load_state()
    _tick_idle(st)
    sparks = float(st.get("player_sparks", 0.0))

    if req.gift_to_suzu > 0:
        amt = min(int(sparks), int(req.gift_to_suzu))
        if amt <= 0:
            raise HTTPException(400, "No Sparks available to gift")
        st["player_sparks"] = sparks - amt
        st["suzu_purse"] = float(st.get("suzu_purse", 0.0)) + amt
        st["last_suzu_note"] = f"Aww thank you for the +¤{amt} allowance!! Let me think about what to build next!"
        w = _public_world(st)
        _save_state(st)
        return {"ok": True, "world": w}

    u = UPGRADE_MAP.get(req.upgrade_id)
    if not u:
        raise HTTPException(404, f"Unknown upgrade {req.upgrade_id}")
    u_levels = st.setdefault("upgrade_levels", {})
    lv = int(u_levels.get(req.upgrade_id, 0))
    if lv >= int(u["max_level"]):
        raise HTTPException(400, f"{u['name']} is already maxed out!")
    cost = _upgrade_cost(u, lv)
    if sparks < cost:
        raise HTTPException(400, f"Need ⚡{cost} Upgrade Sparks (have ⚡{int(sparks)})")

    st["player_sparks"] = sparks - cost
    u_levels[req.upgrade_id] = lv + 1
    st["last_suzu_note"] = f"Nice!! Your {u['name']} Lv.{lv + 1} boosted our calorie earnings!"
    w = _public_world(st)
    _save_state(st)
    return {"ok": True, "world": w}


@app.post("/v1/buy")
async def legacy_buy_guard(body: dict[str, Any]) -> dict[str, Any]:
    """Backwards-compatible route: blocks manual building purchases & routes upgrades cleanly."""
    if body.get("kind") == "building":
        raise HTTPException(403, "Only Suzu can build & upgrade her world via AI calls! Buy Upgrades instead.")
    uid = str(body.get("id", ""))
    return await buy_player_upgrade(BuyUpgradeRequest(upgrade_id=uid))


@app.post("/v1/suzu/build")
async def trigger_suzu_build() -> dict[str, Any]:
    """Explicitly asks Suzu's AI to evaluate her Purse and upgrade her world right now!"""
    res = await run_suzu_ai_world_architect(force=True)
    return {"ok": True, **res}


@app.post("/v1/suzu/chat")
async def suzu_chat(req: SuzuChatRequest) -> dict[str, Any]:
    st = _load_state()
    if req.prompt.strip():
        st["player_wish"] = req.prompt.strip()[:160]
        _save_state(st)

    # If Suzu can afford a world upgrade during a watch/phone check-in, let her upgrade her world via AI right now!
    if req.try_world_upgrade and len(_affordable_buildings(st)) > 0 and not req.prompt.strip():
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
    built_names = [f"{b['name']} Lv.{b['level']}" for b in w["buildings"] if b["level"] > 0]
    next_goal = min(w["buildings"], key=lambda x: x["next_cost"])

    sys_prompt = (
        "You are Suzu, an energetic, affectionate cozy-cyber AI girl living on a floating sky-island! "
        "Important game rule: The user ONLY buys fitness Upgrades (⚡) to multiply money per calorie, "
        "while ONLY YOU (Suzu) spend your Suzu Purse (¤) to build and upgrade your island! "
        f"Your Purse: ¤{w['suzu_purse']}. User's Upgrade Sparks: ⚡{w['player_sparks']}. "
        f"Today: {w['today_kcal']} kcal ({w['today_steps']} steps), HR={bpm} BPM, rate=+{w['coins_per_kcal']} ¤/kcal. "
        f"Your island so far: [{', '.join(built_names)}]. Cheapest next upgrade you're eyeing: {next_goal['name']} (¤{next_goal['next_cost']}). "
        "Reply in character in 1 to 2 playful plain-text sentences (under 38 words, no markdown). If the user suggested what to build next, react excitedly and promise to save your Purse for it!"
    )
    user_prompt = req.prompt.strip() or (
        "Give me a quick wrist check-in! Tell me what you're saving your Suzu Purse to build next on your island."
    )

    reply = ""
    provider = "suzu_local"
    try:
        res = await _mommy_post(
            "/api/v1/ai/chat",
            {
                "caller": SERVICE_ID,
                "session_id": "suzu-sanctuary",
                "system_prompt": sys_prompt,
                "prompt": user_prompt,
            },
            timeout=65.0,
        )
        reply = (res.get("reply") or "").strip()
        provider = res.get("provider", "spider_mommy")
    except Exception:
        reply = (
            f"I've got ¤{w['suzu_purse']} in my Purse from your {w['today_kcal']} kcal! "
            f"Once I hit ¤{next_goal['next_cost']}, I'm upgrading {next_goal['name']}!"
        )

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
<title>Suzu Sanctuary — AI World Builder & Calorie Clicker</title>
<style>
  :root { --bg:#080b14; --panel:#121829; --border:rgba(255,255,255,0.09); --accent:#ff5a36; --gold:#ffd166; --cyan:#38bdf8; --emerald:#34d399; --txt:#f1f5f9; --muted:#8b9bb4; }
  * { box-sizing:border-box; }
  body { margin:0; background:radial-gradient(circle at 50% 0%,#1a1f3d,#080b14 65%); color:var(--txt); font-family:'Inter','Segoe UI',system-ui,sans-serif; }
  .wrap { max-width:1120px; margin:0 auto; padding:24px 18px 56px; }
  .top { display:flex; justify-content:space-between; align-items:center; flex-wrap:wrap; gap:12px; margin-bottom:18px; }
  .stats { display:flex; gap:10px; flex-wrap:wrap; }
  .pill { background:var(--panel); border:1px solid var(--border); padding:8px 14px; border-radius:999px; font-weight:600; font-size:0.86rem; }
  canvas { width:100%; height:310px; background:linear-gradient(180deg,#0d1328,#1c2547); border:1px solid var(--border); border-radius:18px; display:block; margin-bottom:18px; }
  .grid { display:grid; grid-template-columns:1.08fr 0.92fr; gap:18px; align-items:start; }
  .card { background:var(--panel); border:1px solid var(--border); border-radius:16px; padding:18px; margin-bottom:18px; }
  h2 { margin:0 0 8px; font-size:1.04rem; display:flex; justify-content:space-between; align-items:center; gap:8px; }
  .sub { color:var(--muted); font-size:0.81rem; margin:0 0 14px; }
  .item { display:flex; justify-content:space-between; align-items:center; gap:10px; padding:11px 13px; background:rgba(0,0,0,0.28); border:1px solid var(--border); border-radius:11px; margin-bottom:9px; }
  button, a.btn { background:var(--accent); color:#fff; border:none; border-radius:9px; padding:8px 13px; font-weight:600; cursor:pointer; text-decoration:none; font-size:0.82rem; white-space:nowrap; }
  button.purple { background:#7c3aed; }
  button.sky { background:#0284c7; }
  button:disabled { opacity:0.38; cursor:not-allowed; }
  input { width:100%; background:#090d18; color:#fff; border:1px solid var(--border); border-radius:9px; padding:9px 12px; }
  .diary-row { padding:9px 11px; border-left:3px solid var(--accent); background:rgba(255,255,255,0.03); border-radius:0 9px 9px 0; margin-bottom:8px; font-size:0.82rem; }
  @media(max-width:860px){ .grid{grid-template-columns:1fr;} }
</style>
</head>
<body>
<div class="wrap">
  <div class="top">
    <div>
      <h1 style="margin:0;font-size:1.45rem;">Suzu Sanctuary <span style="color:var(--accent);font-size:0.88rem;">AI World Builder</span></h1>
      <div id="suzuSpeech" style="color:var(--cyan);font-size:0.9rem;margin-top:5px;">Loading Suzu's world...</div>
    </div>
    <div class="stats" id="statBar"></div>
  </div>

  <canvas id="islandCanvas" width="1060" height="310"></canvas>

  <div class="grid">
    <!-- Left: Player Upgrades ONLY -->
    <div>
      <div class="card">
        <h2>
          <span>⚡ Your Calorie Upgrades</span>
          <button class="sky" onclick="giftSuzu()">Gift ⚡25 → ¤25 to Suzu</button>
        </h2>
        <p class="sub">You only buy Upgrades! Every upgrade multiplies how fast burned calories fill both ⚡ Your Sparks and ¤ Suzu's Purse.</p>
        <div id="uList"></div>
      </div>
    </div>

    <!-- Right: Suzu's Autonomous AI World + Diary -->
    <div>
      <div class="card">
        <h2>
          <span>🏝️ Suzu's World (AI-Managed)</span>
          <button class="purple" id="aiBuildBtn" onclick="letSuzuBuild()">✨ Let Suzu Upgrade World (AI)</button>
        </h2>
        <p class="sub">Only Suzu can build &amp; upgrade her island via AI calls when her Purse (¤) has enough savings!</p>
        <div id="bList"></div>
      </div>

      <div class="card">
        <h2>📖 Suzu's AI Build Diary &amp; Chat</h2>
        <div style="display:flex;gap:8px;margin-bottom:12px;">
          <input id="chatIn" placeholder="Hint what Suzu should save for, or ask for a workout quest..." onkeydown="if(event.key==='Enter')askSuzu()">
          <button onclick="askSuzu()">Tell Suzu</button>
        </div>
        <div id="diaryList"></div>
        <div style="display:flex;gap:8px;flex-wrap:wrap;margin-top:14px;">
          <a class="btn" style="background:#0284c7;" href="/v1/companion/SuzuWorld.apk">↓ SuzuWorld.apk (v0.1.1)</a>
          <a class="btn" style="background:#4f46e5;" href="/v1/companion/suzu.wp2app">↓ suzu.wp2app (v2)</a>
        </div>
      </div>
    </div>
  </div>
</div>
<script>
let W = null, tick = 0;
async function load() {
  const r = await fetch('/v1/world'); const j = await r.json(); W = j.world; renderUI();
}
function renderUI() {
  if (!W) return;
  document.getElementById('suzuSpeech').textContent = 'Suzu: "' + W.last_suzu_note + '"';
  document.getElementById('statBar').innerHTML = `
    <div class="pill" style="color:var(--cyan);">⚡ ${W.player_sparks} Your Sparks</div>
    <div class="pill" style="color:var(--gold);">¤ ${W.suzu_purse} Suzu's Purse</div>
    <div class="pill">${W.today_kcal} kcal (${W.today_steps} steps)</div>
    <div class="pill">+${W.coins_per_kcal}/kcal • ${W.cps}/s ${W.overdrive ? '🔥2.5x' : ''}</div>
  `;
  document.getElementById('uList').innerHTML = W.upgrades.map(u => `
    <div class="item">
      <div>
        <div style="font-weight:600;">${u.name} <span style="color:var(--cyan);font-size:0.8rem;">Lv.${u.level}/${u.max_level}</span></div>
        <div style="font-size:0.76rem;color:var(--muted);">${u.desc}</div>
      </div>
      ${u.maxed ? '<span style="color:var(--emerald);font-size:0.8rem;font-weight:700;">MAXED</span>' : `<button ${W.player_sparks < u.next_cost ? 'disabled' : ''} onclick="buyUpgrade('${u.id}')">⚡ ${u.next_cost}</button>`}
    </div>
  `).join('');
  document.getElementById('bList').innerHTML = W.buildings.map(b => `
    <div class="item">
      <div>
        <div style="font-weight:600;">${b.name} ${b.level > 0 ? `<span style="color:var(--emerald);font-size:0.8rem;">Built • Lv.${b.level}</span>` : `<span style="color:var(--muted);font-size:0.78rem;">Unbuilt</span>`}</div>
        <div style="font-size:0.76rem;color:var(--muted);">${b.desc}</div>
      </div>
      <span style="font-family:monospace;font-size:0.8rem;color:${W.suzu_purse>=b.next_cost?'var(--gold)':'var(--muted)'};">Suzu next: ¤${b.next_cost}</span>
    </div>
  `).join('');
  document.getElementById('diaryList').innerHTML = (W.build_diary || []).slice(0, 6).map(d => `
    <div class="diary-row">
      <div style="font-weight:600;color:var(--gold);">[${d.ts}] ${d.title} ${d.cost ? `(¤${d.cost})` : ''}</div>
      <div style="color:#cbd5e1;margin-top:2px;">${d.reason}</div>
    </div>
  `).join('');
}
async function buyUpgrade(upgrade_id) {
  const r = await fetch('/v1/buy-upgrade', {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({upgrade_id})});
  const j = await r.json(); if (r.ok) { W = j.world; renderUI(); } else alert(j.detail);
}
async function giftSuzu() {
  const r = await fetch('/v1/buy-upgrade', {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({upgrade_id:'', gift_to_suzu:25})});
  const j = await r.json(); if (r.ok) { W = j.world; renderUI(); } else alert(j.detail);
}
async function letSuzuBuild() {
  const btn = document.getElementById('aiBuildBtn'); btn.disabled = true; btn.textContent = 'Suzu AI Choosing...';
  try {
    const r = await fetch('/v1/suzu/build', {method:'POST'}); const j = await r.json();
    if (j.world) { W = j.world; renderUI(); }
  } finally { btn.disabled = false; btn.textContent = '✨ Let Suzu Upgrade World (AI)'; }
}
async function askSuzu() {
  const inp = document.getElementById('chatIn'); const prompt = inp.value; inp.value = '';
  document.getElementById('suzuSpeech').textContent = 'Suzu is thinking...';
  const r = await fetch('/v1/suzu/chat', {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({prompt})});
  const j = await r.json(); if (j.world) { W = j.world; renderUI(); }
}
const cv = document.getElementById('islandCanvas'), cx = cv.getContext('2d');
function draw() {
  tick++; cx.clearRect(0,0,1060,310);
  cx.fillStyle = '#7dd3fc';
  for(let i=0;i<24;i++){ cx.fillRect((i*137)%1040, 18+((i*59)%135), (i+tick)%20<14?2:1, 2); }
  const by = Math.sin(tick*0.05)*4;
  cx.fillStyle = '#0e7490'; cx.beginPath(); cx.ellipse(530, 256+by, 240, 28, 0, 0, Math.PI*2); cx.fill();
  cx.fillStyle = '#1e293b'; cx.beginPath(); cx.ellipse(530, 240+by, 345, 34, 0, 0, Math.PI*2); cx.fill();
  cx.fillStyle = '#10b981'; cx.beginPath(); cx.ellipse(530, 228+by, 360, 22, 0, 0, Math.PI*2); cx.fill();
  const lv = id => W ? (W.buildings.find(x=>x.id===id)?.level || 0) : 0;
  if (lv('castle')>0) { cx.fillStyle='#4338ca'; cx.fillRect(495, 86+by, 70, 130); cx.fillStyle='#fbbf24'; cx.fillRect(524, 62+by, 12, 26); }
  if (lv('loft')>0) { cx.fillStyle='#334155'; cx.fillRect(460, 176+by, 64, 48); cx.fillStyle='#38bdf8'; cx.fillRect(472, 188+by, 18, 16); }
  if (lv('ramen')>0) { cx.fillStyle='#92400e'; cx.fillRect(290, 182+by, 58, 42); cx.fillStyle='#ef4444'; cx.fillRect(284, 174+by, 70, 12); cx.fillStyle='#fde047'; cx.beginPath(); cx.arc(319, 198+by, 7, 0, 7); cx.fill(); }
  if (lv('garden')>0) { cx.fillStyle='#78350f'; cx.fillRect(705, 190+by, 12, 34); cx.fillStyle='#f472b6'; cx.beginPath(); cx.arc(711, 178+by, 24, 0, 7); cx.fill(); }
  if (lv('arcade')>0) { cx.fillStyle='#312e81'; cx.fillRect(375, 172+by, 44, 52); cx.fillStyle=tick%20<10?'#22d3ee':'#34d399'; cx.fillRect(383, 182+by, 28, 18); }
  if (lv('onsen')>0) { cx.fillStyle='#38bdf8'; cx.beginPath(); cx.ellipse(635, 222+by, 38, 10, 0, 0, 7); cx.fill(); }
  if (lv('observatory')>0) { cx.fillStyle='#94a3b8'; cx.beginPath(); cx.arc(235, 212+by, 26, Math.PI, 0); cx.fill(); cx.fillStyle='#fbbf24'; cx.fillRect(245, 186+by, 22, 5); }
  const sx = 530 + Math.sin(tick*0.03)*75;
  cx.fillStyle='#ff5a36'; cx.fillRect(sx-10, 180+by, 6, 7); cx.fillRect(sx+4, 180+by, 6, 7);
  cx.fillStyle='#f8fafc'; cx.fillRect(sx-9, 202+by, 18, 18);
  cx.fillStyle='#ffecdc'; cx.beginPath(); cx.arc(sx, 193+by, 10, 0, 7); cx.fill();
  requestAnimationFrame(draw);
}
load(); setInterval(load, 5000); draw();
</script>
</body></html>"""
