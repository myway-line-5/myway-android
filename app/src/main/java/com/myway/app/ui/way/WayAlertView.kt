package com.myway.app.ui.way

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.core.content.res.ResourcesCompat
import com.myway.app.R

/**
 * 웨이의 방 맨 위 알림: 열차 도착 2역 전 · 열차 도착(타셨어요?) · 지금 내리세요 등.
 * 방·상점·미니게임 어디 있든 덮어서 보여 주고, [SECONDS]초 뒤(또는 '지금 돌아가기') 안내 화면으로.
 * 큰 하늘색 버튼 하나만(Hick) · 엄지 닿는 아래쪽(Fitts) · 남은 시간 막대.
 */
class WayAlertView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    var onGo: (() -> Unit)? = null

    private var title = ""; private var sub = ""; private var at = 0L; private var done = false
    private var pressed = false

    fun show(title: String, sub: String) {
        this.title = title; this.sub = sub
        at = SystemClock.uptimeMillis(); done = false; pressed = false
        visibility = VISIBLE
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        WayAudio.play(WayAudio.Sfx.ALERT)
        invalidate()
    }
    val showing get() = visibility == VISIBLE && !done

    /** 뒤로가기 = 지금 돌아가기 */
    fun go() {
        if (done) return
        done = true; onGo?.invoke()
    }

    // ---------- 단위 좌표 (방과 같은 412×917) ----------
    private var s = 1f; private var ox = 0f; private var oy = 0f
    private fun ux(u: Float) = ox + u * s
    private fun uy(u: Float) = oy + u * s
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val k = minOf(w / 206f, h / 458.5f).toInt().coerceAtLeast(1)
        s = k / 2f
        ox = ((w - 412 * s) / 2f).toInt().toFloat(); oy = ((h - 917 * s) / 2f).toInt().toFloat()
    }

    private val fill = Paint()
    private val bold = Paint().apply { typeface = ResourcesCompat.getFont(ctx, R.font.galmuri11_bold) ?: Typeface.DEFAULT_BOLD; isAntiAlias = false }
    private val reg = Paint().apply { typeface = ResourcesCompat.getFont(ctx, R.font.galmuri11) ?: Typeface.DEFAULT; isAntiAlias = false }
    private val led = Paint().apply {
        typeface = ResourcesCompat.getFont(ctx, R.font.pressstart2p_regular) ?: Typeface.MONOSPACE
        isAntiAlias = true; textAlign = Paint.Align.CENTER; color = LED
    }

    private fun rect(x: Float, y: Float, w: Float, h: Float, col: Int) { fill.color = col; c0?.drawRect(ux(x), uy(y), ux(x + w), uy(y + h), fill) }
    private fun plate(x: Float, y: Float, w: Float, h: Float, edge: Int, body: Int) {
        rect(x + 4f, y, w - 8f, h, edge); rect(x, y + 4f, w, h - 8f, edge); rect(x + 4f, y + 4f, w - 8f, h - 8f, body)
    }
    private fun text(s0: String, cy: Float, size: Float, color: Int, p: Paint) {
        p.textSize = size * s; p.color = color; p.textAlign = Paint.Align.CENTER
        val fm = p.fontMetrics
        c0?.drawText(s0, ux(206f), uy(cy) - (fm.ascent + fm.descent) / 2f, p)
    }
    private var c0: Canvas? = null

    override fun onDraw(c: Canvas) {
        if (visibility != VISIBLE) return
        c0 = c
        val t = SystemClock.uptimeMillis(); val e = t - at
        val q = (e / 200f).coerceIn(0f, 1f)
        fill.color = OVERLAY; fill.alpha = (200 * q).toInt(); c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill); fill.alpha = 255
        val sc = 0.9f + 0.1f * (1f - (1f - q) * (1f - q))
        c.save(); c.scale(sc, sc, ux(206f), uy(440f))
        // 판 (하늘색 테두리 = 안내 알림)
        plate(32f, 236f, 348f, 400f, INK, CYAN)
        plate(40f, 244f, 332f, 384f, INK, PANEL)
        rect(44f, 248f, 324f, 4f, PANEL_HI)
        // 전광판 줄: 깜빡이는 NEXT STOP
        rect(56f, 264f, 300f, 36f, INK)
        if ((e / 450) % 2 == 0L) { led.textSize = 12f * s; c.drawText("NEXT STOP", ux(206f), uy(288f), led) }
        // 웨이: 놀란 얼굴로 통통
        val hop = if ((e / 300) % 2 == 0L) 0f else 4f
        WaySprite.drawDressed(c, context, WaySprite.Face.SURPRISED, WayCostumes.equipped(), ux(174f), uy(316f - hop), 64f * s, 64f * s, t, WaySprite.pixelPaint)
        text(title, 412f, 20f, WHITE, bold)
        text(sub, 444f, 14f, LABEL, bold)
        val left = ((SECONDS * 1000 - e) / 1000f).coerceAtLeast(0f)
        text(context.getString(R.string.way_leave_saved, kotlin.math.ceil(left).toInt()), 476f, 12f, GRAY, reg)
        // 남은 시간 막대
        rect(72f, 496f, 268f, 8f, INK)
        rect(72f, 496f, 268f * (left / SECONDS), 8f, CYAN)
        // 지금 돌아가기
        val d = if (pressed) 4f else 0f
        if (!pressed) plate(64f, 528f, 284f, 52f, CYAN_SHADE, CYAN_SHADE)
        plate(64f, 524f + d, 284f, 52f, CYAN, CYAN)
        text(WayStr.get(context, R.string.way_leave_go), 550f + d, 15f, INK, bold)
        c.restore()
        c0 = null
        if (e >= SECONDS * 1000) go()
        if (!done) postInvalidateOnAnimation()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (visibility != VISIBLE) return false
        val u = (e.x - ox) / s; val v = (e.y - oy) / s
        val inBtn = u in 64f..348f && v in 516f..588f
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = inBtn; invalidate() }
            MotionEvent.ACTION_UP -> { if (pressed && inBtn) { performClick(); go() }; pressed = false }
            MotionEvent.ACTION_CANCEL -> pressed = false
        }
        return true                                    // 뒤의 방·미니게임은 못 건드리게
    }
    override fun performClick(): Boolean = super.performClick()

    private companion object {
        const val SECONDS = 5
        const val OVERLAY = 0xFF05060C.toInt(); const val INK = 0xFF0D0F2E.toInt(); const val PANEL = 0xFF1C2040.toInt(); const val PANEL_HI = 0xFF2A2F55.toInt()
        const val CYAN = 0xFF5CF2FF.toInt(); const val CYAN_SHADE = 0xFF2A9FB0.toInt(); const val LED = 0xFFFF8A1E.toInt()
        const val WHITE = 0xFFFFFFFF.toInt(); const val LABEL = 0xFFC8CDE1.toInt(); const val GRAY = 0xFF8A90B0.toInt()
    }
}
