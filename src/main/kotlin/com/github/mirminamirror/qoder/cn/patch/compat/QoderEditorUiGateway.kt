package com.github.mirminamirror.qoder.cn.patch.compat

import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.editor.Editor

/**
 * 官方 Qoder 编辑器辅助交互网关。
 */
interface QoderEditorUiGateway {
  
  /**
   * 触发当前选区对应的 Qoder 对话快捷入口。
   *
   * @param editor 当前活动编辑器。
   * @param actionEvent 触发动作的平台事件上下文，供新版直调官方选区对话 Action 时透传。
   */
  fun showSelectionChatAtCaret(editor: Editor, actionEvent: AnActionEvent?)
}

/**
 * 兼容多版本上游接口的 [QoderEditorUiGateway] 实现。
 *
 * `2026.814` 提供 `InlayCompletionHintFactory.showChatButtonAtCaret(Editor)`；
 * `2026.917–2026.1126+` 移除了该方法（仅保留快捷键提示 `showHintAtCaret`），
 * 此时改为显式转调官方已注册的选区对话 Action，避免误弹出快捷键提示条。
 *
 * @param reflectionKernel 上游反射内核。
 * @param selectionChatActionInvoker 上游选区对话动作执行器。
 */
class QoderReflectionEditorUiGateway(
  private val reflectionKernel: QoderReflectionKernel,
  private val selectionChatActionInvoker: (AnActionEvent?) -> Boolean,
) : QoderEditorUiGateway {
  
  override fun showSelectionChatAtCaret(editor: Editor, actionEvent: AnActionEvent?) {
    val showChatButton = reflectionKernel.resolveTypedStaticMethod(
      relativeClassName = "editor.InlayCompletionHintFactory",
      methodName = "showChatButtonAtCaret",
      parameterTypes = arrayOf(Editor::class.java),
      expectedReturnType = Void.TYPE,
    )
    if (showChatButton != null) {
      showChatButton(editor)
      return
    }
    
    if (!selectionChatActionInvoker(actionEvent)) {
      logger.warn("当前版本官方 Qoder 既无 showChatButtonAtCaret 亦未注册 $SELECTION_CHAT_ACTION_ID，无法触发选区对话。")
    }
  }
  
  companion object {
    const val SELECTION_CHAT_ACTION_ID: String = "com.alibabacloud.intellij.cosy.TriggerQoderSelectionChatAction"
    
    private val logger: Logger = Logger.getInstance(
      QoderReflectionEditorUiGateway::class.java,
    )
  }
}
