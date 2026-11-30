package com.myway.app.ui.way

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.graphics.RectF
import com.myway.app.R
import com.myway.app.data.local.WayStore
import com.myway.app.ui.way.WayFx.Kind
import com.myway.app.ui.way.WayFx.Layer
import com.myway.app.ui.way.WayFx.Shape
import com.myway.app.ui.way.WayUnlock.Price
import com.myway.app.ui.way.WayUnlock.Score
import com.myway.app.ui.way.WayUnlock.Stage
import com.myway.app.ui.way.WayUnlock.Total

/**
 * 웨이의 방 배경(승강장) 테마 = 피그마 '웨이 아이템 · 배경' 1:1.
 * 그림: 테마마다 한 장(103×229, 도트 1칸 = 4단위) = 깨끗한 승강장(색 입힘) + 바닥 타일 + 창밖 풍경·바닥 무늬. 낡은 승강장만 원래 room_bg.
 * 움직임: [WayFx] 겹 (창밖 겹은 스크린도어 뒤).
 * 가격·해금은 0.1km 단위.
 * 가격 기준(서울시 교통이용통계): 지하철 1회 평균 13.73km × 출퇴근 왕복 2회 = 하루 약 27.5km.
 *   1일 30km · 3일 80km · 1주(10회) 140km · 2주 280km · 3주 410km · 1달(22일) 600km · 1.5달 900km · 2달 1,200km
 */
object WayThemes {

    const val SLOT = "bg"
    const val BASE = "bg_base"

    class Theme(
        override val id: String, override val name: Int, val res: Int, override val unlock: WayUnlock? = null,
        tint: Int = 0, private val a: Float = 0f, val fx: List<Layer> = emptyList(),
    ) : WayItem {
        private val tr = ((tint shr 16) and 0xFF) / 255f
        private val tg = ((tint shr 8) and 0xFF) / 255f
        private val tb = (tint and 0xFF) / 255f

        /** 피그마 '색 바꾸기'(Color 블렌드, 불투명도 a)를 단색 하나에 — 배경 그림에 구운 색과 같음 */
        fun color(c: Int): Int {
            if (a == 0f) return c
            val r = ((c shr 16) and 0xFF) / 255f; val g = ((c shr 8) and 0xFF) / 255f; val b = (c and 0xFF) / 255f
            val o = setLum(tr, tg, tb, lum(r, g, b))
            fun ch(base: Float, k: Float) = ((base * (1 - a) + k * a) * 255f + 0.5f).toInt().coerceIn(0, 255)
            return (c and 0xFF000000.toInt()) or (ch(r, o[0]) shl 16) or (ch(g, o[1]) shl 8) or ch(b, o[2])
        }

        private val tinted = HashMap<Bitmap, Bitmap>()
        /** 그림에 같은 색 입히기 (스크린도어처럼 배경 위에 따로 그리는 것) */
        fun tint(src: Bitmap): Bitmap {
            if (a == 0f) return src
            return tinted.getOrPut(src) {
                val out = src.copy(Bitmap.Config.ARGB_8888, true)
                val px = IntArray(out.width * out.height)
                out.getPixels(px, 0, out.width, 0, 0, out.width, out.height)
                val memo = HashMap<Int, Int>()
                for (i in px.indices) px[i] = memo.getOrPut(px[i]) { color(px[i]) }
                out.setPixels(px, 0, out.width, 0, 0, out.width, out.height)
                out
            }
        }
    }

    private fun lum(r: Float, g: Float, b: Float) = 0.3f * r + 0.59f * g + 0.11f * b
    private fun setLum(r0: Float, g0: Float, b0: Float, l: Float): FloatArray {
        val d = l - lum(r0, g0, b0)
        val c = floatArrayOf(r0 + d, g0 + d, b0 + d)
        val ll = lum(c[0], c[1], c[2]); val n = minOf(c[0], c[1], c[2]); val x = maxOf(c[0], c[1], c[2])
        if (n < 0f) for (i in 0..2) c[i] = ll + (c[i] - ll) * ll / (ll - n)
        if (x > 1f) for (i in 0..2) c[i] = ll + (c[i] - ll) * (1f - ll) / (x - ll)
        return c
    }

    // ---- 움직임 겹 모음 ----
    private val WN = WayFx.WIN; private val RM = WayFx.ROOM; private val FL = WayFx.FLOOR
    private fun c(vararg v: Long) = IntArray(v.size) { (v[it] or 0xFF000000).toInt() }
    private val snow = Layer(Kind.FALL, RM, 26, c(0xFFFFFF, 0xE0F0FF), vx = 6f, vy = 34f, sway = 10f, seed = 3)

    val all = listOf(
        Theme(BASE, R.string.way_bg_base, R.drawable.room_bg),
        Theme("bg_clean", R.string.way_bg_clean, R.drawable.room_bg_clean, Price(300)),
        Theme("bg_sakura", R.string.way_bg_sakura, R.drawable.room_bg_sakura, Price(1400), 0xFF9EC7, .45f,
            listOf(Layer(Kind.FALL, RM, 18, c(0xFFB7D0, 0xFFD6E6, 0xF6A0C0), vx = 14f, vy = 40f, sway = 12f, shape = Shape.PETAL))),
        Theme("bg_rain", R.string.way_bg_rain, R.drawable.room_bg_rain, Price(1400), 0x8CB2E5, .5f,
            listOf(Layer(Kind.STREAK, WN, 36, c(0xDCE8FF, 0xA8C4E8), vx = -60f, vy = 420f, len = 3))),
        Theme("bg_snow", R.string.way_bg_snow, R.drawable.room_bg_snow, Price(1400), 0xB2D9FF, .45f, listOf(snow)),
        Theme("bg_ocean", R.string.way_bg_ocean, R.drawable.room_bg_ocean, Price(4100), 0x59D9F2, .55f,
            listOf(Layer(Kind.FALL, RM, 14, c(0xBFF0FF), vy = -36f, sway = 6f))),
        Theme("bg_star", R.string.way_bg_star, R.drawable.room_bg_star, Price(6000), 0x8C73F2, .6f,
            listOf(Layer(Kind.TWINKLE, WN, 14, c(0xFFFFFF, 0xFFF0A0), shape = Shape.PLUS), Layer(Kind.METEOR, WN, 1, c(0xB4C8FF)))),
        Theme("bg_sunset", R.string.way_bg_sunset, R.drawable.room_bg_sunset, Price(9000), 0xFF9E6B, .55f,
            listOf(Layer(Kind.FLY, FL, 8, c(0xFFE68A), vx = 4f, sway = 24f))),
        Theme("bg_night", R.string.way_bg_night, R.drawable.room_bg_night, Total(3846), 0x594DBF, .6f,
            listOf(Layer(Kind.TWINKLE, WN, 16, c(0xFFD86E, 0xFFE9A8)))),
        Theme("bg_gold", R.string.way_bg_gold, R.drawable.room_bg_gold, Total(13730), 0xFFD159, .65f,
            listOf(Layer(Kind.TWINKLE, RM, 18, c(0xFFE08A, 0xFFF4C0), shape = Shape.PLUS))),
        Theme("bg_temple", R.string.way_bg_temple, R.drawable.room_bg_temple, Price(12000), 0xF2E5CC, .5f,
            listOf(Layer(Kind.DRIFT, RM, 12, c(0xFFF0D0), vx = 6f, vy = 6f, sway = 8f))),
        Theme("bg_desert", R.string.way_bg_desert, R.drawable.room_bg_desert, Price(2800), 0xFFCC8C, .5f,
            listOf(Layer(Kind.STREAK, RM, 14, c(0xF0D296, 0xE8C07A), vx = 160f, vy = 6f, len = 3))),
        Theme("bg_jungle", R.string.way_bg_jungle, R.drawable.room_bg_jungle, Price(2800), 0x73D973, .55f,
            listOf(Layer(Kind.FALL, RM, 10, c(0x6EC86E, 0x3C9A4A), vx = 10f, vy = 30f, sway = 16f, shape = Shape.PETAL))),
        Theme("bg_volcano", R.string.way_bg_volcano, R.drawable.room_bg_volcano, Price(6000), 0xFF734D, .55f,
            listOf(Layer(Kind.FALL, RM, 16, c(0xFF7A3C, 0xFFB450), vy = -60f, sway = 8f))),
        Theme("bg_space", R.string.way_bg_space, R.drawable.room_bg_space, Stage(12), 0x6673F2, .55f,
            listOf(Layer(Kind.TWINKLE, WN, 10, c(0xFFFFFF)), Layer(Kind.METEOR, WN, 1, c(0xFFCD46)))),
        Theme("bg_aurora", R.string.way_bg_aurora, R.drawable.room_bg_aurora, Total(8000), 0x73F2CC, .5f,
            listOf(Layer(Kind.TWINKLE, WN, 12, c(0x9CF0C8, 0xC8B4FF), shape = Shape.PLUS))),
        Theme("bg_halloween", R.string.way_bg_halloween, R.drawable.room_bg_halloween, Price(4100), 0xD980F2, .5f,
            listOf(Layer(Kind.FLY, WN, 4, c(0x1A1426), vx = 18f, sway = 20f, shape = Shape.BAT))),
        Theme("bg_xmas", R.string.way_bg_xmas, R.drawable.room_bg_xmas, Price(4100), 0x8CD9A6, .45f,
            listOf(snow, Layer(Kind.TWINKLE, WN, 10, c(0xFF5050, 0xFFE678, 0x78B4FF, 0x3C9A58)))),
        Theme("bg_beach", R.string.way_bg_beach, R.drawable.room_bg_beach, Price(2800), 0x8CD9FF, .45f,
            listOf(Layer(Kind.TWINKLE, WN, 14, c(0xFFFFFF)))),
        Theme("bg_autumn", R.string.way_bg_autumn, R.drawable.room_bg_autumn, Price(1400), 0xFFA659, .5f,
            listOf(Layer(Kind.FALL, RM, 12, c(0xFF9A3C, 0xE05A28, 0xFFC04A), vx = 12f, vy = 32f, sway = 16f, shape = Shape.PETAL))),
        Theme("bg_rainbow", R.string.way_bg_rainbow, R.drawable.room_bg_rainbow, Price(6000), 0xD9BFFF, .35f,
            listOf(Layer(Kind.DRIFT, WN, 3, c(0xFFFFFF), vx = 10f, sway = 4f, shape = Shape.PUFF), Layer(Kind.TWINKLE, RM, 12, c(0xFFFFFF, 0xFFD8EC, 0xB4DCFF), shape = Shape.PLUS))),
        Theme("bg_neon", R.string.way_bg_neon, R.drawable.room_bg_neon, Price(9000), 0xE573FF, .55f,
            listOf(Layer(Kind.TILE_GLOW, RectF(0f, 328f, 412f, 800f), 4, c(0xFF50C8, 0x50F0FF, 0xFFE678, 0xB46EFF)))),
        Theme("bg_palace", R.string.way_bg_palace, R.drawable.room_bg_palace, Price(9000), 0xF29980, .45f,
            listOf(Layer(Kind.TWINKLE, WN, 8, c(0xFFCD50, 0xE64650)))),
        Theme("bg_cloud", R.string.way_bg_cloud, R.drawable.room_bg_cloud, Price(4100), 0xB2CCFF, .4f,
            listOf(Layer(Kind.DRIFT, WN, 6, c(0xFFFFFF), vx = 12f, sway = 4f, shape = Shape.PUFF))),
        Theme("bg_candy", R.string.way_bg_candy, R.drawable.room_bg_candy, Price(4100), 0xFFA6D9, .5f,
            listOf(Layer(Kind.BOUNCE, FL, 6, c(0xFF5A96, 0x5AC8FF, 0xFFC850, 0x8CFF8C), vx = 8f))),
        Theme("bg_library", R.string.way_bg_library, R.drawable.room_bg_library, Price(2800), 0xD9A673, .5f,
            listOf(Layer(Kind.DRIFT, RM, 10, c(0xF0E0C0), vx = 5f, vy = 8f, sway = 6f))),
        Theme("bg_icecave", R.string.way_bg_icecave, R.drawable.room_bg_icecave, Price(6000), 0x99E5FF, .55f,
            listOf(Layer(Kind.TWINKLE, RM, 16, c(0xFFFFFF, 0xC8F0FF), shape = Shape.PLUS))),
        Theme("bg_flower", R.string.way_bg_flower, R.drawable.room_bg_flower, Price(1400), 0xF2BFF2, .4f,
            listOf(Layer(Kind.FLY, FL, 5, c(0xFFB4D8, 0xFFF4A0, 0xCAAEFF), vx = 10f, sway = 30f, shape = Shape.WING))),
        Theme("bg_gem", R.string.way_bg_gem, R.drawable.room_bg_gem, Score(10000), 0xBF8CFF, .55f,
            listOf(Layer(Kind.TWINKLE, RM, 14, c(0xFF5078, 0x50DCFF, 0xC878FF, 0x8CFF8C), shape = Shape.PLUS))),
    )

    fun of(id: String?) = all.firstOrNull { it.id == id } ?: all[0]
    fun equipped() = of(WayStore.equipped(SLOT))
    fun equip(t: Theme) = WayStore.equip(SLOT, t.id)
    fun owned(t: Theme) = WayUnlock.owned(t)

    private val bitmaps = HashMap<String, Bitmap>()
    /** 테마 배경 한 장 (낡은 승강장 412×916, 나머지 103×229) — 그릴 땐 412×916 단위에 맞춤 */
    fun bitmap(ctx: Context, t: Theme): Bitmap = bitmaps.getOrPut(t.id) {
        BitmapFactory.decodeResource(ctx.resources, t.res, BitmapFactory.Options().apply { inScaled = false })
    }

    /** 단위 사각형(412×916 기준) → 이 그림의 원본 픽셀 사각형 */
    fun src(b: Bitmap, x: Int, y: Int, w: Int, h: Int): Rect {
        val k = b.width / 412f
        return Rect((x * k).toInt(), (y * k).toInt(), ((x + w) * k).toInt(), ((y + h) * k).toInt())
    }

    // 세로 썸네일: 원래 도트 1칸 = 1픽셀(103×229) → 92×124 크롭
    private val thumbs = HashMap<String, Bitmap>()
    fun thumb(ctx: Context, t: Theme): Bitmap = thumbs.getOrPut(t.id) {
        val bg = bitmap(ctx, t)
        val mini = if (bg.width == 103) bg else Bitmap.createScaledBitmap(bg, 103, 229, false)
        Bitmap.createBitmap(mini, 6, 48, 92, 124)
    }
}
