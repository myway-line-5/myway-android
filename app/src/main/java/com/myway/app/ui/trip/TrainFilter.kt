package com.myway.app.ui.trip

import com.myway.app.data.repository.ArrivalTrain

/**
 * 도착 목록에서 이 구간이 가는 방향의 열차만 남김.
 * 서버 heading 은 "성수행 - 을지로입구방면" 꼴이라, '방면' 쪽에 경로의 다음 역 이름이 들어 있으면 같은 방향.
 * 하나도 못 찾으면(형식이 다르면) 전체를 그대로 돌려줌.
 */
fun List<ArrivalTrain>.towardLeg(leg: TripLeg): List<ArrivalTrain> {
    val next = leg.stops.getOrNull(1)?.name?.removeSuffix("역")
    if (next.isNullOrBlank()) return this
    val right = filter { it.towards.substringAfterLast("-").contains(next) }
    return right.ifEmpty { this }
}