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
import androidx.appcompat.app.AlertDialog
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
    private var currentTab = 0 // 0=Upgrades (Player), 1=Archipelago (Suzu AI), 2=Chat, 3=Watch
    private var upgradeTierFilter = 0 // 0=All, 1=Tier 1, 2=Tier 2, 3=Tier 3+

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WorldEngine.init(this)
        requestNeededPermissions()

        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#060913"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // 1. Sleek Dual-Wallet Telemetry Header
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(px(15), px(10), px(15), px(8))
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
            textSize = 13f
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
            textSize = 12.8f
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

        // 2. Taller 286dp Panoramic Pan/Zoom Archipelago Stage!
        islandView = IslandCanvasView(this) {
            val earned = WorldEngine.recordLocalBurn(this, 55, 0, 0)
            val label = if (earned >= 1.0) "+⚡${WorldEngine.fmtNum(earned)}" else "+kcal!"
            islandView.spawnFloater(label)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(286)).apply {
                setMargins(px(12), 0, px(12), px(8))
            }
            background = roundedBg("#090E1E", "#283655", px(18))
            clipToOutline = true
        }
        root.addView(islandView)

        // 3. Suzu Live Speech Bubble Banner
        suzuSpeechTv = TextView(this).apply {
            textSize = 12.5f
            maxLines = 2
            setTextColor(Color.parseColor("#E2E8F0"))
            setPadding(px(13), px(8), px(13), px(8))
            background = roundedBg("#11192E", "#283756", px(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(px(12), 0, px(12), px(8))
            }
        }
        root.addView(suzuSpeechTv)

        // 4. 4-Tab Navigation Strip
        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(px(12), 0, px(12), px(6))
        }
        val labels = listOf("Upgrades", "Archipelago", "Chat", "Watch")
        labels.forEachIndexed { idx, title ->
            val b = Button(this).apply {
                text = title
                isAllCaps = false
                textSize = 12.2f
                layoutParams = LinearLayout.LayoutParams(0, px(36), 1f).apply {
                    if (idx > 0) leftMargin = px(5)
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
            setPadding(px(12), px(4), px(12), px(28))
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
                    islandView.spawnFloater("NEW REALM BUILD!")
                }
                sparksTv.text = "⚡ ${snap.playerSparksFmt} Sparks"
                purseTv.text = "¤ ${snap.suzuPurseFmt} Suzu Purse"
                val bpmPart = if (snap.bpm > 0) " • ♥${snap.bpm}" else ""
                kcalTv.text = "${snap.todayKcal} kcal • ${snap.todaySteps} steps$bpmPart"
                val mode = if (snap.overdrive) "🔥ACTIVE" else "💤IDLE"
                rateTv.text = "+${snap.coinsPerKcalFmt}/kcal • ${snap.cpsFmt}/s $mode"
                suzuSpeechTv.text = "Suzu: \"${snap.suzuNote}\""
            }
        }

        // Periodic Idle Tick + Tailscale Sync
        lifecycleScope.launch {
            var sec = 0
            while (isActive) {
                delay(1000L)
                WorldEngine.tickIdle(this@MainActivity)
                sec++
                if (sec % 4 == 0 && (currentTab == 0 || currentTab == 1)) {
                    renderActiveTab()
                }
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
                btn.background = roundedBg("#111728", "#222E47", r)
                btn.setTextColor(Color.parseColor("#94A3B8"))
            }
        }
    }

    private fun renderActiveTab() {
        tabContent.removeAllViews()
        when (currentTab) {
            0 -> renderUpgradesShopTab()
            1 -> renderArchipelagoTab()
            2 -> renderSuzuAiTab()
            3 -> renderWatchSyncTab()
        }
    }

    // TAB 0: 30-Item Multi-Era Upgrade Shop + Astral Ascension Prestige!
    private fun renderUpgradesShopTab() {
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val snap = WorldEngine.state.value

        // Top Action Bar: Astral Ascension Prestige + Era Filter Pills!
        val ascBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(12), px(10), px(12), px(10))
            background = roundedBg("#19152E", "#4C1D95", px(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = px(8)
            }
        }
        ascBar.addView(TextView(this).apply {
            text = "★ Astral Stars: ${snap.astralStars} (+${snap.astralStars * 100}% Global)\nClaimable on Ascension: +${snap.claimableStars} ★"
            textSize = 11.8f
            setTextColor(Color.parseColor("#FDE68A"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        ascBar.addView(Button(this).apply {
            text = if (snap.claimableStars > 0) "★ Ascend (+${snap.claimableStars})" else "★ Ascend"
            isAllCaps = false
            textSize = 11.5f
            isEnabled = snap.claimableStars > 0
            setTextColor(Color.WHITE)
            background = roundedBg(if (snap.claimableStars > 0) "#D97706" else "#263147", "#FBBF24", px(9))
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Astral Ascension (+${snap.claimableStars} ★)")
                    .setMessage("Reset Sparks & Buildings in exchange for +${snap.claimableStars} permanent Astral Stars (+${snap.claimableStars * 100}% global multiplier)? Your lifetime calories, steps, Suzu's pets, outfits & diary are kept!")
                    .setPositiveButton("Ascend!") { _, _ ->
                        lifecycleScope.launch {
                            WorldEngine.ascend(this@MainActivity).onSuccess {
                                islandView.spawnFloater("★ ASCENDED!")
                                renderActiveTab()
                            }.onFailure {
                                Toast.makeText(this@MainActivity, it.message, Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        })
        tabContent.addView(ascBar)

        // Era Filter Row
        val filterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = px(8)
            }
        }
        listOf("All (30)" to 0, "Era I" to 1, "Era II" to 2, "Era III+" to 3).forEachIndexed { i, (lbl, code) ->
            filterRow.addView(Button(this).apply {
                text = lbl
                isAllCaps = false
                textSize = 11f
                setTextColor(Color.WHITE)
                background = roundedBg(if (upgradeTierFilter == code) "#0284C7" else "#131B2E", "#283756", px(8))
                layoutParams = LinearLayout.LayoutParams(0, px(32), 1f).apply { if (i > 0) leftMargin = px(5) }
                setOnClickListener {
                    upgradeTierFilter = code
                    renderActiveTab()
                }
            })
        }
        tabContent.addView(filterRow)

        val visibleUpgrades = WorldEngine.UPGRADES.filter { u ->
            when (upgradeTierFilter) {
                1 -> u.tier == 1
                2 -> u.tier == 2
                3 -> u.tier >= 3
                else -> true
            }
        }

        for (u in visibleUpgrades) {
            val lv = snap.upgradeLevels[u.id] ?: 0
            val maxed = lv >= u.maxLevel
            val cost = WorldEngine.nextUpgradeCost(u, lv)
            val canBuy = !maxed && snap.playerSparks >= cost

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(13), px(11), px(13), px(11))
                background = roundedBg("#111728", if (maxed) "#10B981" else if (u.maxLevel == 1) "#6366F1" else "#222E47", px(12))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = px(8)
                }
            }
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = px(8) }
            }
            info.addView(TextView(this).apply {
                text = "[E${u.tier}] ${u.name} • Lv.$lv/${u.maxLevel}"
                textSize = 13.8f
                setTypeface(null, Typeface.BOLD)
                setTextColor(if (maxed) Color.parseColor("#34D399") else Color.WHITE)
            })
            info.addView(TextView(this).apply {
                text = u.desc
                textSize = 11.5f
                setTextColor(Color.parseColor("#94A3B8"))
            })

            val buyBtn = Button(this).apply {
                text = if (maxed) "MAX" else "⚡ ${WorldEngine.fmtNum(cost)}"
                isAllCaps = false
                textSize = 11.8f
                isEnabled = canBuy
                setTextColor(Color.WHITE)
                background = roundedBg(
                    when {
                        maxed -> "#065F46"
                        canBuy -> "#FF5A36"
                        else -> "#232D42"
                    },
                    if (canBuy) "#FF7A5C" else "#334155",
                    px(9)
                )
                setOnClickListener {
                    lifecycleScope.launch {
                        WorldEngine.buyUpgrade(this@MainActivity, u.id).onSuccess {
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

    // TAB 1: Suzu's 5-Realm Archipelago, Pets, Outfits & AI Build Diary!
    private fun renderArchipelagoTab() {
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val snap = WorldEngine.state.value

        val aiBtn = Button(this).apply {
            text = "✨ Let Suzu Shop via AI Now (Purse: ¤${snap.suzuPurseFmt})"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#7C3AED", "#A78BFA", px(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(44)).apply { bottomMargin = px(10) }
            setOnClickListener { btn ->
                btn.isEnabled = false
                (btn as Button).text = "Suzu's AI is choosing a Realm upgrade / Pet / Outfit..."
                lifecycleScope.launch {
                    WorldEngine.triggerSuzuAiBuild(this@MainActivity).onSuccess { msg ->
                        islandView.spawnFloater("SUZU BUILT!")
                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                        renderActiveTab()
                    }.onFailure { err ->
                        Toast.makeText(this@MainActivity, err.message, Toast.LENGTH_LONG).show()
                        renderActiveTab()
                    }
                }
            }
        }
        tabContent.addView(aiBtn)

        // Pets & Outfit Strip
        tabContent.addView(TextView(this).apply {
            val petsStr = if (snap.ownedPets.isEmpty()) "None yet (Suzu adopts at ¤120K+)" else snap.ownedPets.joinToString(", ")
            text = "👗 Outfit: ${snap.activeOutfit}   •   🐾 Pets: $petsStr"
            textSize = 12f
            setTextColor(Color.parseColor("#FDE68A"))
            background = roundedBg("#131B2E", "#2D3B59", px(10))
            setPadding(px(12), px(9), px(12), px(9))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = px(10) }
        })

        // AI Build Diary
        tabContent.addView(TextView(this).apply {
            text = "Suzu's AI Build Diary"
            textSize = 13.8f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FFD166"))
            setPadding(px(2), 0, 0, px(6))
        })
        for (entry in snap.buildDiary.take(5)) {
            val dCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(12), px(9), px(12), px(9))
                background = roundedBg("#141B2F", "#2C3B5E", px(10))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = px(7) }
            }
            dCard.addView(TextView(this).apply {
                val c = if (entry.costFmt.isNotBlank()) " (¤${entry.costFmt})" else ""
                text = "[${entry.ts}] ${entry.title}$c"
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#7DD3FC"))
            })
            dCard.addView(TextView(this).apply {
                text = entry.reason
                textSize = 11.8f
                setTextColor(Color.parseColor("#E2E8F0"))
            })
            tabContent.addView(dCard)
        }

        // All 22 Structures across 5 Realms
        tabContent.addView(TextView(this).apply {
            text = "5-Realm Archipelago Structures (22 Total)"
            textSize = 13.8f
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
                setPadding(px(13), px(10), px(13), px(10))
                background = roundedBg("#111728", if (lv > 0) "#10B981" else "#222E47", px(11))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = px(7) }
            }
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = px(8) }
            }
            info.addView(TextView(this).apply {
                text = "[R${b.realm}] ${b.name} • ${if (lv > 0) "Lv.$lv" else "Locked"}"
                textSize = 13.2f
                setTypeface(null, Typeface.BOLD)
                setTextColor(if (lv > 0) Color.parseColor("#34D399") else Color.parseColor("#94A3B8"))
            })
            info.addView(TextView(this).apply {
                text = "${b.desc} (+${WorldEngine.fmtNum(b.cps)}/s)"
                textSize = 11.2f
                setTextColor(Color.parseColor("#64748B"))
            })
            card.addView(info)
            card.addView(TextView(this).apply {
                text = "¤${WorldEngine.fmtNum(nextCost)}"
                textSize = 11.5f
                setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
                setTextColor(if (snap.suzuPurse >= nextCost) Color.parseColor("#FFD166") else Color.parseColor("#64748B"))
            })
            tabContent.addView(card)
        }
    }

    private fun renderSuzuAiTab() {
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(16), px(16), px(16))
            background = roundedBg("#111728", "#25324D", px(14))
        }
        card.addView(TextView(this).apply {
            text = "Chat & Guide Suzu's AI Architect"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        card.addView(TextView(this).apply {
            text = "Tell Suzu which Realm structure, Pet (Holo-Shiba, Star-Kitsune), or Outfit you'd love her to save her Purse for!"
            textSize = 12f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, px(4), 0, px(12))
        })
        val input = EditText(this).apply {
            hint = "e.g. Adopt Pixel the Holo-Shiba or build the Airship Dock!"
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
        btnRow.addView(Button(this).apply {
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
        })
        btnRow.addView(Button(this).apply {
            text = "Calorie Quest!"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#7C3AED", "#8B5CF6", px(10))
            layoutParams = LinearLayout.LayoutParams(0, px(42), 1f)
            setOnClickListener {
                suzuSpeechTv.text = "Suzu is crafting a workout quest..."
                lifecycleScope.launch {
                    WorldEngine.askSuzuAi(this@MainActivity, "Give me a fun calorie-burning quest for our current Realm!")
                    islandView.spawnFloater("QUEST!")
                }
            }
        })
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
            background = roundedBg("#111728", "#25324D", px(14))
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
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setTextColor(Color.WHITE)
            background = roundedBg("#090D18", "#293548", px(10))
            setPadding(px(12), px(10), px(12), px(10))
        }
        card.addView(urlInput)

        card.addView(Button(this).apply {
            text = "1-Tap Sync Watch Config & Archipelago from Spider Mommy"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#0284C7", "#38BDF8", px(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(44)).apply { topMargin = px(10) }
            setOnClickListener {
                val u = urlInput.text.toString().trim()
                lifecycleScope.launch {
                    WorldEngine.bootstrapFromServer(this@MainActivity, u).onSuccess {
                        Toast.makeText(this@MainActivity, it, Toast.LENGTH_LONG).show()
                        startBleBridge()
                        renderActiveTab()
                    }.onFailure {
                        Toast.makeText(this@MainActivity, "Sync failed: ${it.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        })

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, px(10), 0, 0)
        }
        row.addView(Button(this).apply {
            text = "Start Watch + Step Sync"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#10B981", "#34D399", px(10))
            layoutParams = LinearLayout.LayoutParams(0, px(42), 1f).apply { rightMargin = px(8) }
            setOnClickListener { startBleBridge() }
        })
        row.addView(Button(this).apply {
            text = "Stop"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#334155", "#475569", px(10))
            layoutParams = LinearLayout.LayoutParams(px(88), px(42))
            setOnClickListener {
                startService(Intent(this@MainActivity, SuzuBleService::class.java).setAction(SuzuBleService.ACTION_STOP))
            }
        })
        card.addView(row)

        card.addView(Button(this).apply {
            text = "Install suzu.wp2app (v3) to Watch over BLE"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#7C3AED", "#8B5CF6", px(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(44)).apply { topMargin = px(10) }
            setOnClickListener {
                Toast.makeText(this@MainActivity, "Keep watch on Watchface while installing!", Toast.LENGTH_LONG).show()
                startService(Intent(this@MainActivity, SuzuBleService::class.java).setAction(SuzuBleService.ACTION_INSTALL_WATCH_APP))
            }
        })

        card.addView(TextView(this).apply {
            text = "Watch MAC: ${if (savedMac.isBlank()) "(not synced)" else savedMac} • Key K: ${if (savedKey.length == 32) "Ready" else "Not set"}"
            textSize = 11.5f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, px(10), 0, px(8))
        })

        val logView = TextView(this).apply {
            text = WorldEngine.logs.value.joinToString("\n").ifBlank { "Ready." }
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
        ContextCompat.startForegroundService(this, Intent(this, SuzuBleService::class.java).setAction(SuzuBleService.ACTION_START))
    }

    private fun requestNeededPermissions() {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms.add(Manifest.permission.BLUETOOTH_CONNECT)
            perms.add(Manifest.permission.BLUETOOTH_SCAN)
        } else {
            perms.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) perms.add(Manifest.permission.ACTIVITY_RECOGNITION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = perms.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) ActivityCompat.requestPermissions(this, missing.toTypedArray(), 901)
    }
}
