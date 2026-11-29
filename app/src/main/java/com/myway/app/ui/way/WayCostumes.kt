package com.myway.app.ui.way

import com.myway.app.R
import com.myway.app.data.local.WayStore
import com.myway.app.ui.way.WayUnlock.Price
import com.myway.app.ui.way.WayUnlock.Score
import com.myway.app.ui.way.WayUnlock.Stage
import com.myway.app.ui.way.WayUnlock.Total

/**
 * 웨이 코스튬 = 피그마 '웨이 아이템 · 코스튬' 1:1.
 * 그림은 모두 48×48 캔버스(웨이 32×32를 (8,8)에): 앞(front) · 뒤(back, 몸 뒤: 날개·꼬리) · 착용 이펙트 앞/뒤.
 * bare = 모자류라 웨이 안테나를 숨김.
 */
/* 가격: 1일 30km(리본·나비넥타이) · 3일 80km · 1주 140km · 2주 280km — 기준은 WayThemes 주석 */
object WayCostumes {

    const val SLOT = "cos"

    class Costume(
        override val id: String, override val name: Int, val front: Int, override val unlock: WayUnlock,
        val bare: Boolean = false, val back: Int? = null, val fxFront: Int? = null, val fxBack: Int? = null,
    ) : WayItem

    val all = listOf(
        Costume("sprout", R.string.way_cos_sprout, R.drawable.cos_sprout, Total(1), bare = true),
        Costume("ribbon", R.string.way_cos_ribbon, R.drawable.cos_ribbon, Price(300)),
        Costume("bowtie", R.string.way_cos_bowtie, R.drawable.cos_bowtie, Price(300)),
        Costume("party", R.string.way_cos_party, R.drawable.cos_party, Price(800), bare = true),
        Costume("cat_ears", R.string.way_cos_cat_ears, R.drawable.cos_cat_ears, Price(800)),
        Costume("bunny", R.string.way_cos_bunny, R.drawable.cos_bunny, Price(800)),
        Costume("heart_glasses", R.string.way_cos_heart_glasses, R.drawable.cos_heart_glasses, Price(800), fxFront = R.drawable.cos_fx_heart_glasses, fxBack = R.drawable.cos_fx_heart_glasses_back),
        Costume("flower_crown", R.string.way_cos_flower_crown, R.drawable.cos_flower_crown, Price(1400), fxFront = R.drawable.cos_fx_flower_crown, fxBack = R.drawable.cos_fx_flower_crown_back),
        Costume("santa", R.string.way_cos_santa, R.drawable.cos_santa, Price(1400), bare = true, fxFront = R.drawable.cos_fx_santa, fxBack = R.drawable.cos_fx_santa_back),
        Costume("shades", R.string.way_cos_shades, R.drawable.cos_shades, Price(800)),
        Costume("chef", R.string.way_cos_chef, R.drawable.cos_chef, Price(1400), bare = true),
        Costume("frog", R.string.way_cos_frog, R.drawable.cos_frog, Price(1400), bare = true),
        Costume("cap_staff", R.string.way_cos_cap_staff, R.drawable.cos_cap_staff, Price(1400), bare = true),
        Costume("helmet", R.string.way_cos_helmet, R.drawable.cos_helmet, Price(1400), bare = true),
        Costume("devil", R.string.way_cos_devil, R.drawable.cos_devil, Price(2800), back = R.drawable.cos_devil_back, fxFront = R.drawable.cos_fx_devil, fxBack = R.drawable.cos_fx_devil_back),
        Costume("ninja", R.string.way_cos_ninja, R.drawable.cos_ninja, Price(2800), fxFront = R.drawable.cos_fx_ninja, fxBack = R.drawable.cos_fx_ninja_back),
        Costume("muffler", R.string.way_cos_muffler, R.drawable.cos_muffler, Price(1400)),
        Costume("wizard", R.string.way_cos_wizard, R.drawable.cos_wizard, Price(2800), bare = true, fxFront = R.drawable.cos_fx_wizard, fxBack = R.drawable.cos_fx_wizard_back),
        Costume("engineer", R.string.way_cos_engineer, R.drawable.cos_engineer, Price(2800), bare = true),
        Costume("headphones", R.string.way_cos_headphones, R.drawable.cos_headphones, Price(1400)),
        Costume("pirate", R.string.way_cos_pirate, R.drawable.cos_pirate, Price(2800), bare = true),
        Costume("cowboy", R.string.way_cos_cowboy, R.drawable.cos_cowboy, Price(2800), bare = true),
        Costume("grad_cap", R.string.way_cos_grad_cap, R.drawable.cos_grad_cap, Price(2800), bare = true),
        Costume("monocle", R.string.way_cos_monocle, R.drawable.cos_monocle, Price(800)),
        Costume("crown", R.string.way_cos_crown, R.drawable.cos_crown, Total(422), bare = true, fxFront = R.drawable.cos_fx_crown, fxBack = R.drawable.cos_fx_crown_back),
        Costume("halo", R.string.way_cos_halo, R.drawable.cos_halo, Stage(6), bare = true, back = R.drawable.cos_halo_back, fxFront = R.drawable.cos_fx_halo, fxBack = R.drawable.cos_fx_halo_back),
        Costume("lightning", R.string.way_cos_lightning, R.drawable.cos_lightning, Score(5000), bare = true, fxFront = R.drawable.cos_fx_lightning, fxBack = R.drawable.cos_fx_lightning_back),
        Costume("viking", R.string.way_cos_viking, R.drawable.cos_viking, Total(1373), bare = true),
        Costume("space_helmet", R.string.way_cos_space_helmet, R.drawable.cos_space_helmet, Stage(12), fxFront = R.drawable.cos_fx_space_helmet, fxBack = R.drawable.cos_fx_space_helmet_back),
    )

    fun of(id: String?) = all.firstOrNull { it.id == id }
    /** 입은 코스튬 (없으면 null) */
    fun equipped() = of(WayStore.equipped(SLOT))
    fun equip(c: Costume?) = WayStore.equip(SLOT, c?.id)
    fun owned(c: Costume) = WayUnlock.owned(c)
}
