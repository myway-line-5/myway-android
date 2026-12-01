package com.myway.app.ui.trip

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.fragment.app.setFragmentResult
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import androidx.lifecycle.lifecycleScope
import com.myway.app.R
import com.myway.app.data.repository.LiveStatus
import com.myway.app.data.repository.RepositoryProvider
import com.myway.app.data.repository.Resource
import com.myway.app.databinding.SheetTrainPickBinding
import com.myway.app.ui.common.LineStyle
import com.myway.app.ui.common.displayName
import kotlinx.coroutines.launch

/**
 * Figma 3-1 열차 선택 팝업 (껍데기)
 * 진짜 서버(USE_FAKE=false)면 승차역 실시간 도착 목록(이 구간 방향 열차)을, 아니면 가짜 3대를 보여 준다.
 * 고르면 [KEY] 결과를 보냄 (남은 초 [RES_WAIT], 열차 번호 [RES_TRAIN]).
 */
class TrainPickSheet : BottomSheetDialogFragment() {

    private var _b: SheetTrainPickBinding? = null
    private var picked = 0
    private var trains = IntArray(0)              // 보여 주는 열차들의 남은 초
    private var nos: List<String> = emptyList()    // 열차 번호 (실시간일 때만)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        SheetTrainPickBinding.inflate(inflater, container, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = _b ?: return
        val plan = TripSession.plan ?: return dismiss()
        val legIdx = requireArguments().getInt(ARG_LEG)
        val leg = plan.legs.getOrNull(legIdx) ?: return dismiss()
        b.pickSub.text = getString(R.string.trip_pick_sub, leg.board.name.displayName(), leg.line, leg.toward.displayName())
        b.closeButton.setOnClickListener { dismiss() }
        b.confirmButton.setOnClickListener {
            if (trains.isEmpty()) return@setOnClickListener
            setFragmentResult(KEY, bundleOf(
                RES_LEG to legIdx,
                RES_WAIT to trains[picked],
                RES_TRAIN to nos.getOrElse(picked) { "" }))        // 열차 번호 (가짜 목록이면 빈 글자)
            dismiss()
        }

        // 시연(USE_FAKE=true): 가짜 도착 목록 그대로
        if (RepositoryProvider.USE_FAKE) { showTrains(plan, legIdx, leg, TRAINS.toList(), emptyList()); return }

        // 진짜 서버: 승차역 도착 목록 중 이 구간 방향의 열차만 (가까운 순 3대). 못 받으면 가짜 목록으로
        b.confirmButton.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            val res = RepositoryProvider.realtimeRepository().arrivals(leg.board)
            val list = (res as? Resource.Success)?.data
                ?.takeIf { it.status == LiveStatus.OK }?.trains.orEmpty()
                .filter { it.seconds > 0 }.towardLeg(leg).sortedBy { it.seconds }.take(3)
            if (_b == null) return@launch
            if (list.isEmpty()) showTrains(plan, legIdx, leg, TRAINS.toList(), emptyList())
            else showTrains(plan, legIdx, leg, list.map { it.seconds }, list.map { it.trainNo })
        }
    }

    /** 도착 예정 열차 목록 그리기 (초): 가장 빠른 열차가 기본 선택. 1초마다 줄어듦 */
    private fun showTrains(plan: TripPlan, legIdx: Int, leg: TripLeg, secs: List<Int>, trainNos: List<String>) {
        val b = _b ?: return
        trains = secs.toIntArray()
        nos = trainNos
        picked = 0
        b.trainList.removeAllViews()
        // 열차마다 목적지 도착 시각 = 지금 + 이 열차 기다림 + 타고 난 뒤 남은 시간 → 늦은 열차는 도착도 늦음을 고르기 전에 보여 줌
        val now = java.time.LocalTime.now()
        val rest = plan.restSeconds(legIdx).toLong()
        val rows = trains.mapIndexed { i, sec ->
            row(leg, i, sec, getString(R.string.trip_train_arrive, plan.destination.displayName(),
                com.myway.app.ui.result.Timeline.clock(now.plusSeconds(sec + rest))))
        }
        countdown?.let { b.root.removeCallbacks(it) }
        countdown = object : Runnable {
            override fun run() {
                val bb = _b ?: return
                trains.forEachIndexed { i, s ->
                    trains[i] = (s - 1).coerceAtLeast(0)
                    setEta(rows[i].findViewWithTag(TAG_ETA), trains[i])
                }
                bb.root.postDelayed(this, 1000)
            }
        }
        b.root.postDelayed(countdown!!, 1000)
        rows.forEach { b.trainList.addView(it) }
        fun select(i: Int) {
            picked = i
            rows.forEachIndexed { j, r -> styleRow(r, leg.line, j == i) }
        }
        rows.forEachIndexed { i, r -> r.setOnClickListener { select(i) } }
        select(0)
        b.confirmButton.isEnabled = true
    }

    private fun row(leg: TripLeg, i: Int, sec: Int, arrive: String): LinearLayout {
        val ctx = requireContext()
        val d = resources.displayMetrics.density
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = (64 * d).toInt()
            setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { if (i > 0) topMargin = (8 * d).toInt() }
            isClickable = true; isFocusable = true
            addView(LineStyle.badge(ctx, leg.line))
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginStart = (12 * d).toInt() }
                addView(TextView(ctx).apply {
                    setTextAppearance(R.style.Text_MyWay_Body16Bold)
                    text = getString(R.string.trip_train_name, leg.toward.displayName())
                })
                addView(TextView(ctx).apply {
                    setTextAppearance(R.style.Text_MyWay_Label14Medium)
                    setTextColor(ctx.getColor(R.color.text_secondary))
                    fontFeatureSettings = "tnum"
                    text = arrive                                       // "교대 16:45 도착"
                })
            })
            // 오른쪽: "도착까지" + 남은 시간 (전광판처럼 읽히게). 폭 고정 + 오른쪽 정렬 → 숫자가 바뀌어도 글자 위치 그대로
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams((100 * d).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
                addView(TextView(ctx).apply {
                    setTextAppearance(R.style.Text_MyWay_Caption12Medium)
                    setTextColor(ctx.getColor(R.color.text_secondary))
                    setText(R.string.trip_train_until)
                })
                addView(TextView(ctx).apply {
                    tag = TAG_ETA
                    setTextAppearance(R.style.Text_MyWay_Body16Bold)
                    fontFeatureSettings = "tnum"            // 숫자 폭 같게 (초가 바뀔 때 흔들림 방지)
                    setEta(this, sec)
                })
            })
        }
    }

    /** 1분 안 = '곧 도착'(빨강), 0 = '도착' */
    private fun setEta(v: TextView?, sec: Int) {
        v ?: return
        val ctx = v.context
        v.text = when {
            sec <= 0 -> getString(R.string.trip_train_arriving_now)
            sec < 60 -> getString(R.string.trip_train_soon, sec)
            else -> getString(R.string.trip_train_min_sec, sec / 60, sec % 60)     // 2분 00초 → 1분 59초 (형식 고정)
        }
        v.setTextColor(ctx.getColor(if (sec < 60) R.color.status_error else R.color.text_primary))
    }

    private var countdown: Runnable? = null

    /** 고른 열차: 노선색 테두리 1.5dp + 옅은 바탕 (노선도 선택 시트와 같은 규칙) */
    private fun styleRow(v: View, line: String, on: Boolean) {
        val ctx = requireContext()
        val d = resources.displayMetrics.density
        val c = ctx.getColor(LineStyle.colorRes(line))
        v.background = GradientDrawable().apply {
            cornerRadius = resources.getDimension(R.dimen.radius_input)
            if (on) { setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(c, 0x1F)); setStroke((1.5f * d).toInt(), c) }
            else { setColor(ctx.getColor(R.color.bg_surface)); setStroke((1 * d).toInt(), ctx.getColor(R.color.border_strong)) }
        }
        v.isSelected = on
    }

    override fun onStart() {
        super.onStart()
        dialog?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(Color.TRANSPARENT)
        (dialog as? BottomSheetDialog)?.behavior?.state = BottomSheetBehavior.STATE_EXPANDED
    }

    override fun onDestroyView() {
        countdown?.let { _b?.root?.removeCallbacks(it) }; countdown = null
        _b = null; super.onDestroyView()
    }

    companion object {
        const val TAG = "TrainPickSheet"
        const val KEY = "train_pick"
        const val RES_LEG = "leg"
        const val RES_WAIT = "wait"
        const val RES_TRAIN = "train"
        private const val TAG_ETA = "eta"
        /** 곧 올 열차 3대 (초). 첫 열차 = 결과 화면 출발 시각·말로 시작할 때 타는 열차 */
        val TRAINS = intArrayOf(TripEngine.FIRST_TRAIN, 524, 720)
        private const val ARG_LEG = "leg"
        fun newInstance(leg: Int) = TrainPickSheet().apply { arguments = bundleOf(ARG_LEG to leg) }
    }
}