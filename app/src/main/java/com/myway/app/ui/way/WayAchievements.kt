package com.myway.app.ui.way

import com.myway.app.R
import com.myway.app.data.local.WayStore

/**
 * 업적 = 보상(코스튬·배경)이 걸린 목표. 진행 중 → 달성(받기) → 받음: '받기'를 눌러야 보상이 보관함에 들어옴(피그마 6. 업적).
 * 등급(브론즈·실버·골드·다이아)은 목표 크기 순.
 * 거리 기준: 서울 지하철 1회 평균 이동거리 13.73km(서울시 교통이용통계) · 마라톤 42.195km ·
 * 서울 도시철도 11개 노선 총연장 384.6km(국토부, 2025.1) · 서울~부산 약 400km.
 * 미니게임: 판은 12단계에서 최고 난이도(6×8)가 되고 그 뒤로 끝없이 이어짐 → 6단계(중간) · 12단계(최고 난이도 도달).
 * 점수: 한 판 100~1000점(보통 600 안팎) → 5,000점 ≈ 8판 · 10,000점 ≈ 16판.
 */
object WayAchievements {

    enum class Tier(val tag: String, val label: Int, val dim: Int, val mid: Int, val pale: Int) {
        BRONZE("BRONZE", R.string.way_tier_bronze, 0xFF7A4A28.toInt(), 0xFFC27C4A.toInt(), 0xFFF0B07A.toInt()),
        SILVER("SILVER", R.string.way_tier_silver, 0xFF6E7690.toInt(), 0xFFB8C0CF.toInt(), 0xFFF2F5FA.toInt()),
        GOLD("GOLD", R.string.way_tier_gold, 0xFFB8862A.toInt(), 0xFFFFD25A.toInt(), 0xFFFFF1A6.toInt()),
        DIAMOND("DIAMOND", R.string.way_tier_diamond, 0xFF3A8FD6.toInt(), 0xFF7FE9FF.toInt(), 0xFFE6FEFF.toInt()),
    }

    /** 0 진행 중 · 1 달성(받기 전) · 2 받음 */
    class Achievement(val key: String, val tier: Tier, val title: Int, val desc: Int, val goal: WayUnlock, val rewards: List<WayItem>) {
        val done get() = goal.met
        val claimed get() = key in WayStore.claimed()
        val state get() = if (claimed) 2 else if (done) 1 else 0
        fun ratio(): Float { val (n, g) = progress(); return (n.toFloat() / g).coerceIn(0f, 1f) }
        /** (지금, 목표) — 거리는 0.1km 단위 */
        fun progress(): Pair<Int, Int> = when (val g = goal) {
            is WayUnlock.Total -> WayStore.total.value to g.tenths
            is WayUnlock.Stage -> WayStore.achStage() to g.n
            is WayUnlock.Score -> WayStore.achScore() to g.n
            is WayUnlock.Price -> 0 to 1
        }
    }

    private fun cos(id: String) = WayCostumes.of(id)!!
    private fun bg(id: String) = WayThemes.of(id)

    val all: List<Achievement> by lazy {
        listOf(
            Achievement("first", Tier.BRONZE, R.string.way_ach_first, R.string.way_ach_first_d, WayUnlock.Total(1), listOf(cos("sprout"))),
            Achievement("marathon", Tier.BRONZE, R.string.way_ach_marathon, R.string.way_ach_marathon_d, WayUnlock.Total(422), listOf(cos("crown"))),
            Achievement("ten", Tier.SILVER, R.string.way_ach_ten, R.string.way_ach_ten_d, WayUnlock.Total(1373), listOf(cos("viking"))),
            Achievement("seoul", Tier.SILVER, R.string.way_ach_seoul, R.string.way_ach_seoul_d, WayUnlock.Total(3846), listOf(bg("bg_night"))),
            Achievement("busan", Tier.GOLD, R.string.way_ach_busan, R.string.way_ach_busan_d, WayUnlock.Total(8000), listOf(bg("bg_aurora"))),
            Achievement("hundred", Tier.DIAMOND, R.string.way_ach_hundred, R.string.way_ach_hundred_d, WayUnlock.Total(13730), listOf(bg("bg_gold"))),
            Achievement("stage6", Tier.BRONZE, R.string.way_ach_stage6, R.string.way_ach_stage6_d, WayUnlock.Stage(6), listOf(cos("halo"))),
            Achievement("stage12", Tier.GOLD, R.string.way_ach_stage12, R.string.way_ach_stage12_d, WayUnlock.Stage(12), listOf(bg("bg_space"), cos("space_helmet"))),
            Achievement("score5k", Tier.SILVER, R.string.way_ach_score5k, R.string.way_ach_score5k_d, WayUnlock.Score(5000), listOf(cos("lightning"))),
            Achievement("score10k", Tier.GOLD, R.string.way_ach_score10k, R.string.way_ach_score10k_d, WayUnlock.Score(10000), listOf(bg("bg_gem"))),
        )
    }

    fun doneCount() = all.count { it.done }
    fun claimable(): Boolean { val c = WayStore.claimed(); return all.any { it.key !in c && it.done } }

    /** 받기: 보상을 보관함으로 */
    fun claim(a: Achievement) {
        if (a.state != 1) return
        a.rewards.forEach { WayStore.own(it.id) }
        WayStore.claim(a.key)
    }

    // ---- 시연 버튼 (WayStore.demo일 때만 보임) ----
    /** 지하철 1회 평균 이동거리만큼 적립 */
    const val TRIP_TENTHS = 137
    fun demoTrip() = WayStore.add(TRIP_TENTHS)
    fun demoKm(tenths: Int) = WayStore.add(tenths)
    /** 업적 전부 달성: 누적 거리·미니게임 기록을 가장 높은 목표까지 */
    fun demoAll() {
        val needKm = all.mapNotNull { (it.goal as? WayUnlock.Total)?.tenths }.maxOrNull() ?: 0
        if (WayStore.total.value < needKm) WayStore.add(needKm - WayStore.total.value)
        // 미니게임 실제 기록은 건드리지 않음 — 업적 판정용 시연 값만
        WayStore.demoGame(all.mapNotNull { (it.goal as? WayUnlock.Stage)?.n }.maxOrNull() ?: 0, all.mapNotNull { (it.goal as? WayUnlock.Score)?.n }.maxOrNull() ?: 0)
    }
}
