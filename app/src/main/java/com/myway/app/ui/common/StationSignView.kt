package com.myway.app.ui.common

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.myway.app.R

/**
 * 홈 상단 가운데 'MYWAY' 역명판 버튼 (피그마 Home/MYWAY 역명판).
 * ━━ (W) MYWAY ━━ : 테두리·가로줄 = 웨이 노선색(보라), 번호 자리 = 일반 모드 W · AI 모드 AI.
 * 누르면 옅은 보라로 눌림 → 웨이의 방 입장. 판 높이 36, 터치 높이 44.
 */
class StationSignView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : FrameLayout(ctx, attrs) {

    /** AI 모드(항상 어두운 남색 화면): 번호 'AI' + 어두운 판 */
    var ai: Boolean = false
        set(v) { field = v; style() }

    private val dp = resources.displayMetrics.density
    private val lineL = View(ctx)
    private val lineR = View(ctx)
    private val badge = TextView(ctx)
    private val title = TextView(ctx)
    private val plate = LinearLayout(ctx)

    init {
        isClickable = true; isFocusable = true
        minimumHeight = (44 * dp).toInt()
        contentDescription = ctx.getString(R.string.way_sign_desc)
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val line = { v: View -> row.addView(v, LinearLayout.LayoutParams(0, (3 * dp).toInt(), 1f)) }
        badge.apply {
            gravity = Gravity.CENTER
            setTextAppearance(R.style.Text_MyWay_Body16Bold)     // 글꼴은 스타일로 (다운로드 글꼴을 직접 부르면 막힐 수 있음)
            setTextColor(0xFFFFFFFF.toInt())
            includeFontPadding = false
        }
        title.apply {
            setTextAppearance(R.style.Text_MyWay_Body16Bold)
            includeFontPadding = false
        }
        plate.apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative((4 * dp).toInt(), 0, (14 * dp).toInt(), 0)
            setDuplicateParentStateEnabled(true)
            addView(badge, LinearLayout.LayoutParams((28 * dp).toInt(), (28 * dp).toInt()))
            addView(title, LinearLayout.LayoutParams(-2, -2).apply { marginStart = (6 * dp).toInt() })
        }
        row.setDuplicateParentStateEnabled(true)
        line(lineL)
        row.addView(plate, LinearLayout.LayoutParams(-2, (36 * dp).toInt()))
        line(lineR)
        addView(row, LayoutParams(-1, -2, Gravity.CENTER))
        style()
    }

    /** 가로줄은 최대 72씩 (도움말·설정 버튼 사이 가운데, 좁으면 줄만 짧아짐) */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val max = ((72 * 2 + 115) * dp).toInt()
        val w = MeasureSpec.getSize(widthMeasureSpec).coerceAtMost(max)
        super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), heightMeasureSpec)
    }

    private fun style() {
        val c = { id: Int -> ContextCompat.getColor(context, id) }
        val line = if (ai) c(R.color.way_line_dark) else c(R.color.way_line)
        val bg = if (ai) c(R.color.way_sign_bg_dark) else c(R.color.way_sign_bg)
        val pressed = if (ai) c(R.color.way_sign_pressed_dark) else c(R.color.way_sign_pressed)
        val text = if (ai) 0xFFFFFFFF.toInt() else c(R.color.way_sign_text)
        lineL.setBackgroundColor(line); lineR.setBackgroundColor(line)
        fun pill(fill: Int) = GradientDrawable().apply {
            cornerRadius = 18 * dp; setColor(fill); setStroke((3 * dp).toInt(), line)
        }
        plate.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pill(pressed))
            addState(intArrayOf(), pill(bg))
        }
        badge.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(line) }
        badge.text = if (ai) "AI" else "W"
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (ai) 11f else 13f)
        title.setTextColor(text)
        title.text = SpannableStringBuilder("MYWAY").apply {
            setSpan(ForegroundColorSpan(line), 2, 5, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
}
