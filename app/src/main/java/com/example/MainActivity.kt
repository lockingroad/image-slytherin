package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.data.EdgeModelCatalog
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ModelDetailScreen
import com.example.ui.theme.EdgeVisionTheme
import com.example.ui.viewmodel.MainViewModel

private const val ROUTE_HOME = "home"
private const val ROUTE_MODEL_DETAIL = "model/{modelId}"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: MainViewModel = viewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val navController = rememberNavController()

            EdgeVisionTheme(darkTheme = uiState.darkTheme) {
                NavHost(
                    navController = navController,
                    startDestination = ROUTE_HOME,
                    enterTransition = {
                        slideInHorizontally(tween(240)) { it / 4 } + fadeIn(tween(240))
                    },
                    exitTransition = { fadeOut(tween(180)) },
                    popEnterTransition = { fadeIn(tween(200)) },
                    popExitTransition = {
                        slideOutHorizontally(tween(220)) { it / 4 } + fadeOut(tween(200))
                    },
                ) {
                    composable(ROUTE_HOME) {
                        HomeScreen(
                            uiState = uiState,
                            allModels = viewModel.allModels,
                            onSearchChange = viewModel::updateSearchQuery,
                            onCategorySelect = viewModel::selectCategory,
                            onToggleFavorite = viewModel::toggleFavorite,
                            onToggleTheme = viewModel::toggleDarkTheme,
                            onOpenModel = { model ->
                                navController.navigate("model/${model.id}")
                            },
                        )
                    }

                    composable(
                        route = ROUTE_MODEL_DETAIL,
                        arguments = listOf(navArgument("modelId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val modelId = backStackEntry.arguments?.getString("modelId").orEmpty()
                        val model = EdgeModelCatalog.findById(modelId)

                        LaunchedEffect(modelId) {
                            if (model != null) {
                                viewModel.openModel(modelId)
                            }
                        }

                        if (model != null) {
                            ModelDetailScreen(
                                model = model,
                                uiState = uiState,
                                onBack = { navController.popBackStack() },
                                onToggleFavorite = { viewModel.toggleFavorite(model.id) },
                                onImportPhotoUri = viewModel::importPhoto,
                                onSelectSample = viewModel::loadSample,
                                onSliderChange = viewModel::updateSlider,
                                onSelectPreset = viewModel::selectPreset,
                                onToggleBackgroundLock = viewModel::toggleBackgroundLock,
                                onToggleOverlay = viewModel::toggleOverlay,
                                onToggleCompare = viewModel::toggleCompare,
                                onBrushStrokeStart = viewModel::startBrushStroke,
                                onBrushStrokePoint = viewModel::appendBrushPoint,
                                onClearBrush = viewModel::clearBrushMask,
                                onTapPoint = viewModel::onCanvasTap,
                                onManualRun = viewModel::triggerManualRun,
                                onSelectTextRegion = viewModel::selectTextRegion,
                                onChangeReplacementText = viewModel::changeReplacementText,
                                onChangeTextAlignment = viewModel::changeTextAlignment,
                                onChangeTextInk = viewModel::changeTextInk,
                                onChangeTextScale = viewModel::changeTextScale,
                                onApplyTextEdits = viewModel::applyTextEdits,
                                onResetTextEdits = viewModel::resetTextEdits,
                                onSaveResult = viewModel::saveCurrentResult,
                                onShareResult = viewModel::shareCurrentResult,
                            )
                        }
                    }
                }
            }
        }
    }
}
