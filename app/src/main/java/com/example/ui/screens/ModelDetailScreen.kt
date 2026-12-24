package com.example.ui.screens

import android.graphics.PointF
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.ui.AppIcons
import com.example.data.EdgeModel
import com.example.data.SampleAsset
import com.example.data.TextAlignment
import com.example.data.TextInk
import com.example.ui.viewmodel.MainUiState
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelDetailScreen(
    model: EdgeModel,
    uiState: MainUiState,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onImportPhotoUri: (android.net.Uri) -> Unit,
    onSelectSample: (SampleAsset) -> Unit,
    onSliderChange: (String, Float) -> Unit,
    onSelectPreset: (String) -> Unit,
    onToggleBackgroundLock: (Boolean) -> Unit,
    onToggleOverlay: () -> Unit,
    onToggleCompare: () -> Unit,
    onBrushStrokeStart: (PointF) -> Unit,
    onBrushStrokePoint: (PointF) -> Unit,
    onClearBrush: () -> Unit,
    onTapPoint: (PointF) -> Unit,
    onManualRun: () -> Unit,
    onSelectTextRegion: (Int) -> Unit,
    onChangeReplacementText: (String) -> Unit,
    onChangeTextAlignment: (TextAlignment) -> Unit,
    onChangeTextInk: (TextInk) -> Unit,
    onChangeTextScale: (Float) -> Unit,
    onApplyTextEdits: () -> Unit,
    onResetTextEdits: () -> Unit,
    onSaveResult: suspend () -> Boolean,
    onShareResult: suspend (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedTab by rememberSaveable(model.id) { mutableIntStateOf(0) }
    val isFavorite = model.id in uiState.favoriteIds

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onImportPhotoUri(uri)
        }
    }

    val launchPicker = {
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    val handleSave = {
        scope.launch {
            val ok = onSaveResult()
            Toast.makeText(
                context,
                context.getString(if (ok) R.string.saved_to_gallery else R.string.save_failed),
                Toast.LENGTH_SHORT,
            ).show()
        }
        Unit
    }

    val handleShare = {
        scope.launch {
            onShareResult(context.getString(R.string.share_chooser_title))
        }
        Unit
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("detail_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.nav_back_desc),
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = model.taskTitle,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "参考：${model.modelName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier.testTag("detail_fav_button"),
                    ) {
                        Icon(
                            imageVector = if (isFavorite) AppIcons.BookmarkFilled else AppIcons.BookmarkBorder,
                            contentDescription = if (isFavorite) "取消收藏" else "收藏模型",
                            tint = if (isFavorite) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            val isExpanded = maxWidth >= 840.dp
            if (isExpanded) {
                // Canonical tablet/foldable split view: Workbench + Core Usage Guide side by side
                Row(modifier = Modifier.fillMaxSize()) {
                    WorkbenchTab(
                        model = model,
                        uiState = uiState,
                        onImportPhotoClick = launchPicker,
                        onSelectSample = onSelectSample,
                        onSliderChange = onSliderChange,
                        onSelectPreset = onSelectPreset,
                        onToggleBackgroundLock = onToggleBackgroundLock,
                        onToggleOverlay = onToggleOverlay,
                        onToggleCompare = onToggleCompare,
                        onBrushStrokeStart = onBrushStrokeStart,
                        onBrushStrokePoint = onBrushStrokePoint,
                        onClearBrush = onClearBrush,
                        onTapPoint = onTapPoint,
                        onManualRun = onManualRun,
                        onSelectTextRegion = onSelectTextRegion,
                        onChangeReplacementText = onChangeReplacementText,
                        onChangeTextAlignment = onChangeTextAlignment,
                        onChangeTextInk = onChangeTextInk,
                        onChangeTextScale = onChangeTextScale,
                        onApplyTextEdits = onApplyTextEdits,
                        onResetTextEdits = onResetTextEdits,
                        onSaveResult = handleSave,
                        onShareResult = handleShare,
                        modifier = Modifier
                            .weight(1.1f)
                            .fillMaxHeight(),
                    )
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ModelGuideTab(
                        model = model,
                        darkTheme = uiState.darkTheme,
                        modifier = Modifier
                            .weight(0.9f)
                            .fillMaxHeight(),
                    )
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    PrimaryTabRow(
                        selectedTabIndex = selectedTab,
                        containerColor = MaterialTheme.colorScheme.background,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Tab(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            text = { Text(stringResource(R.string.tab_workbench)) },
                            modifier = Modifier.testTag("tab_workbench"),
                        )
                        Tab(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            text = { Text(stringResource(R.string.tab_guide)) },
                            modifier = Modifier.testTag("tab_guide"),
                        )
                    }

                    if (selectedTab == 0) {
                        WorkbenchTab(
                            model = model,
                            uiState = uiState,
                            onImportPhotoClick = launchPicker,
                            onSelectSample = onSelectSample,
                            onSliderChange = onSliderChange,
                            onSelectPreset = onSelectPreset,
                            onToggleBackgroundLock = onToggleBackgroundLock,
                            onToggleOverlay = onToggleOverlay,
                            onToggleCompare = onToggleCompare,
                            onBrushStrokeStart = onBrushStrokeStart,
                            onBrushStrokePoint = onBrushStrokePoint,
                            onClearBrush = onClearBrush,
                            onTapPoint = onTapPoint,
                            onManualRun = onManualRun,
                            onSelectTextRegion = onSelectTextRegion,
                            onChangeReplacementText = onChangeReplacementText,
                        onChangeTextAlignment = onChangeTextAlignment,
                        onChangeTextInk = onChangeTextInk,
                        onChangeTextScale = onChangeTextScale,
                            onApplyTextEdits = onApplyTextEdits,
                            onResetTextEdits = onResetTextEdits,
                            onSaveResult = handleSave,
                            onShareResult = handleShare,
                        )
                    } else {
                        ModelGuideTab(
                            model = model,
                            darkTheme = uiState.darkTheme,
                        )
                    }
                }
            }
        }
    }
}
