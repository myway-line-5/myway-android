package com.myway.app.data.remote

import okhttp3.ConnectionPool
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

object RetrofitClient {

    // adb reverse tcp:8000 tcp:8000 으로 연결한 로컬 서버 (폰·에뮬레이터 공통)
    private const val BASE_URL = "http://127.0.0.1:8000/"

    // 앱을 켠 동안 같은 값을 계속 사용. (나중에 SharedPreferences 저장 고려)
    private val sessionId: String = UUID.randomUUID().toString()

    private val okHttp = OkHttpClient.Builder()
        .addInterceptor(SessionInterceptor(sessionId))
        .addInterceptor(RetryReadOnceInterceptor())
        // [로컬 보완] 쉬는 연결은 30초 뒤 버림. 메인 서버(75초)보다 짧아야 서버가 이미 닫은 연결을
        // 다시 쓰다가 "잠깐 쉬고 보낸 첫 요청"이 실패하는 일이 없다 (OkHttp 기본은 5분)
        .connectionPool(ConnectionPool(5, 30, TimeUnit.SECONDS))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS) // AI 해석은 서버 타임아웃이 25초라 여유 있게
        .retryOnConnectionFailure(false) // 연결이 끊겼을 때 같은 요청을 자동으로 다시 보내지 않음
        .build()

    val api: MyWayApi = Retrofit.Builder()
        .baseUrl(BASE_URL)
        .client(okHttp)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(MyWayApi::class.java)
}

/**
 * [로컬 보완] 두 번 보내도 결과가 같고 AI(Gemini) 호출이 없는 요청만, 연결 오류 때 한 번 더 보낸다.
 * - GET 전부 (역 목록·검색·역 상세)
 * - POST /v1/routes/search (경로 탐색), /v1/stations/resolve (역 이름 대조), /v1/conditions/reset (조건 초기화)
 * 다시 보내지 않는 것: AI 해석(/v1/conditions/interpret — Gemini 비용, 사용자가 'AI로 다시 시도'로만),
 * 출발·도착 바꾸기(/v1/stations/swap — 두 번 하면 원래대로 돌아감) 등 나머지 POST,
 * 그리고 화면이 이미 취소한 요청.
 */
private class RetryReadOnceInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        return try {
            chain.proceed(request)
        } catch (e: IOException) {
            if (chain.call().isCanceled() || !isSafeToResend(request.method, request.url.encodedPath)) throw e
            chain.proceed(request)
        }
    }

    private fun isSafeToResend(method: String, path: String): Boolean =
        method == "GET" || (method == "POST" && path in SAFE_POST_PATHS)

    private companion object {
        val SAFE_POST_PATHS = setOf("/v1/routes/search", "/v1/stations/resolve", "/v1/conditions/reset")
    }
}
