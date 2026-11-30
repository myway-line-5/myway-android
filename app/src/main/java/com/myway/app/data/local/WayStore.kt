package com.myway.app.data.local

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 웨이의 방 저장소 (DB 없이 SharedPreferences).
 * 거리 단위는 0.1km 정수(1 = 0.1km) → 소수점 첫째 자리까지만, 나머지는 버림 (기획서 '재화').
 * - balance: 이동거리 = 상점에서 쓰면 줄어듦
 * - total:   누적 이동거리 = 업적용, 줄지 않음
 */
object WayStore {

    private var prefs: SharedPreferences? = null

    private val _balance = MutableStateFlow(0)
    private val _total = MutableStateFlow(0)
    val balance: StateFlow<Int> = _balance.asStateFlow()
    val total: StateFlow<Int> = _total.asStateFlow()

    /** 시연 모드: 꼼수 방지 끔 + 시연 버튼 보임. 열차를 10배속으로 돌리는 동안은 켜 둠 */
    /** 시연 모드 = 디버그 빌드 (시연 버튼 보임 · 위치 확인 생략). 배포용 빌드에서는 자동으로 꺼짐 */
    var demo = false; private set

    fun init(context: Context) {
        if (prefs != null) return
        demo = (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        com.myway.app.ui.trip.TripMove.init(context)
        prefs = context.applicationContext.getSharedPreferences("myway_way", Context.MODE_PRIVATE).also {
            _balance.value = it.getInt(K_BALANCE, 0)
            _total.value = it.getInt(K_TOTAL, 0)
            // 예전 '업적 모두' 시연 버튼이 실제 기록(12단계·10,000점)을 덮어쓴 것 → 시연 값으로 옮기고 실제 기록은 비움
            if (!it.getBoolean(K_FIX_DEMO, false)) {
                val e = it.edit().putBoolean(K_FIX_DEMO, true)
                if (it.getInt(K_STAGE, 0) == 12 && it.getInt("best_0", 0) == 10000)
                    e.putInt(K_DEMO_STAGE, 12).putInt(K_DEMO_SCORE, 10000).remove(K_STAGE).remove("best_0")
                e.apply()
            }
        }
    }

    /**
     * 안내를 끝까지 받고 도착했을 때 거리 적립. 적립한 양(0.1km 단위)을 돌려줌, 안 했으면 0.
     * 꼼수 방지: 예상 소요 시간보다 70% 이상 빨리 끝나면(실제 < 예상×0.3) 적립 안 함 (시연 모드는 제외)
     */
    fun credit(meters: Int, expectedSec: Int, actualSec: Long): Int {
        if (!demo && expectedSec > 0 && actualSec < expectedSec * 0.3) return 0
        val tenths = meters / 100
        if (tenths <= 0) return 0
        add(tenths)
        return tenths
    }

    /** 웨이의 방에서 위치 권한을 한 번 물어봤나 (계속 묻지 않음) */
    fun locationAsked() = prefs?.getBoolean(K_LOC_ASKED, false) ?: false
    fun setLocationAsked() { prefs?.edit()?.putBoolean(K_LOC_ASKED, true)?.apply() }

    /** 지난 안내의 적립 결과 (웨이의 방에 들어오면 웨이가 한 번 알려 줌) */
    fun noteTrip(result: String, tenths: Int) { prefs?.edit()?.putString(K_NOTE, "$result|$tenths")?.apply() }
    fun takeNote(): Pair<String, Int>? {
        val v = prefs?.getString(K_NOTE, null) ?: return null
        prefs?.edit()?.remove(K_NOTE)?.apply()
        val (r, t) = v.split("|").let { it[0] to (it.getOrNull(1)?.toIntOrNull() ?: 0) }
        return r to t
    }

    /** 시연 버튼·업적 보상용 */
    fun add(tenths: Int) {
        _balance.value += tenths; _total.value += tenths
        prefs?.edit()?.putInt(K_BALANCE, _balance.value)?.putInt(K_TOTAL, _total.value)?.apply()
    }

    /** 상점 구매: 모자라면 false (누적은 그대로) */
    fun spend(tenths: Int): Boolean {
        if (tenths > _balance.value) return false
        _balance.value -= tenths
        prefs?.edit()?.putInt(K_BALANCE, _balance.value)?.apply()
        return true
    }

    // ---- 아이템 (보유·착용) ----
    // 가진 것·받은 업적: 화면이 매 프레임 물어봐서 메모리에 들고 있음 (쓸 때만 갱신)
    private var ownedCache: Set<String>? = null
    private var claimedCache: Set<String>? = null
    fun owned(): Set<String> = ownedCache ?: (prefs?.getStringSet(K_OWNED, null)?.toSet() ?: emptySet()).also { if (prefs != null) ownedCache = it }
    fun own(id: String) { val v = owned() + id; ownedCache = v; prefs?.edit()?.putStringSet(K_OWNED, v)?.apply() }
    fun equipped(slot: String): String? = prefs?.getString("equip_$slot", null)
    fun equip(slot: String, id: String?) { prefs?.edit()?.putString("equip_$slot", id)?.apply() }

    // ---- 업적 (진행값은 화면이 계산, 여기엔 '받음'만) ----
    fun claimed(): Set<String> = claimedCache ?: (prefs?.getStringSet(K_CLAIMED, null)?.toSet() ?: emptySet()).also { if (prefs != null) claimedCache = it }
    fun claim(id: String) { val v = claimed() + id; claimedCache = v; prefs?.edit()?.putStringSet(K_CLAIMED, v)?.apply() }

    // ---- 미니게임 최고 점수 (단계별) ----
    fun best(stage: Int) = prefs?.getInt("best_$stage", 0) ?: 0
    fun record(stage: Int, score: Int) { if (score > best(stage)) prefs?.edit()?.putInt("best_$stage", score)?.apply() }
    /** 선로 잇기에서 깨 본 가장 높은 단계 (업적 해금용) */
    fun maxStage() = prefs?.getInt(K_STAGE, 0) ?: 0
    fun clearStage(stage: Int) { if (stage > maxStage()) prefs?.edit()?.putInt(K_STAGE, stage)?.apply() }

    // ---- 웨이의 방 설정: 배경음 · 효과음 ----
    fun musicOn() = prefs?.getBoolean(K_MUSIC, true) ?: true
    fun sfxOn() = prefs?.getBoolean(K_SFX, true) ?: true
    fun setMusic(on: Boolean) { prefs?.edit()?.putBoolean(K_MUSIC, on)?.apply() }
    fun setSfx(on: Boolean) { prefs?.edit()?.putBoolean(K_SFX, on)?.apply() }
    /** 음량 0~100 */
    fun musicVol() = prefs?.getInt(K_MUSIC_VOL, 60) ?: 60
    fun sfxVol() = prefs?.getInt(K_SFX_VOL, 70) ?: 70
    fun setMusicVol(v: Int) { prefs?.edit()?.putInt(K_MUSIC_VOL, v.coerceIn(0, 100))?.apply() }
    fun setSfxVol(v: Int) { prefs?.edit()?.putInt(K_SFX_VOL, v.coerceIn(0, 100))?.apply() }
    /** AI 모드의 웨이도 코스튬 입기 (웨이 밑 버튼) */
    fun aiCostume() = prefs?.getBoolean(K_AI_COS, true) ?: true
    fun setAiCostume(on: Boolean) { prefs?.edit()?.putBoolean(K_AI_COS, on)?.apply() }
    fun vibOn() = prefs?.getBoolean(K_VIB, true) ?: true
    fun setVib(on: Boolean) { prefs?.edit()?.putBoolean(K_VIB, on)?.apply() }
    /** 들어올 때 열차 인트로 */
    fun introOn() = prefs?.getBoolean(K_INTRO, true) ?: true
    fun setIntro(on: Boolean) { prefs?.edit()?.putBoolean(K_INTRO, on)?.apply() }
    /** 안내 중 내릴 때가 되면 알림 → 안내 화면으로 */
    fun leaveAlertOn() = prefs?.getBoolean(K_LEAVE, true) ?: true
    fun setLeaveAlert(on: Boolean) { prefs?.edit()?.putBoolean(K_LEAVE, on)?.apply() }

    // ---- 업적 판정용 = 실제 기록 vs 시연 버튼 값 중 큰 것 (미니게임 화면엔 실제 기록만) ----
    fun achStage() = maxOf(maxStage(), prefs?.getInt(K_DEMO_STAGE, 0) ?: 0)
    fun achScore() = maxOf(best(0), prefs?.getInt(K_DEMO_SCORE, 0) ?: 0)
    fun demoGame(stage: Int, score: Int) {
        prefs?.edit()?.putInt(K_DEMO_STAGE, maxOf(stage, achStage()))?.putInt(K_DEMO_SCORE, maxOf(score, achScore()))?.apply()
    }

    // ---- 웨이 위치 (바닥 안 비율 0..1, 다음 입장 때도 유지) ----
    fun weiPos(): Pair<Float, Float> = (prefs?.getFloat(K_X, 0.5f) ?: 0.5f) to (prefs?.getFloat(K_Y, 0.6f) ?: 0.6f)
    fun saveWeiPos(x: Float, y: Float) { prefs?.edit()?.putFloat(K_X, x)?.putFloat(K_Y, y)?.apply() }

    /** "12.3" 형식 (단위는 화면에서) */
    fun km(tenths: Int) = "%,d.%d".format(tenths / 10, tenths % 10)

    private const val K_BALANCE = "balance"
    private const val K_TOTAL = "total"
    private const val K_OWNED = "owned"
    private const val K_CLAIMED = "claimed"
    private const val K_X = "wei_x"
    private const val K_Y = "wei_y"
    private const val K_STAGE = "max_stage"
    private const val K_MUSIC = "way_music"; private const val K_SFX = "way_sfx"
    private const val K_MUSIC_VOL = "way_music_vol"; private const val K_SFX_VOL = "way_sfx_vol"
    private const val K_AI_COS = "ai_costume"
    private const val K_NOTE = "trip_note"; private const val K_LOC_ASKED = "loc_asked"
    private const val K_VIB = "way_vib"; private const val K_INTRO = "way_intro"; private const val K_LEAVE = "way_leave_alert"
    private const val K_DEMO_STAGE = "demo_stage"; private const val K_DEMO_SCORE = "demo_score"; private const val K_FIX_DEMO = "fix_demo_1"
}
