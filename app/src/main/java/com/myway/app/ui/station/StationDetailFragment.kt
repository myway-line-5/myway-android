package com.myway.app.ui.station

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.fragment.findNavController
import com.myway.app.R
import com.myway.app.data.local.LocalStore
import com.myway.app.data.repository.ArrivalTrain
import com.myway.app.data.repository.DayType
import com.myway.app.data.repository.LiveStatus
import com.myway.app.data.repository.RealtimeRepository
import com.myway.app.data.repository.RepositoryProvider
import com.myway.app.data.repository.Resource
import com.myway.app.data.repository.StationDetail
import com.myway.app.data.repository.StationDetailRepository
import com.myway.app.data.repository.TrainPosition
import com.myway.app.data.repository.TrainState
import com.myway.app.databinding.FragmentStationDetailBinding
import com.myway.app.domain.model.Station
import com.myway.app.ui.common.LineStyle
import com.myway.app.ui.common.Motion
import com.myway.app.ui.common.NoticeDialog
import com.myway.app.ui.common.blockedOffline
import com.myway.app.ui.route.RouteSelectionViewModel.Slot
import com.myway.app.ui.search.StationGroupItem
import com.myway.app.ui.common.toSaved
import com.myway.app.ui.route.RouteSelectionViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Calendar
import com.myway.app.ui.common.displayName
import com.myway.app.ui.common.StationNames

class StationDetailViewModel(
    private val repo: StationDetailRepository = RepositoryProvider.stationDetailRepository(),
    private val realtime: RealtimeRepository = RepositoryProvider.realtimeRepository()
) : ViewModel() {
    sealed interface UiState {
        data object Loading : UiState
        data class Success(val detail: StationDetail) : UiState
        data object Failed : UiState
    }

    /** 실시간 도착 카드의 상태. 서버가 ok 가 아니면 값을 추측하지 않고 '확인 불가'만 보여 준다 */
    sealed interface ArrivalUi {
        data object Loading : ArrivalUi
        data class Live(val trains: List<ArrivalTrain>) : ArrivalUi
        data object Unavailable : ArrivalUi
    }

    /** 내가 고른(고정한) 열차의 위치 상태 */
    sealed interface TrackUi {
        data object None : TrackUi
        /** position == null 이면 첫 조회 중 */
        data class Tracking(val train: ArrivalTrain, val position: TrainPosition?) : TrackUi
        /** 서버가 TRAIN_NOT_FOUND: 미운행·운행 종료 → 다른 열차를 다시 고르게 안내 */
        data class Lost(val train: ArrivalTrain) : TrackUi
        data class Unavailable(val train: ArrivalTrain) : TrackUi
    }

    private val _state = MutableStateFlow<UiState>(UiState.Loading)
    val state: StateFlow<UiState> = _state.asStateFlow()
    private val _arrivals = MutableStateFlow<ArrivalUi>(ArrivalUi.Loading)
    val arrivals: StateFlow<ArrivalUi> = _arrivals.asStateFlow()
    private val _track = MutableStateFlow<TrackUi>(TrackUi.None)
    val track: StateFlow<TrackUi> = _track.asStateFlow()
    private var job: Job? = null
    private var arrivalJob: Job? = null
    private var trackJob: Job? = null
    private var picked: ArrivalTrain? = null
    private var pickedLine = ""
    val pickedTrainNo: String? get() = picked?.trainNo
    var lineIndex = 0
    var day: DayType = todayType()

    fun load(station: Station) {
        job?.cancel()                                   // 노선 탭을 빨리 바꿔도 늦은 응답이 덮어쓰지 않게
        _state.value = UiState.Loading
        job = viewModelScope.launch {
            _state.value = when (val r = repo.getDetail(station)) {
                is Resource.Success -> UiState.Success(r.data)
                else -> UiState.Failed
            }
        }
    }

    /** 실시간 도착정보 1회 조회. showLoading=true 는 노선을 바꿨을 때처럼 이전 값을 지우고 싶을 때 */
    fun refreshArrivals(station: Station, showLoading: Boolean = false) {
        arrivalJob?.cancel()
        if (showLoading) _arrivals.value = ArrivalUi.Loading
        arrivalJob = viewModelScope.launch {
            _arrivals.value = when (val r = realtime.arrivals(station)) {
                is Resource.Success ->
                    if (r.data.status == LiveStatus.OK) ArrivalUi.Live(r.data.trains) else ArrivalUi.Unavailable
                else -> ArrivalUi.Unavailable
            }
        }
    }

    /** 열차 고정. 이미 고정한 열차를 다시 누르면 해제 */
    fun pickTrain(train: ArrivalTrain, lineKey: String) {
        if (picked?.trainNo == train.trainNo) { clearTrain(); return }
        picked = train
        pickedLine = lineKey
        _track.value = TrackUi.Tracking(train, null)
        refreshTrain()
    }

    fun clearTrain() {
        trackJob?.cancel()
        picked = null
        _track.value = TrackUi.None
    }

    /** 고정한 열차의 위치 1회 조회 (고정한 게 없으면 아무것도 안 함) */
    fun refreshTrain() {
        val train = picked ?: return
        trackJob?.cancel()
        trackJob = viewModelScope.launch {
            val r = realtime.trainLocation(train.trainNo, pickedLine)
            if (picked?.trainNo != train.trainNo) return@launch   // 그 사이 해제했거나 다른 열차를 골랐다면 버린다
            _track.value = when (r) {
                is Resource.Success -> {
                    val loc = r.data
                    val pos = loc.train
                    when {
                        loc.status == LiveStatus.OK && pos != null -> TrackUi.Tracking(train, pos)
                        loc.errorCode == "TRAIN_NOT_FOUND" -> TrackUi.Lost(train)
                        else -> TrackUi.Unavailable(train)
                    }
                }
                else -> TrackUi.Unavailable(train)
            }
        }
    }

    private fun todayType() = when (Calendar.getInstance().get(Calendar.DAY_OF_WEEK)) {
        Calendar.SATURDAY -> DayType.SATURDAY
        Calendar.SUNDAY -> DayType.HOLIDAY
        else -> DayType.WEEKDAY
    }
}

/** Figma 5-2 역 상세 (노선도·검색의 역 시트 → '역 정보') */
class StationDetailFragment : Fragment(R.layout.fragment_station_detail) {

    private val routeVm: RouteSelectionViewModel by activityViewModels()
    private val vm: StationDetailViewModel by viewModels()
    private var _b: FragmentStationDetailBinding? = null
    private var lineKeys: List<String> = emptyList()      // 노선 탭 순서대로 "2"/"5"/"9"
    private val d get() = resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = FragmentStationDetailBinding.bind(view).also { _b = it }
        val item = routeVm.focused.value ?: run { findNavController().popBackStack(); return }
        val stations = item.stations.filter { LineStyle.isSupported(it.line) }
        if (stations.isEmpty()) { findNavController().popBackStack(); return }
        lineKeys = stations.map { LineStyle.key(it.line) ?: "" }
        if (savedInstanceState == null) vm.lineIndex = arguments?.getInt(ARG_LINE, 0)?.coerceIn(0, stations.lastIndex) ?: 0

        b.title.text = item.name.displayName()
        b.backButton.setOnClickListener { findNavController().popBackStack() }
        b.favoriteButton.setOnClickListener { LocalStore.toggleFavoriteStation(item.toSaved()) }
        b.departButton.setOnClickListener { pick(Slot.ORIGIN, item) }
        b.arriveButton.setOnClickListener { pick(Slot.DESTINATION, item) }

        renderTabs(stations)
        if (vm.state.value !is StationDetailViewModel.UiState.Success) vm.load(stations[vm.lineIndex])

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    LocalStore.favoriteStations.collect { favs ->
                        val on = favs.any { it.name == item.name }
                        b.favoriteButton.setImageResource(if (on) R.drawable.ic_star else R.drawable.ic_star_outline)
                        b.favoriteButton.contentDescription =
                            getString(if (on) R.string.favorite_remove else R.string.favorite_add, item.name)
                    }
                }
                launch { vm.state.collect(::render) }
                launch { vm.arrivals.collect(::renderArrivals) }
                launch { vm.track.collect(::renderTrack) }
                // 화면이 보이는 동안만 10초마다 갱신 (서버도 10초 캐시라 더 자주 물어도 같은 값)
                launch {
                    while (isActive) {
                        vm.refreshArrivals(stations[vm.lineIndex])
                        vm.refreshTrain()
                        delay(ARRIVAL_REFRESH_MS)
                    }
                }
            }
        }
    }

    /** 검색에서 왔으면 검색으로 돌아가 이어서, 그 외(노선도·즐겨찾기)는 새 검색: 둘 다 차면 결과, 아니면 검색 */
    private fun pick(slot: Slot, item: StationGroupItem) {
        val nav = findNavController()
        val prev = nav.previousBackStackEntry?.destination?.id
        val fromSearch = prev == R.id.searchFragment
        if (!fromSearch) routeVm.startFresh()
        if (!routeVm.set(slot, item)) {
            NoticeDialog.show(this, R.string.same_station_title, R.string.same_station_body); return
        }
        // 둘 다 정해져 결과로 갈 차례인데 오프라인이면 이 화면에 머물며 안내 (역은 지정된 상태 유지)
        if (!fromSearch && routeVm.points.value.isComplete && blockedOffline()) return
        nav.popBackStack()
        when {
            fromSearch -> Unit                                              // 검색이 칩·카드로 이어받음
            routeVm.points.value.isComplete -> nav.navigate(R.id.to_result)
            prev == R.id.homeFragment -> Unit                               // 노선도로 돌아가 핀으로 확인 (검색은 선택)
            else -> nav.navigate(R.id.to_search)
        }
    }

    /** 노선 탭: 선택 = 진하게 + 남색 밑줄 (검색 역 시트와 같은 모양) */
    private fun renderTabs(stations: List<Station>) {
        val b = _b ?: return
        val ctx = requireContext()
        b.lineTabs.removeAllViews()
        stations.forEachIndexed { i, s ->
            val on = i == vm.lineIndex
            b.lineTabs.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { marginEnd = dp(14) }
                contentDescription = getString(R.string.line_format, LineStyle.key(s.line))
                isSelected = on
                isClickable = stations.size > 1
                setOnClickListener {
                    if (vm.lineIndex == i) return@setOnClickListener
                    vm.lineIndex = i; renderTabs(stations); vm.load(stations[i])
                    vm.clearTrain()                                   // 다른 노선의 열차는 따라갈 수 없다
                    vm.refreshArrivals(stations[i], showLoading = true)
                }
                addView(LineStyle.badge(ctx, s.line, 0, R.dimen.tab_badge, R.style.Text_MyWay_Label14Bold)
                    .apply { alpha = if (on) 1f else 0.5f })
                addView(View(ctx).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(32), dp(3)).apply { topMargin = dp(6) }
                    setBackgroundColor(if (on) ctx.getColor(R.color.brand_navy) else Color.TRANSPARENT)
                })
            })
        }
    }

    private fun render(s: StationDetailViewModel.UiState) {
        val b = _b ?: return
        b.loading.isVisible = s is StationDetailViewModel.UiState.Loading
        b.errorText.isVisible = s is StationDetailViewModel.UiState.Failed
        val ok = s as? StationDetailViewModel.UiState.Success
        listOf(b.firstLastCard, b.timetableCard, b.congestionCard, b.facilityCard).forEach { it.isVisible = ok != null }
        ok ?: return
        // 서버에 데이터가 없는 카드는 숨김 (혼잡도는 아직 서버 데이터 미확보)
        b.congestionCard.isVisible = ok.detail.congestion.isNotEmpty()
        b.firstLastCard.isVisible = ok.detail.firstLast.isNotEmpty()
        b.facilityCard.isVisible = ok.detail.facilities.isNotEmpty()
        bindFirstLast(ok.detail)
        bindTimetable(ok.detail)
        if (ok.detail.congestion.isNotEmpty()) bindCongestion(ok.detail)
        bindFacilities(ok.detail)
        Motion.stagger(listOf(b.firstLastCard, b.timetableCard, b.congestionCard, b.facilityCard).filter { it.isVisible })
    }

    // ---------- 실시간 도착: 방면별로 가까운 순, 서버가 준 안내 문구를 그대로. 줄을 누르면 그 열차를 따라간다 ----------
    private fun renderArrivals(s: StationDetailViewModel.ArrivalUi) {
        val b = _b ?: return
        val ctx = requireContext()
        b.arrivalCard.isVisible = true
        b.arrivalRows.removeAllViews()
        b.arrivalHint.isVisible = false

        fun notice(resId: Int?) {
            b.arrivalNotice.isVisible = resId != null
            if (resId != null) b.arrivalNotice.setText(resId)
        }

        when (s) {
            is StationDetailViewModel.ArrivalUi.Loading -> notice(R.string.rt_loading)
            is StationDetailViewModel.ArrivalUi.Unavailable -> notice(R.string.rt_unavailable)
            is StationDetailViewModel.ArrivalUi.Live -> {
                if (s.trains.isEmpty()) { notice(R.string.rt_empty); return }
                notice(null)
                b.arrivalHint.isVisible = vm.pickedTrainNo == null
                val lineKey = lineKeys.getOrNull(vm.lineIndex).orEmpty()
                // 초가 0인 건 '곧 도착'이 아니라 "n번째 전역" 같은 안내일 수 있어 맨 뒤로 보낸다
                val sorted = s.trains.sortedWith(
                    compareBy({ it.directionLabel }, { if (it.seconds <= 0) Int.MAX_VALUE else it.seconds })
                ).take(6)
                sorted.forEachIndexed { i, t ->
                    val picked = t.trainNo == vm.pickedTrainNo
                    var label = getString(R.string.rt_row_format, t.directionLabel, t.destination)
                    if (t.isLast) label += " · " + getString(R.string.rt_last)
                    if (picked) label = "✓ $label"
                    val msg = t.message.ifBlank { "%d:%02d".format(t.seconds / 60, t.seconds % 60) }
                    b.arrivalRows.addView(LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = dp(44)
                        contentDescription = "$label, $msg"
                        setOnClickListener { vm.pickTrain(t, lineKey) }
                        addView(text(label, R.style.Text_MyWay_Body16Bold, if (picked) R.color.brand_navy else R.color.text_primary),
                            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        addView(text(msg, R.style.Text_MyWay_Body16Bold, if (i == 0) R.color.brand_navy else R.color.text_secondary),
                            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    })
                }
            }
        }
    }

    // ---------- 고정한 열차의 현재 위치 ----------
    private fun renderTrack(s: StationDetailViewModel.TrackUi) {
        val b = _b ?: return
        b.arrivalTrack.isVisible = s !is StationDetailViewModel.TrackUi.None
        when (s) {
            is StationDetailViewModel.TrackUi.None -> Unit
            is StationDetailViewModel.TrackUi.Tracking -> {
                val p = s.position
                b.arrivalTrack.text =
                    if (p == null) getString(R.string.rt_track_loading, s.train.trainNo)
                    else getString(R.string.rt_track_format, s.train.trainNo, p.stationName, getString(stateText(p.state)))
            }
            is StationDetailViewModel.TrackUi.Lost -> b.arrivalTrack.setText(R.string.rt_track_lost)
            is StationDetailViewModel.TrackUi.Unavailable -> b.arrivalTrack.setText(R.string.rt_track_unavailable)
        }
        // 고른 줄의 ✓ 표시와 안내 문구를 맞추려고 도착 목록을 다시 그린다
        renderArrivals(vm.arrivals.value)
    }

    private fun stateText(st: TrainState) = when (st) {
        TrainState.APPROACHING -> R.string.rt_state_approaching
        TrainState.ARRIVED -> R.string.rt_state_arrived
        TrainState.DEPARTED -> R.string.rt_state_departed
        TrainState.PREV_DEPARTED -> R.string.rt_state_prev_departed
        TrainState.UNKNOWN -> R.string.rt_state_unknown
    }

    // ---------- 첫차 · 막차 ----------
    private fun bindFirstLast(dt: StationDetail) {
        val b = _b ?: return
        b.firstLastRows.removeAllViews()
        dt.firstLast.forEach { fl ->
            b.firstLastRows.addView(LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(40)
                contentDescription = "${StationNames.direction(fl.direction)}, ${getString(R.string.detail_first)} ${fl.first}, ${getString(R.string.detail_last)} ${fl.last}"
                addView(text(StationNames.direction(fl.direction), R.style.Text_MyWay_Body16Bold, R.color.text_primary),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(text(fl.first, R.style.Text_MyWay_Body16Bold, R.color.text_primary).apply { gravity = Gravity.CENTER },
                    LinearLayout.LayoutParams(dp(72), ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(text(fl.last, R.style.Text_MyWay_Body16Bold, R.color.text_primary).apply { gravity = Gravity.CENTER },
                    LinearLayout.LayoutParams(dp(72), ViewGroup.LayoutParams.WRAP_CONTENT))
            })
        }
    }

    // ---------- 시간표: 요일 세그먼트 + 방면별 '지금부터' 4대 (첫 칸 = 다음 열차 강조) ----------
    private fun bindTimetable(dt: StationDetail) {
        val b = _b ?: return
        val ctx = requireContext()
        b.dayTabs.removeAllViews()
        listOf(DayType.WEEKDAY to R.string.detail_weekday, DayType.SATURDAY to R.string.detail_saturday,
            DayType.HOLIDAY to R.string.detail_holiday).forEach { (day, label) ->
            val on = day == vm.day
            b.dayTabs.addView(TextView(ctx).apply {
                setText(label)
                gravity = Gravity.CENTER
                setTextAppearance(R.style.Text_MyWay_Label14Bold)
                setTextColor(ctx.getColor(if (on) R.color.text_on_brand else R.color.text_secondary))
                setBackgroundResource(if (on) R.drawable.bg_detail_segment_on else 0)
                isSelected = on
                setOnClickListener {
                    if (vm.day == day) return@setOnClickListener
                    Motion.change(b.timetableCard, 200)
                    vm.day = day; bindTimetable(dt)
                }
            }, LinearLayout.LayoutParams(0, dp(40), 1f))
        }

        val now = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
            .let { if (it < 3 * 60) it + 24 * 60 else it }        // 새벽 0~2시는 '어제 운행'의 24:xx
        b.timetableRows.removeAllViews()
        dt.timetable[vm.day].orEmpty().forEach { (dir, times) ->
            b.timetableRows.addView(text(getString(R.string.detail_next_trains, dir), R.style.Text_MyWay_Caption12Bold, R.color.text_secondary)
                .apply { setPadding(0, dp(14), 0, dp(8)) })
            val next = times.filter { minutes(it) >= now }.take(4)
            if (next.isEmpty()) {
                // 막차가 끝난 것 ≠ 비활성 역 (설계서 기능 14)
                b.timetableRows.addView(text(getString(R.string.detail_service_over, times.firstOrNull().orEmpty()),
                    R.style.Text_MyWay_Label14Medium, R.color.text_secondary))
                return@forEach
            }
            b.timetableRows.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                next.forEachIndexed { i, t ->
                    addView(text(display(t), R.style.Text_MyWay_Body16Bold, if (i == 0) R.color.text_on_brand else R.color.text_primary).apply {
                        gravity = Gravity.CENTER
                        setPadding(dp(14), 0, dp(14), 0)
                        setBackgroundResource(if (i == 0) R.drawable.bg_detail_time_next else R.drawable.bg_detail_time)
                        if (i == 0) contentDescription = getString(R.string.detail_time_next, display(t))
                    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)).apply { if (i > 0) marginStart = dp(8) })
                }
            })
        }
    }

    private fun minutes(hm: String) = hm.split(":").let { it[0].toInt() * 60 + it[1].toInt() }
    private fun display(hm: String) = hm.split(":").let { "%02d:%s".format(it[0].toInt() % 24, it[1]) }

    // ---------- 혼잡도: 06시부터 24칸, 지금 시각만 남색 ----------
    private fun bindCongestion(dt: StationDetail) {
        val b = _b ?: return
        val ctx = requireContext()
        val hourNow = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val order = (6..23) + (0..5)
        val max = (dt.congestion.maxOrNull() ?: 1).coerceAtLeast(1)
        b.bars.removeAllViews()
        order.forEachIndexed { i, h ->
            val v = dt.congestion.getOrElse(h) { 0 }
            b.bars.addView(View(ctx).apply {
                setBackgroundResource(R.drawable.bg_detail_bar)
                backgroundTintList = ColorStateList.valueOf(ctx.getColor(if (h == hourNow) R.color.brand_navy else R.color.border_default))
                contentDescription = getString(R.string.detail_bar_desc, h, getString(level(v)))
            }, LinearLayout.LayoutParams(0, (dp(80) * v / max).coerceAtLeast(dp(4)), 1f).apply { if (i > 0) marginStart = dp(4) })
        }
        b.barLabels.removeAllViews()
        listOf(6, 9, 12, 15, 18, 21).forEach { h ->
            b.barLabels.addView(text(getString(R.string.detail_hour, h), R.style.Text_MyWay_Caption12Medium, R.color.text_secondary),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        val ampm = getString(if (hourNow < 12) R.string.detail_am else R.string.detail_pm)
        val h12 = (hourNow % 12).let { if (it == 0) 12 else it }
        b.nowText.text = getString(R.string.detail_now, getString(R.string.detail_hour_12, ampm, h12))
        b.nowLevel.setText(level(dt.congestion.getOrElse(hourNow) { 0 }))
    }

    private fun level(v: Int) = when {
        v < 35 -> R.string.detail_level_low
        v < 70 -> R.string.detail_level_mid
        else -> R.string.detail_level_high
    }

    // ---------- 편의시설 ----------
    private fun bindFacilities(dt: StationDetail) {
        val b = _b ?: return
        val ctx = requireContext()
        b.facilityCard.isVisible = dt.facilities.isNotEmpty()
        b.facilityRows.removeAllViews()
        dt.facilities.forEach { f ->
            b.facilityRows.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(44)
                setPadding(0, dp(5), 0, dp(5))                     // [로컬 보완] 위아래 같게 (위에만 있어 줄이 밀려 보였음)
                contentDescription = if (f.where.isBlank()) facilityName(f) else "${facilityName(f)}, ${f.where}"
                val badge = com.myway.app.ui.common.FacilityNames.badge(f)
                addView(text(badge, R.style.Text_MyWay_Caption12Bold, R.color.text_primary).apply {
                    gravity = Gravity.CENTER; setBackgroundResource(R.drawable.bg_detail_code)
                    // [로컬 보완] 자동 글자 줄이기가 기기에 따라 안 먹어 '자전거'가 칸 밖으로 나감 → 긴 약칭은 처음부터 작게
                    maxLines = 1; setPadding(0, 0, 0, 0); includeFontPadding = false
                    setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, if (badge.length > 2) 10f else 12f)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(dp(36), dp(36)))
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(text(facilityName(f), R.style.Text_MyWay_Body16Bold, R.color.text_primary))
                    // [로컬 보완] 위치가 없으면 빈 줄을 숨김 → 이름이 아이콘 가운데에 맞음 (빈 줄이 자리를 차지해 이름이 위로 떠 보였음)
                    addView(text(f.where, R.style.Text_MyWay_Label14Medium, R.color.text_secondary).apply {
                        isVisible = f.where.isNotBlank()
                    })
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
            })
        }
    }

    private fun text(s: String, style: Int, color: Int) = TextView(requireContext()).apply {
        text = s
        setTextAppearance(style)
        setTextColor(requireContext().getColor(color))
    }

    /** 편의시설 이름: 코드로 번역 (AI 모드 편의시설 답변과 같은 규칙) */
    private fun facilityName(f: com.myway.app.data.repository.Facility) = com.myway.app.ui.common.FacilityNames.name(requireContext(), f)

    override fun onDestroyView() {
        _b = null
        super.onDestroyView()
    }

    companion object {
        const val ARG_LINE = "lineIndex"
        private const val ARRIVAL_REFRESH_MS = 10_000L
    }
}