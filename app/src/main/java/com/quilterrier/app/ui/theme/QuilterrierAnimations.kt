package com.quilterrier.app.ui.theme

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.IntOffset

object QuilterrierAnimations {

    // --- 1. TRANSICIÓN DE PESTAÑAS (TABS) ---
    val tabTransition: AnimatedContentTransitionScope<*>.() -> ContentTransform
        @Composable get() {
            // 1. Leemos el esquema de movimiento de forma segura en el contexto Composable
            val motion = MaterialTheme.motionScheme
            val fadeSpec = motion.fastEffectsSpec<Float>()
            val slideSpec = motion.fastSpatialSpec<IntOffset>()

            // 2. Retornamos la lambda de animación pura (ya sin llamadas directas a MaterialTheme dentro)
            return {
                (fadeIn(animationSpec = fadeSpec) + slideInVertically(animationSpec = slideSpec) { it / 8 })
                    .togetherWith(
                        fadeOut(animationSpec = fadeSpec) + slideOutVertically(animationSpec = slideSpec) { -it / 8 }
                    )
            }
        }

    // --- 2. NAVEGACIÓN PRINCIPAL: ENTER ---
    val navEnterTransition: AnimatedContentTransitionScope<*>.() -> ContentTransform
        @Composable get() {
            val motion = MaterialTheme.motionScheme
            val spatialSpec = motion.fastSpatialSpec<IntOffset>()
            val fadeSpec = motion.fastEffectsSpec<Float>()

            return {
                (slideInHorizontally(animationSpec = spatialSpec) { it / 3 } + fadeIn(animationSpec = fadeSpec))
                    .togetherWith(
                        slideOutHorizontally(animationSpec = spatialSpec) { -it / 4 } + fadeOut(animationSpec = fadeSpec)
                    )
            }
        }

    // --- 3. NAVEGACIÓN PRINCIPAL: POP ---
    val navPopTransition: AnimatedContentTransitionScope<*>.() -> ContentTransform
        @Composable get() {
            val motion = MaterialTheme.motionScheme
            val spatialSpec = motion.fastSpatialSpec<IntOffset>()
            val fadeSpec = motion.fastEffectsSpec<Float>()

            return {
                (slideInHorizontally(animationSpec = spatialSpec) { -it / 4 } + fadeIn(animationSpec = fadeSpec))
                    .togetherWith(
                        slideOutHorizontally(animationSpec = spatialSpec) { it / 3 } + fadeOut(animationSpec = fadeSpec)
                    )
            }
        }
    // --- 4. VISIBILIDAD DE LA BARRA FLOTANTE (TOOLBAR SLIDE) ---
    val toolbarEnterSpec: EnterTransition
        @Composable get() {
            // Al usar expressiveFast() global, defaultSpatialSpec ya es sumamente rápido
            val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
            val fadeSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()

            return fadeIn(animationSpec = fadeSpec) +
                    slideInVertically(animationSpec = spatialSpec) { it }
        }

    val toolbarExitSpec: ExitTransition
        @Composable get() {
            // Para esconder componentes que salen de la vista, fast es ideal
            val spatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<IntOffset>()
            val fadeSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

            return fadeOut(animationSpec = fadeSpec) +
                    slideOutVertically(animationSpec = spatialSpec) { it }
        }
}