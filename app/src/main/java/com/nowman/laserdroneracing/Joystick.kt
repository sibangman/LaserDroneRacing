package com.nowman.laserdroneracing

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.sqrt

/**
 * 드론 스타일 선형 조이스틱 (원형 하우징 내부에서 축 이동)
 * @param isHorizontal true면 가로(-) 이동, false면 세로(|) 이동
 */
class Joystick(
    var centerX: Float,
    var centerY: Float,
    val outerRadius: Float,
    val stickRadius: Float,
    val isHorizontal: Boolean
) {
    var stickX: Float = centerX
    var stickY: Float = centerY
    
    var isPressed: Boolean = false
    var alphaFactor: Float = 1.0f // 동적 투명도 조절용
    
    // 조이스틱의 기울기 (-1.0 ~ 1.0)
    var horizontalPercent: Float = 0f
    var verticalPercent: Float = 0f

    private val outerPaint = Paint().apply {
        color = Color.parseColor("#11000000") // 더 투명하게 조정
        style = Paint.Style.FILL
        isAntiAlias = true
    }
    
    private val strokePaint = Paint().apply {
        color = Color.parseColor("#22FFFFFF") // 더 투명하게 조정
        style = Paint.Style.STROKE
        strokeWidth = 4f
        isAntiAlias = true
    }

    private val trackPaint = Paint().apply {
        color = Color.parseColor("#22FFFFFF") // 더 투명하게 조정
        style = Paint.Style.STROKE
        strokeWidth = 2f
        isAntiAlias = true
    }

    private val innerPaint = Paint().apply {
        color = Color.CYAN // 네온 스틱
        alpha = 60 // 100에서 60으로 투명도 강화
        style = Paint.Style.FILL
        setShadowLayer(20f, 0f, 0f, Color.CYAN)
        isAntiAlias = true
    }

    fun draw(canvas: Canvas) {
        val originalAlphaOuter = outerPaint.alpha
        val originalAlphaStroke = strokePaint.alpha
        val originalAlphaTrack = trackPaint.alpha
        val originalAlphaInner = innerPaint.alpha

        // 투명도 적용
        outerPaint.alpha = (originalAlphaOuter * alphaFactor).toInt()
        strokePaint.alpha = (originalAlphaStroke * alphaFactor).toInt()
        trackPaint.alpha = (originalAlphaTrack * alphaFactor).toInt()
        innerPaint.alpha = (originalAlphaInner * alphaFactor).toInt()

        // 1. 원형 하우징(배경) 그리기
        canvas.drawCircle(centerX, centerY, outerRadius, outerPaint)
        canvas.drawCircle(centerX, centerY, outerRadius, strokePaint)

        // 2. 이동 축 가이드 라인 그리기
        if (isHorizontal) {
            canvas.drawLine(centerX - outerRadius + 20f, centerY, centerX + outerRadius - 20f, centerY, trackPaint)
        } else {
            canvas.drawLine(centerX, centerY - outerRadius + 20f, centerX, centerY + outerRadius - 20f, trackPaint)
        }

        // 3. 조종 스틱 그리기
        canvas.drawCircle(stickX, stickY, stickRadius, innerPaint)

        // 알파값 복구
        outerPaint.alpha = originalAlphaOuter
        strokePaint.alpha = originalAlphaStroke
        trackPaint.alpha = originalAlphaTrack
        innerPaint.alpha = originalAlphaInner
    }

    fun update(touchX: Float, touchY: Float) {
        if (isHorizontal) {
            // 가로축으로만 제한, 원형 경계를 넘지 않도록 설정
            val limit = outerRadius - stickRadius
            stickX = touchX.coerceIn(centerX - limit, centerX + limit)
            stickY = centerY
            horizontalPercent = (stickX - centerX) / limit
            verticalPercent = 0f
        } else {
            // 세로축으로만 제한
            val limit = outerRadius - stickRadius
            stickX = centerX
            stickY = touchY.coerceIn(centerY - limit, centerY + limit)
            verticalPercent = (stickY - centerY) / limit
            horizontalPercent = 0f
        }
    }

    fun reposition(newX: Float, newY: Float) {
        centerX = newX
        centerY = newY
        stickX = newX
        stickY = newY
        horizontalPercent = 0f
        verticalPercent = 0f
    }

    fun reset() {
        stickX = centerX
        stickY = centerY
        horizontalPercent = 0f
        verticalPercent = 0f
        isPressed = false
    }
}
