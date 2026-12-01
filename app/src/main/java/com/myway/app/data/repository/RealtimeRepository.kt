package com.myway.app.data.repository

import com.myway.app.domain.model.Station

/** 서버 응답의 status. 서버는 항상 200으로 주고 이 값으로 상태를 알려 준다 */
enum class LiveStatus { OK, UNAVAILABLE, NOT_CONFIGURED, ERROR }

enum class Heading { UP, DOWN, UNKNOWN }

data class ArrivalTrain(
    val trainNo: String,
    val heading: Heading,
    val directionLabel: String,   // 상행/하행/내선/외선
    val destination: String,      // 행선지
    val seconds: Int,             // 도착까지 남은 초
    val message: String,          // "2분 20초 후" 같은 안내 원문
    val isLast: Boolean,          // 막차 여부
    val towards: String = ""      // 서버 heading 원문 ("성수행 - 을지로입구방면"). 방향 거르기용
)

data class Arrivals(val status: LiveStatus, val errorCode: String?, val trains: List<ArrivalTrain>)

enum class TrainState { APPROACHING, ARRIVED, DEPARTED, PREV_DEPARTED, UNKNOWN }

data class TrainPosition(
    val trainNo: String,
    val stationName: String,
    val heading: Heading,
    val state: TrainState,
    val terminal: String
)

data class TrainLocation(val status: LiveStatus, val errorCode: String?, val train: TrainPosition?)

/**
 * 실시간 도착·열차 위치 (Phase 2).
 * Resource.Failure = 통신 자체가 안 됨(오프라인). 서버가 준 unavailable 등은 Success 안의 status 로 구분한다.
 */
interface RealtimeRepository {
    suspend fun arrivals(station: Station): Resource<Arrivals>
    suspend fun trainLocation(trainNo: String, line: String): Resource<TrainLocation>
}
