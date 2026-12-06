"""Suzu Sanctuary Spiderling (`service/app.py`).

Cozy Cyber-Sanctuary calorie-burning Cookie Clicker & AI companion service
supervised by `AI_spider_mommy`. Delegates all AI reasoning and CMF Watch Vault
secrets to `SPIDER_MOMMY_URL`.
"""
from __future__ import annotations

import json
import math
import os
import time
from pathlib import Path
from typing import Any

import httpx
from fastapi import FastAPI, HTTPException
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

BUILDINGS: list[dict[str, Any]] = [
    {
        "id": "loft",
        "tier": 0,
        "name": "Cozy Cyber-Loft",
        "base_cost": 35,
        "cps": 0.2,
        "kcal_bonus_pct": 8,
        "desc": "Suzu's starter floating pad with holo-plants, warm fairy lights & lofi beats.",
    },
    {
        "id": "ramen",
        "tier": 1,
        "name": "Midnight Ramen Stall",
        "base_cost": 90,
        "cps": 0.6,
        "kcal_bonus_pct": 15,
        "desc": "Lantern-lit noodle bar serving steaming tonkotsu broth after big calorie burns.",
    },
    {
        "id": "garden",
        "tier": 2,
        "name": "Neon Bonsai Garden",
        "base_cost": 260,
        "cps": 1.8,
        "kcal_bonus_pct": 22,
        "desc": "Glowing cyber-sakura trees whose petals drift across the floating cliff.",
    },
    {
        "id": "arcade",
        "tier": 3,
        "name": "Retro Pixel Arcade",
        "base_cost": 750,
        "cps": 4.5,
        "kcal_bonus_pct": 30,
        "desc": "CRT rhythm cabinets & dance pads where Suzu practices high-score combos.",
    },
    {
        "id": "onsen",
        "tier": 4,
        "name": "Misty Sky Onsen",
        "base_cost": 2200,
        "cps": 11.0,
        "kcal_bonus_pct": 42,
        "desc": "Mineral hot-spring bath perched on the cloud edge for post-cardio recovery.",
    },
    {
        "id": "observatory",
        "tier": 5,
        "name": "Starlight Observatory",
        "base_cost": 6800,
        "cps": 28.0,
        "kcal_bonus_pct": 60,
        "desc": "Brass-and-neon dome charting constellations and tailnet satellites.",
    },
    {
        "id": "castle",
        "tier": 6,
        "name": "Floating Sky Castle",
        "base_cost": 22000,
        "cps": 75.0,
        "kcal_bonus_pct": 110,
        "desc": "Anti-gravity crystal citadel crowning Suzu's completed sanctuary!",
    },
]

UPGRADES: list[dict[str, Any]] = [
    {
        "id": "sneakers_1",
        "name": "Kinetic Sneakers",
        "cost": 60,
        "kcal_pct": 30,
        "cps_mult": 1.0,
        "desc": "+30% Suzu Sparks earned from every real calorie burned.",
    },
    {
        "id": "sweatband",
        "name": "Neon Pulse Headband",
        "cost": 180,
        "kcal_pct": 45,
        "cps_mult": 1.0,
        "desc": "+45% Suzu Sparks per kcal & brighter Heart-Rate aura.",
    },
    {
        "id": "pedometer",
        "name": "Step-Sync Dynamo",
        "cost": 420,
        "kcal_pct": 50,
        "cps_mult": 1.15,
        "desc": "+50% Sparks per kcal and +15% faster passive island income.",
    },
    {
        "id": "matcha_core",
        "name": "Matcha Turbo Reactor",
        "cost": 1100,
        "kcal_pct": 75,
        "cps_mult": 1.5,
        "desc": "1.5x passive island income & +75% Sparks per kcal.",
    },
    {
        "id": "cardio_halo",
        "name": "Frenzy Flame Halo",
        "cost": 3200,
        "kcal_pct": 120,
        "cps_mult": 1.25,
        "desc": "+120% Sparks per kcal & +25% island output.",
    },
    {
        "id": "sky_engine",
        "name": "Anti-Gravity Core",
        "cost": 9500,
        "kcal_pct": 200,
        "cps_mult": 2.0,
        "desc": "Doubles passive sanctuary output & +200% Sparks per kcal!",
    },
]

BUILDING_MAP = {b["id"]: b for b in BUILDINGS}
UPGRADE_MAP = {u["id"]: u for u in UPGRADES}

app = FastAPI(title="Suzu Sanctuary Spiderling", version="0.1.0")


class SyncRequest(BaseModel):
    delta_mkcal: int = 0
    delta_steps: int = 0
    bpm: int = 0
    client_coins_floor: int = 0


class BuyRequest(BaseModel):
    kind: str  # "building" or "upgrade"
    id: str


class SuzuChatRequest(BaseModel):
    prompt: str = ""
    bpm: int = 0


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
        "coins": 25.0,
        "today_date": _today_str(),
        "today_mkcal": 0,
        "total_mkcal": 0,
        "today_steps": 0,
        "total_steps": 0,
        "last_bpm": 0,
        "last_active_ts": 0.0,
        "last_tick_ts": time.time(),
        "buildings": {"loft": 1},
        "upgrades": [],
        "last_suzu_note": "Burn calories or walk around to help me build my floating cyber-island!",
    }


def _load_state() -> dict[str, Any]:
    st = _default_state()
    if STATE_FILE.is_file():
        try:
            st.update(json.loads(STATE_FILE.read_text(encoding="utf-8-sig")))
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


def _compute_stats(st: dict[str, Any]) -> dict[str, Any]:
    b_levels: dict[str, int] = st.get("buildings", {})
    owned_ups: set[str] = set(st.get("upgrades", []))

    kcal_pct_bonus = 0
    raw_cps = 0.0
    world_tier = 0
    for b in BUILDINGS:
        lv = int(b_levels.get(b["id"], 0))
        if lv > 0:
            world_tier = max(world_tier, int(b["tier"]))
            raw_cps += b["cps"] * lv
            kcal_pct_bonus += b["kcal_bonus_pct"] * lv

    cps_mult = 1.0
    for uid in owned_ups:
        u = UPGRADE_MAP.get(uid)
        if u:
            kcal_pct_bonus += int(u["kcal_pct"])
            cps_mult *= float(u["cps_mult"])

    mult_x100 = 100 + kcal_pct_bonus
    overdrive = (time.time() - float(st.get("last_active_ts", 0.0))) < 900.0
    eff_cps = raw_cps * cps_mult * (2.5 if overdrive else 1.0)
    return {
        "world_tier": world_tier,
        "mult_x100": mult_x100,
        "cps": round(eff_cps, 2),
        "cps_x10": min(65000, int(round(eff_cps * 10))),
        "overdrive": overdrive,
        "coins_per_kcal": max(1, round(5.0 * (mult_x100 / 100.0), 1)),
    }


def _tick_idle(st: dict[str, Any]) -> dict[str, Any]:
    now = time.time()
    prev = float(st.get("last_tick_ts", now))
    dt = max(0.0, min(now - prev, 86400.0))
    stats = _compute_stats(st)
    if dt > 0.2 and stats["cps"] > 0:
        st["coins"] = float(st.get("coins", 0.0)) + stats["cps"] * dt
    st["last_tick_ts"] = now
    return stats


def _public_world(st: dict[str, Any]) -> dict[str, Any]:
    stats = _tick_idle(st)
    b_levels = st.get("buildings", {})
    owned_ups = set(st.get("upgrades", []))
    return {
        "coins": int(math.floor(float(st.get("coins", 0.0)))),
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
                "owned": u["id"] in owned_ups,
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


@app.get("/health")
async def health() -> dict[str, Any]:
    st = _load_state()
    w = _public_world(st)
    return {
        "ok": True,
        "service": SERVICE_ID,
        "version": "0.1.0",
        "tailscale_ip": TAILSCALE_IP,
        "port": SERVICE_PORT,
        "coins": w["coins"],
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
async def sync_progress(req: SyncRequest) -> dict[str, Any]:
    st = _load_state()
    stats = _tick_idle(st)

    # Convert walking steps (~42 mkcal per step = ~42 kcal per 1,000 steps) + direct watch HR mkcal
    step_mkcal = max(0, req.delta_steps) * 42
    add_mkcal = max(0, req.delta_mkcal) + step_mkcal

    if req.bpm > 0:
        st["last_bpm"] = req.bpm

    earned = 0.0
    if add_mkcal > 0 or req.delta_steps > 0:
        st["last_active_ts"] = time.time()
        prev_whole = int(st.get("today_mkcal", 0)) // 1000
        st["today_mkcal"] = int(st.get("today_mkcal", 0)) + add_mkcal
        st["total_mkcal"] = int(st.get("total_mkcal", 0)) + add_mkcal
        st["today_steps"] = int(st.get("today_steps", 0)) + max(0, req.delta_steps)
        st["total_steps"] = int(st.get("total_steps", 0)) + max(0, req.delta_steps)
        new_whole = int(st["today_mkcal"]) // 1000

        z_mult = _hr_zone_mult(req.bpm)
        earned = (add_mkcal / 1000.0) * 5.0 * (stats["mult_x100"] / 100.0) * z_mult
        st["coins"] = float(st.get("coins", 0.0)) + earned

        if new_whole > prev_whole and (new_whole % 10 == 0):
            try:
                await _mommy_post(
                    "/api/v1/events",
                    {
                        "source": SERVICE_ID,
                        "kind": "suzu.calorie_milestone",
                        "data": {"today_kcal": new_whole, "coins": int(st["coins"]), "bpm": req.bpm},
                    },
                    timeout=4.0,
                )
            except Exception:
                pass

    if req.client_coins_floor > st["coins"] and add_mkcal == 0:
        # Never wipe offline coins earned before initial sync unless spending occurred
        pass

    w = _public_world(st)
    _save_state(st)
    return {"ok": True, "earned_coins": round(earned, 2), "world": w}


@app.post("/v1/buy")
async def buy_item(req: BuyRequest) -> dict[str, Any]:
    st = _load_state()
    _tick_idle(st)
    coins = float(st.get("coins", 0.0))

    if req.kind == "building":
        b = BUILDING_MAP.get(req.id)
        if not b:
            raise HTTPException(404, f"Unknown building {req.id}")
        lv = int(st["buildings"].get(req.id, 0))
        cost = _building_cost(b, lv)
        if coins < cost:
            raise HTTPException(400, f"Need {cost} Sparks (have {int(coins)})")
        st["coins"] = coins - cost
        st["buildings"][req.id] = lv + 1
        st["last_suzu_note"] = f"Yay!! We upgraded {b['name']} to Lv.{lv + 1}!"
    elif req.kind == "upgrade":
        u = UPGRADE_MAP.get(req.id)
        if not u:
            raise HTTPException(404, f"Unknown upgrade {req.id}")
        if req.id in st["upgrades"]:
            raise HTTPException(400, "Upgrade already unlocked")
        if coins < u["cost"]:
            raise HTTPException(400, f"Need {u['cost']} Sparks (have {int(coins)})")
        st["coins"] = coins - u["cost"]
        st["upgrades"].append(req.id)
        st["last_suzu_note"] = f"Equipped {u['name']}! Calorie Sparks boosted!"
    else:
        raise HTTPException(400, "Invalid purchase kind")

    w = _public_world(st)
    _save_state(st)
    try:
        await _mommy_post(
            "/api/v1/events",
            {
                "source": SERVICE_ID,
                "kind": f"suzu.buy.{req.kind}",
                "data": {"item": req.id, "world_tier": w["world_tier"], "coins_left": w["coins"]},
            },
            timeout=4.0,
        )
    except Exception:
        pass
    return {"ok": True, "world": w}


@app.post("/v1/suzu/chat")
async def suzu_chat(req: SuzuChatRequest) -> dict[str, Any]:
    st = _load_state()
    w = _public_world(st)
    bpm = req.bpm or w["last_bpm"]
    built_names = [f"{b['name']} Lv.{b['level']}" for b in w["buildings"] if b["level"] > 0]
    next_goal = next((b for b in w["buildings"] if b["level"] == 0), w["buildings"][-1])

    sys_prompt = (
        "You are Suzu, an energetic, affectionate cozy-cyber AI girl living on a floating sky-island "
        "powered by the user's real burned calories and steps! "
        f"Live Sanctuary stats: {w['coins']} Suzu Sparks ($), {w['today_kcal']} kcal burned today "
        f"({w['today_steps']} steps), heart rate={bpm} BPM, coin multiplier={w['mult_x100']/100:.2f}x, "
        f"built structures=[{', '.join(built_names)}], next island unlock={next_goal['name']} ({next_goal['next_cost']} $). "
        "Reply in character in 1 to 2 playful, motivating plain-text sentences (under 38 words, no markdown)."
    )
    user_prompt = req.prompt.strip() or (
        "Give me a quick hype check-in from my watch! Mention my calories/heart rate or our next island goal."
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
            f"You're at {w['today_kcal']} kcal today and {w['coins']} Sparks! "
            f"Let's save {next_goal['next_cost']} Sparks for our {next_goal['name']}!"
        )

    watch_line = reply.replace("\n", " ").strip()
    if len(watch_line) > 76:
        watch_line = watch_line[:73].rsplit(" ", 1)[0] + "..."
    st["last_suzu_note"] = reply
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
<title>Suzu Sanctuary — Calorie Clicker Island</title>
<style>
  :root { --bg:#080b14; --panel:#121829; --border:rgba(255,255,255,0.09); --accent:#ff5a36; --gold:#ffd166; --cyan:#38bdf8; --txt:#f1f5f9; --muted:#8b9bb4; }
  * { box-sizing:border-box; }
  body { margin:0; background:radial-gradient(circle at 50% 0%,#1a1f3d,#080b14 65%); color:var(--txt); font-family:'Inter','Segoe UI',system-ui,sans-serif; }
  .wrap { max-width:1080px; margin:0 auto; padding:24px 18px 56px; }
  .top { display:flex; justify-content:space-between; align-items:center; flex-wrap:wrap; gap:12px; margin-bottom:18px; }
  .stats { display:flex; gap:10px; flex-wrap:wrap; }
  .pill { background:var(--panel); border:1px solid var(--border); padding:8px 14px; border-radius:999px; font-weight:600; font-size:0.88rem; }
  canvas { width:100%; height:320px; background:linear-gradient(180deg,#0d1328,#1c2547); border:1px solid var(--border); border-radius:18px; display:block; margin-bottom:18px; }
  .grid { display:grid; grid-template-columns:1.2fr 0.8fr; gap:18px; }
  .card { background:var(--panel); border:1px solid var(--border); border-radius:16px; padding:18px; }
  h2 { margin:0 0 12px; font-size:1.05rem; }
  .item { display:flex; justify-content:space-between; align-items:center; gap:10px; padding:11px 12px; background:rgba(0,0,0,0.26); border:1px solid var(--border); border-radius:11px; margin-bottom:9px; }
  button, a.btn { background:var(--accent); color:#fff; border:none; border-radius:9px; padding:8px 13px; font-weight:600; cursor:pointer; text-decoration:none; font-size:0.82rem; }
  button:disabled { opacity:0.4; cursor:not-allowed; }
  input { width:100%; background:#090d18; color:#fff; border:1px solid var(--border); border-radius:9px; padding:9px 12px; }
  @media(max-width:820px){ .grid{grid-template-columns:1fr;} }
</style>
</head>
<body>
<div class="wrap">
  <div class="top">
    <div>
      <h1 style="margin:0;font-size:1.45rem;">Suzu Sanctuary <span style="color:var(--accent);font-size:0.9rem;">Floating Cyber-Island</span></h1>
      <div id="suzuSpeech" style="color:var(--cyan);font-size:0.9rem;margin-top:4px;">Loading Suzu's world...</div>
    </div>
    <div class="stats" id="statBar"></div>
  </div>

  <canvas id="islandCanvas" width="1040" height="320"></canvas>

  <div class="grid">
    <div class="card">
      <h2>Sanctuary Buildings</h2>
      <div id="bList"></div>
    </div>
    <div style="display:flex;flex-direction:column;gap:18px;">
      <div class="card">
        <h2>Kinetic Gear Multipliers</h2>
        <div id="uList"></div>
      </div>
      <div class="card">
        <h2>Talk to Suzu (Spider Mommy AI)</h2>
        <div style="display:flex;gap:8px;margin-bottom:10px;">
          <input id="chatIn" placeholder="Ask Suzu for a workout quest or island update..." onkeydown="if(event.key==='Enter')askSuzu()">
          <button onclick="askSuzu()">Ask</button>
        </div>
        <div style="display:flex;gap:8px;flex-wrap:wrap;margin-top:12px;">
          <a class="btn" style="background:#0284c7;" href="/v1/companion/SuzuWorld.apk">↓ Download SuzuWorld.apk</a>
          <a class="btn" style="background:#4f46e5;" href="/v1/companion/suzu.wp2app">↓ Download suzu.wp2app</a>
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
    <div class="pill" style="color:var(--gold);">¤ ${W.coins} Sparks</div>
    <div class="pill">${W.today_kcal} kcal today (${W.today_steps} steps)</div>
    <div class="pill">+${W.coins_per_kcal} ¤/kcal • ${W.cps} ¤/s ${W.overdrive ? '🔥 OVERDRIVE' : ''}</div>
  `;
  document.getElementById('bList').innerHTML = W.buildings.map(b => `
    <div class="item">
      <div>
        <div style="font-weight:600;">${b.name} <span style="color:var(--cyan);font-size:0.8rem;">Lv.${b.level}</span></div>
        <div style="font-size:0.77rem;color:var(--muted);">${b.desc} (+${b.cps}/s, +${b.kcal_bonus_pct}%/kcal)</div>
      </div>
      <button ${W.coins < b.next_cost ? 'disabled' : ''} onclick="buy('building','${b.id}')">¤ ${b.next_cost}</button>
    </div>
  `).join('');
  document.getElementById('uList').innerHTML = W.upgrades.map(u => `
    <div class="item">
      <div>
        <div style="font-weight:600;">${u.name} ${u.owned ? '✅' : ''}</div>
        <div style="font-size:0.76rem;color:var(--muted);">${u.desc}</div>
      </div>
      ${u.owned ? '<span style="color:#34d399;font-size:0.8rem;font-weight:600;">Owned</span>' : `<button ${W.coins < u.cost ? 'disabled' : ''} onclick="buy('upgrade','${u.id}')">¤ ${u.cost}</button>`}
    </div>
  `).join('');
}
async function buy(kind, id) {
  const r = await fetch('/v1/buy', {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({kind, id})});
  const j = await r.json(); if (r.ok) { W = j.world; renderUI(); } else alert(j.detail);
}
async function askSuzu() {
  const inp = document.getElementById('chatIn'); const prompt = inp.value; inp.value = '';
  document.getElementById('suzuSpeech').textContent = 'Suzu is thinking...';
  const r = await fetch('/v1/suzu/chat', {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({prompt})});
  const j = await r.json(); if (j.world) { W = j.world; renderUI(); }
}
const cv = document.getElementById('islandCanvas'), cx = cv.getContext('2d');
function draw() {
  tick++; cx.clearRect(0,0,1040,320);
  // Stars
  cx.fillStyle = '#7dd3fc';
  for(let i=0;i<24;i++){ cx.fillRect((i*137)%1020, 20+((i*59)%140), (i+tick)%20<14?2:1, 2); }
  const by = Math.sin(tick*0.05)*4;
  // Floating Island Base
  cx.fillStyle = '#0e7490'; cx.beginPath(); cx.ellipse(520, 262+by, 240, 28, 0, 0, Math.PI*2); cx.fill();
  cx.fillStyle = '#1e293b'; cx.beginPath(); cx.ellipse(520, 246+by, 340, 34, 0, 0, Math.PI*2); cx.fill();
  cx.fillStyle = '#10b981'; cx.beginPath(); cx.ellipse(520, 234+by, 355, 22, 0, 0, Math.PI*2); cx.fill();
  const lv = id => W ? (W.buildings.find(x=>x.id===id)?.level || 0) : 0;
  // Buildings on island!
  if (lv('castle')>0) { cx.fillStyle='#4338ca'; cx.fillRect(485, 92+by, 70, 130); cx.fillStyle='#fbbf24'; cx.fillRect(514, 68+by, 12, 26); }
  if (lv('loft')>0) { cx.fillStyle='#334155'; cx.fillRect(450, 182+by, 64, 48); cx.fillStyle='#38bdf8'; cx.fillRect(462, 194+by, 18, 16); }
  if (lv('ramen')>0) { cx.fillStyle='#92400e'; cx.fillRect(280, 188+by, 58, 42); cx.fillStyle='#ef4444'; cx.fillRect(274, 180+by, 70, 12); cx.fillStyle='#fde047'; cx.beginPath(); cx.arc(309, 204+by, 7, 0, 7); cx.fill(); }
  if (lv('garden')>0) { cx.fillStyle='#78350f'; cx.fillRect(695, 196+by, 12, 34); cx.fillStyle='#f472b6'; cx.beginPath(); cx.arc(701, 184+by, 24, 0, 7); cx.fill(); }
  if (lv('arcade')>0) { cx.fillStyle='#312e81'; cx.fillRect(365, 178+by, 44, 52); cx.fillStyle=tick%20<10?'#22d3ee':'#34d399'; cx.fillRect(373, 188+by, 28, 18); }
  if (lv('onsen')>0) { cx.fillStyle='#38bdf8'; cx.beginPath(); cx.ellipse(625, 228+by, 38, 10, 0, 0, 7); cx.fill(); }
  if (lv('observatory')>0) { cx.fillStyle='#94a3b8'; cx.beginPath(); cx.arc(225, 218+by, 26, Math.PI, 0); cx.fill(); cx.fillStyle='#fbbf24'; cx.fillRect(235, 192+by, 22, 5); }
  // Suzu walking on island
  const sx = 520 + Math.sin(tick*0.03)*75;
  cx.fillStyle='#ff5a36'; cx.fillRect(sx-10, 186+by, 6, 7); cx.fillRect(sx+4, 186+by, 6, 7);
  cx.fillStyle='#f8fafc'; cx.fillRect(sx-9, 208+by, 18, 18);
  cx.fillStyle='#ffecdc'; cx.beginPath(); cx.arc(sx, 199+by, 10, 0, 7); cx.fill();
  requestAnimationFrame(draw);
}
load(); setInterval(load, 5000); draw();
</script>
</body></html>"""
