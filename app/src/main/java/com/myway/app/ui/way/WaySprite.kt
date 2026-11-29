package com.myway.app.ui.way

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import com.myway.app.R
import kotlin.math.sin

/**
 * 웨이 32×32 도트: 몸통 1장 + 표정(20×12)을 바이저 (6,12) 위치에 겹침.
 * 코스튬을 입으면 48×48 캔버스(웨이를 (8,8)에): 뒤(날개·꼬리) → 몸통(모자면 안테나 없는 몸) → 앞.
 * 그릴 때는 정수 배율 + 필터 끔 → 도트가 흐려지지 않음.
 */
object WaySprite {

    enum class Face(val res: Int) {
        NORMAL(R.drawable.way_face_normal), SMILE(R.drawable.way_face_smile), EXCITED(R.drawable.way_face_excited),
        SURPRISED(R.drawable.way_face_surprised), SLEEPY(R.drawable.way_face_sleepy), SAD(R.drawable.way_face_sad),
        FLUSTERED(R.drawable.way_face_flustered), WINK(R.drawable.way_face_wink), HEART(R.drawable.way_face_heart)
    }

    const val SIZE = 32
    const val DRESS = 48
    private const val FACE_X = 6
    private const val FACE_Y = 12

    /** 도트 확대용 붓: 필터·디더 끔 */
    val pixelPaint = Paint().apply { isFilterBitmap = false; isAntiAlias = false; isDither = false }
    private val fxPaint = Paint(pixelPaint)

    private val opts = BitmapFactory.Options().apply { inScaled = false }
    private val res = HashMap<Int, Bitmap>()
    private fun load(r: Resources, id: Int) = res.getOrPut(id) { BitmapFactory.decodeResource(r, id, opts) }

    private val cache = HashMap<Face, Bitmap>()
    private val bareCache = HashMap<Face, Bitmap>()

    /** 몸통 + 표정을 합친 32×32 원본 (한 번 만들어 재사용). bare = 안테나 없는 몸 */
    fun bitmap(ctx: Context, face: Face, bare: Boolean = false): Bitmap = (if (bare) bareCache else cache).getOrPut(face) {
        val r = ctx.resources
        val out = load(r, if (bare) R.drawable.way_body_bare else R.drawable.way_body).copy(Bitmap.Config.ARGB_8888, true)
        Canvas(out).drawBitmap(load(r, face.res), FACE_X.toFloat(), FACE_Y.toFloat(), null)
        out
    }

    private val dressCache = HashMap<String, Bitmap>()
    /** 코스튬 입은 48×48 (이펙트 제외) */
    fun dressed(ctx: Context, face: Face, cos: WayCostumes.Costume): Bitmap = dressCache.getOrPut(cos.id + face.name) {
        val r = ctx.resources
        val out = Bitmap.createBitmap(DRESS, DRESS, Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            cos.back?.let { drawBitmap(load(r, it), 0f, 0f, null) }
            drawBitmap(bitmap(ctx, face, cos.bare), 8f, 8f, null)
            drawBitmap(load(r, cos.front), 0f, 0f, null)
        }
        out
    }

    private val box = Rect()
    private fun Rect.at(l: Float, t: Float, r: Float, b: Float) = set(l.toInt(), t.toInt(), r.toInt(), b.toInt())
    /**
     * 웨이 그리기: (x, y, w, h) = 32도트 몸 자리. 코스튬을 입었으면 1.5배 칸(위·왼쪽으로 1/4 넓힘)에 48도트로.
     * 착용 이펙트: 뒤는 은은히 숨쉬듯, 앞은 깜빡깜빡.
     */
    fun drawDressed(c: Canvas, ctx: Context, face: Face, cos: WayCostumes.Costume?, x: Float, y: Float, w: Float, h: Float, ms: Long, paint: Paint = pixelPaint) {
        if (cos == null) { box.at(x, y, x + w, y + h); c.drawBitmap(bitmap(ctx, face), null, box, paint); return }
        box.at(x - w / 4f, y - h / 4f, x + w * 1.25f, y + h * 1.25f)
        val r = ctx.resources
        cos.fxBack?.let { fxPaint.alpha = (190 + 65 * sin(ms / 420f)).toInt().coerceIn(0, 255); c.drawBitmap(load(r, it), null, box, fxPaint) }
        c.drawBitmap(dressed(ctx, face, cos), null, box, paint)
        cos.fxFront?.let { fxPaint.alpha = if ((ms / 300) % 4 == 0L) 110 else 255; c.drawBitmap(load(r, it), null, box, fxPaint) }
    }

    /** (left, top)에 scale 배로 그림 (scale은 정수 권장) */
    fun draw(canvas: Canvas, ctx: Context, face: Face, left: Float, top: Float, scale: Int) {
        val src = Rect(0, 0, SIZE, SIZE)
        val dst = Rect(left.toInt(), top.toInt(), left.toInt() + SIZE * scale, top.toInt() + SIZE * scale)
        canvas.drawBitmap(bitmap(ctx, face), src, dst, pixelPaint)
    }
}
