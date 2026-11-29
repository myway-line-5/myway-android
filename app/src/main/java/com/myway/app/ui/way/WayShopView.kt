package com.myway.app.ui.way

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.core.content.res.ResourcesCompat
import com.myway.app.R
import com.myway.app.data.local.WayStore

/**
 * 상점 · 보관함 (같은 골격 — Jakob): 위 뒤로 · 전광판 제목 · 상점↔보관함 바로가기 / 미리보기 무대 / 코스튬·배경 탭 / 3열 칸 / 아래 엄지 영역 큰 버튼(Fitts).
 * - 배경: 칸 탭 → 하늘색 테두리 + 무대에 실제 배경 1:1 미리보기 → 구매하기·착용하기. '전체 보기' → 메인화면 그대로(웨이가 돌아다님) + 위 닫기 / 아래 버튼
 * - 코스튬(먼저 보이는 탭): 칸 탭 → 무대의 웨이가 바로 입어 봄(착용 이펙트까지) → 구매하기·착용하기·벗기. 보관함이 비면 안내 + 상점 가기
 * - 칸이 많으면 위아래로 끌어서 넘김
 * - 재화(이동거리)는 상점에서만 표시
 */
class WayShopView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    enum class Page { SHOP, STORAGE, TROPHY }

    var onExit: (() -> Unit)? = null
    /** 전체 미리보기: 테마 id(보여줄 배경) · null = 끝 */
    var onFullPreview: ((String?) -> Unit)? = null
    /** 코스튬을 입거나 벗음 → 방의 웨이도 바로 */
    var onCostume: (() -> Unit)? = null

    // ---------- 에셋 ----------
    private val opts = BitmapFactory.Options().apply { inScaled = false }
    private fun bmp(id: Int): Bitmap = BitmapFactory.decodeResource(resources, id, opts)
    private val atlas = bmp(R.drawable.shop_atlas)     // 피그마 '상점 컴포넌트' 1:1 (단위 해상도)
    private val railUi = bmp(R.drawable.rail_ui)       // 뒤로 버튼
    private val ledFrame = bmp(R.drawable.room_board)
    private val btnPlain = bmp(R.drawable.room_btn_icon)
    private fun r(x: Int, y: Int, w: Int, h: Int) = Rect(x, y, x + w, y + h)
    private val chip = r(60, 0, 388, 40)
    private val tabOn = r(484, 12, 192, 36); private val tabOff = r(688, 12, 192, 36)
    private val cell = r(928, 12, 124, 124); private val cellSel = r(1064, 12, 124, 124)
    private val bigOn = r(1236, 12, 388, 60); private val bigOff = r(1236, 84, 388, 60)
    private val stage = r(1660, 0, 388, 184)
    private val bgCell = r(2084, 12, 124, 176); private val bgCellSel = r(2220, 12, 124, 176)
    private val btnCloset = r(0, 200, 52, 52); private val btnShop = r(52, 200, 52, 52)
    private val goShopPlate = r(104, 200, 136, 44)

    private val px = WaySprite.pixelPaint
    private val dim = Paint(px).apply { alpha = 140 }
    private val fill = Paint()
    private val galmuri = ResourcesCompat.getFont(ctx, R.font.galmuri11) ?: Typeface.DEFAULT
    private val galmuriBold = ResourcesCompat.getFont(ctx, R.font.galmuri11_bold) ?: Typeface.DEFAULT_BOLD
    private val text = Paint().apply { isAntiAlias = false }
    private val led = Paint().apply {
        typeface = ResourcesCompat.getFont(ctx, R.font.pressstart2p_regular) ?: Typeface.MONOSPACE
        isAntiAlias = true; textAlign = Paint.Align.CENTER; color = LED
    }

    // ---------- 단위 좌표 (방과 같은 배율) ----------
    private var s = 1f; private var ox = 0f; private var oy = 0f
    private fun ux(u: Float) = ox + u * s
    private fun uy(u: Float) = oy + u * s
    private val dst = Rect()
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val k = minOf(w / 206f, h / 458.5f).toInt().coerceAtLeast(1)
        s = k / 2f
        ox = ((w - 412 * s) / 2f).toInt().toFloat(); oy = ((h - 917 * s) / 2f).toInt().toFloat()
    }

    // ---------- 상태 ----------
    private var page = Page.SHOP
    private var tab = TAB_COSTUME
    private var sel: WayThemes.Theme? = null           // 고른 배경 (미리보기)
    private var selCos: WayCostumes.Costume? = null    // 고른 코스튬 (입어 보기)
    private val scroll = FloatArray(3)                 // 탭별 칸 스크롤(단위) · [2] = 업적 목록
    private fun si() = if (page == Page.TROPHY) 2 else tab
    private var full = false                           // 전체 미리보기
    private var thanksUntil = 0L                       // 구매 직후 전광판 THANK YOU!
    // 애니메이션 시각
    private var contentAt = 0L; private var contentDir = 0  // 탭(±1 좌우로 밀며)·화면 전환(0 = 제자리 페이드)
    private var tabFromX = 8f; private var tabFromY = 0f
    private var gridAt = 0L                            // 칸 차례로 톡톡 등장
    private var selAt = 0L; private var prevShown: WayThemes.Theme? = null   // 고르면 무대 배경이 도트 블록으로 바뀜
    private var cheerAt = 0L; private var cheerBits = emptyList<Bit>()      // 구매·착용: 웨이 신나서 높이 + 폭죽
    private val wayT0 = now()

    fun open(p: Page) {
        page = p; tab = TAB_COSTUME; full = false; exited = false; popA = null
        sel = if (p == Page.STORAGE) WayThemes.equipped() else null
        selCos = if (p == Page.STORAGE) WayCostumes.equipped() else null
        scroll.fill(0f)
        fx = FX_IN; fxAt = now(); gridAt = fxAt + 120; contentAt = 0L; prevShown = null; cheerAt = 0L
        WayAudio.play(WayAudio.Sfx.BLOCK, .6f)
        invalidate()
    }

    /** 뒤로(버튼·시스템): 전체 미리보기면 닫기, 아니면 블록으로 덮고 방으로 */
    fun back() {
        if (popA != null) { popA = null; invalidate(); return }
        if (full) { setFull(false); return }
        if (fx == FX_OUT) return
        fx = FX_OUT; fxAt = now(); WayAudio.play(WayAudio.Sfx.BLOCK, .6f); invalidate()
    }

    private fun setFull(on: Boolean) {
        full = on
        onFullPreview?.invoke(if (on) (sel ?: WayThemes.equipped()).id else null)
        invalidate()
    }

    private fun items(): List<WayThemes.Theme> =
        if (page == Page.SHOP) WayThemes.all.filter { it.id != WayThemes.BASE } else WayThemes.all.filter { WayThemes.owned(it) }
    private fun cosItems(): List<WayCostumes.Costume> =
        if (page == Page.SHOP) WayCostumes.all else WayCostumes.all.filter { WayCostumes.owned(it) }
    private fun count() = if (tab == TAB_BG) items().size else cosItems().size

    // ---------- 배치 ----------
    private fun stageY() = if (page == Page.SHOP) 168f else 116f
    private fun tabsYOf(tb: Int) = stageY() + if (tb == TAB_COSTUME) 196f else 216f
    private fun tabsY(): Float {                       // 탭 줄 위치도 부드럽게 (코스튬↔배경은 무대 아래 여백이 달라서)
        val k = ease(((now() - contentAt) / CONTENT_MS.toFloat()).coerceIn(0f, 1f))
        return if (contentDir == 0 || k >= 1f) tabsYOf(tab) else tabFromY + (tabsYOf(tab) - tabFromY) * k
    }
    private fun gridY() = tabsY() + 52f
    private fun cellRect(i: Int): RectF {
        val col = i % 3; val row = i / 3
        val w = 124f; val h = if (tab == TAB_COSTUME) 124f else 176f; val step = if (tab == TAB_COSTUME) 136f else 188f
        val x = 8f + 136f * col; val y = gridY() + step * row - scroll[tab]
        return RectF(x, y, x + w, y + h)
    }

    /** 칸 영역 아래 끝(큰 버튼 가림막 위) */
    private val gridBottom = 797f
    private fun maxScroll(): Float {
        val step = if (tab == TAB_COSTUME) 136f else 188f; val h = if (tab == TAB_COSTUME) 124f else 176f
        val rows = (count() + 2) / 3
        if (page == Page.TROPHY) return (achList().size * CARD_STEP - 8f - (listBottom() - LIST_TOP)).coerceAtLeast(0f)
        return (rows * step - (step - h) - (gridBottom - gridY() - 12f)).coerceAtLeast(0f)
    }

    // ---------- 그리기 ----------
    override fun onDraw(c: Canvas) {
        val t = now()
        if (full) drawFull(c, t)
        else if (page == Page.TROPHY) { c.drawColor(BG); drawTop(c, t); drawTrophy(c, t) }
        else {
            c.drawColor(BG)
            drawTop(c, t)
            val e = ((t - contentAt) / CONTENT_MS.toFloat()).coerceIn(0f, 1f); val k = ease(e)
            if (e < 1f) {                               // 바뀐 내용: 옆에서 밀려 들어오며 나타남
                c.saveLayerAlpha(null, (255 * k).toInt())
                c.translate(contentDir * (1f - k) * 28f * s, 0f)
            }
            if (page == Page.SHOP) drawChip(c)
            if (tab == TAB_BG) drawBgStage(c, t) else drawCostumeStage(c, t)
            if (e < 1f) c.restore()
            drawTabs(c, k)
            c.save(); c.clipRect(0f, uy(gridY() - 6f), width.toFloat(), uy(gridBottom))
            if (tab == TAB_BG) drawBgGrid(c, t) else drawCostumeGrid(c, t)
            c.restore()
            drawCheer(c, t)
            drawBottom(c)
        }
        drawFx(c, t)
        if (isShown) postInvalidateOnAnimation()      // 웨이가 계속 통통
    }

    private fun drawTop(c: Canvas, t: Long) {
        img(c, railUi, Rect(0, 0, 52, 52), 12f, 48f, 52f, 52f, pressed == HIT_BACK)
        img(c, ledFrame, null, 72f, 48f, 268f, 52f)
        led.textSize = 14 * s
        val title = when { t < thanksUntil -> "THANK YOU!"; page == Page.SHOP -> "SHOP"; page == Page.TROPHY -> "ACHIEVE"; else -> "STORAGE" }
        c.drawText(title, ux(206f), uy(81f), led)
        if (page != Page.TROPHY) img(c, atlas, if (page == Page.SHOP) btnCloset else btnShop, 348f, 48f, 52f, 52f, pressed == HIT_SWITCH)
    }

    private fun drawChip(c: Canvas) {
        img(c, atlas, chip, 8f, 116f, 388f, 40f)
        label(c, WayStr.get(context, R.string.way_shop_hold), 24f, 136f, 12f, GRAY, Paint.Align.LEFT)
        label(c, context.getString(R.string.way_km, WayStore.km(WayStore.balance.value)), 58f, 136f, 16f, CYAN, Paint.Align.LEFT, bold = true)
        label(c, context.getString(R.string.way_shop_total, WayStore.km(WayStore.total.value)), 388f, 136f, 12f, GRAY, Paint.Align.RIGHT)
    }

    /** 배경 무대: 실제 배경 1:1 크롭(12,196 ~ 400,380) + 작은 웨이 + 이름 칩 · 전체 보기 */
    private val blockOrder2 = (0 until STAGE_BC * STAGE_BR).shuffled()
    private fun drawBgStage(c: Canvas, t: Long) {
        val y = stageY(); val th = sel ?: WayThemes.equipped()
        dst.set(ux(8f).toInt(), uy(y).toInt(), ux(396f).toInt(), uy(y + 184f).toInt())
        val b = WayThemes.bitmap(context, th)
        c.drawBitmap(b, WayThemes.src(b, 12, 196, 388, 184), dst, px)
        // 고른 순간: 이전 배경이 16단위 도트 블록으로 하나씩 걷힘 (0.3초)
        val old = prevShown
        val q = (t - selAt) / 300f
        if (old != null && old.id != th.id && q < 1f) {
            val ob = WayThemes.bitmap(context, old); val left = ((1f - q) * blockOrder2.size).toInt()
            val d = Rect()
            for (i in 0 until left) {
                val id = blockOrder2[i]; val bx = (id % STAGE_BC) * 16; val by = (id / STAGE_BC) * 16
                val w = minOf(16, 388 - bx); val h = minOf(16, 184 - by)
                d.set(ux(8f + bx).toInt(), uy(y + by).toInt(), ux(8f + bx + w).toInt(), uy(y + by + h).toInt())
                c.drawBitmap(ob, WayThemes.src(ob, 12 + bx, 196 + by, w, h), d, px)
            }
        }
        hopWay(c, 202f, y + 160f, 64f, t, WayCostumes.equipped())
        val name = context.getString(th.name)
        val left = context.getString(if (sel == null || (page == Page.STORAGE && sel?.id == WayThemes.equipped().id)) R.string.way_chip_now else R.string.way_chip_preview, name)
        miniChip(c, left, 16f, y + 8f, LABEL)
        miniChip(c, WayStr.get(context, R.string.way_chip_full), 311f, y + 8f, CYAN, w = 74f)
        val hint = when {
            page == Page.STORAGE -> R.string.way_storage_hint_bg
            sel == null -> R.string.way_shop_hint_bg
            else -> R.string.way_shop_hint_preview
        }
        label(c, context.getString(hint), 206f, y + 200.5f, 11f, HINT, Paint.Align.CENTER)
    }

    private fun drawCostumeStage(c: Canvas, t: Long) {
        val y = stageY()
        img(c, atlas, stage, 8f, y, 388f, 184f)
        val co = selCos ?: WayCostumes.equipped()
        c.save(); c.clipRect(ux(8f), uy(y), ux(396f), uy(y + 184f))
        hopWay(c, 206f, y + 150f, 128f, t, co)
        c.restore()
        co?.let { miniChip(c, context.getString(if (selCos == null || selCos?.id == WayCostumes.equipped()?.id) R.string.way_chip_now else R.string.way_chip_preview, context.getString(it.name)), 16f, y + 8f, LABEL) }
        val hint = if (page == Page.SHOP) R.string.way_shop_hint_costume else R.string.way_storage_hint_cos
        label(c, context.getString(hint), 206f, y + 170.5f, 11f, HINT, Paint.Align.CENTER)
    }

    private fun drawTabs(c: Canvas, k: Float) {
        val tro = page == Page.TROPHY
        val y = if (tro) TROPHY_TABS else tabsY()
        img(c, atlas, tabOff, 8f, y, 192f, 36f); img(c, atlas, tabOff, 212f, y, 192f, 36f)
        val toX = if (tab == TAB_COSTUME) 8f else 212f
        val x = if (contentDir == 0) toX else tabFromX + (toX - tabFromX) * k        // 보라 선택 판이 미끄러져 감
        img(c, atlas, tabOn, x, y, 192f, 36f)
        val onCostume = x < 110f
        label(c, context.getString(if (tro) R.string.way_ach_tab_progress else R.string.way_shop_tab_costume), 104f, y + 18f, 14f, if (onCostume) WHITE else LABEL, Paint.Align.CENTER, bold = true)
        label(c, context.getString(if (tro) R.string.way_ach_tab_done else R.string.way_shop_tab_bg), 308f, y + 18f, 14f, if (!onCostume) WHITE else LABEL, Paint.Align.CENTER, bold = true)
    }

    /** 칸 등장: 차례로(0.035초 간격) 0 → 살짝 크게 → 제자리. 고른 칸은 톡 */
    private fun popScale(i: Int, t: Long, selected: Boolean): Float {
        val q = ((t - gridAt - i * 35L) / 240f)
        if (q <= 0f) return 0f
        var sc = if (q >= 1f) 1f else backOut(q)
        if (selected) { val e = (t - selAt) / 180f; if (e in 0f..1f) sc *= 1f + 0.06f * kotlin.math.sin(Math.PI.toFloat() * e) }
        return sc
    }
    private fun backOut(q: Float): Float { val x = q - 1f; return 1f + 2.70158f * x * x * x + 1.70158f * x * x }

    private fun drawBgGrid(c: Canvas, t: Long) {
        val eq = WayThemes.equipped()
        items().forEachIndexed { i, th ->
            val rc = cellRect(i)
            val sc = popScale(i, t, sel?.id == th.id); if (sc <= 0f) return@forEachIndexed
            c.save(); c.scale(sc, sc, ux(rc.centerX()), uy(rc.centerY()))
            img(c, atlas, if (sel?.id == th.id) bgCellSel else bgCell, rc.left, rc.top, 124f, 176f)
            img(c, WayThemes.thumb(context, th), null, rc.left + 16f, rc.top + 16f, 92f, 124f)
            if (th.id == eq.id) badge(c, rc.left + 32f, rc.top + 108f)
            val owned = WayThemes.owned(th)
            val tag = when {
                page == Page.STORAGE -> context.getString(th.name)
                owned -> WayStr.get(context, R.string.way_tag_owned)
                else -> th.unlock?.tag(context) ?: ""
            }
            label(c, tag, rc.centerX(), rc.top + 156f, 11f, if (owned && page == Page.SHOP) CYAN else HINT, Paint.Align.CENTER)
            c.restore()
        }
    }

    private fun drawCostumeGrid(c: Canvas, t: Long) {
        val list = cosItems()
        if (list.isEmpty()) {                               // 빈 상태: 무엇이 없는지 + 어떻게 얻는지 + 바로 가기
            label(c, WayStr.get(context, R.string.way_storage_empty), 206f, 431.5f, 16f, LABEL, Paint.Align.CENTER, bold = true)
            label(c, WayStr.get(context, R.string.way_storage_empty_sub), 206f, 459f, 12f, HINT, Paint.Align.CENTER)
            img(c, atlas, goShopPlate, 138f, 486f, 136f, 44f, pressed == HIT_GO_SHOP)
            label(c, WayStr.get(context, R.string.way_go_shop), 206f, 506f, 12f, CYAN, Paint.Align.CENTER, bold = true)
            return
        }
        val eq = WayCostumes.equipped()
        list.forEachIndexed { i, co ->
            val rc = cellRect(i)
            if (rc.bottom < gridY() - 6f || rc.top > gridBottom) return@forEachIndexed
            val sc = popScale(i, t, selCos?.id == co.id); if (sc <= 0f) return@forEachIndexed
            c.save(); c.scale(sc, sc, ux(rc.centerX()), uy(rc.centerY()))
            img(c, atlas, if (selCos?.id == co.id) cellSel else cell, rc.left, rc.top, 124f, 124f)
            WaySprite.drawDressed(c, context, WaySprite.Face.SMILE, co, ux(rc.left + 30f), uy(rc.top + 16f), 64f * s, 64f * s, t)
            val owned = WayCostumes.owned(co)
            if (co.id == eq?.id) badge(c, rc.left + 32f, rc.top + 94f)
            else {
                val tag = when {
                    page == Page.STORAGE -> context.getString(co.name)
                    owned -> WayStr.get(context, R.string.way_tag_owned)
                    else -> co.unlock.tag(context)
                }
                label(c, tag, rc.centerX(), rc.top + 104f, 11f, if (owned && page == Page.SHOP) CYAN else HINT, Paint.Align.CENTER)
            }
            c.restore()
        }
    }

    // ---------- 업적 (피그마 6. 업적) ----------
    private fun listBottom() = if (WayStore.demo) 820f else 916f
    private val medalOn = WayAchievements.Tier.values().associateWith {
        bmp(when (it) { WayAchievements.Tier.BRONZE -> R.drawable.ach_medal_bronze; WayAchievements.Tier.SILVER -> R.drawable.ach_medal_silver
            WayAchievements.Tier.GOLD -> R.drawable.ach_medal_gold; WayAchievements.Tier.DIAMOND -> R.drawable.ach_medal_diamond })
    }
    private val medalOff = bmp(R.drawable.ach_medal_off); private val medalDiaOff = bmp(R.drawable.ach_medal_diamond_off)
    private fun medal(t: WayAchievements.Tier, on: Boolean) = if (on) medalOn.getValue(t) else if (t == WayAchievements.Tier.DIAMOND) medalDiaOff else medalOff
    private val tagPaint = Paint(led).apply { textAlign = Paint.Align.LEFT; isAntiAlias = false }
    private val fade = Paint(); private var fadeTop = -1f
    private var popA: WayAchievements.Achievement? = null; private var popAt = 0L

    /** 진행 중 탭: 받을 수 있는 것 먼저 → 많이 한 순 · 완료 탭: 받은 것 */
    private fun achList(): List<WayAchievements.Achievement> =
        if (tab == TAB_COSTUME) WayAchievements.all.filter { it.state < 2 }.sortedWith(compareByDescending<WayAchievements.Achievement> { it.state }.thenByDescending { it.ratio() })
        else WayAchievements.all.filter { it.state == 2 }

    /** 도트 테두리 판: 바깥 · 위왼쪽 빛 · 아래오른쪽 그늘 · 몸통 (4단위 = 1도트, 모서리 1도트 깎임) */
    private fun frame(c: Canvas, x: Float, y: Float, w: Float, h: Float, outer: Int, light: Int, shade: Int, body: Int) {
        val p = 4f; val l = x + p; val t = y + p; val r = x + w - p; val b = y + h - p
        fun rr(a: Float, bb: Float, cc: Float, d: Float, col: Int) { fill.color = col; c.drawRect(ux(a), uy(bb), ux(cc), uy(d), fill) }
        rr(x + p, y, x + w - p, y + h, outer); rr(x, y + p, x + w, y + h - p, outer)
        rr(l + p, t, r - p, b, light); rr(l, t + p, r, b - p, light)
        rr(r - 2 * p, t, r - p, t + p, shade); rr(r - 2 * p, t + p, r, b - p, shade)
        rr(l, b - 2 * p, r, b - p, shade); rr(l + p, b - p, r - p, b, shade)
        rr(l + 2 * p, t + 2 * p, r - 2 * p, b - 2 * p, body)
    }

    /** 보라 도트 버튼 (받기 · 확인) */
    private fun purpleBtn(c: Canvas, x: Float, y: Float, w: Float, h: Float, s0: String, size: Float, down: Boolean) {
        val dy = if (down) 2f else 0f
        fun rr(a: Float, b: Float, cw: Float, ch: Float, col: Int) { fill.color = col; c.drawRect(ux(a), uy(b + dy), ux(a + cw), uy(b + dy + ch), fill) }
        rr(x + 4f, y, w - 8f, h, INK); rr(x, y + 4f, w, h - 8f, INK)
        rr(x + 4f, y + 4f, w - 8f, h - 8f, if (down) PURPLE_DN else PURPLE)
        if (!down) { rr(x + 4f, y + 4f, w - 8f, 4f, PURPLE_HI); rr(x + 4f, y + h - 8f, w - 8f, 4f, PURPLE_DN) }
        label(c, s0, x + w / 2f, y + h / 2f + dy, size, WHITE, Paint.Align.CENTER, bold = true)
    }

    private fun check(c: Canvas, x: Float, y: Float) {
        fill.color = CYAN
        CHECK.forEachIndexed { row, line -> line.forEachIndexed { col, ch -> if (ch == '#') c.drawRect(ux(x + col * 4f), uy(y + row * 4f), ux(x + col * 4f + 4f), uy(y + row * 4f + 4f), fill) } }
    }

    private fun rewardText(a: WayAchievements.Achievement): String {
        val bg = a.rewards.count { it is WayThemes.Theme }; val co = a.rewards.size - bg
        return listOfNotNull(if (bg > 0) context.getString(R.string.way_ach_reward_bg, bg) else null,
            if (co > 0) context.getString(R.string.way_ach_reward_cos, co) else null).joinToString(" · ")
    }

    private fun drawTrophy(c: Canvas, t: Long) {
        val all = WayAchievements.all
        // 요약: 달성 수 + 등급별 메달
        frame(c, 8f, 112f, 396f, 76f, INK, PANEL_HI, PANEL_LO, PANEL)
        label(c, WayStr.get(context, R.string.way_ach_sum), 24f, 131f, 12f, GRAY, Paint.Align.LEFT, bold = true)
        label(c, "${all.count { it.done }} / ${all.size}", 24f, 156f, 20f, WHITE, Paint.Align.LEFT, bold = true)
        WayAchievements.Tier.values().forEachIndexed { i, tr ->
            val x = 128f + i * 68f; val n = all.count { it.tier == tr && it.done }; val m = all.count { it.tier == tr }
            img(c, medal(tr, n > 0), null, x, 126f, 24f, 24f)
            label(c, "$n/$m", x + 30f, 138f, 12f, LABEL, Paint.Align.LEFT, bold = true)
            label(c, context.getString(tr.label), x, 163f, 10f, if (n > 0) tr.mid else HINT, Paint.Align.LEFT, bold = true)
        }
        // 진행 중 · 완료 탭 (상점 탭과 같은 판)
        val e = ((t - contentAt) / CONTENT_MS.toFloat()).coerceIn(0f, 1f); val k = ease(e)
        drawTabs(c, k)
        // 카드 목록
        c.save(); c.clipRect(0f, uy(LIST_TOP - 4f), width.toFloat(), uy(listBottom()))
        if (e < 1f) { c.saveLayerAlpha(null, (255 * k).toInt()); c.translate(contentDir * (1f - k) * 28f * s, 0f) }
        val list = achList()
        if (list.isEmpty()) {
            if (tab == TAB_COSTUME) {                                   // 진행 중이 비었음 = 업적을 전부 받음
                label(c, WayStr.get(context, R.string.way_ach_all_title), 206f, 400f, 15f, WHITE, Paint.Align.CENTER, bold = true)
                label(c, WayStr.get(context, R.string.way_ach_all_body), 206f, 428f, 12f, HINT, Paint.Align.CENTER)
            } else label(c, WayStr.get(context, R.string.way_ach_empty), 206f, 420f, 13f, HINT, Paint.Align.CENTER)
        }
        list.forEachIndexed { i, a -> drawCard(c, a, LIST_TOP + i * CARD_STEP - scroll[2], i) }
        if (e < 1f) c.restore()
        c.restore()
        // 아래 가림막(스크롤 암시)
        if (fadeTop != uy(827f)) { fadeTop = uy(827f); fade.shader = android.graphics.LinearGradient(0f, uy(827f), 0f, uy(917f), BG and 0x00FFFFFF, BG, android.graphics.Shader.TileMode.CLAMP) }
        c.drawRect(0f, uy(827f), width.toFloat(), height.toFloat(), fade)

        if (WayStore.demo) {                                 // 시연 버튼: 발표 때 거리·업적을 바로 보여줌
            DEMO.forEachIndexed { i, res ->
                val x = 8f + i * 132f; val down = if (pressed == HIT_DEMO + i) 3f else 0f
                box(c, x, 840f + down, 124f, 52f, CHIP_EDGE, if (pressed == HIT_DEMO + i) INK else DEMO_BG)
                label(c, context.getString(res), x + 62f, 866f + down, 12f, WHITE, Paint.Align.CENTER, bold = true)
            }
        }
        popA?.let { drawPop(c, it, t) }
    }

    private fun drawCard(c: Canvas, a: WayAchievements.Achievement, y: Float, i: Int) {
        if (y + CARD_H < LIST_TOP - 4f || y > listBottom()) return
        val tr = a.tier; val st = a.state; val x = 12f
        val down = st == 1 && pressed == HIT_CARD + i
        val dy = if (down) 2f else 0f
        when (st) {
            0 -> frame(c, x, y + dy, 388f, CARD_H, INK, tr.dim, PANEL_HI, PANEL)
            1 -> frame(c, x, y + dy, 388f, CARD_H, INK, tr.pale, tr.dim, PANEL)
            else -> frame(c, x, y + dy, 388f, CARD_H, INK, tr.mid, tr.dim, PANEL_LO)
        }
        val yy = y + dy
        img(c, medal(tr, st > 0), null, x + 16f, yy + 20f, 48f, 48f)
        val title = WayStr.get(context, a.title)
        label(c, title, x + 80f, yy + 23f, 15f, if (st == 2) GRAY else WHITE, Paint.Align.LEFT, bold = true)
        text.typeface = galmuriBold; text.textSize = 15f * s
        tagPaint.textSize = 8f * s; tagPaint.color = if (st == 0) tr.dim else tr.mid
        c.drawText(tr.tag, ux(x + 80f) + text.measureText(title) + 8f * s, uy(yy + 29f), tagPaint)
        label(c, WayStr.get(context, a.desc), x + 80f, yy + 45f, 12f, GRAY, Paint.Align.LEFT)
        when (st) {
            0 -> {
                fill.color = INK; c.drawRect(ux(x + 80f), uy(yy + 64f), ux(x + 280f), uy(yy + 72f), fill)
                fill.color = tr.mid; c.drawRect(ux(x + 80f), uy(yy + 64f), ux(x + 80f + 200f * a.ratio()), uy(yy + 72f), fill)
                val (n, g) = a.progress()
                val v = when (a.goal) {
                    is WayUnlock.Total -> "${WayStore.km(n.coerceAtMost(g))} / ${WayStore.km(g)}km"
                    is WayUnlock.Score -> "%,d / %,d".format(n.coerceAtMost(g), g)
                    else -> "${n.coerceAtMost(g)} / $g"
                }
                label(c, v, x + 372f, yy + 68f, 11f, LABEL, Paint.Align.RIGHT, bold = true)
            }
            1 -> {
                label(c, context.getString(R.string.way_ach_reward, rewardText(a)), x + 80f, yy + 68f, 11f, tr.mid, Paint.Align.LEFT, bold = true)
                purpleBtn(c, x + 304f, y + 30f, 68f, 28f, WayStr.get(context, R.string.way_ach_claim), 11f, down)
            }
            else -> {
                label(c, context.getString(R.string.way_ach_reward_got, rewardText(a)), x + 80f, yy + 68f, 11f, HINT, Paint.Align.LEFT, bold = true)
                check(c, x + 340f, yy + 32f)
            }
        }
    }

    /** 업적 달성 팝업: 메달 + 반짝 + 보상 안내 + 확인 */
    private fun drawPop(c: Canvas, a: WayAchievements.Achievement, t: Long) {
        val q = ((t - popAt) / 260f).coerceIn(0f, 1f)
        fill.color = OVERLAY; fill.alpha = (191 * q).toInt(); c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill); fill.alpha = 255
        val sc = 0.8f + 0.2f * backOut(q)
        c.save(); c.scale(sc, sc, ux(206f), uy(430f))
        val tr = a.tier; val x = 40f; val y = 250f
        frame(c, x, y, 332f, 360f, INK, tr.pale, tr.dim, PANEL)
        img(c, medal(tr, true), null, x + 118f, y + 36f, 96f, 96f)
        val spark = if (tr == WayAchievements.Tier.DIAMOND) SPARK_DIA else SPARK
        spark.forEachIndexed { i, (sx, sy) ->
            val tw = 0.5f + 0.5f * kotlin.math.sin((t - popAt) / 180f + i * 1.7f)
            if (tw < 0.25f) return@forEachIndexed
            fill.color = if (i % 2 == 0) tr.pale else tr.mid; fill.alpha = (255 * tw).toInt()
            val cx = x + sx; val cy = y + sy
            c.drawRect(ux(cx), uy(cy - 4f), ux(cx + 4f), uy(cy + 8f), fill); c.drawRect(ux(cx - 4f), uy(cy), ux(cx + 8f), uy(cy + 4f), fill)
            fill.alpha = 255
        }
        tagPaint.textSize = 12f * s; tagPaint.color = tr.mid; tagPaint.textAlign = Paint.Align.CENTER
        c.drawText(tr.tag, ux(206f), uy(y + 158f), tagPaint); tagPaint.textAlign = Paint.Align.LEFT
        label(c, WayStr.get(context, R.string.way_ach_pop_title), 206f, y + 186f, 20f, WHITE, Paint.Align.CENTER, bold = true)
        label(c, WayStr.get(context, a.title), 206f, y + 216f, 14f, LABEL, Paint.Align.CENTER, bold = true)
        label(c, context.getString(R.string.way_ach_pop_reward, rewardText(a)), 206f, y + 245f, 12f, tr.mid, Paint.Align.CENTER, bold = true)
        purpleBtn(c, x + 24f, y + 284f, 284f, 52f, WayStr.get(context, R.string.way_ach_ok), 15f, pressed == HIT_POP_OK)
        c.restore()
    }

    private fun claim(a: WayAchievements.Achievement) {
        WayAchievements.claim(a)
        popA = a; popAt = now(); WayAudio.play(WayAudio.Sfx.CLAIM)
        onCostume?.invoke()                                  // 받은 코스튬이 끼던 것과 겹칠 수 있음 → 방 갱신
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun box(c: Canvas, x: Float, y: Float, w: Float, h: Float, edge: Int, body: Int) {
        fill.color = edge; c.drawRect(ux(x), uy(y), ux(x + w), uy(y + h), fill)
        fill.color = body; c.drawRect(ux(x + 3f), uy(y + 3f), ux(x + w - 3f), uy(y + h - 3f), fill)
    }

    private fun demo(i: Int) {
        when (i) {
            0 -> WayAchievements.demoTrip()
            1 -> WayAchievements.demoKm(1000)
            else -> WayAchievements.demoAll()
        }
        onCostume?.invoke()                                  // 업적으로 받은 코스튬 반영
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    /** 아래 큰 버튼 (칸 위를 살짝 가려 스크롤 암시하는 가림막 포함) */
    private fun drawBottom(c: Canvas) {
        fill.color = BG; c.drawRect(0f, uy(797f), width.toFloat(), height.toFloat(), fill)
        bigButton(c)
    }
    private fun bigButton(c: Canvas) {
        val (txt, on) = action()
        val down = if (on && pressed == HIT_BIG) 3f else 0f                     // 누르면 꾹 들어감
        img(c, atlas, if (on) bigOn else bigOff, 8f, 836f + down, 388f, 60f)
        label(c, txt, 206f, 866f + down, 16f, if (on) WHITE else GRAY, Paint.Align.CENTER, bold = true)
    }

    /** 큰 버튼 글자 · 눌러지나 */
    private fun action(): Pair<String, Boolean> {
        if (tab == TAB_COSTUME) {
            val co = selCos ?: return WayStr.get(context, R.string.way_btn_select_cos) to false
            return when {
                co.id == WayCostumes.equipped()?.id -> WayStr.get(context, R.string.way_btn_unequip) to true
                WayCostumes.owned(co) -> WayStr.get(context, R.string.way_btn_equip) to true
                else -> buyOrNeed(co.unlock)
            }
        }
        val th = sel ?: return context.getString(if (page == Page.SHOP) R.string.way_btn_select_bg else R.string.way_btn_equip) to false
        return when {
            th.id == WayThemes.equipped().id -> WayStr.get(context, R.string.way_btn_equipped) to false
            WayThemes.owned(th) -> WayStr.get(context, R.string.way_btn_equip) to true
            else -> buyOrNeed(th.unlock ?: return "" to false)
        }
    }
    /** 아직 없는 것: 살 수 있나 / 얼마 모자라나 / 업적 조건 */
    private fun buyOrNeed(u: WayUnlock): Pair<String, Boolean> = when {
        u !is WayUnlock.Price && u.met -> WayStr.get(context, R.string.way_btn_go_claim) to true   // 조건은 채움 → 업적에서 받기
        u !is WayUnlock.Price -> u.need(context) to false
        u.tenths > WayStore.balance.value -> context.getString(R.string.way_btn_need, WayStore.km(u.tenths - WayStore.balance.value)) to false
        else -> context.getString(R.string.way_btn_buy, WayStore.km(u.tenths)) to true
    }

    private fun doAction() {
        val item: WayItem = (if (tab == TAB_COSTUME) selCos else sel) ?: return
        val owned = WayUnlock.owned(item)
        when {
            item is WayCostumes.Costume && item.id == WayCostumes.equipped()?.id -> {      // 벗기
                WayCostumes.equip(null); onCostume?.invoke(); performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); WayAudio.play(WayAudio.Sfx.TAP)
            }
            owned -> {
                if (item is WayCostumes.Costume) { WayCostumes.equip(item); onCostume?.invoke() } else if (item is WayThemes.Theme) WayThemes.equip(item)
                cheer(false); performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); WayAudio.play(WayAudio.Sfx.EQUIP)
            }
            item.unlock?.let { it !is WayUnlock.Price && it.met } == true -> {      // 업적 화면으로
                page = Page.TROPHY; tab = TAB_COSTUME; scroll.fill(0f); contentDir = 0; contentAt = now(); WayAudio.play(WayAudio.Sfx.TAP)
            }
            (item.unlock as? WayUnlock.Price)?.let { WayStore.spend(it.tenths) } == true -> {
                WayStore.own(item.id); thanksUntil = now() + 1500; cheer(true); WayAudio.play(WayAudio.Sfx.COIN)
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
        }
        invalidate()
    }

    /** 전체 미리보기: 메인화면(뒤에서 실제로 돌아가는 방)을 그대로 보이고 위 닫기 바 · 아래 버튼만 */
    private fun drawFull(c: Canvas, t: Long) {
        fill.color = TOPBAR; c.drawRect(0f, 0f, width.toFloat(), uy(104f), fill)
        img(c, btnPlain, null, 12f, 40f, 52f, 52f, pressed == HIT_CLOSE)
        label(c, WayStr.get(context, R.string.way_preview_close), 38f, 67f, 12f, WHITE, Paint.Align.CENTER, bold = true)
        led.textSize = 12 * s; c.drawText("PREVIEW", ux(206f), uy(68f), led)
        label(c, WayStr.get(context, R.string.way_preview_sub), 206f, 84.5f, 11f, HINT, Paint.Align.CENTER)
        drawBottom(c)
    }

    // ---------- 작은 그리기 도우미 ----------
    /**
     * 미리보기 웨이: 슬라임처럼 통통 (움츠림 → 늘어나며 점프 → 착지 찌그러짐 → 쉬기), 그림자는 발밑에 붙어 높이에 따라 작아짐.
     * 구매·착용 직후엔 신난 표정으로 더 높이 두 번.
     */
    private fun hopWay(c: Canvas, cx: Float, bottom: Float, size: Float, t: Long, cos: WayCostumes.Costume?) {
        val cheering = t - cheerAt < 900
        val cyc = if (cheering) 450L else 1100L
        val ph = ((t - (if (cheering) cheerAt else wayT0)) % cyc) / cyc.toFloat()
        val air = if (cheering) 1f else 0.42f                  // 한 주기 중 뛰는 구간
        var h = 0f; var sx = 1f; var sy = 1f
        if (ph < air) {
            val q = ph / air
            when {
                q < 0.15f -> { val a = q / 0.15f; sx = 1f + 0.12f * a; sy = 1f - 0.12f * a }               // 움츠림
                q < 0.85f -> { val a = (q - 0.15f) / 0.7f; h = kotlin.math.sin(Math.PI.toFloat() * a) * size * (if (cheering) 0.32f else 0.16f); sx = 0.93f; sy = 1.08f }
                else -> { val a = (q - 0.85f) / 0.15f; sx = 1.1f - 0.1f * a; sy = 0.9f + 0.1f * a }           // 착지
            }
        } else sy = 1f + 0.015f * kotlin.math.sin((ph - air) / (1f - air) * 2f * Math.PI.toFloat())        // 숨쉬기
        // 그림자 (도트 두 줄)
        val sw = size * 0.55f * (1f - h / size * 1.2f).coerceIn(0.5f, 1f)
        fill.color = SHADOW
        c.drawRect(ux(cx - sw / 2f), uy(bottom - 2f), ux(cx + sw / 2f), uy(bottom + 2f), fill)
        c.drawRect(ux(cx - sw / 2f + 4f), uy(bottom + 2f), ux(cx + sw / 2f - 4f), uy(bottom + 4f), fill)
        val w = size * sx; val hh = size * sy
        val face = if (cheering) WaySprite.Face.EXCITED else WaySprite.Face.SMILE
        WaySprite.drawDressed(c, context, face, cos, ux(cx - w / 2f), uy(bottom - hh - h), w * s, hh * s, t)
    }

    private class Bit(val vx: Float, val vy: Float, val color: Int)
    private fun cheer(burst: Boolean) {
        cheerAt = now()
        val colors = intArrayOf(CYAN, LED, 0xFF3FD07A.toInt(), WHITE, 0xFF8466FF.toInt())
        cheerBits = if (burst) List(30) { Bit(kotlin.random.Random.nextInt(-160, 161).toFloat(), kotlin.random.Random.nextInt(-320, -140).toFloat(), colors[it % colors.size]) } else emptyList()
    }
    /** 구매 폭죽: 무대 웨이 자리에서 터졌다 떨어짐 (1초, 4단위 도트) */
    private fun drawCheer(c: Canvas, t: Long) {
        val e = t - cheerAt
        if (cheerBits.isEmpty() || e > 1000) return
        val sec = e / 1000f
        val x0 = if (tab == TAB_BG) 202f else 206f; val y0 = stageY() + if (tab == TAB_BG) 130f else 90f
        cheerBits.forEach { b ->
            val x = x0 + b.vx * sec; val y = y0 + b.vy * sec + 520f * sec * sec
            fill.color = b.color; fill.alpha = if (e > 700) ((1000 - e) * 255 / 300).toInt() else 255
            c.drawRect(ux(x - 2f), uy(y - 2f), ux(x + 2f), uy(y + 2f), fill)
        }
        fill.alpha = 255
    }
    private fun ease(k: Float) = 1f - (1f - k) * (1f - k) * (1f - k)

    private fun badge(c: Canvas, x: Float, y: Float) {
        fill.color = INK; c.drawRect(ux(x), uy(y), ux(x + 60f), uy(y + 20f), fill)
        fill.color = GREEN; c.drawRect(ux(x + 4f), uy(y + 4f), ux(x + 56f), uy(y + 16f), fill)
        label(c, WayStr.get(context, R.string.way_badge_equipped), x + 30f, y + 10f, 11f, WHITE, Paint.Align.CENTER, bold = true)
    }

    private fun miniChip(c: Canvas, s0: String, x: Float, y: Float, color: Int, w: Float? = null) {
        text.typeface = galmuri; text.textSize = 11 * s
        val ww = w ?: (text.measureText(s0) / s + 20f)
        fill.color = CHIP_EDGE; c.drawRect(ux(x), uy(y), ux(x + ww), uy(y + 25f), fill)
        fill.color = CHIP_BG; c.drawRect(ux(x + 2f), uy(y + 2f), ux(x + ww - 2f), uy(y + 23f), fill)
        label(c, s0, x + ww / 2f, y + 12.5f, 11f, color, Paint.Align.CENTER)
    }

    /** 도트 글꼴 한 줄: (x, 세로 가운데 cy) 단위 좌표 */
    private fun label(c: Canvas, s0: String, x: Float, cy: Float, size: Float, color: Int, align: Paint.Align, bold: Boolean = false) {
        text.typeface = if (bold) galmuriBold else galmuri
        text.textSize = size * s; text.color = color; text.textAlign = align
        val fm = text.fontMetrics
        c.drawText(s0, ux(x), uy(cy) - (fm.ascent + fm.descent) / 2f, text)
    }

    private fun img(c: Canvas, b: Bitmap, src: Rect?, x: Float, y: Float, w: Float, h: Float, dimmed: Boolean = false) {
        dst.set(ux(x).toInt(), uy(y).toInt(), ux(x + w).toInt(), uy(y + h).toInt())
        c.drawBitmap(b, src, dst, if (dimmed) dim else px)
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
    private fun hit(x: Float, y: Float): Int {
        val u = (x - ox) / s; val v = (y - oy) / s
        fun inR(l: Float, t: Float, w: Float, h: Float) = u in l..l + w && v in t..t + h
        if (page != Page.TROPHY && inR(8f, 836f, 388f, 60f)) return HIT_BIG
        if (page == Page.TROPHY) {
            if (popA != null) return if (inR(64f, 534f, 284f, 52f)) HIT_POP_OK else 0
            if (inR(12f, 48f, 52f, 52f)) return HIT_BACK
            if (WayStore.demo) for (i in DEMO.indices) if (inR(8f + i * 132f, 840f, 124f, 52f)) return HIT_DEMO + i
            if (inR(8f, TROPHY_TABS, 192f, 36f)) return HIT_TAB_COSTUME
            if (inR(212f, TROPHY_TABS, 192f, 36f)) return HIT_TAB_BG
            if (v in LIST_TOP..listBottom()) achList().forEachIndexed { i, a ->      // 받기: 카드 전체가 버튼(Fitts)
                val y = LIST_TOP + i * CARD_STEP - scroll[2]
                if (a.state == 1 && inR(12f, y, 388f, CARD_H)) return HIT_CARD + i
            }
            return 0
        }
        if (full) return if (inR(12f, 40f, 52f, 52f)) HIT_CLOSE else 0
        if (inR(12f, 48f, 52f, 52f)) return HIT_BACK
        if (inR(348f, 48f, 52f, 52f)) return HIT_SWITCH
        val ty = tabsY()
        if (inR(8f, ty, 192f, 36f)) return HIT_TAB_COSTUME
        if (inR(212f, ty, 192f, 36f)) return HIT_TAB_BG
        if (tab == TAB_BG && inR(311f, stageY() + 8f, 74f, 25f)) return HIT_FULL
        if (tab == TAB_COSTUME && cosItems().isEmpty()) return if (inR(138f, 486f, 136f, 44f)) HIT_GO_SHOP else 0
        if (v in gridY() - 6f..gridBottom) (0 until count()).firstOrNull { cellRect(it).contains(u, v) }?.let { return HIT_CELL + it }
        return 0
    }

    private var downY = 0f; private var scroll0 = 0f; private var dragging = false; private var canDrag = false
    private val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (fx != FX_NONE) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = hit(e.x, e.y); downY = e.y; scroll0 = scroll[si()]; dragging = false
                val v = (e.y - oy) / s
                canDrag = !full && popA == null && maxScroll() > 0f && (if (page == Page.TROPHY) v in LIST_TOP..listBottom() else v in gridY()..gridBottom)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> if (canDrag) {                   // 칸 영역 위아래로 끌기
                if (!dragging && kotlin.math.abs(e.y - downY) > slop) { dragging = true; pressed = 0 }
                if (dragging) { scroll[si()] = (scroll0 - (e.y - downY) / s).coerceIn(0f, maxScroll()); invalidate() }
            }
            MotionEvent.ACTION_UP -> {
                val h = pressed; pressed = 0
                if (!dragging && h != 0 && h == hit(e.x, e.y)) { performClick(); tap(h) }
                dragging = false; invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { pressed = 0; dragging = false; invalidate() }
        }
        return true
    }
    override fun performClick(): Boolean = super.performClick()

    private fun tap(h: Int) {
        when {                                                      // 눌림 소리
            h == HIT_BACK -> WayAudio.Sfx.BACK
            h == HIT_BIG -> null                                    // 구매·착용 결과에 따라 따로
            page == Page.TROPHY && h >= HIT_CARD -> null            // 받기 = 팡파르
            h >= HIT_CELL -> WayAudio.Sfx.SELECT
            else -> WayAudio.Sfx.TAP
        }?.let { WayAudio.play(it) }
        when {
            h == HIT_BACK -> back()
            h == HIT_POP_OK -> { popA = null }
            h >= HIT_CARD && page == Page.TROPHY -> achList().getOrNull(h - HIT_CARD)?.let(::claim)
            h >= HIT_DEMO && h < HIT_DEMO + DEMO.size -> demo(h - HIT_DEMO)
            h == HIT_CLOSE -> setFull(false)
            h == HIT_SWITCH -> switchPage(if (page == Page.SHOP) Page.STORAGE else Page.SHOP)
            h == HIT_TAB_COSTUME -> switchTab(TAB_COSTUME)
            h == HIT_TAB_BG -> switchTab(TAB_BG)
            h == HIT_GO_SHOP -> switchPage(Page.SHOP)
            h == HIT_FULL -> setFull(true)
            h == HIT_BIG -> if (action().second) doAction() else WayAudio.play(WayAudio.Sfx.ERROR)
            h >= HIT_CELL && tab == TAB_COSTUME -> {
                val co = cosItems().getOrNull(h - HIT_CELL) ?: return
                if (co.id == selCos?.id) return
                selCos = co; selAt = now()
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            h >= HIT_CELL -> {
                val th = items().getOrNull(h - HIT_CELL) ?: return
                if (th.id == sel?.id) return
                prevShown = sel ?: WayThemes.equipped(); sel = th; selAt = now()
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        }
    }

    private fun switchTab(to: Int) {
        if (to == tab) return
        tabFromX = if (tab == TAB_COSTUME) 8f else 212f; tabFromY = tabsY()
        contentDir = if (to == TAB_BG) 1 else -1
        tab = to; contentAt = now(); gridAt = contentAt + 60
        if (page == Page.TROPHY) scroll[2] = 0f
        if (to == TAB_BG && page == Page.STORAGE && sel == null) sel = WayThemes.equipped()
        if (to == TAB_COSTUME && page == Page.STORAGE && selCos == null) selCos = WayCostumes.equipped()
    }
    private fun switchPage(to: Page) {
        page = to; contentDir = 0; contentAt = now(); gridAt = contentAt + 60; prevShown = null
        sel = if (to == Page.STORAGE && tab == TAB_BG) WayThemes.equipped() else null
        selCos = if (to == Page.STORAGE) WayCostumes.equipped() else null
        scroll.fill(0f)
    }

    private fun now() = SystemClock.uptimeMillis()

    private companion object {
        const val TAB_COSTUME = 0; const val TAB_BG = 1
        const val HIT_BACK = 1; const val HIT_SWITCH = 2; const val HIT_TAB_COSTUME = 3; const val HIT_TAB_BG = 4
        const val HIT_BIG = 5; const val HIT_FULL = 6; const val HIT_CLOSE = 7; const val HIT_GO_SHOP = 8; const val HIT_DEMO = 20; const val HIT_CELL = 100
        const val LIST_TOP = 256f; const val CARD_H = 88f; const val CARD_STEP = 96f; const val TROPHY_TABS = 204f
        const val HIT_POP_OK = 9; const val HIT_CARD = 200
        val CHECK = listOf("......##", ".....##.", "....##..", "##.##...", ".###....", "..#.....")
        val SPARK = listOf(80f to 64f, 244f to 56f, 96f to 124f, 236f to 132f)
        val SPARK_DIA = SPARK + listOf(60f to 100f, 268f to 96f, 120f to 28f, 208f to 20f)
        const val PANEL = 0xFF1C2040.toInt(); const val PANEL_HI = 0xFF2A2F55.toInt(); const val PANEL_LO = 0xFF14162E.toInt()
        const val PURPLE = 0xFF8466FF.toInt(); const val PURPLE_HI = 0xFFA487FF.toInt(); const val PURPLE_DN = 0xFF6249DA.toInt(); const val OVERLAY = 0xFF05060C.toInt()
        val DEMO = listOf(R.string.way_demo_trip, R.string.way_demo_100, R.string.way_demo_all)
        const val DEMO_BG = 0xFF3A2A6E.toInt(); const val GREEN_TXT = 0xFF5CE08A.toInt()
        const val FX_NONE = 0; const val FX_IN = 1; const val FX_OUT = 3
        const val BLOCK_MS = 250L; const val CONTENT_MS = 220L
        const val STAGE_BC = 25; const val STAGE_BR = 12          // 무대 388×184를 16단위 블록으로
        const val SHADOW = 0x55000000
        const val BG = 0xFF0E1020.toInt(); const val INK = 0xFF0D0F2E.toInt(); const val TOPBAR = 0xF00D0F2E.toInt()
        const val LED = 0xFFFF8A1E.toInt(); const val CYAN = 0xFF5CF2FF.toInt(); const val WHITE = 0xFFFFFFFF.toInt()
        const val LABEL = 0xFFC8CDE1.toInt(); const val GRAY = 0xFF8A90B0.toInt(); const val HINT = 0xFF6B7186.toInt()
        const val GREEN = 0xFF2E9E5B.toInt(); const val CHIP_BG = 0xE60D0F2B.toInt(); const val CHIP_EDGE = 0xFF141634.toInt()
    }
}
