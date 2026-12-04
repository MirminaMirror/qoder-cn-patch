package com.github.mirminamirror.qoder.cn.patch.actions

import com.github.mirminamirror.qoder.cn.patch.compat.QoderPlatformActionCompat
import com.github.mirminamirror.qoder.cn.patch.configurable.CONFIGURABLE_BUNDLE_NAME
import com.github.mirminamirror.qoder.cn.patch.configurable.ConfigurableBundle
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.Presentation
import com.intellij.openapi.project.DumbAware
import org.jetbrains.annotations.PropertyKey

/**
 * 恢复上游「优化代码」编辑器右键菜单动作。
 */
class OptimizeCodeAction : BaseQoderDelegatingAction(
  targetActionId = "com.alibabacloud.intellij.cosy.TriggerQoderOptimizeCodeGenerationAction",
  titleBundleKey = "action.com.github.mirminamirror.qoder.cn.patch.OptimizeCode.text",
)

/**
 * 恢复上游「生成代码注释」编辑器右键菜单动作。
 */
class GenerateCommentAction : BaseQoderDelegatingAction(
  targetActionId = "com.alibabacloud.intellij.cosy.TriggerQoderCodeGenerateCommentGenerationAction",
  titleBundleKey = "action.com.github.mirminamirror.qoder.cn.patch.GenerateComment.text",
)

/**
 * 恢复上游「生成单元测试」编辑器右键菜单动作。
 */
class GenerateTestCaseAction : BaseQoderDelegatingAction(
  targetActionId = "com.alibabacloud.intellij.cosy.TriggerQoderTestcaseGenerationAction",
  titleBundleKey = "action.com.github.mirminamirror.qoder.cn.patch.GenerateTestCase.text",
)

/**
 * 恢复上游「解释代码」编辑器右键菜单动作。
 */
class ExplainCodeAction : BaseQoderDelegatingAction(
  targetActionId = "com.alibabacloud.intellij.cosy.TriggerQoderExplainCodeGenerationAction",
  titleBundleKey = "action.com.github.mirminamirror.qoder.cn.patch.ExplainCode.text",
)

/**
 * 代理上游已注册官方动作的编辑器右键菜单基类。
 *
 * 当官方动作未安装或不可见时自动隐藏该菜单项；可用时应用与当前 IDE 语言匹配的本地化标题，
 * 避免上游动作硬编码文案与宿主语言不一致。
 *
 * @param targetActionId 上游插件注册的目标动作 ID。
 * @param titleBundleKey 位于 `messages.ConfigurableBundle` 的菜单展示标题资源键。
 */
abstract class BaseQoderDelegatingAction(
  private val targetActionId: String,
  @PropertyKey(resourceBundle = CONFIGURABLE_BUNDLE_NAME) private val titleBundleKey: String,
) : AnAction(), DumbAware {
  
  override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
  
  override fun update(e: AnActionEvent) {
    updatePresentation(e.presentation) { target ->
      QoderPlatformActionCompat.updateAction(target, e)
    }
  }
  
  override fun actionPerformed(e: AnActionEvent) {
    performDelegatedAction { target ->
      QoderPlatformActionCompat.performAction(target, e)
    }
  }
  
  /**
   * 更新菜单呈现状态：目标动作存在时同步可用性并覆盖本地化文案，不存在时隐藏菜单项。
   *
   * @param presentation 待更新的动作呈现状态。
   * @param forwardUpdate 用于转发上游动作状态更新的回调。
   */
  fun updatePresentation(
    presentation: Presentation,
    forwardUpdate: (AnAction) -> Unit,
  ) {
    val target = resolveTargetAction(targetActionId)
    if (target != null) {
      forwardUpdate(target)
      presentation.text = ConfigurableBundle.message(titleBundleKey)
    } else {
      presentation.isEnabledAndVisible = false
    }
  }
  
  /**
   * 在上游目标动作存在时触发其执行。
   *
   * @param forwardPerform 执行目标动作的回调。
   */
  fun performDelegatedAction(forwardPerform: (AnAction) -> Unit) {
    val target = resolveTargetAction(targetActionId) ?: return
    forwardPerform(target)
  }
  
  /**
   * 根据动作 ID 解析上游官方目标动作；子类或测试可覆写以替换动作查找来源。
   *
   * @param actionId 目标动作 ID。
   * @return 匹配到的官方 [AnAction]；未注册或平台未就绪时返回 null。
   */
  protected open fun resolveTargetAction(actionId: String): AnAction? =
    ActionManager.getInstance()?.getAction(actionId)
}
