package com.myway.app.ui.aimode

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.myway.app.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * AI 모드 웨이 (픽셀 아님): 얼굴 없는 몸 그림 + 코드로 그린 표정(빛나는 하늘색 눈·입, 분홍 볼).
 * 상호작용
 *  - 터치: 통 튀며 반가운 표정
 *  - 쓰다듬기: 머리 위를 좌우로 문지르면 기분 좋은 표정 + 하트, 손 따라 살짝 기울어짐
 *  - 볼 당기기: 볼(바이저 양옆 아래)을 잡아 끌면 말랑하게 늘어남 → 놓으면 띠용 돌아옴
 *  - 가만히 있으면 가끔 눈 깜빡
 * 좌표는 원본 그림(252×250) 기준.
 */
class AiWayView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    enum class Face { NORMAL, SMILE, EXCITED, SURPRISED, SLEEPY, SAD, FLUSTERED, WINK, HEART, BLISS, THINK }

    /** 몸이 튀고 기울 때 코스튬 그림도 같이 (sx, sy, 기울기°) — 기준점은 웨이 발밑 */
    var onPose: ((Float, Float, Float) -> Unit)? = null

    /** 지금 화면 상태에 맞는 기본 표정 (상호작용이 끝나면 이리로 돌아옴) */
    var mood = Face.NORMAL
        set(v) { if (field != v) { field = v; if (now() > reactUntil) setFace(v) } }

    /** 모자를 쓰면 안테나 없는 몸 */
    var bare = false
        set(v) { if (field != v) { field = v; body = load(v); dirty = true; invalidate() } }

    private val opts = BitmapFactory.Options().apply { inScaled = false }
    private fun load(b: Boolean): Bitmap = BitmapFactory.decodeResource(resources, if (b) R.drawable.ai_way_bare_noface else R.drawable.ai_way_noface, opts)
    private var body = load(false)

    // ---------- 얼굴 ----------
    private var face = Face.NORMAL
    private var reactUntil = 0L
    private fun setFace(f: Face) { if (face != f) { face = f; dirty = true; invalidate() } }
    private fun react(f: Face, ms: Long) { reactUntil = now() + ms; setFace(f) }

    private val eye = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CYAN }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CYAN; alpha = 120; maskFilter = BlurMaskFilter(6f * SC, BlurMaskFilter.Blur.NORMAL) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CYAN; style = Paint.Style.STROKE; strokeWidth = 4.5f * SC; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val lineGlow = Paint(line).apply { alpha = 110; strokeWidth = 9f * SC; maskFilter = BlurMaskFilter(5f * SC, BlurMaskFilter.Blur.NORMAL) }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); alpha = 210 }
    private val blush = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PINK; maskFilter = BlurMaskFilter(4f * SC, BlurMaskFilter.Blur.NORMAL) }
    private val heartP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF7EB6.toInt() }
    private val path = Path(); private val oval = RectF()

    /** 몸 + 얼굴을 2배 크기 그림 한 장으로 (얼굴이 바뀔 때만 다시) → 볼 당기기는 이 그림을 그물처럼 늘려 그림 */
    private val sheet = Bitmap.createBitmap((IW * SC).toInt(), (IH * SC).toInt(), Bitmap.Config.ARGB_8888)
    private val sheetCanvas = Canvas(sheet)
    private var dirty = true; private var blinkOn = false
    private val bodyPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private fun compose() {
        val c = sheetCanvas
        c.drawColor(0, android.graphics.PorterDuff.Mode.CLEAR)
        oval.set(0f, 0f, IW * SC, IH * SC); c.drawBitmap(body, null, oval, bodyPaint)
        c.save(); c.scale(SC, SC)
        drawFace(c, if (blinkOn && face in BLINKABLE) Face.SLEEPY else face)
        c.restore()
        dirty = false
    }

    private fun drawFace(c: Canvas, f: Face) {
        val strong = f == Face.FLUSTERED || f == Face.BLISS || f == Face.HEART
        blush.alpha = if (strong) 235 else 150
        val bw = if (strong) 14f else 11f
        oval.set(70f - bw, 163f - 6f, 70f + bw, 163f + 6f); c.drawOval(oval, blush)
        oval.set(182f - bw, 163f - 6f, 182f + bw, 163f + 6f); c.drawOval(oval, blush)
        when (f) {
            Face.NORMAL -> { eyes(c, 11f, 16f, 0f); mouthCat(c) }
            Face.THINK -> { eyes(c, 10f, 14f, -6f, dx = 5f); flat(c, 118f, 168f, 134f) }
            Face.SMILE -> { arcs(c, up = true); smile(c, 14f) }
            Face.EXCITED -> { eyes(c, 13f, 18f, 0f, star = true); open(c) }
            Face.SURPRISED -> { eyes(c, 9f, 9f, 0f); o(c) }
            Face.SLEEPY -> { flat(c, 84f, 138f, 105f); flat(c, 145f, 138f, 166f); flat(c, 120f, 168f, 132f) }
            Face.SAD -> { eyes(c, 10f, 14f, 4f, sad = true); frown(c) }
            Face.FLUSTERED -> { chevrons(c); wavy(c) }
            Face.WINK -> { arc(c, 94.5f, 136f, true); eye1(c, 155.5f, 134.5f, 11f, 16f, false); smile(c, 12f) }
            Face.HEART -> { heart(c, 94.5f, 134f, 15f, eye); heart(c, 155.5f, 134f, 15f, eye); smile(c, 12f) }
            Face.BLISS -> { arcs(c, up = true, wide = true); w(c) }
        }
    }
    private fun eyes(c: Canvas, rx: Float, ry: Float, dy: Float, dx: Float = 0f, star: Boolean = false, sad: Boolean = false) {
        eye1(c, 94.5f + dx, 134.5f + dy, rx, ry, star, sad, left = true); eye1(c, 155.5f + dx, 134.5f + dy, rx, ry, star, sad, left = false)
    }
    private fun eye1(c: Canvas, x: Float, y: Float, rx: Float, ry: Float, star: Boolean, sad: Boolean = false, left: Boolean = true) {
        oval.set(x - rx, y - ry, x + rx, y + ry)
        c.drawOval(oval, glow); c.drawOval(oval, eye)
        if (sad) {                                                          // 처진 눈꺼풀: 바이저 색으로 비스듬히 덮음
            path.reset()
            path.moveTo(x - rx - 2, y - ry - 2); path.lineTo(x + rx + 2, y - ry - 2)
            path.lineTo(x + rx + 2, y - ry + if (left) 4f else 13f); path.lineTo(x - rx - 2, y - ry + if (left) 13f else 4f); path.close()
            visorFill.color = VISOR; c.drawPath(path, visorFill)
        }
        if (star) { oval.set(x - rx * 0.55f, y - ry * 0.6f, x - rx * 0.05f, y - ry * 0.1f); c.drawOval(oval, shine)
            c.drawCircle(x + rx * 0.35f, y + ry * 0.35f, rx * 0.18f, shine) }
        else { oval.set(x - rx * 0.5f, y - ry * 0.55f, x - rx * 0.1f, y - ry * 0.15f); c.drawOval(oval, shine) }
    }
    private val visorFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private fun stroke(c: Canvas, p: Path) { c.drawPath(p, lineGlow); c.drawPath(p, line) }
    private fun arc(c: Canvas, x: Float, y: Float, up: Boolean, wide: Boolean = false) {
        val w = if (wide) 13f else 11f; path.reset()
        if (up) { path.moveTo(x - w, y + 4f); path.quadTo(x, y - 12f, x + w, y + 4f) } else { path.moveTo(x - w, y - 4f); path.quadTo(x, y + 10f, x + w, y - 4f) }
        stroke(c, path)
    }
    private fun arcs(c: Canvas, up: Boolean, wide: Boolean = false) { arc(c, 94.5f, 136f, up, wide); arc(c, 155.5f, 136f, up, wide) }
    private fun chevrons(c: Canvas) {
        path.reset(); path.moveTo(86f, 124f); path.lineTo(102f, 134f); path.lineTo(86f, 144f); stroke(c, path)
        path.reset(); path.moveTo(164f, 124f); path.lineTo(148f, 134f); path.lineTo(164f, 144f); stroke(c, path)
    }
    private fun mouthCat(c: Canvas) {                                       // 원래 그림의 작은 입 (∇ 모양)
        path.reset(); path.moveTo(113f, 170f); path.quadTo(125f, 156f, 137f, 170f); path.quadTo(125f, 178f, 113f, 170f); path.close(); stroke(c, path)
    }
    private fun smile(c: Canvas, w: Float) { path.reset(); path.moveTo(125f - w, 164f); path.quadTo(125f, 180f, 125f + w, 164f); stroke(c, path) }
    private fun frown(c: Canvas) { path.reset(); path.moveTo(114f, 174f); path.quadTo(125f, 162f, 136f, 174f); stroke(c, path) }
    private fun flat(c: Canvas, x0: Float, y: Float, x1: Float) { path.reset(); path.moveTo(x0, y); path.lineTo(x1, y); stroke(c, path) }
    private fun open(c: Canvas) {
        path.reset(); path.moveTo(111f, 163f); path.quadTo(125f, 186f, 139f, 163f); path.close()
        c.drawPath(path, glow); c.drawPath(path, eye)
    }
    private fun o(c: Canvas) { oval.set(119f, 162f, 131f, 176f); c.drawOval(oval, lineGlow); c.drawOval(oval, line) }
    private fun wavy(c: Canvas) {
        path.reset(); path.moveTo(111f, 170f)
        path.quadTo(115.5f, 164f, 120f, 170f); path.quadTo(124.5f, 176f, 129f, 170f); path.quadTo(133.5f, 164f, 138f, 170f); stroke(c, path)
    }
    private fun w(c: Canvas) {
        path.reset(); path.moveTo(113f, 166f); path.quadTo(119f, 176f, 125f, 167f); path.quadTo(131f, 176f, 137f, 166f); stroke(c, path)
    }
    private fun heart(c: Canvas, x: Float, y: Float, r: Float, p: Paint) {
        path.reset()
        path.moveTo(x, y + r * 0.9f)
        path.cubicTo(x - r * 1.5f, y - r * 0.1f, x - r * 0.7f, y - r * 1.2f, x, y - r * 0.4f)
        path.cubicTo(x + r * 0.7f, y - r * 1.2f, x + r * 1.5f, y - r * 0.1f, x, y + r * 0.9f)
        path.close()
        if (p === eye) c.drawPath(path, glow)
        c.drawPath(path, p)
    }

    // ---------- 그리기 ----------
    private var fit = 1f; private var ox = 0f; private var oy = 0f       // 원본 → 화면
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        fit = min(w / IW, h / IH); ox = (w - IW * fit) / 2f; oy = (h - IH * fit) / 2f
    }
    private val mesh = FloatArray((MX + 1) * (MY + 1) * 2)
    private val meshPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val t = now()
        tickBlink(t)
        if (t > reactUntil && face != mood && !pulling && !patting) setFace(mood)
        if (dirty) compose()
        // 몸 튀기 · 기울기 (발밑 기준)
        val (sx, sy) = bounce(t); val rot = tilt(t)
        onPose?.invoke(sx, sy, rot)
        c.save()
        c.rotate(rot, width / 2f, oy + IH * fit)
        c.scale(sx, sy, width / 2f, oy + IH * fit)
        // 볼 당김: 잡은 곳 주변만 손가락 쪽으로 늘어남 (가우스 감쇠)
        val (px, py) = pull(t)
        var i = 0
        val sig = IW * fit * 0.2f
        for (yy in 0..MY) for (xx in 0..MX) {
            val vx = ox + IW * fit * xx / MX; val vy = oy + IH * fit * yy / MY
            val k = if (px == 0f && py == 0f) 0f else exp(-((vx - gx) * (vx - gx) + (vy - gy) * (vy - gy)) / (2 * sig * sig))
            mesh[i++] = vx + px * k; mesh[i++] = vy + py * k
        }
        c.drawBitmapMesh(sheet, MX, MY, mesh, 0, null, 0, meshPaint)
        c.restore()
        drawHearts(c, t)
        if (animating(t)) postInvalidateOnAnimation() else postInvalidateDelayed(120)   // 깜빡임은 느긋하게
    }
    private fun animating(t: Long) = pulling || t < springEnd || t < bounceEnd || hearts.isNotEmpty() || patting || abs(tiltNow) > 0.05f

    // ---------- 깜빡임 ----------
    private var nextBlink = now() + 2500L; private var blinkEnd = 0L
    private fun tickBlink(t: Long) {
        if (!blinkOn && t >= nextBlink && face in BLINKABLE) { blinkOn = true; blinkEnd = t + 130; dirty = true }
        if (blinkOn && t >= blinkEnd) { blinkOn = false; dirty = true; nextBlink = t + Random.nextLong(2500, 5500) }
    }

    // ---------- 통 튀기 (터치) ----------
    private var bounceAt = 0L; private var bounceEnd = 0L
    private fun bounce(t: Long): Pair<Float, Float> {
        if (t >= bounceEnd) return 1f to 1f
        val k = (t - bounceAt) / 520f
        val s = sin(k * 3 * PI).toFloat() * exp(-4.5f * k) * 0.12f           // 찌그러졌다 늘어났다 잦아듦
        return (1f + s) to (1f - s)
    }

    // ---------- 쓰다듬기: 기울기 + 하트 ----------
    private var tiltNow = 0f; private var tiltTarget = 0f
    private fun tilt(t: Long): Float { tiltNow += (tiltTarget - tiltNow) * 0.2f; if (!patting) tiltTarget = 0f; return tiltNow }
    private class Heart(val x: Float, val y: Float, val at: Long, val dx: Float)
    private val hearts = ArrayList<Heart>()
    private fun drawHearts(c: Canvas, t: Long) {
        val it = hearts.iterator()
        while (it.hasNext()) {
            val h = it.next(); val k = (t - h.at) / 900f
            if (k >= 1f) { it.remove(); continue }
            heartP.alpha = (255 * (1f - k)).toInt()
            val s = width / IW
            heart(c, h.x + h.dx * k * s * 20f, h.y - k * 46f * s, 9f * s * (0.7f + 0.5f * k), heartP)
        }
    }

    // ---------- 볼 당기기: 늘림 + 띠용 ----------
    private var gx = 0f; private var gy = 0f                          // 잡은 곳 (화면)
    private var dragX = 0f; private var dragY = 0f
    private var springAt = 0L; private var springEnd = 0L; private var relX = 0f; private var relY = 0f
    private fun pull(t: Long): Pair<Float, Float> {
        if (pulling) return dragX to dragY
        if (t >= springEnd) return 0f to 0f
        val k = (t - springAt) / 1000f
        val f = cos(k * 2 * PI * 4.2f).toFloat() * exp(-6f * k)          // 말랑하게 왔다갔다 잦아듦
        return relX * f to relY * f
    }

    // ---------- 터치 ----------
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var downX = 0f; private var downY = 0f; private var downAt = 0L
    private var cheek = false; private var pulling = false; private var patting = false
    private var lastDir = 0; private var strokeStart = 0f; private var turns = 0

    /** 화면 좌표 → 원본 그림 좌표 */
    private fun ix(x: Float) = (x - ox) / fit
    private fun iy(y: Float) = (y - oy) / fit

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val t = now()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; downAt = t
                val u = ix(e.x); val v = iy(e.y)
                if (u !in 0f..IW || v !in 0f..IH) return false
                cheek = v in 140f..200f && (u < 96f || u > 156f)              // 볼: 바이저 양옆 아래
                pulling = false; patting = false; turns = 0; lastDir = 0; strokeStart = e.x
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - downX; val dy = e.y - downY
                if (cheek && !pulling && hypot(dx, dy) > slop) {
                    pulling = true; gx = downX; gy = downY
                    react(Face.FLUSTERED, 60_000); performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                if (pulling) {
                    val max = IW * fit * 0.26f; val d = hypot(dx, dy)
                    val k = if (d > max) max / d else 1f                    // 많이 당겨도 한계 (고무줄처럼)
                    dragX = dx * k; dragY = dy * k
                    invalidate(); return true
                }
                if (!cheek) {                                               // 쓰다듬기: 좌우로 방향이 바뀐 횟수
                    val step = e.x - strokeStart
                    val dir = if (step > 0) 1 else -1
                    if (abs(step) > slop * 1.5f) {
                        if (lastDir != 0 && dir != lastDir) {
                            turns++
                            if (turns >= 2 && !patting) { patting = true; react(Face.BLISS, 60_000) }
                            if (patting) { spawnHeart(); performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                        }
                        lastDir = dir; strokeStart = e.x
                    }
                    if (patting) { tiltTarget = (dx / width * 18f).coerceIn(-8f, 8f); invalidate() }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                when {
                    pulling -> {                                            // 놓으면 띠용
                        pulling = false; relX = dragX; relY = dragY; springAt = t; springEnd = t + 1000
                        react(Face.SURPRISED, 700); performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        postDelayed({ if (!pulling && !patting) react(Face.SMILE, 1200) }, 700)
                    }
                    patting -> { patting = false; react(Face.BLISS, 1400) }
                    hypot(e.x - downX, e.y - downY) < slop * 2 -> { performClick(); tap() }
                }
                invalidate(); return true
            }
            MotionEvent.ACTION_CANCEL -> { if (pulling) { relX = dragX; relY = dragY; springAt = t; springEnd = t + 1000 }; pulling = false; patting = false; invalidate() }
        }
        return true
    }

    private fun tap() {
        bounceAt = now(); bounceEnd = bounceAt + 520
        react(listOf(Face.SMILE, Face.EXCITED, Face.WINK, Face.HEART).random(), 1400)
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        invalidate()
    }
    override fun performClick(): Boolean = super.performClick()

    private fun spawnHeart() {
        if (hearts.size > 8) return
        hearts += Heart(ox + (60f + Random.nextFloat() * 132f) * fit, oy + 40f * fit, now(), Random.nextFloat() * 2f - 1f)
    }

    private fun now() = SystemClock.uptimeMillis()

    private companion object {
        const val IW = 252f; const val IH = 250f; const val SC = 2f
        const val MX = 16; const val MY = 16
        const val CYAN = 0xFF5BF3FF.toInt(); const val PINK = 0xFF97597F.toInt(); const val VISOR = 0xFF14183E.toInt()
        val BLINKABLE = setOf(Face.NORMAL, Face.THINK, Face.EXCITED, Face.SAD, Face.HEART)
    }
}
