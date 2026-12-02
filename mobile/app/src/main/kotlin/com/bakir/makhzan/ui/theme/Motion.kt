package com.bakir.makhzan.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

/** حركة سريعة وسلسة: منحنى «emphasized» من Material 3 ومدد قصيرة (150–350ms). */
object Motion {
    val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    fun <T> fast(): FiniteAnimationSpec<T> = tween(160, easing = Emphasized)
    fun <T> normal(): FiniteAnimationSpec<T> = tween(260, easing = Emphasized)
    fun <T> slow(): FiniteAnimationSpec<T> = tween(650, easing = Emphasized)

    /** نابض ناعم للأحجام والإزاحات (الضغط، الأقراص المنزلقة). */
    fun <T> soft(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)
    fun <T> snappy(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium)
}
