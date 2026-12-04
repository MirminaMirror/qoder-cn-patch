package com.github.mirminamirror.qoder.cn.patch.configurable

import com.github.mirminamirror.qoder.cn.patch.compat.QoderCompletionLengthLevel
import com.github.mirminamirror.qoder.cn.patch.compat.QoderCosySettingSession
import com.github.mirminamirror.qoder.cn.patch.compat.QoderSettingsGateway

/**
 * 代码补全设置页面的数据映射模型。
 *
 * 负责加载与当前官方版本对齐的长度协议档位选项，并双向转换 UI 选值与官方设置会话字段。
 *
 * @param settingsGateway 官方设置元数据网关。
 */
class QoderCompletionSettingsModel(
  settingsGateway: QoderSettingsGateway,
) {
  
  /** 关闭自动触发选项对应的协议键值。 */
  val offLengthKey: String = settingsGateway.resolveCompletionLengthLabel(QoderCompletionLengthLevel.No)
  
  /** 自动触发默认档位（较短）对应的协议键值。 */
  val level1LengthKey: String = settingsGateway.resolveCompletionLengthLabel(QoderCompletionLengthLevel.Level1)
  
  /** 手动触发默认档位（较长）对应的协议键值。 */
  val level2LengthKey: String = settingsGateway.resolveCompletionLengthLabel(QoderCompletionLengthLevel.Level2)
  
  /** 自动触发长度下拉框全部可选项（末项为关闭自动触发）。 */
  val autoLengthOptions: List<CompletionLengthOption> = listOf(
    CompletionLengthOption(
      key = settingsGateway.resolveCompletionLengthLabel(QoderCompletionLengthLevel.LineLevel),
      label = ConfigurableBundle.message("length.level.line"),
    ),
    CompletionLengthOption(
      key = level1LengthKey,
      label = ConfigurableBundle.message("length.level.short"),
    ),
    CompletionLengthOption(
      key = level2LengthKey,
      label = ConfigurableBundle.message("length.level.long"),
    ),
    CompletionLengthOption(
      key = settingsGateway.resolveCompletionLengthLabel(QoderCompletionLengthLevel.Level3),
      label = ConfigurableBundle.message("length.level.xlong"),
    ),
    CompletionLengthOption(
      key = offLengthKey,
      label = ConfigurableBundle.message("length.level.off"),
    ),
  )
  
  /** 手动触发长度下拉框可选项（不包含关闭项）。 */
  val manualLengthOptions: List<CompletionLengthOption> = autoLengthOptions.dropLast(1)
  
  /**
   * 计算自动触发长度下拉框当前应选中的协议键值。
   *
   * @param session 当前打开的官方配置会话。
   * @return 应选中的协议键值；自动触发关闭时返回 [offLengthKey]，未设置时回退为 [level1LengthKey]。
   */
  fun currentAutoLengthKey(session: QoderCosySettingSession): String =
    if (session.isAutoTriggerEnabled == false) {
      offLengthKey
    } else {
      session.autoTriggerGenerateLength ?: level1LengthKey
    }
  
  /**
   * 将自动触发长度选项写回官方配置会话。
   *
   * 选择关闭项时仅将 `isAutoTriggerEnabled` 置为 false，保留既有的长度偏好值。
   *
   * @param session 目标官方配置会话。
   * @param option 用户选中的下拉项；为 null 时忽略。
   */
  fun applyAutoLengthOption(
    session: QoderCosySettingSession,
    option: CompletionLengthOption?,
  ) {
    if (option == null) return
    val isAutoEnabled = option.key != offLengthKey
    session.isAutoTriggerEnabled = isAutoEnabled
    if (isAutoEnabled) {
      session.autoTriggerGenerateLength = option.key
    }
  }
  
  /**
   * 计算手动触发长度下拉框当前应选中的协议键值。
   *
   * @param session 当前打开的官方配置会话。
   * @return 应选中的协议键值；未设置时回退为 [level2LengthKey]。
   */
  fun currentManualLengthKey(session: QoderCosySettingSession): String =
    session.manualTriggerGenerateLength ?: level2LengthKey
  
  /**
   * 将手动触发长度选项写回官方配置会话。
   *
   * @param session 目标官方配置会话。
   * @param option 用户选中的下拉项；为 null 时忽略。
   */
  fun applyManualLengthOption(
    session: QoderCosySettingSession,
    option: CompletionLengthOption?,
  ) {
    if (option == null) return
    session.manualTriggerGenerateLength = option.key
  }
  
  /**
   * 将禁用语言标识列表格式化为逗号分隔文本。
   *
   * @param languages 禁用语言标识列表。
   * @return 供文本框展示的逗号分隔字符串。
   */
  fun formatDisabledLanguages(languages: List<String>): String =
    languages.joinToString(",")
  
  /**
   * 解析用户输入的禁用语言文本，执行空白裁剪、空串过滤与去重。
   *
   * @param rawText 用户输入的逗号分隔文本。
   * @return 规范化后的语言标识列表。
   */
  fun parseDisabledLanguages(rawText: String): List<String> =
    rawText
      .split(",")
      .map { it.trim() }
      .filter { it.isNotEmpty() }
      .distinct()
}

/**
 * 补全长度下拉框选项模型。
 *
 * @property key 写入官方设置的协议键值。
 * @property label 展示给用户的本地化档位名称。
 */
data class CompletionLengthOption(
  val key: String,
  val label: String,
) {
  
  override fun toString(): String = label
}
