package com.github.mirminamirror.qoder.cn.patch.actions

import com.github.mirminamirror.qoder.cn.patch.compat.QoderEditorUiGateway
import com.github.mirminamirror.qoder.cn.patch.compat.QoderGatewayProvider
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.DumbAware

/**
 * 框选非空白代码后触发 Qoder 选区对话入口的编辑器右键动作。
 *
 * 仅当当前活动编辑器未释放且存在非空白文本选区时才展示并启用该菜单项。
 */
class QoderSelectionPopupAction : AnAction(), DumbAware {
  
  private val handler = SelectionChatHandler(QoderGatewayProvider.editorUiGateway)
  
  override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
  
  override fun update(e: AnActionEvent) {
    val editor = e.getData(CommonDataKeys.EDITOR)
    e.presentation.isEnabledAndVisible = handler.canTriggerSelectionChat(editor)
  }
  
  override fun actionPerformed(e: AnActionEvent) {
    val editor = e.getData(CommonDataKeys.EDITOR) ?: return
    handler.triggerSelectionChat(editor, e)
  }
}

/**
 * 选区对话动作的前置可用性检查与分发处理器。
 *
 * @param editorUiGateway 编辑器辅助交互网关。
 */
class SelectionChatHandler(
  private val editorUiGateway: QoderEditorUiGateway,
) {
  
  /**
   * 校验编辑器是否处于活动态且包含非空白文本选区。
   *
   * @param editor 当前活动编辑器。
   * @return 允许展示并触发选区对话时返回 true。
   */
  fun canTriggerSelectionChat(editor: Editor?): Boolean {
    if (editor == null || editor.isDisposed) return false
    val selection = editor.selectionModel
    return selection.hasSelection() && !selection.selectedText.isNullOrBlank()
  }
  
  /**
   * 触发当前选区对应的 Qoder 对话快捷入口。
   *
   * @param editor 当前活动编辑器；已释放时直接跳过。
   * @param actionEvent 当前动作事件上下文；单元测试无事件上下文时可为 null。
   */
  fun triggerSelectionChat(editor: Editor, actionEvent: AnActionEvent?) {
    if (editor.isDisposed) return
    editorUiGateway.showSelectionChatAtCaret(editor, actionEvent)
  }
}
