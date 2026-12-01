package com.myway.app.data.remote.dto

import com.google.gson.annotations.SerializedName
import com.myway.app.data.repository.ArrivalTrain
import com.myway.app.data.repository.Arrivals
import com.myway.app.data.repository.Heading
import com.myway.app.data.repository.LiveStatus
import com.myway.app.data.repository.TrainLocation
import com.myway.app.data.repository.TrainPosition
import com.myway.app.data.repository.TrainState

// ---- GET /v1/realtime/arrivals ----
data class ArrivalTrainDto(
    @SerializedName("train_no") val trainNo: String?,
    @SerializedName("direction") val direction: String?,        // up / down / unknown
    @SerializedName("direction_label") val directionLabel: String?,
    @SerializedName("destination") val destination: String?,
    @SerializedName("arrival_seconds") val arrivalSeconds: Int?,
    @SerializedName("arrival_message") val arrivalMessage: String?,
    @SerializedName("is_last_train") val isLastTrain: Boolean?, @SerializedName("heading") val heading: String?
)

data class ArrivalListResponseDto(
    @SerializedName("status") val status: String?,              // ok / unavailable / not_configured / error
    @SerializedName("error_code") val errorCode: String?,
    @SerializedName("items") val items: List<ArrivalTrainDto>?
)

// ---- GET /v1/realtime/trains/{train_no} ----
data class TrainPositionDto(
    @SerializedName("train_no") val trainNo: String?,
    @SerializedName("station_name") val stationName: String?,
    @SerializedName("direction") val direction: String?,
    @SerializedName("status") val status: String?,              // approaching / arrived / departed / prev_station_departed
    @SerializedName("terminal") val terminal: String?
)

data class TrainPositionResponseDto(
    @SerializedName("status") val status: String?,
    @SerializedName("error_code") val errorCode: String?,
    @SerializedName("train") val train: TrainPositionDto?
)

private fun liveStatusOf(s: String?) = when (s) {
    "ok" -> LiveStatus.OK
    "unavailable" -> LiveStatus.UNAVAILABLE
    "not_configured" -> LiveStatus.NOT_CONFIGURED
    else -> LiveStatus.ERROR
}

private fun headingOf(s: String?) = when (s) {
    "up" -> Heading.UP
    "down" -> Heading.DOWN
    else -> Heading.UNKNOWN
}

fun ArrivalListResponseDto.toDomain() = Arrivals(
    status = liveStatusOf(status),
    errorCode = errorCode,
    trains = items.orEmpty().mapNotNull { t ->
        val no = t.trainNo?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        ArrivalTrain(
            trainNo = no,
            heading = headingOf(t.direction),
            directionLabel = t.directionLabel.orEmpty(),
            destination = t.destination.orEmpty(),
            seconds = t.arrivalSeconds ?: 0,
            message = t.arrivalMessage.orEmpty(),
            isLast = t.isLastTrain == true, towards = t.heading.orEmpty()
        )
    }
)

fun TrainPositionResponseDto.toDomain() = TrainLocation(
    status = liveStatusOf(status),
    errorCode = errorCode,
    train = train?.let {
        TrainPosition(
            trainNo = it.trainNo.orEmpty(),
            stationName = it.stationName.orEmpty(),
            heading = headingOf(it.direction),
            state = when (it.status) {
                "approaching" -> TrainState.APPROACHING
                "arrived" -> TrainState.ARRIVED
                "departed" -> TrainState.DEPARTED
                "prev_station_departed" -> TrainState.PREV_DEPARTED
                else -> TrainState.UNKNOWN
            },
            terminal = it.terminal.orEmpty()
        )
    }
)