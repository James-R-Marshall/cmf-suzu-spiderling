//! Suzu (`suzu.wp2app`) — Calorie-Burning Cookie-Clicker & AI Companion for CMF Watch Pro 2.
#![cfg_attr(any(target_os = "none", wp2_sim), no_main, cfg_attr(target_os = "none", no_std))]

#[cfg_attr(not(target_os = "none"), allow(dead_code))]
mod game;
#[cfg_attr(not(target_os = "none"), allow(dead_code))]
mod render;

#[cfg(not(any(target_os = "none", wp2_sim)))]
fn main() {}

#[cfg(any(target_os = "none", wp2_sim))]
mod device {
    use crate::game::{
        BTN_AI, BTN_BURN, BTN_CHEER, HitZone, SAVE_LEN, SuzuGame, hit_test,
    };
    use crate::render::render_frame;
    use cmf_wp2_app::{
        Api, BUTTON, CROWN, HEART, MESSAGE, MSG_MAX, PAUSE, RESUME, TOUCH_DOWN,
    };
    use cmf_wp2_ui::Surface;
    use cmf_wp2_ui::haptic::{DONE, DOUBLE, Motor, TICK};
    use core::fmt::Write;

    cmf_wp2_app::entry!(main);
    cmf_wp2_app::app_icon!();

    const FRAME_MS: u32 = 66; // ~15 FPS
    static mut GAME: SuzuGame = SuzuGame::new();

    struct ApiSurface<'a>(&'a Api);

    impl Surface for ApiSurface<'_> {
        fn rect(&mut self, x: i32, y: i32, w: i32, h: i32, c: u16) {
            if w > 0 && h > 0 {
                self.0.rect(
                    x as i16,
                    y as i16,
                    w.min(u16::MAX as i32) as u16,
                    h.min(u16::MAX as i32) as u16,
                    c,
                );
            }
        }
        fn text(&mut self, x: i32, y: i32, s: &str, c: u16) {
            self.0.text(x as i16, y as i16, s, c);
        }
    }

    struct MsgBuf {
        b: [u8; MSG_MAX],
        len: usize,
    }

    impl MsgBuf {
        fn new() -> Self {
            Self { b: [0; MSG_MAX], len: 0 }
        }
    }

    impl Write for MsgBuf {
        fn write_str(&mut self, s: &str) -> core::fmt::Result {
            let take = s.len().min(MSG_MAX - self.len);
            self.b[self.len..self.len + take].copy_from_slice(&s.as_bytes()[..take]);
            self.len += take;
            Ok(())
        }
    }

    fn before(a: u32, b: u32) -> bool {
        (a.wrapping_sub(b) as i32) < 0
    }

    fn save_nand_and_widget(api: &Api, g: &mut SuzuGame, update_widget: bool) {
        let mut raw = [0u8; SAVE_LEN];
        g.encode_save(&mut raw);
        let _ = api.save(&raw);
        g.save_dirty = false;
        if update_widget {
            let mut wval = MsgBuf::new();
            let _ = write!(wval, "$ {}  {} kcal\n{}", g.coins, g.today_kcal, g.tier_name());
            if let Ok(s) = core::str::from_utf8(&wval.b[..wval.len]) {
                let _ = api.widget("SUZU ISLAND", s);
            }
        }
    }

    fn send_sync_packet(api: &Api, g: &mut SuzuGame) {
        let mut mb = MsgBuf::new();
        g.last_sent_mkcal = g.pending_mkcal;
        let (zid, _, _) = g.zone_info();
        let _ = write!(
            mb,
            "S1K,{},{},{},{},{}",
            g.pending_seq, g.last_sent_mkcal, g.bpm, zid, g.today_kcal
        );
        let _ = api.send(&mb.b[..mb.len]);
    }

    fn send_talk_request(api: &Api, g: &SuzuGame) {
        let mut mb = MsgBuf::new();
        let _ = write!(
            mb,
            "S1T,{},{},{},{}",
            g.bpm, g.today_kcal, g.coins, g.world_tier
        );
        let _ = api.send(&mb.b[..mb.len]);
    }

    fn drain_inbox(api: &Api, g: &mut SuzuGame, motor: &mut Motor) {
        let mut rx = [0u8; MSG_MAX];
        while let Some(pkt) = api.recv(&mut rx) {
            let was_ai = pkt.starts_with(b"S1M,");
            if g.apply_host_message(pkt) && was_ai {
                motor.play(DOUBLE);
            }
        }
    }

    fn wait_while_paused(api: &Api) -> bool {
        loop {
            match api.event(u32::MAX).map(|e| e.kind) {
                Some(RESUME) => return true,
                Some(BUTTON) => return false,
                _ => {}
            }
        }
    }

    fn main(api: &'static Api) -> i32 {
        let g = unsafe { &mut *&raw mut GAME };
        *g = SuzuGame::new();
        g.rng ^= api.now().wrapping_mul(0x9E37_79B9) | 1;

        let mut raw = [0u8; SAVE_LEN];
        let n = api.load(&mut raw);
        if n > 0 {
            let _ = g.decode_save(&raw[..(n as usize).min(SAVE_LEN)]);
        }
        if let Some(t) = api.time() {
            g.sync_day(t.month, t.day);
        }

        api.keep_screen_on(true);
        if g.hr_on {
            let _ = api.heart_rate(true);
        }

        let mut motor = Motor::new(api);
        let mut full_redraw = true;
        let mut next_frame = api.now().wrapping_add(FRAME_MS);
        let mut next_sec = api.now().wrapping_add(1000);
        let mut secs_since_sync: u8 = 0;
        let mut secs_since_save: u8 = 0;

        // Initial render & initial BLE sync ping
        render_frame(&mut ApiSurface(api), g, true);
        api.show();
        g.hud_dirty = false;
        full_redraw = false;
        send_sync_packet(api, g);

        loop {
            let now = api.now();
            motor.update();

            let mut wait = if before(now, next_frame) {
                next_frame.wrapping_sub(now).min(25)
            } else {
                0
            };
            if let Some(mw) = motor.wait() {
                wait = wait.min(mw);
            }

            if let Some(ev) = api.event(wait) {
                match ev.kind {
                    BUTTON => {
                        let _ = api.heart_rate(false);
                        save_nand_and_widget(api, g, true);
                        return 0;
                    }
                    PAUSE => {
                        motor.off();
                        save_nand_and_widget(api, g, false);
                        if !wait_while_paused(api) {
                            let _ = api.heart_rate(false);
                            return 0;
                        }
                        if g.hr_on {
                            let _ = api.heart_rate(true);
                        }
                        full_redraw = true;
                        let resume_t = api.now();
                        next_frame = resume_t.wrapping_add(FRAME_MS);
                        next_sec = resume_t.wrapping_add(1000);
                    }
                    HEART => {
                        g.worn = ev.x != 0;
                        let new_bpm = ev.delta.clamp(0, 240) as u8;
                        if new_bpm != g.bpm {
                            g.bpm = new_bpm;
                            g.hud_dirty = true;
                        }
                    }
                    MESSAGE => {
                        drain_inbox(api, g, &mut motor);
                    }
                    CROWN => {
                        if g.tap_kinetic() {
                            motor.play(DONE);
                        } else {
                            motor.play(TICK);
                        }
                    }
                    TOUCH_DOWN => match hit_test(ev.x as i32, ev.y as i32) {
                        HitZone::SuzuStage => {
                            let ding = g.tap_kinetic();
                            motor.play(if ding { DONE } else { TICK });
                        }
                        HitZone::Button(BTN_BURN) => {
                            g.hr_on = !g.hr_on;
                            let _ = api.heart_rate(g.hr_on);
                            if !g.hr_on {
                                g.bpm = 0;
                                g.set_msg("Rest mode - tap BURN to track HR!");
                            } else {
                                g.set_msg("Reading wrist HR... let's burn kcal!");
                            }
                            full_redraw = true;
                            motor.play(TICK);
                        }
                        HitZone::Button(BTN_CHEER) => {
                            g.trigger_cheer();
                            motor.play(DOUBLE);
                        }
                        HitZone::Button(BTN_AI) => {
                            g.set_msg("Calling Suzu AI on Spider Mommy...");
                            send_talk_request(api, g);
                            motor.play(TICK);
                        }
                        _ => {}
                    },
                    _ => {}
                }
            }

            let now2 = api.now();
            if !before(now2, next_sec) {
                next_sec = now2.wrapping_add(1000);
                if let Some(tm) = api.time() {
                    g.sync_day(tm.month, tm.day);
                }
                let whole_cal = g.step_second();
                if whole_cal {
                    motor.play(TICK);
                }

                secs_since_sync = secs_since_sync.saturating_add(1);
                if (whole_cal && g.pending_mkcal >= 1000) || secs_since_sync >= 8 {
                    send_sync_packet(api, g);
                    secs_since_sync = 0;
                }

                secs_since_save = secs_since_save.saturating_add(1);
                if g.save_dirty && secs_since_save >= 20 {
                    save_nand_and_widget(api, g, false);
                    secs_since_save = 0;
                }
            }

            if !before(now2, next_frame) {
                next_frame = now2.wrapping_add(FRAME_MS);
                drain_inbox(api, g, &mut motor);
                g.step_frame();
                render_frame(&mut ApiSurface(api), g, full_redraw);
                api.show();
                g.hud_dirty = false;
                full_redraw = false;
            }
        }
    }
}
