package com.github.mirminamirror.qoder.cn.patch.completion

import com.github.mirminamirror.qoder.cn.patch.compat.QoderCompletionGateway
import com.github.mirminamirror.qoder.cn.patch.compat.QoderCompletionLengthLevel
import com.github.mirminamirror.qoder.cn.patch.compat.QoderCompletionTriggerMode
import com.github.mirminamirror.qoder.cn.patch.compat.QoderGatewayProvider
import com.github.mirminamirror.qoder.cn.patch.compat.QoderInlayDisposeEvent
import com.github.mirminamirror.qoder.cn.patch.compat.QoderInlayTriggerEvent
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.components.serviceIfCreated
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project

/**
 * 补全类手动触发动作的共享抽象基类。
 *
 * 统一在 BGT 后台线程执行无阻塞可用性判定，并共享 [ManualInlayTriggerHandler] 的触发与防抖取消绑定。
 */
abstract class BaseQoderTriggerAction : AnAction(), DumbAware {
  
  protected val triggerHandler: ManualInlayTriggerHandler = ManualInlayTriggerHandler(
    completionGateway = QoderGatewayProvider.completionGateway,
    caretHighlightControllerProvider = { QoderCaretColorManager.getInstance() },
    pendingAutoTriggerCanceller = { project ->
      project.serviceIfCreated<QoderClassicCompletionService>()?.cancelPendingAutoTrigger()
    },
  )
  
  override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
  
  override fun update(e: AnActionEvent) {
    val editor = e.getData(CommonDataKeys.EDITOR)
    e.presentation.isEnabledAndVisible = triggerHandler.canShowTriggerAction(e.project, editor)
  }
  
  override fun actionPerformed(e: AnActionEvent) {
    val project = e.project ?: return
    val editor = e.getData(CommonDataKeys.EDITOR) ?: return
    executeTrigger(project, editor)
  }
  
  /**
   * 在 EDT 执行具体的手动触发逻辑。
   *
   * @param project 当前工程上下文。
   * @param editor 当前活动编辑器。
   */
  protected abstract fun executeTrigger(project: Project, editor: Editor)
}

/**
 * 手动触发经典行内补全的编辑器动作（默认快捷键 `Alt + C`）。
 *
 * 用户显式手动触发时不受到补丁总开关与官方 NEXT 开关的互斥拦截限制；
 * 可传入 [lengthLevelOverride] 固定覆盖本次触发长度，为 null 时按设置页「手动触发补全长度」执行。
 *
 * @param lengthLevelOverride 显式指定的补全生成长度；为 null 时遵循用户配置。
 */
open class QoderTriggerInlayAction(
  private val lengthLevelOverride: QoderCompletionLengthLevel? = null,
) : BaseQoderTriggerAction() {
  
  override fun executeTrigger(project: Project, editor: Editor) {
    triggerHandler.triggerCompletion(project, editor, lengthLevelOverride)
  }
}

/**
 * 手动触发「行级」行内补全的编辑器动作（默认快捷键 `Alt + Shift + 1`）。
 */
class QoderTriggerLineInlayAction : QoderTriggerInlayAction(QoderCompletionLengthLevel.LineLevel)

/**
 * 手动触发「较短」行内补全的编辑器动作（默认快捷键 `Alt + Shift + 2`）。
 */
class QoderTriggerShortInlayAction : QoderTriggerInlayAction(QoderCompletionLengthLevel.Level1)

/**
 * 手动触发「较长」行内补全的编辑器动作（默认快捷键 `Alt + Shift + 3`）。
 */
class QoderTriggerLongInlayAction : QoderTriggerInlayAction(QoderCompletionLengthLevel.Level2)

/**
 * 手动触发「超长」行内补全的编辑器动作（默认快捷键 `Alt + Shift + 4`）。
 */
class QoderTriggerExtraLongInlayAction : QoderTriggerInlayAction(QoderCompletionLengthLevel.Level3)

/**
 * 手动触发官方 NEXT 编码预测的编辑器动作（默认快捷键 `Alt + Shift + N`）。
 *
 * 即使在设置中关闭了官方 NEXT 自动预测以使用经典行内补全，仍可通过此动作显式召唤一次 NEXT 预测。
 */
class QoderTriggerNextEditAction : BaseQoderTriggerAction() {
  
  override fun executeTrigger(project: Project, editor: Editor) {
    triggerHandler.triggerNextEdit(project, editor)
  }
}

/**
 * 手动触发经典行内补全与 NEXT 编码预测的纯逻辑协调器。
 *
 * @param completionGateway 官方补全调度网关。
 * @param caretHighlightControllerProvider 光标视觉高亮控制器提供器。
 * @param pendingAutoTriggerCanceller 手动触发前作废工程内挂起自动打字防抖任务的回调。
 */
class ManualInlayTriggerHandler(
  private val completionGateway: QoderCompletionGateway,
  private val caretHighlightControllerProvider: () -> QoderCaretHighlightController,
  private val pendingAutoTriggerCanceller: (Project) -> Unit,
) {
  
  /**
   * 执行线程安全的上下文可用性预判，供后台线程更新 Action 可见性。
   *
   * @param project 当前工程上下文。
   * @param editor 当前活动编辑器。
   * @return 上下文有效且处于可编辑多行编辑器时返回 true。
   */
  fun canShowTriggerAction(project: Project?, editor: Editor?): Boolean =
    project != null &&
    !project.isDisposed &&
    editor != null &&
    !editor.isDisposed &&
    !editor.isViewer &&
    !editor.isOneLineMode
  
  /**
   * 执行完整手动补全触发流程：核验环境、作废挂起的自动防抖、清理既有浮层、高亮光标并发起手动预览请求。
   *
   * @param project 当前工程上下文。
   * @param editor 当前活动编辑器。
   * @param lengthLevelOverride 显式指定的补全生成长度；为 null 时遵循用户配置的手动触发长度。
   */
  fun triggerCompletion(
    project: Project,
    editor: Editor,
    lengthLevelOverride: QoderCompletionLengthLevel?,
  ) {
    if (!prepareManualDispatch(project, editor)) return
    
    caretHighlightControllerProvider().applyCompletionCaret(editor)
    completionGateway.generateInlayPreview(
      editor,
      QoderInlayTriggerEvent.ManualTrigger,
      QoderCompletionTriggerMode.Manual,
      lengthLevelOverride,
    )
    completionGateway.markInlineTriggerTipsShown()
  }
  
  /**
   * 显式发起一次官方 NEXT 编码预测请求：核验环境、作废挂起防抖、清理旧浮层及高亮光标并调起预测。
   *
   * @param project 当前工程上下文。
   * @param editor 当前活动编辑器。
   */
  fun triggerNextEdit(project: Project, editor: Editor) {
    if (!prepareManualDispatch(project, editor)) return
    
    val caretController = caretHighlightControllerProvider()
    if (caretController.isHighlightActive(editor)) {
      caretController.restoreOriginalCaret(editor)
    }
    completionGateway.triggerNextEdit(editor)
  }
  
  private fun prepareManualDispatch(project: Project, editor: Editor): Boolean {
    if (project.isDisposed || editor.isDisposed) return false
    if (!completionGateway.isEditorAvailable(editor)) return false
    if (!completionGateway.checkServiceReady(project, true)) return false
    
    // 先作废刚输入触发的挂起防抖，避免到期后的 Auto 请求覆盖用户手动触发结果
    pendingAutoTriggerCanceller(project)
    completionGateway.disposeAllInline(editor, QoderInlayDisposeEvent.TriggerAction, null)
    return true
  }
}
