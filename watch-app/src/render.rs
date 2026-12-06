//! Suzu 466x466 Round OLED Renderer (`suzu/src/render.rs`).

use crate::game::{AnimMode, BTN_CENTRES, BTN_H, BTN_W, SuzuGame};
use cmf_wp2_ui::Surface;
use cmf_wp2_ui::color::Rgb;
use cmf_wp2_ui::font;
use cmf_wp2_ui::motion::isqrt;

pub const SIZE: i32 = 466;
pub const C: i32 = 233;

struct FmtBuf<const N: usize> {
    b: [u8; N],
    len: usize,
}

impl<const N: usize> FmtBuf<N> {
    fn new() -> Self {
        Self { b: [0; N], len: 0 }
    }
    fn as_str(&self) -> &str {
        core::str::from_utf8(&self.b[..self.len]).unwrap_or("")
    }
}

impl<const N: usize> core::fmt::Write for FmtBuf<N> {
    fn write_str(&mut self, s: &str) -> core::fmt::Result {
        let take = s.len().min(N - self.len);
        self.b[self.len..self.len + take].copy_from_slice(&s.as_bytes()[..take]);
        self.len += take;
        Ok(())
    }
}

fn fast_circle(s: &mut impl Surface, cx: i32, cy: i32, r: i32, col: u16) {
    if r <= 0 {
        return;
    }
    let r2 = r * r;
    for dy in -r..=r {
        let dx = isqrt((r2 - dy * dy).max(0));
        s.rect(cx - dx, cy + dy, dx * 2 + 1, 1, col);
    }
}

fn fast_pill(s: &mut impl Surface, x: i32, y: i32, w: i32, h: i32, r: i32, col: u16) {
    let r = r.min(w / 2).min(h / 2).max(0);
    if r == 0 {
        s.rect(x, y, w, h, col);
        return;
    }
    let r2 = r * r;
    for row in 0..h {
        let dy = if row < r {
            r - row
        } else if row >= h - r {
            row - (h - 1 - r)
        } else {
            0
        };
        if dy == 0 {
            s.rect(x, y + row, w, 1, col);
        } else {
            let dx = isqrt((r2 - dy * dy).max(0));
            let inset = r - dx;
            s.rect(x + inset, y + row, w - inset * 2, 1, col);
        }
    }
}

fn draw_centred(s: &mut impl Surface, cx: i32, y: i32, text: &str, col: u16) {
    let w = font::width(text);
    let _ = font::draw(s, cx - w / 2, y, text, col);
}

fn write_compact_u32(out: &mut FmtBuf<24>, v: u32) {
    use core::fmt::Write;
    if v >= 1_000_000 {
        let _ = write!(out, "{}.{}M", v / 1_000_000, (v % 1_000_000) / 100_000);
    } else if v >= 10_000 {
        let _ = write!(out, "{}.{}K", v / 1_000, (v % 1_000) / 100);
    } else {
        let _ = write!(out, "{}", v);
    }
}

fn draw_heart_icon(s: &mut impl Surface, cx: i32, cy: i32, col: u16) {
    s.rect(cx - 5, cy - 3, 4, 3, col);
    s.rect(cx + 2, cy - 3, 4, 3, col);
    s.rect(cx - 6, cy - 1, 13, 3, col);
    s.rect(cx - 4, cy + 2, 9, 2, col);
    s.rect(cx - 2, cy + 4, 5, 2, col);
    s.rect(cx, cy + 6, 1, 1, col);
}

fn zone_accent(zone: u8) -> Rgb {
    match zone {
        0 => Rgb(0x38, 0xBD, 0xF8), // Chill Sky
        1 => Rgb(0x34, 0xD3, 0x99), // Light Emerald
        2 => Rgb(0xFB, 0xBF, 0x24), // Warm Gold
        3 => Rgb(0xFF, 0x6B, 0x35), // Cardio Coral
        _ => Rgb(0xFF, 0x2E, 0x93), // Frenzy Neon Magenta
    }
}

pub fn render_frame(s: &mut impl Surface, g: &SuzuGame, full_redraw: bool) {
    use core::fmt::Write;

    let sky_top = Rgb(0x0B, 0x0F, 0x1E).rgb565();
    let sky_mid = Rgb(0x13, 0x1A, 0x33).rgb565();
    let sky_low = Rgb(0x1D, 0x25, 0x47).rgb565();
    let deck_bg = Rgb(0x0B, 0x10, 0x1D).rgb565();

    let (zone_id, zone_lbl, _) = g.zone_info();
    let z_rgb = zone_accent(zone_id);

    // 1. Top HUD (`y = 0..94`, leaves `y = 0..34` clear for system clock)
    if full_redraw || g.hud_dirty {
        s.rect(0, 0, SIZE, 94, sky_top);

        // Left Pill: Heart Rate + Zone
        let pill_bg = Rgb(0x18, 0x22, 0x3D).rgb565();
        fast_pill(s, 92, 35, 138, 26, 13, pill_bg);
        let beat = (g.frame % 15) < 4 && g.hr_on && g.bpm > 0;
        draw_heart_icon(s, 108, 47 + i32::from(beat), z_rgb.rgb565());
        let mut hr_txt = FmtBuf::<24>::new();
        if !g.hr_on {
            let _ = write!(hr_txt, "PAUSED");
        } else if g.bpm > 0 {
            let _ = write!(hr_txt, "{} {}", g.bpm, zone_lbl);
        } else {
            let _ = write!(hr_txt, "-- {}", zone_lbl);
        }
        let _ = font::draw(s, 120, 39, hr_txt.as_str(), 0xFFFF);

        // Right Pill: Suzu's Purse ($) with compact K/M formatting
        fast_pill(s, 236, 35, 138, 26, 13, pill_bg);
        let mut coin_txt = FmtBuf::<24>::new();
        let _ = write!(coin_txt, "SUZU $");
        write_compact_u32(&mut coin_txt, g.coins);
        draw_centred(s, 305, 39, coin_txt.as_str(), Rgb(0xFF, 0xD1, 0x66).rgb565());

        // Calorie + Multiplier Row (`y = 66..90`)
        let mut kcal_txt = FmtBuf::<36>::new();
        let mut cpk_buf = FmtBuf::<24>::new();
        write_compact_u32(&mut cpk_buf, g.coins_per_kcal());
        if g.hype_secs > 0 {
            let _ = write!(kcal_txt, "{} kcal +${}/c HYPE!", g.today_kcal, cpk_buf.as_str());
        } else {
            let _ = write!(kcal_txt, "{} kcal  +${}/kcal", g.today_kcal, cpk_buf.as_str());
        }
        draw_centred(s, C, 64, kcal_txt.as_str(), Rgb(0xCB, 0xD5, 0xE1).rgb565());

        // Fractional calorie progress bar (`y = 85..91`)
        fast_pill(s, 128, 85, 210, 6, 3, Rgb(0x1E, 0x29, 0x3B).rgb565());
        let fill_w = ((g.frac_mkcal as i32) * 210 / 1000).clamp(4, 210);
        fast_pill(s, 128, 85, fill_w, 6, 3, z_rgb.rgb565());
    } else {
        // Still update the fast-moving fractional calorie bar smoothly every frame!
        fast_pill(s, 128, 85, 210, 6, 3, Rgb(0x1E, 0x29, 0x3B).rgb565());
        let fill_w = ((g.frac_mkcal as i32) * 210 / 1000).clamp(4, 210);
        fast_pill(s, 128, 85, fill_w, 6, 3, z_rgb.rgb565());
    }

    // 2. Animated Cozy Cyber-Sanctuary Stage (`y = 94..294`)
    s.rect(0, 94, SIZE, 62, sky_top);
    s.rect(0, 156, SIZE, 72, sky_mid);
    s.rect(0, 228, SIZE, 66, sky_low);

    // Twinkling cyber stars
    let stars = [(110, 112), (156, 134), (318, 108), (356, 142), (275, 118), (195, 106)];
    for (i, &(sx, sy)) in stars.iter().enumerate() {
        let on = ((g.frame as usize + i * 5) / 8) % 3 != 0;
        let col = if on { Rgb(0x7D, 0xD3, 0xFC).rgb565() } else { Rgb(0x33, 0x41, 0x55).rgb565() };
        s.rect(sx, sy, 3, 3, col);
    }

    // Tier 6+: Sky Castle Spire silhouette behind island
    if g.world_tier >= 6 {
        let gold = Rgb(0xFB, 0xBF, 0x24).rgb565();
        let spire = Rgb(0x31, 0x2E, 0x81).rgb565();
        s.rect(221, 116, 24, 34, spire);
        s.rect(227, 104, 12, 14, spire);
        s.rect(231, 96, 4, 10, gold);
        s.rect(225, 124, 4, 6, gold);
        s.rect(237, 124, 4, 6, gold);
    }
    // Tier 7+: Cruising Sky-Whale Airship in upper sky!
    if g.world_tier >= 7 {
        let ship_x = 128 + (((g.frame as i32) * 2) % 210);
        fast_pill(s, ship_x - 16, 118, 32, 11, 5, Rgb(0xF4, 0x3F, 0x5E).rgb565());
        s.rect(ship_x - 14, 122, 28, 2, Rgb(0xFD, 0xE0, 0x47).rgb565());
        s.rect(ship_x - 7, 130, 14, 5, Rgb(0x33, 0x41, 0x55).rgb565());
    }
    // Tier 18+: Golden Starforge / Dyson Halo Sun!
    if g.world_tier >= 18 {
        fast_circle(s, 342, 122, 11, Rgb(0xFE, 0xF0, 0x8A).rgb565());
        s.rect(326, 121, 33, 2, Rgb(0xFB, 0xBF, 0x24).rgb565());
    }

    // Floating Cyber-Island Platform (`y = 256..288`)
    let bob_isl = if (g.frame / 12) % 2 == 0 { 0 } else { 1 };
    let iy = 258 + bob_isl;
    // Glowing under-crystal core
    fast_pill(s, 168, iy + 20, 130, 10, 5, Rgb(0x0E, 0x74, 0x90).rgb565());
    s.rect(218, iy + 28, 30, 5, Rgb(0x38, 0xBD, 0xF8).rgb565());
    // Island rock & neon turf
    fast_pill(s, 104, iy + 6, 258, 18, 9, Rgb(0x1E, 0x29, 0x3B).rgb565());
    fast_pill(s, 96, iy, 274, 10, 5, Rgb(0x10, 0xB9, 0x81).rgb565());
    s.rect(112, iy + 2, 242, 2, Rgb(0x6E, 0xE7, 0xB7).rgb565());

    // Unlocked Sanctuary Miniature Buildings on Watch Island!
    draw_island_tier_props(s, g.world_tier, iy, g.frame);

    // Workout Aura around Suzu when HR Zone >= 2 or HYPE active
    if zone_id >= 2 || g.hype_secs > 0 {
        let aura_col = z_rgb.rgb565();
        for k in 0..4 {
            let phase = ((g.frame as i32) * 3 + k * 11) % 36;
            let ax = g.suzu_x - 24 + k * 16;
            let ay = iy - 12 - phase;
            s.rect(ax, ay, 4, 7, aura_col);
        }
    }

    // Draw Animated Suzu Chibi Character!
    draw_suzu(s, g, iy);

    // Floating Cookie-Clicker Particles (`+$N`, hearts, sparkles)
    for p in &g.particles {
        if !p.active {
            continue;
        }
        match p.kind {
            0 => {
                let mut ptxt = FmtBuf::<12>::new();
                let _ = write!(ptxt, "+${}", p.val);
                draw_centred(s, p.x, p.y, ptxt.as_str(), Rgb(0xFF, 0xE0, 0x66).rgb565());
            }
            1 => draw_heart_icon(s, p.x, p.y, Rgb(0xFF, 0x5D, 0x8F).rgb565()),
            _ => {
                let c = Rgb(0x38, 0xBD, 0xF8).rgb565();
                s.rect(p.x - 4, p.y, 9, 2, c);
                s.rect(p.x, p.y - 4, 2, 9, c);
            }
        }
    }

    // 3. Bottom Speech Ribbon & 3 Action Capsules (`y = 294..466`)
    if full_redraw || g.hud_dirty {
        s.rect(0, 294, SIZE, SIZE - 294, deck_bg);

        // Suzu Speech Bubble Pill (`y = 298..328`)
        fast_pill(s, 72, 298, 322, 28, 14, Rgb(0x16, 0x20, 0x38).rgb565());
        let mut line = FmtBuf::<36>::new();
        let raw_msg = g.msg_str();
        let clipped = if raw_msg.len() > 30 { &raw_msg[..30] } else { raw_msg };
        let _ = write!(line, "{}", clipped);
        draw_centred(s, C, 303, line.as_str(), Rgb(0xF1, 0xF5, 0xF9).rgb565());

        // 3 Action Buttons (`BURN`, `CHEER`, `SUZU AI`)
        let labels = [if g.hr_on { "BURN ON" } else { "REST" }, "CHEER", "SUZU AI"];
        for (i, &(bx, by)) in BTN_CENTRES.iter().enumerate() {
            let bg = match i {
                0 if g.hr_on => Rgb(0xFF, 0x5A, 0x36).rgb565(),
                1 => Rgb(0x02, 0x84, 0xC7).rgb565(),
                2 => Rgb(0x7C, 0x3A, 0xED).rgb565(),
                _ => Rgb(0x1E, 0x29, 0x3B).rgb565(),
            };
            fast_pill(s, bx - BTN_W / 2, by - BTN_H / 2, BTN_W, BTN_H, 16, bg);
            draw_centred(s, bx, by - 9, labels[i], 0xFFFF);
        }

        // Bottom Sanctuary Tier Badge (`y = 390`, well inside circle)
        let mut tier_txt = FmtBuf::<32>::new();
        let sync_tag = if g.linked { "SYNC" } else { "LOCAL" };
        let _ = write!(tier_txt, "{} [{}]", g.tier_name(), sync_tag);
        draw_centred(s, C, 390, tier_txt.as_str(), Rgb(0x64, 0x74, 0x8B).rgb565());
    }
}

fn draw_island_tier_props(s: &mut impl Surface, tier: u8, iy: i32, frame: u32) {
    // Tier 1+: Ramen Stall Lantern on left (`x = 114..142`)
    if tier >= 1 {
        let wood = Rgb(0x92, 0x40, 0x0E).rgb565();
        let roof = Rgb(0xEF, 0x44, 0x44).rgb565();
        let glow = Rgb(0xFD, 0xE0, 0x47).rgb565();
        s.rect(116, iy - 26, 4, 26, wood);
        s.rect(138, iy - 26, 4, 26, wood);
        fast_pill(s, 112, iy - 32, 34, 8, 3, roof);
        fast_circle(s, 129, iy - 17, 5, glow);
    }
    // Tier 2+: Neon Bonsai Tree on right (`x = 324..354`)
    if tier >= 2 {
        let trunk = Rgb(0x78, 0x35, 0x0F).rgb565();
        let leaf1 = Rgb(0xF4, 0x72, 0xB6).rgb565();
        let leaf2 = Rgb(0xC0, 0x84, 0xFC).rgb565();
        s.rect(336, iy - 22, 6, 22, trunk);
        fast_circle(s, 332, iy - 26, 10, leaf1);
        fast_circle(s, 345, iy - 22, 8, leaf2);
    }
    // Tier 3+: Mini Pixel Arcade Cab (`x = 152..172`)
    if tier >= 3 {
        let cab = Rgb(0x31, 0x2E, 0x81).rgb565();
        let scr = if (frame / 6) % 2 == 0 {
            Rgb(0x22, 0xD3, 0xEE).rgb565()
        } else {
            Rgb(0x34, 0xD3, 0x99).rgb565()
        };
        fast_pill(s, 152, iy - 28, 18, 28, 3, cab);
        s.rect(155, iy - 23, 12, 9, scr);
    }
    // Tier 4+: Onsen Steam Bubbles (`x = 296..316`)
    if tier >= 4 {
        let pool = Rgb(0x38, 0xBD, 0xF8).rgb565();
        fast_pill(s, 294, iy - 6, 24, 6, 3, pool);
        let rise = ((frame / 4) % 14) as i32;
        s.rect(300, iy - 10 - rise, 3, 3, 0xFFFF);
        s.rect(309, iy - 14 - (rise / 2), 3, 3, 0xFFFF);
    }
    // Tier 5+: Starlight Observatory Dome (`x = 294` elevated)
    if tier >= 5 {
        let dome = Rgb(0x94, 0xA3, 0xB8).rgb565();
        let brass = Rgb(0xFB, 0xBF, 0x24).rgb565();
        fast_circle(s, 178, iy - 12, 10, dome);
        s.rect(182, iy - 22, 10, 3, brass);
    }
}

fn draw_suzu(s: &mut impl Surface, g: &SuzuGame, iy: i32) {
    let cx = g.suzu_x;
    let jump = match g.anim {
        AnimMode::HappyJump => -(((g.anim_ticks as i32) % 8) * 2),
        AnimMode::Jog => -(((g.frame as i32 / 2) % 2) * 3),
        _ => -(((g.frame as i32 / 10) % 2) * 2),
    };
    let foot_y = iy + jump;

    let hair_dark = Rgb(0x2E, 0x23, 0x5C).rgb565();
    let hair_cyan = Rgb(0x38, 0xBD, 0xF8).rgb565();
    let skin = Rgb(0xFF, 0xEC, 0xDC).rgb565();
    let cheek = Rgb(0xFF, 0x75, 0x97).rgb565();
    let hoodie = Rgb(0xF8, 0xFA, 0xFC).rgb565();
    let accent = Rgb(0xFF, 0x5A, 0x36).rgb565();
    let boots = Rgb(0x1E, 0x29, 0x3B).rgb565();

    // Shadow on island
    fast_pill(s, cx - 16, iy + 1, 32, 4, 2, Rgb(0x06, 0x5F, 0x46).rgb565());

    // Twin-tails swaying behind head
    let sway = if (g.frame / 6) % 2 == 0 { 2 } else { -2 };
    fast_pill(s, cx - 28, foot_y - 54 + sway, 10, 28, 5, hair_dark);
    fast_pill(s, cx + 18, foot_y - 54 - sway, 10, 28, 5, hair_dark);
    s.rect(cx - 26, foot_y - 34 + sway, 6, 5, hair_cyan);
    s.rect(cx + 20, foot_y - 34 - sway, 6, 5, hair_cyan);

    // Legs / kinetic sneakers
    let stride = if g.anim == AnimMode::Jog && (g.frame / 3) % 2 == 0 { 4 } else { 0 };
    s.rect(cx - 9, foot_y - 12 - stride, 6, 12, boots);
    s.rect(cx + 3, foot_y - 12 + stride, 6, 12, boots);
    s.rect(cx - 10, foot_y - 4 - stride, 8, 4, accent);
    s.rect(cx + 3, foot_y - 4 + stride, 8, 4, accent);

    // Cozy Cyber Hoodie Torso
    fast_pill(s, cx - 15, foot_y - 35, 30, 24, 8, hoodie);
    s.rect(cx - 4, foot_y - 33, 8, 18, accent); // Cyber stripe

    // Arms
    let wave_up = if g.anim == AnimMode::WaveAi || g.anim == AnimMode::HappyJump { -10 } else { 0 };
    fast_pill(s, cx - 21, foot_y - 32, 7, 15, 3, hoodie);
    fast_pill(s, cx + 14, foot_y - 32 + wave_up, 7, 15, 3, hoodie);

    // Head & Hair
    fast_circle(s, cx, foot_y - 52, 18, hair_dark);
    fast_pill(s, cx - 15, foot_y - 60, 30, 23, 10, skin);
    // Bangs
    fast_pill(s, cx - 16, foot_y - 68, 32, 11, 5, hair_dark);
    s.rect(cx - 6, foot_y - 64, 4, 6, hair_cyan);

    // Cat-Ear Cyber Headphones!
    s.rect(cx - 16, foot_y - 74, 8, 7, accent);
    s.rect(cx + 8, foot_y - 74, 8, 7, accent);
    s.rect(cx - 14, foot_y - 72, 4, 3, hair_cyan);
    s.rect(cx + 10, foot_y - 72, 4, 3, hair_cyan);
    fast_pill(s, cx - 20, foot_y - 58, 5, 12, 2, accent);
    fast_pill(s, cx + 15, foot_y - 58, 5, 12, 2, accent);

    // Eyes & Cheeks
    s.rect(cx - 12, foot_y - 46, 5, 3, cheek);
    s.rect(cx + 7, foot_y - 46, 5, 3, cheek);

    let happy_eyes = matches!(g.anim, AnimMode::HappyJump | AnimMode::Ramen | AnimMode::WaveAi);
    let blink = (g.frame % 48) == 0;
    let eye_col = Rgb(0x0F, 0x17, 0x2A).rgb565();
    if happy_eyes {
        // Cute ^ ^ arcs
        s.rect(cx - 9, foot_y - 52, 5, 2, eye_col);
        s.rect(cx + 4, foot_y - 52, 5, 2, eye_col);
    } else if blink {
        s.rect(cx - 9, foot_y - 50, 5, 1, eye_col);
        s.rect(cx + 4, foot_y - 50, 5, 1, eye_col);
    } else {
        s.rect(cx - 9, foot_y - 53, 4, 6, eye_col);
        s.rect(cx + 5, foot_y - 53, 4, 6, eye_col);
        s.rect(cx - 8, foot_y - 52, 2, 2, 0xFFFF);
        s.rect(cx + 6, foot_y - 52, 2, 2, 0xFFFF);
    }

    // Smile
    s.rect(cx - 3, foot_y - 43, 6, 2, accent);

    // Action Props (Ramen Bowl or Arcade Pad!)
    if g.anim == AnimMode::Ramen {
        fast_pill(s, cx - 10, foot_y - 28, 20, 9, 4, Rgb(0xEF, 0x44, 0x44).rgb565());
        s.rect(cx - 8, foot_y - 29, 16, 2, 0xFFFF);
    } else if g.anim == AnimMode::Arcade {
        fast_pill(s, cx - 9, foot_y - 26, 18, 8, 3, Rgb(0x38, 0xBD, 0xF8).rgb565());
    }
}
