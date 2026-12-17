package com.t1deedyn.jarvis

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import kotlin.math.min
import kotlin.math.sin

class JarvisDashboardView(
    context: Context,
    private val onAction: (Action) -> Unit
) : View(context) {

    enum class Action { MICROPHONE, APPS, WEATHER, VOICE_SETTINGS, WAKE_TOGGLE }

    private val density = resources.displayMetrics.density
    private fun dp(value: Float) = value * density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var startedAt = System.currentTimeMillis()
    private var statusTitle = "СИСТЕМА ГОТОВА"
    private var statusDetail = "Нажми один раз, чтобы включить постоянное прослушивание"
    private var lastCommand = "Ожидаю первую команду"

    private val bgTop = Color.rgb(15, 7, 12)
    private val bgBottom = Color.rgb(29, 9, 18)
    private var cyan = Color.rgb(255, 65, 78)
    private var accentGlow = Color.argb(48, 255, 65, 78)
    private var accentDark = Color.rgb(110, 22, 35)
    private val pale = Color.rgb(220, 245, 255)
    private val muted = Color.rgb(116, 151, 174)

    init {
        isClickable = true
        contentDescription = "JARVIS. Голосовой помощник. Нажми один раз для постоянного голосового режима."
    }

    fun setStatus(title: String, detail: String) {
        statusTitle = title
        statusDetail = detail
        invalidate()
    }

    fun setAccentColor(color: Int) {
        cyan = color
        accentGlow = Color.argb(48, Color.red(color), Color.green(color), Color.blue(color))
        accentDark = Color.rgb(Color.red(color) * 45 / 100, Color.green(color) * 45 / 100, Color.blue(color) * 45 / 100)
        invalidate()
    }

    fun setLastCommand(command: String) {
        lastCommand = command
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val t = (System.currentTimeMillis() - startedAt) / 1000f
        paint.shader = LinearGradient(0f, 0f, w, h, bgTop, bgBottom, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        // Subtle technical grid.
        paint.color = Color.argb(18, Color.red(cyan), Color.green(cyan), Color.blue(cyan))
        paint.strokeWidth = dp(0.6f)
        val grid = dp(34f)
        var x = 0f
        while (x < w) {
            canvas.drawLine(x, 0f, x, h, paint)
            x += grid
        }
        var y = 0f
        while (y < h) {
            canvas.drawLine(0f, y, w, y, paint)
            y += grid
        }

        drawHeader(canvas, w)
        val centerX = w / 2f
        val centerY = h * 0.365f
        val orbRadius = min(w * 0.235f, h * 0.17f)
        drawReactor(canvas, centerX, centerY, orbRadius, t)
        drawStatus(canvas, w, h)
        drawCommandCards(canvas, w, h)
        drawFooter(canvas, w, h)

        postInvalidateDelayed(50)
    }

    private fun drawHeader(canvas: Canvas, w: Float) {
        paint.shader = null
        paint.color = cyan
        paint.textSize = dp(12f)
        paint.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        canvas.drawText("PERSONAL AI  /  SYSTEM ONLINE", dp(22f), dp(38f), paint)
        paint.color = pale
        paint.textSize = dp(25f)
        paint.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        canvas.drawText("J.A.R.V.I.S.", dp(22f), dp(72f), paint)
        paint.color = muted
        paint.textSize = dp(9f)
        paint.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        canvas.drawText("JUST A RATHER VERY INTELLIGENT SYSTEM", dp(23f), dp(91f), paint)

        val right = w - dp(22f)
        paint.color = Color.argb(35, Color.red(cyan), Color.green(cyan), Color.blue(cyan))
        canvas.drawRoundRect(RectF(right - dp(78f), dp(24f), right, dp(49f)), dp(12f), dp(12f), paint)
        paint.color = cyan
        paint.textSize = dp(9f)
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("2.3", right - dp(39f), dp(40f), paint)
        paint.textAlign = Paint.Align.LEFT
        paint.color = Color.argb(35, Color.red(cyan), Color.green(cyan), Color.blue(cyan))
        canvas.drawRoundRect(RectF(right - dp(78f), dp(55f), right, dp(80f)), dp(12f), dp(12f), paint)
        paint.color = cyan
        paint.textSize = dp(9f)
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("WAKE", right - dp(39f), dp(71f), paint)
        paint.textAlign = Paint.Align.LEFT
    }

    private fun drawReactor(canvas: Canvas, cx: Float, cy: Float, r: Float, t: Float) {
        val pulse = 1f + 0.025f * sin(t * 2.1f)
        val outer = r * 1.52f * pulse

        paint.shader = RadialGradient(cx, cy, outer, intArrayOf(
            accentGlow, Color.argb(14, Color.red(cyan), Color.green(cyan), Color.blue(cyan)), Color.TRANSPARENT
        ), null, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, outer, paint)
        paint.shader = null

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(1.2f)
        paint.color = Color.argb(100, Color.red(cyan), Color.green(cyan), Color.blue(cyan))
        canvas.drawCircle(cx, cy, r * 1.28f, paint)
        paint.strokeWidth = dp(2f)
        paint.color = Color.argb(165, Color.red(cyan), Color.green(cyan), Color.blue(cyan))
        canvas.drawArc(cx - r * 1.42f, cy - r * 1.42f, cx + r * 1.42f, cy + r * 1.42f,
            (t * 24f) % 360f, 235f, false, paint)
        canvas.drawArc(cx - r * 1.15f, cy - r * 1.15f, cx + r * 1.15f, cy + r * 1.15f,
            180f - (t * 35f) % 360f, 95f, false, paint)
        paint.style = Paint.Style.FILL

        paint.shader = RadialGradient(cx, cy, r, intArrayOf(
            accentDark, Color.rgb(38, 13, 23), Color.rgb(16, 7, 15)
        ), floatArrayOf(0f, 0.72f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r, paint)
        paint.shader = null

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(1f)
        paint.color = Color.argb(115, Color.red(cyan), Color.green(cyan), Color.blue(cyan))
        canvas.drawCircle(cx, cy, r * 0.88f, paint)
        paint.style = Paint.Style.FILL

        paint.color = accentGlow
        canvas.drawCircle(cx, cy, r * 0.69f, paint)
        paint.color = pale
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        paint.textSize = dp(31f)
        canvas.drawText("J", cx, cy + dp(10f), paint)
        paint.color = cyan
        paint.textSize = dp(8f)
        paint.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        canvas.drawText("VOICE CORE", cx, cy + r * 0.49f, paint)
        paint.textAlign = Paint.Align.LEFT
    }

    private fun drawStatus(canvas: Canvas, w: Float, h: Float) {
        val top = h * 0.565f
        paint.color = cyan
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = dp(11f)
        paint.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        canvas.drawText(statusTitle, w / 2f, top, paint)

        paint.color = pale
        paint.textSize = dp(13f)
        paint.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        val detail = if (statusDetail.length > 52) statusDetail.take(49) + "…" else statusDetail
        canvas.drawText(detail, w / 2f, top + dp(24f), paint)

        paint.color = muted
        paint.textSize = dp(9f)
        canvas.drawText("ПОСЛЕДНЯЯ КОМАНДА", w / 2f, top + dp(54f), paint)
        paint.color = Color.rgb(175, 207, 224)
        paint.textSize = dp(11f)
        val command = if (lastCommand.length > 48) lastCommand.take(45) + "…" else lastCommand
        canvas.drawText(command, w / 2f, top + dp(72f), paint)
        paint.textAlign = Paint.Align.LEFT
    }

    private fun drawCommandCards(canvas: Canvas, w: Float, h: Float) {
        val gap = dp(12f)
        val margin = dp(20f)
        val cardW = (w - margin * 2f - gap) / 2f
        val top = h * 0.735f
        val bottom = top + dp(66f)
        drawCard(canvas, RectF(margin, top, margin + cardW, bottom), "ПРИЛОЖЕНИЯ", "Все программы телефона", "▦")
        drawCard(canvas, RectF(margin + cardW + gap, top, w - margin, bottom), "ПОГОДА", "Прогноз на сегодня", "☼")
    }

    private fun drawCard(canvas: Canvas, rect: RectF, title: String, subtitle: String, symbol: String) {
        paint.color = Color.argb(220, 37, 13, 24)
        canvas.drawRoundRect(rect, dp(15f), dp(15f), paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(1f)
        paint.color = Color.argb(85, Color.red(cyan), Color.green(cyan), Color.blue(cyan))
        canvas.drawRoundRect(rect, dp(15f), dp(15f), paint)
        paint.style = Paint.Style.FILL
        paint.color = cyan
        paint.textSize = dp(18f)
        paint.typeface = Typeface.DEFAULT_BOLD
        canvas.drawText(symbol, rect.left + dp(13f), rect.top + dp(27f), paint)
        paint.color = pale
        paint.textSize = dp(10f)
        canvas.drawText(title, rect.left + dp(40f), rect.top + dp(27f), paint)
        paint.color = muted
        paint.textSize = dp(9f)
        canvas.drawText(subtitle, rect.left + dp(40f), rect.top + dp(45f), paint)
    }

    private fun drawFooter(canvas: Canvas, w: Float, h: Float) {
        val cx = w / 2f
        val cy = h - dp(48f)
        val r = dp(25f)
        paint.color = Color.argb(32, Color.red(cyan), Color.green(cyan), Color.blue(cyan))
        canvas.drawCircle(cx, cy, r + dp(9f), paint)
        paint.color = Color.argb(230, Color.red(cyan) * 60 / 100, Color.green(cyan) * 60 / 100, Color.blue(cyan) * 60 / 100)
        canvas.drawCircle(cx, cy, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(1.3f)
        paint.color = cyan
        canvas.drawCircle(cx, cy, r, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = dp(19f)
        canvas.drawText("●", cx, cy + dp(7f), paint)
        paint.color = muted
        paint.textSize = dp(8f)
        canvas.drawText("ГОЛОСОВОЙ РЕЖИМ", cx, h - dp(10f), paint)
        paint.textAlign = Paint.Align.LEFT
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            val w = width.toFloat()
            val h = height.toFloat()
            val x = event.x
            val y = event.y
            val micY = h - dp(48f)
            if (x > w - dp(112f) && y in dp(18f)..dp(52f)) {
                onAction(Action.VOICE_SETTINGS)
                performClick()
                return true
            }
            if (x > w - dp(112f) && y in dp(53f)..dp(86f)) {
                onAction(Action.WAKE_TOGGLE)
                performClick()
                return true
            }
            if (kotlin.math.abs(x - w / 2f) < dp(52f) && kotlin.math.abs(y - micY) < dp(55f)) {
                onAction(Action.MICROPHONE)
                performClick()
                return true
            }

            val top = h * 0.735f
            if (y in top..(top + dp(66f))) {
                if (x < w / 2f) onAction(Action.APPS) else onAction(Action.WEATHER)
                performClick()
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
