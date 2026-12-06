package com.cmf.suzuworld

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

data class BuildingDef(
    val id: String,
    val tier: Int,
    val name: String,
    val baseCost: Int,
    val cps: Double,
    val desc: String
)

data class UpgradeDef(
    val id: String,
    val name: String,
    val baseCost: Int,
    val costScale: Double,
    val maxLevel: Int,
    val kcalPct: Int,
    val cpsPct: Int,
    val desc: String
)

data class DiaryEntry(
    val ts: String,
    val title: String,
    val cost: Int,
    val reason: String
)

data class WorldSnapshot(
    val suzuPurse: Int = 30,
    val playerSparks: Int = 30,
    val coins: Int = 30, // Alias of suzuPurse for Watch S1S sync
    val todayKcal: Int = 0,
    val totalKcal: Int = 0,
    val todaySteps: Int = 0,
    val bpm: Int = 0,
    val worldTier: Int = 0,
    val multX100: Int = 100,
    val cps: Double = 0.25,
    val cpsX10: Int = 3,
    val overdrive: Boolean = false,
    val coinsPerKcal: Double = 5.0,
    val suzuNote: String = "You unlock Upgrades (⚡) to boost our Spark rate, and I'll spend my Purse (¤) via AI to build my island!",
    val buildingLevels: Map<String, Int> = mapOf("loft" to 1),
    val upgradeLevels: Map<String, Int> = emptyMap(),
    val aiDecorStyles: List<String> = emptyList(),
    val buildDiary: List<DiaryEntry> = emptyList()
)

object WorldEngine {
    private const val PREF_FILE = "suzu_world_prefs_v2"

    // Suzu's World Buildings (ONLY Suzu's AI builds & upgrades these!)
    val BUILDINGS = listOf(
        BuildingDef("loft", 0, "Cozy Cyber-Loft", 40, 0.25, "Suzu's floating apartment with fairy lights, beanbags & lofi vinyls."),
        BuildingDef("ramen", 1, "Midnight Ramen Stall", 95, 0.70, "Lantern-lit noodle bar serving steaming broth after calorie burns."),
        BuildingDef("garden", 2, "Neon Bonsai Garden", 260, 2.0, "Bioluminescent cyber-sakura trees drifting pink petals across the cliff."),
        BuildingDef("arcade", 3, "Retro Pixel Arcade", 720, 5.2, "CRT rhythm cabinets, claw machines & neon dance pads."),
        BuildingDef("onsen", 4, "Misty Sky Onsen", 2100, 13.0, "Cloud-edge mineral hot spring bath with healing steam."),
        BuildingDef("observatory", 5, "Starlight Observatory", 6400, 32.0, "Brass & neon telescope dome charting constellations."),
        BuildingDef("castle", 6, "Floating Sky Castle", 20000, 85.0, "Anti-gravity crystal citadel crowning Suzu's dream sanctuary!")
    )

    // Player Cookie-Clicker Upgrades (ONLY the Player buys these!)
    val UPGRADES = listOf(
        UpgradeDef("kinetic_lace", "Kinetic Lace-Ups", 25, 1.35, 25, 18, 5, "Repeatable gear: +18% money/kcal & +5% passive income per level."),
        UpgradeDef("pulse_band", "Wrist Pulse Amplifier", 65, 1.40, 25, 32, 10, "Repeatable sensor tune: +32% money/kcal & +10% passive income per level."),
        UpgradeDef("step_dynamo", "Pocket Step Dynamo", 160, 1.42, 20, 50, 18, "Repeatable kinetic coil: +50% money/kcal & +18% passive income per level."),
        UpgradeDef("electrolyte_drip", "Yuzu Electrolyte Mixer", 420, 1.45, 20, 85, 30, "Repeatable fuel upgrade: +85% money/kcal & +30% passive income per level."),
        UpgradeDef("cardio_turbine", "Cardio Aura Turbine", 1200, 1.48, 15, 140, 50, "Repeatable HR harvester: +140% money/kcal & +50% passive income per level."),
        UpgradeDef("quantum_furnace", "Quantum Metabolic Core", 3800, 1.52, 15, 260, 90, "Repeatable endgame rig: +260% money/kcal & +90% passive income per level."),
        UpgradeDef("ms_zone2", "Zone-2 Fat-Burn Mastery", 120, 1.0, 1, 50, 25, "Milestone: +50% calorie payout & +25% island output."),
        UpgradeDef("ms_matcha", "Matcha Overdrive Engine", 550, 1.0, 1, 100, 60, "Milestone: +100% calorie payout & +60% island output."),
        UpgradeDef("ms_frenzy", "Frenzy Heartbeat Halo", 2400, 1.0, 1, 180, 100, "Milestone: +180% calorie payout & +100% island output."),
        UpgradeDef("ms_antigrav", "Sky-Sanctuary Singularity", 9000, 1.0, 1, 350, 200, "Milestone: +350% calorie payout & +200% island output!")
    )

    val state = MutableStateFlow(WorldSnapshot())
    val bleStatus = MutableStateFlow("Idle")
    val bleRunning = MutableStateFlow(false)
    val logs = MutableStateFlow<List<String>>(emptyList())

    private val http = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(68, TimeUnit.SECONDS)
        .build()

    private var suzuPurseExact: Double = 30.0
    private var playerSparksExact: Double = 30.0
    private var todayMkcal: Int = 0
    private var totalMkcal: Int = 0
    private var todaySteps: Int = 0
    private var lastBpm: Int = 0
    private var lastActiveMs: Long = 0L
    private var lastTickMs: Long = System.currentTimeMillis()
    private var todayDate: String = todayKey()
    private val bLevels = mutableMapOf("loft" to 1)
    private val uLevels = mutableMapOf<String, Int>()
    private val aiDecors = mutableListOf<String>()
    private val diary = mutableListOf<DiaryEntry>()
    private var suzuNote: String = "You unlock Upgrades (⚡) to boost our Spark rate, and I'll spend my Purse (¤) via AI to build my island!"
    private var initialized = false

    fun log(msg: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        logs.value = (logs.value + "[$ts] $msg").takeLast(60)
    }

    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun nextBuildingCost(b: BuildingDef, lv: Int): Int =
        (b.baseCost * 1.38.pow(lv.toDouble())).roundToInt()

    fun nextUpgradeCost(u: UpgradeDef, lv: Int): Int =
        (u.baseCost * u.costScale.pow(lv.toDouble())).roundToInt()

    @Synchronized
    fun init(ctx: Context) {
        if (initialized) return
        val p = ctx.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
        suzuPurseExact = p.getFloat("suzu_purse", 30f).toDouble()
        playerSparksExact = p.getFloat("player_sparks", 30f).toDouble()
        todayDate = p.getString("today_date", todayKey()) ?: todayKey()
        todayMkcal = p.getInt("today_mkcal", 0)
        totalMkcal = p.getInt("total_mkcal", 0)
        todaySteps = p.getInt("today_steps", 0)
        lastActiveMs = p.getLong("last_active_ms", 0L)
        lastTickMs = p.getLong("last_tick_ms", System.currentTimeMillis())
        suzuNote = p.getString("suzu_note", suzuNote) ?: suzuNote

        runCatching {
            val jo = JSONObject(p.getString("buildings_json", """{"loft":1}""") ?: """{"loft":1}""")
            bLevels.clear()
            for (b in BUILDINGS) {
                val v = jo.optInt(b.id, if (b.id == "loft") 1 else 0)
                if (v > 0) bLevels[b.id] = v
            }
        }
        runCatching {
            val jo = JSONObject(p.getString("upgrades_json", "{}") ?: "{}")
            uLevels.clear()
            for (u in UPGRADES) {
                val v = jo.optInt(u.id, 0)
                if (v > 0) uLevels[u.id] = v
            }
        }
        runCatching {
            val arr = JSONArray(p.getString("diary_json", "[]") ?: "[]")
            diary.clear()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                diary.add(DiaryEntry(o.optString("ts"), o.optString("title"), o.optInt("cost"), o.optString("reason")))
            }
        }
        if (diary.isEmpty()) {
            diary.add(DiaryEntry("Start", "Cozy Cyber-Loft Lv.1", 0, "Moved into my starter floating loft! Burn calories & buy upgrades so my AI can build out our sanctuary!"))
        }
        checkDayRollover()
        tickIdleLocked()
        publishLocked(ctx)
        initialized = true
    }

    private fun checkDayRollover() {
        val cur = todayKey()
        if (todayDate != cur) {
            todayDate = cur
            todayMkcal = 0
            todaySteps = 0
        }
    }

    private fun hrZoneMult(bpm: Int): Double = when {
        bpm >= 140 -> 3.5
        bpm >= 120 -> 2.3
        bpm >= 100 -> 1.6
        bpm >= 80 -> 1.25
        else -> 1.0
    }

    @Synchronized
    fun tickIdle(ctx: Context) {
        init(ctx)
        checkDayRollover()
        tickIdleLocked()
        publishLocked(ctx)
    }

    private fun tickIdleLocked() {
        val now = System.currentTimeMillis()
        val dtSec = ((now - lastTickMs).coerceIn(0L, 86_400_000L)) / 1000.0
        lastTickMs = now
        val (_, cps, _) = calcRatesLocked()
        if (dtSec > 0.05 && cps > 0.0) {
            val gain = cps * dtSec
            suzuPurseExact += gain
            playerSparksExact += gain * 0.85
        }
    }

    private fun calcRatesLocked(): Triple<Int, Double, Int> {
        var rawCps = 0.0
        var tier = 0
        for (b in BUILDINGS) {
            val lv = bLevels[b.id] ?: 0
            if (lv > 0) {
                tier = max(tier, b.tier)
                rawCps += b.cps * lv
            }
        }
        var kcalPct = 0
        var cpsPct = 0
        for (u in UPGRADES) {
            val lv = uLevels[u.id] ?: 0
            if (lv > 0) {
                kcalPct += u.kcalPct * lv
                cpsPct += u.cpsPct * lv
            }
        }
        val multX100 = 100 + kcalPct
        val overdrive = (System.currentTimeMillis() - lastActiveMs) < 900_000L
        val effCps = rawCps * (1.0 + cpsPct / 100.0) * (if (overdrive) 2.5 else 1.0)
        return Triple(multX100, effCps, tier)
    }

    private fun publishLocked(ctx: Context) {
        val (multX100, effCps, tier) = calcRatesLocked()
        val overdrive = (System.currentTimeMillis() - lastActiveMs) < 900_000L
        val purseInt = floor(suzuPurseExact).toInt()
        val sparksInt = floor(playerSparksExact).toInt()
        val snap = WorldSnapshot(
            suzuPurse = purseInt,
            playerSparks = sparksInt,
            coins = purseInt,
            todayKcal = todayMkcal / 1000,
            totalKcal = totalMkcal / 1000,
            todaySteps = todaySteps,
            bpm = lastBpm,
            worldTier = tier,
            multX100 = multX100,
            cps = (effCps * 100.0).roundToInt() / 100.0,
            cpsX10 = (effCps * 10.0).roundToInt().coerceAtMost(65000),
            overdrive = overdrive,
            coinsPerKcal = ((5.0 * (multX100 / 100.0)) * 10.0).roundToInt() / 10.0,
            suzuNote = suzuNote,
            buildingLevels = bLevels.toMap(),
            upgradeLevels = uLevels.toMap(),
            aiDecorStyles = aiDecors.toList(),
            buildDiary = diary.toList()
        )
        state.value = snap

        val p = ctx.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
        val bObj = JSONObject().also { o -> bLevels.forEach { (k, v) -> o.put(k, v) } }
        val uObj = JSONObject().also { o -> uLevels.forEach { (k, v) -> o.put(k, v) } }
        val dArr = JSONArray().also { arr ->
            diary.take(20).forEach { d ->
                arr.put(JSONObject().put("ts", d.ts).put("title", d.title).put("cost", d.cost).put("reason", d.reason))
            }
        }
        p.edit()
            .putFloat("suzu_purse", suzuPurseExact.toFloat())
            .putFloat("player_sparks", playerSparksExact.toFloat())
            .putString("today_date", todayDate)
            .putInt("today_mkcal", todayMkcal)
            .putInt("total_mkcal", totalMkcal)
            .putInt("today_steps", todaySteps)
            .putLong("last_active_ms", lastActiveMs)
            .putLong("last_tick_ms", lastTickMs)
            .putString("suzu_note", suzuNote)
            .putString("buildings_json", bObj.toString())
            .putString("upgrades_json", uObj.toString())
            .putString("diary_json", dArr.toString())
            .apply()
    }

    @Synchronized
    fun recordLocalBurn(ctx: Context, deltaMkcal: Int, deltaSteps: Int, bpm: Int): Double {
        init(ctx)
        checkDayRollover()
        tickIdleLocked()
        if (bpm > 0) lastBpm = bpm
        val totalAdd = max(0, deltaMkcal) + max(0, deltaSteps) * 42
        var earned = 0.0
        if (totalAdd > 0 || deltaSteps > 0) {
            lastActiveMs = System.currentTimeMillis()
            todayMkcal += totalAdd
            totalMkcal += totalAdd
            todaySteps += max(0, deltaSteps)
            val (multX100, _, _) = calcRatesLocked()
            earned = (totalAdd / 1000.0) * 5.0 * (multX100 / 100.0) * hrZoneMult(bpm)
            suzuPurseExact += earned
            playerSparksExact += earned
        }
        publishLocked(ctx)
        return earned
    }

    @Synchronized
    private fun buyUpgradeLocal(ctx: Context, upgradeId: String, giftToSuzu: Int): Result<String> {
        init(ctx)
        tickIdleLocked()
        if (giftToSuzu > 0) {
            val amt = minOf(floor(playerSparksExact).toInt(), giftToSuzu)
            if (amt <= 0) return Result.failure(Exception("No ⚡ Sparks to gift yet!"))
            playerSparksExact -= amt
            suzuPurseExact += amt
            suzuNote = "Aww thank you for the +¤$amt allowance!! Let me decide what to build next!"
            publishLocked(ctx)
            return Result.success(suzuNote)
        }
        val u = UPGRADES.find { it.id == upgradeId } ?: return Result.failure(Exception("Unknown upgrade"))
        val lv = uLevels[upgradeId] ?: 0
        if (lv >= u.maxLevel) return Result.failure(Exception("Already maxed out!"))
        val cost = nextUpgradeCost(u, lv)
        if (playerSparksExact < cost) return Result.failure(Exception("Need ⚡$cost Sparks!"))
        playerSparksExact -= cost
        uLevels[upgradeId] = lv + 1
        suzuNote = "Awesome!! Your ${u.name} Lv.${lv + 1} boosted our calorie Sparks!"
        publishLocked(ctx)
        return Result.success(suzuNote)
    }

    @Synchronized
    private fun applyRemoteWorld(ctx: Context, w: JSONObject, authoritativeBalances: Boolean = false) {
        if (authoritativeBalances) {
            suzuPurseExact = w.optDouble("suzu_purse", suzuPurseExact)
            playerSparksExact = w.optDouble("player_sparks", playerSparksExact)
        } else {
            // Note: suzu_purse CAN drop remotely when Suzu's AI spends it on a building!
            suzuPurseExact = w.optDouble("suzu_purse", suzuPurseExact)
            playerSparksExact = max(playerSparksExact, w.optDouble("player_sparks", playerSparksExact))
        }
        todayMkcal = max(todayMkcal, w.optInt("today_kcal", 0) * 1000 + w.optInt("frac_mkcal", 0))
        totalMkcal = max(totalMkcal, w.optInt("total_kcal", 0) * 1000)
        todaySteps = max(todaySteps, w.optInt("today_steps", todaySteps))
        val note = w.optString("last_suzu_note", "")
        if (note.isNotBlank()) suzuNote = note

        w.optJSONArray("buildings")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val lv = item.getInt("level")
                if (lv > 0) bLevels[item.getString("id")] = lv
            }
        }
        w.optJSONArray("upgrades")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val lv = item.optInt("level", 0)
                if (lv > 0) uLevels[item.getString("id")] = lv
            }
        }
        w.optJSONArray("ai_decors")?.let { arr ->
            aiDecors.clear()
            for (i in 0 until arr.length()) {
                aiDecors.add(arr.getJSONObject(i).optString("style", "lantern"))
            }
        }
        w.optJSONArray("build_diary")?.let { arr ->
            if (arr.length() > 0) {
                diary.clear()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    diary.add(DiaryEntry(o.optString("ts"), o.optString("title"), o.optInt("cost"), o.optString("reason")))
                }
            }
        }
        publishLocked(ctx)
    }

    fun getTailscaleUrl(ctx: Context): String =
        ctx.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
            .getString("tailscale_url", "")?.trim()?.trimEnd('/') ?: ""

    fun saveConnectionPrefs(ctx: Context, url: String, mac: String, keyHex: String) {
        ctx.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE).edit()
            .putString("tailscale_url", url.trim().trimEnd('/'))
            .putString("watch_mac", mac.trim())
            .putString("channel_key_hex", keyHex.trim())
            .apply()
    }

    fun getWatchPrefs(ctx: Context): Pair<String, String> {
        val p = ctx.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
        return (p.getString("watch_mac", "") ?: "") to (p.getString("channel_key_hex", "") ?: "")
    }

    suspend fun bootstrapFromServer(ctx: Context, baseUrl: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = baseUrl.trim().trimEnd('/')
            val req = Request.Builder().url("$clean/v1/bootstrap").get().build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw Exception("HTTP ${resp.code}")
                val j = JSONObject(resp.body?.string() ?: "{}")
                val mac = j.optString("watch_mac", "")
                val key = j.optString("channel_key_hex", "")
                saveConnectionPrefs(ctx, clean, mac, key)
                j.optJSONObject("world")?.let { applyRemoteWorld(ctx, it, authoritativeBalances = true) }
                "Synced Watch MAC ($mac) & Suzu's AI Sanctuary from Tailscale!"
            }
        }
    }

    suspend fun syncWithServer(ctx: Context, deltaMkcal: Int, deltaSteps: Int, bpm: Int) = withContext(Dispatchers.IO) {
        val base = getTailscaleUrl(ctx)
        if (base.isBlank()) return@withContext
        runCatching {
            val body = JSONObject()
                .put("delta_mkcal", deltaMkcal)
                .put("delta_steps", deltaSteps)
                .put("bpm", bpm)
                .toString()
                .toRequestBody("application/json".toMediaType())
            val req = Request.Builder().url("$base/v1/sync").post(body).build()
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val j = JSONObject(resp.body?.string() ?: "{}")
                    j.optJSONObject("world")?.let { applyRemoteWorld(ctx, it, authoritativeBalances = true) }
                }
            }
        }
    }

    suspend fun buyUpgrade(ctx: Context, upgradeId: String, giftToSuzu: Int = 0): Result<String> =
        withContext(Dispatchers.IO) {
            val base = getTailscaleUrl(ctx)
            if (base.isNotBlank()) {
                val remote = runCatching {
                    val body = JSONObject()
                        .put("upgrade_id", upgradeId)
                        .put("gift_to_suzu", giftToSuzu)
                        .toString()
                        .toRequestBody("application/json".toMediaType())
                    val req = Request.Builder().url("$base/v1/buy-upgrade").post(body).build()
                    http.newCall(req).execute().use { resp ->
                        val j = JSONObject(resp.body?.string() ?: "{}")
                        if (!resp.isSuccessful) throw Exception(j.optString("detail", "Upgrade failed"))
                        j.optJSONObject("world")?.let { applyRemoteWorld(ctx, it, authoritativeBalances = true) }
                        state.value.suzuNote
                    }
                }
                if (remote.isSuccess) return@withContext remote
            }
            buyUpgradeLocal(ctx, upgradeId, giftToSuzu)
        }

    suspend fun triggerSuzuAiBuild(ctx: Context): Result<String> = withContext(Dispatchers.IO) {
        val base = getTailscaleUrl(ctx)
        if (base.isBlank()) {
            return@withContext Result.failure(Exception("Connect Tailscale in the Watch tab so Suzu's AI can shop!"))
        }
        runCatching {
            val req = Request.Builder()
                .url("$base/v1/suzu/build")
                .post("{}".toRequestBody("application/json".toMediaType()))
                .build()
            http.newCall(req).execute().use { resp ->
                val j = JSONObject(resp.body?.string() ?: "{}")
                if (!resp.isSuccessful) throw Exception(j.optString("detail", "AI build call failed"))
                j.optJSONObject("world")?.let { applyRemoteWorld(ctx, it, authoritativeBalances = true) }
                j.optString("message", state.value.suzuNote)
            }
        }
    }

    suspend fun askSuzuAi(ctx: Context, prompt: String, bpm: Int = state.value.bpm): Pair<String, String> =
        withContext(Dispatchers.IO) {
            val base = getTailscaleUrl(ctx)
            if (base.isNotBlank()) {
                runCatching {
                    val body = JSONObject()
                        .put("prompt", prompt)
                        .put("bpm", bpm)
                        .put("try_world_upgrade", true)
                        .toString()
                        .toRequestBody("application/json".toMediaType())
                    val req = Request.Builder().url("$base/v1/suzu/chat").post(body).build()
                    http.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val j = JSONObject(resp.body?.string() ?: "{}")
                            j.optJSONObject("world")?.let { applyRemoteWorld(ctx, it, authoritativeBalances = true) }
                            val full = j.optString("reply", "")
                            val wline = j.optString("watch_line", full.take(72))
                            if (full.isNotBlank()) return@withContext full to wline
                        }
                    }
                }
            }
            val s = state.value
            val nextB = BUILDINGS.minByOrNull { nextBuildingCost(it, s.buildingLevels[it.id] ?: 0) } ?: BUILDINGS.first()
            val need = nextBuildingCost(nextB, s.buildingLevels[nextB.id] ?: 0)
            val fallback = "My Purse is at ¤${s.suzuPurse}/¤$need! Connect Tailscale so my AI can build ${nextB.name}!"
            synchronized(this@WorldEngine) {
                suzuNote = fallback
                publishLocked(ctx)
            }
            fallback to fallback.take(72)
        }
}
