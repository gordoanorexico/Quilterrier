package com.quilterrier.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.runtime.remember
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import com.quilterrier.app.ui.navigation.NAV_ITEMS
import com.quilterrier.app.ui.navigation.NavBar
import com.quilterrier.app.ui.navigation.NavRail
import com.quilterrier.app.ui.navigation.Navigator
import com.quilterrier.app.ui.navigation.RouteA
import com.quilterrier.app.ui.navigation.RouteA1
import com.quilterrier.app.ui.navigation.RouteB
import com.quilterrier.app.ui.navigation.RouteB1
import com.quilterrier.app.ui.navigation.RouteC
import com.quilterrier.app.ui.navigation.RouteC1
import com.quilterrier.app.ui.navigation.featureASection
import com.quilterrier.app.ui.navigation.featureBSection
import com.quilterrier.app.ui.navigation.featureCSection
import com.quilterrier.app.ui.navigation.rememberListDetailSceneStrategy
import com.quilterrier.app.ui.navigation.rememberResponsiveNavigationSceneDecoratorStrategy
import com.quilterrier.app.ui.theme.QuilterrierTheme
import com.quilterrier.app.ui.utils.rememberNavigationState
import com.quilterrier.app.ui.utils.toEntries

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            QuilterrierTheme {
                SharedTransitionLayout {
                    val navigationState = rememberNavigationState(
                        startRoute = RouteA,
                        topLevelRoutes = setOf(RouteA, RouteB, RouteC)
                    )

                    val navigator = remember(navigationState) { Navigator(navigationState) }

                    val listDetailStrategy = rememberListDetailSceneStrategy<NavKey>()

                    val responsiveNavigationSceneDecoratorStrategy =
                        rememberResponsiveNavigationSceneDecoratorStrategy<NavKey>(
                            navBar = { NavBar(NAV_ITEMS, navigator) },
                            navRail = { NavRail(NAV_ITEMS, navigator) },
                            sharedTransitionScope = this
                        )

                    val entryProvider = entryProvider {
                        featureASection { id -> navigator.navigate(RouteA1(id)) }
                        featureBSection { navigator.navigate(RouteB1) }
                        featureCSection { navigator.navigate(RouteC1) }
                    }

                    NavDisplay(
                        entries = navigationState.toEntries(entryProvider),
                        sceneDecoratorStrategies = listOf(responsiveNavigationSceneDecoratorStrategy),
                        sceneStrategies = listOf(listDetailStrategy),
                        sharedTransitionScope = this,
                        onBack = navigator::goBack
                    )
                }
            }
        }
    }
}