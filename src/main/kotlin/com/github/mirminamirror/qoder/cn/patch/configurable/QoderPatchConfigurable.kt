package com.github.mirminamirror.qoder.cn.patch.configurable

import com.github.mirminamirror.qoder.cn.patch.compat.QoderCosySettingSession
import com.github.mirminamirror.qoder.cn.patch.compat.QoderGatewayProvider
import com.github.mirminamirror.qoder.cn.patch.compat.QoderSettingsGateway
import com.github.mirminamirror.qoder.cn.patch.util.parseCaretColor
import com.github.mirminamirror.qoder.cn.patch.util.toCaretColorHex
import com.intellij.openapi.options.BoundSearchableConfigurable
import com.intellij.openapi.ui.DialogPanel
import com.intellij.ui.ColorPanel
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.Cell
import com.intellij.ui.dsl.builder.MutableProperty
import com.intellij.ui.dsl.builder.Panel
import com.intellij.ui.dsl.builder.Row
import com.intellij.ui.dsl.builder.bindIntValue
import com.intellij.ui.dsl.builder.bindItem
import com.intellij.ui.dsl.builder.bindSelected
import com.intellij.ui.dsl.builder.bindText
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.dsl.builder.selected

/**
 * 补丁插件设置面板，挂载于官方 `qodercn.settings` 节点之下。
 *
 * 仅在真正打开设置页渲染面板时延迟加载官方配置会话，避免 IDE 扫描设置树时过早初始化上游服务；
 * 提交配置后同步推送参数变更至官方语言服务后端。
 */
class QoderPatchConfigurable : BoundSearchableConfigurable(
  ConfigurableBundle.message("configurableDisplayName"),
  "qoder.cn.patch.configurable",
  "com.github.mirminamirror.qoder.cn.patch.configurable.QoderPatchConfigurable",
) {
  
  private val settingsGateway: QoderSettingsGateway = QoderGatewayProvider.settingsGateway
  private var activeSession: QoderCosySettingSession? = null
  
  override fun createPanel(): DialogPanel = panel {
    val patchState = QoderPatchState.getInstance()
    val session = settingsGateway.openSettingSession().also { activeSession = it }
    val settingsModel = QoderCompletionSettingsModel(settingsGateway)
    
    buildPatchGroup(patchState)
    buildCaretHighlightGroup(patchState)
    buildCompletionGroup(session, settingsModel)
  }
  
  override fun apply() {
    super.apply()
    activeSession?.applyToBackend()
  }
  
  override fun disposeUIResources() {
    activeSession = null
    super.disposeUIResources()
  }
  
  private fun Panel.buildPatchGroup(patchState: QoderPatchState) {
    group(ConfigurableBundle.message("patch.group.title")) {
      lateinit var classicCheckBox: Cell<JBCheckBox>
      row {
        classicCheckBox = checkBox(ConfigurableBundle.message("patch.enableClassicCompletion"))
          .bindSelected(patchState::isClassicCompletionEnabled)
      }
      row(ConfigurableBundle.message("patch.autoTriggerDebounceDelay")) {
        spinner(0..QoderPatchState.MAX_AUTO_TRIGGER_DEBOUNCE_DELAY_MS, 50)
          .bindIntValue(patchState::autoTriggerDebounceDelayMs)
          .enabledIf(classicCheckBox.selected)
      }.rowComment(ConfigurableBundle.message("patch.autoTriggerDebounceDelayHint"))
    }
  }
  
  private fun Panel.buildCaretHighlightGroup(patchState: QoderPatchState) {
    group(ConfigurableBundle.message("caret.group.title")) {
      lateinit var caretColorCheckBox: Cell<JBCheckBox>
      row {
        caretColorCheckBox = checkBox(ConfigurableBundle.message("caret.enableColor"))
          .bindSelected(patchState::isCompletionCaretColorEnabled)
      }
      row(ConfigurableBundle.message("caret.color")) {
        cell(ColorPanel())
          .bind(
            { it.selectedColor },
            { panel, color -> panel.selectedColor = color },
            MutableProperty(
              { patchState.completionCaretColorHex.parseCaretColor() },
              { color -> patchState.completionCaretColorHex = color.toCaretColorHex() },
            ),
          )
          .enabledIf(caretColorCheckBox.selected)
      }
      row {
        checkBox(ConfigurableBundle.message("caret.bold"))
          .bindSelected(patchState::isCompletionCaretBold)
          .enabledIf(caretColorCheckBox.selected)
      }
    }
  }
  
  private fun Panel.buildCompletionGroup(
    session: QoderCosySettingSession,
    settingsModel: QoderCompletionSettingsModel,
  ) {
    group(ConfigurableBundle.message("completion.group.title")) {
      lateinit var cloudCheckBox: Cell<JBCheckBox>
      row {
        cloudCheckBox = checkBox(ConfigurableBundle.message("completion.enableCloudModel"))
          .bindSelected(
            { session.isCloudEnabled },
            { session.isCloudEnabled = it },
          )
      }
      row(ConfigurableBundle.message("completion.autoTriggerLength")) {
        bindLengthComboBox(
          options = settingsModel.autoLengthOptions,
          selectedKeyProvider = { settingsModel.currentAutoLengthKey(session) },
          optionApplier = { option -> settingsModel.applyAutoLengthOption(session, option) },
          enabledBy = cloudCheckBox,
        )
      }
      row(ConfigurableBundle.message("completion.manualTriggerLength")) {
        bindLengthComboBox(
          options = settingsModel.manualLengthOptions,
          selectedKeyProvider = { settingsModel.currentManualLengthKey(session) },
          optionApplier = { option -> settingsModel.applyManualLengthOption(session, option) },
          enabledBy = cloudCheckBox,
        )
        label(ConfigurableBundle.message("completion.manualShortcutHint"))
      }
      row {
        checkBox(ConfigurableBundle.message("completion.showInlineWhenIdeCompletion"))
          .bindSelected(
            { session.isShowInlineWhenIdeCompletion },
            { session.isShowInlineWhenIdeCompletion = it },
          )
          .enabledIf(cloudCheckBox.selected)
      }
      row(ConfigurableBundle.message("completion.disableLanguages")) {
        textField()
          .bindText(
            { settingsModel.formatDisabledLanguages(session.disableLanguages) },
            { text -> session.disableLanguages = settingsModel.parseDisabledLanguages(text) },
          )
          .align(AlignX.FILL)
          .enabledIf(cloudCheckBox.selected)
      }
    }
  }
  
  private fun Row.bindLengthComboBox(
    options: List<CompletionLengthOption>,
    selectedKeyProvider: () -> String,
    optionApplier: (CompletionLengthOption?) -> Unit,
    enabledBy: Cell<JBCheckBox>,
  ) {
    comboBox(options)
      .bindItem(
        {
          val targetKey = selectedKeyProvider()
          options.firstOrNull { it.key == targetKey }
        },
        optionApplier,
      )
      .enabledIf(enabledBy.selected)
  }
}
