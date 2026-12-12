package net.ankio.ai.lib.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.ankio.ai.lib.Ai
import net.ankio.ai.lib.R
import net.ankio.ai.lib.core.ProviderSettings
import net.ankio.ai.lib.core.displayMessage
import net.ankio.ai.lib.provider.AiProviders
import net.ankio.ai.lib.provider.ProviderDef
import net.ankio.ai.local.LocalModelCatalog
import net.ankio.ai.local.LocalModelEntry
import net.ankio.ai.lib.test.AiTest
import net.ankio.ai.lib.test.AiTestResult
import net.ankio.theme.AnkioTheme
import net.ankio.theme.compat.ThemeCard
import net.ankio.theme.compat.ThemeIcon
import net.ankio.theme.compat.ThemeIconButton
import net.ankio.theme.compat.ThemeLinearProgressIndicator
import net.ankio.theme.compat.ThemePrimaryButton
import net.ankio.theme.compat.ThemeSecondaryButton
import net.ankio.theme.compat.ThemeText
import net.ankio.theme.settings.SettingCard
import net.ankio.theme.settings.SettingCardPosition
import net.ankio.theme.settings.SettingInputMode
import net.ankio.theme.settings.ThemeSectionHeader
import net.ankio.theme.settings.ThemeSettingDropdown
import net.ankio.theme.settings.ThemeSettingSlider
import net.ankio.theme.settings.ThemeSettingSwitch
import net.ankio.theme.settings.ThemeSettingTextField
import net.ankio.theme.toast.ThemeToast
import kotlin.math.round

/**
 * AI 提供商配置 Compose 页面。
 *
 * 内部维护表单状态与模型列表缓存，通过 [ai] 读写 [net.ankio.ai.lib.core.AiDataStore]。
 * 滚动由宿主在外层 [Modifier] 上提供（例如 `verticalScroll`）。
 *
 * @param ai [Ai] 实例（已注入 DataStore）。
 * @param providers 可选提供商列表，通常为 [Ai.providers]。
 * @param onOpenCreateKeyUri 打开申请 Key 外链（非空 [ProviderDef.createKeyUri] 时显示按钮）。
 */
@Composable
fun AiSettingsScreen(
    ai: Ai,
    providers: List<ProviderDef>,
    modifier: Modifier = Modifier,
    onOpenCreateKeyUri: (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var settingsState by remember(providers) {
        mutableStateOf(AiSettingsState(providerId = providers.first().id))
    }
    var modelsCache by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }

    val def = providers.firstOrNull { it.id == settingsState.providerId } ?: providers.first()
    val modelItems = modelsCache[settingsState.providerId].orEmpty()
    val providerNames = providers.map { it.displayName }
    val selectedIndex =
        providers.indexOfFirst { it.id == settingsState.providerId }.coerceAtLeast(0)

    val isRefreshingModels = settingsState.testState is AiTestUiState.RefreshingModels

    val invalidMessage = stringResource(R.string.ai_config_invalid)
    val testingMessage = stringResource(
        if (settingsState.visionEnabled) R.string.ai_test_running_vision else R.string.ai_test_running,
    )
    val successMessage = stringResource(
        if (settingsState.visionEnabled) R.string.ai_test_success_vision else R.string.ai_test_success,
    )
    val failedTemplate = stringResource(R.string.ai_test_failed)
    val savedMessage = stringResource(R.string.ai_saved)
    val refreshModelsMessage = stringResource(R.string.ai_refresh_models)
    val refreshModelsFailedTemplate = stringResource(R.string.ai_refresh_models_failed)
    val refreshModelsRunningMessage = stringResource(R.string.ai_refresh_models_running)
    val refreshModelsSuccessTemplate = stringResource(R.string.ai_refresh_models_success)
    val refreshModelsEmptyMessage = stringResource(R.string.ai_refresh_models_empty)
    val proxyPlaceholder = stringResource(R.string.ai_proxy_placeholder)
    val localDownloadFailedTemplate = stringResource(R.string.ai_local_download_failed)
    val localDownloadedLabel = stringResource(R.string.ai_local_downloaded)
    val downloadLabel = stringResource(R.string.ai_download)

    suspend fun loadProviderSettings(providerId: String) {
        val providerDef = providers.firstOrNull { it.id == providerId } ?: providers.first()
        settingsState = AiSettingsState.from(providerDef, ai.settings(providerDef.id), ai.proxy())
            .copy(testState = AiTestUiState.Idle)
    }

    suspend fun persistSettings() {
        val providerDef =
            providers.firstOrNull { it.id == settingsState.providerId } ?: providers.first()
        ai.saveSettings(settingsState.toEffectiveSettings(providerDef))
        ai.saveProxy(settingsState.proxy)
    }

    val modelPopupOptions = remember(modelItems, settingsState.model) {
        buildList {
            if (settingsState.model.isNotBlank()) add(settingsState.model)
            addAll(modelItems.filter { it.isNotBlank() && it != settingsState.model })
        }
    }

    fun refreshModels() {
        val settings = settingsState.toEffectiveSettings(def)
        if (settings.apiKey.isBlank()) {
            settingsState = settingsState.copy(testState = AiTestUiState.Failure(invalidMessage))
            ThemeToast.show(invalidMessage, ThemeToast.Style.Warning)
            return
        }
        scope.launch {
            settingsState = settingsState.copy(testState = AiTestUiState.RefreshingModels)
            ai.saveProxy(settingsState.proxy)
            ai.listModels(settings)
                .onSuccess { models ->
                    modelsCache = modelsCache + (settingsState.providerId to models)
                    when {
                        models.isEmpty() -> {
                            settingsState = settingsState.copy(
                                testState = AiTestUiState.Failure(refreshModelsEmptyMessage),
                            )
                            ThemeToast.show(refreshModelsEmptyMessage, ThemeToast.Style.Warning)
                        }

                        else -> {
                            if (settingsState.model !in models) {
                                settingsState = settingsState.copy(
                                    model = def.defaultModel.takeIf { it in models }
                                        ?: models.first(),
                                )
                            }
                            settingsState = settingsState.copy(
                                testState = AiTestUiState.ModelsRefreshed(models.size),
                            )
                            ThemeToast.show(
                                refreshModelsSuccessTemplate.format(models.size),
                                ThemeToast.Style.Success,
                            )
                        }
                    }
                }
                .onFailure { error ->
                    val message = refreshModelsFailedTemplate.format(error.displayMessage())
                    settingsState = settingsState.copy(testState = AiTestUiState.Failure(message))
                    ThemeToast.show(message, ThemeToast.Style.Error)
                }
        }
    }

    val isLocal = def.id == AiProviders.LOCAL_ID
    val appContext = LocalContext.current.applicationContext
    val llmDir = remember { java.io.File(appContext.filesDir, "llm") }
    var downloadingId by rememberSaveable { mutableStateOf<String?>(null) }
    var downloadProgress by rememberSaveable { mutableStateOf(0f) }

    fun downloadModel(entry: net.ankio.ai.local.LocalModelEntry) {
        if (downloadingId != null) return
        downloadingId = entry.id
        downloadProgress = 0f
        scope.launch {
            val downloader = net.ankio.ai.local.LocalModelDownloader(
                okhttp3.OkHttpClient(),
                llmDir,
            )
            downloader.download(entry) { received, total ->
                downloadProgress = if (total > 0) received.toFloat() / total else 0f
            }.onSuccess {
                // 写回 settingsState 触发重组，行会重新检查文件存在性
                settingsState = settingsState.copy(model = it.absolutePath)
                persistSettings()
                ThemeToast.show(savedMessage, ThemeToast.Style.Success)
            }.onFailure { e ->
                ThemeToast.show(
                    localDownloadFailedTemplate.format(e.displayMessage()),
                    ThemeToast.Style.Error,
                )
            }
            downloadingId = null
        }
    }

    LaunchedEffect(ai, providers) {
        loadProviderSettings(ai.activeProviderId())
    }


    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        // sukiSU 风格：分组内的行零间距连成一张卡片（行间 0.5dp 分隔线），
        // 卡片之间才留间距（见按钮卡片的 padding(top = 12.dp)）。
    ) {
        ThemeSectionHeader(stringResource(R.string.ai_section))

        ThemeSettingDropdown(
            items = providerNames,
            selectedIndex = selectedIndex,
            onSelectedIndexChange = { index ->
                val id = providers[index].id
                scope.launch {
                    ai.switchProvider(id)
                    loadProviderSettings(id)
                }
            },
            title = stringResource(R.string.ai_provider),
            startAction = { SettingIcon(Icons.Filled.SmartToy) },
            position = SettingCardPosition.First,
        )
        if (isLocal) {
            // 本地模型：目录行（下载 / 进度 / 已下载可选择）
            LocalModelRows(
                settingsState = settingsState,
                downloadingId = downloadingId,
                downloadProgress = downloadProgress,
                downloadedLabel = localDownloadedLabel,
                downloadLabel = downloadLabel,
                onDownload = { entry -> downloadModel(entry) },
                onSelect = { entry ->
                    val file = java.io.File(llmDir, "${'$'}{entry.id}.litertlm")
                    settingsState = settingsState.copy(model = file.absolutePath)
                    scope.launch { persistSettings() }
                },
            )
        } else {
                ThemeSettingTextField(
                    value = settingsState.apiUri,
                    onValueChange = { settingsState = settingsState.copy(apiUri = it) },
                    title = stringResource(R.string.ai_api_uri),
                    placeholder = def.defaultApiUri,
                    startAction = { SettingIcon(Icons.Filled.Link) },
                    position = SettingCardPosition.Middle,
                )
                ThemeSettingTextField(
                    value = settingsState.apiKey,
                    onValueChange = { settingsState = settingsState.copy(apiKey = it) },
                    title = stringResource(R.string.ai_api_key),
                    inputMode = SettingInputMode.Password,
                    startAction = { SettingIcon(Icons.Filled.Key) },
                    position = SettingCardPosition.Middle,
                    endAction = if (def.createKeyUri.isNotBlank()) {
                        {
                            ThemeIconButton(
                                onClick = { onOpenCreateKeyUri(def.createKeyUri) },
                            ) {
                                ThemeIcon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = stringResource(R.string.ai_create_key),
                                    tint = AnkioTheme.colorScheme.primary,
                                )
                            }
                        }
                    } else {
                        null
                    },
                )
                ThemeSettingTextField(
                    value = settingsState.model,
                    onValueChange = { settingsState = settingsState.copy(model = it) },
                    title = stringResource(R.string.ai_model),
                    placeholder = def.defaultModel,
                    startAction = { SettingIcon(Icons.Filled.SmartToy) },
                    position = SettingCardPosition.Middle,
                    enabled = !isRefreshingModels,
                    fieldEndAction = {
                        SettingFieldListPopup(
                            options = modelPopupOptions,
                            onSelect = { settingsState = settingsState.copy(model = it) },
                            enabled = !isRefreshingModels,
                        )
                    },
                    endAction = {
                        ThemeIconButton(
                            onClick = { refreshModels() },
                            enabled = !isRefreshingModels,
                        ) {
                            ThemeIcon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = refreshModelsMessage,
                                tint = AnkioTheme.colorScheme.primary,
                            )
                        }
                    },
                )

                val temperatureValue = snapAiTemperature(settingsState.temperature.toFloat())
                ThemeSettingSlider(
                    title = stringResource(R.string.ai_temperature),
                    summary = stringResource(
                        R.string.ai_temperature_summary,
                        ProviderSettings.DEFAULT_TEMPERATURE,
                    ),
                    value = temperatureValue,
                    onValueChange = {
                        settingsState = settingsState.copy(temperature = snapAiTemperature(it).toDouble())
                    },
                    valueRange = AI_TEMPERATURE_MIN..AI_TEMPERATURE_MAX,
                    steps = AI_TEMPERATURE_STEPS,
                    valueLabel = stringResource(R.string.ai_temperature_value, temperatureValue),
                    startAction = { SettingIcon(Icons.Filled.Tune) },
                    position = SettingCardPosition.Middle,
                )

                ThemeSettingSwitch(
                    title = stringResource(R.string.ai_vision_enabled),
                    checked = settingsState.visionEnabled,
                    onCheckedChange = { settingsState = settingsState.copy(visionEnabled = it) },
                    startAction = { SettingIcon(Icons.Filled.Visibility) },
                    position = SettingCardPosition.Middle,
                )
                ThemeSettingTextField(
                    value = settingsState.proxy,
                    onValueChange = { settingsState = settingsState.copy(proxy = it) },
                    title = stringResource(R.string.ai_proxy),
                    summary = stringResource(R.string.ai_proxy_summary),
                    placeholder = proxyPlaceholder,
                    startAction = { SettingIcon(Icons.Filled.VpnLock) },
                    position = SettingCardPosition.Last,
                )
        }

        ThemeCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            shape = RoundedCornerShape(12.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ThemeSecondaryButton(
                        onClick = {
                            val settings = settingsState.toEffectiveSettings(def)
                            if (!isLocal && settings.apiKey.isBlank()) {
                                settingsState = settingsState.copy(
                                    testState = AiTestUiState.Failure(invalidMessage),
                                )
                                return@ThemeSecondaryButton
                            }
                            scope.launch { persistSettings() }
                            settingsState = settingsState.copy(testState = AiTestUiState.Saved)
                        },
                        modifier = Modifier.weight(1f),
                        enabled = !settingsState.isTesting,
                        text = stringResource(R.string.ai_save),
                    )
                    ThemePrimaryButton(
                        onClick = {
                            if (settingsState.isTesting) return@ThemePrimaryButton
                            val settings = settingsState.toEffectiveSettings(def)
                            if (!isLocal && settings.apiKey.isBlank()) {
                                settingsState = settingsState.copy(
                                    testState = AiTestUiState.Failure(invalidMessage),
                                )
                                return@ThemePrimaryButton
                            }
                            scope.launch {
                                settingsState =
                                    settingsState.copy(testState = AiTestUiState.Running)
                                ai.saveProxy(settingsState.proxy)
                                when (val result = AiTest.run(ai, settings)) {
                                    AiTestResult.Success -> {
                                        persistSettings()
                                        settingsState =
                                            settingsState.copy(testState = AiTestUiState.Success)
                                    }

                                    is AiTestResult.Failure -> {
                                        settingsState = settingsState.copy(
                                            testState = AiTestUiState.Failure(
                                                failedTemplate.format(result.message),
                                            ),
                                        )
                                    }
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                        enabled = !settingsState.isTesting,
                        text = stringResource(R.string.ai_test),
                    )
                }

                AiTestResultContent(
                    testState = settingsState.testState,
                    testingMessage = testingMessage,
                    successMessage = successMessage,
                    savedMessage = savedMessage,
                    refreshModelsRunningMessage = refreshModelsRunningMessage,
                    refreshModelsSuccessTemplate = refreshModelsSuccessTemplate,
                )
            }
        }
    }
}

/**
 * 本地模型目录行：未下载显示下载按钮，下载中显示百分比，
 * 已下载显示「已下载」且可点击选择；选中行右侧为 ✓。
 */
@Composable
private fun LocalModelRows(
    settingsState: AiSettingsState,
    downloadingId: String?,
    downloadProgress: Float,
    downloadedLabel: String,
    downloadLabel: String,
    onDownload: (LocalModelEntry) -> Unit,
    onSelect: (LocalModelEntry) -> Unit,
) {
    val context = LocalContext.current
    LocalModelCatalog.MODELS.forEachIndexed { index, entry ->
        val file = java.io.File(context.filesDir, "${'$'}{entry.id}.litertlm")
        val downloaded = file.exists() && file.length() > 0
        val selected = downloaded && settingsState.model == file.absolutePath
        val position = when {
            LocalModelCatalog.MODELS.size == 1 -> SettingCardPosition.Single
            index == 0 -> SettingCardPosition.First
            index == LocalModelCatalog.MODELS.lastIndex -> SettingCardPosition.Last
            else -> SettingCardPosition.Middle
        }
        SettingCard(
            icon = { SettingIcon(Icons.Filled.SmartToy) },
            title = entry.label,
            subtitle = listOf(entry.sizeText(), entry.note)
                .filter { it.isNotBlank() }
                .joinToString(" · "),
            position = position,
            onClick = if (downloaded && !selected) ({ onSelect(entry) }) else null,
            trailing = {
                when {
                    downloadingId == entry.id -> ThemeText(
                        if (downloadProgress < 0) "…"
                        else "${'$'}{(downloadProgress * 100).toInt()}%",
                        AnkioTheme.textStyles.body2,
                        AnkioTheme.colorScheme.primary,
                    )

                    selected -> ThemeText(
                        "✓",
                        AnkioTheme.textStyles.body2,
                        AnkioTheme.colorScheme.primary,
                    )

                    downloaded -> ThemeText(
                        downloadedLabel,
                        AnkioTheme.textStyles.footnote1,
                        AnkioTheme.design.colors.muted,
                    )

                    else -> ThemeIconButton(onClick = { onDownload(entry) }) {
                        ThemeIcon(
                            imageVector = Icons.Filled.Download,
                            contentDescription = downloadLabel,
                            tint = AnkioTheme.colorScheme.primary,
                        )
                    }
                }
            },
        )
    }
}

/** 设置项左侧主题色图标。 */
@Composable
private fun SettingIcon(imageVector: ImageVector) {
    Icon(
        imageVector = imageVector,
        contentDescription = null,
        tint = AnkioTheme.colorScheme.primary,
    )
}

/**
 * 测试结果卡片内容区。
 *
 * @param testState 当前测试/保存状态。
 * @param testingMessage 测试中提示文案。
 * @param successMessage 测试成功文案。
 * @param savedMessage 仅保存成功文案。
 */
@Composable
internal fun AiTestResultContent(
    testState: AiTestUiState,
    testingMessage: String,
    successMessage: String,
    savedMessage: String,
    refreshModelsRunningMessage: String,
    refreshModelsSuccessTemplate: String,
) {
    val idleMessage = stringResource(R.string.ai_test_result_idle)
    val title = stringResource(R.string.ai_test_result_title)

    Column(modifier = Modifier.fillMaxWidth()) {
        ThemeText(
            text = title,
            style = AnkioTheme.textStyles.title4,
            color = AnkioTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(8.dp))
        when (testState) {
            AiTestUiState.Idle -> ThemeText(
                text = idleMessage,
                style = AnkioTheme.textStyles.body2,
                color = AnkioTheme.colorScheme.onSurfaceVariant,
            )

            AiTestUiState.Running,
            AiTestUiState.RefreshingModels,
                -> {
                ThemeLinearProgressIndicator(Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                ThemeText(
                    text = if (testState is AiTestUiState.RefreshingModels) {
                        refreshModelsRunningMessage
                    } else {
                        testingMessage
                    },
                    style = AnkioTheme.textStyles.body2,
                    color = AnkioTheme.colorScheme.primary,
                )
            }

            is AiTestUiState.ModelsRefreshed -> ThemeText(
                text = refreshModelsSuccessTemplate.format(testState.count),
                style = AnkioTheme.textStyles.body2,
                color = AnkioTheme.colorScheme.primary,
            )

            AiTestUiState.Success -> ThemeText(
                text = successMessage,
                style = AnkioTheme.textStyles.body2,
                color = AnkioTheme.colorScheme.primary,
            )

            is AiTestUiState.Failure -> ThemeText(
                text = testState.message,
                style = AnkioTheme.textStyles.body2,
                color = AnkioTheme.colorScheme.error,
            )

            AiTestUiState.Saved -> ThemeText(
                text = savedMessage,
                style = AnkioTheme.textStyles.body2,
                color = AnkioTheme.colorScheme.primary,
            )
        }
    }
}

private const val AI_TEMPERATURE_MIN = 0f
private const val AI_TEMPERATURE_MAX = 2f
private const val AI_TEMPERATURE_STEP = 0.1f
private const val AI_TEMPERATURE_STEPS =
    ((AI_TEMPERATURE_MAX - AI_TEMPERATURE_MIN) / AI_TEMPERATURE_STEP).toInt() - 1

private fun snapAiTemperature(value: Float): Float =
    (round(value / AI_TEMPERATURE_STEP) * AI_TEMPERATURE_STEP)
        .coerceIn(AI_TEMPERATURE_MIN, AI_TEMPERATURE_MAX)
