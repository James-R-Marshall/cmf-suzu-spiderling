package com.cmf.suzuworld

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

class IslandCanvasView(
    context: Context,
    private val onTapIsland: () -> Unit
) : View(context) {

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val hudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        isFakeBoldText = true
    }
    private val floaterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFD166")
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private data class Floater(var x: Float, var y: Float, var label: String, var alpha: Int = 255)
    private data class Petal(var x: Float, var y: Float, var vx: Float, var vy: Float, var sz: Float)

    private val floaters = mutableListOf<Floater>()
    private val petals = MutableList(24) {
        Petal(Random.nextFloat() * 1600f - 800f, Random.nextFloat() * 400f - 260f, -0.6f - Random.nextFloat(), 0.7f + Random.nextFloat() * 0.8f, 3f + Random.nextFloat() * 3.5f)
    }

    private var frame = 0L
    private var jumpTicks = 0

    // Interactive Pan & Pinch-Zoom Camera
    private var camX = 0f
    private var camZoom = 0.88f
    private var lastTouchX = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragging = false

    private var skyShader: Shader? = null
    private var auroraShader: Shader? = null
    private var cachedH = 0

    var snapshot: WorldSnapshot = WorldSnapshot()

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            camZoom = (camZoom * detector.scaleFactor).coerceIn(0.54f, 1.85f)
            return true
        }
    })

    fun spawnFloater(label: String) {
        if (width <= 0) return
        val rx = width * (0.36f + Random.nextFloat() * 0.28f)
        val ry = height * 0.48f
        floaters.add(Floater(rx, ry, label, 255))
        jumpTicks = 20
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        scaleDetector.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = ev.x
                downX = ev.x
                downY = ev.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!scaleDetector.isInProgress) {
                    val dx = ev.x - lastTouchX
                    if (abs(ev.x - downX) > 10f || abs(ev.y - downY) > 10f) dragging = true
                    camX = (camX + dx / camZoom).coerceIn(-680f, 680f)
                    lastTouchX = ev.x
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!dragging) {
                    // Top-right Reset View pill check
                    if (ev.x > width - 150f && ev.y < 76f) {
                        camX = 0f
                        camZoom = 0.88f
                    } else {
                        onTapIsland()
                    }
                }
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 10f || h <= 10f) return
        frame++

        if (skyShader == null || cachedH != height) {
            cachedH = height
            skyShader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(
                    Color.parseColor("#050814"),
                    Color.parseColor("#0F1734"),
                    Color.parseColor("#1D2652"),
                    Color.parseColor("#2B2D5C")
                ),
                floatArrayOf(0f, 0.42f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
            auroraShader = LinearGradient(
                0f, h * 0.04f, 0f, h * 0.46f,
                intArrayOf(
                    Color.argb(0, 52, 211, 153),
                    Color.argb(85, 52, 211, 153),
                    Color.argb(70, 56, 189, 248),
                    Color.argb(0, 168, 85, 247)
                ),
                floatArrayOf(0f, 0.35f, 0.7f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        val lvs = snapshot.buildingLevels
        fun lv(id: String) = lvs[id] ?: 0

        // 1. Deep Cosmic Twilight Sky
        p.style = Paint.Style.FILL
        p.shader = skyShader
        canvas.drawRect(0f, 0f, w, h, p)
        p.shader = null

        // Shimmering Aurora Borealis Ribbons
        val auroraBoost = if (lv("aurora_lighthouse") > 0) 1.5f else 1.0f
        val aurPath = Path()
        val waveShift = frame * 0.025f
        aurPath.moveTo(0f, h * 0.24f)
        for (ix in 0..8) {
            val sx = (w / 8f) * ix
            val sy = h * 0.18f + sin(waveShift + ix * 0.7f) * (h * 0.06f * auroraBoost)
            aurPath.lineTo(sx, sy)
        }
        aurPath.lineTo(w, h * 0.44f)
        aurPath.lineTo(0f, h * 0.44f)
        aurPath.close()
        p.shader = auroraShader
        canvas.drawPath(aurPath, p)
        p.shader = null

        // Twinkling Multi-Hue Starfield + Shooting Star
        for (i in 0 until 42) {
            val sx = ((i * 197 + 43 + (camX * 0.08f).toInt()) % w.toInt() + w.toInt()) % w.toInt()
            val sy = ((i * 73 + 17) % (h * 0.62f).toInt()).toFloat()
            val pulse = 0.55f + 0.45f * sin(frame * 0.08f + i)
            p.color = when (i % 4) {
                0 -> Color.argb((220 * pulse).toInt(), 125, 211, 252)
                1 -> Color.argb((200 * pulse).toInt(), 253, 224, 71)
                2 -> Color.argb((190 * pulse).toInt(), 244, 114, 182)
                else -> Color.argb((180 * pulse).toInt(), 226, 232, 240)
            }
            canvas.drawCircle(sx.toFloat(), sy, if (i % 6 == 0) 2.8f else 1.7f, p)
        }

        // Periodic Shooting Star
        val shootPhase = (frame % 240L).toFloat()
        if (shootPhase < 45f) {
            val sx = w * 0.85f - shootPhase * (w * 0.015f)
            val sy = h * 0.08f + shootPhase * (h * 0.006f)
            strokeP.strokeWidth = 3f
            strokeP.shader = LinearGradient(sx, sy, sx + 55f, sy - 22f, Color.WHITE, Color.TRANSPARENT, Shader.TileMode.CLAMP)
            canvas.drawLine(sx, sy, sx + 55f, sy - 22f, strokeP)
            strokeP.shader = null
        }

        // Luminous Crescent Moon + Dyson Halo Rings (Screen-Parallax Layer)
        val moonX = w * 0.80f + camX * 0.12f
        val moonY = h * 0.19f
        p.shader = RadialGradient(moonX, moonY, 72f, Color.argb(95, 254, 240, 138), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawCircle(moonX, moonY, 72f, p)
        p.shader = null
        p.color = Color.parseColor("#FEF3C7")
        canvas.drawCircle(moonX, moonY, 24f, p)
        p.color = Color.parseColor("#111938")
        canvas.drawCircle(moonX + 9f, moonY - 6f, 21f, p)

        if (lv("dyson_sanctuary") > 0 || snapshot.astralStars > 0) {
            canvas.save()
            canvas.rotate(frame * 0.35f, moonX, moonY)
            strokeP.color = Color.argb(135, 251, 191, 36)
            strokeP.strokeWidth = 2.4f
            canvas.drawOval(RectF(moonX - 52f, moonY - 18f, moonX + 52f, moonY + 18f), strokeP)
            canvas.rotate(60f, moonX, moonY)
            canvas.drawOval(RectF(moonX - 48f, moonY - 16f, moonX + 48f, moonY + 16f), strokeP)
            canvas.restore()
        }

        // Volumetric Rim-Lit Parallax Clouds
        drawCloudCluster(canvas, ((frame * 0.35f + camX * 0.2f) % (w + 320f)) - 160f, h * 0.28f, 1.0f)
        drawCloudCluster(canvas, ((frame * 0.22f + w * 0.55f + camX * 0.2f) % (w + 320f)) - 160f, h * 0.42f, 0.82f)

        // ===================================================================
        // WORLD CAMERA SPACE (Interactive Pan & Zoom Archipelago!)
        // ===================================================================
        canvas.save()
        val unit = h / 320f
        canvas.translate(w * 0.5f, h * 0.62f)
        canvas.scale(camZoom * unit, camZoom * unit)
        canvas.translate(camX, 0f)

        val bobMain = sin(frame * 0.045f) * 4.5f
        val bobLeft = sin(frame * 0.045f + 1.4f) * 5.5f
        val bobRight = sin(frame * 0.045f + 2.7f) * 5.0f

        // Background Colossal Yggdrasil World Tree (Realm 4)
        if (lv("world_tree") > 0) {
            drawWorldTree(canvas, 0f, -20f + bobMain)
        }

        // Captive Miniature Sun Reactor (Realm 4)
        if (lv("star_forge") > 0) {
            val sunX = 430f
            val sunY = -148f + bobRight
            p.shader = RadialGradient(sunX, sunY, 64f, Color.argb(210, 251, 191, 36), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            canvas.drawCircle(sunX, sunY, 64f, p)
            p.shader = null
            p.color = Color.parseColor("#FEF08A")
            canvas.drawCircle(sunX, sunY, 20f, p)
        }

        // Cruising Sky-Whale Airship (Realm 2)
        if (lv("airship_dock") > 0) {
            val shipX = sin(frame * 0.012f) * 480f
            val shipY = -132f + cos(frame * 0.03f) * 8f
            val dir = if (cos(frame * 0.012f) >= 0f) 1f else -1f
            drawAirship(canvas, shipX, shipY, dir)
        }

        // Bridges connecting the 3 Archipelago Islands!
        if (snapshot.highestRealm >= 2 || lv("airship_dock") > 0 || lv("cat_cafe") > 0) {
            drawSuspensionBridge(canvas, -310f, -12f + bobLeft, -205f, 8f + bobMain, "#F472B6")
        }
        if (snapshot.highestRealm >= 3 || lv("castle") > 0 || lv("monorail") > 0) {
            drawMonorailBridge(canvas, 205f, 6f + bobMain, 315f, -26f + bobRight, lv("monorail") > 0)
        }

        // --- LEFT ISLAND: Realm II Sakura Sky-Harbor (-450f, -14f) ---
        drawSculptedIsland(canvas, -455f, -14f + bobLeft, 155f, 58f, "#EC4899")
        drawHarborRealmBuildings(canvas, -455f, -14f + bobLeft, ::lv)

        // --- RIGHT UPPER ISLAND: Realms III & IV Astral Citadel (+455f, -28f) ---
        drawSculptedIsland(canvas, 455f, -28f + bobRight, 160f, 62f, "#818CF8")
        drawAstralRealmBuildings(canvas, 455f, -28f + bobRight, ::lv)

        // --- CENTER MAIN ISLAND: Realm I Twilight Sanctuary (0f, +10f) ---
        drawSculptedIsland(canvas, 0f, 10f + bobMain, 232f, 84f, "#38BDF8", hasWaterfall = true)
        drawMainSanctuaryBuildings(canvas, 0f, 10f + bobMain, ::lv)

        // Draped Warm Izakaya Lantern Garland across Main Plaza
        drawLanternGarland(canvas, -125f, -38f + bobMain, 95f, -44f + bobMain)

        // High-Detail Anime Suzu + Wardrobe + Companion Pets!
        drawDetailedSuzuAndPets(canvas, 0f, 8f + bobMain)

        // Drifting Glowing Sakura Petals across the Archipelago
        p.color = Color.argb(195, 249, 168, 212)
        for (pt in petals) {
            pt.x += pt.vx
            pt.y += pt.vy
            if (pt.y > 130f || pt.x < -680f) {
                pt.x = Random.nextFloat() * 1100f - 450f
                pt.y = -190f
            }
            canvas.drawOval(RectF(pt.x, pt.y, pt.x + pt.sz * 1.5f, pt.y + pt.sz), p)
        }

        canvas.restore()

        // ===================================================================
        // SCREEN-SPACE OVERLAYS (Floating Spark Numbers & Subtle Camera Pill)
        // ===================================================================
        floaterPaint.textSize = h * 0.062f
        val it = floaters.iterator()
        while (it.hasNext()) {
            val f = it.next()
            f.y -= 2.0f
            f.alpha = (f.alpha - 8).coerceAtLeast(0)
            if (f.alpha == 0) it.remove() else {
                floaterPaint.alpha = f.alpha
                canvas.drawText(f.label, f.x, f.y, floaterPaint)
            }
        }
        floaterPaint.alpha = 255

        // Top-Left Era Badge + Top-Right Center Button
        val dp = resources.displayMetrics.density
        p.color = Color.argb(145, 9, 13, 26)
        canvas.drawRoundRect(RectF(12f * dp, 10f * dp, 228f * dp, 34f * dp), 12f * dp, 12f * dp, p)
        hudPaint.textSize = 11f * dp
        hudPaint.color = Color.parseColor("#E2E8F0")
        val starsTxt = if (snapshot.astralStars > 0) " ★${snapshot.astralStars}" else ""
        canvas.drawText("${snapshot.realmName}$starsTxt", 20f * dp, 26f * dp, hudPaint)

        p.color = Color.argb(145, 9, 13, 26)
        canvas.drawRoundRect(RectF(w - 78f * dp, 10f * dp, w - 12f * dp, 34f * dp), 12f * dp, 12f * dp, p)
        hudPaint.color = Color.parseColor("#7DD3FC")
        canvas.drawText("Center", w - 63f * dp, 26f * dp, hudPaint)

        postInvalidateOnAnimation()
    }

    private fun drawCloudCluster(c: Canvas, x: Float, y: Float, scale: Float) {
        p.color = Color.argb(36, 148, 163, 215)
        c.drawRoundRect(RectF(x, y, x + 135f * scale, y + 26f * scale), 14f * scale, 14f * scale, p)
        c.drawCircle(x + 38f * scale, y - 4f * scale, 20f * scale, p)
        c.drawCircle(x + 76f * scale, y - 8f * scale, 25f * scale, p)
        c.drawCircle(x + 108f * scale, y - 2f * scale, 17f * scale, p)
    }

    private fun drawSculptedIsland(
        c: Canvas,
        cx: Float,
        cy: Float,
        rx: Float,
        depth: Float,
        crystalHex: String,
        hasWaterfall: Boolean = false
    ) {
        val crystalCol = Color.parseColor(crystalHex)
        // Levitation Radial Bloom underneath island
        p.shader = RadialGradient(cx, cy + depth + 16f, rx * 0.55f, Color.argb(120, Color.red(crystalCol), Color.green(crystalCol), Color.blue(crystalCol)), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy + depth + 16f, rx * 0.55f, p)
        p.shader = null

        // Faceted 3-Tone Cliff Rock
        val leftCliff = Path().apply {
            moveTo(cx - rx * 0.94f, cy)
            lineTo(cx, cy + 12f)
            lineTo(cx, cy + depth)
            lineTo(cx - rx * 0.42f, cy + depth * 0.74f)
            close()
        }
        p.color = Color.parseColor("#28354E")
        c.drawPath(leftCliff, p)

        val rightCliff = Path().apply {
            moveTo(cx, cy + 12f)
            lineTo(cx + rx * 0.94f, cy)
            lineTo(cx + rx * 0.44f, cy + depth * 0.72f)
            lineTo(cx, cy + depth)
            close()
        }
        p.color = Color.parseColor("#161F33")
        c.drawPath(rightCliff, p)

        // Center Facet Ridge & Glowing Anti-Gravity Crystal
        val midFacet = Path().apply {
            moveTo(cx - rx * 0.26f, cy + 10f)
            lineTo(cx + rx * 0.24f, cy + 10f)
            lineTo(cx, cy + depth + 8f)
            close()
        }
        p.color = Color.parseColor("#1E293F")
        c.drawPath(midFacet, p)

        val crys = Path().apply {
            moveTo(cx, cy + depth + 24f)
            lineTo(cx - 12f, cy + depth + 8f)
            lineTo(cx, cy + depth - 4f)
            lineTo(cx + 12f, cy + depth + 8f)
            close()
        }
        p.color = crystalCol
        c.drawPath(crys, p)

        // Lush Multi-Layered Turf Top
        p.color = Color.parseColor("#065F46")
        c.drawOval(RectF(cx - rx, cy - 16f, cx + rx, cy + 20f), p)
        p.shader = LinearGradient(cx, cy - 22f, cx, cy + 14f, Color.parseColor("#34D399"), Color.parseColor("#059669"), Shader.TileMode.CLAMP)
        c.drawOval(RectF(cx - rx * 0.98f, cy - 21f, cx + rx * 0.98f, cy + 14f), p)
        p.shader = null

        // Hanging Swaying Vines
        strokeP.color = Color.parseColor("#10B981")
        strokeP.strokeWidth = 3f
        for (v in -2..2) {
            val vx = cx + v * (rx * 0.32f)
            val sway = sin(frame * 0.06f + v) * 5f
            c.drawLine(vx, cy + 8f, vx + sway, cy + 28f + abs(v) * 4f, strokeP)
        }

        // Cascading Multi-Stream Waterfall
        if (hasWaterfall) {
            val wx = cx + rx * 0.56f
            p.shader = LinearGradient(wx, cy, wx, cy + 95f, Color.parseColor("#7DD3FC"), Color.argb(0, 56, 189, 248), Shader.TileMode.CLAMP)
            c.drawRoundRect(RectF(wx - 13f, cy + 2f, wx + 13f, cy + 96f), 8f, 8f, p)
            p.shader = null
            p.color = Color.argb(190, 255, 255, 255)
            for (k in 0..2) {
                val wy = cy + 8f + ((frame * 2.8f + k * 28f) % 76f)
                c.drawRoundRect(RectF(wx - 8f + k * 6f, wy, wx - 5f + k * 6f, wy + 14f), 2f, 2f, p)
            }
            // Mist clouds at waterfall crest
            p.color = Color.argb(120, 224, 242, 254)
            c.drawCircle(wx - 6f, cy + 4f, 8f + sin(frame * 0.1f) * 2f, p)
            c.drawCircle(wx + 7f, cy + 6f, 7f, p)
        }
    }

    private fun drawSuspensionBridge(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, hex: String) {
        val path = Path().apply {
            moveTo(x1, y1)
            quadTo((x1 + x2) * 0.5f, max(y1, y2) + 18f, x2, y2)
        }
        strokeP.color = Color.parseColor(hex)
        strokeP.strokeWidth = 3.5f
        c.drawPath(path, strokeP)
    }

    private fun drawMonorailBridge(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, hasTrain: Boolean) {
        strokeP.color = Color.parseColor("#38BDF8")
        strokeP.strokeWidth = 4f
        c.drawLine(x1, y1, x2, y2, strokeP)
        if (hasTrain) {
            val t = (sin(frame * 0.04f) + 1f) * 0.5f
            val tx = x1 + (x2 - x1) * t
            val ty = y1 + (y2 - y1) * t - 6f
            p.color = Color.parseColor("#F8FAFC")
            c.drawRoundRect(RectF(tx - 18f, ty - 6f, tx + 18f, ty + 4f), 5f, 5f, p)
            p.color = Color.parseColor("#38BDF8")
            c.drawRect(tx - 12f, ty - 4f, tx + 12f, ty, p)
        }
    }

    private fun drawAirship(c: Canvas, x: Float, y: Float, dir: Float) {
        c.save()
        c.translate(x, y)
        c.scale(dir, 1f)
        // Balloon Envelope with Stripe
        p.color = Color.parseColor("#F43F5E")
        c.drawOval(RectF(-38f, -18f, 38f, 14f), p)
        p.color = Color.parseColor("#FDE047")
        c.drawRect(-34f, -4f, 34f, 2f, p)
        // Tail Fin
        p.color = Color.parseColor("#FB7185")
        c.drawRoundRect(RectF(-45f, -12f, -32f, 8f), 3f, 3f, p)
        // Gondola Cabin
        p.color = Color.parseColor("#334155")
        c.drawRoundRect(RectF(-16f, 15f, 16f, 25f), 4f, 4f, p)
        p.color = Color.parseColor("#7DD3FC")
        c.drawCircle(-6f, 20f, 2.5f, p)
        c.drawCircle(6f, 20f, 2.5f, p)
        c.restore()
    }

    private fun drawWorldTree(c: Canvas, cx: Float, baseY: Float) {
        val trunk = Path().apply {
            moveTo(cx - 28f, baseY)
            quadTo(cx - 12f, baseY - 95f, cx - 55f, baseY - 175f)
            lineTo(cx + 55f, baseY - 175f)
            quadTo(cx + 12f, baseY - 95f, cx + 28f, baseY)
            close()
        }
        p.color = Color.argb(175, 120, 53, 15)
        c.drawPath(trunk, p)
        // Giant Bioluminescent Canopy
        p.shader = RadialGradient(cx, baseY - 195f, 145f, Color.argb(150, 52, 211, 153), Color.argb(0, 56, 189, 248), Shader.TileMode.CLAMP)
        c.drawCircle(cx, baseY - 195f, 145f, p)
        p.shader = null
        p.color = Color.argb(125, 167, 243, 208)
        c.drawCircle(cx - 65f, baseY - 175f, 48f, p)
        c.drawCircle(cx + 65f, baseY - 175f, 48f, p)
        c.drawCircle(cx, baseY - 205f, 58f, p)
    }

    private fun drawMainSanctuaryBuildings(c: Canvas, ox: Float, oy: Float, lv: (String) -> Int) {
        // 1. Starlight Observatory (Left Cliff: x = -168)
        if (lv("observatory") > 0) {
            val bx = ox - 168f
            p.color = Color.parseColor("#475569")
            c.drawRoundRect(RectF(bx - 26f, oy - 36f, bx + 26f, oy - 2f), 5f, 5f, p)
            p.shader = LinearGradient(bx - 28f, oy - 68f, bx + 28f, oy - 34f, Color.parseColor("#E2E8F0"), Color.parseColor("#64748B"), Shader.TileMode.CLAMP)
            c.drawArc(RectF(bx - 28f, oy - 66f, bx + 28f, oy - 10f), 180f, 180f, true, p)
            p.shader = null
            // Brass Telescope
            c.save()
            c.rotate(-30f, bx + 8f, oy - 50f)
            p.color = Color.parseColor("#FBBF24")
            c.drawRoundRect(RectF(bx + 4f, oy - 54f, bx + 36f, oy - 46f), 3f, 3f, p)
            c.restore()
        }

        // 2. Midnight Ramen Stall (Left Plaza: x = -102)
        if (lv("ramen") > 0) {
            val bx = ox - 102f
            p.color = Color.parseColor("#5C2D16")
            c.drawRoundRect(RectF(bx - 32f, oy - 52f, bx + 32f, oy - 3f), 5f, 5f, p)
            // Warm interior glow
            p.color = Color.parseColor("#FEF08A")
            c.drawRect(bx - 25f, oy - 38f, bx + 25f, oy - 18f, p)
            // Curved Crimson Roof & 3 Noren Curtain Flaps
            p.color = Color.parseColor("#DC2626")
            val roof = Path().apply {
                moveTo(bx - 40f, oy - 50f)
                quadTo(bx, oy - 68f, bx + 40f, oy - 50f)
                close()
            }
            c.drawPath(roof, p)
            p.color = Color.parseColor("#B91C1C")
            for (k in -1..1) {
                c.drawRoundRect(RectF(bx + k * 16f - 6f, oy - 48f, bx + k * 16f + 6f, oy - 33f), 2f, 2f, p)
            }
            // Barstools & Lantern Halo
            p.color = Color.parseColor("#92400E")
            c.drawCircle(bx - 14f, oy - 8f, 4.5f, p)
            c.drawCircle(bx + 14f, oy - 8f, 4.5f, p)
            // Curling Steam
            strokeP.color = Color.argb(150, 255, 255, 255)
            strokeP.strokeWidth = 2.5f
            val stY = (frame * 1.1f) % 22f
            c.drawLine(bx, oy - 64f - stY, bx + sin(frame * 0.1f) * 5f, oy - 76f - stY, strokeP)
        }

        // 3. Retro Pixel Arcade (Center-Left: x = -32)
        if (lv("arcade") > 0) {
            val bx = ox - 32f
            p.color = Color.parseColor("#1E1B4B")
            c.drawRoundRect(RectF(bx - 26f, oy - 68f, bx + 26f, oy - 3f), 7f, 7f, p)
            // Neon Marquee Sign
            p.color = Color.parseColor("#EC4899")
            c.drawRoundRect(RectF(bx - 29f, oy - 74f, bx + 29f, oy - 61f), 5f, 5f, p)
            // Animated Twin CRT Screens
            p.color = if ((frame / 10) % 2L == 0L) Color.parseColor("#22D3EE") else Color.parseColor("#34D399")
            c.drawRoundRect(RectF(bx - 19f, oy - 52f, bx - 3f, oy - 32f), 3f, 3f, p)
            p.color = if ((frame / 10) % 2L == 0L) Color.parseColor("#F472B6") else Color.parseColor("#FACC15")
            c.drawRoundRect(RectF(bx + 3f, oy - 52f, bx + 19f, oy - 32f), 3f, 3f, p)
        }

        // 4. Cozy Cyber-Loft (Center-Right: x = +42)
        if (lv("loft") > 0) {
            val bx = ox + 42f
            val stories = min(3, 1 + lv("loft") / 10)
            val lh = 50f + (stories - 1) * 20f
            p.color = Color.parseColor("#334155")
            c.drawRoundRect(RectF(bx - 32f, oy - lh, bx + 32f, oy - 3f), 8f, 8f, p)
            // Sloped Neo-Tokyo Roof + Trim
            p.color = Color.parseColor("#FF5A36")
            c.drawRoundRect(RectF(bx - 36f, oy - lh - 8f, bx + 36f, oy - lh + 3f), 5f, 5f, p)
            // Glowing Warm Windows
            p.color = Color.parseColor("#FDE68A")
            for (s in 0 until stories) {
                val wy = oy - 24f - s * 20f
                c.drawRoundRect(RectF(bx - 22f, wy - 9f, bx - 4f, wy + 4f), 3f, 3f, p)
                c.drawRoundRect(RectF(bx + 4f, wy - 9f, bx + 22f, wy + 4f), 3f, 3f, p)
            }
        }

        // 5. Misty Sky Onsen (Right Cliff: x = +116)
        if (lv("onsen") > 0) {
            val bx = ox + 116f
            // Hinoki wood screen behind bath
            p.color = Color.parseColor("#92400E")
            c.drawRoundRect(RectF(bx - 28f, oy - 30f, bx + 28f, oy - 8f), 3f, 3f, p)
            // Glowing Radial Mineral Spring
            p.shader = RadialGradient(bx, oy - 5f, 28f, Color.parseColor("#67E8F9"), Color.parseColor("#0284C7"), Shader.TileMode.CLAMP)
            c.drawOval(RectF(bx - 30f, oy - 14f, bx + 30f, oy + 4f), p)
            p.shader = null
            // Mossy Boulders
            p.color = Color.parseColor("#475569")
            c.drawCircle(bx - 26f, oy - 6f, 7f, p)
            c.drawCircle(bx + 26f, oy - 6f, 7f, p)
            // Rising Steam Puffs
            p.color = Color.argb(125, 255, 255, 255)
            val rise = (frame * 0.9f) % 26f
            c.drawCircle(bx - 8f, oy - 16f - rise, 6f, p)
            c.drawCircle(bx + 10f, oy - 22f - rise * 0.7f, 5f, p)
        }

        // 6. Neon Bonsai & Torii Shrine (Far Right: x = +178)
        if (lv("garden") > 0) {
            val bx = ox + 178f
            // Vermilion Torii Gate
            p.color = Color.parseColor("#EF4444")
            c.drawRect(bx - 22f, oy - 42f, bx - 17f, oy - 3f, p)
            c.drawRect(bx - 3f, oy - 42f, bx + 2f, oy - 3f, p)
            c.drawRoundRect(RectF(bx - 27f, oy - 46f, bx + 7f, oy - 40f), 3f, 3f, p)
            c.drawRect(bx - 23f, oy - 34f, bx + 3f, oy - 31f, p)
            // Gnarled Sakura Bonsai
            strokeP.color = Color.parseColor("#78350F")
            strokeP.strokeWidth = 6f
            val trunk = Path().apply {
                moveTo(bx + 16f, oy - 3f)
                quadTo(bx + 6f, oy - 24f, bx + 18f, oy - 46f)
            }
            c.drawPath(trunk, strokeP)
            p.color = Color.parseColor("#F472B6")
            c.drawCircle(bx + 12f, oy - 54f, 18f, p)
            p.color = Color.parseColor("#F9A8D4")
            c.drawCircle(bx + 24f, oy - 46f, 14f, p)
        }
    }

    private fun drawHarborRealmBuildings(c: Canvas, ox: Float, oy: Float, lv: (String) -> Int) {
        // Airship Dock Pier
        if (lv("airship_dock") > 0) {
            p.color = Color.parseColor("#92400E")
            c.drawRoundRect(RectF(ox - 135f, oy - 22f, ox - 85f, oy - 14f), 3f, 3f, p)
            p.color = Color.parseColor("#FDE047")
            c.drawCircle(ox - 130f, oy - 28f, 5f, p)
        }
        // Cyber-Neko Boba Café
        if (lv("cat_cafe") > 0) {
            val bx = ox - 55f
            p.color = Color.parseColor("#FCE7F3")
            c.drawRoundRect(RectF(bx - 28f, oy - 52f, bx + 28f, oy - 4f), 8f, 8f, p)
            p.color = Color.parseColor("#EC4899")
            // Cat ears on roof!
            val ears = Path().apply {
                moveTo(bx - 22f, oy - 52f); lineTo(bx - 14f, oy - 68f); lineTo(bx - 4f, oy - 52f)
                moveTo(bx + 4f, oy - 52f); lineTo(bx + 14f, oy - 68f); lineTo(bx + 22f, oy - 52f)
                close()
            }
            c.drawPath(ears, p)
            c.drawRoundRect(RectF(bx - 30f, oy - 36f, bx + 30f, oy - 26f), 4f, 4f, p)
        }
        // Hologram Idol Stage with Sweeping Concert Lasers!
        if (lv("synth_stage") > 0) {
            val bx = ox + 15f
            val sweep = sin(frame * 0.07f) * 24f
            p.color = Color.argb(65, 34, 211, 238)
            val beam = Path().apply {
                moveTo(bx, oy - 8f); lineTo(bx - 35f + sweep, oy - 120f); lineTo(bx - 8f + sweep, oy - 120f); close()
            }
            c.drawPath(beam, p)
            p.color = Color.parseColor("#312E81")
            c.drawRoundRect(RectF(bx - 26f, oy - 18f, bx + 26f, oy - 4f), 5f, 5f, p)
        }
        // Valkyrie Chibi-Mecha
        if (lv("mecha_bay") > 0) {
            val bx = ox + 75f
            p.color = Color.parseColor("#F8FAFC")
            c.drawRoundRect(RectF(bx - 16f, oy - 58f, bx + 16f, oy - 16f), 6f, 6f, p)
            p.color = Color.parseColor("#FF5A36")
            c.drawRect(bx - 22f, oy - 54f, bx - 14f, oy - 32f, p)
            c.drawRect(bx + 14f, oy - 54f, bx + 22f, oy - 32f, p)
            p.color = Color.parseColor("#38BDF8")
            c.drawRoundRect(RectF(bx - 10f, oy - 50f, bx + 10f, oy - 43f), 3f, 3f, p)
        }
        // Geodesic Biodome
        if (lv("cloud_greenhouse") > 0) {
            val bx = ox + 118f
            p.color = Color.argb(145, 110, 231, 183)
            c.drawArc(RectF(bx - 26f, oy - 48f, bx + 26f, oy + 4f), 180f, 180f, true, p)
        }
    }

    private fun drawAstralRealmBuildings(c: Canvas, ox: Float, oy: Float, lv: (String) -> Int) {
        // Floating Sky Castle Citadel
        if (lv("castle") > 0) {
            val bx = ox - 20f
            p.color = Color.parseColor("#312E81")
            c.drawRoundRect(RectF(bx - 36f, oy - 88f, bx + 36f, oy - 4f), 8f, 8f, p)
            p.color = Color.parseColor("#4338CA")
            c.drawRect(bx - 18f, oy - 118f, bx + 18f, oy - 84f, p)
            p.color = Color.parseColor("#FBBF24")
            val spire = Path().apply {
                moveTo(bx, oy - 142f); lineTo(bx - 16f, oy - 116f); lineTo(bx + 16f, oy - 116f); close()
            }
            c.drawPath(spire, p)
        }
        // Zero-G Hyperbolic Sphere
        if (lv("zero_g_dojo") > 0) {
            val bx = ox - 92f
            val hover = sin(frame * 0.08f) * 6f
            p.color = Color.parseColor("#38BDF8")
            c.drawCircle(bx, oy - 44f + hover, 18f, p)
            strokeP.color = Color.parseColor("#FDE047")
            strokeP.strokeWidth = 2.5f
            c.drawOval(RectF(bx - 26f, oy - 50f + hover, bx + 26f, oy - 38f + hover), strokeP)
        }
        // Planetary Aurora Spire & Lunar Palace
        if (lv("aurora_lighthouse") > 0) {
            val bx = ox + 56f
            p.color = Color.parseColor("#E0E7FF")
            c.drawRoundRect(RectF(bx - 10f, oy - 96f, bx + 10f, oy - 4f), 4f, 4f, p)
            p.color = Color.parseColor("#34D399")
            c.drawCircle(bx, oy - 102f, 9f, p)
        }
        if (lv("lunar_palace") > 0) {
            val bx = ox + 108f
            p.color = Color.parseColor("#C7D2FE")
            c.drawRoundRect(RectF(bx - 26f, oy - 44f, bx + 26f, oy - 4f), 6f, 6f, p)
            p.color = Color.parseColor("#818CF8")
            c.drawRoundRect(RectF(bx - 32f, oy - 52f, bx + 32f, oy - 40f), 5f, 5f, p)
        }
    }

    private fun drawLanternGarland(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float) {
        val curve = Path().apply {
            moveTo(x1, y1)
            quadTo((x1 + x2) * 0.5f, max(y1, y2) + 16f, x2, y2)
        }
        strokeP.color = Color.argb(140, 148, 163, 184)
        strokeP.strokeWidth = 1.6f
        c.drawPath(curve, strokeP)
        for (i in 1..5) {
            val t = i / 6f
            val lx = x1 + (x2 - x1) * t
            val ly = y1 + (y2 - y1) * t + sin(t * Math.PI).toFloat() * 11f
            p.color = if (i % 2 == 0) Color.parseColor("#FF5A36") else Color.parseColor("#FDE047")
            c.drawCircle(lx, ly + 3f, 3.8f, p)
        }
    }

    private fun drawDetailedSuzuAndPets(c: Canvas, centerOffset: Float, groundY: Float) {
        val sx = centerOffset + sin(frame * 0.024f) * 68f
        val jump = if (jumpTicks > 0) {
            jumpTicks--
            -sin((jumpTicks / 20f) * Math.PI).toFloat() * 24f
        } else {
            -abs(cos(frame * 0.13f)) * 3.5f
        }
        val sy = groundY + jump

        // Ground shadow
        p.color = Color.argb(95, 6, 78, 59)
        c.drawOval(RectF(sx - 16f, groundY - 2f, sx + 16f, groundY + 4f), p)

        // Overdrive Flame Halo
        if (snapshot.overdrive) {
            p.shader = RadialGradient(sx, sy - 28f, 36f, Color.argb(105, 255, 90, 54), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawCircle(sx, sy - 28f, 36f, p)
            p.shader = null
        }

        // Outfit Colors
        val (outfitMain, outfitTrim) = when (snapshot.activeOutfit) {
            "neon_tracksuit" -> "#06B6D4" to "#A3E635"
            "sakura_yukata" -> "#F472B6" to "#DC2626"
            "starlight_idol" -> "#8B5CF6" to "#FBBF24"
            "astral_empress" -> "#E0E7FF" to "#38BDF8"
            else -> "#F8FAFC" to "#FF5A36"
        }

        // Swaying Shaded Twin-Tails
        val sway = sin(frame * 0.12f) * 3.5f
        p.color = Color.parseColor("#2A1F54")
        c.drawRoundRect(RectF(sx - 23f, sy - 46f + sway, sx - 13f, sy - 16f + sway), 6f, 6f, p)
        c.drawRoundRect(RectF(sx + 13f, sy - 46f - sway, sx + 23f, sy - 16f - sway), 6f, 6f, p)
        p.color = Color.parseColor("#38BDF8")
        c.drawRoundRect(RectF(sx - 21f, sy - 24f + sway, sx - 15f, sy - 18f + sway), 3f, 3f, p)
        c.drawRoundRect(RectF(sx + 15f, sy - 24f - sway, sx + 21f, sy - 18f - sway), 3f, 3f, p)

        // Legs & Kinetic Sneakers
        val stride = sin(frame * 0.22f) * 3f
        p.color = Color.parseColor("#1E293B")
        c.drawRoundRect(RectF(sx - 8f, sy - 12f + stride, sx - 2f, sy), 3f, 3f, p)
        c.drawRoundRect(RectF(sx + 2f, sy - 12f - stride, sx + 8f, sy), 3f, 3f, p)

        // Outfit Torso
        p.color = Color.parseColor(outfitMain)
        c.drawRoundRect(RectF(sx - 13f, sy - 31f, sx + 13f, sy - 9f), 8f, 8f, p)
        p.color = Color.parseColor(outfitTrim)
        c.drawRoundRect(RectF(sx - 3.5f, sy - 29f, sx + 3.5f, sy - 10f), 2f, 2f, p)

        // Head & Anime Face
        p.color = Color.parseColor("#FFEAD9")
        c.drawCircle(sx, sy - 43f, 14.5f, p)
        // Crown Hair & Bangs + Specular Shine
        p.color = Color.parseColor("#2A1F54")
        c.drawArc(RectF(sx - 16f, sy - 59f, sx + 16f, sy - 33f), 180f, 180f, true, p)
        strokeP.color = Color.argb(120, 125, 211, 252)
        strokeP.strokeWidth = 2f
        c.drawArc(RectF(sx - 11f, sy - 55f, sx + 11f, sy - 43f), 200f, 140f, false, strokeP)

        // Cat-Ear Cyber Headphones
        p.color = Color.parseColor(outfitTrim)
        val earL = Path().apply { moveTo(sx - 15f, sy - 53f); lineTo(sx - 10f, sy - 65f); lineTo(sx - 3f, sy - 55f); close() }
        val earR = Path().apply { moveTo(sx + 15f, sy - 53f); lineTo(sx + 10f, sy - 65f); lineTo(sx + 3f, sy - 55f); close() }
        c.drawPath(earL, p)
        c.drawPath(earR, p)

        // Expressive Irises + Catchlights + Rosy Blush
        p.color = Color.argb(150, 255, 117, 151)
        c.drawOval(RectF(sx - 11f, sy - 41f, sx - 6f, sy - 38f), p)
        c.drawOval(RectF(sx + 6f, sy - 41f, sx + 11f, sy - 38f), p)

        val blink = (frame % 75L) < 3L
        if (blink) {
            strokeP.color = Color.parseColor("#1E1B4B")
            strokeP.strokeWidth = 2f
            c.drawLine(sx - 8f, sy - 43f, sx - 3f, sy - 43f, strokeP)
            c.drawLine(sx + 3f, sy - 43f, sx + 8f, sy - 43f, strokeP)
        } else {
            p.color = Color.parseColor("#1E1B4B")
            c.drawOval(RectF(sx - 8f, sy - 46.5f, sx - 3f, sy - 40f), p)
            c.drawOval(RectF(sx + 3f, sy - 46.5f, sx + 8f, sy - 40f), p)
            p.color = Color.WHITE
            c.drawCircle(sx - 6.2f, sy - 44.8f, 1.3f, p)
            c.drawCircle(sx + 4.8f, sy - 44.8f, 1.3f, p)
        }

        // --- Companion Pets Unlocked by Suzu's AI! ---
        val pets = snapshot.ownedPets
        if (pets.contains("holo_shiba")) {
            val px = sx - 28f
            val py = groundY - abs(sin(frame * 0.2f)) * 4f
            p.color = Color.parseColor("#FBBF24")
            c.drawRoundRect(RectF(px - 9f, py - 12f, px + 9f, py - 2f), 5f, 5f, p)
            c.drawCircle(px + 6f, py - 14f, 6.5f, p)
            p.color = Color.parseColor("#FEF3C7")
            c.drawCircle(px + 8f, py - 13f, 3f, p)
        }
        if (pets.contains("calico_drone")) {
            val dx = sx + 26f
            val dy = sy - 54f + sin(frame * 0.14f) * 5f
            p.color = Color.parseColor("#38BDF8")
            c.drawCircle(dx, dy, 7f, p)
            p.color = Color.WHITE
            c.drawCircle(dx, dy, 3f, p)
        }
        if (pets.contains("star_kitsune")) {
            val kx = sx + 32f
            val ky = groundY - abs(cos(frame * 0.18f)) * 4f
            p.color = Color.parseColor("#F8FAFC")
            c.drawRoundRect(RectF(kx - 10f, ky - 13f, kx + 8f, ky - 2f), 5f, 5f, p)
            p.color = Color.parseColor("#22D3EE")
            c.drawCircle(kx - 12f, ky - 10f, 6f, p)
        }
    }
}
