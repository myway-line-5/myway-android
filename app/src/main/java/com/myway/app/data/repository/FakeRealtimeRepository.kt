package com.myway.app.data.repository

import com.myway.app.domain.model.Station
import kotlinx.coroutines.delay

/** 가짜 실시간. 서버·인증키 없이 화면 흐름만 확인할 때 쓴다 (숫자는 예시) */
class FakeRealtimeRepository : RealtimeRepository {

    override suspend fun arrivals(station: Station): Resource<Arrivals> {
        delay(200)
        return Resource.Success(
            Arrivals(
                status = LiveStatus.OK,
                errorCode = null,
                trains = listOf(
                    ArrivalTrain("2227", Heading.UP, "내선", "성수", 140, "2분 20초 후", false),
                    ArrivalTrain("2229", Heading.DOWN, "외선", "신도림", 320, "5분 20초 후", false),
                    ArrivalTrain("2231", Heading.UP, "내선", "성수", 560, "9분 20초 후", false)
                )
            )
        )
    }

    override suspend fun trainLocation(trainNo: String, line: String): Resource<TrainLocation> {
        delay(200)
        return Resource.Success(
            TrainLocation(
                status = LiveStatus.OK,
                errorCode = null,
                train = TrainPosition(trainNo, "시청", Heading.UP, TrainState.APPROACHING, "성수")
            )
        )
    }
}