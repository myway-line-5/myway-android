package com.myway.app.ui.trip

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.location.LocationCompat
import androidx.core.location.LocationManagerCompat
import com.myway.app.data.local.WayStore

/**
 * 웨이의 방 재화(이동거리) 꼼수 방지: "폰이 실제로 움직였나"만 확인.
 * 안내 한 번에 위치를 딱 두 번 — 출발할 때 · 도착할 때. 좌표는 판정에만 쓰고 바로 버림(저장·전송 없음).
 *
 *  - 출발~도착 직선거리 ≥ 경로 거리의 35% (짧은 경로는 500m) → 적립
 *  - 거의 안 움직임 / 위치 조작 앱 → 적립 안 함
 *  - 권한 없음 · 위치 꺼짐 → 적립 안 함 (길안내는 그대로 됨)
 *  - 권한은 있는데 위치를 못 잡음(지하 등) → 도착 후 10분까지 다시 시도, 끝내 못 잡으면 그냥 적립
 *  - 시연(디버그) 빌드는 확인 없이 적립 — 발표는 집·강의실에서 하니까
 */
object TripMove {

    enum class Result { OK, STILL, MOCK, NO_PERMISSION, UNKNOWN }

    private var app: Context? = null
    private val main = Handler(Looper.getMainLooper())
    private var start: Location? = null
    private var trip = 0                                   // 안내마다 번호 (늦게 온 응답 무시)
    private var pending = false
    private var startBlocked = false                       // 출발 때 권한 없음·위치 꺼짐 (꺼 두고 출발하는 꼼수)
    private val waiters = ArrayList<() -> Unit>()

    fun init(ctx: Context) { app = ctx.applicationContext }

    fun granted(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** 안내 시작: 출발 위치 (못 잡으면 2분 간격으로 3번 더) */
    fun begin() {
        trip++; start = null; pending = false
        startBlocked = app?.let { !granted(it) || !enabled(it) } ?: true
        val id = trip
        fun tryStart(left: Int) {
            fix { loc ->
                if (id != trip) return@fix
                if (loc != null) start = loc
                else if (left > 0) main.postDelayed({ if (id == trip && start == null) tryStart(left - 1) }, RETRY_MS)
            }
        }
        tryStart(3)
    }

    /** 도착: 판정 후 적립. 끝나면 [whenDone] 대기자를 깨움 */
    fun arrive(meters: Int, expectedSec: Int, actualSec: Long) {
        val ctx = app
        if (WayStore.demo || ctx == null) { record(Result.OK, meters, expectedSec, actualSec); return }
        if (!granted(ctx) || !enabled(ctx)) { record(Result.NO_PERMISSION, meters, expectedSec, actualSec); return }
        pending = true
        val id = trip
        val deadline = android.os.SystemClock.elapsedRealtime() + LIMIT_MS
        fun tryEnd() {
            fix { loc ->
                if (id != trip || !pending) return@fix
                when {
                    loc != null -> record(judge(start, loc, meters), meters, expectedSec, actualSec)
                    android.os.SystemClock.elapsedRealtime() < deadline -> main.postDelayed({ tryEnd() }, RETRY_MS)
                    else -> record(Result.UNKNOWN, meters, expectedSec, actualSec)     // 끝내 못 잡음: 사용자 탓 아님 → 적립
                }
            }
        }
        tryEnd()
    }

    /** 판정이 끝날 때까지 안내 서비스를 붙잡아 둠 (백그라운드 위치는 서비스가 살아 있어야 됨) */
    fun whenDone(f: () -> Unit) { if (!pending) f() else waiters += f }

    private fun judge(a: Location?, b: Location, meters: Int): Result {
        if (LocationCompat.isMock(b) || (a != null && LocationCompat.isMock(a))) return Result.MOCK
        a ?: return if (startBlocked) Result.NO_PERMISSION else Result.UNKNOWN   // 출발 위치를 못 잡음: 꺼 뒀으면 불인정, 지하라 못 잡았으면 적립
        val need = if (meters < SHORT_M) NEAR_M else meters * RATIO
        return if (a.distanceTo(b) >= need) Result.OK else Result.STILL
    }

    private fun record(r: Result, meters: Int, expectedSec: Int, actualSec: Long) {
        pending = false; start = null
        val got = if (r == Result.OK || r == Result.UNKNOWN) WayStore.credit(meters, expectedSec, actualSec) else 0
        WayStore.noteTrip(r.name, got)
        waiters.toList().also { waiters.clear() }.forEach { it() }
    }

    private fun enabled(ctx: Context): Boolean {
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return false
        return LocationManagerCompat.isLocationEnabled(lm)
    }

    /** 위치 한 번 (지금 위치, 기기가 정한 시간 안에 못 잡으면 null) */
    private fun fix(cb: (Location?) -> Unit) {
        val ctx = app ?: return cb(null)
        if (!granted(ctx)) return cb(null)
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return cb(null)
        val provider = when {
            Build.VERSION.SDK_INT >= 31 && lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) -> LocationManager.FUSED_PROVIDER
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) && ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED -> LocationManager.GPS_PROVIDER
            else -> return cb(null)
        }
        try {
            LocationManagerCompat.getCurrentLocation(lm, provider, null as android.os.CancellationSignal?, ContextCompat.getMainExecutor(ctx)) { cb(it) }
        } catch (e: SecurityException) { cb(null) }
    }

    private const val RATIO = 0.35f          // 지하철은 구불구불 → 직선거리는 노선 거리보다 짧음
    private const val SHORT_M = 5000         // 5km 미만 경로는
    private const val NEAR_M = 500f          //   500m만 움직였으면 인정
    private const val RETRY_MS = 120_000L
    private const val LIMIT_MS = 600_000L
}
