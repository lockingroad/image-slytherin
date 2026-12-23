package com.example.core.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.EngineType
import com.example.ui.theme.EngineDspBgDark
import com.example.ui.theme.EngineDspBgLight
import com.example.ui.theme.EngineDspColor
import com.example.ui.theme.EngineHybridBgDark
import com.example.ui.theme.EngineHybridBgLight
import com.example.ui.theme.EngineHybridColor
import com.example.ui.theme.EngineMlKitBgDark
import com.example.ui.theme.EngineMlKitBgLight
import com.example.ui.theme.EngineMlKitColor

@Composable
fun EngineBadge(
    engineType: EngineType,
    darkTheme: Boolean,
    modifier: Modifier = Modifier,
) {
    val (bg, fg, icon) = when (engineType) {
        EngineType.ML_KIT -> Triple(
            if (darkTheme) EngineMlKitBgDark else EngineMlKitBgLight,
            if (darkTheme) Color(0xFF99F6E4) else EngineMlKitColor,
            Icons.Filled.CheckCircle,
        )
        EngineType.HYBRID -> Triple(
            if (darkTheme) EngineHybridBgDark else EngineHybridBgLight,
            if (darkTheme) Color(0xFFDDD6FE) else EngineHybridColor,
            Icons.Filled.Star,
        )
        EngineType.DSP -> Triple(
            if (darkTheme) EngineDspBgDark else EngineDspBgLight,
            if (darkTheme) Color(0xFFFDE68A) else EngineDspColor,
            Icons.Filled.Build,
        )
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = engineType.label,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun FormatChip(
    text: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier,
    ) {
        Box(modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun MetricPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
