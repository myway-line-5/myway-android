package com.myway.app.ui.way

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.res.ResourcesCompat
import com.myway.app.R

/**
 * 웨이의 방 도움말: 방에 뭐가 있는지 한 장에 (설정과 같은 골격 — Jakob).
 * 위 뒤로 · 전광판 HELP / 카드 7개(아이콘 + 이름 + 한 줄) / 아래 엄지 자리 '닫기'(Fitts).
 */
class WayHelpView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    var onExit: (() -> Unit)? = null

    private val opts = BitmapFactory.Options().apply { inScaled = false }
    private fun bmp(id: Int): Bitmap = BitmapFactory.decodeResource(resources, id, opts)
    private val railUi = bmp(R.drawable.rail_ui)
    private val ledFrame = bmp(R.drawable.room_board)

    /** 아이콘(방 아래 버튼과 같은 그림) · 제목 · 설명 */
    private class Item(val icon: Bitmap?, val title: Int, val body: Int)
    private val items = listOf(
        Item(null, R.string.way_help_km, R.string.way_help_km_d),                       // 웨이 얼굴
        Item(bmp(R.drawable.room_ic_shop), R.string.way_help_shop, R.string.way_help_shop_d),
        Item(bmp(R.drawable.room_ic_closet), R.string.way_help_closet, R.string.way_help_closet_d),
        Item(bmp(R.drawable.room_ic_game), R.string.way_help_game, R.string.way_help_game_d),
        Item(bmp(R.drawable.room_ic_trophy), R.string.way_help_trophy, R.string.way_help_trophy_d),
        Item(null, R.string.way_help_play, R.string.way_help_play_d),                   // 웨이 들기
        Item(bmp(R.drawable.room_ic_help), R.string.way_help_trip, R.string.way_help_trip_d),
    )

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
    private val tint = Paint().apply { isFilterBitmap = false; colorFilter = PorterDuffColorFilter(CYAN, PorterDuff.Mode.SRC_IN) }
    private val dst = Rect()
    private val bold = Paint().apply { typeface = ResourcesCompat.getFont(ctx, R.font.galmuri11_bold) ?: Typeface.DEFAULT_BOLD; isAntiAlias = false }
    private val reg = Paint().apply { typeface = ResourcesCompat.getFont(ctx, R.font.galmuri11) ?: Typeface.DEFAULT; isAntiAlias = false }
    private val led = Paint().apply {
        typeface = ResourcesCompat.getFont(ctx, R.font.pressstart2p_regular) ?: Typeface.MONOSPACE
        isAntiAlias = true; textAlign = Paint.Align.CENTER; color = LED
    }

    fun open() { fx = FX_IN; fxAt = now(); exited = false; pressed = 0; WayAudio.play(WayAudio.Sfx.BLOCK, .6f); invalidate() }
    fun back() {
        if (fx == FX_OUT) return
        fx = FX_OUT; fxAt = now(); WayAudio.play(WayAudio.Sfx.BLOCK, .6f); invalidate()
    }

    override fun onDraw(c: Canvas) {
        val t = now()
        c.drawColor(BG)
        img(c, railUi, Rect(0, 0, 52, 52), 12f, 48f, 52f, 52f, pressed == HIT_BACK)
        img(c, ledFrame, null, 72f, 48f, 268f, 52f, false)
        led.textSize = 14 * s; c.drawText("HELP", ux(206f), uy(81f), led)

        items.forEachIndexed { i, it ->
            val y = TOP + i * STEP
            frame(c, 8f, y, 396f, CARD)
            // 아이콘 칸 (48×48, 하늘색 그림)
            rect(c, 20f, y + 16f, 48f, 48f, INK)
            when {
                it.icon != null -> {
                    val sc = minOf(32f / it.icon.width, 32f / it.icon.height)
                    val w = it.icon.width * sc; val h = it.icon.height * sc
                    dst.set(ux(44f - w / 2).toInt(), uy(y + 40f - h / 2).toInt(), ux(44f + w / 2).toInt(), uy(y + 40f + h / 2).toInt())
                    c.drawBitmap(it.icon, null, dst, tint)
                }
                else -> {                                                    // 웨이: 거리 = 웃음 · 놀기 = 통통
                    val hop = if (i == 5 && (t / 300) % 2 == 0L) 3f else 0f
                    WaySprite.drawDressed(c, context, if (i == 0) WaySprite.Face.SMILE else WaySprite.Face.EXCITED, WayCostumes.equipped(),
                        ux(24f), uy(y + 20f - hop), 40f * s, 40f * s, t, px)
                }
            }
            label(c, WayStr.get(context, it.title), 84f, y + 28f, 15f, WHITE, bold)
            label(c, context.getString(it.body), 84f, y + 52f, 12f, GRAY, reg)
        }

        // 닫기 (하늘색, 엄지 자리)
        val d = if (pressed == HIT_CLOSE) 4f else 0f
        if (d == 0f) plate(c, 64f, 840f, 284f, 52f, CYAN_SHADE)
        plate(c, 64f, 836f + d, 284f, 52f, CYAN)
        bold.textAlign = Paint.Align.CENTER
        label(c, WayStr.get(context, R.string.way_help_close), 206f, 862f + d, 15f, INK, bold)
        bold.textAlign = Paint.Align.LEFT

        drawFx(c, t)
        postInvalidateOnAnimation()                                          // 웨이 통통
    }

    private fun frame(c: Canvas, x: Float, y: Float, w: Float, h: Float) {
        rect(c, x + 4f, y, w - 8f, h, INK); rect(c, x, y + 4f, w, h - 8f, INK)
        rect(c, x + 4f, y + 4f, w - 8f, h - 8f, PANEL); rect(c, x + 4f, y + 4f, w - 8f, 4f, PANEL_HI)
    }
    private fun plate(c: Canvas, x: Float, y: Float, w: Float, h: Float, col: Int) {
        rect(c, x + 4f, y, w - 8f, h, INK); rect(c, x, y + 4f, w, h - 8f, INK); rect(c, x + 4f, y + 4f, w - 8f, h - 8f, col)
    }
    private fun rect(c: Canvas, x: Float, y: Float, w: Float, h: Float, col: Int) {
        fill.color = col; c.drawRect(ux(x), uy(y), ux(x + w), uy(y + h), fill)
    }
    private fun label(c: Canvas, s0: String, x: Float, cy: Float, size: Float, color: Int, p: Paint) {
        p.textSize = size * s; p.color = color
        val fm = p.fontMetrics
        c.drawText(s0, ux(x), uy(cy) - (fm.ascent + fm.descent) / 2f, p)
    }
    private fun img(c: Canvas, b: Bitmap, src: Rect?, x: Float, y: Float, w: Float, h: Float, dimmed: Boolean) {
        dst.set(ux(x).toInt(), uy(y).toInt(), ux(x + w).toInt(), uy(y + h).toInt())
        px.alpha = if (dimmed) 140 else 255; c.drawBitmap(b, src, dst, px); px.alpha = 255
    }

    // ---------- 픽셀 블록 전환 ----------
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
    private var pressed = 0
    private fun hit(e: MotionEvent): Int {
        val u = (e.x - ox) / s; val v = (e.y - oy) / s
        return when {
            u in 12f..64f && v in 48f..100f -> HIT_BACK
            u in 64f..348f && v in 828f..896f -> HIT_CLOSE
            else -> 0
        }
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (fx != FX_NONE) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = hit(e); invalidate() }
            MotionEvent.ACTION_UP -> {
                val h = pressed; pressed = 0
                if (h != 0 && h == hit(e)) { performClick(); WayAudio.play(WayAudio.Sfx.BACK); back() }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { pressed = 0; invalidate() }
        }
        return true
    }
    override fun performClick(): Boolean = super.performClick()
    private fun now() = SystemClock.uptimeMillis()

    private companion object {
        const val TOP = 116f; const val STEP = 98f; const val CARD = 90f
        const val HIT_BACK = 1; const val HIT_CLOSE = 2
        const val FX_NONE = 0; const val FX_IN = 1; const val FX_OUT = 3; const val BLOCK_MS = 250L
        const val BG = 0xFF0E1020.toInt(); const val INK = 0xFF0D0F2E.toInt(); const val PANEL = 0xFF1C2040.toInt(); const val PANEL_HI = 0xFF2A2F55.toInt()
        const val CYAN = 0xFF5CF2FF.toInt(); const val CYAN_SHADE = 0xFF2A9FB0.toInt(); const val LED = 0xFFFF8A1E.toInt()
        const val WHITE = 0xFFFFFFFF.toInt(); const val GRAY = 0xFF8A90B0.toInt()
    }
}
