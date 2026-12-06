package com.cmf.suzuworld

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class IslandCanvasView(
    context: Context,
    private val onTapIsland: () -> Unit
) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFD166")
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private data class Floater(var x: Float, var y: Float, var label: String, var alpha: Int = 255)
    private val floaters = mutableListOf<Floater>()
    private var frame = 0L
    private var jumpTicks = 0
    private var skyShader: Shader? = null
    private var lastH = 0

    var snapshot: WorldSnapshot = WorldSnapshot()

    fun spawnFloater(label: String) {
        if (width <= 0) return
        val rx = width * (0.35f + Random.nextFloat() * 0.30f)
        val ry = height * 0.52f
        floaters.add(Floater(rx, ry, label, 255))
        jumpTicks = 18
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) {
            onTapIsland()
            return true
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 10f || h <= 10f) return
        frame++

        if (skyShader == null || lastH != height) {
            lastH = height
            skyShader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(
                    Color.parseColor("#0A0E1F"),
                    Color.parseColor("#161F3E"),
                    Color.parseColor("#232E5C")
                ),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        // 1. Cyber Twilight Sky
        paint.shader = skyShader
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        // Twinkling Stars
        for (i in 0 until 26) {
            val sx = ((i * 173 + 29) % w.toInt()).toFloat()
            val sy = ((i * 67 + 19) % (h * 0.55f).toInt()).toFloat()
            val twinkle = ((frame + i * 7) % 30) < 20
            paint.color = if (twinkle) Color.parseColor("#7DD3FC") else Color.parseColor("#475569")
            canvas.drawCircle(sx, sy, if (i % 4 == 0) 3.2f else 2.0f, paint)
        }

        // Soft Drifting Cyber Clouds
        paint.color = Color.argb(38, 125, 211, 252)
        val c1x = ((frame * 0.45f) % (w + 220f)) - 110f
        val c2x = ((frame * 0.28f + w * 0.55f) % (w + 220f)) - 110f
        canvas.drawRoundRect(RectF(c1x, h * 0.16f, c1x + 150f, h * 0.23f), 30f, 30f, paint)
        canvas.drawRoundRect(RectF(c2x, h * 0.27f, c2x + 190f, h * 0.34f), 30f, 30f, paint)

        val bob = sin(frame * 0.05f) * (h * 0.014f)
        val cx = w * 0.5f
        val iy = h * 0.74f + bob
        val iw = w * 0.84f

        val lvs = snapshot.buildingLevels
        fun lv(id: String) = lvs[id] ?: 0

        // 2. Tier 6: Floating Sky Castle Silhouette rising above island center!
        if (lv("castle") > 0) {
            paint.color = Color.parseColor("#312E81")
            canvas.drawRoundRect(RectF(cx - iw * 0.11f, iy - h * 0.48f, cx + iw * 0.11f, iy - h * 0.04f), 12f, 12f, paint)
            paint.color = Color.parseColor("#4338CA")
            canvas.drawRect(cx - iw * 0.06f, iy - h * 0.58f, cx + iw * 0.06f, iy - h * 0.44f, paint)
            // Golden Floating Spire & Windows
            paint.color = Color.parseColor("#FBBF24")
            val spirePath = Path().apply {
                moveTo(cx, iy - h * 0.67f)
                lineTo(cx - iw * 0.05f, iy - h * 0.57f)
                lineTo(cx + iw * 0.05f, iy - h * 0.57f)
                close()
            }
            canvas.drawPath(spirePath, paint)
            canvas.drawCircle(cx, iy - h * 0.48f, 8f, paint)
        }

        // 3. Anti-Gravity Under-Crystal & Floating Cliff Base
        paint.color = Color.parseColor("#0E7490")
        val rockPath = Path().apply {
            moveTo(cx - iw * 0.42f, iy + 8f)
            lineTo(cx + iw * 0.42f, iy + 8f)
            lineTo(cx + iw * 0.18f, iy + h * 0.17f)
            lineTo(cx, iy + h * 0.22f)
            lineTo(cx - iw * 0.18f, iy + h * 0.17f)
            close()
        }
        canvas.drawPath(rockPath, paint)

        // Pulsing Cyan Levitation Core
        paint.color = Color.argb(170, 56, 189, 248)
        canvas.drawOval(RectF(cx - iw * 0.24f, iy + h * 0.18f, cx + iw * 0.24f, iy + h * 0.23f), paint)

        // Island Rock & Emerald Neon Turf
        paint.color = Color.parseColor("#1E293B")
        canvas.drawOval(RectF(cx - iw * 0.47f, iy - 14f, cx + iw * 0.47f, iy + 36f), paint)
        paint.color = Color.parseColor("#10B981")
        canvas.drawOval(RectF(cx - iw * 0.49f, iy - 24f, cx + iw * 0.49f, iy + 16f), paint)

        // Glowing Waterfall on right edge
        paint.color = Color.parseColor("#38BDF8")
        val wfX = cx + iw * 0.29f
        canvas.drawRoundRect(RectF(wfX, iy - 4f, wfX + 20f, iy + h * 0.21f), 8f, 8f, paint)
        paint.color = Color.WHITE
        val dropY = (frame * 3f) % (h * 0.18f)
        canvas.drawCircle(wfX + 10f, iy + dropY, 3.5f, paint)

        // 4. Unlocked Sanctuary Buildings on the Island!
        // Tier 5: Starlight Observatory (far left cliff)
        if (lv("observatory") > 0) {
            val ox = cx - iw * 0.36f
            paint.color = Color.parseColor("#94A3B8")
            canvas.drawArc(RectF(ox - 34f, iy - 62f, ox + 34f, iy + 4f), 180f, 180f, true, paint)
            paint.color = Color.parseColor("#FBBF24")
            canvas.save()
            canvas.rotate(-28f, ox + 10f, iy - 46f)
            canvas.drawRoundRect(RectF(ox + 6f, iy - 50f, ox + 42f, iy - 41f), 4f, 4f, paint)
            canvas.restore()
        }

        // Tier 1: Midnight Ramen Stall (left plaza)
        if (lv("ramen") > 0) {
            val rx = cx - iw * 0.22f
            paint.color = Color.parseColor("#78350F")
            canvas.drawRoundRect(RectF(rx - 36f, iy - 62f, rx + 36f, iy - 6f), 6f, 6f, paint)
            paint.color = Color.parseColor("#EF4444")
            canvas.drawRoundRect(RectF(rx - 42f, iy - 72f, rx + 42f, iy - 54f), 8f, 8f, paint)
            // Warm glowing lantern + rising steam
            paint.color = Color.parseColor("#FDE047")
            canvas.drawCircle(rx - 22f, iy - 42f, 7f, paint)
            canvas.drawCircle(rx + 22f, iy - 42f, 7f, paint)
            paint.color = Color.argb(150, 255, 255, 255)
            val steam = (frame * 1.4f) % 24f
            canvas.drawCircle(rx, iy - 76f - steam, 4.5f, paint)
        }

        // Tier 3: Retro Pixel Arcade (inner left)
        if (lv("arcade") > 0) {
            val ax = cx - iw * 0.08f
            paint.color = Color.parseColor("#1E1B4B")
            canvas.drawRoundRect(RectF(ax - 28f, iy - 78f, ax + 28f, iy - 6f), 8f, 8f, paint)
            paint.color = if ((frame / 12) % 2L == 0L) Color.parseColor("#22D3EE") else Color.parseColor("#F472B6")
            canvas.drawRoundRect(RectF(ax - 19f, iy - 64f, ax + 19f, iy - 38f), 4f, 4f, paint)
        }

        // Tier 0: Cozy Cyber-Loft (always built, grows taller with level!)
        if (lv("loft") > 0) {
            val lx = cx + iw * 0.07f
            val stories = (1 + (lv("loft") - 1) / 3).coerceAtMost(3)
            val lh = 56f + (stories - 1) * 22f
            paint.color = Color.parseColor("#334155")
            canvas.drawRoundRect(RectF(lx - 38f, iy - lh, lx + 38f, iy - 6f), 10f, 10f, paint)
            paint.color = Color.parseColor("#FF5A36")
            canvas.drawRoundRect(RectF(lx - 42f, iy - lh - 8f, lx + 42f, iy - lh + 4f), 6f, 6f, paint)
            paint.color = Color.parseColor("#7DD3FC")
            for (s in 0 until stories) {
                val wy = iy - 28f - s * 22f
                canvas.drawRoundRect(RectF(lx - 24f, wy - 10f, lx - 4f, wy + 4f), 3f, 3f, paint)
                canvas.drawRoundRect(RectF(lx + 4f, wy - 10f, lx + 24f, wy + 4f), 3f, 3f, paint)
            }
        }

        // Tier 4: Misty Sky Onsen (inner right)
        if (lv("onsen") > 0) {
            val ox = cx + iw * 0.23f
            paint.color = Color.parseColor("#475569")
            canvas.drawOval(RectF(ox - 36f, iy - 16f, ox + 36f, iy + 6f), paint)
            paint.color = Color.parseColor("#38BDF8")
            canvas.drawOval(RectF(ox - 30f, iy - 12f, ox + 30f, iy + 2f), paint)
            paint.color = Color.argb(140, 255, 255, 255)
            val bRise = (frame * 1.1f) % 28f
            canvas.drawCircle(ox - 10f, iy - 16f - bRise, 5f, paint)
            canvas.drawCircle(ox + 12f, iy - 22f - bRise * 0.7f, 4f, paint)
        }

        // Tier 2: Neon Bonsai Garden (far right cliff)
        if (lv("garden") > 0) {
            val gx = cx + iw * 0.37f
            paint.color = Color.parseColor("#78350F")
            canvas.drawRoundRect(RectF(gx - 6f, iy - 52f, gx + 6f, iy - 6f), 4f, 4f, paint)
            paint.color = Color.parseColor("#F472B6")
            canvas.drawCircle(gx - 12f, iy - 58f, 22f, paint)
            paint.color = Color.parseColor("#C084FC")
            canvas.drawCircle(gx + 14f, iy - 50f, 18f, paint)
        }

        // 5. Suzu's AI-Chosen Bonus Micro-Decorations!
        snapshot.aiDecorStyles.forEachIndexed { idx, style ->
            val dx = cx + ((idx % 5) - 2) * (iw * 0.15f)
            val dy = iy - 14f
            when (style) {
                "sakura" -> {
                    paint.color = Color.parseColor("#F472B6")
                    val fall = (frame * 1.2f + idx * 30f) % 55f
                    canvas.drawCircle(dx, iy - 70f + fall, 4.5f, paint)
                }
                "star_chime" -> {
                    paint.color = Color.parseColor("#FDE047")
                    canvas.drawCircle(dx, iy - 88f + sin(frame * 0.08f + idx) * 5f, 5.5f, paint)
                }
                "holo_cat" -> {
                    paint.color = Color.parseColor("#38BDF8")
                    canvas.drawRoundRect(RectF(dx - 8f, dy - 14f, dx + 8f, dy), 4f, 4f, paint)
                }
                else -> {
                    paint.color = Color.parseColor("#FF5A36")
                    canvas.drawCircle(dx, dy - 18f, 5f, paint)
                }
            }
        }

        // 6. Animated Suzu Walking & Jumping in the Foreground Plaza!
        val suzuX = cx + sin(frame * 0.025f) * (iw * 0.16f)
        val jumpY = if (jumpTicks > 0) {
            jumpTicks--
            -sin((jumpTicks / 18f) * Math.PI).toFloat() * 26f
        } else {
            -kotlin.math.abs(cos(frame * 0.12f)) * 4f
        }
        val sy = iy - 4f + jumpY

        // Workout Aura if Overdrive active
        if (snapshot.overdrive) {
            paint.color = Color.argb(75, 255, 90, 54)
            canvas.drawCircle(suzuX, sy - 28f, 34f + sin(frame * 0.2f) * 4f, paint)
        }

        // Twin-tails
        paint.color = Color.parseColor("#2E235C")
        canvas.drawRoundRect(RectF(suzuX - 24f, sy - 46f, suzuX - 14f, sy - 20f), 6f, 6f, paint)
        canvas.drawRoundRect(RectF(suzuX + 14f, sy - 46f, suzuX + 24f, sy - 20f), 6f, 6f, paint)
        // Cyber Hoodie
        paint.color = Color.parseColor("#F8FAFC")
        canvas.drawRoundRect(RectF(suzuX - 13f, sy - 30f, suzuX + 13f, sy - 6f), 8f, 8f, paint)
        paint.color = Color.parseColor("#FF5A36")
        canvas.drawRect(suzuX - 3.5f, sy - 28f, suzuX + 3.5f, sy - 8f, paint)
        // Head & Cat-Ear Headphones
        paint.color = Color.parseColor("#FFECDC")
        canvas.drawCircle(suzuX, sy - 42f, 14f, paint)
        paint.color = Color.parseColor("#2E235C")
        canvas.drawArc(RectF(suzuX - 15f, sy - 58f, suzuX + 15f, sy - 34f), 180f, 180f, true, paint)
        paint.color = Color.parseColor("#FF5A36")
        canvas.drawRoundRect(RectF(suzuX - 15f, sy - 63f, suzuX - 6f, sy - 54f), 3f, 3f, paint)
        canvas.drawRoundRect(RectF(suzuX + 6f, sy - 63f, suzuX + 15f, sy - 54f), 3f, 3f, paint)
        // Eyes
        paint.color = Color.parseColor("#0F172A")
        canvas.drawCircle(suzuX - 5f, sy - 41f, 2.3f, paint)
        canvas.drawCircle(suzuX + 5f, sy - 41f, 2.3f, paint)

        // 6. Floating Cookie-Clicker Spark Particles
        textPaint.textSize = h * 0.068f
        val it = floaters.iterator()
        while (it.hasNext()) {
            val f = it.next()
            f.y -= 2.2f
            f.alpha = (f.alpha - 9).coerceAtLeast(0)
            if (f.alpha == 0) {
                it.remove()
            } else {
                textPaint.alpha = f.alpha
                canvas.drawText(f.label, f.x, f.y, textPaint)
            }
        }
        textPaint.alpha = 255

        postInvalidateOnAnimation()
    }
}
