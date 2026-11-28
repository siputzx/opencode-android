package ai.opencode.feature.session

import ai.opencode.core.ui.OpenCodeIcon
import ai.opencode.core.ui.OpenCodePrimaryButton
import ai.opencode.core.ui.OpenCodeSecondaryButton
import ai.opencode.core.ui.OpenCodeSheetHandle
import ai.opencode.core.ui.OpenCodeTextStyles
import ai.opencode.core.ui.OpenCodeTextField
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.core.ui.SFSymbol
import ai.opencode.feature.transcript.markdown.OpenCodeMarkdownBlock
import ai.opencode.feature.transcript.markdown.ui.MarkdownBlocksView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * The `/btw` sheet: a side question and its answer, never a turn in the transcript. The question
 * stays editable for a retry; previous side questions are kept in a short history.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BtwSheet(
    state: BtwState,
    onQuestionChanged: (String) -> Unit,
    onAsk: () -> Unit,
    onRetry: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = OpenCodeTheme.colors.groupedCanvas,
        dragHandle = { OpenCodeSheetHandle() },
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OpenCodeIcon(SFSymbol.BubbleLeftAndBubbleRight, contentDescription = null, size = 22.dp, tint = OpenCodeTheme.colors.secondaryText)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Ask a side question", style = OpenCodeTextStyles.title2.copy(fontWeight = FontWeight.SemiBold), color = OpenCodeTheme.colors.text)
                    Text(
                        "Answered from this conversation without adding a turn to it.",
                        style = OpenCodeTextStyles.subheadline,
                        color = OpenCodeTheme.colors.secondaryText,
                    )
                }
            }
            OpenCodeTextField(
                value = state.question,
                onValueChange = onQuestionChanged,
                enabled = !state.isAsking,
                placeholder = "Ask about this conversation…",
                minLines = 2,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )
            if (state.isAsking) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("Thinking…", style = OpenCodeTextStyles.subheadline, color = OpenCodeTheme.colors.secondaryText)
                }
            }
            state.error?.let { error ->
                Text(error, style = OpenCodeTextStyles.subheadline, color = OpenCodeTheme.colors.destructive)
            }
            state.answer?.takeIf { it.isNotBlank() }?.let { answer ->
                SelectionContainer {
                    MarkdownBlocksView(
                        OpenCodeMarkdownBlock.blocks(answer, inlineCache = null),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    OpenCodeSecondaryButton(onClick = { clipboard.setText(AnnotatedString(answer)) }, modifier = Modifier.weight(1f)) {
                        OpenCodeIcon(SFSymbol.DocOnDoc, contentDescription = null, size = 16.dp)
                        Spacer(Modifier.width(6.dp))
                        Text("Copy answer")
                    }
                    OpenCodeSecondaryButton(onClick = onRetry, modifier = Modifier.weight(1f), enabled = !state.isAsking) {
                        Text("Retry")
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                OpenCodePrimaryButton(
                    onClick = onAsk,
                    enabled = !state.isAsking && state.question.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) { Text(if (state.answer == null) "Ask" else "Ask again") }
                OpenCodeSecondaryButton(onClick = onReset, enabled = !state.isAsking, modifier = Modifier.weight(1f)) {
                    Text("Ask another")
                }
            }
            if (state.history.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text("Earlier side questions", style = OpenCodeTextStyles.headline, color = OpenCodeTheme.colors.text)
                state.history.asReversed().take(5).forEach { entry ->
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(entry.question, style = OpenCodeTextStyles.subheadline.copy(fontWeight = FontWeight.Medium), color = OpenCodeTheme.colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(entry.answer, style = OpenCodeTextStyles.footnote, color = OpenCodeTheme.colors.secondaryText, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            OpenCodeSecondaryButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Close") }
        }
    }
}
