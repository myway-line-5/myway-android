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
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/**
 * 웨이의 방 메인화면 = 승강장 (피그마 '3. 메인화면' + '7. 웨이 움직임').
 * 좌표는 피그마 단위(412×917). 배경 도트 = 4단위, 웨이 도트 = 2단위 → 2단위가 정수 픽셀이 되게 배율을 맞춤.
 * - 웨이: 발 대신 슬라임처럼 통통 튀며 이동(눌렸다 늘어나는 찌그러짐) 1.5~3초 ↔ 멈춰서 숨쉬기 2~4초
 *   바닥 아무 곳 터치 = 그 자리에 하늘색 물결 표시 → 웨이가 폴짝폴짝 따라감
 *   터치 = 움찔→깡충→신남 + 말풍선 2.5초 / 꾹 0.6초 = 하늘색 도트 링이 차오른 뒤 들림(당황, 대롱대롱), 손가락보다 40단위 위, 놓으면 착지
 * - 가운데 스크린도어(또는 미니게임 버튼) = 미니게임행 열차 도착 → 스크린도어·열차 문 열림 → 웨이 탑승 → 문 닫힘 → 열차 출발 → 픽셀 전환 → [onGame]
 *   (선로로 뛰어드는 것처럼 보이지 않게, 인트로처럼 '열차를 타고 떠나는' 연출)
 * - 나가기 = 픽셀 블록으로 덮은 뒤 [onButton](EXIT)
 * - 위 전광판: [board]가 있으면 20도트/초로 흐름, 없으면 '웨이의 방' 고정
 */
class WayRoomView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    enum class Btn { HELP, SETTINGS, SHOP, CLOSET, GAME, TROPHY, EXIT }

    var onButton: ((Btn) -> Unit)? = null
    var onGame: (() -> Unit)? = null
    /** 전광판 문구 (탑승 안내 중 "다음역 ○○ · N역 남음"), null = '웨이의 방' 고정 */
    var board: String? = null
        set(v) { if (field != v) { field = v; ledBits = null } }
    /** 미니게임 열차가 들어오는 동안 전광판 문구 */
    private var boardOverride: String? = null
        set(v) { if (field != v) { field = v; ledBits = null } }
    /** 말풍선: (표정, 말). 터치할 때 + 가만히 있을 때 가끔 혼자서 */
    var lines: List<Pair<WaySprite.Face, String>> = emptyList()
    /** 아래 버튼 이름 (상점·보관함·미니게임·업적·나가기 순) */
    var labels: List<String> = emptyList()

    // ---------- 그림 ----------
    private val opts = BitmapFactory.Options().apply { inScaled = false }
    private fun bmp(id: Int): Bitmap = BitmapFactory.decodeResource(resources, id, opts)
    private val doorL = bmp(R.drawable.room_door_left)
    private val doorR = bmp(R.drawable.room_door_right)
    private val btnIcon = bmp(R.drawable.room_btn_icon)
    private val btnDock = bmp(R.drawable.room_btn_dock)
    private val btnMain = bmp(R.drawable.room_btn_main)
    private val boardFrame = bmp(R.drawable.room_board)
    private val ledOff = bmp(R.drawable.room_led_off)
    private val arrow = bmp(R.drawable.room_arrow)
    // 미니게임 입장용 열차 (인트로 그림을 절반 크기 = 웨이와 같은 2단위 도트로)
    private val train = bmp(R.drawable.intro_train)
    private val trainDoorL = bmp(R.drawable.intro_door_left)
    private val trainDoorR = bmp(R.drawable.intro_door_right)
    private val trainInside = bmp(R.drawable.intro_interior)
    private val glass = Paint().apply { isFilterBitmap = false; alpha = 170 }   // 닫힌 스크린도어 너머로 열차가 비쳐 보이게 (테마는 창밖이 보이게 더 투명)
    private val icons = mapOf(
        Btn.HELP to bmp(R.drawable.room_ic_help), Btn.SETTINGS to bmp(R.drawable.room_ic_settings),
        Btn.SHOP to bmp(R.drawable.room_ic_shop), Btn.CLOSET to bmp(R.drawable.room_ic_closet),
        Btn.GAME to bmp(R.drawable.room_ic_game), Btn.TROPHY to bmp(R.drawable.room_ic_trophy),
        Btn.EXIT to bmp(R.drawable.room_ic_exit)
    )
    private val px = WaySprite.pixelPaint
    private val fill = Paint()
    private val galmuri: Typeface = ResourcesCompat.getFont(ctx, R.font.galmuri11) ?: Typeface.DEFAULT
    private val text = Paint().apply { typeface = galmuri; isAntiAlias = false; textAlign = Paint.Align.CENTER }
    private val tint = Paint().apply { isFilterBitmap = false; colorFilter = android.graphics.PorterDuffColorFilter(CYAN_UI, android.graphics.PorterDuff.Mode.SRC_IN) }

    // ---------- 배치 (단위 → 픽셀) ----------
    private var s = 1f; private var ox = 0f; private var oy = 0f

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val k = minOf(w / 206f, h / 458.5f).toInt().coerceAtLeast(1)   // 2단위 = k 픽셀
        s = k / 2f
        ox = ((w - W * s) / 2f).toInt().toFloat(); oy = ((h - H * s) / 2f).toInt().toFloat()   // 정수 픽셀에 맞춰 도트가 찌그러지지 않게
        blockOrder = IntArray(0)
    }

    private fun ux(u: Float) = ox + u * s
    private fun uy(u: Float) = oy + u * s
    private fun toUx(p: Float) = (p - ox) / s
    private fun toUy(p: Float) = (p - oy) / s
    private val dst = Rect()
    private fun img(c: Canvas, b: Bitmap, x: Float, y: Float, w: Float = b.width.toFloat(), h: Float = b.height.toFloat()) {
        dst.set(ux(x).toInt(), uy(y).toInt(), ux(x + w).toInt(), uy(y + h).toInt())
        c.drawBitmap(b, null, dst, px)
    }
    private fun box(c: Canvas, color: Int, x: Float, y: Float, w: Float, h: Float) {
        fill.color = color; c.drawRect(ux(x), uy(y), ux(x + w), uy(y + h), fill)
    }

    // ---------- 버튼 (단위 좌표) ----------
    private class Hit(val btn: Btn, val r: RectF, val kind: Int, val icon: RectF, val label: Float)
    private val hits = listOf(
        Hit(Btn.HELP, RectF(12f, 48f, 64f, 100f), 0, RectF(20f, 56f, 56f, 88f), 0f),
        Hit(Btn.SETTINGS, RectF(348f, 48f, 400f, 100f), 0, RectF(356f, 56f, 392f, 92f), 0f),
        Hit(Btn.SHOP, RectF(12f, 812f, 76f, 904f), 1, RectF(28f, 832f, 60f, 856f), 886f),
        Hit(Btn.CLOSET, RectF(84f, 812f, 148f, 904f), 1, RectF(100f, 832f, 132f, 860f), 886f),
        Hit(Btn.GAME, RectF(156f, 804f, 256f, 912f), 2, RectF(188f, 828f, 224f, 852f), 894f),
        Hit(Btn.TROPHY, RectF(264f, 812f, 328f, 904f), 1, RectF(280f, 832f, 312f, 856f), 886f),
        Hit(Btn.EXIT, RectF(336f, 812f, 400f, 904f), 1, RectF(352f, 832f, 384f, 860f), 886f)
    )
    private val door = RectF(144f, 156f, 272f, 304f)
    private var pressed: Btn? = null

    // ---------- 웨이 상태 (발 가운데 기준) ----------
    private enum class Mode { IDLE, WALK, GOTO, REACT, PRESS, HELD, DROP, LAND, DOOR, ALIGHT }
    private var mode = Mode.IDLE
    private var since = 0L                     // 지금 모드 시작 시각
    private var until = 0L                     // IDLE/WALK 끝 시각
    private var wx = 206f; private var wy = 640f
    private var vx = 0f; private var vy = 0f
    private var faceLeft = false
    private var fx = 0f; private var fy = 0f   // 손가락 (단위)
    private var dropFrom = 0f
    private var bubble: String? = null
    private var talkFace = WaySprite.Face.NORMAL
    private var talkUntil = 0L                 // 혼잣말 끝나는 시각
    private var nextTalk = 0L                  // 다음 혼잣말 가능 시각
    private var lastLine = -1
    private var last = 0L

    init {
        isClickable = true
        contentDescription = ctx.getString(R.string.way_room_desc)
        WayStore.weiPos().let { (x, y) -> wx = FX0 + (FX1 - FX0) * x; wy = FY0 + (FY1 - FY0) * y }
        idle(SystemClock.uptimeMillis())
    }

    private fun now() = SystemClock.uptimeMillis()
    private fun save() = WayStore.saveWeiPos((wx - FX0) / (FX1 - FX0), (wy - FY0) / (FY1 - FY0))

    /** 지금 바로 말풍선 (지난 이동 적립 결과 같은 안내) */
    fun sayNow(f: WaySprite.Face, msg: String, ms: Long = 3500) {
        val t = now(); talkFace = f; bubble = msg; talkUntil = t + ms; nextTalk = t + ms + 4000; invalidate()
    }

    private fun idle(t: Long) {
        mode = Mode.IDLE; since = t; until = t + Random.nextLong(2000, 4000)
        // 멈출 때 가끔 혼잣말: 표정 + 그에 맞는 말풍선 2.5초 (최소 6초 간격)
        if (t > nextTalk && lines.isNotEmpty() && Random.nextFloat() < 0.45f) {
            val (f, msg) = pick(); talkFace = f; bubble = msg
            talkUntil = t + 2500; until = maxOf(until, talkUntil + 300); nextTalk = t + 6000
        }
    }
    private fun pick(): Pair<WaySprite.Face, String> {
        var i = Random.nextInt(lines.size)
        if (lines.size > 1 && i == lastLine) i = (i + 1) % lines.size
        lastLine = i; return lines[i]
    }
    private fun walk(t: Long) {
        mode = Mode.WALK; since = t; until = t + Random.nextLong(1500, 3000)
        val a = Random.nextDouble(0.0, 2 * PI)
        vx = (kotlin.math.cos(a) * SPEED).toFloat(); vy = (sin(a) * SPEED * 0.6).toFloat()
        faceLeft = vx < 0
    }

    // ---------- 그리기 ----------
    override fun onDraw(c: Canvas) {
        val t = now()
        val dt = if (last == 0L) 0f else ((t - last).coerceAtMost(50)) / 1000f
        last = t
        update(t, dt)

        c.drawColor(theme.color(TOP))
        dst.set(ux(0f).toInt(), uy(0f).toInt(), ux(W).toInt(), uy(916f).toInt()); c.drawBitmap(bg, null, dst, px)
        box(c, theme.color(BOTTOM), -ox / s, 916f, W + 2 * ox / s, (height - uy(916f)) / s + 1)

        // 테마 움직임: 창밖 겹 → 가운데 스크린도어(뒤로 미니게임행 열차가 들어와 서고, 문이 열리면 열차 안이 보임) → 방 안 겹
        WayFx.draw(c, theme.fx, true, t, ::ux, ::uy)
        drawCenterDoor(c, t)
        WayFx.draw(c, theme.fx, false, t, ::ux, ::uy)
        // 문 위 표시등: 배경에 그려진 불빛(조금 왼쪽)을 지우고 각 칸 가운데에 다시 — 양옆 빨간불 고정, 가운데 초록 0.5초 깜빡
        for (x in BOLTS) box(c, theme.color(PANEL), x, 144f, 4f, 4f)
        box(c, RED, 70f, 144f, 4f, 4f); box(c, RED, 342f, 144f, 4f, 4f)
        if ((t / 500) % 2 == 0L) box(c, GREEN, 206f, 144f, 4f, 4f)
        if (mode != Mode.DOOR && mode != Mode.ALIGHT) img(c, arrow, 198f, 328f + if ((t / 400) % 2 == 0L) 0f else 1f)

        // 그림자 + 웨이 (들고 있으면 그림자는 내려놓을 자리에)
        if (mode == Mode.HELD) shadow(c, clampX(fx), clampY(fy), 20f)       // 들고 있으면 내려놓을 자리
        if (mode == Mode.GOTO || t - tapAt < 450) tapMark(c, t)
        drawWay(c, t)
        bubble?.let { drawBubble(c, it) }
        if (mode == Mode.PRESS) pressRing(c, ((t - since) / PRESS_MS.toFloat()).coerceIn(0f, 1f))

        // 위: 도움말 · 전광판 · 설정 / 아래: 버튼 5개
        drawBoard(c, t)
        hits.forEach { drawButton(c, it) }

        if (mode == Mode.DOOR) {
            val k = (t - since) / 1000f
            if (k >= T_BLOCKS) blocks(c, if (k < T_SWAP) (k - T_BLOCKS) / (T_SWAP - T_BLOCKS) else 1f - (k - T_SWAP) / (T_DOOR_END - T_SWAP), k < T_SWAP)
        }
        if (revealAt > 0L) {                                                  // 미니게임에서 돌아올 때: 블록이 걷힘
            val k = (t - revealAt) / EXIT_MS.toFloat()
            if (k >= 1f) revealAt = 0L else blocks(c, 1f - k, false)
        }
        if (exitAt > 0L) {                                                    // 나가기: 블록으로 덮고 홈으로
            val k = (t - exitAt) / EXIT_MS.toFloat()
            blocks(c, k.coerceAtMost(1f), true)
            if (k >= 1f && !exited) { exited = true; onButton?.invoke(Btn.EXIT) }
        }
        if (isShown) postInvalidateOnAnimation()
    }

    private fun update(t: Long, dt: Float) {
        when (mode) {
            Mode.IDLE -> {
                if (bubble != null && t > talkUntil) bubble = null
                if (t > until) walk(t)
            }
            Mode.WALK -> {
                // 공중에 떠 있는 동안만 앞으로 (통통 튀며 이동)
                val ph = ((t - since) % HOP_MS) / HOP_MS.toFloat()
                if (ph in 0.2f..0.85f) { wx += vx * dt / 0.65f; wy += vy * dt / 0.65f }
                if (wx < FX0 || wx > FX1) { vx = -vx; faceLeft = vx < 0; wx = clampX(wx) }
                if (wy < FY0 || wy > FY1) { vy = -vy; wy = clampY(wy) }
                if (t > until) idle(t)
            }
            Mode.GOTO -> {
                // 목표로 폴짝폴짝: 뜬 동안만 이동, 거의 닿으면 그 자리에 멈춤
                val dx = tx - wx; val dy = ty - wy; val d = hypot(dx, dy)
                val ph = ((t - since) % HOP_MS) / HOP_MS.toFloat()
                if (d < 3f) { wx = tx; wy = ty; save(); idle(t) }
                else if (ph in 0.2f..0.85f) {
                    val step = (SPEED_GO * dt / 0.65f).coerceAtMost(d)
                    wx += dx / d * step; wy += dy / d * step
                }
            }
            Mode.REACT -> if (t - since > 2500) { bubble = null; idle(t) }
            Mode.PRESS -> if (t - since >= PRESS_MS) {
                mode = Mode.HELD; since = t; bubble = null; WayAudio.play(WayAudio.Sfx.PICK)
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
            Mode.DROP -> if (t - since >= 120) { mode = Mode.LAND; since = t; WayAudio.play(WayAudio.Sfx.LAND) }
            Mode.LAND -> if (t - since >= 300) { idle(t); save() }
            Mode.DOOR -> {
                val k = (t - since) / 1000f
                cue(k, 0f, 0, WayAudio.Sfx.TRAIN_IN); cue(k, T_ARRIVE, 1, WayAudio.Sfx.DOOR_OPEN); cue(k, T_OPEN, 2, WayAudio.Sfx.BOING)
                cue(k, T_CLOSE, 5, WayAudio.Sfx.DOOR_CLOSE); cue(k, T_DEPART, 3, WayAudio.Sfx.TRAIN_GO); cue(k, T_BLOCKS, 4, WayAudio.Sfx.BLOCK)
                if (k < T_ARRIVE) {                          // 열차가 들어오는 동안 문 앞으로 통통
                    val p = (k / T_ARRIVE).coerceIn(0f, 1f)
                    wx = doorFromX + (DOOR_X - doorFromX) * p; wy = doorFromY + (DOOR_Y - doorFromY) * p
                } else { wx = DOOR_X; wy = DOOR_Y }
                if (k >= T_SWAP && !swapped) { swapped = true; onGame?.invoke() }
                if (k >= T_DOOR_END) {                      // 전환이 끝나면 웨이는 문 앞에 다시 서 있음
                    swapped = false; boardOverride = null; wx = DOOR_X; wy = clampY(DOOR_Y + 40f); idle(t)
                }
            }
            Mode.ALIGHT -> {                                 // 미니게임에서 돌아옴: 열차에서 내려 한 걸음 앞으로
                val k = (t - since) / 1000f
                cue(k, 0f, 0, WayAudio.Sfx.TRAIN_IN); cue(k, T_ARRIVE, 1, WayAudio.Sfx.DOOR_OPEN); cue(k, T_OPEN + 0.3f, 2, WayAudio.Sfx.BOING)
                cue(k, T_CLOSE, 5, WayAudio.Sfx.DOOR_CLOSE); cue(k, T_DEPART, 3, WayAudio.Sfx.TRAIN_GO)
                wx = DOOR_X; wy = DOOR_Y + 40f * ease(((k - T_CLOSE) / 0.5f).coerceIn(0f, 1f))
                if (k >= T_DEPART + 0.6f) { boardOverride = null; idle(t); save() }
            }
            else -> Unit
        }
    }
    private var swapped = false
    /** 뽈뽈 발걸음: 통통 한 번 착지할 때마다 '뽈' (왼발·오른발 음 살짝 다르게) */
    private var stepN = -1L; private var stepMode: Mode? = null
    private fun step(e: Long) {
        val n = (e + HOP_MS * 15 / 100) / HOP_MS                   // 통통이 바닥에 닿는 순간(85%)에 맞춤
        if (stepMode != mode) { stepMode = mode; stepN = n; return }
        if (n != stepN) { stepN = n; WayAudio.play(WayAudio.Sfx.STEP, .45f, if (n % 2 == 0L) 1f else 1.12f) }
    }
    /** 연출 효과음: 시각 k(초)가 at을 지나면 한 번만 */
    private var cues = 0
    private fun cue(k: Float, at: Float, bit: Int, s: WayAudio.Sfx) {
        if (k >= at && cues and (1 shl bit) == 0) { cues = cues or (1 shl bit); WayAudio.play(s) }
    }
    private var exitAt = 0L; private var exited = false
    private var revealAt = 0L

    /** 배경 테마(상점): 승강장 배경 · 스크린도어 색 · 움직임만 바뀜. 버튼·웨이·전광판은 그대로 */
    private var theme = WayThemes.equipped()
    private var bg = WayThemes.bitmap(ctx, theme)
    private var doorLt = theme.tint(doorL); private var doorRt = theme.tint(doorR)
    fun applyTheme(t: WayThemes.Theme) {
        theme = t; bg = WayThemes.bitmap(context, t); doorLt = t.tint(doorL); doorRt = t.tint(doorR)
        glass.alpha = if (t.id in PLAIN) 170 else 80
        invalidate()
    }
    init { applyTheme(theme) }

    /** 입은 코스튬 (보관함에서 바꾸면 다시 넣어 줌) */
    private var cos = WayCostumes.equipped()
    fun applyCostume(c: WayCostumes.Costume?) { cos = c; invalidate() }

    /** 미니게임에서 돌아옴: 덮인 블록이 걷히며 승강장이 보임 */
    fun reveal() { revealAt = now(); invalidate() }
    /** 방을 닫기 전 진행 저장 (웨이 자리) */
    fun saveNow() { if (mode != Mode.HELD && mode != Mode.DOOR && mode != Mode.ALIGHT) save() }

    /** 미니게임에서 돌아옴: 블록이 걷히며 열차 도착 → 문 열림 → 웨이 내림 → 문 닫힘 → 열차 떠남 */
    fun arrive() {
        val t = now()
        revealAt = t; mode = Mode.ALIGHT; since = t; bubble = null; pressed = null; cues = 0
        swapped = false                                   // 들어갈 때 연출이 화면 전환 순간 멈춰 남은 값 → 안 지우면 다음 입장이 바로 끝남
        wx = DOOR_X; wy = DOOR_Y
        boardOverride = WayStr.get(context, R.string.way_board_back)
        invalidate()
    }
    private var doorFromX = 0f; private var doorFromY = 0f
    private var tx = 0f; private var ty = 0f; private var tapAt = 0L       // 바닥 터치 목표·시각

    /** 웨이 한 마리: 몸통+표정(32도트)을 64단위로, 발 기준 아래 가운데에서 찌그러짐(sx, sy)·높이(h)·기울기(rot) 적용 */
    private fun body(c: Canvas, face: WaySprite.Face, ax: Float, ay: Float, sx: Float, sy: Float, h: Float = 0f, rot: Float = 0f) {
        val w = 64f * sx; val hh = 64f * sy
        c.save()
        if (rot != 0f) c.rotate(rot, ux(ax), uy(ay - h - hh))      // 들렸을 땐 머리 위(잡은 곳)를 축으로 흔들림
        WaySprite.drawDressed(c, context, face, cos, ux(ax - w / 2f), uy(ay - h - hh), w * s, hh * s, now())
        c.restore()
    }

    /** 통통 한 번(0..1): 눌림 → 늘어나며 뜸 → 착지 눌림. (sx, sy, 높이) */
    private fun hop(p: Float, height: Float): Triple<Float, Float, Float> = when {
        p < 0.2f -> { val k = p / 0.2f; Triple(1f + 0.16f * k, 1f - 0.16f * k, 0f) }
        p < 0.85f -> { val k = (p - 0.2f) / 0.65f; val st = 1f - k * 0.6f
            Triple(1f - 0.08f * st, 1f + 0.1f * st, sin(k * PI).toFloat() * height) }
        else -> { val k = (p - 0.85f) / 0.15f; Triple(1.12f - 0.12f * k, 0.88f + 0.12f * k, 0f) }
    }

    private fun drawWay(c: Canvas, t: Long) {
        val e = t - since
        val breath = sin(t / 1400f * 2 * PI).toFloat() * 0.03f              // 멈춰 있을 땐 살짝 숨쉬기
        when (mode) {
            Mode.IDLE -> body(c, if (t < talkUntil) talkFace else WaySprite.Face.NORMAL, wx, wy, 1f + breath, 1f - breath)
            Mode.WALK -> { step(e); val (sx, sy, h) = hop((e % HOP_MS) / HOP_MS.toFloat(), 14f); shadow(c, wx, wy, h); body(c, WaySprite.Face.SMILE, wx, wy, sx, sy, h); return }
            Mode.GOTO -> { step(e); val (sx, sy, h) = hop((e % HOP_MS) / HOP_MS.toFloat(), 18f); shadow(c, wx, wy, h); body(c, WaySprite.Face.EXCITED, wx, wy, sx, sy, h); return }
            Mode.PRESS -> body(c, WaySprite.Face.NORMAL, wx, wy, 1.04f, 0.96f)       // 꾹 누르는 동안 살짝 눌림
            Mode.REACT -> when {
                e < 120 -> body(c, WaySprite.Face.SURPRISED, wx, wy, 1.12f, 0.88f)    // 움찔
                e < 520 -> { val (sx, sy, h) = hop((e - 120) / 400f, 22f); shadow(c, wx, wy, h); body(c, talkFace, wx, wy, sx, sy, h); return }
                else -> body(c, talkFace, wx, wy, 1f + breath, 1f - breath)
            }
            Mode.HELD -> {
                val swing = sin(e / 1000f * 2 * PI * 3.5).toFloat() * 8f             // 대롱대롱
                body(c, if (e < 150) WaySprite.Face.SURPRISED else WaySprite.Face.FLUSTERED, fx, fy - 40f, 0.96f, 1.06f, 0f, swing)
                return
            }
            Mode.DROP -> {
                val k = (e / 120f).coerceIn(0f, 1f)
                body(c, WaySprite.Face.SURPRISED, wx, dropFrom + (wy - dropFrom) * k * k, 0.94f, 1.08f)
                return
            }
            Mode.LAND -> {
                val k = (e / 300f).coerceIn(0f, 1f)
                dust(c, k)
                body(c, WaySprite.Face.NORMAL, wx, wy, 1.2f - 0.2f * k, 0.8f + 0.2f * k)
            }
            Mode.ALIGHT -> {
                val k = e / 1000f
                when {
                    k < T_OPEN -> Unit                                              // 아직 열차 안 (문 칸에서 그림)
                    k < T_CLOSE -> boardWay(c, k, 0f, inside = false)               // 폴짝 뒷부분은 승강장 위
                    else -> {
                        val p = ((k - T_CLOSE) / 0.5f).coerceIn(0f, 1f)
                        val (sx, sy, h) = if (p < 1f) hop(p, 12f) else Triple(1f, 1f, 0f)
                        shadow(c, wx, wy, h); body(c, WaySprite.Face.SMILE, wx, wy, sx, sy, h)
                    }
                }
                return
            }
            Mode.DOOR -> {
                val k = e / 1000f
                if (k < T_OPEN) {                                                // 문 앞으로 통통 → 문 열릴 때까지 기다림
                    if (k < T_ARRIVE) { val (sx, sy, h) = hop((e % HOP_MS) / HOP_MS.toFloat(), 14f); shadow(c, wx, wy, h); body(c, WaySprite.Face.EXCITED, wx, wy, sx, sy, h) }
                    else { shadow(c, wx, wy, 0f); body(c, WaySprite.Face.EXCITED, wx, wy, 1f, 1f) }
                }
                else if (k < T_OPEN + 0.3f) boardWay(c, k, 0f, inside = false)      // 폴짝 앞부분은 승강장 위에서
                return
            }
        }
        shadow(c, wx, wy, 0f)
    }

    /** 바닥 그림자: 몸 바로 아래 붙여서(뜨지 않게), 높이 뜰수록 작고 옅게 */
    private fun shadow(c: Canvas, x: Float, y: Float, h: Float) {
        val k = (1f - h / 40f).coerceIn(0.5f, 1f)
        fill.color = SHADOW; fill.alpha = (0x66 * k).toInt()
        c.drawOval(ux(x - 22f * k), uy(y - 3f), ux(x + 22f * k), uy(y + 3f), fill)
        fill.alpha = 255
    }

    /** 착지 먼지: 양옆으로 도트 몇 개 */
    private fun dust(c: Canvas, k: Float) {
        if (k > 0.8f) return
        val d = 30f + 14f * k
        for (sgn in listOf(-1f, 1f)) { box(c, DUST, wx + sgn * d - 2f, wy - 6f - 4f * k, 4f, 4f); box(c, DUST, wx + sgn * (d + 6f), wy - 2f, 2f, 2f) }
    }

    private fun drawBubble(c: Canvas, msg: String) {
        text.textSize = 11f * s
        val w = text.measureText(msg) / s + 20f; val h = 26f
        val cx = wx.coerceIn(w / 2 + 4f, W - w / 2 - 4f)
        val x = cx - w / 2; val y = wy - 64f - h - 12f
        box(c, INK, x + 3f, y, w - 6f, h); box(c, INK, x, y + 3f, w, h - 6f)          // 모서리 깎은 테두리
        box(c, PAPER, x + 3f, y + 3f, w - 6f, h - 6f)
        box(c, PAPER_SHADE, x + 3f, y + h - 6f, w - 6f, 3f)
        box(c, INK, wx - 4f, y + h, 8f, 6f); box(c, PAPER, wx - 2f, y + h - 3f, 4f, 5f)  // 꼬리
        text.color = INK
        c.drawText(msg, ux(cx), uy(y + 17f), text)
    }

    /**
     * 바닥 터치 표시: 누른 순간 하늘색 도트 물결이 바닥 따라 납작하게 퍼지고(0.45초),
     * 웨이가 도착할 때까지 목표 자리에 작은 십자가 깜빡임
     */
    private fun tapMark(c: Canvas, t: Long) {
        val cell = 2f * s
        val cx = (ux(tx) / cell).toInt() * cell; val cy = (uy(ty) / cell).toInt() * cell
        val e = t - tapAt
        fill.color = CYAN_UI
        if (e < 450) {
            val k = e / 450f
            val r = 3f + 9f * k                                               // 반지름(칸): 3 → 12
            fill.alpha = (255 * (1f - k)).toInt()
            val ri = r.toInt() + 1
            for (j in -ri..ri) for (i in -ri..ri) {
                val x = i + 0.5f; val y = (j + 0.5f) * 2f                    // 바닥이라 세로를 반으로 눌린 타원
                val d = kotlin.math.sqrt(x * x + y * y)
                if (d in r - 1.5f..r) c.drawRect(cx + i * cell, cy + j * cell, cx + (i + 1) * cell, cy + (j + 1) * cell, fill)
            }
        }
        if (mode == Mode.GOTO && (t / 250) % 2 == 0L) {                       // 목표 십자 (+)
            fill.alpha = 230
            for ((i, j) in listOf(0 to 0, -1 to 0, 1 to 0, 0 to -1, 0 to 1)) c.drawRect(cx + i * cell, cy + j * cell, cx + (i + 1) * cell, cy + (j + 1) * cell, fill)
        }
        fill.alpha = 255
    }

    /**
     * 꾹 누르기 링: 웨이 머리 위 하늘색 도트 원(2단위 칸, 두께 2칸)이 12시부터 시계방향으로 차오름 (피그마 '들림1').
     * 칸은 원 중심 기준 좌우·상하 대칭으로 미리 계산 → 찌그러지지 않고, 차오르는 순서도 정확히 12시부터.
     */
    private val ringCells: List<Pair<Int, Int>> by lazy {
        val r = 12f
        val cells = mutableListOf<Triple<Int, Int, Double>>()
        for (j in -13 until 13) for (i in -13 until 13) {
            val x = i + 0.5f; val y = j + 0.5f
            val d = kotlin.math.sqrt(x * x + y * y)
            if (d in r - 2f..r) {
                var a = kotlin.math.atan2(x.toDouble(), -y.toDouble())       // 12시 = 0, 시계방향 +
                if (a < 0) a += 2 * PI
                cells += Triple(i, j, a)
            }
        }
        cells.sortedBy { it.third }.map { it.first to it.second }
    }

    private fun pressRing(c: Canvas, k: Float) {
        val cell = 2f * s                                                     // 2단위 = 정수 픽셀
        val cx = (ux(wx) / cell).toInt() * cell                               // 중심을 칸 격자에 맞춤
        val cy = (uy(wy - 64f - 34f) / cell).toInt() * cell
        val lit = (ringCells.size * k).toInt()
        fill.color = CYAN_UI
        ringCells.forEachIndexed { n, (i, j) ->
            fill.alpha = if (n < lit) 255 else 55                             // 아직 안 찬 칸은 흐리게
            c.drawRect(cx + i * cell, cy + j * cell, cx + (i + 1) * cell, cy + (j + 1) * cell, fill)
        }
        fill.alpha = 255
    }

    // ---------- 전광판 (LED 3단위 간격, 2×2 점) ----------
    private var ledBits: Array<BooleanArray>? = null
    private fun ledFor(msg: String): Array<BooleanArray> {
        // 갈무리로 크게 그린 뒤 실제 글자가 있는 줄만 잘라 12줄 안에 세로 가운데로
        val p = Paint().apply { typeface = galmuri; textSize = 12f; isAntiAlias = false; color = 0xFFFFFFFF.toInt() }
        val w = p.measureText(msg).toInt().coerceAtLeast(1) + 2
        val b = Bitmap.createBitmap(w, 24, Bitmap.Config.ARGB_8888)
        Canvas(b).drawText(msg, 1f, 18f, p)
        val on = Array(24) { y -> BooleanArray(w) { x -> (b.getPixel(x, y) ushr 24) > 128 } }
        val rows = on.indices.filter { y -> on[y].any { it } }
        if (rows.isEmpty()) return Array(ROWS) { BooleanArray(w) }
        val top = rows.first(); val hgt = rows.last() - top + 1
        val pad = ((ROWS - hgt) / 2).coerceAtLeast(0)
        return Array(ROWS) { r -> on.getOrNull(top + r - pad)?.takeIf { r - pad in 0 until hgt } ?: BooleanArray(w) }
    }

    /** 전광판: 문구가 오른쪽에서 들어와 흐름(20도트/초), 문구 사이 간격 두고 반복 */
    private fun drawBoard(c: Canvas, t: Long) {
        img(c, boardFrame, 72f, 48f)
        img(c, ledOff, LED_X, 54f)
        val bits = ledBits ?: ledFor(boardOverride ?: board ?: WayStr.get(context, R.string.way_room_title)).also { ledBits = it }
        val len = bits[0].size + GAP
        val shift = ((t * 20 / 1000) % len).toInt()
        fill.color = LED
        for (col in 0 until COLS) {
            val bx = (col + shift - COLS).mod(len)                             // 처음엔 오른쪽 끝에서 들어옴
            if (bx >= bits[0].size) continue
            for (row in 0 until ROWS) if (bits[row][bx]) {
                val x = LED_X + col * 3; val y = 54f + row * 3
                c.drawRect(ux(x), uy(y), ux(x + 2f), uy(y + 2f), fill)
            }
        }
    }

    private fun drawButton(c: Canvas, h: Hit) {
        val down = if (pressed == h.btn) 2f else 0f
        val b = when (h.kind) { 0 -> btnIcon; 1 -> btnDock; else -> btnMain }
        img(c, b, h.r.left, h.r.top + down)
        val ic = icons.getValue(h.btn)
        if (h.kind == 1) {                                                     // 아래 작은 버튼 아이콘은 하늘색
            dst.set(ux(h.icon.left).toInt(), uy(h.icon.top + down).toInt(), ux(h.icon.left + ic.width).toInt(), uy(h.icon.top + down + ic.height).toInt())
            c.drawBitmap(ic, null, dst, tint)
        } else img(c, ic, h.icon.left, h.icon.top + down)
        if (h.btn == Btn.TROPHY && WayAchievements.claimable()) {               // 받을 보상 있음: 빨간 점
            box(c, INK_DOT, h.r.right - 20f, h.r.top + 4f + down, 16f, 16f); box(c, RED, h.r.right - 16f, h.r.top + 8f + down, 8f, 8f)
        }
        if (h.kind > 0) {
            val i = DOCK.indexOf(h.btn)
            labels.getOrNull(i)?.let {
                text.textSize = 11f * s; text.color = if (h.kind == 2) 0xFFFFFFFF.toInt() else LABEL
                c.drawText(it, ux(h.r.centerX()), uy(h.label + down), text)
            }
        }
    }

    // ---------- 미니게임 입장 연출 ----------
    /** 가운데 문 칸(144~272 × 156~304) 안: 선로 → 열차 안 → (탄 웨이) → 열차 문 → 열차 → 스크린도어(유리) */
    private fun drawCenterDoor(c: Canvas, t: Long) {
        val k = if (mode == Mode.DOOR || mode == Mode.ALIGHT) (t - since) / 1000f else -1f
        val dx = when {                                                        // 열차 위치 (0 = 문 맞춰 정차)
            k < 0f -> OFF
            k < T_ARRIVE -> { val q = k / T_ARRIVE; 640f * (1 - q) * (1 - q) }
            k < T_DEPART -> 0f
            k < T_DEPART + 0.6f -> { val q = (k - T_DEPART) / 0.6f; -760f * q * q }
            else -> OFF
        }
        val open = when {                                                      // 문 열림 0..1 (스크린도어·열차 문 같이)
            k < T_ARRIVE -> 0f
            k < T_OPEN -> ease((k - T_ARRIVE) / (T_OPEN - T_ARRIVE))
            k < T_CLOSE -> 1f
            k < T_DEPART -> 1f - ease((k - T_CLOSE) / (T_DEPART - T_CLOSE))
            else -> 0f
        }
        c.save(); c.clipRect(ux(144f), uy(156f), ux(272f), uy(304f))
        if (dx != OFF) {
            img(c, trainInside, 146f + dx, 94f, 124f, 272f)
            if (mode == Mode.ALIGHT) {                                                     // 내릴 때: 열차 안에 타고 옴 → 폴짝 앞부분은 열차 안
                if (k < T_OPEN) body(c, WaySprite.Face.SMILE, DOOR_X + dx, DOOR_Y - 36f, 0.75f, 0.75f)
                else if (k < T_CLOSE) boardWay(c, k, dx, inside = true)
            } else if (k in T_OPEN..T_DEPART + 0.6f) boardWay(c, k, dx, inside = true)  // 폴짝 후반부터는 열차 안(문 뒤)
            img(c, trainDoorL, 146f - 62f * open + dx, 94f, 62f, 272f)
            img(c, trainDoorR, 208f + 62f * open + dx, 94f, 62f, 272f)
            img(c, train, -196f + dx, 80f, 800f, 298f)
        }
        // 스크린도어: 유리라 뒤 열차가 비쳐 보임
        dst.set(ux(144f - 64f * open).toInt(), uy(156f).toInt(), ux(208f - 64f * open).toInt(), uy(304f).toInt()); c.drawBitmap(doorLt, null, dst, glass)
        dst.set(ux(208f + 64f * open).toInt(), uy(156f).toInt(), ux(272f + 64f * open).toInt(), uy(304f).toInt()); c.drawBitmap(doorRt, null, dst, glass)
        c.restore()
    }
    private fun ease(k: Float) = 1f - (1f - k) * (1f - k)

    /** 열차 안으로 폴짝 (안쪽으로 갈수록 작게). 앞 절반은 승강장 위, 뒤 절반은 문 칸 안에서 그림 */
    private fun boardWay(c: Canvas, k: Float, dx: Float, inside: Boolean) {
        val q0 = ((k - T_OPEN) / (T_CLOSE - T_OPEN)).coerceIn(0f, 1f)
        val q = if (mode == Mode.ALIGHT) 1f - q0 else q0                           // 내릴 땐 거꾸로(안 → 밖)
        if (inside == (q < 0.5f)) return
        val sc = 1f - 0.25f * q
        body(c, WaySprite.Face.EXCITED, DOOR_X + dx, DOOR_Y - 36f * q, sc, sc, sin(q * PI).toFloat() * 26f)
    }

    /** 32단위 블록으로 화면 덮기(cover=true면 cov만큼 덮는 중, false면 cov만큼 남은 채 걷히는 중) */
    private var blockOrder = IntArray(0)
    private fun blocks(c: Canvas, cov: Float, cover: Boolean) {
        val b = 32f * s
        val cols = (width / b).toInt() + 1; val rows = (height / b).toInt() + 1
        if (blockOrder.size != cols * rows) blockOrder = (0 until cols * rows).shuffled().toIntArray()
        val n = blockOrder.size
        val shown = (cov.coerceIn(0f, 1f) * n).toInt()
        fill.color = BOTTOM
        for (i in 0 until shown) {
            val id = if (cover) blockOrder[i] else blockOrder[n - 1 - i]
            val x = (id % cols) * b; val y = (id / cols) * b
            c.drawRect(x, y, x + b, y + b, fill)
        }
    }

    private fun enterGame() {
        if (mode == Mode.DOOR || mode == Mode.ALIGHT || mode == Mode.HELD) return
        mode = Mode.DOOR; since = now(); bubble = null; cues = 0; swapped = false
        doorFromX = wx; doorFromY = wy
        boardOverride = WayStr.get(context, R.string.way_board_game)
    }

    // ---------- 터치 ----------
    private fun hitWay(x: Float, y: Float) = x in wx - 40f..wx + 40f && y in wy - 72f..wy + 8f
    private fun clampX(x: Float) = x.coerceIn(FX0, FX1)
    private fun clampY(y: Float) = y.coerceIn(FY0, FY1)

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = toUx(e.x); val y = toUy(e.y)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (mode == Mode.DOOR || mode == Mode.ALIGHT || exitAt > 0L) return true
                pressed = hits.firstOrNull { it.r.contains(x, y) }?.btn
                if (pressed == null && hitWay(x, y)) { mode = Mode.PRESS; since = now(); fx = x; fy = y }
            }
            MotionEvent.ACTION_MOVE -> when (mode) {
                Mode.HELD -> { fx = x; fy = y }
                Mode.PRESS -> if (hypot(x - fx, y - fy) > 12f) idle(now())      // 움직이면 꾹 누르기 취소
                else -> if (pressed != null && hits.first { it.btn == pressed }.r.contains(x, y).not()) pressed = null
            }
            MotionEvent.ACTION_UP -> {
                when (mode) {
                    Mode.HELD -> {                                   // 놓기: 바닥 안 가장 가까운 곳으로 떨어짐
                        dropFrom = fy - 40f; wx = clampX(fx); wy = clampY(fy); fx = wx
                        mode = Mode.DROP; since = now()
                    }
                    Mode.PRESS -> react()                            // 짧게 누름 = 터치 반응
                    else -> {
                        pressed?.let { b ->
                            when (b) {
                                Btn.GAME -> enterGame()
                                Btn.EXIT -> if (exitAt == 0L) { exitAt = now(); WayAudio.play(WayAudio.Sfx.BACK); WayAudio.play(WayAudio.Sfx.BLOCK, .6f) }   // 픽셀로 덮은 뒤 나감
                                else -> { WayAudio.play(WayAudio.Sfx.TAP); onButton?.invoke(b) }
                            }
                        }
                        when {
                            pressed != null -> Unit
                            door.contains(x, y) -> enterGame()
                            y in FLOOR_TOP..FLOOR_BOTTOM && mode in listOf(Mode.IDLE, Mode.WALK, Mode.GOTO, Mode.REACT) -> goTo(x, y)
                        }
                        performClick()
                    }
                }
                pressed = null
            }
            MotionEvent.ACTION_CANCEL -> { pressed = null; if (mode == Mode.PRESS) idle(now()); if (mode == Mode.HELD) { mode = Mode.DROP; since = now(); dropFrom = fy - 40f; fx = wx } }
        }
        return true
    }
    override fun performClick(): Boolean = super.performClick()

    /** 바닥 터치: 그 자리(바닥 안으로)까지 폴짝폴짝 */
    private fun goTo(x: Float, y: Float) {
        tx = clampX(x); ty = clampY(y); tapAt = now()
        if (mode != Mode.GOTO) { mode = Mode.GOTO; since = tapAt }
        if (bubble != null && mode != Mode.REACT) bubble = null
    }

    private fun react() {
        mode = Mode.REACT; since = now(); nextTalk = since + 6000
        WayAudio.play(WayAudio.Sfx.BOING)
        if (lines.isNotEmpty()) { val (f, msg) = pick(); talkFace = f; bubble = msg }
        else { talkFace = WaySprite.Face.EXCITED; bubble = null }
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) { last = 0L; postInvalidateOnAnimation() }
    }

    private companion object {
        const val W = 412f; const val H = 917f
        const val FX0 = 52f; const val FX1 = 360f; const val FY0 = 380f; const val FY1 = 792f   // 웨이가 다닐 수 있는 바닥 (발 기준)
        const val SPEED = 36f                     // 단위/초 (혼자 다닐 때)
        const val SPEED_GO = 90f                  // 터치한 곳으로 갈 때
        const val FLOOR_TOP = 330f; const val FLOOR_BOTTOM = 800f            // 이 높이 사이를 누르면 '바닥 터치'
        const val PRESS_MS = 600L                 // 꾹 누르기 (0.4초는 너무 빨라 0.6초로)
        const val HOP_MS = 420L                   // 통통 한 번
        const val COLS = 82; const val ROWS = 13; const val GAP = 24
        const val LED_X = 83f                     // 전광판 안쪽(76~336) 가운데에 점 판(246) → 양옆 여백 같게
        const val PANEL = 0xFF3A3F55.toInt(); const val RED = 0xFFC8463C.toInt(); const val INK_DOT = 0xFF0D0F2E.toInt()           // 전광판 점 칸 수, 문구 사이 간격
        const val DOOR_X = 208f; const val DOOR_Y = 336f
        // 미니게임 입장(초): 열차 도착 → 문 열림 → 탑승 → 문 닫힘 → 출발 → 픽셀 전환
        const val T_ARRIVE = 0.9f; const val T_OPEN = 1.3f; const val T_CLOSE = 1.9f; const val T_DEPART = 2.3f
        const val T_BLOCKS = 2.7f; const val T_SWAP = 2.95f; const val T_DOOR_END = 3.2f
        const val OFF = 99999f
        const val EXIT_MS = 350L
        val PLAIN = setOf(WayThemes.BASE, "bg_clean")
        const val TOP = 0xFF13152A.toInt(); const val BOTTOM = 0xFF0E1020.toInt()
        const val CYAN = 0xFF4FE3F0.toInt(); const val GREEN = 0xFF3FD07A.toInt()
        const val SHADOW = 0x66000000; const val LED = 0xFFFF8A1E.toInt()
        const val INK = 0xFF0D0F2E.toInt(); const val PAPER = 0xFFF4EEFF.toInt(); const val PAPER_SHADE = 0xFF8988A7.toInt()
        const val LABEL = 0xFFC8CDE1.toInt(); const val CYAN_UI = 0xFF5CF2FF.toInt(); const val DUST = 0xFF6B7090.toInt()
    }
}

/** 매 프레임 새로 만들지 않게 미리 만들어 둔 목록 */
private val BOLTS = floatArrayOf(64f, 200f, 336f)
private val DOCK = listOf(WayRoomView.Btn.SHOP, WayRoomView.Btn.CLOSET, WayRoomView.Btn.GAME, WayRoomView.Btn.TROPHY, WayRoomView.Btn.EXIT)
