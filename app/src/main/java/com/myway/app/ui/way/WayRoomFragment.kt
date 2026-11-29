package com.myway.app.ui.way

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.OnBackPressedCallback
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.myway.app.R
import com.myway.app.data.local.WayStore
import com.myway.app.databinding.FragmentWayRoomBinding
import com.myway.app.ui.common.displayName
import com.myway.app.ui.onboarding.PermissionSheet
import com.myway.app.ui.onboarding.PermissionStep
import com.myway.app.ui.trip.TripEngine
import com.myway.app.ui.trip.TripMove
import com.myway.app.ui.trip.TripState
import kotlinx.coroutines.launch

/**
 * 웨이의 방. 들어올 때마다 인트로(약 5.5초, 탭하면 건너뛰기) → 메인화면(승강장).
 * 전광판은 탑승 안내와 연동: 타고 가는 중이면 "다음역 ○○ · N역 남음".
 */
class WayRoomFragment : Fragment() {

    private var _b: FragmentWayRoomBinding? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View =
        FragmentWayRoomBinding.inflate(inflater, container, false).also { _b = it }.root

    override fun onViewCreated(view: View, s: Bundle?) {
        val b = _b ?: return
        b.room.labels = listOf(R.string.way_btn_shop, R.string.way_btn_closet, R.string.way_btn_game,
            R.string.way_btn_trophy, R.string.way_btn_exit).map(::getString)
        b.room.lines = talk()
        b.room.onButton = { btn ->
            when (btn) {
                WayRoomView.Btn.EXIT -> findNavController().popBackStack()
                WayRoomView.Btn.SETTINGS -> openSettings()
                WayRoomView.Btn.SHOP -> openShop(WayShopView.Page.SHOP)
                WayRoomView.Btn.CLOSET -> openShop(WayShopView.Page.STORAGE)
                WayRoomView.Btn.TROPHY -> openShop(WayShopView.Page.TROPHY)
                WayRoomView.Btn.HELP -> openHelp()
                else -> Unit
            }
        }
        // 미니게임: 방의 픽셀 전환이 화면을 다 덮은 순간 선로 잇기로 → 나가면 블록이 걷히며 승강장
        back = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() { _b?.let { if (it.alert.showing) it.alert.go() else if (it.help.isVisible) it.help.back() else if (it.settings.isVisible) it.settings.back() else if (it.shop.isVisible) it.shop.back() else it.rail.exit() } }
        }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, back)
        b.room.onGame = {
            b.rail.isVisible = true; b.room.isInvisible = true; back.isEnabled = true
            b.rail.start(); WayAudio.music(WayAudio.GAME)
        }
        b.rail.onExit = {
            b.rail.isVisible = false; b.room.isInvisible = false; back.isEnabled = false
            WayAudio.music(WayAudio.ROOM)
            b.room.arrive()                          // 열차에서 내리며 방으로
        }

        // 상점·보관함: 방 위에 덮어 열고, 전체 미리보기 땐 뒤의 방을 그 배경으로 보여줌(웨이가 그대로 돌아다님)
        b.shop.onFullPreview = { id ->
            b.room.applyTheme(id?.let(WayThemes::of) ?: WayThemes.equipped())
            b.room.isInvisible = id == null
        }
        b.shop.onCostume = { b.room.applyCostume(WayCostumes.equipped()) }
        b.shop.onExit = {
            b.shop.isVisible = false; b.room.isInvisible = false; back.isEnabled = false
            b.room.applyTheme(WayThemes.equipped()); b.room.applyCostume(WayCostumes.equipped())
            b.room.reveal()
        }

        // 웨이의 방 설정: 소리(켜기·음량) · 진동 · 인트로 · 내릴 때 알림 · 앱 설정
        b.settings.onExit = {
            b.settings.isVisible = false; b.room.isInvisible = false; back.isEnabled = false
            b.room.reveal()
        }
        b.settings.onChanged = { applyVib() }
        b.help.onExit = {
            b.help.isVisible = false; b.room.isInvisible = false; back.isEnabled = false
            b.room.reveal()
        }
        b.settings.onAppSettings = { findNavController().navigate(R.id.to_settings) }
        applyVib()

        WayAudio.init(requireContext())                                   // 인트로 효과음이 바로 나오게 미리 불러 둠
        if (s == null && WayStore.introOn()) {
            b.intro.onFinished = { _b?.intro?.isVisible = false; WayAudio.resume(); tripNote() }     // 인트로는 열차 소리만 → 끝나면 배경음
            b.intro.play()
        } else { b.intro.isVisible = false; if (s == null) b.room.post { tripNote() } }   // 화면 회전 등으로 다시 만들 땐 인트로 생략
        childFragmentManager.setFragmentResultListener(PermissionSheet.RESULT, viewLifecycleOwner) { _, r ->
            if (r.getBoolean(PermissionSheet.ARG_ALLOW))
                askLocation.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
        }

        // 전광판·말풍선 ← 탑승 안내 상태
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                TripEngine.state.collect { st -> bindTrip(st); watchLeave(st) }
            }
        }
    }

    private fun bindTrip(st: TripState) {
        val b = _b ?: return
        val p = TripEngine.plan
        val r = st as? TripState.Riding
        if (!TripEngine.running || p == null || r == null) {
            b.room.board = null
            b.room.lines = talk()
            return
        }
        val leg = p.legs[r.leg]
        val next = leg.stops.getOrNull(r.at + 1)?.name?.displayName() ?: return
        val left = leg.stops.lastIndex - r.at
        b.room.board = getString(R.string.way_board_next, next, left)
        b.room.lines = talk() + listOf(
            WaySprite.Face.EXCITED to getString(R.string.way_line_next, next),
            WaySprite.Face.SMILE to getString(R.string.way_line_left, left))
    }

    // ---------- 기존 앱 연계: 내릴 때가 되면 알림 → 진행 저장 → 방 닫고 안내 화면으로 ----------
    private var leaving = false

    /** 열차 도착 2역 전 · 열차 도착(타셨어요?) · 지금 내리세요 · 경고 · 도착 → 알림 띄움 */
    private fun watchLeave(st: TripState) {
        val b = _b ?: return
        if (leaving || !TripEngine.running || !WayStore.leaveAlertOn()) return
        val p = TripEngine.plan ?: return
        val (title, sub) = when (st) {
            is TripState.Waiting -> return
            is TripState.Riding -> {
                val leg = p.legs[st.leg]; val left = leg.stops.lastIndex - st.at
                if (left > 2) return
                getString(if (st.leg == p.legs.lastIndex) R.string.way_leave_soon_dest else R.string.way_leave_soon_transfer, left) to
                    getString(R.string.way_leave_station, leg.alight.name.displayName())
            }
            is TripState.BoardCheck -> getString(R.string.way_leave_board) to getString(R.string.way_leave_board_sub)
            is TripState.AlightNow, is TripState.Transfer -> getString(R.string.way_leave_alight) to getString(R.string.way_leave_alight_sub)
            is TripState.Passed, is TripState.WrongWay -> getString(R.string.way_leave_check) to getString(R.string.way_leave_check_sub)
            is TripState.Arrived -> getString(R.string.way_leave_arrived) to getString(R.string.way_leave_arrived_sub)
        }
        leaving = true; back.isEnabled = true
        b.alert.onGo = { leaveToGuide() }
        b.alert.show(title, sub)
    }

    /** 진행 저장(웨이 자리 · 미니게임은 깬 기록까지) → 방 닫기 → 안내 화면 */
    private fun leaveToGuide() {
        val b = _b ?: return
        b.room.saveNow()
        b.rail.isVisible = false; b.shop.isVisible = false
        val nav = findNavController()
        if (nav.previousBackStackEntry?.destination?.id == R.id.tripGuideFragment) nav.popBackStack()
        else { nav.popBackStack(); nav.navigate(R.id.to_trip) }
    }

    /** 표정별 말 모음 → (표정, 말). 밤(22~6시)엔 졸린 말을 더 자주 */
    private fun talk(): List<Pair<WaySprite.Face, String>> {
        fun of(face: WaySprite.Face, id: Int) = resources.getStringArray(id).map { face to it }
        val h = java.time.LocalTime.now().hour
        val sleepy = of(WaySprite.Face.SLEEPY, R.array.way_say_sleepy)
        return of(WaySprite.Face.SMILE, R.array.way_say_smile) + of(WaySprite.Face.EXCITED, R.array.way_say_excited) +
            of(WaySprite.Face.HEART, R.array.way_say_heart) + of(WaySprite.Face.WINK, R.array.way_say_wink) +
            of(WaySprite.Face.SURPRISED, R.array.way_say_surprised) + sleepy + if (h >= 22 || h < 6) sleepy + sleepy else emptyList()
    }

    private lateinit var back: OnBackPressedCallback

    // ---------- 이동거리 적립 결과 · 위치 권한 (실제로 이동했을 때만 쌓임) ----------
    private val askLocation = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { }
    /** 들어오면 웨이가 지난 이동 결과를 한 번 알려 줌. 위치 권한이 없으면 처음 한 번만 권한 안내 */
    private fun tripNote() {
        val b = _b ?: return
        val note = WayStore.takeNote()
        val (face, msg) = when (note?.first) {
            "OK", "UNKNOWN" -> if (note!!.second > 0) WaySprite.Face.EXCITED to getString(R.string.way_note_ok, WayStore.km(note.second)) else null to null
            "STILL" -> WaySprite.Face.SAD to getString(R.string.way_note_still)
            "MOCK" -> WaySprite.Face.FLUSTERED to getString(R.string.way_note_mock)
            "NO_PERMISSION" -> WaySprite.Face.SAD to getString(R.string.way_note_perm)
            else -> null to null
        }
        if (face != null && msg != null) b.room.sayNow(face, msg)
        if (!WayStore.demo && !TripMove.granted(requireContext()) && !WayStore.locationAsked()) {
            WayStore.setLocationAsked()
            PermissionSheet.newInstance(PermissionStep.LOCATION).show(childFragmentManager, PermissionSheet.TAG)
        }
    }
    private fun openHelp() {
        val b = _b ?: return
        b.help.isVisible = true; b.room.isInvisible = true; back.isEnabled = true
        b.help.open()
    }
    private fun openSettings() {
        val b = _b ?: return
        b.settings.isVisible = true; b.room.isInvisible = true; back.isEnabled = true
        b.settings.open()
    }
    /** 진동 끄기: 웨이의 방 화면들의 터치 진동을 한꺼번에 */
    private fun applyVib() {
        val b = _b ?: return
        val on = WayStore.vibOn()
        listOf(b.room, b.rail, b.shop, b.settings, b.help, b.alert, b.intro).forEach { it.isHapticFeedbackEnabled = on }
    }
    private fun openShop(p: WayShopView.Page) {
        val b = _b ?: return
        b.shop.isVisible = true; b.room.isInvisible = true; back.isEnabled = true
        b.shop.open(p)
    }


    // ---------- 방에 있는 동안만: 어두운 상·하단 띠 + 배경음 ----------
    // 예전엔 들어올 때 바 색을 '기억'했다 나갈 때 되돌렸는데, 설정(대화상자)이 위에 뜨거나 테마를 바꾸면
    // 기억한 값이 틀려 라이트 테마에서도 어두운 바가 남았음 → 지금 테마(라이트·다크)에서 매번 계산
    private fun roomMode(on: Boolean) {
        val a = activity ?: return
        val night = (a.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        a.findViewById<View>(R.id.main)?.setBackgroundColor(a.getColor(if (on) R.color.way_room_bg else R.color.bg_muted))
        WindowInsetsControllerCompat(a.window, a.window.decorView).run {
            val light = !on && !night
            isAppearanceLightStatusBars = light; isAppearanceLightNavigationBars = light
        }
        if (on) {
            WayAudio.init(a)
            WayAudio.music(if (_b?.rail?.isVisible == true) WayAudio.GAME else WayAudio.ROOM)
            if (_b?.intro?.isVisible != true) WayAudio.resume()                 // 인트로 중엔 열차 소리만
        } else WayAudio.pause()
    }
    /** 앱 설정처럼 대화상자로 뜨는 화면은 방이 멈추지 않을 수 있어서, 목적지가 바뀔 때도 맞춤 */
    private val destListener = androidx.navigation.NavController.OnDestinationChangedListener { _, d, _ ->
        if (isResumed) roomMode(d.id == R.id.wayRoomFragment)
    }
    override fun onStart() { super.onStart(); findNavController().addOnDestinationChangedListener(destListener) }
    override fun onStop() { findNavController().removeOnDestinationChangedListener(destListener); super.onStop() }
    override fun onResume() {
        super.onResume()
        roomMode(findNavController().currentDestination?.id == R.id.wayRoomFragment)
    }
    override fun onPause() { super.onPause(); roomMode(false) }

    override fun onDestroyView() { super.onDestroyView(); WayAudio.release(); _b = null }
}
