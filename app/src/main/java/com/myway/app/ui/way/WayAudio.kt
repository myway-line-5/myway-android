package com.myway.app.ui.way

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import com.myway.app.R
import com.myway.app.data.local.WayStore

/**
 * 웨이의 방 8비트 소리: 배경음(방 · 미니게임, 끝없이 반복) + 효과음.
 * 모두 직접 만든 칩튠(사각파·삼각파·노이즈) — 저작권 걱정 없음.
 * 켜고 끄기 · 음량은 웨이의 방 설정(WayStore.musicOn · sfxOn · musicVol · sfxVol).
 */
object WayAudio {

    enum class Sfx(val res: Int) {
        TAP(R.raw.sfx_tap), BACK(R.raw.sfx_back), SELECT(R.raw.sfx_select), BOING(R.raw.sfx_boing),
        PICK(R.raw.sfx_pick), DROP(R.raw.sfx_drop), LAND(R.raw.sfx_land), DOOR(R.raw.sfx_door),
        TRAIN(R.raw.sfx_train), WHOOSH(R.raw.sfx_whoosh), BLOCK(R.raw.sfx_block), ROTATE(R.raw.sfx_rotate),
        CLEAR(R.raw.sfx_clear), NEXT(R.raw.sfx_next), COIN(R.raw.sfx_coin), EQUIP(R.raw.sfx_equip),
        CLAIM(R.raw.sfx_claim), ALERT(R.raw.sfx_alert), ERROR(R.raw.sfx_error),
        STEP(R.raw.sfx_step), CONNECT(R.raw.sfx_connect), LINKED(R.raw.sfx_linked), LAMP(R.raw.sfx_lamp),
        DOOR_OPEN(R.raw.sfx_door_open), DOOR_CLOSE(R.raw.sfx_door_close), TRAIN_GO(R.raw.sfx_train_go), TRAIN_IN(R.raw.sfx_train_in),
    }
    // const 아님: R 값이 빌드마다 상수가 아닐 수 있음(AGP nonFinalResIds) → 항상 게터로
    val ROOM: Int get() = R.raw.way_bgm_room
    val GAME: Int get() = R.raw.way_bgm_game

    private var app: Context? = null
    private var pool: SoundPool? = null
    private val ids = IntArray(Sfx.values().size)
    private var player: MediaPlayer? = null
    private var playing = 0; private var want = 0; private var active = false

    fun init(ctx: Context) {
        if (pool != null) return
        app = ctx.applicationContext
        pool = SoundPool.Builder().setMaxStreams(6).setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        ).build().also { p -> Sfx.values().forEach { ids[it.ordinal] = p.load(app, it.res, 1) } }
    }

    /** rate: 재생 속도 = 음높이 (0.5~2.0) */
    fun play(s: Sfx, vol: Float = 1f, rate: Float = 1f) {
        if (!WayStore.sfxOn()) return
        val v = (vol * SFX_MAX * WayStore.sfxVol() / 100f).coerceIn(0f, 1f)
        pool?.play(ids[s.ordinal], v, v, 1, 0, rate.coerceIn(0.5f, 2f))
    }

    /** 배경음 바꾸기 (방 ↔ 미니게임) */
    fun music(res: Int) { want = res; if (active) apply() }
    fun resume() { active = true; apply() }
    fun pause() { active = false; player?.pause() }
    /** 설정에서 켜고 끈 뒤 */
    fun refresh() { if (active) apply() }

    private fun apply() {
        if (!WayStore.musicOn() || want == 0) { player?.pause(); return }
        if (playing != want) {
            player?.release()
            player = MediaPlayer.create(app, want)?.apply { isLooping = true }
            playing = want
        }
        val v = MUSIC_MAX * WayStore.musicVol() / 100f                   // 설정 음량 (끌면 바로 바뀜)
        player?.setVolume(v, v)
        player?.start()
    }

    fun release() {
        player?.release(); player = null; playing = 0; active = false
        pool?.release(); pool = null
    }

    /** 음량 100일 때 최대 (기본 60/70 → 배경음 0.3 · 효과음 0.56: 전보다 작게) */
    private const val MUSIC_MAX = 0.5f
    private const val SFX_MAX = 0.8f
}
