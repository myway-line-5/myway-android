package com.myway.app.ui.way

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.res.ResourcesCompat
import com.myway.app.R
import com.myway.app.data.local.WayStore

/**
 * 웨이의 방 설정 (상점과 같은 골격 — Jakob): 위 뒤로 · 전광판 SETTINGS / 카드 목록.
 * - 소리 카드: 배경음 · 효과음 = 켜기/끄기 + 음량 막대(끌어서 조절, 놓으면 효과음으로 들려줌)
 * - 진동 · 입장 인트로 · 내릴 때 알림 = 켜기/끄기
 * - 맨 아래 앱 설정 열기
 */
class WaySettingsView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    var onExit: (() -> Unit)? = null
    /** 진동 등 바뀐 설정을 방·미니게임에 바로 반영 */
    var onChanged: (() -> Unit)? = null
    var onAppSettings: (() -> Unit)? = null

    private val opts = BitmapFactory.Options().apply { inScaled = false }
    private fun bmp(id: Int): Bitmap = BitmapFactory.decodeResource(resources, id, opts)
    private val railUi = bmp(R.drawable.rail_ui)
    private val ledFrame = bmp(R.drawable.room_board)

    private var s = 1f; private var ox = 0f; private var oy = 0f
    private fun ux(u: Float) = ox + u * s
    private fun uy(u: Float) = oy + u * s
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val k = minOf(w / 206f, h / 458.5f).toInt().coerceAtLeast(1)
        s = k / 2f
        ox = ((w - 412 * s) / 2f).toInt().toFloat(); oy = ((h - 917 * s) / 2f).toInt().toFloat()
    }

    private val fill = Paint()
    private val px = WaySprite.pixelPaint
    private val dst = Rect()
    private val bold = Paint().apply { typeface = ResourcesCompat.getFont(ctx, R.font.galmuri11_bold) ?: Typeface.DEFAULT_BOLD; isAntiAlias = false }
    private val reg = Paint().apply { typeface = ResourcesCompat.getFont(ctx, R.font.galmuri11) ?: Typeface.DEFAULT; isAntiAlias = false }
    private val led = Paint().apply {
        typeface = ResourcesCompat.getFont(ctx, R.font.pressstart2p_regular) ?: Typeface.MONOSPACE
        isAntiAlias = true; textAlign = Paint.Align.CENTER; color = LED
    }

    fun open() {
        fx = FX_IN; fxAt = now(); exited = false; pressed = 0; drag = 0
        WayAudio.play(WayAudio.Sfx.BLOCK, .6f)
        invalidate()
    }
    fun back() {
        if (fx == FX_OUT) return
        fx = FX_OUT; fxAt = now(); WayAudio.play(WayAudio.Sfx.BLOCK, .6f); invalidate()
    }

    // ---------- 배치 (단위) ----------
    private class Row(val id: Int, val y: Float, val h: Float)
    private val rows = listOf(
        Row(MUSIC, 140f, 104f), Row(SFX, 252f, 104f),
        Row(VIB, 392f, 64f), Row(INTRO, 464f, 76f), Row(ALERT, 548f, 76f),
        Row(APP, 660f, 64f),
    )
    private fun on(id: Int) = when (id) {
        MUSIC -> WayStore.musicOn(); SFX -> WayStore.sfxOn(); VIB -> WayStore.vibOn()
        INTRO -> WayStore.introOn(); ALERT -> WayStore.leaveAlertOn(); else -> false
    }
    private fun set(id: Int, v: Boolean) {
        when (id) {
            MUSIC -> { WayStore.setMusic(v); WayAudio.refresh() }
            SFX -> WayStore.setSfx(v); VIB -> WayStore.setVib(v)
            INTRO -> WayStore.setIntro(v); ALERT -> WayStore.setLeaveAlert(v)
        }
        onChanged?.invoke()
    }
    private fun vol(id: Int) = if (id == MUSIC) WayStore.musicVol() else WayStore.sfxVol()
    private fun setVol(id: Int, v: Int) {
        if (id == MUSIC) { WayStore.setMusicVol(v); WayAudio.refresh() } else WayStore.setSfxVol(v)
    }

    // ---------- 그리기 ----------
    override fun onDraw(c: Canvas) {
        c.drawColor(BG)
        img(c, railUi, Rect(0, 0, 52, 52), 12f, 48f, 52f, 52f, pressed == HIT_BACK)
        img(c, ledFrame, null, 72f, 48f, 268f, 52f, false)
        led.textSize = 14 * s; c.drawText("SETTINGS", ux(206f), uy(81f), led)

        // 묶음 제목: 카드 위 여백 가운데 (카드와 겹치지 않게)
        label(c, WayStr.get(context, R.string.way_set_sound), 16f, 124f, 12f, GRAY, Paint.Align.LEFT, true)
        label(c, WayStr.get(context, R.string.way_set_etc), 16f, 376f, 12f, GRAY, Paint.Align.LEFT, true)
        label(c, WayStr.get(context, R.string.way_set_more), 16f, 644f, 12f, GRAY, Paint.Align.LEFT, true)
        rows.forEach { r ->
            val down = pressed == HIT_ROW + r.id && r.id == APP
            frame(c, 8f, r.y + if (down) 2f else 0f, 396f, r.h)
            val y = r.y + if (down) 2f else 0f
            when (r.id) {
                MUSIC, SFX -> {
                    val name = context.getString(if (r.id == MUSIC) R.string.way_set_music else R.string.way_set_sfx)
                    label(c, name, 28f, y + 30f, 15f, WHITE, Paint.Align.LEFT, true)
                    toggle(c, 324f, y + 16f, on(r.id))
                    slider(c, y + 70f, vol(r.id), on(r.id), drag == r.id)
                }
                APP -> {
                    label(c, WayStr.get(context, R.string.way_set_app), 28f, y + 32f, 15f, WHITE, Paint.Align.LEFT, true)
                    label(c, WayStr.get(context, R.string.way_set_app_d), 376f - 20f, y + 32f, 11f, GRAY, Paint.Align.RIGHT, false)
                    arrow(c, 368f, y + 32f)
                }
                else -> {
                    val (t0, d0) = when (r.id) {
                        VIB -> R.string.way_set_vib to 0
                        INTRO -> R.string.way_set_intro to R.string.way_set_intro_d
                        else -> R.string.way_set_alert to R.string.way_set_alert_d
                    }
                    if (d0 == 0) label(c, WayStr.get(context, t0), 28f, y + r.h / 2f, 15f, WHITE, Paint.Align.LEFT, true)
                    else {
                        label(c, WayStr.get(context, t0), 28f, y + 28f, 15f, WHITE, Paint.Align.LEFT, true)
                        label(c, WayStr.get(context, d0), 28f, y + 52f, 11f, GRAY, Paint.Align.LEFT, false)
                    }
                    toggle(c, 324f, y + r.h / 2f - 14f, on(r.id))
                }
            }
        }
        drawFx(c, now())
        if (fx != FX_NONE) postInvalidateOnAnimation()
    }

    /** 도트 판: 바깥 · 위 빛 · 몸통 */
    private fun frame(c: Canvas, x: Float, y: Float, w: Float, h: Float) {
        rect(c, x + 4f, y, w - 8f, h, INK); rect(c, x, y + 4f, w, h - 8f, INK)
        rect(c, x + 4f, y + 4f, w - 8f, h - 8f, PANEL); rect(c, x + 4f, y + 4f, w - 8f, 4f, PANEL_HI)
    }

    /** 도트 스위치 56×28: 켜짐 = 하늘색 + 손잡이 오른쪽 */
    private fun toggle(c: Canvas, x: Float, y: Float, v: Boolean) {
        rect(c, x + 4f, y, 48f, 28f, INK); rect(c, x, y + 4f, 56f, 20f, INK)
        rect(c, x + 4f, y + 4f, 48f, 20f, if (v) CYAN_SHADE else OFF)
        val kx = if (v) x + 32f else x + 4f
        rect(c, kx, y + 4f, 20f, 20f, if (v) CYAN else GRAY)
        rect(c, kx, y + 4f, 20f, 4f, WHITE)
    }

    /** 음량 막대: 24~332 · 오른쪽 숫자 */
    private fun slider(c: Canvas, cy: Float, v: Int, enabled: Boolean, active: Boolean) {
        val k = v / 100f
        rect(c, S0, cy - 4f, S1 - S0, 8f, INK)
        rect(c, S0, cy - 4f, (S1 - S0) * k, 8f, if (enabled) CYAN else OFF)
        val kx = S0 + (S1 - S0) * k - 8f
        rect(c, kx, cy - 12f - (if (active) 2f else 0f), 16f, 24f, INK)
        rect(c, kx + 4f, cy - 8f - (if (active) 2f else 0f), 8f, 16f, if (enabled) WHITE else GRAY)
        label(c, "$v", 380f, cy, 13f, if (enabled) LABEL else HINT, Paint.Align.RIGHT, true)
    }

    private fun arrow(c: Canvas, x: Float, cy: Float) {
        rect(c, x, cy - 8f, 4f, 16f, LABEL); rect(c, x + 4f, cy - 4f, 4f, 8f, LABEL)
    }

    private fun rect(c: Canvas, x: Float, y: Float, w: Float, h: Float, col: Int) {
        if (w <= 0f) return
        fill.color = col; c.drawRect(ux(x), uy(y), ux(x + w), uy(y + h), fill)
    }
    private fun label(c: Canvas, s0: String, x: Float, cy: Float, size: Float, color: Int, align: Paint.Align, b: Boolean, top: Boolean = false) {
        val p = if (b) bold else reg
        p.textSize = size * s; p.color = color; p.textAlign = align
        val fm = p.fontMetrics
        val yy = if (top) uy(cy) - fm.descent else uy(cy) - (fm.ascent + fm.descent) / 2f
        c.drawText(s0, ux(x), yy, p)
    }
    private fun img(c: Canvas, b: Bitmap, src: Rect?, x: Float, y: Float, w: Float, h: Float, dimmed: Boolean) {
        dst.set(ux(x).toInt(), uy(y).toInt(), ux(x + w).toInt(), uy(y + h).toInt())
        px.alpha = if (dimmed) 140 else 255; c.drawBitmap(b, src, dst, px); px.alpha = 255
    }

    // ---------- 픽셀 블록 전환 (상점과 같음) ----------
    private var fx = FX_NONE; private var fxAt = 0L; private var exited = false
    private var blockOrder = IntArray(0)
    private fun drawFx(c: Canvas, t: Long) {
        if (fx == FX_NONE) return
        val k = (t - fxAt) / BLOCK_MS.toFloat()
        when (fx) {
            FX_IN -> if (k >= 1f) fx = FX_NONE else blocks(c, 1f - k, false)
            FX_OUT -> { blocks(c, k, true); if (k >= 1f && !exited) { exited = true; onExit?.invoke() } }
        }
    }
    private fun blocks(c: Canvas, cov: Float, cover: Boolean) {
        val b = 32f * s
        val bc = (width / b).toInt() + 1; val br = (height / b).toInt() + 1
        if (blockOrder.size != bc * br) blockOrder = (0 until bc * br).shuffled().toIntArray()
        val n = blockOrder.size; val shown = (cov.coerceIn(0f, 1f) * n).toInt()
        fill.color = BG
        for (i in 0 until shown) {
            val id = if (cover) blockOrder[i] else blockOrder[n - 1 - i]
            val x = (id % bc) * b; val y = (id / bc) * b
            c.drawRect(x, y, x + b, y + b, fill)
        }
    }

    // ---------- 터치 ----------
    private var pressed = 0; private var drag = 0
    private fun hit(u: Float, v: Float): Int {
        if (u in 12f..64f && v in 48f..100f) return HIT_BACK
        rows.forEach { r ->
            if (v !in r.y..r.y + r.h || u !in 8f..404f) return@forEach
            if ((r.id == MUSIC || r.id == SFX) && v > r.y + 50f) return HIT_SLIDER + r.id
            return HIT_ROW + r.id                                       // 카드 어디든 = 스위치 (Fitts)
        }
        return 0
    }
    private fun volAt(u: Float) = (((u - S0) / (S1 - S0)) * 100f).toInt().coerceIn(0, 100)

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (fx != FX_NONE) return true
        val u = (e.x - ox) / s; val v = (e.y - oy) / s
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = hit(u, v)
                if (pressed >= HIT_SLIDER && on(pressed - HIT_SLIDER)) {
                    drag = pressed - HIT_SLIDER; setVol(drag, volAt(u)); parent?.requestDisallowInterceptTouchEvent(true)
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> if (drag != 0) { setVol(drag, volAt(u)); invalidate() }
            MotionEvent.ACTION_UP -> {
                val h = pressed; val d = drag; pressed = 0; drag = 0
                when {
                    d == SFX -> WayAudio.play(WayAudio.Sfx.TAP)             // 놓으면 그 크기로 들려줌
                    d != 0 -> Unit
                    h == HIT_BACK && hit(u, v) == h -> { WayAudio.play(WayAudio.Sfx.BACK); back() }
                    h >= HIT_ROW && h < HIT_SLIDER && hit(u, v) == h -> {
                        val id = h - HIT_ROW
                        if (id == APP) { WayAudio.play(WayAudio.Sfx.TAP); onAppSettings?.invoke() }
                        else { set(id, !on(id)); WayAudio.play(WayAudio.Sfx.SELECT); performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY) }
                    }
                }
                performClick(); invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { pressed = 0; drag = 0; invalidate() }
        }
        return true
    }
    override fun performClick(): Boolean = super.performClick()
    private fun now() = SystemClock.uptimeMillis()

    private companion object {
        const val MUSIC = 1; const val SFX = 2; const val VIB = 3; const val INTRO = 4; const val ALERT = 5; const val APP = 6
        const val HIT_BACK = 1; const val HIT_ROW = 10; const val HIT_SLIDER = 30
        const val S0 = 28f; const val S1 = 332f
        const val FX_NONE = 0; const val FX_IN = 1; const val FX_OUT = 3; const val BLOCK_MS = 250L
        const val BG = 0xFF0E1020.toInt(); const val INK = 0xFF0D0F2E.toInt(); const val PANEL = 0xFF1C2040.toInt(); const val PANEL_HI = 0xFF2A2F55.toInt()
        const val CYAN = 0xFF5CF2FF.toInt(); const val CYAN_SHADE = 0xFF2A9FB0.toInt(); const val OFF = 0xFF3A3F55.toInt(); const val LED = 0xFFFF8A1E.toInt()
        const val WHITE = 0xFFFFFFFF.toInt(); const val LABEL = 0xFFC8CDE1.toInt(); const val GRAY = 0xFF8A90B0.toInt(); const val HINT = 0xFF6B7186.toInt()
    }
}
