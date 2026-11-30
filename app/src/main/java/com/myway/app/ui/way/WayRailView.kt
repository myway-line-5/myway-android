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
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/**
 * 미니게임 · 선로 잇기 (젠레스 존 제로 퍼즐 느낌).
 * - 타일을 누르면 시계 방향 90° 회전 (바위는 안 돎) → 출발 포트부터 이어진 타일만 은색 + 하늘색 전류
 * - 도착 포트까지 이으면: 경로 순서대로 반짝 → 도착 램프 빨강→초록 → 웨이가 선로를 달림 → CLEAR! · 점수 카운트업
 * - 단계가 오를수록 판이 커지고(4×5 → 5×6 → 6×7 → 최대 6×8) 모양이 다양해짐(ㄱ·T·+·ㄷ·구멍·계단·H·S). 빈 칸은 벽판
 * - 단계 점수 = 1000 − 회전×10 − 초×5 (최소 100), SCORE는 누적
 * 좌표: 위쪽 UI는 피그마 단위(412×917, 방과 같은 배율), 판은 도트 1칸 = p 픽셀(정수)
 */
class WayRailView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    var onExit: (() -> Unit)? = null

    // ---------- 에셋 ----------
    private val opts = BitmapFactory.Options().apply { inScaled = false }
    private fun bmp(id: Int): Bitmap = BitmapFactory.decodeResource(resources, id, opts)
    private val atlas = bmp(R.drawable.rail_atlas)        // 피그마 '게임 컴포넌트'를 도트 1칸=1px로
    private val ui = bmp(R.drawable.rail_ui)              // 뒤로 · 처음부터 버튼 (단위 해상도)
    private val ledFrame = bmp(R.drawable.room_board)
    private val px = WaySprite.pixelPaint
    private val fill = Paint()
    private val flash = Paint().apply { color = 0xFFFFFFFF.toInt() }

    /** 아틀라스 칸: 피그마 컴포넌트 좌표(단위) → 도트 */
    private fun a(x: Int, y: Int, w: Int, h: Int) = Rect(x / 4, y / 4, (x + w) / 4, (y + h) / 4)
    private val straight = arrayOf(a(20, 20, 64, 64), a(172, 20, 64, 64))                         // ─ │ 녹슴
    private val straightOn = arrayOf(a(96, 20, 64, 64), a(248, 20, 64, 64))                       // ─ │ 연결
    private val corner = arrayOf(a(324, 20, 64, 64), a(476, 20, 64, 64), a(96, 96, 64, 64), a(248, 96, 64, 64))     // ┐ ┘ └ ┌
    private val cornerOn = arrayOf(a(400, 20, 64, 64), a(20, 96, 64, 64), a(172, 96, 64, 64), a(324, 96, 64, 64))
    private val rock = a(400, 96, 64, 64)
    // 테두리: 방향 = 위·오른쪽·아래·왼쪽 (N E S W)
    private val wall = arrayOf(a(612, 20, 64, 32), a(612, 64, 32, 64), a(832, 64, 64, 32), a(808, 140, 32, 64))
    private val portStart = arrayOf(a(688, 20, 64, 32), a(656, 64, 32, 64), a(908, 64, 64, 32), a(852, 140, 32, 64))
    private val portWait = arrayOf(a(764, 20, 64, 32), a(700, 64, 32, 64), a(612, 140, 64, 32), a(896, 140, 32, 64))
    private val portOn = arrayOf(a(840, 20, 64, 32), a(744, 64, 32, 64), a(688, 140, 64, 32), a(940, 140, 32, 64))
    private val cornerWall = arrayOf(a(916, 20, 32, 32), a(788, 64, 32, 32), a(764, 140, 32, 32), a(612, 216, 32, 32))  // ┌ ┐ ┘ └ 자리
    private val markStart = a(1032, 0, 32, 32)
    private val markEnd = a(1032, 44, 32, 32)

    private val ledPaint = Paint().apply {
        typeface = ResourcesCompat.getFont(ctx, R.font.pressstart2p_regular) ?: Typeface.MONOSPACE
        color = LED; isAntiAlias = true
    }
    private val hintPaint = Paint().apply {      // 방 버튼 이름과 같은 도트 글꼴 (Galmuri11 · 11단위 · 안티앨리어싱 끔)
        typeface = ResourcesCompat.getFont(ctx, R.font.galmuri11) ?: Typeface.DEFAULT; isAntiAlias = false; textAlign = Paint.Align.CENTER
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
        ledPaint.textSize = 12 * s; hintPaint.textSize = 11 * s
        layoutBoard()
    }

    // ---------- 판 ----------
    private var cols = 4; private var rows = 5
    private var mask = Array(rows) { BooleanArray(cols) { true } }
    private var kind = Array(rows) { IntArray(cols) }     // 0 빈칸(벽) · 1 직선 · 2 곡선 · 3 바위
    private var rot = Array(rows) { IntArray(cols) }
    private var anim = Array(rows) { LongArray(cols) }    // 회전 시작 시각
    private var sSide = W; private var sIdx = 0; private var eSide = E; private var eIdx = 0
    private var solution = 0                              // 정답 경로 길이 (연결 x / N)
    private var chain: List<Int> = emptyList()            // 출발부터 지금 이어진 칸
    private var solved = false

    private var p = 4; private var bx = 0; private var by = 0   // 도트 1칸 픽셀 · 판 왼쪽 위(픽셀)
    private fun layoutBoard() {
        val wa = cols * 16 + 16; val ha = rows * 16 + 16
        p = minOf((4 * s).toInt(), (396 * s / wa).toInt(), (472 * s / ha).toInt()).coerceAtLeast(1)
        bx = (ux(206f) - wa * p / 2f).toInt(); by = (uy(392f) - ha * p / 2f).toInt()
    }
    private fun cx(c: Int) = bx + (8 + 16 * c) * p
    private fun cy(r: Int) = by + (8 + 16 * r) * p

    // ---------- 진행 ----------
    private var stage = 1; private var total = 0
    private var rotations = 0; private var startMs = 0L
    private var clearAt = 0L; private var stageScore = 0
    private var running = false
    private var cos = WayCostumes.equipped()       // 웨이가 입은 코스튬 (판 위에서도)

    /** 미니게임 시작 (방에서 픽셀 전환 직후) */
    fun start() {
        stage = 1; total = 0; exited = false; cos = WayCostumes.equipped(); askAt = 0L
        best0Stage = WayStore.maxStage(); best0Score = WayStore.best(0)
        newStage()
        fx = FX_IN; fxAt = now()
        invalidate()
    }

    /** 뒤로(버튼·시스템 뒤로가기): 그만할지 먼저 물어봄 (물어보는 중에 또 누르면 계속하기) */
    fun exit() {
        if (fx == FX_OUT) return
        if (askAt > 0L) { stay(); return }
        askAt = now(); pressed = 0; invalidate()
    }
    private fun stay() { startMs += now() - askAt; askAt = 0L; invalidate() }      // 물어본 시간은 기록 시간에서 뺌
    private fun quit() { askAt = 0L; fx = FX_OUT; fxAt = now(); WayAudio.play(WayAudio.Sfx.BLOCK); invalidate() }

    // ---------- 최고 기록 · 그만하기 팝업 ----------
    private var best0Stage = 0; private var best0Score = 0          // 이번 판 시작 전 기록 (넘으면 NEW)
    private var askAt = 0L
    private val boldPaint = Paint().apply {
        typeface = ResourcesCompat.getFont(ctx, R.font.galmuri11_bold) ?: Typeface.DEFAULT_BOLD; isAntiAlias = false
    }
    private fun say(c: Canvas, s0: String, x: Float, cy: Float, size: Float, color: Int, align: Paint.Align, bold: Boolean) {
        val pt = if (bold) boldPaint else hintPaint
        val oldSize = pt.textSize; val oldAlign = pt.textAlign; val oldColor = pt.color
        pt.textSize = size * s; pt.textAlign = align; pt.color = color
        val fm = pt.fontMetrics
        c.drawText(s0, ux(x), uy(cy) - (fm.ascent + fm.descent) / 2f, pt)
        pt.textSize = oldSize; pt.textAlign = oldAlign; pt.color = oldColor
    }
    private fun newTag(c: Canvas, x: Float, cy: Float) {
        if ((now() / 400) % 2 == 1L) return                                   // 깜빡: 눈에 띄게(Von Restorff)
        val a = ledPaint.textAlign; val z = ledPaint.textSize
        ledPaint.textAlign = Paint.Align.LEFT; ledPaint.textSize = 8 * s
        c.drawText("NEW", ux(x), uy(cy + 4f), ledPaint)
        ledPaint.textAlign = a; ledPaint.textSize = z
    }

    /** 전광판 아래: 최고 단계 · 최고 점수 */
    private fun drawRecord(c: Canvas) {
        pixelPlate(c, 8f, 112f, 396f, 36f, PLATE_EDGE, INK)
        val st = WayStore.maxStage(); val sc = WayStore.best(0)
        val sl = WayStr.get(context, R.string.way_rail_best_stage)
        say(c, sl, 24f, 130f, 11f, HINT, Paint.Align.LEFT, false)
        val z = hintPaint.textSize; hintPaint.textSize = 11 * s; val vx = 24f + hintPaint.measureText(sl) / s + 8f; hintPaint.textSize = z
        val sv = context.getString(R.string.way_rail_stage_v, st)
        say(c, sv, vx, 130f, 12f, LABEL, Paint.Align.LEFT, true)
        boldPaint.textSize = 12 * s
        if (st > best0Stage && st > 0) newTag(c, vx + boldPaint.measureText(sv) / s + 6f, 130f)
        val scv = context.getString(R.string.way_rail_score_v, "%,d".format(sc))
        val newScore = sc > best0Score && sc > 0
        say(c, scv, if (newScore) 356f else 388f, 130f, 12f, LABEL, Paint.Align.RIGHT, true)
        if (newScore) newTag(c, 362f, 130f)
        val lx = (if (newScore) 356f else 388f) - boldPaint.measureText(scv) / s - 8f
        say(c, WayStr.get(context, R.string.way_rail_best_score), lx, 130f, 11f, HINT, Paint.Align.RIGHT, false)
    }

    /** 그만할까요? — 계속하기(눈에 띄는 하늘색) · 그만하기 */
    private fun drawAsk(c: Canvas, t: Long) {
        val q = ((t - askAt) / 200f).coerceIn(0f, 1f)
        fill.color = OVERLAY; fill.alpha = (191 * q).toInt(); c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill); fill.alpha = 255
        val sc = 0.9f + 0.1f * ease(q)
        c.save(); c.scale(sc, sc, ux(206f), uy(430f))
        pixelPlate(c, 40f, 320f, 332f, 220f, INK, PLATE_EDGE)
        pixelPlate(c, 48f, 328f, 316f, 204f, PLATE_EDGE, PANEL)
        say(c, WayStr.get(context, R.string.way_rail_quit_title), 206f, 368f, 18f, 0xFFFFFFFF.toInt(), Paint.Align.CENTER, true)
        say(c, WayStr.get(context, R.string.way_rail_quit_desc), 206f, 398f, 12f, HINT, Paint.Align.CENTER, false)
        val a = ledPaint.textAlign; ledPaint.textAlign = Paint.Align.CENTER
        c.drawText("STAGE $stage  SCORE:$total", ux(206f), uy(432f), ledPaint); ledPaint.textAlign = a
        // 그만하기(왼쪽, 수수하게) · 계속하기(오른쪽, 하늘색)
        val dq = if (pressed == BTN_QUIT) 4f else 0f; val ds = if (pressed == BTN_STAY) 4f else 0f
        if (dq == 0f) pixelPlate(c, 64f, 460f, 136f, 52f, INK, INK)
        pixelPlate(c, 64f, 456f + dq, 136f, 52f, INK, PLATE_EDGE)
        say(c, WayStr.get(context, R.string.way_rail_quit), 132f, 482f + dq, 14f, LABEL, Paint.Align.CENTER, true)
        if (ds == 0f) pixelPlate(c, 212f, 460f, 136f, 52f, CYAN_SHADE, CYAN_SHADE)
        pixelPlate(c, 212f, 456f + ds, 136f, 52f, CYAN_UI, CYAN_UI)
        say(c, WayStr.get(context, R.string.way_rail_stay), 280f, 482f + ds, 14f, INK, Paint.Align.CENTER, true)
        c.restore()
    }

    private fun newStage() {
        val lv = LEVELS[minOf(stage, LEVELS.size) - 1]
        cols = lv.cols; rows = lv.rows
        generate()
        anim = Array(rows) { LongArray(cols) }
        rotations = 0; clearAt = 0L; solved = false; running = false; cueBits = 0
        initRot = Array(rows) { rot[it].copyOf() }
        chain = trace().first
        placeMarks()
        layoutBoard()
    }

    // ---------- 퍼즐 만들기 ----------
    private fun generate() {
        repeat(40) {
            mask = shape()
            val ports = portCandidates()
            if (ports.size < 2) return@repeat
            val hi = pathMax()
            val st = ports.random(); val en = ports.filter { it != st }.shuffled()
                .firstOrNull { val (a1, b1) = cell(st.first, st.second); val (a2, b2) = cell(it.first, it.second)
                    val md = abs(a1 - a2) + abs(b1 - b2); md >= (cols + rows) / 3 && md + 1 <= hi } ?: return@repeat
            sSide = st.first; sIdx = st.second; eSide = en.first; eIdx = en.second
            val path = findPath() ?: return@repeat
            fillTiles(path)
            return
        }
        // 만약을 위한 기본판: 직사각형 · 왼쪽→오른쪽 일직선
        mask = Array(rows) { BooleanArray(cols) { true } }
        sSide = W; sIdx = rows / 2; eSide = E; eIdx = rows / 2
        fillTiles((0 until cols).map { (rows / 2) * cols + it })
    }

    /** 판 모양: 단계가 오를수록 고를 수 있는 모양이 늘어남. 좌우·상하 뒤집기 랜덤 */
    private fun shape(): Array<BooleanArray> {
        val pool = LEVELS[minOf(stage, LEVELS.size) - 1].shapes
        val C = cols; val R = rows
        repeat(20) {
            val m = Array(R) { BooleanArray(C) { true } }
            fun void(r0: Int, r1: Int, c0: Int, c1: Int) { for (r in r0 until r1) for (c in c0 until c1) m[r][c] = false }
            when (pool.random()) {
                1 -> { m[0][0] = false; m[0][C - 1] = false; m[R - 1][0] = false; m[R - 1][C - 1] = false }  // 모서리 깎기
                2 -> void(0, R / 2, C - C / 2, C)                                                     // ㄱ / L
                3 -> { void(R - R / 2, R, 0, C / 3); void(R - R / 2, R, C - C / 3, C) }               // T
                4 -> { val a = C / 3; val b = R / 3                                                    // +
                    void(0, b, 0, a); void(0, b, C - a, C); void(R - b, R, 0, a); void(R - b, R, C - a, C) }
                5 -> void(0, R / 2, C / 3, C - C / 3)                                                // ㄷ / U
                6 -> void(R / 3, R - R / 3, C / 3, C - C / 3)                                        // 가운데 구멍
                7 -> { val k = minOf(C, R) / 2 + 1                                                    // 계단
                    for (r in 0 until R) for (c in 0 until C) if (r + (C - 1 - c) < k) m[r][c] = false }
                8 -> { void(0, R / 3, C / 3, C - C / 3); void(R - R / 3, R, C / 3, C - C / 3) }        // H
                9 -> { void(0, R / 3, C / 2, C); void(R - R / 3, R, 0, C / 2) }                       // S
            }
            if (Random.nextBoolean()) m.forEach { it.reverse() }
            if (Random.nextBoolean()) m.reverse()
            val n = m.sumOf { row -> row.count { it } }
            if (n >= C * R * 0.6 && connected(m, n)) return m
        }
        return Array(R) { BooleanArray(C) { true } }
    }

    private fun connected(m: Array<BooleanArray>, n: Int): Boolean {
        val start = (0 until rows * cols).firstOrNull { m[it / cols][it % cols] } ?: return false
        val seen = BooleanArray(rows * cols); val q = ArrayDeque(listOf(start)); seen[start] = true; var cnt = 0
        while (q.isNotEmpty()) {
            val id = q.removeFirst(); cnt++
            for (d in 0..3) {
                val r = id / cols + DR[d]; val c = id % cols + DC[d]
                if (r in 0 until rows && c in 0 until cols && m[r][c] && !seen[r * cols + c]) { seen[r * cols + c] = true; q.add(r * cols + c) }
            }
        }
        return cnt == n
    }

    /** 포트 자리: 바깥 테두리에서 바로 안쪽 칸이 판인 곳 (side, index) */
    private fun portCandidates(): List<Pair<Int, Int>> = buildList {
        for (c in 0 until cols) { if (mask[0][c]) add(N to c); if (mask[rows - 1][c]) add(S to c) }
        for (r in 0 until rows) { if (mask[r][cols - 1]) add(E to r); if (mask[r][0]) add(W to r) }
    }
    private fun cell(side: Int, idx: Int) = when (side) { N -> 0 to idx; S -> rows - 1 to idx; E -> idx to cols - 1; else -> idx to 0 }

    /** 정답 경로 길이: 단계마다 1칸씩 완만하게 (1단계 6~8칸 … 12단계부터 17~19칸 고정) */
    private fun pathMin() = 5 + minOf(stage, LEVELS.size)
    private fun pathMax() = pathMin() + 2

    /** 출발→도착 경로: 길이가 [pathMin, pathMax] 안에 드는 길을 랜덤 깊이우선으로 (넘칠 길은 미리 가지치기) */
    private fun findPath(): List<Int>? {
        val (r0, c0) = cell(sSide, sIdx); val (r1, c1) = cell(eSide, eIdx)
        val from = r0 * cols + c0; val to = r1 * cols + c1
        if (from == to) return null
        val lo = pathMin(); val hi = pathMax()
        val seen = BooleanArray(rows * cols); val cur = ArrayList<Int>()
        var best: List<Int>? = null; var bestMiss = Int.MAX_VALUE; var steps = 0
        fun dfs(id: Int): Boolean {
            if (++steps > 30000) return true
            seen[id] = true; cur += id
            if (id == to) {
                val miss = maxOf(lo - cur.size, cur.size - hi, 0)
                if (miss < bestMiss) { bestMiss = miss; best = cur.toList() }
                seen[id] = false; cur.removeAt(cur.lastIndex); return miss == 0
            }
            if (cur.size + abs(id / cols - r1) + abs(id % cols - c1) > hi) {
                seen[id] = false; cur.removeAt(cur.lastIndex); return false
            }
            for (d in (0..3).shuffled()) {
                val r = id / cols + DR[d]; val c = id % cols + DC[d]
                if (r in 0 until rows && c in 0 until cols && mask[r][c] && !seen[r * cols + c] && dfs(r * cols + c)) {
                    seen[id] = false; cur.removeAt(cur.lastIndex); return true
                }
            }
            seen[id] = false; cur.removeAt(cur.lastIndex); return false
        }
        dfs(from)
        return best
    }

    /** 경로 칸은 맞는 모양으로, 나머지는 직선·곡선·바위 랜덤 → 전부 돌려서 섞기 */
    private fun fillTiles(path: List<Int>) {
        kind = Array(rows) { IntArray(cols) }; rot = Array(rows) { IntArray(cols) }
        val answer = HashMap<Int, Int>()
        path.forEachIndexed { i, id ->
            val inSide = if (i == 0) sSide else dirTo(id, path[i - 1])
            val outSide = if (i == path.lastIndex) eSide else dirTo(id, path[i + 1])
            val r = id / cols; val c = id % cols
            if ((inSide + 2) % 4 == outSide) { kind[r][c] = 1; rot[r][c] = if (inSide % 2 == 1) 0 else 1 }
            else { kind[r][c] = 2; rot[r][c] = (0..3).first { opens(2, it) == bit(inSide) or bit(outSide) } }
            answer[id] = rot[r][c]
        }
        val rockP = LEVELS[minOf(stage, LEVELS.size) - 1].rocks
        for (r in 0 until rows) for (c in 0 until cols) if (mask[r][c] && (r * cols + c) !in answer)
            kind[r][c] = when { Random.nextFloat() < rockP -> 3; Random.nextFloat() < 0.45f -> 1; else -> 2 }
        solution = path.size
        shuffleTiles(answer)
    }
    private var answerRot: Map<Int, Int> = emptyMap()
    private fun shuffleTiles(answer: Map<Int, Int> = answerRot) {
        answerRot = answer
        repeat(30) {
            for (r in 0 until rows) for (c in 0 until cols) if (kind[r][c] == 1 || kind[r][c] == 2) rot[r][c] = Random.nextInt(4)
            val wrong = answer.count { (id, a) -> val r = id / cols; val c = id % cols
                if (kind[r][c] == 1) rot[r][c] % 2 != a % 2 else rot[r][c] != a }
            if (!trace().second && wrong * 2 >= answer.size) return
        }
    }

    /** 오른쪽 위 버튼: 이번 단계 처음 상태로 (회전 수·시간도 처음부터) */
    private var initRot = emptyArray<IntArray>()
    private fun reset() {
        rot = Array(rows) { initRot[it].copyOf() }
        anim = Array(rows) { LongArray(cols) }
        rotations = 0; startMs = now(); chain = trace().first
    }

    private fun dirTo(from: Int, to: Int): Int {
        val dr = to / cols - from / cols; val dc = to % cols - from % cols
        return when { dr < 0 -> N; dc > 0 -> E; dr > 0 -> S; else -> W }
    }
    private fun opens(k: Int, r: Int) = when (k) {
        1 -> bit((1 + r) % 4) or bit((3 + r) % 4)      // ─ │
        2 -> bit((3 + r) % 4) or bit((2 + r) % 4)      // ┐ ┘ └ ┌
        else -> 0
    }
    private fun bit(d: Int) = 1 shl d

    private var headR = 0; private var headC = 0; private var headSide = 0

    /** 출발 포트에서 선로를 따라감 → (이어진 칸들, 도착까지 이어졌나) */
    private fun trace(): Pair<List<Int>, Boolean> {
        val out = ArrayList<Int>()
        var (r, c) = cell(sSide, sIdx); var enter = sSide
        val (er, ec) = cell(eSide, eIdx)
        while (true) {
            headR = r; headC = c; headSide = enter                // 다음에 이어야 할 자리
            if (r !in 0 until rows || c !in 0 until cols || !mask[r][c]) break
            val id = r * cols + c
            if (id in out) break
            val o = opens(kind[r][c], rot[r][c])
            if (o and bit(enter) == 0) break
            out += id
            val x = (0..3).first { it != enter && o and bit(it) != 0 }
            if (r == er && c == ec && x == eSide) return out to true
            r += DR[x]; c += DC[x]; enter = (x + 2) % 4
        }
        return out to false
    }

    // ---------- 그리기 ----------
    override fun onDraw(c: Canvas) {
        val t = now()
        c.drawColor(BG)

        drawTop(c, t)
        drawRecord(c)
        drawBoard(c, t)
        drawWay(c, t)
        if (clearAt > 0) celebrate(c, t - runEnd())
        drawBottom(c, t)

        // 도착 순간 흰 플래시 2번
        if (clearAt > 0) {
            if (t >= clearAt && cueBits and 1 == 0) { cueBits = cueBits or 1; WayAudio.play(WayAudio.Sfx.LINKED) }   // 다 이어짐
            if (t >= lampAt() && cueBits and 2 == 0) { cueBits = cueBits or 2; WayAudio.play(WayAudio.Sfx.LAMP) }    // 도착 불 켜짐
            val e = t - runEnd()
            if (e in 0L..80L || e in 160L..240L) { flash.alpha = 140; c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), flash) }
            if (!solvedDone && e >= 0) { solvedDone = true; WayAudio.play(WayAudio.Sfx.CLEAR); total += stageScore; WayStore.record(0, total); WayStore.clearStage(stage) }   // 0 = 선로 잇기 최고 점수 · 깬 단계
        }
        if (askAt > 0L) drawAsk(c, t)
        drawFx(c, t)
        if (isShown) postInvalidateOnAnimation()
    }
    private var solvedDone = false
    private var cueBits = 0                                   // 클리어 연출 효과음 (한 번씩)

    private fun drawTop(c: Canvas, t: Long) {
        img(c, ui, Rect(0, 0, 52, 52), 12f, 48f, 52f, 52f, pressed == BTN_BACK)
        img(c, ui, Rect(52, 0, 104, 52), 348f, 48f, 52f, 52f, pressed == BTN_RESET || clearAt > 0)
        img(c, ledFrame, null, 72f, 48f, 268f, 52f, false)
        val e = if (clearAt > 0) t - runEnd() else -1L
        val shown = when {
            e < 0 -> total
            else -> total - (if (solvedDone) stageScore else 0) + (stageScore * (e / 600f).coerceIn(0f, 1f)).toInt()
        }
        val base = uy(80f)
        ledPaint.textAlign = Paint.Align.LEFT
        c.drawText(if (e >= 0) "CLEAR!" else "STAGE $stage", ux(88f), base, ledPaint)
        ledPaint.textAlign = Paint.Align.RIGHT
        c.drawText("SCORE:$shown", ux(324f), base, ledPaint)
    }

    private fun drawBoard(c: Canvas, t: Long) {
        val on = chain.toHashSet()
        val q = 16 * p; val h = 8 * p
        val right = cx(cols); val bottom = cy(rows)
        // 네 모서리 + 벽 (포트 자리는 포트로)
        art(c, cornerWall[0], bx, by, h, h); art(c, cornerWall[1], right, by, h, h)
        art(c, cornerWall[2], right, bottom, h, h); art(c, cornerWall[3], bx, bottom, h, h)
        for (col in 0 until cols) { side(c, N, col, cx(col), by, q, h); side(c, S, col, cx(col), bottom, q, h) }
        for (row in 0 until rows) { side(c, W, row, bx, cy(row), h, q); side(c, E, row, right, cy(row), h, q) }
        // 표지(출발/도착): 포트 옆 벽 칸
        mark(c, sSide, sMark, markStart)
        mark(c, eSide, eMark, markEnd)

        val lit = if (clearAt > 0 && t >= clearAt) ((t - clearAt) / FLASH_MS).toInt() else -1
        for (r in 0 until rows) for (col in 0 until cols) {
            val x = cx(col); val y = cy(r)
            if (!mask[r][col]) { voidPanel(c, r, col, x, y); continue }
            val id = r * cols + col
            val k = kind[r][col]; val ro = rot[r][col]
            val src = when (k) {
                1 -> if (id in on) straightOn[ro % 2] else straight[ro % 2]
                2 -> if (id in on) cornerOn[ro] else corner[ro]
                3 -> rock
                else -> null
            }
            // 바닥(흙)은 타일에 포함 → 회전 중에도 비지 않게 바위 타일 바닥색으로 먼저
            fill.color = DIRT; c.drawRect(x.toFloat(), y.toFloat(), (x + q).toFloat(), (y + q).toFloat(), fill)
            src ?: continue
            val e = (t - anim[r][col]) / ROT_MS.toFloat()
            if (e in 0f..1f && anim[r][col] > 0) {
                // 0.12초 56/64로 눌림 → 시계 방향 90° 회전하며 원래 크기
                val press = 0.4f
                val sc = if (e < press) 1f - 0.125f * (e / press) else 0.875f + 0.125f * ((e - press) / (1 - press))
                val ang = if (e < press) -90f else -90f * (1f - ease((e - press) / (1 - press)))
                c.save()
                c.rotate(ang, x + q / 2f, y + q / 2f); c.scale(sc, sc, x + q / 2f, y + q / 2f)
                art(c, src, x, y, q, q)
                c.restore()
            } else art(c, src, x, y, q, q)
            // 클리어: 경로 순서대로 0.15초씩 반짝
            if (lit >= 0 && chain.getOrNull(lit) == id) { flash.alpha = 150; c.drawRect(x.toFloat(), y.toFloat(), (x + q).toFloat(), (y + q).toFloat(), flash) }
        }
        if (running && (t / 400) % 2 == 0L) head(c)
    }

    /** 전류 끝 표시(깜빡): 다음 타일이 받아야 할 면 = 하늘색, 벽·빈칸에 막힘 = 빨강 (전류가 나가려는 면) */
    private fun head(c: Canvas) {
        val open = headR in 0 until rows && headC in 0 until cols && mask[headR][headC]
        val r = if (open) headR else headR + DR[headSide]
        val col = if (open) headC else headC + DC[headSide]
        val d = if (open) headSide else (headSide + 2) % 4
        if (r !in 0 until rows || col !in 0 until cols) return
        val x = cx(col); val y = cy(r); val q = 16 * p; val t2 = 2 * p; val l = 8 * p; val o = 4 * p
        fill.color = if (open) CYAN_UI else RED
        when (d) {
            N -> c.drawRect((x + o).toFloat(), y.toFloat(), (x + o + l).toFloat(), (y + t2).toFloat(), fill)
            S -> c.drawRect((x + o).toFloat(), (y + q - t2).toFloat(), (x + o + l).toFloat(), (y + q).toFloat(), fill)
            W -> c.drawRect(x.toFloat(), (y + o).toFloat(), (x + t2).toFloat(), (y + o + l).toFloat(), fill)
            else -> c.drawRect((x + q - t2).toFloat(), (y + o).toFloat(), (x + q).toFloat(), (y + o + l).toFloat(), fill)
        }
    }

    /** 벽 한 칸(또는 포트) */
    private fun side(c: Canvas, sd: Int, idx: Int, x: Int, y: Int, w: Int, h: Int) {
        val src = when {
            sd == sSide && idx == sIdx -> portStart[sd]
            sd == eSide && idx == eIdx -> if (clearAt > 0 && now() >= lampAt()) portOn[sd] else portWait[sd]
            else -> wall[sd]
        }
        art(c, src, x, y, w, h)
    }

    /** 표지 자리: 포트 바로 옆 벽 칸 (판 밖·다른 포트·이미 쓴 칸은 피함) */
    private var sMark = -1; private var eMark = -1
    private fun placeMarks() {
        fun pick(sd: Int, idx: Int, busy: List<Pair<Int, Int>>): Int {
            val len = if (sd == N || sd == S) cols else rows
            return listOf(idx + 1, idx - 1).firstOrNull { it in 0 until len && (sd to it) !in busy } ?: -1
        }
        sMark = pick(sSide, sIdx, listOf(eSide to eIdx))
        eMark = pick(eSide, eIdx, listOf(sSide to sIdx, sSide to sMark))
    }
    private fun mark(c: Canvas, sd: Int, pick: Int, src: Rect) {
        if (pick < 0) return
        val m = 8 * p; val off = 4 * p
        val (x, y) = when (sd) {
            N -> cx(pick) + off to by
            S -> cx(pick) + off to cy(rows)
            W -> bx to cy(pick) + off
            else -> cx(cols) to cy(pick) + off
        }
        art(c, src, x, y, m, m)
    }

    /** 빈 칸 = 벽판: 테두리 벽과 같은 색·리벳, 판 쪽 면엔 그림자 1도트 */
    private fun voidPanel(c: Canvas, r: Int, col: Int, x: Int, y: Int) {
        val q = 16 * p
        fill.color = WALL_FILL; c.drawRect(x.toFloat(), y.toFloat(), (x + q).toFloat(), (y + q).toFloat(), fill)
        fill.color = WALL_RIVET; c.drawRect((x + 8 * p).toFloat(), (y + 7 * p).toFloat(), (x + 9 * p).toFloat(), (y + 8 * p).toFloat(), fill)
        fill.color = WALL_SHADE
        fun open(rr: Int, cc: Int) = rr in 0 until rows && cc in 0 until cols && mask[rr][cc]
        if (open(r - 1, col)) c.drawRect(x.toFloat(), y.toFloat(), (x + q).toFloat(), (y + p).toFloat(), fill)
        if (open(r + 1, col)) c.drawRect(x.toFloat(), (y + q - p).toFloat(), (x + q).toFloat(), (y + q).toFloat(), fill)
        if (open(r, col - 1)) c.drawRect(x.toFloat(), y.toFloat(), (x + p).toFloat(), (y + q).toFloat(), fill)
        if (open(r, col + 1)) c.drawRect((x + q - p).toFloat(), y.toFloat(), (x + q).toFloat(), (y + q).toFloat(), fill)
    }

    // ---------- 웨이: 출발 포트에서 대기 → 클리어하면 선로를 따라 통통 달림 ----------
    private fun portCenter(sd: Int, idx: Int): Pair<Float, Float> = when (sd) {
        N -> cx(idx) + 8f * p to by + 4f * p
        S -> cx(idx) + 8f * p to cy(rows) + 4f * p
        W -> bx + 4f * p to cy(idx) + 8f * p
        else -> cx(cols) + 4f * p to cy(idx) + 8f * p
    }

    private fun drawWay(c: Canvas, t: Long) {
        val size = 16 * p
        var (x, y) = portCenter(sSide, sIdx)
        var hop = 0f
        var face = WaySprite.Face.NORMAL
        val runAt = lampAt() + 200
        if (clearAt > 0 && t >= runAt) {
            face = WaySprite.Face.EXCITED
            val pts = ArrayList<Pair<Float, Float>>()
            pts += portCenter(sSide, sIdx)
            chain.forEach { pts += (cx(it % cols) + 8f * p) to (cy(it / cols) + 8f * p) }
            pts += portCenter(eSide, eIdx)
            val seg = RUN_MS / (pts.size - 1).toFloat()
            val e = (t - runAt).toFloat()
            val i = (e / seg).toInt().coerceAtMost(pts.size - 2)
            val f = if (t >= runEnd()) 1f else ((e - i * seg) / seg).coerceIn(0f, 1f)
            x = pts[i].first + (pts[i + 1].first - pts[i].first) * f
            y = pts[i].second + (pts[i + 1].second - pts[i].second) * f
            hop = if (t >= runEnd()) 0f else sin(PI * f).toFloat() * 5f * p
        } else if ((t / 500) % 2 == 1L) hop = p / 2f                            // 2프레임 통통
        val left = (x - size / 2f).toInt(); val top = (y + 4f * p - size - hop).toInt()
        dst.set(left, top, left + size, top + size)
        WaySprite.drawDressed(c, context, face, cos, left.toFloat(), top.toFloat(), size.toFloat(), size.toFloat(), t, px)
    }

    private fun drawBottom(c: Canvas, t: Long) {
        if (clearAt > 0 && t >= runEnd() + 600) { nextButton(c, t); return }
        hintPaint.color = HINT
        textAt(c, WayStr.get(context, R.string.way_rail_hint), 644.25f)
        fill.color = INK; c.drawRect(ux(76f), uy(668f), ux(336f), uy(680f), fill)
        val n = if (solved) solution else minOf(chain.size, solution)
        fill.color = CYAN_UI; c.drawRect(ux(78f), uy(670f), ux(78f + 256f * n / solution.coerceAtLeast(1)), uy(678f), fill)
        hintPaint.color = LABEL
        textAt(c, context.getString(R.string.way_rail_count, n, solution, rotations), 692.25f)
    }
    // ---------- 클리어 연출: 판 가운데 CLEAR! 배너(톡 튀어나옴) + 도착 지점에서 도트 폭죽 ----------
    private class Bit(val vx: Float, val vy: Float, val color: Int)
    private var bits = emptyList<Bit>()
    private val bannerPaint = Paint().apply {
        typeface = ledPaint.typeface; isAntiAlias = true; textAlign = Paint.Align.CENTER
    }

    private fun celebrate(c: Canvas, e: Long) {
        if (e < 0) return
        // 도트 폭죽: 도착 포트에서 위로 터졌다가 떨어짐 (1초)
        if (e < 1000) {
            val (x0, y0) = portCenter(eSide, eIdx); val sec = e / 1000f; val sz = 2 * p
            bits.forEach { b ->
                val x = x0 + b.vx * p * sec; val y = y0 + (b.vy * sec + 240f * sec * sec) * p
                fill.color = b.color; fill.alpha = if (e > 700) ((1000 - e) * 255 / 300).toInt() else 255
                val l = (x - sz / 2f).toInt().toFloat(); val tp = (y - sz / 2f).toInt().toFloat()
                c.drawRect(l, tp, l + sz, tp + sz, fill)
            }
            fill.alpha = 255
        }
        // 배너: 0.6배 → 1.1배 → 1배로 톡
        val sc = when { e < 120 -> 0.6f + 0.5f * e / 120f; e < 220 -> 1.1f - 0.1f * (e - 120) / 100f; else -> 1f }
        val cx0 = ux(206f); val cy0 = uy(392f)
        c.save(); c.scale(sc, sc, cx0, cy0)
        val w = 296f; val h = 92f; val x = 206f - w / 2; val y = 392f - h / 2
        pixelPlate(c, x, y, w, h, CYAN_UI, INK)
        bannerPaint.textSize = 24 * s; bannerPaint.color = CYAN_UI
        c.drawText("CLEAR!", cx0, uy(y + 46f), bannerPaint)
        bannerPaint.textSize = 12 * s; bannerPaint.color = LED
        c.drawText("+$stageScore", cx0, uy(y + 74f), bannerPaint)
        c.restore()
    }

    /** 도트 판: 4단위 테두리 + 모서리 한 칸씩 깎기 */
    private fun pixelPlate(c: Canvas, x: Float, y: Float, w: Float, h: Float, edge: Int, inside: Int) {
        fill.color = edge
        c.drawRect(ux(x + 4), uy(y), ux(x + w - 4), uy(y + h), fill)
        c.drawRect(ux(x), uy(y + 4), ux(x + w), uy(y + h - 4), fill)
        fill.color = inside
        c.drawRect(ux(x + 4), uy(y + 4), ux(x + w - 4), uy(y + h - 4), fill)
    }

    /** 다음 단계 버튼: 하늘색 도트 버튼(아래 그림자 4단위) + ▶ 화살표가 살짝 앞뒤로 */
    private fun nextButton(c: Canvas, t: Long) {
        val w = 220f; val h = 48f; val x = 206f - w / 2; val y = 632f
        val down = if (pressedNext) 4f else 0f
        if (!pressedNext) pixelPlate(c, x, y + 4, w, h, CYAN_SHADE, CYAN_SHADE)
        pixelPlate(c, x, y + down, w, h, CYAN_UI, CYAN_UI)
        val label = WayStr.get(context, R.string.way_rail_next)
        nextPaint.textSize = 11 * s
        val tw = nextPaint.measureText(label) / s
        val fm = nextPaint.fontMetrics
        val cy0 = y + down + h / 2
        val lx = 206f - (tw + 12f) / 2
        c.drawText(label, ux(lx), uy(cy0) - (fm.ascent + fm.descent) / 2f, nextPaint)
        // ▶ (도트 삼각형 6단위 높이 3칸)
        val ax = lx + tw + 6f + if ((t / 300) % 2 == 0L) 0f else 2f
        fill.color = INK
        c.drawRect(ux(ax), uy(cy0 - 6), ux(ax + 2), uy(cy0 + 6), fill)
        c.drawRect(ux(ax + 2), uy(cy0 - 4), ux(ax + 4), uy(cy0 + 4), fill)
        c.drawRect(ux(ax + 4), uy(cy0 - 2), ux(ax + 6), uy(cy0 + 2), fill)
    }
    private var pressedNext = false
    private val nextPaint = Paint().apply {
        typeface = ResourcesCompat.getFont(ctx, R.font.galmuri11_bold) ?: Typeface.DEFAULT_BOLD; isAntiAlias = false; color = INK
    }

    private fun textAt(c: Canvas, s0: String, centerY: Float) {
        val fm = hintPaint.fontMetrics
        c.drawText(s0, ux(206f), uy(centerY) - (fm.ascent + fm.descent) / 2f, hintPaint)
    }

    // ---------- 픽셀 블록 전환 ----------
    private var fx = FX_NONE; private var fxAt = 0L; private var exited = false
    private var blockOrder = IntArray(0)
    private fun drawFx(c: Canvas, t: Long) {
        if (fx == FX_NONE) return
        val k = (t - fxAt) / BLOCK_MS.toFloat()
        when (fx) {
            FX_IN -> if (k >= 1f) { fx = FX_NONE; startMs = t; running = true } else blocks(c, 1f - k, false)
            FX_NEXT -> if (k >= 1f) { blocks(c, 1f, true); stage++; newStage(); fx = FX_IN; fxAt = t } else blocks(c, k, true)
            FX_OUT -> { blocks(c, k, true); if (k >= 1f && !exited) { exited = true; running = false; onExit?.invoke() } }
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
    private fun hitBtn(x: Float, y: Float): Int {
        val u = (x - ox) / s; val v = (y - oy) / s
        if (askAt > 0L) return when {
            RectF(64f, 456f, 200f, 512f).contains(u, v) -> BTN_QUIT
            RectF(212f, 456f, 348f, 512f).contains(u, v) -> BTN_STAY
            else -> 0
        }
        return when {
            RectF(12f, 48f, 64f, 100f).contains(u, v) -> BTN_BACK
            RectF(348f, 48f, 400f, 100f).contains(u, v) -> BTN_RESET
            else -> 0
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (fx != FX_NONE) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = hitBtn(e.x, e.y)
                if (pressed == 0 && askAt == 0L) tapBoard(e.x, e.y)
            }
            MotionEvent.ACTION_UP -> {
                if (pressedNext) { pressedNext = false; fx = FX_NEXT; fxAt = now(); WayAudio.play(WayAudio.Sfx.NEXT); return true }
                val b = pressed; pressed = 0
                if (b != 0 && b == hitBtn(e.x, e.y)) {
                    performClick()
                    WayAudio.play(if (b == BTN_QUIT) WayAudio.Sfx.BACK else WayAudio.Sfx.TAP)
                    if (b == BTN_QUIT) quit()
                    else if (b == BTN_STAY) stay()
                    else if (b == BTN_BACK) exit()
                    else if (clearAt == 0L && running) reset()
                }
            }
            MotionEvent.ACTION_CANCEL -> { pressed = 0; pressedNext = false }
        }
        return true
    }
    override fun performClick(): Boolean = super.performClick()

    private fun tapBoard(x: Float, y: Float) {
        val t = now()
        if (clearAt > 0) {                                     // 클리어 후엔 아무 곳이나 → 다음 단계
            if (t >= runEnd() + 600) pressedNext = true      // 손 떼면 다음 단계 (버튼 눌림 보이게)
            return
        }
        if (!running) return
        val col = Math.floorDiv(x.toInt() - cx(0), 16 * p); val r = Math.floorDiv(y.toInt() - cy(0), 16 * p)
        if (r !in 0 until rows || col !in 0 until cols || !mask[r][col]) return
        if (kind[r][col] != 1 && kind[r][col] != 2) { WayAudio.play(WayAudio.Sfx.ERROR); return }     // 바위는 안 돎
        rot[r][col] = (rot[r][col] + 1) % 4
        anim[r][col] = t; rotations++; WayAudio.play(WayAudio.Sfx.ROTATE)
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        val (ch, ok) = trace()
        // 선로가 더 이어지면 '띵' — 길어질수록 음이 올라감 (다 이어지면 아래 '츄르릉')
        if (!ok && ch.size > chain.size) WayAudio.play(WayAudio.Sfx.CONNECT, .8f, 1f + 0.06f * (ch.size - 1))
        chain = ch
        if (ok) {
            solved = true; running = false; clearAt = t + ROT_MS; solvedDone = false
            val colors = intArrayOf(CYAN_UI, LED, 0xFF3FD07A.toInt(), 0xFFFFFFFF.toInt())
            bits = List(28) { Bit(Random.nextInt(-70, 71).toFloat(), Random.nextInt(-130, -50).toFloat(), colors[it % 4]) }
            val sec = ((clearAt - startMs) / 1000).toInt()
            stageScore = maxOf(100, 1000 - rotations * 10 - sec * 5)
        }
    }

    // ---------- 도우미 ----------
    private fun lampAt() = clearAt + chain.size * FLASH_MS
    private fun runEnd() = lampAt() + 200 + RUN_MS
    private fun now() = SystemClock.uptimeMillis()
    private fun ease(k: Float) = 1f - (1f - k) * (1f - k)
    private fun art(c: Canvas, src: Rect, x: Int, y: Int, w: Int, h: Int) {
        dst.set(x, y, x + w, y + h); c.drawBitmap(atlas, src, dst, px)
    }
    private val dim = Paint().apply { isFilterBitmap = false; alpha = 140 }
    private fun img(c: Canvas, b: Bitmap, src: Rect?, x: Float, y: Float, w: Float, h: Float, dimmed: Boolean) {
        dst.set(ux(x).toInt(), uy(y).toInt(), ux(x + w).toInt(), uy(y + h).toInt())
        c.drawBitmap(b, src, dst, if (dimmed) dim else px)
    }

    private companion object {
        const val N = 0; const val E = 1; const val S = 2; const val W = 3

        /** 단계표: 판 크기·나올 수 있는 모양·바위 확률. 같은 크기를 두 단계씩 → 마지막 줄이 상한 (6×8) */
        class Level(val cols: Int, val rows: Int, val shapes: List<Int>, val rocks: Float)
        val LEVELS = listOf(
            Level(4, 5, listOf(0), 0f),                    // 1  직사각형
            Level(4, 5, listOf(0, 1), 0.04f),              // 2  + 모서리 깎기
            Level(4, 6, listOf(0, 1), 0.05f),              // 3
            Level(4, 6, listOf(1, 2, 3), 0.06f),           // 4  ㄱ · T
            Level(5, 6, listOf(0, 1), 0.06f),              // 5
            Level(5, 6, listOf(1, 2, 3, 7), 0.07f),        // 6  + 계단
            Level(5, 7, listOf(1, 2, 3, 5, 7), 0.08f),     // 7  + ㄷ
            Level(5, 7, listOf(2, 3, 4, 5, 6, 7), 0.09f),  // 8  + 십자 · 구멍
            Level(6, 7, (1..7).toList(), 0.10f),           // 9
            Level(6, 7, (1..9).toList(), 0.10f),           // 10 + H · S
            Level(6, 8, (1..9).toList(), 0.11f),           // 11
            Level(6, 8, (1..9).toList(), 0.12f),           // 12~ 상한
        )
        val DR = intArrayOf(-1, 0, 1, 0); val DC = intArrayOf(0, 1, 0, -1)
        const val BTN_BACK = 1; const val BTN_RESET = 2; const val BTN_QUIT = 3; const val BTN_STAY = 4
        const val PLATE_EDGE = 0xFF2A2F55.toInt(); const val PANEL = 0xFF1C2040.toInt(); const val OVERLAY = 0xFF05060C.toInt()
        const val FX_NONE = 0; const val FX_IN = 1; const val FX_NEXT = 2; const val FX_OUT = 3
        const val ROT_MS = 280L; const val FLASH_MS = 150L; const val RUN_MS = 2500L; const val BLOCK_MS = 250L
        const val BG = 0xFF0E1020.toInt(); const val INK = 0xFF0D0F2E.toInt()
        const val LED = 0xFFFF8A1E.toInt(); const val CYAN_UI = 0xFF5CF2FF.toInt(); const val CYAN_SHADE = 0xFF2A9FB0.toInt()
        const val HINT = 0xFF8A90B0.toInt(); const val LABEL = 0xFFC8CDE1.toInt()
        const val DIRT = 0xFF38332D.toInt(); const val RED = 0xFFE5484D.toInt()
        const val WALL_FILL = 0xFF4A5068.toInt(); const val WALL_RIVET = 0xFF6B7186.toInt(); const val WALL_SHADE = 0xFF2E3245.toInt()
    }
}
