package com.nowman.laserdroneracing

import android.content.Context
import android.util.AttributeSet
import android.widget.VideoView

/**
 * 화면 비율을 무시하고 전체 화면을 꽉 채우도록 커스텀된 VideoView
 */
class FullScreenVideoView : VideoView {
    constructor(context: Context) : super(context)
    constructor(context: Context, attrs: AttributeSet) : super(context, attrs)
    constructor(context: Context, attrs: AttributeSet, defStyle: Int) : super(context, attrs, defStyle)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // 부모 레이아웃이 제공하는 최대 크기로 강제 설정 (화면 꽉 채움)
        val width = getDefaultSize(0, widthMeasureSpec)
        val height = getDefaultSize(0, heightMeasureSpec)
        setMeasuredDimension(width, height)
    }
}
