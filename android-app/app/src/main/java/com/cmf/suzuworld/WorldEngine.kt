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
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

data class BuildingDef(
    val id: String,
    val realm: Int,
    val tier: Int,
    val name: String,
    val baseCost: Double,
    val cps: Double,
    val desc: String
)

data class UpgradeDef(
    val id: String,
    val tier: Int,
    val name: String,
    val baseCost: Double,
    val costScale: Double,
    val maxLevel: Int,
    val kcalPct: Int,
    val cpsPct: Int,
    val globalMult: Double = 1.0,
    val desc: String
)

data class DiaryEntry(
    val ts: String,
    val title: String,
    val costFmt: String,
    val reason: String
)

data class WorldSnapshot(
    val suzuPurse: Double = 30.0,
    val suzuPurseFmt: String = "30",
    val playerSparks: Double = 30.0,
    val playerSparksFmt: String = "30",
    val coins: Int = 30, // Capped u32-safe value for Watch S1S sync
    val todayKcal: Int = 0,
    val totalKcal: Int = 0,
    val todaySteps: Int = 0,
    val bpm: Int = 0,
    val worldTier: Int = 0,
    val highestRealm: Int = 1,
    val realmName: String = "Realm I • Twilight Sanctuary",
    val astralStars: Int = 0,
    val claimableStars: Int = 0,
    val multX100: Int = 100,
    val cpsFmt: String = "0.3",
    val cpsX10: Int = 3,
    val overdrive: Boolean = false,
    val coinsPerKcalFmt: String = "5",
    val activeOutfit: String = "cyber_hoodie",
    val ownedPets: List<String> = emptyList(),
    val suzuNote: String = "Swipe & pinch-zoom our Floating Archipelago! Buy Upgrades (⚡) while my AI builds across 5 Realms!",
    val buildingLevels: Map<String, Int> = mapOf("loft" to 1),
    val upgradeLevels: Map<String, Int> = emptyMap(),
    val aiDecorStyles: List<String> = emptyList(),
    val buildDiary: List<DiaryEntry> = emptyList()
)

object WorldEngine {
    private const val PREF_FILE = "suzu_world_prefs_v2"

    fun fmtNum(v: Double): String {
        if (v < 1_000.0) return floor(v).toLong().toString()
        val units = listOf("Qa" to 1e15, "T" to 1e12, "B" to 1e9, "M" to 1e6, "K" to 1e3)
        for ((u, t) in units) {
            if (v >= t) {
                val s = v / t
                return when {
                    s < 10.0 -> String.format(Locale.US, "%.2f%s", s, u)
                    s < 100.0 -> String.format(Locale.US, "%.1f%s", s, u)
                    else -> "${s.toLong()}$u"
                }
            }
        }
        return floor(v).toLong().toString()
    }

    val REALM_NAMES = mapOf(
        1 to "Realm I • Twilight Sanctuary",
        2 to "Realm II • Sakura Sky-Harbor",
        3 to "Realm III • Neon Astral Ring",
        4 to "Realm IV • Cosmic Starforge",
        5 to "Realm V • Eternal Singularity"
    )

    val BUILDINGS = listOf(
        BuildingDef("loft", 1, 0, "Cozy Cyber-Loft", 40.0, 0.3, "Multi-story neo-Tokyo loft with warm windows & holo-dish."),
        BuildingDef("ramen", 1, 1, "Midnight Ramen Stall", 95.0, 0.8, "Curved-eave noodle bar with red noren curtains & tonkotsu steam."),
        BuildingDef("garden", 1, 2, "Neon Bonsai Shrine", 260.0, 2.2, "Crimson Torii gate & glowing sakura bonsai shedding pink petals."),
        BuildingDef("arcade", 1, 3, "Retro Pixel Arcade", 720.0, 5.5, "Neon-marquee game center packed with CRT cabinets."),
        BuildingDef("onsen", 1, 4, "Misty Sky Onsen", 2_100.0, 14.0, "Cliffside turquoise mineral spring framed by mossy boulders."),
        BuildingDef("observatory", 1, 5, "Starlight Observatory", 6_400.0, 35.0, "Ribbed silver dome aiming a brass refractor telescope into space."),
        BuildingDef("castle", 1, 6, "Floating Sky Castle", 20_000.0, 95.0, "Gothic-cyber spire citadel on the upper sanctuary terrace."),
        // Realm 2
        BuildingDef("airship_dock", 2, 7, "Sky-Whale Airship Dock", 180_000.0, 320.0, "Harbor pier launching lantern-lit airships across the clouds!"),
        BuildingDef("cat_cafe", 2, 8, "Cyber-Neko Boba Café", 750_000.0, 1_100.0, "Pastel cat-ear patisserie brewing galaxy boba & espresso."),
        BuildingDef("synth_stage", 2, 9, "Hologram Idol Stage", 3_200_000.0, 3_800.0, "Amphitheater projecting twin-beam cyan concert lasers."),
        BuildingDef("mecha_bay", 2, 10, "Valkyrie Mecha Hangar", 14_000_000.0, 13_500.0, "Gantry bay housing Suzu's pastel-armored guardian mech!"),
        BuildingDef("cloud_greenhouse", 2, 11, "Bioluminescent Biodome", 55_000_000.0, 46_000.0, "Geodesic crystal conservatory growing glowing moon-orchids."),
        // Realm 3
        BuildingDef("monorail", 3, 12, "Starlight Sky-Monorail", 240_000_000.0, 165_000.0, "Levitating light-train gliding across bridges between islands!"),
        BuildingDef("zero_g_dojo", 3, 13, "Zero-G Hyperbolic Dojo", 1_100_000_000.0, 620_000.0, "Anti-gravity training sphere for 10G cardio flips."),
        BuildingDef("akashic_archive", 3, 14, "Akashic Holo-Library", 4_800_000_000.0, 2_300_000.0, "Floating crystal archive storing every workout & star chart."),
        BuildingDef("aurora_lighthouse", 3, 15, "Planetary Aurora Spire", 21_000_000_000.0, 8_800_000.0, "Beams shimmering emerald & violet aurora curtains across the sky!"),
        BuildingDef("lunar_palace", 3, 16, "Moon-Rabbit Torii Palace", 95_000_000_000.0, 34_000_000.0, "Celestial silver pavilion beneath the crescent moon."),
        // Realm 4 & 5
        BuildingDef("chrono_clocktower", 4, 17, "Astral Clockwork Tower", 450_000_000_000.0, 135_000_000.0, "Giant golden astrolabe gears bending time around the islands."),
        BuildingDef("star_forge", 4, 18, "Miniature Sun Reactor", 2_400_000_000_000.0, 560_000_000.0, "Cradles a warm captive dwarf star bathing the sky in gold."),
        BuildingDef("world_tree", 4, 19, "Yggdrasil Fiber-Tree", 15_000_000_000_000.0, 2_500_000_000.0, "Colossal cosmic sakura-oak whose glowing roots cradle every island!"),
        BuildingDef("nebula_onsen", 4, 20, "Milky-Way Starlight Bath", 90_000_000_000_000.0, 11_000_000_000.0, "Liquid-starlight infinity pool overlooking swirling galaxies."),
        BuildingDef("dyson_sanctuary", 5, 21, "Eternal Dyson Halo", 600_000_000_000_000.0, 55_000_000_000.0, "Crowning orbital ring of pure starlight surrounding Suzu's universe!")
    )

    val UPGRADES = listOf(
        UpgradeDef("kinetic_lace", 1, "Kinetic Lace-Ups", 25.0, 1.38, 50, 20, 6, 1.0, "+20% calorie payout & +6% island income per level."),
        UpgradeDef("pulse_band", 1, "Wrist Pulse Amplifier", 75.0, 1.40, 50, 35, 10, 1.0, "+35% calorie payout & +10% island income per level."),
        UpgradeDef("step_dynamo", 1, "Pocket Step Dynamo", 220.0, 1.42, 50, 55, 16, 1.0, "+55% calorie payout & +16% island income per level."),
        UpgradeDef("electrolyte_drip", 1, "Yuzu Electrolyte Mixer", 680.0, 1.44, 50, 90, 25, 1.0, "+90% calorie payout & +25% island income per level."),
        UpgradeDef("cardio_turbine", 1, "Cardio Aura Turbine", 2_400.0, 1.46, 50, 145, 40, 1.0, "+145% calorie payout & +40% island income per level."),
        UpgradeDef("quantum_furnace", 1, "Quantum Metabolic Core", 9_500.0, 1.48, 50, 240, 65, 1.0, "+240% calorie payout & +65% island income per level."),

        UpgradeDef("antigrav_soles", 2, "Anti-Grav Running Blades", 45_000.0, 1.48, 50, 400, 110, 1.0, "+400% calorie payout & +110% island income per level."),
        UpgradeDef("biorhythm_link", 2, "Bio-Rhythm Neural Link", 260_000.0, 1.50, 50, 700, 190, 1.0, "+700% calorie payout & +190% island income per level."),
        UpgradeDef("wind_sails", 2, "Sky-Whale Wind Sails", 1_600_000.0, 1.52, 50, 1250, 340, 1.0, "+1,250% calorie payout & +340% island income per level."),
        UpgradeDef("plasma_condenser", 2, "Plasma Sweat Condenser", 11_000_000.0, 1.54, 50, 2200, 600, 1.0, "+2,200% calorie payout & +600% island income per level."),
        UpgradeDef("mecha_stride", 2, "Valkyrie Exo-Stride", 85_000_000.0, 1.55, 50, 4000, 1100, 1.0, "+4,000% calorie payout & +1,100% island income per level."),

        UpgradeDef("zerog_matrix", 3, "Zero-G Treadmill Matrix", 650_000_000.0, 1.56, 50, 7500, 2000, 1.0, "+7,500% calorie payout & +2,000% island income per level."),
        UpgradeDef("lunar_heart", 3, "Lunar Tidal Heart Engine", 5_500_000_000.0, 1.58, 50, 14000, 3800, 1.0, "+14,000% calorie payout & +3,800% island income per level."),
        UpgradeDef("chrono_cadence", 3, "Chrono-Cadence Coil", 48_000_000_000.0, 1.60, 50, 28000, 7200, 1.0, "+28,000% calorie payout & +7,200% island income per level."),
        UpgradeDef("solar_reactor", 3, "Solar-Flare Calorie Core", 450_000_000_000.0, 1.62, 50, 55000, 15000, 1.0, "+55,000% calorie payout & +15,000% island income per level."),
        UpgradeDef("yggdrasil_root", 3, "Yggdrasil Vitality Conduit", 5_000_000_000_000.0, 1.65, 50, 120000, 32000, 1.0, "+120,000% calorie payout & +32,000% island income per level."),

        // Milestones & Synergies
        UpgradeDef("ms_zone2", 1, "Zone-2 Fat-Burn Mastery", 150.0, 1.0, 1, 50, 25, 1.25, "Milestone: 1.25x ALL Sparks & Purse income!"),
        UpgradeDef("ms_matcha", 1, "Matcha Overdrive Engine", 1_200.0, 1.0, 1, 100, 50, 1.35, "Milestone: 1.35x ALL Sparks & Purse income!"),
        UpgradeDef("ms_frenzy", 1, "Frenzy Heartbeat Halo", 8_500.0, 1.0, 1, 180, 80, 1.50, "Milestone: 1.5x ALL Sparks & Purse income!"),
        UpgradeDef("ms_antigrav", 2, "Sky-Harbor Charter", 95_000.0, 1.0, 1, 250, 120, 1.60, "Milestone: 1.6x ALL income & opens Sky-Harbor trade winds!"),
        UpgradeDef("ms_kcal_syn1", 2, "Sweat Equity Protocol", 850_000.0, 1.0, 1, 400, 150, 1.75, "Synergy: 1.75x ALL income + +1% per 10 lifetime kcal burned!"),
        UpgradeDef("ms_boba_rush", 2, "Galaxy Boba Rush", 6_500_000.0, 1.0, 1, 600, 250, 1.85, "Milestone: 1.85x ALL Sparks & Purse income!"),
        UpgradeDef("ms_mecha_sync", 2, "Valkyrie Neural Overclock", 45_000_000.0, 1.0, 1, 900, 400, 2.00, "Milestone: DOUBLES (2.0x) ALL Sparks & Purse income!"),
        UpgradeDef("ms_step_syn", 3, "Marathon Pilgrim Blessing", 320_000_000.0, 1.0, 1, 1500, 600, 2.10, "Synergy: 2.1x ALL income + +1% per 250 lifetime steps!"),
        UpgradeDef("ms_astral_rail", 3, "Astral Hyper-Express Pass", 2_800_000_000.0, 1.0, 1, 2500, 1000, 2.25, "Milestone: 2.25x ALL Sparks & Purse income!"),
        UpgradeDef("ms_aurora_crown", 3, "Aurora Borealis Resonator", 24_000_000_000.0, 1.0, 1, 4500, 1800, 2.50, "Milestone: 2.5x ALL Sparks & Purse income!"),
        UpgradeDef("ms_lunar_nectar", 4, "Moon-Rabbit Elixir", 210_000_000_000.0, 1.0, 1, 8000, 3200, 2.75, "Milestone: 2.75x ALL Sparks & Purse income!"),
        UpgradeDef("ms_star_heart", 4, "Stellar Core Ignition", 1_800_000_000_000.0, 1.0, 1, 15000, 6000, 3.00, "Milestone: TRIPLES (3.0x) ALL Sparks & Purse income!"),
        UpgradeDef("ms_world_sap", 4, "Yggdrasil Dewdrop", 18_000_000_000_000.0, 1.0, 1, 30000, 12000, 3.50, "Milestone: 3.5x ALL Sparks & Purse income!"),
        UpgradeDef("ms_singularity", 5, "Eternal Dyson Resonance", 150_000_000_000_000.0, 1.0, 1, 75000, 30000, 5.00, "Endgame Milestone: 5.0x ALL Sparks & Purse income!")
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
    private var lifetimeEarned: Double = 60.0
    private var astralStars: Int = 0
    private var todayMkcal: Int = 0
    private var totalMkcal: Int = 0
    private var todaySteps: Int = 0
    private var totalSteps: Int = 0
    private var lastBpm: Int = 0
    private var lastActiveMs: Long = 0L
    private var lastTickMs: Long = System.currentTimeMillis()
    private var todayDate: String = todayKey()
    private var activeOutfit: String = "cyber_hoodie"
    private val ownedPets = mutableListOf<String>()
    private val bLevels = mutableMapOf("loft" to 1)
    private val uLevels = mutableMapOf<String, Int>()
    private val aiDecors = mutableListOf<String>()
    private val diary = mutableListOf<DiaryEntry>()
    private var suzuNote: String = "Swipe & pinch-zoom our Floating Archipelago! Buy Upgrades (⚡) while my AI builds across 5 Realms!"
    private var initialized = false

    fun log(msg: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        logs.value = (logs.value + "[$ts] $msg").takeLast(60)
    }

    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun nextBuildingCost(b: BuildingDef, lv: Int): Double = b.baseCost * 1.36.pow(lv.toDouble())
    fun nextUpgradeCost(u: UpgradeDef, lv: Int): Double = u.baseCost * u.costScale.pow(lv.toDouble())

    @Synchronized
    fun init(ctx: Context) {
        if (initialized) return
        val p = ctx.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
        suzuPurseExact = p.getString("suzu_purse_d", null)?.toDoubleOrNull() ?: p.getFloat("suzu_purse", 30f).toDouble()
        playerSparksExact = p.getString("player_sparks_d", null)?.toDoubleOrNull() ?: p.getFloat("player_sparks", 30f).toDouble()
        lifetimeEarned = p.getString("lifetime_d", null)?.toDoubleOrNull() ?: (suzuPurseExact + playerSparksExact)
        astralStars = p.getInt("astral_stars", 0)
        todayDate = p.getString("today_date", todayKey()) ?: todayKey()
        todayMkcal = p.getInt("today_mkcal", 0)
        totalMkcal = p.getInt("total_mkcal", 0)
        todaySteps = p.getInt("today_steps", 0)
        totalSteps = p.getInt("total_steps", todaySteps)
        lastActiveMs = p.getLong("last_active_ms", 0L)
        lastTickMs = p.getLong("last_tick_ms", System.currentTimeMillis())
        activeOutfit = p.getString("active_outfit", "cyber_hoodie") ?: "cyber_hoodie"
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
            val arr = JSONArray(p.getString("pets_json", "[]") ?: "[]")
            ownedPets.clear()
            for (i in 0 until arr.length()) ownedPets.add(arr.getString(i))
        }
        runCatching {
            val arr = JSONArray(p.getString("diary_json", "[]") ?: "[]")
            diary.clear()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                diary.add(DiaryEntry(o.optString("ts"), o.optString("title"), o.optString("costFmt", o.optInt("cost").toString()), o.optString("reason")))
            }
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
        val dtSec = ((now - lastTickMs).coerceIn(0L, 43_200_000L)) / 1000.0
        lastTickMs = now
        val (_, cps, _, _) = calcRatesLocked()
        if (dtSec > 0.05 && cps > 0.0) {
            val gain = cps * dtSec
            suzuPurseExact += gain
            playerSparksExact += gain
            lifetimeEarned += gain
        }
    }

    private data class RateBundle(val coinsPerKcal: Double, val effCps: Double, val tier: Int, val realm: Int)

    private fun calcRatesLocked(): RateBundle {
        var rawCps = 0.0
        var tier = 0
        var realm = 1
        for (b in BUILDINGS) {
            val lv = bLevels[b.id] ?: 0
            if (lv > 0) {
                tier = max(tier, b.tier)
                realm = max(realm, b.realm)
                rawCps += b.cps * lv
            }
        }
        var kcalPct = 0
        var cpsPct = 0
        var globalMult = 1.0
        for (u in UPGRADES) {
            val lv = uLevels[u.id] ?: 0
            if (lv > 0) {
                kcalPct += u.kcalPct * lv
                cpsPct += u.cpsPct * lv
                if (u.globalMult > 1.0) globalMult *= u.globalMult
            }
        }
        if ((uLevels["ms_kcal_syn1"] ?: 0) > 0) globalMult *= 1.0 + ((totalMkcal / 1000) / 10.0) * 0.01
        if ((uLevels["ms_step_syn"] ?: 0) > 0) globalMult *= 1.0 + (totalSteps / 250.0) * 0.01
        globalMult *= 1.0 + ownedPets.size * 0.55
        globalMult *= 1.0 + astralStars * 1.0

        val overdrive = (System.currentTimeMillis() - lastActiveMs) < 1_200_000L
        val actFactor = if (overdrive) 3.0 else 0.24
        val effCps = rawCps * (1.0 + cpsPct / 100.0) * globalMult * actFactor
        val cpk = 5.0 * (1.0 + kcalPct / 100.0) * globalMult
        return RateBundle(cpk, effCps, tier, realm)
    }

    private fun potentialStars(): Int {
        if (lifetimeEarned < 50_000_000.0) return 0
        return floor((lifetimeEarned / 25_000_000.0).pow(0.42)).toInt()
    }

    private fun publishLocked(ctx: Context) {
        val rb = calcRatesLocked()
        val overdrive = (System.currentTimeMillis() - lastActiveMs) < 1_200_000L
        val watchSafeCoins = min(999_999_999.0, floor(suzuPurseExact)).toInt()
        val multWatch = min(65000.0, max(100.0, (rb.coinsPerKcal / 5.0) * 100.0)).roundToInt()
        val cpsWatch = min(65000.0, rb.effCps * 10.0).roundToInt()
        val claimable = max(0, potentialStars() - astralStars)

        val snap = WorldSnapshot(
            suzuPurse = suzuPurseExact,
            suzuPurseFmt = fmtNum(suzuPurseExact),
            playerSparks = playerSparksExact,
            playerSparksFmt = fmtNum(playerSparksExact),
            coins = watchSafeCoins,
            todayKcal = todayMkcal / 1000,
            totalKcal = totalMkcal / 1000,
            todaySteps = todaySteps,
            bpm = lastBpm,
            worldTier = rb.tier,
            highestRealm = rb.realm,
            realmName = REALM_NAMES[rb.realm] ?: REALM_NAMES[1]!!,
            astralStars = astralStars,
            claimableStars = claimable,
            multX100 = multWatch,
            cpsFmt = fmtNum(rb.effCps),
            cpsX10 = cpsWatch,
            overdrive = overdrive,
            coinsPerKcalFmt = fmtNum(rb.coinsPerKcal),
            activeOutfit = activeOutfit,
            ownedPets = ownedPets.toList(),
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
        val pArr = JSONArray().also { a -> ownedPets.forEach { a.put(it) } }
        val dArr = JSONArray().also { arr ->
            diary.take(20).forEach { d ->
                arr.put(JSONObject().put("ts", d.ts).put("title", d.title).put("costFmt", d.costFmt).put("reason", d.reason))
            }
        }
        p.edit()
            .putString("suzu_purse_d", suzuPurseExact.toString())
            .putString("player_sparks_d", playerSparksExact.toString())
            .putString("lifetime_d", lifetimeEarned.toString())
            .putInt("astral_stars", astralStars)
            .putString("today_date", todayDate)
            .putInt("today_mkcal", todayMkcal)
            .putInt("total_mkcal", totalMkcal)
            .putInt("today_steps", todaySteps)
            .putInt("total_steps", totalSteps)
            .putLong("last_active_ms", lastActiveMs)
            .putLong("last_tick_ms", lastTickMs)
            .putString("active_outfit", activeOutfit)
            .putString("suzu_note", suzuNote)
            .putString("buildings_json", bObj.toString())
            .putString("upgrades_json", uObj.toString())
            .putString("pets_json", pArr.toString())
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
            totalSteps += max(0, deltaSteps)
            val rb = calcRatesLocked()
            earned = (totalAdd / 1000.0) * rb.coinsPerKcal * hrZoneMult(bpm)
            suzuPurseExact += earned
            playerSparksExact += earned
            lifetimeEarned += earned
        }
        publishLocked(ctx)
        return earned
    }

    @Synchronized
    private fun buyUpgradeLocal(ctx: Context, upgradeId: String, giftToSuzu: Double): Result<String> {
        init(ctx)
        tickIdleLocked()
        if (giftToSuzu > 0.0) {
            val amt = min(playerSparksExact, giftToSuzu)
            if (amt <= 0.0) return Result.failure(Exception("No ⚡ Sparks to gift!"))
            playerSparksExact -= amt
            suzuPurseExact += amt
            suzuNote = "Yay!! Thank you for gifting +¤${fmtNum(amt)} into my Purse!!"
            publishLocked(ctx)
            return Result.success(suzuNote)
        }
        val u = UPGRADES.find { it.id == upgradeId } ?: return Result.failure(Exception("Unknown upgrade"))
        val lv = uLevels[upgradeId] ?: 0
        if (lv >= u.maxLevel) return Result.failure(Exception("Already MAXED!"))
        val cost = nextUpgradeCost(u, lv)
        if (playerSparksExact < cost) return Result.failure(Exception("Need ⚡${fmtNum(cost)} Sparks!"))
        playerSparksExact -= cost
        uLevels[upgradeId] = lv + 1
        suzuNote = "Unlocked ${u.name} Lv.${lv + 1}! Calorie Sparks surging!"
        publishLocked(ctx)
        return Result.success(suzuNote)
    }

    @Synchronized
    private fun applyRemoteWorld(ctx: Context, w: JSONObject) {
        suzuPurseExact = w.optDouble("suzu_purse", suzuPurseExact)
        playerSparksExact = w.optDouble("player_sparks", playerSparksExact)
        astralStars = w.optInt("astral_stars", astralStars)
        todayMkcal = max(todayMkcal, w.optInt("today_kcal", 0) * 1000 + w.optInt("frac_mkcal", 0))
        totalMkcal = max(totalMkcal, w.optInt("total_kcal", 0) * 1000)
        todaySteps = max(todaySteps, w.optInt("today_steps", todaySteps))
        activeOutfit = w.optString("active_outfit", activeOutfit)
        val note = w.optString("last_suzu_note", "")
        if (note.isNotBlank()) suzuNote = note

        w.optJSONArray("owned_pets")?.let { arr ->
            ownedPets.clear()
            for (i in 0 until arr.length()) ownedPets.add(arr.getString(i))
        }
        w.optJSONArray("buildings")?.let { arr ->
            bLevels.clear()
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val lv = item.getInt("level")
                if (lv > 0) bLevels[item.getString("id")] = lv
            }
        }
        w.optJSONArray("upgrades")?.let { arr ->
            uLevels.clear()
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val lv = item.optInt("level", 0)
                if (lv > 0) uLevels[item.getString("id")] = lv
            }
        }
        w.optJSONArray("ai_decors")?.let { arr ->
            aiDecors.clear()
            for (i in 0 until arr.length()) aiDecors.add(arr.getJSONObject(i).optString("style", "sakura"))
        }
        w.optJSONArray("build_diary")?.let { arr ->
            if (arr.length() > 0) {
                diary.clear()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    diary.add(DiaryEntry(o.optString("ts"), o.optString("title"), o.optString("cost_fmt", ""), o.optString("reason")))
                }
            }
        }
        lifetimeEarned = max(lifetimeEarned, suzuPurseExact + playerSparksExact)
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
                saveConnectionPrefs(ctx, clean, j.optString("watch_mac", ""), j.optString("channel_key_hex", ""))
                j.optJSONObject("world")?.let { applyRemoteWorld(ctx, it) }
                "Synced 5-Realm Archipelago & Watch Key from Tailscale!"
            }
        }
    }

    suspend fun syncWithServer(ctx: Context, deltaMkcal: Int, deltaSteps: Int, bpm: Int) = withContext(Dispatchers.IO) {
        val base = getTailscaleUrl(ctx)
        if (base.isBlank()) return@withContext
        runCatching {
            val body = JSONObject().put("delta_mkcal", deltaMkcal).put("delta_steps", deltaSteps).put("bpm", bpm)
                .toString().toRequestBody("application/json".toMediaType())
            val req = Request.Builder().url("$base/v1/sync").post(body).build()
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    JSONObject(resp.body?.string() ?: "{}").optJSONObject("world")?.let { applyRemoteWorld(ctx, it) }
                }
            }
        }
    }

    suspend fun buyUpgrade(ctx: Context, upgradeId: String, giftToSuzu: Double = 0.0): Result<String> =
        withContext(Dispatchers.IO) {
            val base = getTailscaleUrl(ctx)
            if (base.isNotBlank()) {
                val remote = runCatching {
                    val body = JSONObject().put("upgrade_id", upgradeId).put("gift_to_suzu", giftToSuzu)
                        .toString().toRequestBody("application/json".toMediaType())
                    val req = Request.Builder().url("$base/v1/buy-upgrade").post(body).build()
                    http.newCall(req).execute().use { resp ->
                        val j = JSONObject(resp.body?.string() ?: "{}")
                        if (!resp.isSuccessful) throw Exception(j.optString("detail", "Upgrade failed"))
                        j.optJSONObject("world")?.let { applyRemoteWorld(ctx, it) }
                        state.value.suzuNote
                    }
                }
                if (remote.isSuccess) return@withContext remote
            }
            buyUpgradeLocal(ctx, upgradeId, giftToSuzu)
        }

    suspend fun ascend(ctx: Context): Result<String> = withContext(Dispatchers.IO) {
        val base = getTailscaleUrl(ctx)
        if (base.isBlank()) return@withContext Result.failure(Exception("Connect Tailscale first to Ascend!"))
        runCatching {
            val req = Request.Builder().url("$base/v1/ascend")
                .post("{}".toRequestBody("application/json".toMediaType())).build()
            http.newCall(req).execute().use { resp ->
                val j = JSONObject(resp.body?.string() ?: "{}")
                if (!resp.isSuccessful) throw Exception(j.optString("detail", "Ascension not ready"))
                j.optJSONObject("world")?.let { applyRemoteWorld(ctx, it) }
                state.value.suzuNote
            }
        }
    }

    suspend fun triggerSuzuAiBuild(ctx: Context): Result<String> = withContext(Dispatchers.IO) {
        val base = getTailscaleUrl(ctx)
        if (base.isBlank()) return@withContext Result.failure(Exception("Connect Tailscale in Watch tab first!"))
        runCatching {
            val req = Request.Builder().url("$base/v1/suzu/build")
                .post("{}".toRequestBody("application/json".toMediaType())).build()
            http.newCall(req).execute().use { resp ->
                val j = JSONObject(resp.body?.string() ?: "{}")
                if (!resp.isSuccessful) throw Exception(j.optString("detail", "AI build failed"))
                j.optJSONObject("world")?.let { applyRemoteWorld(ctx, it) }
                j.optString("message", state.value.suzuNote)
            }
        }
    }

    suspend fun askSuzuAi(ctx: Context, prompt: String, bpm: Int = state.value.bpm): Pair<String, String> =
        withContext(Dispatchers.IO) {
            val base = getTailscaleUrl(ctx)
            if (base.isNotBlank()) {
                runCatching {
                    val body = JSONObject().put("prompt", prompt).put("bpm", bpm).put("try_world_upgrade", true)
                        .toString().toRequestBody("application/json".toMediaType())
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
            val fallback = "We're in ${s.realmName} with ¤${s.suzuPurseFmt}! Keep burning calories!"
            fallback to fallback.take(72)
        }
}
