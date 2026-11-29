package com.myway.app.ui.way

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.View

/** 웨이 한 마리를 칸 안 가운데에 가장 큰 정수 배율로 그리는 뷰 (상점 미리보기·팝업 등) */
class WayView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    var face: WaySprite.Face = WaySprite.Face.NORMAL
        set(v) { field = v; invalidate() }

    override fun onDraw(canvas: Canvas) {
        val scale = (minOf(width, height) / WaySprite.SIZE).coerceAtLeast(1)
        val size = WaySprite.SIZE * scale
        WaySprite.draw(canvas, context, face, (width - size) / 2f, (height - size) / 2f, scale)
    }
}
