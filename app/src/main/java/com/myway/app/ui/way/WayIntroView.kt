package com.myway.app.ui.way

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.myway.app.R
import kotlin.math.PI
import kotlin.math.sin

/**
 * 웨이의 방 입장 인트로 (약 5.5초, 피그마 '2. 진입 화면').
 * 승강장 대기 → 문 열림·탑승 → 3량 열차가 왼쪽으로 지나감 → 다시 도착·같은 문으로 하차 → 32단위 블록 픽셀 전환.
 * 좌표는 피그마 단위(412×917, 1도트 = 4단위). 화면에는 도트가 정수 픽셀이 되도록 4단위 배율을 맞춰 그림.
 * 어디든 누르면 건너뛰기(바로 픽셀 전환).
 */
class WayIntroView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    var onFinished: (() -> Unit)? = null

    private val opts = BitmapFactory.Options().apply { inScaled = false }
    private fun bmp(id: Int): Bitmap = BitmapFactory.decodeResource(resources, id, opts)
    private val train = bmp(R.drawable.intro_train)
    private val doorL = bmp(R.drawable.intro_door_left)
    private val doorR = bmp(R.drawable.intro_door_right)
    private val inside = bmp(R.drawable.intro_interior)
    private val board = bmp(R.drawable.intro_board)
    private val ledOff = bmp(R.drawable.intro_led_off)
    private val ledText = bmp(R.drawable.intro_led_text)
    private val tap = bmp(R.drawable.intro_tap)
    private val platform = bmp(R.drawable.intro_platform)

    private val px = WaySprite.pixelPaint
    private val fill = Paint()
    private var start = 0L
    private var skipAt = -1f
    private var done = false
    private var order: IntArray = IntArray(0)

    // 화면 배치: s = 단위→픽셀 (4단위 = 정수 픽셀), (ox, oy) = 장면 왼쪽 위
    private var s = 1f; private var ox = 0f; private var oy = 0f

    fun play() { start = SystemClock.uptimeMillis(); skipAt = -1f; done = false; order = IntArray(0); cues = 0; postInvalidateOnAnimation() }

    /** 인트로 소리(배경음 없이): 문 열림 → 폴짝 → 문 닫힘 → 출발 → 도착 → 문 열림 → 폴짝 → 픽셀 전환 */
    private var cues = 0
    private fun sounds(t: Float) {
        if (skipAt >= 0f) { if (cues != ALL) { cues = ALL; WayAudio.play(WayAudio.Sfx.BLOCK, .6f) }; return }   // 건너뛰면 전환 소리만
        CUES.forEachIndexed { i, (at, sfx) ->
            if (t >= at && cues and (1 shl i) == 0) { cues = cues or (1 shl i); WayAudio.play(sfx) }
        }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val dot = minOf(w / 103, h / 229).coerceAtLeast(1)   // 장면 = 103×229 도트
        s = dot / 4f
        ox = ((w - W * s) / 2f).toInt().toFloat()        // 정수 픽셀로 맞춰 도트가 찌그러지지 않게
        oy = ((h - H * s) / 2f).toInt().toFloat()
        order = IntArray(0)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP && skipAt < 0f) { skipAt = minOf(now(), T_PIXEL); performClick() }
        return true
    }
    override fun performClick(): Boolean = super.performClick()

    private fun now() = (SystemClock.uptimeMillis() - start) / 1000f

    override fun onDraw(c: Canvas) {
        if (done || start == 0L) return
        val t = if (skipAt < 0f) now() else T_PIXEL + (now() - skipAt)
        sounds(t)
        val mid = (T_PIXEL + T_END) / 2f
        if (t < mid) scene(c, if (skipAt < 0f) t else skipAt.coerceAtMost(T_PIXEL))
        if (t >= T_PIXEL) blocks(c, t, mid)
        if (t >= T_END) { done = true; onFinished?.invoke(); return }
        postInvalidateOnAnimation()
    }

    private fun scene(c: Canvas, t: Float) {
        // 배경: 위 터널 + 선로 줄, 장면 밖 위·아래도 같은 색으로 채움
        c.drawColor(BG)
        fill.color = RAIL
        for (i in 0 until 8) rect(c, 0f, 280f + 68 * i, W, 4f)

        val dx = trainDx(t)
        val o = doorOpen(t)
        // 웨이 위치: 승강장(700) ↔ 객차 안(582), 탈 때·내릴 때 폴짝
        val (wy, inTrain, face) = when {
            t < 1.0f -> Triple(700f, false, WaySprite.Face.NORMAL)
            t < 1.5f -> Triple(jump(700f, 582f, (t - 1.0f) / 0.5f), true, WaySprite.Face.EXCITED)
            t < 4.4f -> Triple(582f, true, WaySprite.Face.SMILE)
            t < 4.9f -> Triple(jump(582f, 700f, (t - 4.4f) / 0.5f), t < 4.65f, WaySprite.Face.EXCITED)
            else -> Triple(700f, false, WaySprite.Face.EXCITED)
        }
        // 객차: 안쪽 → (탄 웨이) → 문 → 차체(문 구멍) 순서
        img(c, inside, 84f + dx, 260f)
        if (inTrain) way(c, 144f + if (t in 1.5f..4.4f) dx else 0f, wy, face)
        img(c, doorL, 84f - 124f * o + dx, 260f)
        img(c, doorR, 208f + 124f * o + dx, 260f)
        img(c, train, -600f + dx, 232f)
        img(c, platform, 0f, 828f)
        if (!inTrain) way(c, 144f, wy, face)
        // 장면 아래 남는 곳은 승강장 바닥색
        fill.color = FLOOR
        c.drawRect(0f, oy + 916f * s, width.toFloat(), height.toFloat(), fill)
        img(c, tap, 120f, 872f)

        // 전광판 + 흐르는 글씨 (30도트/초 = 120단위/초, 글씨 띠는 2회 반복 → 712단위마다 처음으로)
        img(c, board, 56f, 104f)
        img(c, ledOff, 68f, 140f)
        val shift = (t * 120f) % 712f
        c.save()
        c.clipRect(ux(68f), uy(140f), ux(68f + 276f), uy(140f + 76f))
        img(c, ledText, 68f - shift, 148f)
        c.restore()
    }

    /** 열차 이동량: 2.0–2.9s 왼쪽으로 출발(가속) → 빈 선로 → 3.1–3.9s 오른쪽에서 들어와 같은 자리 정차(감속) */
    private fun trainDx(t: Float): Float = when {
        t < 2.0f -> 0f
        t < 2.9f -> { val k = (t - 2.0f) / 0.9f; -1100f * k * k }
        t < 3.1f -> -1100f
        t < 3.9f -> { val k = (t - 3.1f) / 0.8f; 1012f * (1 - k) * (1 - k) }
        else -> 0f
    }

    /** 문 열림 0..1: 0.4–1.0 열림, 1.5–2.0 닫힘, 3.9–4.4 열림 */
    private fun doorOpen(t: Float): Float = when {
        t < 0.4f -> 0f
        t < 1.0f -> ease((t - 0.4f) / 0.6f)
        t < 1.5f -> 1f
        t < 2.0f -> 1f - ease((t - 1.5f) / 0.5f)
        t < 3.9f -> 0f
        t < 4.4f -> ease((t - 3.9f) / 0.5f)
        else -> 1f
    }

    private fun ease(k: Float) = 1f - (1f - k) * (1f - k)
    private fun jump(from: Float, to: Float, k: Float) = from + (to - from) * k - sin(k * PI).toFloat() * 48f

    /** 32단위 블록이 무작위로 덮었다가(앞 절반) 걷힘(뒤 절반) → 아래 메인화면이 드러남 */
    private fun blocks(c: Canvas, t: Float, mid: Float) {
        val b = 32f * s
        val cols = (width / b).toInt() + 1; val rows = (height / b).toInt() + 1
        if (order.size != cols * rows) order = (0 until cols * rows).shuffled().toIntArray()
        val n = order.size
        val shown = if (t < mid) ((t - T_PIXEL) / (mid - T_PIXEL) * n).toInt()   // 덮는 중: 앞에서부터 n개
                    else n - ((t - mid) / (T_END - mid) * n).toInt()            // 걷는 중: 남은 개수
        fill.color = BG
        for (i in 0 until shown.coerceIn(0, n)) {
            val k = if (t < mid) order[i] else order[n - 1 - i]
            val x = (k % cols) * b; val y = (k / cols) * b
            c.drawRect(x, y, x + b, y + b, fill)
        }
    }

    private fun ux(u: Float) = ox + u * s
    private fun uy(u: Float) = oy + u * s
    private fun rect(c: Canvas, x: Float, y: Float, w: Float, h: Float) {
        c.drawRect(if (x <= 0f) 0f else ux(x), uy(y), if (x + w >= W) width.toFloat() else ux(x + w), uy(y + h), fill)
    }
    private val dst = Rect()
    private fun img(c: Canvas, b: Bitmap, x: Float, y: Float) {
        dst.set(ux(x).toInt(), uy(y).toInt(), ux(x + b.width).toInt(), uy(y + b.height).toInt())
        c.drawBitmap(b, null, dst, px)
    }
    private fun way(c: Canvas, x: Float, y: Float, f: WaySprite.Face) =
        WaySprite.draw(c, context, f, ux(x), uy(y), (4 * s).toInt())

    private companion object {
        const val W = 412f; const val H = 917f
        const val T_PIXEL = 5.0f; const val T_END = 5.5f
        val CUES = listOf(0.35f to WayAudio.Sfx.DOOR_OPEN, 1.0f to WayAudio.Sfx.BOING, 1.5f to WayAudio.Sfx.DOOR_CLOSE,
            2.0f to WayAudio.Sfx.TRAIN_GO, 3.0f to WayAudio.Sfx.TRAIN_IN, 3.85f to WayAudio.Sfx.DOOR_OPEN,
            4.4f to WayAudio.Sfx.BOING, 5.0f to WayAudio.Sfx.BLOCK)
        val ALL = (1 shl CUES.size) - 1
        const val BG = 0xFF0E1020.toInt()      // 터널 벽
        const val RAIL = 0xFF1C2038.toInt()    // 선로 줄
        const val FLOOR = 0xFF1B1E33.toInt()   // 승강장 바닥
    }
}
