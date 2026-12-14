package cleaninglady.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.component.ClButtonSize
import cleaninglady.core.designsystem.component.ClDivider
import cleaninglady.core.designsystem.component.ClSegmentedControl
import cleaninglady.core.designsystem.component.ClSelect
import cleaninglady.core.designsystem.component.ClSwitch
import cleaninglady.core.designsystem.component.ClTab
import cleaninglady.core.designsystem.component.ClTextField
import cleaninglady.core.designsystem.component.ClVerticalScrollbar
import cleaninglady.core.designsystem.component.PrimaryButton
import cleaninglady.core.designsystem.component.SecondaryButton
import cleaninglady.core.designsystem.component.Segment
import cleaninglady.core.designsystem.component.Spinner
import cleaninglady.core.designsystem.component.bottomLine
import cleaninglady.core.designsystem.component.topLine
import cleaninglady.core.designsystem.icon.ClIcons
import cleaninglady.core.model.ExtractionMethod
import cleaninglady.core.model.OcrImageQuality

/** Design screen 5: "Settings" with a tab row in a white header, the tab's form below. */
@Composable
fun SettingsScreen(state: SettingsState, onAction: (SettingsAction) -> Unit, modifier: Modifier = Modifier) {
    val scrollState = rememberScrollState()
    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(scrollState)) {
            Header(state.tab, onSelect = { onAction(SettingsAction.SelectTab(it)) })
            Column(
                Modifier.padding(start = 32.dp, end = 32.dp, top = 28.dp, bottom = 40.dp).widthIn(max = 560.dp),
                verticalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                when (state.tab) {
                    SettingsTab.OLLAMA -> OllamaTab(state, onAction)
                    SettingsTab.EXTRACTION -> ExtractionTab(state, onAction)
                    SettingsTab.CLASSIFICATION -> ClassificationTab(state, onAction)
                }
                SaveRow(state, onAction)
            }
        }
        ClVerticalScrollbar(scrollState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
private fun Header(selected: SettingsTab, onSelect: (SettingsTab) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(ClColors.Surface)
            .bottomLine(ClColors.Border)
            .padding(start = 32.dp, end = 32.dp, top = 24.dp),
    ) {
        Column(Modifier.widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(
                "Settings",
                style = CleaningLadyTheme.typography.headline.copy(fontSize = 24.sp, lineHeight = 30.sp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                for (tab in SettingsTab.entries) ClTab(tab.label, tab == selected, onClick = { onSelect(tab) }, Modifier.height(40.dp), horizontalPadding = 4.dp)
            }
        }
    }
}

@Composable
private fun OllamaTab(state: SettingsState, onAction: (SettingsAction) -> Unit) {
    Section("Server", "Text extraction and classification run on this Ollama server: on this machine or one on your network. Files are sent only to it.") {
        Field("Ollama URL", error = state.urlError) {
            ClTextField(
                value = state.draft.url,
                onValueChange = { onAction(SettingsAction.UrlChanged(it)) },
                isError = state.urlError != null,
            )
        }
        Field(
            "API key",
            error = state.apiKeyError,
            hint = "Kept in the macOS Keychain (on other systems, only until the app quits). Only if the server asks for one. Sent only to this URL; changing the URL clears it.",
        ) {
            ClTextField(
                value = state.draft.apiKey,
                onValueChange = { onAction(SettingsAction.ApiKeyChanged(it)) },
                isError = state.apiKeyError != null,
                placeholder = "None",
                visualTransformation = PasswordVisualTransformation(),
                enabled = true, // Key is always editable (file or Keychain)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            SecondaryButton(
                "Test connection",
                onClick = { onAction(SettingsAction.TestConnection) },
                size = ClButtonSize.Small,
                contentPadding = PaddingValues(horizontal = 14.dp),
            )
            ConnectionLine(state.connection)
        }
    }
    ClDivider()
    Section("Models") {
        Field("OCR model", hint = "Reads text from images and scanned pages.") {
            ClSelect(
                value = state.draft.ocrModel,
                options = state.ocrModels,
                onSelect = { onAction(SettingsAction.OcrModelChanged(it)) },
            )
        }
        Field("Classification model", hint = "Runs DocumentClassifier to sort documents by type.") {
            ClSelect(
                value = state.draft.classificationModel,
                options = state.classificationModels,
                onSelect = { onAction(SettingsAction.ClassificationModelChanged(it)) },
            )
        }
    }
}

/** The extractors in run order, with what they read and the library doing it. */
private val Extractors = listOf(
    ExtractorRow(ExtractionMethod.PDF_TEXT_LAYER, "PDF text layer", "Text already stored in PDFs. Exact and fast.", "PDFBox"),
    ExtractorRow(ExtractionMethod.PDF_OCR, "PDF OCR", "Reads scanned PDF pages with the OCR model.", "PDFBox + GLM-OCR"),
    ExtractorRow(ExtractionMethod.OFFICE_DOCUMENT, "Office documents", "Word, Excel, PowerPoint, OpenDocument.", "Apache Tika"),
    ExtractorRow(ExtractionMethod.PLAIN_TEXT, "Plain text", "TXT, Markdown, CSV and similar.", "built-in"),
    ExtractorRow(ExtractionMethod.GLM_OCR, "Image OCR", "PNG, JPEG, GIF, BMP, TIFF, read by the OCR model.", "GLM-OCR"),
)

private class ExtractorRow(val method: ExtractionMethod, val name: String, val description: String, val library: String)

private val Qualities = listOf(
    Segment(OcrImageQuality.STANDARD, OcrImageQuality.STANDARD.label, qualityDetail(OcrImageQuality.STANDARD)),
    Segment(OcrImageQuality.FAST, OcrImageQuality.FAST.label, qualityDetail(OcrImageQuality.FAST)),
)

private fun qualityDetail(quality: OcrImageQuality) = "${quality.maxDpi} dpi · up to ${quality.maxSide} px"

@Composable
private fun ExtractionTab(state: SettingsState, onAction: (SettingsAction) -> Unit) {
    val draft = state.extractionDraft
    Section("Extractors", "Text layer and Office extraction are exact and fast. OCR is slow and can misread.") {
        Column(Modifier.fillMaxWidth().topLine(ClColors.Divider)) {
            for (row in Extractors) {
                val blocked = state.isBlocked(row.method)
                ExtractorLine(row, on = !blocked && draft.isOn(row.method), blocked = blocked) {
                    onAction(SettingsAction.ExtractorToggled(row.method))
                }
            }
        }
    }
    ClDivider()
    val ocrOff = draft.ocrOff
    Section("OCR", if (ocrOff) "OCR is off." else null) {
        Column(Modifier.alpha(if (ocrOff) 0.45f else 1f), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text(
                "Scanned PDFs: OCR reads the first 5 and the last 2 pages. A longer PDF is marked incomplete; " +
                    "its other pages keep only their text layer.",
                style = CleaningLadyTheme.typography.caption.copy(lineHeight = 18.sp),
                color = ClColors.TextSecondary,
            )
            Field("Image quality", hint = "Fast is quicker but can misread small print.") {
                ClSegmentedControl(
                    Qualities,
                    selected = draft.imageQuality,
                    onSelect = { onAction(SettingsAction.ImageQualityChanged(it)) },
                    enabled = !ocrOff,
                )
            }
        }
    }
    Text(
        "Changes apply to files extracted from now on. Files already extracted keep their text.",
        style = CleaningLadyTheme.typography.caption.copy(lineHeight = 18.sp),
        color = ClColors.TextSecondary,
    )
}

/** Name, library and description on the left, the switch on the right, a divider below. */
@Composable
private fun ExtractorLine(row: ExtractorRow, on: Boolean, blocked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .bottomLine(ClColors.Divider)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).alpha(if (blocked) 0.55f else 1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
                Text(row.name, style = CleaningLadyTheme.typography.body, fontWeight = FontWeight.Medium)
                Text(row.library, style = CleaningLadyTheme.typography.monoTiny, color = ClColors.IconMuted)
            }
            Text(row.description, style = CleaningLadyTheme.typography.caption.copy(lineHeight = 18.sp), color = ClColors.TextSecondary)
            if (blocked) {
                Text("Needs PDF text layer", style = CleaningLadyTheme.typography.caption, fontWeight = FontWeight.Medium, color = ClColors.Warning)
            }
        }
        ClSwitch(checked = on, onToggle = onToggle, label = row.name, enabled = !blocked)
    }
}

@Composable
private fun SaveRow(state: SettingsState, onAction: (SettingsAction) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        PrimaryButton(
            "Save",
            onClick = { onAction(SettingsAction.Save) },
            enabled = state.canSave,
            contentPadding = PaddingValues(horizontal = 22.dp),
        )
        if (state.dirty) {
            SecondaryButton(
                "Discard changes",
                onClick = { onAction(SettingsAction.DiscardChanges) },
                contentPadding = PaddingValues(horizontal = 16.dp),
            )
        }
        when {
            state.saveError != null -> StatusText(state.saveError, ClColors.DangerText)
            state.justSaved && !state.dirty -> Checked("Saved", fontSize = 14f)
        }
    }
}

@Composable
internal fun Section(title: String, description: String? = null, spacing: Dp = 14.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = CleaningLadyTheme.typography.titleLarge)
            if (description != null) {
                Text(description, style = CleaningLadyTheme.typography.bodySmall.copy(lineHeight = 20.sp), color = ClColors.TextSecondary)
            }
        }
        content()
    }
}

/** A 13 semibold label above [control], then an [error] in red or else a grey [hint]. */
@Composable
internal fun Field(label: String, error: String? = null, hint: String? = null, control: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = CleaningLadyTheme.typography.caption, fontWeight = FontWeight.SemiBold, color = ClColors.TextMuted)
        control()
        when {
            error != null -> Text(error, style = CleaningLadyTheme.typography.caption, color = ClColors.DangerText)
            hint != null -> Text(hint, style = CleaningLadyTheme.typography.caption, color = ClColors.TextSecondary)
        }
    }
}

@Composable
private fun ConnectionLine(status: ConnectionStatus) {
    when (status) {
        ConnectionStatus.NotTested -> Unit
        ConnectionStatus.Testing -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Spinner()
            StatusText("Connecting…", ClColors.TextSecondary, FontWeight.Normal)
        }
        is ConnectionStatus.Connected -> Checked("Connected · Ollama ${status.version}")
        is ConnectionStatus.Failed -> StatusText(status.message, ClColors.DangerText)
    }
}

/** Accent-dark check mark and [text]: "Connected", "Saved". */
@Composable
private fun Checked(text: String, fontSize: Float = 13.5f) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(ClIcons.Check, contentDescription = null, tint = ClColors.AccentDark, modifier = Modifier.size(14.dp))
        StatusText(text, ClColors.AccentDark, fontSize = fontSize)
    }
}

@Composable
private fun StatusText(text: String, color: Color, weight: FontWeight = FontWeight.Medium, fontSize: Float = 13.5f) {
    Text(text, style = CleaningLadyTheme.typography.caption.copy(fontSize = fontSize.sp), fontWeight = weight, color = color)
}
