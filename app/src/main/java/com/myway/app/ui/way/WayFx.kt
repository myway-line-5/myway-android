package com.myway.app.ui.way

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

/**
 * 배경 테마 움직임(눈·비·꽃잎·반짝임…). 피그마 단위(412×916) 좌표, 도트 1칸 = 4단위(배경 도트와 같은 격자).
 * 위치는 시간만으로 계산(상태 없음) → 화면이 다시 만들어져도 끊김 없음.
 */
object WayFx {

    enum class Kind { FALL, STREAK, TWINKLE, DRIFT, FLY, METEOR, TILE_GLOW, BOUNCE }
    enum class Shape { DOT, BIG, PETAL, PLUS, PUFF, BAT, WING }

    /** 창밖(유리 안) · 방 전체 · 바닥 */
    val WIN = RectF(8f, 160f, 404f, 308f)
    val ROOM = RectF(0f, 156f, 412f, 800f)
    val FLOOR = RectF(4f, 340f, 408f, 796f)

    /**
     * 한 겹. vx·vy = 단위/초, sway = 좌우 흔들림 폭, len = 빗줄기 길이(칸).
     * back = 창밖 겹(스크린도어보다 뒤에 그림)
     */
    class Layer(
        val kind: Kind, val area: RectF, val n: Int, val colors: IntArray,
        val vx: Float = 0f, val vy: Float = 0f, val sway: Float = 0f,
        val shape: Shape = Shape.DOT, val len: Int = 3, seed: Int = 1,
    ) {
        val back = area === WIN
        private val r = Random(seed)
        val x0 = FloatArray(n) { r.nextFloat() }
        val y0 = FloatArray(n) { r.nextFloat() }
        val ph = FloatArray(n) { r.nextFloat() * 6.283f }
        val sp = FloatArray(n) { 0.7f + r.nextFloat() * 0.6f }
    }

    private val p = Paint()

    /** back = true면 창밖 겹만, false면 나머지 */
    fun draw(c: Canvas, layers: List<Layer>, back: Boolean, ms: Long, x: (Float) -> Float, y: (Float) -> Float) {
        val t = ms / 1000f
        for (l in layers) if (l.back == back) {
            c.save(); c.clipRect(x(l.area.left), y(l.area.top), x(l.area.right), y(l.area.bottom))
            for (i in 0 until l.n) one(c, l, i, t, x, y)
            c.restore()
        }
    }

    private fun wrap(v: Float, len: Float) = ((v % len) + len) % len

    private fun one(c: Canvas, l: Layer, i: Int, t: Float, X: (Float) -> Float, Y: (Float) -> Float) {
        val a = l.area; val w = a.width(); val h = a.height()
        val color = l.colors[i % l.colors.size]
        fun dot(ux: Float, uy: Float, col: Int = color, alpha: Int = 255, size: Int = 1) {
            val gx = floor(ux / 4f) * 4f; val gy = floor(uy / 4f) * 4f
            p.color = col; p.alpha = alpha
            c.drawRect(X(gx), Y(gy), X(gx + 4f * size), Y(gy + 4f * size), p)
        }
        when (l.kind) {
            Kind.FALL -> {                       // 위→아래(vy<0이면 아래→위), 좌우로 살랑
                val px = a.left + wrap(l.x0[i] * w + l.vx * l.sp[i] * t + l.sway * sin(t * 1.3f * l.sp[i] + l.ph[i]), w)
                val py = a.top + wrap(l.y0[i] * h + l.vy * l.sp[i] * t, h)
                shape(l.shape, px, py, color, i, t, ::dot)
            }
            Kind.STREAK -> {                     // 빗줄기·모래바람: 움직이는 방향 반대로 꼬리
                val px = a.left + wrap(l.x0[i] * w + l.vx * l.sp[i] * t, w)
                val py = a.top + wrap(l.y0[i] * h + l.vy * l.sp[i] * t, h)
                val d = kotlin.math.hypot(l.vx, l.vy).coerceAtLeast(1f)
                for (k in 0 until l.len) dot(px - l.vx / d * 4f * k, py - l.vy / d * 4f * k, if (k == 0) l.colors[0] else l.colors.last(), 255 - k * 50)
            }
            Kind.TWINKLE -> {                    // 반짝: 주기마다 다른 자리에서 켜졌다 꺼짐
                val cyc = t * 0.5f * l.sp[i] + l.ph[i]
                val n = floor(cyc).toInt(); val q = cyc - n
                val rr = Random(i * 7919 + n * 104729)
                val px = a.left + rr.nextFloat() * w; val py = a.top + rr.nextFloat() * h
                val b = sin(q * Math.PI).toFloat()
                if (b > 0.25f) {
                    if (l.shape == Shape.PLUS && b > 0.7f) {
                        dot(px - 4f, py, alpha = 140); dot(px + 4f, py, alpha = 140); dot(px, py - 4f, alpha = 140); dot(px, py + 4f, alpha = 140)
                    }
                    dot(px, py, alpha = if (b > 0.6f) 255 else 150)
                }
            }
            Kind.DRIFT -> {                      // 옆으로 흘러감 (구름·먼지)
                val px = a.left + wrap(l.x0[i] * w + l.vx * l.sp[i] * t, w)
                val py = a.top + l.y0[i] * h + l.sway * sin(t * 0.8f * l.sp[i] + l.ph[i]) + l.vy * sin(t * 0.3f + l.ph[i])
                shape(l.shape, px, py, color, i, t, ::dot)
            }
            Kind.FLY -> {                        // 날아다님 (박쥐·나비·반딧불)
                val cx = a.left + wrap(l.x0[i] * w + l.vx * l.sp[i] * t, w)
                val px = cx + l.sway * sin(t * 1.7f * l.sp[i] + l.ph[i])
                val py = a.top + 12f + l.y0[i] * (h - 24f) + l.sway * 0.6f * sin(t * 2.3f * l.sp[i] + l.ph[i] * 2f)
                if (l.shape == Shape.DOT) { if (sin(t * 3f * l.sp[i] + l.ph[i]) > -0.3f) dot(px, py) }   // 반딧불 깜빡
                else shape(l.shape, px, py, color, i, t, ::dot)
            }
            Kind.METEOR -> {                     // 6초마다 한 번 대각선으로 휙
                val per = 6f; val k = wrap(t + l.ph[i], per) / 0.8f
                if (k < 1f) {
                    val n = floor((t + l.ph[i]) / per).toInt(); val rr = Random(n * 31 + i)
                    val sx = a.left + w * (0.3f + rr.nextFloat() * 0.7f); val sy = a.top + rr.nextFloat() * h * 0.3f
                    val px = sx - 220f * k; val py = sy + 90f * k
                    for (j in 0 until 5) dot(px + j * 4f * 2.4f, py - j * 4f, if (j == 0) 0xFFFFFFFF.toInt() else color, 255 - j * 45)
                }
            }
            Kind.TILE_GLOW -> {                  // 네온 바닥: 타일 줄눈(48단위 칸의 오른쪽·아래 4단위)을 따라 한 칸씩 켜졌다 꺼짐
                val cyc = t * 0.6f * l.sp[i] + l.ph[i]
                val n = floor(cyc).toInt(); val q = cyc - n
                val rr = Random(i * 131 + n * 977)
                val cols = (a.width() / 48f).toInt() - 1; val rows = (a.height() / 48f).toInt() - 1
                val gx = 44f + rr.nextInt(cols) * 48f; val gy = a.top + 44f + rr.nextInt(rows) * 48f   // 줄눈 교차점에서 시작
                val al = (sin(q * Math.PI).toFloat() * 255).toInt()
                if (al > 30) {
                    p.color = color; p.alpha = al
                    c.drawRect(X(gx), Y(gy), X(gx + 52f), Y(gy + 4f), p); c.drawRect(X(gx), Y(gy + 48f), X(gx + 52f), Y(gy + 52f), p)
                    c.drawRect(X(gx), Y(gy), X(gx + 4f), Y(gy + 52f), p); c.drawRect(X(gx + 48f), Y(gy), X(gx + 52f), Y(gy + 52f), p)
                }
            }
            Kind.BOUNCE -> {                     // 통통 튀는 사탕
                val px = a.left + wrap(l.x0[i] * w + l.vx * t * l.sp[i], w)
                val base = a.top + 40f + l.y0[i] * (h - 40f)
                val py = base - abs(sin(t * 2.6f * l.sp[i] + l.ph[i])) * 36f
                dot(px, py, size = 2); dot(px + 4f, py, 0xFFFFFFFF.toInt())
            }
        }
        p.alpha = 255
    }

    /** 모양별 도트 찍기 */
    private fun shape(s: Shape, x: Float, y: Float, col: Int, i: Int, t: Float, dot: (Float, Float, Int, Int, Int) -> Unit) {
        val dark = darker(col)
        when (s) {
            Shape.DOT -> dot(x, y, col, 255, 1)
            Shape.BIG -> dot(x, y, col, 255, 2)
            Shape.PETAL -> { dot(x, y, col, 255, 1); dot(x + 4f, y, col, 255, 1); dot(x, y + 4f, dark, 255, 1) }
            Shape.PLUS -> { dot(x, y, col, 255, 1); dot(x - 4f, y, col, 120, 1); dot(x + 4f, y, col, 120, 1) }
            Shape.PUFF -> { dot(x + 4f, y, col, 220, 1); dot(x + 8f, y, col, 220, 1); for (k in 0..3) dot(x + 4f * k, y + 4f, col, 220, 1) }
            Shape.BAT -> {                       // 날개 2프레임 파닥
                dot(x, y, col, 255, 1)
                if (((t * 8f).toInt() + i) % 2 == 0) { dot(x - 4f, y - 4f, col, 255, 1); dot(x + 4f, y - 4f, col, 255, 1) }
                else { dot(x - 4f, y + 4f, col, 255, 1); dot(x + 4f, y + 4f, col, 255, 1) }
            }
            Shape.WING -> {                      // 나비
                dot(x, y, dark, 255, 1)
                if (((t * 6f).toInt() + i) % 2 == 0) { dot(x - 4f, y, col, 255, 1); dot(x + 4f, y, col, 255, 1); dot(x - 4f, y - 4f, col, 255, 1); dot(x + 4f, y - 4f, col, 255, 1) }
                else { dot(x - 4f, y - 4f, col, 255, 1); dot(x + 4f, y - 4f, col, 255, 1) }
            }
        }
    }

    private fun darker(c: Int): Int {
        val r = ((c shr 16) and 0xFF) * 3 / 4; val g = ((c shr 8) and 0xFF) * 3 / 4; val b = (c and 0xFF) * 3 / 4
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}

/**
 * 매 프레임 그리는 고정 문구 캐시 (getString 이 프레임마다 새 String 을 만들어 GC 가 잦던 것 제거).
 * 언어가 바뀌면 통째로 비움.
 */
internal object WayStr {
    private val map = android.util.SparseArray<String>()
    private var locale: java.util.Locale? = null
    fun get(ctx: android.content.Context, id: Int): String {
        val l = ctx.resources.configuration.locales[0]
        if (l != locale) { map.clear(); locale = l }
        return map[id] ?: ctx.getString(id).also { map.put(id, it) }
    }
}
