package com.myway.app.data.remote

import com.myway.app.data.remote.dto.InterpretRequestDto
import com.myway.app.data.remote.dto.InterpretResponseDto
import com.myway.app.data.remote.dto.RouteSearchRequestDto
import com.myway.app.data.remote.dto.RouteSearchResponseDto
import com.myway.app.data.remote.dto.StationDetailResponseDto
import com.myway.app.data.remote.dto.StationListResponseDto
import com.myway.app.data.remote.dto.StationResolveRequestDto
import com.myway.app.data.remote.dto.StationResolveResponseDto
import com.myway.app.data.remote.dto.SessionResultDto
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface MyWayApi {

    @GET("v1/stations")
    suspend fun getStations(): StationListResponseDto

    @GET("v1/stations/search")
    suspend fun searchStations(@Query("q") query: String): StationListResponseDto

    @POST("v1/routes/search")
    suspend fun searchRoute(@Body request: RouteSearchRequestDto): RouteSearchResponseDto

    @POST("v1/conditions/interpret")
    suspend fun interpret(@Body request: InterpretRequestDto): InterpretResponseDto

    @GET("v1/stations/{station_id}/detail")
    suspend fun getStationDetail(@Path("station_id") stationId: String): StationDetailResponseDto

    @POST("v1/stations/resolve")
    suspend fun resolveStation(@Body request: StationResolveRequestDto): StationResolveResponseDto

    // 제한·선호만 지움 (출발·도착역 유지, AI 호출 없음). 본문 없이 X-Session-ID 만으로 동작
    @POST("v1/conditions/reset")
    suspend fun resetConditions(): SessionResultDto

    // 세션 조건 전체를 비움 (AI 모드에 새로 들어올 때)
    @POST("v1/conditions/new-search")
    suspend fun newSearch(): SessionResultDto
}
