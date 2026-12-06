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

    private lateinit var sparksTv: TextView
    private lateinit var purseTv: TextView
    private lateinit var kcalTv: TextView
    private lateinit var rateTv: TextView
    private lateinit var suzuSpeechTv: TextView
    private lateinit var islandView: IslandCanvasView
    private lateinit var tabContent: LinearLayout
    private val tabButtons = mutableListOf<Button>()
    private var currentTab = 0 // 0=Upgrades (Player), 1=Suzu's World (AI-only), 2=Chat, 3=Watch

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

        // 1. Dual-Wallet Telemetry Header (⚡ Your Upgrade Sparks + ¤ Suzu's AI Purse)
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(px(15), px(12), px(15), px(8))
            gravity = Gravity.CENTER_VERTICAL
        }
        val leftWallets = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        sparksTv = TextView(this).apply {
            textSize = 16.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#38BDF8"))
        }
        purseTv = TextView(this).apply {
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FFD166"))
        }
        leftWallets.addView(sparksTv)
        leftWallets.addView(purseTv)

        val rightStats = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        kcalTv = TextView(this).apply {
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F1F5F9"))
        }
        rateTv = TextView(this).apply {
            textSize = 11.5f
            setTextColor(Color.parseColor("#34D399"))
        }
        rightStats.addView(kcalTv)
        rightStats.addView(rateTv)
        topBar.addView(leftWallets)
        topBar.addView(rightStats)
        root.addView(topBar)

        // 2. Hero Animated Floating Cyber-Island Canvas!
        islandView = IslandCanvasView(this) {
            val earned = WorldEngine.recordLocalBurn(this, 45, 0, 0)
            val label = if (earned >= 0.9) "+⚡${earned.toInt()}" else "+kcal!"
            islandView.spawnFloater(label)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(220)).apply {
                setMargins(px(14), 0, px(14), px(8))
            }
            background = roundedBg("#0F172A", "#25324D", px(16))
            clipToOutline = true
        }
        root.addView(islandView)

        // 3. Suzu Live Speech Bubble Banner
        suzuSpeechTv = TextView(this).apply {
            textSize = 12.8f
            setTextColor(Color.parseColor("#E2E8F0"))
            setPadding(px(14), px(9), px(14), px(9))
            background = roundedBg("#131B2E", "#2D3B59", px(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(px(14), 0, px(14), px(9))
            }
        }
        root.addView(suzuSpeechTv)

        // 4. 4-Tab Navigation Strip
        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(px(14), 0, px(14), px(8))
        }
        val labels = listOf("Upgrades", "Suzu World", "Chat", "Watch")
        labels.forEachIndexed { idx, title ->
            val b = Button(this).apply {
                text = title
                isAllCaps = false
                textSize = 12.5f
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

        var prevTier = WorldEngine.state.value.worldTier
        lifecycleScope.launch {
            WorldEngine.state.collect { snap ->
                islandView.snapshot = snap
                if (snap.worldTier > prevTier) {
                    prevTier = snap.worldTier
                    islandView.spawnFloater("SUZU BUILT!")
                }
                sparksTv.text = "⚡ ${snap.playerSparks} Sparks (You)"
                purseTv.text = "¤ ${snap.suzuPurse} Suzu's Purse"
                val bpmPart = if (snap.bpm > 0) " • ♥ ${snap.bpm}" else ""
                kcalTv.text = "${snap.todayKcal} kcal • ${snap.todaySteps} steps$bpmPart"
                val od = if (snap.overdrive) " 🔥2.5x" else ""
                rateTv.text = "+${snap.coinsPerKcal}/kcal • ${snap.cps}/s$od"
                suzuSpeechTv.text = "Suzu: \"${snap.suzuNote}\""
                if (currentTab == 0 || currentTab == 1) {
                    renderActiveTab()
                }
            }
        }

        // Periodic Idle Tick + Tailscale World Refresh (picks up Suzu's background AI builds!)
        lifecycleScope.launch {
            var sec = 0
            while (isActive) {
                delay(1000L)
                WorldEngine.tickIdle(this@MainActivity)
                sec++
                if (sec % 12 == 0) {
                    WorldEngine.syncWithServer(this@MainActivity, 0, 0, 0)
                }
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
            0 -> renderUpgradesShopTab()
            1 -> renderSuzuWorldShowcaseTab()
            2 -> renderSuzuAiTab()
            3 -> renderWatchSyncTab()
        }
    }

    // TAB 0: Player Cookie-Clicker Upgrade Tree ONLY!
    private fun renderUpgradesShopTab() {
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val snap = WorldEngine.state.value

        // Optional Tip Banner to spoil Suzu
        val tipBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(13), px(10), px(13), px(10))
            background = roundedBg("#131D33", "#2A3F66", px(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = px(10)
            }
        }
        tipBar.addView(TextView(this).apply {
            text = "You buy Upgrades (⚡) to multiply calorie payouts. Suzu spends her Purse (¤) via AI!"
            textSize = 11.8f
            setTextColor(Color.parseColor("#CBD5E1"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = px(8)
            }
        })
        tipBar.addView(Button(this).apply {
            text = "Tip ⚡25→¤25"
            isAllCaps = false
            textSize = 11.5f
            isEnabled = snap.playerSparks >= 25
            setTextColor(Color.WHITE)
            background = roundedBg(if (snap.playerSparks >= 25) "#0284C7" else "#263147", "#38BDF8", px(9))
            setOnClickListener {
                lifecycleScope.launch {
                    WorldEngine.buyUpgrade(this@MainActivity, "", giftToSuzu = 25)
                        .onSuccess { islandView.spawnFloater("+¤25 GIFT!") }
                }
            }
        })
        tabContent.addView(tipBar)

        for (u in WorldEngine.UPGRADES) {
            val lv = snap.upgradeLevels[u.id] ?: 0
            val maxed = lv >= u.maxLevel
            val cost = WorldEngine.nextUpgradeCost(u, lv)
            val canBuy = !maxed && snap.playerSparks >= cost

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(14), px(12), px(14), px(12))
                background = roundedBg("#121828", if (maxed) "#10B981" else "#222E47", px(13))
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
                text = "${u.name}  •  Lv.$lv/${u.maxLevel}"
                textSize = 14.2f
                setTypeface(null, Typeface.BOLD)
                setTextColor(if (maxed) Color.parseColor("#34D399") else Color.WHITE)
            })
            info.addView(TextView(this).apply {
                text = u.desc
                textSize = 11.8f
                setTextColor(Color.parseColor("#94A3B8"))
            })

            val buyBtn = Button(this).apply {
                text = if (maxed) "MAX" else "⚡ $cost"
                isAllCaps = false
                isEnabled = canBuy
                setTextColor(Color.WHITE)
                background = roundedBg(
                    when {
                        maxed -> "#065F46"
                        canBuy -> "#FF5A36"
                        else -> "#263147"
                    },
                    if (canBuy) "#FF7A5C" else "#334155",
                    px(10)
                )
                setOnClickListener {
                    lifecycleScope.launch {
                        WorldEngine.buyUpgrade(this@MainActivity, u.id)
                            .onSuccess {
                                islandView.spawnFloater("UPGRADED!")
                                renderActiveTab()
                            }
                            .onFailure {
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

    // TAB 1: Read-Only Showcase of What Suzu's AI Built + Suzu's AI Build Diary!
    private fun renderSuzuWorldShowcaseTab() {
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val snap = WorldEngine.state.value

        val aiBtn = Button(this).apply {
            text = "✨ Let Suzu Upgrade Her World via AI Now (Purse: ¤${snap.suzuPurse})"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#7C3AED", "#A78BFA", px(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(46)).apply {
                bottomMargin = px(12)
            }
            setOnClickListener { btn ->
                btn.isEnabled = false
                (btn as Button).text = "Suzu's AI is choosing what to build..."
                lifecycleScope.launch {
                    WorldEngine.triggerSuzuAiBuild(this@MainActivity)
                        .onSuccess { msg ->
                            islandView.spawnFloater("SUZU BUILT!")
                            Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                            renderActiveTab()
                        }
                        .onFailure { err ->
                            Toast.makeText(this@MainActivity, err.message, Toast.LENGTH_LONG).show()
                            renderActiveTab()
                        }
                }
            }
        }
        tabContent.addView(aiBtn)

        // Suzu's AI Build Diary
        tabContent.addView(TextView(this).apply {
            text = "Suzu's AI Build Diary"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FFD166"))
            setPadding(px(2), 0, 0, px(6))
        })

        for (entry in snap.buildDiary.take(6)) {
            val dCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(13), px(10), px(13), px(10))
                background = roundedBg("#151C30", "#2E3D61", px(11))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = px(8)
                }
            }
            dCard.addView(TextView(this).apply {
                val costStr = if (entry.cost > 0) " (Spent ¤${entry.cost})" else ""
                text = "[${entry.ts}] ${entry.title}$costStr"
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#7DD3FC"))
            })
            dCard.addView(TextView(this).apply {
                text = entry.reason
                textSize = 12f
                setTextColor(Color.parseColor("#E2E8F0"))
                setPadding(0, px(2), 0, 0)
            })
            tabContent.addView(dCard)
        }

        // Sanctuary Structures Status (Read-Only — Managed by Suzu's AI!)
        tabContent.addView(TextView(this).apply {
            text = "Sanctuary Structures (Built by Suzu)"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(px(2), px(8), 0, px(6))
        })

        for (b in WorldEngine.BUILDINGS) {
            val lv = snap.buildingLevels[b.id] ?: 0
            val nextCost = WorldEngine.nextBuildingCost(b, lv)
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(14), px(11), px(14), px(11))
                background = roundedBg("#121828", if (lv > 0) "#10B981" else "#222E47", px(12))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = px(8)
                }
            }
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    rightMargin = px(8)
                }
            }
            info.addView(TextView(this).apply {
                text = if (lv > 0) "${b.name}  •  Built Lv.$lv" else "${b.name}  •  Not built yet"
                textSize = 13.8f
                setTypeface(null, Typeface.BOLD)
                setTextColor(if (lv > 0) Color.parseColor("#34D399") else Color.parseColor("#94A3B8"))
            })
            info.addView(TextView(this).apply {
                text = "${b.desc} (+${b.cps}/s)"
                textSize = 11.5f
                setTextColor(Color.parseColor("#64748B"))
            })
            val badge = TextView(this).apply {
                text = "Suzu next:\n¤ $nextCost"
                textSize = 11.5f
                gravity = Gravity.END
                setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
                setTextColor(if (snap.suzuPurse >= nextCost) Color.parseColor("#FFD166") else Color.parseColor("#64748B"))
            }
            card.addView(info)
            card.addView(badge)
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
            text = "Chat & Drop Hints to Suzu (Spider Mommy AI)"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        card.addView(TextView(this).apply {
            text = "Want Suzu to save up for the Onsen or Arcade next? Tell her here — her AI Architect remembers your wish when spending her Purse!"
            textSize = 12.2f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, px(4), 0, px(12))
        })

        val input = EditText(this).apply {
            hint = "e.g. Save up for the Retro Pixel Arcade next!"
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
            text = "Tell Suzu"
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
                        "Give me a fun 5-minute calorie-burning mini quest right now so your Purse can afford your next island upgrade!"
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
            text = "Install suzu.wp2app (v2) to Watch over BLE"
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
