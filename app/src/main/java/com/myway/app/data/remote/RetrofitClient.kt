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
 * [로컬 보완] 읽기 요청(GET: 역 목록·역 검색·역 상세)만 연결 오류 때 한 번 더 보낸다.
 * 같은 요청을 두 번 보내도 결과가 같고 AI 호출이 없어서 안전하다.
 * AI 해석(POST)은 다시 보내면 Gemini 호출을 한 번 더 쓰므로 자동으로 다시 보내지 않는다
 * (사용자가 'AI로 다시 시도'를 누를 때만).
 */
private class RetryReadOnceInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        return try {
            chain.proceed(request)
        } catch (e: IOException) {
            if (request.method != "GET") throw e
            chain.proceed(request)
        }
    }
}
