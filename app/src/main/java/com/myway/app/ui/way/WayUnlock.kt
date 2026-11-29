package com.myway.app.ui.way

import android.content.Context
import com.myway.app.R
import com.myway.app.data.local.WayStore

/** 상점 아이템 공통 (배경·코스튬): 이름 + 얻는 방법 */
interface WayItem {
    val id: String
    val name: Int
    /** null = 처음부터 가짐 */
    val unlock: WayUnlock?
}

/**
 * 얻는 방법: 이동거리로 구매 / 업적 해금(누적 거리 · 미니게임 단계 · 미니게임 점수).
 * 거리는 0.1km 정수(WayStore와 같은 단위).
 */
sealed class WayUnlock {
    data class Price(val tenths: Int) : WayUnlock()
    data class Total(val tenths: Int) : WayUnlock()
    data class Stage(val n: Int) : WayUnlock()
    data class Score(val n: Int) : WayUnlock()

    /** 업적 조건 달성했나 (구매는 항상 false) */
    val met: Boolean get() = when (this) {
        is Price -> false
        is Total -> WayStore.total.value >= tenths
        is Stage -> WayStore.achStage() >= n
        is Score -> WayStore.achScore() >= n
    }

    /** 칸 아래 작은 글씨 */
    fun tag(ctx: Context): String = when (this) {
        is Price -> ctx.getString(R.string.way_km, WayStore.km(tenths))
        is Total -> ctx.getString(R.string.way_tag_unlock, WayStore.km(tenths))
        is Stage -> ctx.getString(R.string.way_tag_stage, n)
        is Score -> ctx.getString(R.string.way_tag_score, "%,d".format(n))
    }

    /** 큰 버튼: 업적 조건 안내 */
    fun need(ctx: Context): String = when (this) {
        is Price -> ctx.getString(R.string.way_btn_buy, WayStore.km(tenths))
        is Total -> ctx.getString(R.string.way_btn_unlock, WayStore.km(tenths))
        is Stage -> ctx.getString(R.string.way_btn_unlock_stage, n)
        is Score -> ctx.getString(R.string.way_btn_unlock_score, "%,d".format(n))
    }

    companion object {
        /** 가졌나: 기본 · 산 것 · 업적에서 받은 것 */
        fun owned(item: WayItem): Boolean = item.unlock == null || item.id in WayStore.owned()
    }
}
