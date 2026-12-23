package com.example.ui.screens

import android.graphics.Bitmap
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedFilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.util.QrCodeEngine
import com.example.util.QrSystemActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class QrTemplate(
    val labelRes: Int,
    val iconRes: Int,
    val sample: String,
    val isContact: Boolean = false
)

@Composable
fun CreateScreen(
    draftText: String,
    onDraftChange: (String) -> Unit,
    onSaveToHistory: (String) -> Unit,
    onShowQrOverlay: (String) -> Unit,
    onOpenOverlayTextbox: (String) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var isContactMode by rememberSaveable { mutableStateOf(draftText.trim().lowercase().startsWith("begin:vcard")) }
    var contactName by rememberSaveable { mutableStateOf("") }
    var contactPhone by rememberSaveable { mutableStateOf("") }
    var pendingSaveBitmap by remember { mutableStateOf<Bitmap?>(null) }
    val trimmed = draftText.trim()

    val saveImageLegacyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        val bmp = pendingSaveBitmap
        pendingSaveBitmap = null
        if (uri != null && bmp != null) {
            coroutineScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    QrSystemActions.writeBitmapToUri(context, uri, bmp)
                }
                Toast.makeText(
                    context,
                    context.getString(if (ok) R.string.qr_image_saved else R.string.qr_image_save_failed),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val templates = listOf(
        QrTemplate(R.string.template_url, R.drawable.ic_link, "https://"),
        QrTemplate(R.string.template_text, R.drawable.ic_text_fields, ""),
        QrTemplate(R.string.template_phone, R.drawable.ic_phone, "", isContact = true),
        QrTemplate(R.string.template_email, R.drawable.ic_email, "mailto:")
    )

    val qrBitmap by produceState<Bitmap?>(initialValue = null, trimmed) {
        value = if (trimmed.isEmpty()) {
            null
        } else {
            withContext(Dispatchers.Default) {
                QrCodeEngine.generateQrBitmap(trimmed, sizePx = 720, margin = 2)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.create_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = stringResource(R.string.create_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(
                    onClick = { onOpenOverlayTextbox(draftText) },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("create_open_overlay_textbox_button")
                ) {
                    Icon(painter = painterResource(R.drawable.ic_layers), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Float")
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Quick templates row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                templates.forEach { template ->
                    ElevatedFilterChip(
                        selected = isContactMode && template.isContact,
                        onClick = {
                            if (template.isContact) {
                                isContactMode = true
                                onDraftChange(QrCodeEngine.buildVCardPayload(contactName, contactPhone))
                            } else {
                                isContactMode = false
                                onDraftChange(template.sample)
                            }
                        },
                        label = { Text(stringResource(template.labelRes)) },
                        leadingIcon = {
                            Icon(
                                painter = painterResource(template.iconRes),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag(if (template.isContact) "create_template_phone" else "create_template_${template.labelRes}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (isContactMode) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = contactName,
                        onValueChange = { next ->
                            contactName = next
                            onDraftChange(QrCodeEngine.buildVCardPayload(next, contactPhone))
                        },
                        label = { Text(stringResource(R.string.create_contact_name_label)) },
                        placeholder = { Text(stringResource(R.string.create_contact_name_hint)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        leadingIcon = {
                            Icon(
                                painter = painterResource(R.drawable.ic_person_add),
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        trailingIcon = {
                            if (contactName.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        contactName = ""
                                        onDraftChange(QrCodeEngine.buildVCardPayload("", contactPhone))
                                    }
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_overlay_close),
                                        contentDescription = stringResource(R.string.action_clear)
                                    )
                                }
                            }
                        },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("create_contact_name_input")
                    )

                    OutlinedTextField(
                        value = contactPhone,
                        onValueChange = { next ->
                            contactPhone = next
                            onDraftChange(QrCodeEngine.buildVCardPayload(contactName, next))
                        },
                        label = { Text(stringResource(R.string.create_contact_phone_label)) },
                        placeholder = { Text(stringResource(R.string.create_contact_phone_hint)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        leadingIcon = {
                            Icon(
                                painter = painterResource(R.drawable.ic_phone),
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        trailingIcon = {
                            if (contactPhone.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        contactPhone = ""
                                        onDraftChange(QrCodeEngine.buildVCardPayload(contactName, ""))
                                    }
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_overlay_close),
                                        contentDescription = stringResource(R.string.action_clear)
                                    )
                                }
                            }
                        },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("create_contact_phone_input")
                    )
                }
            } else {
                // Input TextField
                OutlinedTextField(
                    value = draftText,
                    onValueChange = onDraftChange,
                    placeholder = { Text(stringResource(R.string.create_input_hint)) },
                    minLines = 2,
                    maxLines = 5,
                    shape = RoundedCornerShape(18.dp),
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (draftText.isNotEmpty()) {
                                IconButton(
                                    onClick = { onDraftChange("") },
                                    modifier = Modifier.testTag("create_clear_button")
                                ) {
                                    Icon(painter = painterResource(R.drawable.ic_overlay_close), contentDescription = stringResource(R.string.action_clear))
                                }
                            } else {
                                IconButton(
                                    onClick = {
                                        QrSystemActions.readClipboardText(context)?.let { onDraftChange(it) }
                                    },
                                    modifier = Modifier.testTag("create_paste_button")
                                ) {
                                    Icon(painter = painterResource(R.drawable.ic_content_paste), contentDescription = stringResource(R.string.action_paste))
                                }
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_qr_input")
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Live QR Preview Card
            Card(
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.76f)
                            .widthIn(max = 260.dp)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (qrBitmap != null) Color.White else MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val bmp = qrBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = trimmed,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier.padding(12.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_overlay_qr),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                                    modifier = Modifier.size(56.dp)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = stringResource(R.string.create_empty_preview),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }

                    if (trimmed.isNotEmpty()) {
                        val caption = remember(trimmed) { QrCodeEngine.buildQrCaption(trimmed) }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = caption.primary,
                            style = if (caption.secondary != null) {
                                MaterialTheme.typography.titleMedium
                            } else {
                                MaterialTheme.typography.bodySmall
                            },
                            fontFamily = if (caption.secondary != null) null else JetBrainsMonoFontFamily,
                            fontWeight = if (caption.secondary != null) FontWeight.SemiBold else FontWeight.Normal,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                        if (!caption.secondary.isNullOrBlank()) {
                            Text(
                                text = caption.secondary,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = "${QrCodeEngine.detectPayloadType(trimmed)} • ${trimmed.length} chars",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Primary action: Instant screen overlay display
            Button(
                onClick = {
                    if (trimmed.isNotEmpty()) {
                        onSaveToHistory(trimmed)
                        onShowQrOverlay(trimmed)
                    }
                },
                enabled = trimmed.isNotEmpty(),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("create_show_overlay_button")
            ) {
                Icon(painter = painterResource(R.drawable.ic_layers), contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.create_overlay_button), fontWeight = FontWeight.Bold)
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = {
                        if (trimmed.isNotEmpty()) {
                            onSaveToHistory(trimmed)
                            Toast.makeText(
                                context,
                                context.getString(R.string.create_saved_toast),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    enabled = trimmed.isNotEmpty(),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("create_save_history_button")
                ) {
                    Icon(painter = painterResource(R.drawable.ic_bookmark_add), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_save), maxLines = 1)
                }
                FilledTonalButton(
                    onClick = {
                        if (trimmed.isNotEmpty()) {
                            coroutineScope.launch {
                                val labeled = withContext(Dispatchers.Default) {
                                    QrCodeEngine.generateLabeledQrBitmap(trimmed)
                                }
                                if (labeled == null) {
                                    Toast.makeText(context, context.getString(R.string.qr_image_save_failed), Toast.LENGTH_SHORT).show()
                                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    val ok = QrSystemActions.saveQrImageToGallery(context, labeled, trimmed)
                                    Toast.makeText(
                                        context,
                                        context.getString(if (ok) R.string.qr_image_saved else R.string.qr_image_save_failed),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    pendingSaveBitmap = labeled
                                    saveImageLegacyLauncher.launch(QrSystemActions.suggestedQrImageFileName(trimmed))
                                }
                            }
                        }
                    },
                    enabled = trimmed.isNotEmpty(),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("create_save_image_button")
                ) {
                    Icon(painter = painterResource(R.drawable.ic_download), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_save_image), maxLines = 1)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { QrSystemActions.copyToClipboard(context, trimmed) },
                    enabled = trimmed.isNotEmpty(),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("create_copy_button")
                ) {
                    Icon(painter = painterResource(R.drawable.ic_content_copy), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_copy), maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        coroutineScope.launch {
                            val labeled = withContext(Dispatchers.Default) {
                                QrCodeEngine.generateLabeledQrBitmap(trimmed)
                            } ?: qrBitmap
                            if (labeled != null) {
                                QrSystemActions.shareQrBitmap(context, labeled, trimmed)
                            } else {
                                QrSystemActions.shareText(context, trimmed)
                            }
                        }
                    },
                    enabled = trimmed.isNotEmpty(),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("create_share_button")
                ) {
                    Icon(painter = painterResource(R.drawable.ic_share), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_share), maxLines = 1)
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}
