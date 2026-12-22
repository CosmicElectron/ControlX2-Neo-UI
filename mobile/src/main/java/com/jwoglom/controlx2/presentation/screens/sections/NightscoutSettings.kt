package com.jwoglom.controlx2.presentation.screens.sections

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.History
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxIconButton
import com.jwoglom.controlx2.presentation.design.CxNotices
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxRow
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxRowTextInset
import com.jwoglom.controlx2.presentation.design.CxSectionTitle
import com.jwoglom.controlx2.presentation.design.CxSwitchRow
import com.jwoglom.controlx2.presentation.design.CxTextField
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.design.onSoft
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.NS_INTERVAL_MAX
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.NS_INTERVAL_MIN
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.NS_LOOKBACK_MAX
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.NS_LOOKBACK_MIN
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.NumberCheck
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.NumberDialog
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.UrlCheck
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.checkNightscoutInterval
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.checkNightscoutLookback
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.checkNightscoutUrl
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.dataSummary
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.describe
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.titleOf
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.effectivePumpSid
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.intervalWords
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.isComplete
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.nightscoutState
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.urlHint
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncConfig
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncStatusStore
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncWorker
import com.jwoglom.controlx2.sync.nightscout.ProcessorType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Nightscout: switch the upload on, say where to, choose what is sent and how often, and see what came of the last try.
 * What is stored, and what is sent, is exactly what it was.
 */
@Composable
fun NightscoutSettings(
    innerPadding: PaddingValues = PaddingValues(),
    @Suppress("UNUSED_PARAMETER") navController: NavHostController? = null,
    pumpSid: Int = 0,
    navigateBack: () -> Unit = {},
    now: () -> Instant = { Instant.now() },
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("controlx2", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val inPicture = LocalInspectionMode.current
    val sid = effectivePumpSid(pumpSid, Prefs(context).currentPumpSid())

    var config by remember { mutableStateOf(NightscoutSyncConfig.load(prefs)) }
    var status by remember { mutableStateOf(NightscoutSyncStatusStore.load(prefs)) }
    var sending by remember { mutableStateOf(false) }
    var sendNote by remember { mutableStateOf<String?>(null) }
    var editInterval by rememberSaveable { mutableStateOf(false) }
    var editLookback by rememberSaveable { mutableStateOf(false) }

    // What is typed stays when the phone is turned, and is only kept when "Save" is pressed.
    var urlDraft by rememberSaveable { mutableStateOf(config.nightscoutUrl) }
    var secretDraft by rememberSaveable { mutableStateOf(config.apiSecret) }
    var secretShown by rememberSaveable { mutableStateOf(false) }

    fun save(new: NightscoutSyncConfig) {
        config = new
        NightscoutSyncConfig.save(prefs, new)
    }

    // The worker writes its result into the preferences. Look there now and then, so the page does not go stale.
    LaunchedEffect(inPicture) {
        while (!inPicture) {
            delay(5000)
            status = NightscoutSyncStatusStore.load(prefs)
        }
    }

    val state = nightscoutState(config, status, now())
    val urlCheck = checkNightscoutUrl(urlDraft)
    val secretClean = secretDraft.trim()
    val addressChanged = urlCheck is UrlCheck.Valid && urlCheck.stored != config.nightscoutUrl ||
        urlCheck is UrlCheck.Empty && config.nightscoutUrl.isNotEmpty() ||
        secretClean != config.apiSecret
    val canSave = urlCheck !is UrlCheck.Bad && addressChanged

    CxPage(title = "Nightscout", onBack = navigateBack, innerPadding = innerPadding, showsLink = false) {
        item {
            CxBanner(
                title = state.title,
                text = state.detail,
                tone = state.tone,
                icon = Icons.Rounded.CloudSync,
            ) {
                if (sendNote != null) {
                    androidx.compose.material3.Text(
                        sendNote!!,
                        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                        color = state.tone.onSoft(),
                    )
                }
                if (config.enabled && isComplete(config)) {
                    CxButton(
                        if (sending) "Sending" else "Send now",
                        onClick = {
                            sending = true
                            sendNote = null
                            val before = status
                            scope.launch {
                                NightscoutSyncWorker.getInstance(context, prefs, sid).syncNow()
                                // The upload runs in the background. Wait for it to write its answer.
                                var waited = 0
                                while (waited < 40 && !inPicture) {
                                    delay(1000)
                                    waited++
                                    val s = NightscoutSyncStatusStore.load(prefs)
                                    if (s != before) break
                                }
                                status = NightscoutSyncStatusStore.load(prefs)
                                sendNote = if (status == before) "No answer yet. The upload may still be running." else null
                                sending = false
                            }
                        },
                        style = CxButtonStyle.TONAL,
                        enabled = !sending,
                        busy = sending,
                        icon = Icons.Rounded.Refresh,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        item {
            CxRowCard {
                CxSwitchRow(
                    title = "Send data to Nightscout",
                    subtitle = if (config.enabled) "On. Pump data goes to your Nightscout site in the background."
                    else "Off. Nothing is sent. Switching it on starts the uploads.",
                    checked = config.enabled,
                    icon = Icons.Rounded.CloudSync,
                    tone = if (config.enabled) CxTone.ACCENT else CxTone.NEUTRAL,
                    onCheckedChange = { on ->
                        save(config.copy(enabled = on))
                        if (on) {
                            NightscoutSyncWorker.startIfEnabled(context, prefs, sid)
                            CxNotices.show("Nightscout upload is on")
                        } else {
                            NightscoutSyncWorker.stopIfRunning()
                            CxNotices.show("Nightscout upload is off")
                        }
                        status = NightscoutSyncStatusStore.load(prefs)
                    },
                )
            }
        }

        if (sid <= 0) item {
            CxBanner(
                "No pump yet",
                text = "Uploads start once the pump has connected at least once.",
                tone = CxTone.WARNING,
            )
        }

        item {
            CxSectionTitle("Your Nightscout site")
            CxCard(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CxTextField(
                    label = "Address",
                    value = urlDraft,
                    onValueChange = { urlDraft = it },
                    placeholder = "https://yourname.example.com",
                    hint = urlHint(urlCheck) ?: "The web address of your Nightscout site.",
                    isError = urlCheck is UrlCheck.Bad,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                )
                CxTextField(
                    label = "API secret",
                    value = secretDraft,
                    onValueChange = { secretDraft = it },
                    hint = if (secretClean.isEmpty() && urlDraft.isNotBlank()) "Needed before anything can be sent."
                    else "The API_SECRET of your Nightscout site. It is kept on this phone and sent with each upload.",
                    visualTransformation = if (secretShown) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    trailingIcon = {
                        CxIconButton(
                            if (secretShown) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            if (secretShown) "Hide the secret" else "Show the secret",
                            onClick = { secretShown = !secretShown },
                        )
                    },
                )
                CxButton(
                    "Save address and secret",
                    onClick = {
                        val stored = (urlCheck as? UrlCheck.Valid)?.stored ?: ""
                        save(config.copy(nightscoutUrl = stored, apiSecret = secretClean))
                        urlDraft = stored
                        secretDraft = secretClean
                        CxNotices.show("Saved")
                    },
                    style = CxButtonStyle.PRIMARY,
                    enabled = canSave,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        item {
            CxSectionTitle("What is sent", trailing = {
                androidx.compose.material3.Text(
                    dataSummary(config.enabledProcessors),
                    style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                    color = com.jwoglom.controlx2.presentation.theme.Cx.colors.textMuted,
                )
            })
            CxRowCard {
                ProcessorType.values().forEachIndexed { i, type ->
                    if (i > 0) CxDivider(inset = 16.dp)
                    CxSwitchRow(
                        title = titleOf(type),
                        subtitle = describe(type),
                        checked = type in config.enabledProcessors,
                        onCheckedChange = { on ->
                            save(config.copy(enabledProcessors = if (on) config.enabledProcessors + type else config.enabledProcessors - type))
                        },
                    )
                }
            }
            if (config.enabledProcessors.isEmpty()) {
                CxBanner("Nothing is selected", text = "Nothing will be uploaded until you switch at least one kind on.", tone = CxTone.WARNING)
            }
        }

        item {
            CxSectionTitle("How often")
            CxRowCard {
                CxRow(
                    title = "Upload",
                    subtitle = "How long to wait between uploads",
                    value = intervalWords(config.syncIntervalMinutes),
                    icon = Icons.Rounded.Schedule,
                    onClick = { editInterval = true },
                )
                CxDivider(inset = CxRowTextInset)
                CxRow(
                    title = "First upload goes back",
                    subtitle = "How much older data is sent the first time",
                    value = "${config.initialLookbackHours} h",
                    icon = Icons.Rounded.History,
                    onClick = { editLookback = true },
                )
            }
        }
    }

    if (editInterval) NumberDialog(
        title = "Time between uploads",
        text = "Shorter is fresher but uses more battery and data.",
        label = "Minutes between uploads",
        unit = "min",
        initial = config.syncIntervalMinutes.toString(),
        help = "From $NS_INTERVAL_MIN to $NS_INTERVAL_MAX minutes.",
        error = { (checkNightscoutInterval(it) as? NumberCheck.Bad)?.words },
        icon = Icons.Rounded.Schedule,
        onSave = { text ->
            (checkNightscoutInterval(text) as? NumberCheck.Ok)?.let { ok ->
                save(config.copy(syncIntervalMinutes = ok.value))
                // Restart the worker with the new interval
                if (config.enabled) {
                    NightscoutSyncWorker.stopIfRunning()
                    NightscoutSyncWorker.startIfEnabled(context, prefs, sid)
                }
                editInterval = false
            }
        },
        onClose = { editInterval = false },
    )

    if (editLookback) NumberDialog(
        title = "First upload goes back",
        text = "When uploads begin, this much of the pump's older history is sent too.",
        label = "Hours to go back",
        unit = "h",
        initial = config.initialLookbackHours.toString(),
        help = "From $NS_LOOKBACK_MIN to $NS_LOOKBACK_MAX hours.",
        error = { (checkNightscoutLookback(it) as? NumberCheck.Bad)?.words },
        icon = Icons.Rounded.History,
        onSave = { text ->
            (checkNightscoutLookback(text) as? NumberCheck.Ok)?.let { ok ->
                save(config.copy(initialLookbackHours = ok.value))
                editLookback = false
            }
        },
        onClose = { editLookback = false },
    )
}

@androidx.compose.ui.tooling.preview.Preview
@Composable
internal fun NightscoutSettingsPreview() = com.jwoglom.controlx2.presentation.screens.CxPreview {
    NightscoutSettings(pumpSid = 789)
}
