package com.cmf.suzuworld

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var coinsTv: TextView
    private lateinit var kcalTv: TextView
    private lateinit var rateTv: TextView
    private lateinit var suzuSpeechTv: TextView
    private lateinit var islandView: IslandCanvasView
    private lateinit var tabContent: LinearLayout
    private val tabButtons = mutableListOf<Button>()
    private var currentTab = 0 // 0=Buildings, 1=Gear, 2=Suzu AI, 3=Watch & Sync

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WorldEngine.init(this)
        requestNeededPermissions()

        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#080B14"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // 1. Sleek Top Telemetry Bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(px(16), px(14), px(16), px(10))
            gravity = Gravity.CENTER_VERTICAL
        }
        coinsTv = TextView(this).apply {
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FFD166"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val rightStats = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        kcalTv = TextView(this).apply {
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F1F5F9"))
        }
        rateTv = TextView(this).apply {
            textSize = 11.5f
            setTextColor(Color.parseColor("#38BDF8"))
        }
        rightStats.addView(kcalTv)
        rightStats.addView(rateTv)
        topBar.addView(coinsTv)
        topBar.addView(rightStats)
        root.addView(topBar)

        // 2. Hero Animated Floating Cyber-Island Canvas!
        islandView = IslandCanvasView(this) {
            val earned = WorldEngine.recordLocalBurn(this, 45, 0, 0)
            val label = if (earned >= 0.9) "+¤${earned.toInt()}" else "+kcal!"
            islandView.spawnFloater(label)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(228)).apply {
                setMargins(px(14), 0, px(14), px(8))
            }
            background = roundedBg("#0F172A", "#25324D", px(16))
            clipToOutline = true
        }
        root.addView(islandView)

        // 3. Suzu Live Speech Bubble Banner
        suzuSpeechTv = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#E2E8F0"))
            setPadding(px(14), px(10), px(14), px(10))
            background = roundedBg("#131B2E", "#2D3B59", px(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(px(14), 0, px(14), px(10))
            }
        }
        root.addView(suzuSpeechTv)

        // 4. 4-Tab Navigation Strip
        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(px(14), 0, px(14), px(8))
        }
        val labels = listOf("Island", "Gear", "Suzu AI", "Watch")
        labels.forEachIndexed { idx, title ->
            val b = Button(this).apply {
                text = title
                isAllCaps = false
                textSize = 13f
                layoutParams = LinearLayout.LayoutParams(0, px(38), 1f).apply {
                    if (idx > 0) leftMargin = px(6)
                }
                setOnClickListener {
                    currentTab = idx
                    updateTabStyles()
                    renderActiveTab()
                }
            }
            tabButtons.add(b)
            navRow.addView(b)
        }
        root.addView(navRow)

        // 5. Scrollable Tab Content Area
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        tabContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(14), px(4), px(14), px(28))
        }
        scroll.addView(tabContent)
        root.addView(scroll)

        setContentView(root)
        updateTabStyles()

        // Observe World State
        lifecycleScope.launch {
            WorldEngine.state.collect { snap ->
                islandView.snapshot = snap
                coinsTv.text = "¤ ${snap.coins}"
                val bpmPart = if (snap.bpm > 0) " • ♥ ${snap.bpm}" else ""
                kcalTv.text = "${snap.todayKcal} kcal • ${snap.todaySteps} steps$bpmPart"
                val od = if (snap.overdrive) " 🔥2.5x" else ""
                rateTv.text = "+¤${snap.coinsPerKcal}/kcal • ${snap.cps} ¤/s$od"
                suzuSpeechTv.text = "Suzu: \"${snap.suzuNote}\""
                if (currentTab == 0 || currentTab == 1) {
                    renderActiveTab()
                }
            }
        }

        // 1 Hz Idle Coin Ticker while UI open
        lifecycleScope.launch {
            while (isActive) {
                delay(1000L)
                WorldEngine.tickIdle(this@MainActivity)
            }
        }

        renderActiveTab()
    }

    private fun roundedBg(fillHex: String, strokeHex: String, radiusPx: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx.toFloat()
            setColor(Color.parseColor(fillHex))
            setStroke(2, Color.parseColor(strokeHex))
        }

    private fun updateTabStyles() {
        val dp = resources.displayMetrics.density
        val r = (10 * dp).toInt()
        tabButtons.forEachIndexed { idx, btn ->
            if (idx == currentTab) {
                btn.background = roundedBg("#FF5A36", "#FF785A", r)
                btn.setTextColor(Color.WHITE)
            } else {
                btn.background = roundedBg("#131929", "#243049", r)
                btn.setTextColor(Color.parseColor("#94A3B8"))
            }
        }
    }

    private fun renderActiveTab() {
        tabContent.removeAllViews()
        when (currentTab) {
            0 -> renderBuildingsTab()
            1 -> renderGearTab()
            2 -> renderSuzuAiTab()
            3 -> renderWatchSyncTab()
        }
    }

    private fun renderBuildingsTab() {
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val snap = WorldEngine.state.value

        for (b in WorldEngine.BUILDINGS) {
            val lv = snap.buildingLevels[b.id] ?: 0
            val cost = WorldEngine.nextBuildingCost(b, lv)
            val canBuy = snap.coins >= cost

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(14), px(12), px(14), px(12))
                background = roundedBg("#121828", "#222E47", px(13))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = px(9)
                }
            }
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    rightMargin = px(10)
                }
            }
            val title = TextView(this).apply {
                text = "${b.name}  •  Lv.$lv"
                textSize = 14.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
            }
            val sub = TextView(this).apply {
                text = "${b.desc}\n+${b.cps} ¤/s  •  +${b.kcalBonusPct}% Sparks/kcal"
                textSize = 11.8f
                setTextColor(Color.parseColor("#94A3B8"))
            }
            info.addView(title)
            info.addView(sub)

            val buyBtn = Button(this).apply {
                text = "¤ $cost"
                isAllCaps = false
                isEnabled = canBuy
                setTextColor(Color.WHITE)
                background = roundedBg(if (canBuy) "#FF5A36" else "#263147", if (canBuy) "#FF7A5C" else "#334155", px(10))
                setOnClickListener {
                    lifecycleScope.launch {
                        val res = WorldEngine.buyItem(this@MainActivity, "building", b.id)
                        res.onSuccess {
                            islandView.spawnFloater("UPGRADED!")
                            renderActiveTab()
                        }.onFailure {
                            Toast.makeText(this@MainActivity, it.message, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            card.addView(info)
            card.addView(buyBtn)
            tabContent.addView(card)
        }
    }

    private fun renderGearTab() {
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val snap = WorldEngine.state.value

        for (u in WorldEngine.UPGRADES) {
            val owned = snap.ownedUpgrades.contains(u.id)
            val canBuy = !owned && snap.coins >= u.cost

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(14), px(12), px(14), px(12))
                background = roundedBg("#121828", if (owned) "#10B981" else "#222E47", px(13))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = px(9)
                }
            }
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    rightMargin = px(10)
                }
            }
            info.addView(TextView(this).apply {
                text = if (owned) "${u.name}  ✓ Equipped" else u.name
                textSize = 14.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(if (owned) Color.parseColor("#34D399") else Color.WHITE)
            })
            info.addView(TextView(this).apply {
                text = u.desc
                textSize = 12f
                setTextColor(Color.parseColor("#94A3B8"))
            })

            val action = Button(this).apply {
                text = if (owned) "Owned" else "¤ ${u.cost}"
                isAllCaps = false
                isEnabled = canBuy
                setTextColor(Color.WHITE)
                background = roundedBg(
                    when {
                        owned -> "#065F46"
                        canBuy -> "#0284C7"
                        else -> "#263147"
                    },
                    "#334155",
                    px(10)
                )
                setOnClickListener {
                    lifecycleScope.launch {
                        WorldEngine.buyItem(this@MainActivity, "upgrade", u.id)
                            .onSuccess {
                                islandView.spawnFloater("GEAR UP!")
                                renderActiveTab()
                            }
                    }
                }
            }
            card.addView(info)
            card.addView(action)
            tabContent.addView(card)
        }
    }

    private fun renderSuzuAiTab() {
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(16), px(16), px(16))
            background = roundedBg("#121828", "#25324D", px(14))
        }
        card.addView(TextView(this).apply {
            text = "Chat with Suzu (Powered by Spider Mommy Spine)"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        card.addView(TextView(this).apply {
            text = "Suzu knows your live calories, steps, heart rate, and everything you've built on her island!"
            textSize = 12.2f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, px(4), 0, px(12))
        })

        val input = EditText(this).apply {
            hint = "Ask Suzu anything or request a workout challenge..."
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            background = roundedBg("#090D18", "#293548", px(10))
            setPadding(px(12), px(10), px(12), px(10))
        }
        card.addView(input)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, px(10), 0, 0)
        }
        val sendBtn = Button(this).apply {
            text = "Talk to Suzu"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#FF5A36", "#FF785A", px(10))
            layoutParams = LinearLayout.LayoutParams(0, px(42), 1f).apply { rightMargin = px(8) }
            setOnClickListener {
                val q = input.text.toString().trim()
                input.setText("")
                suzuSpeechTv.text = "Suzu is thinking..."
                lifecycleScope.launch {
                    WorldEngine.askSuzuAi(this@MainActivity, q)
                    islandView.spawnFloater("♥")
                }
            }
        }
        val questBtn = Button(this).apply {
            text = "Calorie Quest!"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#7C3AED", "#8B5CF6", px(10))
            layoutParams = LinearLayout.LayoutParams(0, px(42), 1f)
            setOnClickListener {
                suzuSpeechTv.text = "Suzu is crafting a mini workout quest..."
                lifecycleScope.launch {
                    WorldEngine.askSuzuAi(
                        this@MainActivity,
                        "Give me a fun 5-minute calorie-burning mini quest right now so we can afford our next island building!"
                    )
                    islandView.spawnFloater("QUEST!")
                }
            }
        }
        btnRow.addView(sendBtn)
        btnRow.addView(questBtn)
        card.addView(btnRow)
        tabContent.addView(card)
    }

    private fun renderWatchSyncTab() {
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val (savedMac, savedKey) = WorldEngine.getWatchPrefs(this)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(16), px(16), px(16))
            background = roundedBg("#121828", "#25324D", px(14))
        }

        val statusTv = TextView(this).apply {
            text = "Watch BLE Status: ${WorldEngine.bleStatus.value}"
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#34D399"))
            setPadding(0, 0, 0, px(10))
        }
        card.addView(statusTv)

        val urlInput = EditText(this).apply {
            val existing = WorldEngine.getTailscaleUrl(this@MainActivity)
            setText(if (existing.isNotBlank()) existing else "http://100.64.0.1:8796")
            hint = "Tailscale Suzu Spiderling URL (e.g. http://100.x.y.z:8796)"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#64748B"))
            background = roundedBg("#090D18", "#293548", px(10))
            setPadding(px(12), px(10), px(12), px(10))
        }
        card.addView(urlInput)

        val syncBtn = Button(this).apply {
            text = "1-Tap Sync Watch Config & Island from Spider Mommy"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#0284C7", "#38BDF8", px(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(44)).apply {
                topMargin = px(10)
            }
            setOnClickListener {
                val u = urlInput.text.toString().trim()
                lifecycleScope.launch {
                    WorldEngine.bootstrapFromServer(this@MainActivity, u)
                        .onSuccess {
                            Toast.makeText(this@MainActivity, it, Toast.LENGTH_LONG).show()
                            startBleBridge()
                            renderActiveTab()
                        }
                        .onFailure {
                            Toast.makeText(this@MainActivity, "Sync failed: ${it.message}", Toast.LENGTH_LONG).show()
                        }
                }
            }
        }
        card.addView(syncBtn)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, px(10), 0, 0)
        }
        val startBtn = Button(this).apply {
            text = "Start Watch + Step Sync"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#10B981", "#34D399", px(10))
            layoutParams = LinearLayout.LayoutParams(0, px(42), 1f).apply { rightMargin = px(8) }
            setOnClickListener { startBleBridge() }
        }
        val stopBtn = Button(this).apply {
            text = "Stop"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#334155", "#475569", px(10))
            layoutParams = LinearLayout.LayoutParams(px(88), px(42))
            setOnClickListener {
                startService(Intent(this@MainActivity, SuzuBleService::class.java).setAction(SuzuBleService.ACTION_STOP))
            }
        }
        row.addView(startBtn)
        row.addView(stopBtn)
        card.addView(row)

        val flashBtn = Button(this).apply {
            text = "Install suzu.wp2app to Watch Slot over BLE"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#7C3AED", "#8B5CF6", px(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(44)).apply {
                topMargin = px(10)
            }
            setOnClickListener {
                Toast.makeText(this@MainActivity, "Keep watch on Watchface while installing!", Toast.LENGTH_LONG).show()
                startService(Intent(this@MainActivity, SuzuBleService::class.java).setAction(SuzuBleService.ACTION_INSTALL_WATCH_APP))
            }
        }
        card.addView(flashBtn)

        card.addView(TextView(this).apply {
            text = "Watch MAC: ${if (savedMac.isBlank()) "(not synced yet)" else savedMac} • Key K: ${if (savedKey.length == 32) "Ready" else "Not set"}"
            textSize = 11.5f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, px(10), 0, px(8))
        })

        val logView = TextView(this).apply {
            text = WorldEngine.logs.value.joinToString("\n").ifBlank { "Logs will appear here..." }
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#CBD5E1"))
            background = roundedBg("#06080F", "#1E293B", px(10))
            setPadding(px(10), px(10), px(10), px(10))
        }
        card.addView(logView)
        tabContent.addView(card)

        lifecycleScope.launch {
            WorldEngine.logs.collect { list ->
                if (currentTab == 3) {
                    statusTv.text = "Watch BLE Status: ${WorldEngine.bleStatus.value}"
                    logView.text = list.joinToString("\n").ifBlank { "Ready." }
                }
            }
        }
    }

    private fun startBleBridge() {
        val i = Intent(this, SuzuBleService::class.java).setAction(SuzuBleService.ACTION_START)
        ContextCompat.startForegroundService(this, i)
    }

    private fun requestNeededPermissions() {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms.add(Manifest.permission.BLUETOOTH_CONNECT)
            perms.add(Manifest.permission.BLUETOOTH_SCAN)
        } else {
            perms.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            perms.add(Manifest.permission.ACTIVITY_RECOGNITION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 901)
        }
    }
}
