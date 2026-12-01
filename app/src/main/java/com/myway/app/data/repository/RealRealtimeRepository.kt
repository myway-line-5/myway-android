package com.myway.app.data.repository

import com.myway.app.data.remote.MyWayApi
import com.myway.app.data.remote.dto.toDomain
import com.myway.app.data.remote.safeApiCall
import com.myway.app.domain.model.AppError
import com.myway.app.domain.model.Station
import com.myway.app.ui.common.LineStyle

/** 팀 서버(/v1/realtime/...)만 호출한다. 서울시 API·인증키는 서버에만 있다 */
class RealRealtimeRepository(private val api: MyWayApi) : RealtimeRepository {

    override suspend fun arrivals(station: Station): Resource<Arrivals> {
        val id = serverId(station) ?: return Resource.Failure(AppError.StationNotFound(station.name))
        return when (val r = safeApiCall { api.getArrivals(id, LineStyle.key(station.line)) }) {
            is Resource.Success -> Resource.Success(r.data.toDomain())
            is Resource.Failure -> r
        }
    }

    override suspend fun trainLocation(trainNo: String, line: String): Resource<TrainLocation> =
        when (val r = safeApiCall { api.getTrainPosition(trainNo, line) }) {
            is Resource.Success -> Resource.Success(r.data.toDomain())
            is Resource.Failure -> r
        }

    /** 지도 역("map:2:강남")은 서버에서 같은 이름·호선 역 ID를 찾아 쓴다 (역 상세와 같은 방식) */
    private suspend fun serverId(s: Station): String? {
        if (!s.stationId.startsWith("map:")) return s.stationId
        val found = (safeApiCall { api.searchStations(s.name).toDomain() } as? Resource.Success)?.data.orEmpty()
            .filter { it.name == s.name || it.name.startsWith("${s.name}(") }
        return (found.firstOrNull { LineStyle.key(it.line) == LineStyle.key(s.line) } ?: found.firstOrNull())?.stationId
    }
}