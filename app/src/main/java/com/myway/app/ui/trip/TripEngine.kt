package com.myway.app.ui.trip

import com.myway.app.data.repository.LiveStatus
import com.myway.app.data.repository.RealtimeRepository
import com.myway.app.data.repository.RepositoryProvider
import com.myway.app.data.repository.Resource
import com.myway.app.data.repository.TrainState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalTime

/** 실시간 정보 상태 (3-2 실시간 / 3-8 지연·추정 / 3-9 오프라인) */
enum class Feed { LIVE, DELAYED, OFFLINE }

sealed interface TripState {
    /** 3-1 다음: 고른 열차가 오기를 기다림 (도착하면 자동으로 Riding) */
    data class Waiting(val leg: Int, val seconds: Int) : TripState
    /** 열차 도착: "타셨어요?" — 탔어요 / 못 탔어요 / 대답 없으면 탄 것으로 보고 시작 (1분간 되돌리기) */
    data class BoardCheck(val leg: Int) : TripState
    /** 3-2·3-3 타고 가는 중. at = 지금 역 (leg.stops 안 순번) */
    data class Riding(val leg: Int, val at: Int) : TripState
    /** 3-4 지금 내리세요 (환승역) */
    data class AlightNow(val leg: Int) : TripState
    /** 3-5 환승 안내 (다음 구간 = leg + 1) */
    data class Transfer(val leg: Int) : TripState
    /** 3-6 내릴 역을 지나침 */
    data class Passed(val leg: Int) : TripState
    /** 3-7 반대 방향 탑승 */
    data class WrongWay(val leg: Int) : TripState
    /** 3-10 도착 */
    data class Arrived(val planned: LocalTime, val actual: LocalTime) : TripState
}

/**
 * 이동 중 안내의 '진짜 상태'. 화면(Fragment/ViewModel)과 따로 살아 있어서
 * 화면이 꺼지거나 지도를 보는 동안에도 GuideService(포그라운드)가 이 상태로 안내를 이어 간다.
 *
 * 열차 위치: 서버 실시간 API(USE_FAKE=false)로 10초마다 받아 at 을 갱신한다.
 * 열차 선택 팝업에서 고른 열차(없으면 이 방향에서 가장 빨리 오는 열차)를 따라가고,
 * 기다림 시간도 그 열차의 진짜 도착 시간(1배속)으로 맞춘다.
 * 못 받으면(unavailable / 열차 없음 / 네트워크) 가짜 열차(tick)로 '추정' 안내를 이어 간다.
 * USE_FAKE=true(시연)면 실시간 부분은 꺼지고 예전처럼 가짜 열차만 움직인다.
 */
object TripEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var plan: TripPlan? = null; private set
    /** 말로 시작한 안내: 환승까지 손대지 않고 이어 감 */
    var handsFree = false; private set
    /** 음성으로 묻는 동안 가짜 열차를 멈춤 */
    @Volatile var hold = false
    var running = false; private set
    private var startedAt: LocalTime = LocalTime.now()
    private var startedMs = 0L                         // 실제 걸린 시간(꼼수 방지) 용
    private var firstWait = 0

    // ---- 실시간 열차 따라가기 ----
    private var liveJob: Job? = null
    private var trainNo: String? = null                // 따라가는 열차 번호
    private var trainLeg = -1                          // 그 열차를 잡은 구간
    private var tracking = false                       // true 면 진짜 위치로 움직이는 중 → 가짜 열차 멈춤
    private var waitSpeed = SPEEDUP                    // 기다림 카운트다운 배속 (진짜 열차를 잡으면 1배속)
    private var liveArrived = false                    // 진짜 위치로 마지막 역에 도착했나 (실제 도착 시각용)

    /** TripSession(결과 화면에서 넘긴 값)으로 새 안내 시작 */
    fun start() {
        stop()
        plan = TripSession.plan ?: return
        handsFree = TripSession.voiceStart
        startedAt = LocalTime.now()
        startedMs = android.os.SystemClock.elapsedRealtime()
        TripMove.begin()                                   // 웨이의 방 재화: 출발 위치 (실제로 움직였나 확인용)
        hold = false
        val wait = TripSession.firstWaitSeconds
        firstWait = wait
        _waitLeft.value = wait
        _pos.value = 0f
        _feed.value = Feed.LIVE
        _canUndo.value = false
        _muted.value = false
        waitSpeed = SPEEDUP
        // 팝업에서 고른 열차 번호가 있으면 그 열차를 처음부터 따라감 (실시간 모드만)
        val picked = TripSession.firstTrainNo?.takeIf { it.isNotBlank() && !RepositoryProvider.USE_FAKE }
        TripSession.firstTrainNo = null
        if (picked != null) { trainNo = picked; trainLeg = 0; tracking = true; waitSpeed = 1 }
        _state.value = if (wait > 0) TripState.Waiting(0, wait) else TripState.Riding(0, 0)
        running = true
        run()
        live()
    }

    fun stop() {
        ticker?.cancel(); ticker = null
        liveJob?.cancel(); liveJob = null
        trainNo = null; trainLeg = -1; tracking = false; waitSpeed = SPEEDUP; liveArrived = false
        running = false
    }

    private val _state = MutableStateFlow<TripState>(TripState.Riding(0, 0))

    /** 기다리는 열차 도착까지 남은 초 (화면 카운트다운) */
    private val _waitLeft = MutableStateFlow(0)
    val waitLeft: StateFlow<Int> = _waitLeft.asStateFlow()
    val state: StateFlow<TripState> = _state.asStateFlow()

    private val _feed = MutableStateFlow(Feed.LIVE)
    val feed: StateFlow<Feed> = _feed.asStateFlow()

    private val _muted = MutableStateFlow(false)
    val muted: StateFlow<Boolean> = _muted.asStateFlow()

    private var ticker: Job? = null


    /** 대답 없이 '탄 것으로' 시작한 뒤 1분 동안 [못 탔어요]로 되돌릴 수 있음 */
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()
    private var undoUntil = 0L

    /** 구간 안 열차 위치 = 지금 역 순번 + 다음 역까지 온 비율 (예: 2.4). 역이 바뀌어도 값이 끊기지 않아 막대가 되감기지 않음 */
    private val _pos = MutableStateFlow(0f)
    val pos: StateFlow<Float> = _pos.asStateFlow()

    /**
     * 역 사이 실제 소요시간을 [SPEEDUP]배 빠르게 재생: 긴 구간은 천천히, 짧은 구간은 빨리 (4~15초).
     * 막대와 열차 이동이 같은 시계를 쓰므로 막대가 끝까지 찬 뒤에 다음 역으로 넘어감.
     */
    private fun hopMs(s: TripState.Riding): Long {
        val sec = plan?.legs?.getOrNull(s.leg)?.hops?.getOrNull(s.at) ?: 120
        return (sec * 1000L / SPEEDUP).coerceIn(4_000L, 15_000L)
    }

    private fun run() {
        ticker?.cancel()
        ticker = scope.launch {
            var current: TripState.Riding? = null
            var elapsed = 0L
            var waiting: TripState.Waiting? = null
            var waited = 0L
            var checking: TripState.BoardCheck? = null
            var checked = 0L
            while (true) {
                // 움직이는 단계(기다림·탑승 확인·이동)만 30fps로, 나머지(내림·환승·경고·도착)는 쉬엄쉬엄 → 배터리
                val moving = _state.value.let { it is TripState.Waiting || it is TripState.BoardCheck || it is TripState.Riding }
                delay(if (moving) FRAME_MS else IDLE_MS)
                if (!moving) continue
                // 열차 기다리는 중: 줄어들다 0이 되면 탑승 → 안내 시작 (시연 10배속 / 진짜 열차를 잡았으면 1배속)
                (_state.value as? TripState.Waiting)?.let { w ->
                    if (w != waiting) { waiting = w; waited = 0 }
                    if (!hold) waited += FRAME_MS
                    val left = w.seconds - (waited * waitSpeed / 1000).toInt()
                    _waitLeft.value = left.coerceAtLeast(0)
                    if (left <= 0) _state.value = TripState.BoardCheck(w.leg)
                    continue
                }
                // 타셨어요? 대답을 기다림 (음성으로 묻는 중엔 멈춤). 대답 없으면 탄 것으로 보고 시작
                (_state.value as? TripState.BoardCheck)?.let { c ->
                    if (c != checking) { checking = c; checked = 0 }
                    if (!hold) checked += FRAME_MS
                    if (checked >= BOARD_ASK_MS) boarded(assumed = true)
                    continue
                }
                checking = null
                if (_canUndo.value && System.currentTimeMillis() > undoUntil) _canUndo.value = false
                waiting = null
                val s = _state.value as? TripState.Riding
                if (s == null) { current = null; elapsed = 0; continue }
                if (s != current) { current = s; elapsed = 0; _pos.value = s.at.toFloat() }
                if (hold) continue                                   // 음성으로 묻는 동안 멈춤
                elapsed += FRAME_MS
                val d = hopMs(s)
                _pos.value = s.at + (elapsed.toFloat() / d).coerceAtMost(1f)
                // 막대가 다 찬 걸 잠깐 보여 준 뒤 다음 역. 진짜 위치를 따라가는 중이면 가짜 열차는 쉼
                if (elapsed >= d + ARRIVE_PAUSE_MS && !tracking) tick()
            }
        }
    }

    // ================= 실시간 열차 위치 (서버 API) =================

    /** 10초마다 서버에 물어봄. 시연(USE_FAKE=true)이면 켜지 않음 */
    private fun live() {
        liveJob?.cancel()
        if (RepositoryProvider.USE_FAKE) return
        val repo = RepositoryProvider.realtimeRepository()
        liveJob = scope.launch {
            while (_state.value !is TripState.Arrived) {                // 도착하면 더 묻지 않음 (호출량·배터리)
                if (!hold) {
                    try { pollLive(repo) }
                    catch (e: CancellationException) { throw e }          // 안내 종료·재시작으로 취소된 건 오류가 아님 (새 안내를 '오프라인'으로 덮지 않게)
                    catch (e: Exception) { _feed.value = Feed.OFFLINE; tracking = false }
                }
                delay(LIVE_MS)
            }
        }
    }

    private suspend fun pollLive(repo: RealtimeRepository) {
        val p = plan ?: return
        when (val s = _state.value) {
            is TripState.Waiting -> catchTrain(repo, p, s.leg)
            is TripState.BoardCheck -> catchTrain(repo, p, s.leg)
            is TripState.Riding -> followTrain(repo, p, s)
            else -> tracking = false
        }
    }

    /** 기다리는 동안: 고른 열차가 없으면 이 방향에서 가장 빨리 오는 열차를 '내 열차'로 잡고, 기다림을 그 열차의 진짜 도착 시간으로 맞춤 */
    private suspend fun catchTrain(repo: RealtimeRepository, p: TripPlan, leg: Int) {
        if (trainNo != null && trainLeg == leg) return              // 이미 잡음 (팝업에서 골랐거나 앞서 잡음)
        when (val r = repo.arrivals(p.legs[leg].board)) {
            is Resource.Failure -> _feed.value = Feed.OFFLINE
            is Resource.Success -> {
                if (r.data.status != LiveStatus.OK) { _feed.value = Feed.DELAYED; return }
                val best = r.data.trains.filter { it.seconds > 0 }.towardLeg(p.legs[leg]).minByOrNull { it.seconds }
                if (best == null) { _feed.value = Feed.DELAYED; return }
                trainNo = best.trainNo; trainLeg = leg; tracking = true
                _feed.value = Feed.LIVE
                // 기다림 = 진짜 도착까지 남은 시간, 1배속 (기다리는 중일 때만)
                val w = _state.value as? TripState.Waiting
                if (w != null && w.leg == leg) {
                    waitSpeed = 1
                    // 첫 구간이면 예정 도착 시각·적립 기준 시간도 진짜 기다림으로 맞춤 (지금까지 기다린 시간 + 남은 시간)
                    if (leg == 0) firstWait = ((android.os.SystemClock.elapsedRealtime() - startedMs) / 1000).toInt() + best.seconds
                    _waitLeft.value = best.seconds
                    _state.value = TripState.Waiting(leg, best.seconds)
                }
            }
        }
    }

    /** 타고 가는 동안: 그 열차가 지금 어느 역인지 받아 at 을 맞춤 */
    private suspend fun followTrain(repo: RealtimeRepository, p: TripPlan, s: TripState.Riding) {
        val no = trainNo
        if (no == null || trainLeg != s.leg) { tracking = false; _feed.value = Feed.DELAYED; return }   // 못 잡았음 → 추정
        val leg = p.legs[s.leg]
        when (val r = repo.trainLocation(no, leg.line)) {
            is Resource.Failure -> { tracking = false; _feed.value = Feed.OFFLINE }
            is Resource.Success -> {
                val train = r.data.train
                if (r.data.status != LiveStatus.OK || train == null) {      // unavailable / TRAIN_NOT_FOUND 등
                    tracking = false; _feed.value = Feed.DELAYED
                    if (r.data.errorCode == "TRAIN_NOT_FOUND") trainNo = null
                    return
                }
                val idx = leg.stops.indexOfFirst { sameStation(it.name, train.stationName) }
                if (idx < 0 && s.at == 0) return                            // 아직 승차역 전: 그 자리에서 기다림
                if (idx < 0) { tracking = false; _feed.value = Feed.DELAYED; return }   // 이 구간 밖 (다른 방향 열차 등)
                // 역에 '들어오는 중'이면 아직 앞 역
                val eff = when (train.state) {
                    TrainState.APPROACHING, TrainState.PREV_DEPARTED -> idx - 1
                    else -> idx
                }.coerceAtLeast(0)
                tracking = true; _feed.value = Feed.LIVE
                val cur = _state.value as? TripState.Riding ?: return       // 기다리는 사이 상태가 바뀜
                if (cur.leg != s.leg || eff <= cur.at) return               // 뒤로는 안 감 (막대가 되감기지 않게)
                _state.value = if (eff >= leg.stops.lastIndex) {
                    if (cur.leg == p.legs.lastIndex) liveArrived = true     // 진짜 위치로 도착 → 실제 도착 시각 = 지금
                    endOfLeg(p, cur)
                } else cur.copy(at = eff)
            }
        }
    }

    private fun sameStation(a: String, b: String) = a.removeSuffix("역").trim() == b.removeSuffix("역").trim()

    /** 구간 끝(하차역) 도착: 마지막 구간이면 도착, 아니면 '지금 내리세요' */
    private fun endOfLeg(p: TripPlan, s: TripState.Riding): TripState =
        if (s.leg == p.legs.lastIndex) arrived(p) else TripState.AlightNow(s.leg)

    // ======================================================================

    /** 가짜 열차 한 역 이동 */
    private fun tick() {
        val p = plan ?: return
        val s = _state.value as? TripState.Riding ?: return
        val leg = p.legs[s.leg]
        val next = s.at + 1
        _state.value = when {
            next < leg.stops.lastIndex -> s.copy(at = next)
            else -> endOfLeg(p, s)
        }
    }

    private fun arrived(p: TripPlan): TripState.Arrived {
        // 예정 = 안내 시작 + 첫 열차 기다림 + 이동 시간. 실제 도착 = 진짜 위치로 도착했으면 지금, 아니면(추정·시연) 예정과 같게(정시)
        val planned = startedAt.plusSeconds((firstWait + p.totalSeconds).toLong())
        val actual = if (liveArrived) LocalTime.now() else planned
        liveArrived = false
        // 웨이의 방 재화: 실제로 움직였는지(출발·도착 위치) 확인한 뒤 경로 거리 적립 (너무 빨리 끝나면 WayStore가 거름)
        TripSession.route?.let { r ->
            TripMove.arrive(r.totalMeters, firstWait + p.totalSeconds,
                (android.os.SystemClock.elapsedRealtime() - startedMs) / 1000)
        }
        return TripState.Arrived(planned, actual)
    }

    fun showTransfer() { (_state.value as? TripState.AlightNow)?.let { _state.value = TripState.Transfer(it.leg) } }

    /** 다음 구간 열차를 고름 → 그 열차를 기다림. train = 팝업에서 고른 열차 번호 (없으면 이 방향에서 가장 빨리 오는 열차를 잡음) */
    fun boardNext(waitSeconds: Int, train: String? = null) {
        val t = _state.value as? TripState.Transfer ?: return
        val picked = train?.takeIf { it.isNotBlank() && !RepositoryProvider.USE_FAKE }
        if (picked != null) { trainNo = picked; trainLeg = t.leg + 1; tracking = true; waitSpeed = 1 }
        else { trainNo = null; tracking = false; waitSpeed = SPEEDUP }
        _waitLeft.value = waitSeconds
        _state.value = TripState.Waiting(t.leg + 1, waitSeconds)
    }

    /** 3-6·3-7 '수정 경로 안내': 하차역 한 역 전부터 다시 안내 */
    fun acceptReroute() {
        val p = plan ?: return
        val leg = when (val s = _state.value) { is TripState.Passed -> s.leg; is TripState.WrongWay -> s.leg; else -> return }
        _state.value = TripState.Riding(leg, (p.legs[leg].stops.lastIndex - 1).coerceAtLeast(0))
    }

    /** 3-6·3-7 '그대로 가기': 경고만 닫고 원래 안내 */
    fun keepGoing() {
        val leg = when (val s = _state.value) { is TripState.Passed -> s.leg; is TripState.WrongWay -> s.leg; else -> return }
        _state.value = TripState.Riding(leg, 0)
    }

    fun toggleMute() { _muted.value = !_muted.value }

    /** [탔어요] 또는 대답 없음(assumed) → 안내 시작 */
    fun boarded(assumed: Boolean = false) {
        val c = _state.value as? TripState.BoardCheck ?: return
        _canUndo.value = assumed
        undoUntil = System.currentTimeMillis() + UNDO_MS
        _state.value = TripState.Riding(c.leg, 0)
    }

    /** [못 탔어요]: 도착 확인 중이거나, 탄 것으로 본 뒤 1분 안이면 다음 열차를 기다림 */
    fun missed() {
        val leg = when (val s = _state.value) {
            is TripState.BoardCheck -> s.leg
            is TripState.Riding -> if (_canUndo.value && s.at == 0) s.leg else return
            else -> return
        }
        _canUndo.value = false
        trainNo = null; tracking = false; waitSpeed = SPEEDUP   // 놓친 열차는 버리고 다음 열차를 다시 잡음
        _waitLeft.value = NEXT_TRAIN_GAP
        _state.value = TripState.Waiting(leg, NEXT_TRAIN_GAP)
    }

    /** '다음 열차': 다른 열차를 탔음 → 이 구간 처음부터 다시 (가짜 열차 기준) */
    fun restartLeg() {
        val leg = when (val s = _state.value) { is TripState.Riding -> s.leg; is TripState.Waiting -> s.leg; is TripState.BoardCheck -> s.leg; else -> return }
        trainNo = null; tracking = false; waitSpeed = SPEEDUP
        _waitLeft.value = NEXT_TRAIN_GAP
        _state.value = TripState.Waiting(leg, NEXT_TRAIN_GAP)
    }

    // ---- 시연용 (상단 칩 길게 누르기) : 예외 화면을 직접 띄워 봄 ----
    fun demoPassed() { legNow()?.let { _state.value = TripState.Passed(it) } }
    fun demoWrongWay() { legNow()?.let { _state.value = TripState.WrongWay(it) } }
    fun demoFeed(f: Feed) { _feed.value = f }

    private fun legNow(): Int? = when (val s = _state.value) {
        is TripState.Riding -> s.leg; is TripState.Waiting -> s.leg; is TripState.BoardCheck -> s.leg
        is TripState.AlightNow -> s.leg; is TripState.Transfer -> s.leg
        is TripState.Passed -> s.leg; is TripState.WrongWay -> s.leg; is TripState.Arrived -> null
    }

    // ---- 시연 값 ----
    const val BOARD_ASK_MS = 10_000L       // '타셨어요?' 대답 기다림
    const val UNDO_MS = 60_000L            // 대답 없이 시작한 뒤 [못 탔어요] 가능 시간
    const val NEXT_TRAIN_GAP = 331          // '다음 열차' = 약 5분 뒤 (가짜)
    const val FIRST_TRAIN = 193             // 말로 시작할 때 가장 먼저 오는 열차 (가짜)
    const val SPEEDUP = 10            // 시연: 실제보다 10배 빠르게 (2분 구간 → 12초)
    private const val FRAME_MS = 33L
    private const val IDLE_MS = 250L
    private const val ARRIVE_PAUSE_MS = 400L
    private const val LIVE_MS = 10_000L        // 서버에 열차 위치 묻는 간격 (하루 1,000회 한도 고려)
}
