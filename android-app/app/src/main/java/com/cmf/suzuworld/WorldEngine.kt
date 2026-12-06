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
    val kcalBonusPct: Int,
    val desc: String
)

data class UpgradeDef(
    val id: String,
    val name: String,
    val cost: Int,
    val kcalPct: Int,
    val cpsMult: Double,
    val desc: String
)

data class WorldSnapshot(
    val coins: Int = 25,
    val todayKcal: Int = 0,
    val totalKcal: Int = 0,
    val todaySteps: Int = 0,
    val bpm: Int = 0,
    val worldTier: Int = 0,
    val multX100: Int = 108,
    val cps: Double = 0.2,
    val cpsX10: Int = 2,
    val overdrive: Boolean = false,
    val coinsPerKcal: Double = 5.4,
    val suzuNote: String = "Burn calories on your watch or walk around to build my floating cyber-island!",
    val buildingLevels: Map<String, Int> = mapOf("loft" to 1),
    val ownedUpgrades: Set<String> = emptySet()
)

object WorldEngine {
    private const val PREF_FILE = "suzu_world_prefs"

    val BUILDINGS = listOf(
        BuildingDef("loft", 0, "Cozy Cyber-Loft", 35, 0.2, 8, "Starter floating loft with holo-plants, fairy lights & lofi beats."),
        BuildingDef("ramen", 1, "Midnight Ramen Stall", 90, 0.6, 15, "Lantern-lit noodle bar serving steaming broth after calorie burns."),
        BuildingDef("garden", 2, "Neon Bonsai Garden", 260, 1.8, 22, "Glowing cyber-sakura trees drifting pink petals across the island."),
        BuildingDef("arcade", 3, "Retro Pixel Arcade", 750, 4.5, 30, "CRT rhythm cabinets & dance pads lighting up the plaza."),
        BuildingDef("onsen", 4, "Misty Sky Onsen", 2200, 11.0, 42, "Cloud-edge mineral hot spring for post-workout recovery."),
        BuildingDef("observatory", 5, "Starlight Observatory", 6800, 28.0, 60, "Brass & neon dome tracking constellations from the cliff."),
        BuildingDef("castle", 6, "Floating Sky Castle", 22000, 75.0, 110, "Anti-gravity crystal citadel crowning Suzu's sanctuary!")
    )

    val UPGRADES = listOf(
        UpgradeDef("sneakers_1", "Kinetic Sneakers", 60, 30, 1.0, "+30% Sparks earned per calorie burned."),
        UpgradeDef("sweatband", "Neon Pulse Headband", 180, 45, 1.0, "+45% Sparks per kcal & brighter Heart-Rate aura."),
        UpgradeDef("pedometer", "Step-Sync Dynamo", 420, 50, 1.15, "+50% Sparks per kcal & +15% faster island output."),
        UpgradeDef("matcha_core", "Matcha Turbo Reactor", 1100, 75, 1.5, "1.5x passive island income & +75% Sparks per kcal."),
        UpgradeDef("cardio_halo", "Frenzy Flame Halo", 3200, 120, 1.25, "+120% Sparks per kcal & +25% island output."),
        UpgradeDef("sky_engine", "Anti-Gravity Core", 9500, 200, 2.0, "Doubles passive sanctuary output & +200% Sparks per kcal!")
    )

    val state = MutableStateFlow(WorldSnapshot())
    val bleStatus = MutableStateFlow("Idle")
    val bleRunning = MutableStateFlow(false)
    val logs = MutableStateFlow<List<String>>(emptyList())

    private val http = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private var coinsExact: Double = 25.0
    private var todayMkcal: Int = 0
    private var totalMkcal: Int = 0
    private var todaySteps: Int = 0
    private var lastBpm: Int = 0
    private var lastActiveMs: Long = 0L
    private var lastTickMs: Long = System.currentTimeMillis()
    private var todayDate: String = todayKey()
    private val levels = mutableMapOf("loft" to 1)
    private val upgrades = mutableSetOf<String>()
    private var suzuNote: String = "Burn calories on your watch or walk around to build my floating cyber-island!"
    private var initialized = false

    fun log(msg: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        logs.value = (logs.value + "[$ts] $msg").takeLast(60)
    }

    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun nextBuildingCost(b: BuildingDef, lv: Int): Int =
        (b.baseCost * 1.38.pow(lv.toDouble())).roundToInt()

    @Synchronized
    fun init(ctx: Context) {
        if (initialized) return
        val p = ctx.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
        coinsExact = p.getFloat("coins", 25f).toDouble()
        todayDate = p.getString("today_date", todayKey()) ?: todayKey()
        todayMkcal = p.getInt("today_mkcal", 0)
        totalMkcal = p.getInt("total_mkcal", 0)
        todaySteps = p.getInt("today_steps", 0)
        lastActiveMs = p.getLong("last_active_ms", 0L)
        lastTickMs = p.getLong("last_tick_ms", System.currentTimeMillis())
        suzuNote = p.getString("suzu_note", suzuNote) ?: suzuNote

        val bJson = p.getString("buildings_json", """{"loft":1}""") ?: """{"loft":1}"""
        runCatching {
            val jo = JSONObject(bJson)
            levels.clear()
            for (b in BUILDINGS) {
                val v = jo.optInt(b.id, if (b.id == "loft") 1 else 0)
                if (v > 0) levels[b.id] = v
            }
        }
        val uJson = p.getString("upgrades_json", "[]") ?: "[]"
        runCatching {
            val arr = JSONArray(uJson)
            upgrades.clear()
            for (i in 0 until arr.length()) upgrades.add(arr.getString(i))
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
            coinsExact += cps * dtSec
        }
    }

    private fun calcRatesLocked(): Triple<Int, Double, Int> {
        var kcalPct = 0
        var rawCps = 0.0
        var tier = 0
        for (b in BUILDINGS) {
            val lv = levels[b.id] ?: 0
            if (lv > 0) {
                tier = max(tier, b.tier)
                rawCps += b.cps * lv
                kcalPct += b.kcalBonusPct * lv
            }
        }
        var cpsMult = 1.0
        for (u in UPGRADES) {
            if (upgrades.contains(u.id)) {
                kcalPct += u.kcalPct
                cpsMult *= u.cpsMult
            }
        }
        val multX100 = 100 + kcalPct
        val overdrive = (System.currentTimeMillis() - lastActiveMs) < 900_000L
        val effCps = rawCps * cpsMult * (if (overdrive) 2.5 else 1.0)
        return Triple(multX100, effCps, tier)
    }

    private fun publishLocked(ctx: Context) {
        val (multX100, effCps, tier) = calcRatesLocked()
        val overdrive = (System.currentTimeMillis() - lastActiveMs) < 900_000L
        val snap = WorldSnapshot(
            coins = floor(coinsExact).toInt(),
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
            buildingLevels = levels.toMap(),
            ownedUpgrades = upgrades.toSet()
        )
        state.value = snap

        val p = ctx.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
        val bObj = JSONObject()
        levels.forEach { (k, v) -> bObj.put(k, v) }
        val uArr = JSONArray()
        upgrades.forEach { uArr.put(it) }
        p.edit()
            .putFloat("coins", coinsExact.toFloat())
            .putString("today_date", todayDate)
            .putInt("today_mkcal", todayMkcal)
            .putInt("total_mkcal", totalMkcal)
            .putInt("today_steps", todaySteps)
            .putLong("last_active_ms", lastActiveMs)
            .putLong("last_tick_ms", lastTickMs)
            .putString("suzu_note", suzuNote)
            .putString("buildings_json", bObj.toString())
            .putString("upgrades_json", uArr.toString())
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
            coinsExact += earned
        }
        publishLocked(ctx)
        return earned
    }

    @Synchronized
    fun buyLocal(ctx: Context, kind: String, id: String): Result<String> {
        init(ctx)
        tickIdleLocked()
        if (kind == "building") {
            val b = BUILDINGS.find { it.id == id } ?: return Result.failure(Exception("Unknown building"))
            val lv = levels[id] ?: 0
            val cost = nextBuildingCost(b, lv)
            if (coinsExact < cost) return Result.failure(Exception("Need ¤$cost Sparks!"))
            coinsExact -= cost
            levels[id] = lv + 1
            suzuNote = "Yay!! We built ${b.name} Lv.${lv + 1} on my island!"
        } else {
            val u = UPGRADES.find { it.id == id } ?: return Result.failure(Exception("Unknown gear"))
            if (upgrades.contains(id)) return Result.failure(Exception("Already unlocked"))
            if (coinsExact < u.cost) return Result.failure(Exception("Need ¤${u.cost} Sparks!"))
            coinsExact -= u.cost
            upgrades.add(id)
            suzuNote = "Equipped ${u.name}! Calorie Sparks supercharged!"
        }
        publishLocked(ctx)
        return Result.success(suzuNote)
    }

    @Synchronized
    private fun applyRemoteWorld(ctx: Context, w: JSONObject) {
        coinsExact = max(coinsExact, w.optDouble("coins", coinsExact))
        todayMkcal = max(todayMkcal, w.optInt("today_kcal", 0) * 1000 + w.optInt("frac_mkcal", 0))
        totalMkcal = max(totalMkcal, w.optInt("total_kcal", 0) * 1000)
        todaySteps = max(todaySteps, w.optInt("today_steps", todaySteps))
        val note = w.optString("last_suzu_note", "")
        if (note.isNotBlank()) suzuNote = note
        w.optJSONArray("buildings")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val id = item.getString("id")
                val lv = item.getInt("level")
                if (lv > (levels[id] ?: 0)) levels[id] = lv
            }
        }
        w.optJSONArray("upgrades")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                if (item.optBoolean("owned", false)) upgrades.add(item.getString("id"))
            }
        }
        publishLocked(ctx)
    }

    @Synchronized
    private fun overwriteFromRemoteBuy(ctx: Context, w: JSONObject) {
        coinsExact = w.optDouble("coins", coinsExact)
        val note = w.optString("last_suzu_note", "")
        if (note.isNotBlank()) suzuNote = note
        w.optJSONArray("buildings")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val lv = item.getInt("level")
                if (lv > 0) levels[item.getString("id")] = lv
            }
        }
        w.optJSONArray("upgrades")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                if (item.optBoolean("owned", false)) upgrades.add(item.getString("id"))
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
                j.optJSONObject("world")?.let { applyRemoteWorld(ctx, it) }
                "Synced Watch MAC ($mac) & Suzu Sanctuary from Tailscale!"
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
                    j.optJSONObject("world")?.let { applyRemoteWorld(ctx, it) }
                }
            }
        }
    }

    suspend fun buyItem(ctx: Context, kind: String, id: String): Result<String> = withContext(Dispatchers.IO) {
        val base = getTailscaleUrl(ctx)
        if (base.isNotBlank()) {
            val remote = runCatching {
                val body = JSONObject().put("kind", kind).put("id", id).toString()
                    .toRequestBody("application/json".toMediaType())
                val req = Request.Builder().url("$base/v1/buy").post(body).build()
                http.newCall(req).execute().use { resp ->
                    val j = JSONObject(resp.body?.string() ?: "{}")
                    if (!resp.isSuccessful) throw Exception(j.optString("detail", "Purchase failed"))
                    j.optJSONObject("world")?.let { overwriteFromRemoteBuy(ctx, it) }
                    state.value.suzuNote
                }
            }
            if (remote.isSuccess) return@withContext remote
        }
        buyLocal(ctx, kind, id)
    }

    suspend fun askSuzuAi(ctx: Context, prompt: String, bpm: Int = state.value.bpm): Pair<String, String> =
        withContext(Dispatchers.IO) {
            val base = getTailscaleUrl(ctx)
            if (base.isNotBlank()) {
                runCatching {
                    val body = JSONObject().put("prompt", prompt).put("bpm", bpm).toString()
                        .toRequestBody("application/json".toMediaType())
                    val req = Request.Builder().url("$base/v1/suzu/chat").post(body).build()
                    http.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val j = JSONObject(resp.body?.string() ?: "{}")
                            j.optJSONObject("world")?.let { applyRemoteWorld(ctx, it) }
                            val full = j.optString("reply", "")
                            val wline = j.optString("watch_line", full.take(72))
                            if (full.isNotBlank()) return@withContext full to wline
                        }
                    }
                }
            }
            val s = state.value
            val nextB = BUILDINGS.firstOrNull { (s.buildingLevels[it.id] ?: 0) == 0 } ?: BUILDINGS.last()
            val fallback = "You're at ${s.todayKcal} kcal & ¤${s.coins}! Keep moving so we can unlock ${nextB.name}!"
            synchronized(this@WorldEngine) {
                suzuNote = fallback
                publishLocked(ctx)
            }
            fallback to fallback.take(72)
        }
}
