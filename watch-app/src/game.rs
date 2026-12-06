//! Suzu Calorie-Clicker Core Game & Wire Protocol (`suzu/src/game.rs`).

pub const SAVE_LEN: usize = 48;
const SAVE_MAGIC: [u8; 4] = *b"SZU1";

pub const BTN_BURN: usize = 0;
pub const BTN_CHEER: usize = 1;
pub const BTN_AI: usize = 2;

/// Button centers (`y = 358`, `w = 84`, `h = 40`): max corner distance from (233,233) is 203.7 px < 228 px!
pub const BTN_CENTRES: [(i32, i32); 3] = [(134, 358), (233, 358), (332, 358)];
pub const BTN_W: i32 = 84;
pub const BTN_H: i32 = 40;

pub const TIER_NAMES: [&str; 22] = [
    "CYBER LOFT",
    "RAMEN STALL",
    "NEON GARDEN",
    "PIXEL ARCADE",
    "ONSEN BATH",
    "OBSERVATORY",
    "SKY CASTLE",
    "AIRSHIP DOCK",
    "CAT CAFE",
    "IDOL STAGE",
    "MECHA BAY",
    "BIODOME",
    "SKY MONORAIL",
    "ZERO-G DOJO",
    "HOLO LIBRARY",
    "AURORA SPIRE",
    "LUNAR PALACE",
    "CLOCK TOWER",
    "STAR FORGE",
    "WORLD TREE",
    "STAR BATH",
    "DYSON HALO",
];

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum AnimMode {
    Idle,
    Jog,
    Ramen,
    Arcade,
    HappyJump,
    WaveAi,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum HitZone {
    None,
    SuzuStage,
    Button(usize),
}

#[derive(Clone, Copy)]
pub struct Particle {
    pub active: bool,
    pub x: i32,
    pub y: i32,
    pub ttl: u8,
    pub kind: u8, // 0 = +$N coin, 1 = heart, 2 = spark
    pub val: u16,
}

impl Particle {
    pub const fn empty() -> Self {
        Self { active: false, x: 233, y: 200, ttl: 0, kind: 0, val: 0 }
    }
}

pub struct SuzuGame {
    pub coins: u32,
    pub today_kcal: u32,
    pub frac_mkcal: u16,
    pub pending_mkcal: u32,
    pub pending_seq: u16,
    pub last_sent_mkcal: u32,
    pub bpm: u8,
    pub worn: bool,
    pub hr_on: bool,
    pub world_tier: u8,
    pub mult_x100: u16,
    pub cps_x10: u16,
    pub passive_rem_x10: u16,
    pub hype_secs: u8,
    pub tap_cooldown: u8,
    pub day_key: u16,
    pub anim: AnimMode,
    pub anim_ticks: u16,
    pub suzu_x: i32,
    pub suzu_dir: i8,
    pub frame: u32,
    pub rng: u32,
    pub linked: bool,
    pub msg: [u8; 96],
    pub msg_len: u8,
    pub particles: [Particle; 8],
    pub hud_dirty: bool,
    pub save_dirty: bool,
}

impl SuzuGame {
    pub const fn new() -> Self {
        let mut g = Self {
            coins: 25,
            today_kcal: 0,
            frac_mkcal: 0,
            pending_mkcal: 0,
            pending_seq: 1,
            last_sent_mkcal: 0,
            bpm: 0,
            worn: false,
            hr_on: true,
            world_tier: 0,
            mult_x100: 100,
            cps_x10: 0,
            passive_rem_x10: 0,
            hype_secs: 0,
            tap_cooldown: 0,
            day_key: 0,
            anim: AnimMode::Idle,
            anim_ticks: 0,
            suzu_x: 233,
            suzu_dir: 1,
            frame: 0,
            rng: 0x517C_C1B7,
            linked: false,
            msg: [0; 96],
            msg_len: 0,
            particles: [Particle::empty(); 8],
            hud_dirty: true,
            save_dirty: false,
        };
        let init = b"Burn kcal so I can shop via AI!";
        let mut i = 0;
        while i < init.len() {
            g.msg[i] = init[i];
            i += 1;
        }
        g.msg_len = init.len() as u8;
        g
    }

    pub fn next_rand(&mut self) -> u32 {
        let mut x = self.rng;
        x ^= x << 13;
        x ^= x >> 17;
        x ^= x << 5;
        self.rng = if x == 0 { 1 } else { x };
        self.rng
    }

    pub fn set_msg(&mut self, s: &str) {
        let bytes = s.as_bytes();
        let mut n = 0usize;
        for &b in bytes.iter().take(self.msg.len()) {
            self.msg[n] = if (0x20..=0x7E).contains(&b) { b } else { b' ' };
            n += 1;
        }
        self.msg_len = n as u8;
        self.hud_dirty = true;
    }

    pub fn msg_str(&self) -> &str {
        core::str::from_utf8(&self.msg[..self.msg_len as usize]).unwrap_or("")
    }

    pub fn tier_name(&self) -> &'static str {
        TIER_NAMES[(self.world_tier as usize).min(TIER_NAMES.len() - 1)]
    }

    /// Heart-rate burn zone: (zone_idx 0..4, zone_label, zone_mult_x100)
    pub fn zone_info(&self) -> (u8, &'static str, u32) {
        if !self.hr_on {
            return (0, "REST", 100);
        }
        match self.bpm {
            0..=79 => (0, "CHILL", 100),
            80..=99 => (1, "LIGHT", 125),
            100..=119 => (2, "WARM", 160),
            120..=139 => (3, "CARDIO", 230),
            _ => (4, "FRENZY", 350),
        }
    }

    /// Effective total coins earned per 1 whole kcal burned.
    pub fn coins_per_kcal(&self) -> u32 {
        let (_, _, z_mult) = self.zone_info();
        let hype_mult = if self.hype_secs > 0 { 125u32 } else { 100u32 };
        let base = 5u32; // 1 kcal = 5 base Suzu Sparks before upgrades & HR zone!
        let scaled = base
            .saturating_mul(self.mult_x100 as u32)
            .saturating_mul(z_mult)
            .saturating_mul(hype_mult)
            / 1_000_000;
        scaled.max(1)
    }

    pub fn spawn_particle(&mut self, x: i32, y: i32, kind: u8, val: u16) {
        for p in &mut self.particles {
            if !p.active {
                *p = Particle { active: true, x, y, ttl: 20, kind, val };
                return;
            }
        }
        self.particles[0] = Particle { active: true, x, y, ttl: 20, kind, val };
    }

    pub fn add_mkcal(&mut self, delta_mkcal: u32) -> bool {
        if delta_mkcal == 0 {
            return false;
        }
        self.pending_mkcal = self.pending_mkcal.saturating_add(delta_mkcal);
        let total_m = (self.frac_mkcal as u32).saturating_add(delta_mkcal);
        let whole = total_m / 1000;
        self.frac_mkcal = (total_m % 1000) as u16;
        if whole > 0 {
            self.today_kcal = self.today_kcal.saturating_add(whole);
            let gain = whole.saturating_mul(self.coins_per_kcal());
            self.coins = self.coins.saturating_add(gain);
            let px = (self.suzu_x + ((self.next_rand() % 44) as i32 - 22)).clamp(140, 326);
            self.spawn_particle(px, 158, 0, gain.min(9999) as u16);
            self.hud_dirty = true;
            self.save_dirty = true;
            return true;
        }
        false
    }

    /// 15 FPS animation step (`~66 ms`).
    pub fn step_frame(&mut self) {
        self.frame = self.frame.wrapping_add(1);
        if self.tap_cooldown > 0 {
            self.tap_cooldown -= 1;
        }
        for p in &mut self.particles {
            if p.active {
                p.y -= 2;
                p.ttl = p.ttl.saturating_sub(1);
                if p.ttl == 0 {
                    p.active = false;
                }
            }
        }

        if self.anim_ticks > 0 {
            self.anim_ticks -= 1;
            if self.anim_ticks == 0 {
                self.anim = if self.hr_on && self.bpm >= 98 {
                    AnimMode::Jog
                } else {
                    AnimMode::Idle
                };
            }
        } else if self.hr_on && self.bpm >= 98 {
            self.anim = AnimMode::Jog;
        } else if self.anim == AnimMode::Jog {
            self.anim = AnimMode::Idle;
        }

        // Gentle wandering on the floating island
        let speed = match self.anim {
            AnimMode::Jog => 2,
            AnimMode::Idle if self.frame % 2 == 0 => 1,
            _ => 0,
        };
        if speed > 0 {
            self.suzu_x += (self.suzu_dir as i32) * speed;
            if self.suzu_x >= 268 {
                self.suzu_x = 268;
                self.suzu_dir = -1;
            } else if self.suzu_x <= 198 {
                self.suzu_x = 198;
                self.suzu_dir = 1;
            }
        }
    }

    /// 1 Hz metabolic & idle-building tick. Returns `true` if a whole calorie completed.
    pub fn step_second(&mut self) -> bool {
        if self.hype_secs > 0 {
            self.hype_secs -= 1;
            if self.hype_secs == 0 {
                self.hud_dirty = true;
            }
        }

        // Passive income from island buildings (boosted 2x while actively burning HR >= 95!)
        if self.cps_x10 > 0 {
            let mult = if self.hr_on && self.bpm >= 95 { 2 } else { 1 };
            let tot = (self.passive_rem_x10 as u32) + (self.cps_x10 as u32) * mult;
            let add_coins = tot / 10;
            self.passive_rem_x10 = (tot % 10) as u16;
            if add_coins > 0 {
                self.coins = self.coins.saturating_add(add_coins);
                self.hud_dirty = true;
            }
        }

        // Active Heart-Rate metabolic burn
        let mkcal_per_sec: u32 = if !self.hr_on || self.bpm == 0 {
            0
        } else {
            match self.bpm {
                1..=79 => 22,   // ~1.3 kcal/min gentle activity
                80..=99 => 58,  // ~3.5 kcal/min light walk
                100..=119 => 98, // ~5.9 kcal/min brisk / Zone 2
                120..=139 => 152, // ~9.1 kcal/min cardio
                _ => 225,       // ~13.5 kcal/min HIIT frenzy
            }
        };
        self.add_mkcal(mkcal_per_sec)
    }

    pub fn sync_day(&mut self, month: u8, day: u8) {
        let key = ((month as u16) << 8) | (day as u16);
        if key != 0 && self.day_key != 0 && self.day_key != key {
            self.today_kcal = 0;
            self.frac_mkcal = 0;
            self.hud_dirty = true;
            self.save_dirty = true;
        }
        if key != 0 {
            self.day_key = key;
        }
    }

    /// Cookie-Clicker kinetic tap on Suzu or crown spin!
    pub fn tap_kinetic(&mut self) -> bool {
        if self.tap_cooldown > 0 {
            return false;
        }
        self.tap_cooldown = 3; // max ~5 kinetic taps/sec
        self.hype_secs = self.hype_secs.saturating_add(12).min(60);
        self.anim = AnimMode::HappyJump;
        self.anim_ticks = 14;
        let px = (self.suzu_x + ((self.next_rand() % 36) as i32 - 18)).clamp(150, 316);
        self.spawn_particle(px, 166, 1, 0);
        self.hud_dirty = true;
        self.add_mkcal(55)
    }

    pub fn trigger_cheer(&mut self) {
        self.hype_secs = 60;
        if self.world_tier >= 3 && (self.next_rand() & 1) == 0 {
            self.anim = AnimMode::Arcade;
            self.set_msg("Suzu hit a high score! HYPE 1.25x!");
        } else {
            self.anim = AnimMode::Ramen;
            self.set_msg("Slurp! Cyber-ramen HYPE 1.25x for 60s!");
        }
        self.anim_ticks = 36;
        self.spawn_particle(self.suzu_x, 160, 2, 0);
        self.hud_dirty = true;
    }

    /// Apply authoritative sync frame from phone: `S1S,<ack_seq>,<coins>,<today_kcal>,<tier>,<mult_x100>,<cps_x10>`
    pub fn apply_host_message(&mut self, raw: &[u8]) -> bool {
        let Ok(s) = core::str::from_utf8(raw) else {
            return false;
        };
        if let Some(rest) = s.strip_prefix("S1S,") {
            let mut parts = rest.split(',');
            let ack_seq = parts.next().and_then(|v| v.parse::<u16>().ok()).unwrap_or(0);
            if ack_seq == self.pending_seq && self.last_sent_mkcal > 0 {
                self.pending_mkcal = self.pending_mkcal.saturating_sub(self.last_sent_mkcal);
                self.last_sent_mkcal = 0;
                self.pending_seq = self.pending_seq.wrapping_add(1).max(1);
            }
            if let Some(c) = parts.next().and_then(|v| v.parse::<u32>().ok()) {
                self.coins = c;
            }
            if let Some(k) = parts.next().and_then(|v| v.parse::<u32>().ok()) {
                if k >= self.today_kcal {
                    self.today_kcal = k;
                }
            }
            if let Some(t) = parts.next().and_then(|v| v.parse::<u8>().ok()) {
                let capped = t.min(21);
                if capped > self.world_tier {
                    self.anim = AnimMode::HappyJump;
                    self.anim_ticks = 45;
                    self.spawn_particle(self.suzu_x, 152, 2, 0);
                }
                self.world_tier = capped;
            }
            if let Some(m) = parts.next().and_then(|v| v.parse::<u16>().ok()) {
                self.mult_x100 = m.max(100);
            }
            if let Some(cps) = parts.next().and_then(|v| v.parse::<u16>().ok()) {
                self.cps_x10 = cps;
            }
            self.linked = true;
            self.hud_dirty = true;
            self.save_dirty = true;
            return true;
        }
        if let Some(note) = s.strip_prefix("S1M,") {
            self.linked = true;
            self.anim = AnimMode::WaveAi;
            self.anim_ticks = 34;
            self.set_msg(note.trim());
            self.spawn_particle(self.suzu_x, 155, 1, 0);
            return true;
        }
        false
    }

    pub fn encode_save(&self, out: &mut [u8; SAVE_LEN]) {
        out.fill(0);
        out[0..4].copy_from_slice(&SAVE_MAGIC);
        out[4..8].copy_from_slice(&self.coins.to_le_bytes());
        out[8..12].copy_from_slice(&self.today_kcal.to_le_bytes());
        out[12..14].copy_from_slice(&self.frac_mkcal.to_le_bytes());
        out[14..18].copy_from_slice(&self.pending_mkcal.to_le_bytes());
        out[18] = self.world_tier;
        out[19] = u8::from(self.hr_on);
        out[20..22].copy_from_slice(&self.mult_x100.to_le_bytes());
        out[22..24].copy_from_slice(&self.cps_x10.to_le_bytes());
        out[24..26].copy_from_slice(&self.day_key.to_le_bytes());
    }

    pub fn decode_save(&mut self, raw: &[u8]) -> bool {
        if raw.len() < 26 || raw[0..4] != SAVE_MAGIC {
            return false;
        }
        self.coins = u32::from_le_bytes(raw[4..8].try_into().unwrap());
        self.today_kcal = u32::from_le_bytes(raw[8..12].try_into().unwrap());
        self.frac_mkcal = u16::from_le_bytes(raw[12..14].try_into().unwrap()).min(999);
        self.pending_mkcal = u32::from_le_bytes(raw[14..18].try_into().unwrap());
        self.world_tier = raw[18].min(21);
        self.hr_on = raw[19] != 0;
        self.mult_x100 = u16::from_le_bytes(raw[20..22].try_into().unwrap()).max(100);
        self.cps_x10 = u16::from_le_bytes(raw[22..24].try_into().unwrap());
        self.day_key = u16::from_le_bytes(raw[24..26].try_into().unwrap());
        self.hud_dirty = true;
        true
    }
}

pub fn hit_test(x: i32, y: i32) -> HitZone {
    for (idx, &(bx, by)) in BTN_CENTRES.iter().enumerate() {
        if (x - bx).abs() <= BTN_W / 2 + 6 && (y - by).abs() <= BTN_H / 2 + 8 {
            return HitZone::Button(idx);
        }
    }
    if (95..=370).contains(&x) && (95..=305).contains(&y) {
        return HitZone::SuzuStage;
    }
    HitZone::None
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn buttons_fit_safely_inside_round_466_bezel() {
        for &(bx, by) in &BTN_CENTRES {
            let max_dx = (bx - 233).abs() + BTN_W / 2;
            let max_dy = (by - 233).abs() + BTN_H / 2;
            let r2 = max_dx * max_dx + max_dy * max_dy;
            assert!(r2 < 224 * 224, "Button corner exceeds bezel safety radius: r2={r2}");
        }
    }

    #[test]
    fn calorie_burn_and_protocol_sync_roundtrip() {
        let mut g = SuzuGame::new();
        g.bpm = 128; // Zone 3 CARDIO (2.3x)
        g.mult_x100 = 200; // 2.0x gear upgrade
        assert_eq!(g.coins_per_kcal(), 23); // 5 * 2.0 * 2.3 = 23 coins/kcal

        // 7 seconds at 128 BPM (152 mkcal/s = 1064 mkcal -> 1 kcal!)
        let mut ding = false;
        for _ in 0..7 {
            ding |= g.step_second();
        }
        assert!(ding);
        assert_eq!(g.today_kcal, 1);
        assert_eq!(g.coins, 25 + 23);
        assert!(g.pending_mkcal >= 1000);

        // Simulate sending pending_mkcal and receiving S1S ACK
        g.last_sent_mkcal = g.pending_mkcal;
        let seq = g.pending_seq;
        let pkt = std::format!("S1S,{seq},500,42,3,250,35");
        assert!(g.apply_host_message(pkt.as_bytes()));
        assert_eq!(g.pending_mkcal, 0);
        assert_eq!(g.coins, 500);
        assert_eq!(g.today_kcal, 42);
        assert_eq!(g.world_tier, 3);
        assert_eq!(g.mult_x100, 250);
        assert_eq!(g.cps_x10, 35);

        // NAND save/load roundtrip
        let mut buf = [0u8; SAVE_LEN];
        g.encode_save(&mut buf);
        let mut g2 = SuzuGame::new();
        assert!(g2.decode_save(&buf));
        assert_eq!(g2.coins, 500);
        assert_eq!(g2.world_tier, 3);
    }
}
