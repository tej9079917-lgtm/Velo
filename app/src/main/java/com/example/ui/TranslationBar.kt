package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.GeminiPageTranslator
import com.example.browser.PageTranslationStatus
import com.example.browser.TabTranslationState
import com.example.ui.theme.ShieldEmerald

@Composable
fun TranslationBar(
    state: TabTranslationState,
    onSelectTargetLanguage: (String) -> Unit,
    onTranslateNow: (String) -> Unit,
    onToggleDisplayMode: (showTranslated: Boolean) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var langMenuExpanded by remember { mutableStateOf(false) }
    val selectedLang = remember(state.targetLanguageCode) {
        GeminiPageTranslator.findLanguage(state.targetLanguageCode)
    }

    AnimatedVisibility(visible = state.isBarOpen, modifier = modifier) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = 0.75.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                )
                .testTag("inline_translation_bar")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .background(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                RoundedCornerShape(10.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Translate,
                            contentDescription = "Gemini webpage translator",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    // Source -> Target Language Selector Pill
                    Box {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .height(36.dp)
                                .clickable { langMenuExpanded = true }
                                .testTag("translate_language_picker")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                val prefix = if (state.detectedSourceLanguage.isNotBlank()) {
                                    "${state.detectedSourceLanguage} → "
                                } else {
                                    "To "
                                }
                                Text(
                                    text = "$prefix${selectedLang.displayName}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(
                                    imageVector = Icons.Default.ArrowDropDown,
                                    contentDescription = "Select target language",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = langMenuExpanded,
                            onDismissRequest = { langMenuExpanded = false }
                        ) {
                            GeminiPageTranslator.SUPPORTED_LANGUAGES.forEach { lang ->
                                val isCurrent = lang.code.equals(selectedLang.code, ignoreCase = true)
                                DropdownMenuItem(
                                    text = {
                                        Text("${lang.displayName} (${lang.nativeLabel})")
                                    },
                                    trailingIcon = if (isCurrent) {
                                        {
                                            Icon(
                                                Icons.Default.Check,
                                                contentDescription = null,
                                                tint = ShieldEmerald,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    } else null,
                                    onClick = {
                                        langMenuExpanded = false
                                        onSelectTargetLanguage(lang.code)
                                        onTranslateNow(lang.code)
                                    },
                                    modifier = Modifier.testTag("translate_lang_opt_${lang.code}")
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    // Instant Original / Translated Segmented Toggle OR Translate Trigger
                    when (state.status) {
                        PageTranslationStatus.TRANSLATED,
                        PageTranslationStatus.SHOWING_ORIGINAL -> {
                            val showingTranslated = state.status == PageTranslationStatus.TRANSLATED
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        color = if (!showingTranslated) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceVariant,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .clickable { onToggleDisplayMode(false) }
                                            .testTag("translate_show_original_button")
                                    ) {
                                        Text(
                                            text = "Original",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (!showingTranslated) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                        )
                                    }
                                    Surface(
                                        color = if (showingTranslated) ShieldEmerald
                                        else MaterialTheme.colorScheme.surfaceVariant,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .clickable { onToggleDisplayMode(true) }
                                            .testTag("translate_show_translated_button")
                                    ) {
                                        Text(
                                            text = "Translated",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (showingTranslated) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }

                        PageTranslationStatus.ERROR -> {
                            TextButton(
                                onClick = { onTranslateNow(selectedLang.code) },
                                modifier = Modifier.testTag("translate_retry_button")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Retry")
                            }
                        }

                        PageTranslationStatus.IDLE -> {
                            TextButton(
                                onClick = { onTranslateNow(selectedLang.code) },
                                modifier = Modifier.testTag("translate_start_button")
                            ) {
                                Text("Translate")
                            }
                        }

                        PageTranslationStatus.EXTRACTING,
                        PageTranslationStatus.TRANSLATING -> {
                            Text(
                                text = if (state.totalBlocks > 0) {
                                    "${state.translatedBlocks}/${state.totalBlocks}"
                                } else {
                                    "Scanning..."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.size(40.dp).testTag("translate_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close translation bar",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // Live progress indicator while translating
                if (state.status == PageTranslationStatus.EXTRACTING ||
                    state.status == PageTranslationStatus.TRANSLATING
                ) {
                    if (state.totalBlocks > 0) {
                        LinearProgressIndicator(
                            progress = {
                                (state.translatedBlocks.toFloat() / state.totalBlocks.toFloat()).coerceIn(0.08f, 1f)
                            },
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(99.dp))
                        )
                    } else {
                        LinearProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(99.dp))
                        )
                    }
                }

                // Transparent AI error message if translation fails
                if (state.status == PageTranslationStatus.ERROR && !state.errorMessage.isNullOrBlank()) {
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("translate_error_text")
                    )
                }
            }
        }
    }
}
