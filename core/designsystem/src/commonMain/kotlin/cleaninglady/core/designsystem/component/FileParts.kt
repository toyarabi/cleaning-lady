package cleaninglady.core.designsystem.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.icon.ClIcons

/**
 * 34dp file-type icon: a page on a grey tile with a coloured [label] strip ("PDF"). The same page
 * for every type; only the strip's [color] and text change. Generic, not vendor logos.
 */
@Composable
fun FileTypeIcon(label: String, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(34.dp).clip(ClShapes.Row).background(ClColors.Background)) {
        Image(rememberVectorPainter(if (ClColors.isDark) ClIcons.FilePageDark else ClIcons.FilePage), contentDescription = null, modifier = Modifier.offset(6.dp, 4.dp).size(22.dp, 26.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 7.sp,
            lineHeight = 9.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.02.em,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier
                .offset(5.dp, 17.dp)
                .height(9.dp)
                .widthIn(min = 14.dp)
                .clip(ClShapes.Dot)
                .background(color)
                .padding(horizontal = 2.dp),
        )
    }
}

/**
 * Compact outline button showing a SHA-256 as "8b41e3…07d2". Click copies the full hash; for a
 * moment the button turns accent and the copy icon becomes a check (same width).
 */
@Composable
fun HashButton(sha256: String, modifier: Modifier = Modifier) {
    CopyButton(sha256, "Click to copy full SHA-256", modifier, height = 26.dp) { copied ->
        Text(shortHash(sha256), style = CleaningLadyTheme.typography.monoTiny, color = if (copied) ClColors.AccentDark else ClColors.TextMuted)
        if (copied) {
            Icon(ClIcons.Check, contentDescription = "Copied", tint = ClColors.Accent, modifier = Modifier.size(12.dp))
        } else {
            Icon(ClIcons.Copy, contentDescription = null, tint = ClColors.IconMuted, modifier = Modifier.size(12.dp))
        }
    }
}

/** First 6 and last 4 characters: "8b41e3…07d2". */
fun shortHash(sha256: String): String =
    if (sha256.length <= 10) sha256 else "${sha256.take(6)}…${sha256.takeLast(4)}"
