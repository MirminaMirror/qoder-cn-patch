package com.github.mirminamirror.qoder.cn.patch.completion

import com.github.mirminamirror.qoder.cn.patch.compat.QoderCompletionGateway
import com.github.mirminamirror.qoder.cn.patch.compat.QoderCompletionTriggerMode
import com.github.mirminamirror.qoder.cn.patch.compat.QoderInlayDisposeEvent
import com.github.mirminamirror.qoder.cn.patch.compat.QoderInlayTriggerEvent
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import kotlin.time.Duration

/**
 * 经典行内补全兜底状态机与命令协调器。
 *
 * 仅在插件总开关、官方自动触发开关均启用且官方 NEXT 编码预测关闭时介入，过滤嵌套复合写命令、
 * 活动模板、多光标、只读编辑器、选区编辑及官方 `TriggerExecutor` 拦截的场景，并支持可配置的打字停顿防抖，
 * 避免连续输入期间频繁发送预览请求或提前闪烁高亮光标。
 *
 * @param completionGateway 官方补全调度网关。
 * @param caretHighlightController 光标视觉高亮控制器。
 * @param host 宿主编辑器环境适配器。
 */
class ClassicCompletionCoordinator(
  private val completionGateway: QoderCompletionGateway,
  private val caretHighlightController: QoderCaretHighlightController,
  private val host: ClassicCompletionHost,
) {
  
  private var activeCommandDepth: Int = 0
  private var pendingSnapshot: CommandSnapshot? = null
  private var pendingDebounceHandle: AutoTriggerDebounceHandle? = null
  private var debounceGeneration: Long = 0L
  
  /**
   * 记录最外层写命令或移动命令开始前的编辑器基线快照。
   *
   * @param document 命令关联的文档；为 null 时仅记录空快照。
   */
  fun onCommandStarted(document: Document?) {
    if (host.isDisposed) return
    // 跳过嵌套写命令或复合命令，防止内层事件覆盖外层基线快照
    if (activeCommandDepth++ > 0) return
    
    val editor = document?.let(host::findMainEditor)?.takeUnless { it.isDisposed }
    pendingSnapshot = if (editor != null) {
      CommandSnapshot(
        editor = editor,
        modificationStamp = editor.document.modificationStamp,
        caretOffset = editor.caretModel.offset,
        selectionText = editor.selectionModel.selectedText,
      )
    } else {
      null
    }
  }
  
  /**
   * 在最外层命令结束时根据基线变化触发连环预测、打字补全或光标移动处理。
   *
   * @param document 命令关联的文档。
   * @param commandName 命令显示名称。
   */
  fun onCommandFinished(document: Document?, commandName: String?) {
    if (activeCommandDepth > 0) {
      activeCommandDepth--
    }
    if (activeCommandDepth > 0) return
    
    val snapshot = pendingSnapshot
    pendingSnapshot = null
    
    if (host.isDisposed || !isClassicFallbackActive()) {
      cancelPendingAutoTrigger()
      return
    }
    val editor = document?.let(host::findMainEditor) ?: return
    if (editor.isDisposed || snapshot == null || snapshot.editor !== editor) return
    
    val effectiveName = commandName ?: ""
    val isDocumentModified = editor.document.modificationStamp != snapshot.modificationStamp
    when {
      effectiveName == APPLY_COMPLETION_COMMAND -> {
        cancelPendingAutoTrigger()
        handleApplyCompletion(editor)
      }
      canTriggerTyping(editor, effectiveName, snapshot) -> {
        scheduleOrTriggerTypingCompletion(editor, snapshot, effectiveName)
      }
      canHandleCaretMove(editor, effectiveName, snapshot) -> {
        cancelPendingAutoTrigger()
        handleCaretMovement(editor, effectiveName)
      }
      isDocumentModified -> {
        // 退格、粘贴或其它写命令已改变文档时作废上一轮挂起的防抖触发
        cancelPendingAutoTrigger()
      }
    }
  }
  
  /**
   * 立即作废尚未到期的自动补全防抖定时任务。
   *
   * 供手动触发（如 `Alt+C`、`Alt+Shift+1~4`、`Alt+Shift+N`）与容器销毁时调用，防止旧定时器覆盖新结果。
   */
  fun cancelPendingAutoTrigger() {
    debounceGeneration++
    pendingDebounceHandle?.cancel()
    pendingDebounceHandle = null
  }
  
  private fun isClassicFallbackActive(): Boolean =
    host.isFallbackEnabled && !completionGateway.isNextPredictionEnabled()
  
  private fun canRunTypingPipeline(editor: Editor): Boolean =
    !host.hasActiveTemplate(editor) &&
    editor.caretModel.caretCount <= 1 &&
    host.isModificationAllowed(editor) &&
    completionGateway.isAutoTriggerEnabled() &&
    completionGateway.isLookupTriggerAllowed(editor) &&
    completionGateway.isEditorAvailable(editor)
  
  private fun canTriggerTyping(
    editor: Editor,
    commandName: String,
    snapshot: CommandSnapshot,
  ): Boolean =
    host.isTypingCommand(commandName) &&
    editor.document.modificationStamp != snapshot.modificationStamp &&
    snapshot.selectionText.isNullOrEmpty() &&
    canRunTypingPipeline(editor)
  
  private fun canHandleCaretMove(
    editor: Editor,
    commandName: String,
    snapshot: CommandSnapshot,
  ): Boolean {
    if (editor.document.modificationStamp != snapshot.modificationStamp) return false
    if (snapshot.caretOffset == editor.caretModel.offset) return false
    val lower = commandName.lowercase()
    return upstreamCommandMarkers.none { marker -> lower.contains(marker) }
  }
  
  private fun handleApplyCompletion(editor: Editor) {
    host.scheduleAsyncOnEdt {
      if (!host.isDisposed && !editor.isDisposed) {
        caretHighlightController.applyCompletionCaret(editor)
        completionGateway.triggerNextCompletion(editor)
      }
    }
  }
  
  private fun scheduleOrTriggerTypingCompletion(
    editor: Editor,
    snapshot: CommandSnapshot,
    commandName: String,
  ) {
    cancelPendingAutoTrigger()
    completionGateway.disposeAllInline(editor, QoderInlayDisposeEvent.Typing, null)
    
    val debounceDelay = host.autoTriggerDebounceDelay
    if (!debounceDelay.isPositive()) {
      dispatchAutoTypingCompletion(editor, snapshot.caretOffset, editor.caretModel.offset, commandName)
      return
    }
    
    // 防抖停顿期间暂不提前染色光标；若此前已有残留高亮则先恢复原生光标，避免打字过程闪烁
    if (caretHighlightController.isHighlightActive(editor)) {
      caretHighlightController.restoreOriginalCaret(editor)
    }
    
    val expectedGeneration = debounceGeneration
    val expectedStamp = editor.document.modificationStamp
    val expectedCaretOffset = editor.caretModel.offset
    val handle = host.scheduleDebouncedEdt(debounceDelay) {
      onDebouncedTypingTimeout(
        editor = editor,
        expectedGeneration = expectedGeneration,
        expectedModificationStamp = expectedStamp,
        expectedCaretOffset = expectedCaretOffset,
        oldOffset = snapshot.caretOffset,
        commandName = commandName,
      )
    }
    // 同步测试调度器可能已在调用内部完成并推进了代次，仅在代次未变时保存取消句柄
    if (debounceGeneration == expectedGeneration) {
      pendingDebounceHandle = handle
    } else {
      handle.cancel()
    }
  }
  
  private fun onDebouncedTypingTimeout(
    editor: Editor,
    expectedGeneration: Long,
    expectedModificationStamp: Long,
    expectedCaretOffset: Int,
    oldOffset: Int,
    commandName: String,
  ) {
    if (debounceGeneration != expectedGeneration) return
    pendingDebounceHandle = null
    
    if (host.isDisposed || editor.isDisposed || !isClassicFallbackActive()) return
    if (editor.document.modificationStamp != expectedModificationStamp) return
    if (editor.caretModel.offset != expectedCaretOffset) return
    if (!canRunTypingPipeline(editor)) return
    
    dispatchAutoTypingCompletion(editor, oldOffset, expectedCaretOffset, commandName)
  }
  
  private fun dispatchAutoTypingCompletion(
    editor: Editor,
    oldOffset: Int,
    newOffset: Int,
    commandName: String,
  ) {
    if (!completionGateway.isCompletionTriggerAllowed(editor, oldOffset, newOffset, commandName)) {
      return
    }
    caretHighlightController.applyCompletionCaret(editor)
    completionGateway.generateInlayPreview(
      editor,
      QoderInlayTriggerEvent.Typing,
      QoderCompletionTriggerMode.Auto,
      null,
    )
  }
  
  private fun handleCaretMovement(editor: Editor, commandName: String) {
    completionGateway.triggerCursorPreCompletion(editor)
    completionGateway.disposeAllInline(editor, QoderInlayDisposeEvent.ChangeCaret, commandName)
    caretHighlightController.restoreOriginalCaret(editor)
  }
  
  private class CommandSnapshot(
    val editor: Editor,
    val modificationStamp: Long,
    val caretOffset: Int,
    val selectionText: String?,
  )
  
  companion object {
    /** 官方 Tab 采纳经典行内补全时的 WriteCommandAction 命令名（`2026.814–2026.1126+` 一致）。 */
    const val APPLY_COMPLETION_COMMAND: String = "Apply Tongyi Inline Suggestion"
    
    // 上游辅助动作或内部指令可能移动光标，不应误判为用户主动移开光标取消补全
    private val upstreamCommandMarkers = setOf("tongyi", "qoder", "cosy")
  }
}

/**
 * 经典行内补全兜底调度器与宿主编辑器环境契约。
 */
interface ClassicCompletionHost {
  
  /** 插件自身的经典行内补全兜底总开关当前是否开启。 */
  val isFallbackEnabled: Boolean
  
  /** 所属项目容器是否已释放。 */
  val isDisposed: Boolean
  
  /** 自动打字补全前的额外停顿防抖时长（零或负值表示不额外等待）。 */
  val autoTriggerDebounceDelay: Duration
    get() = Duration.ZERO
  
  /**
   * 判断当前命令名称是否属于编辑器打字输入命令。
   *
   * @param commandName 命令显示名称。
   * @return 属于打字命令时返回 true。
   */
  fun isTypingCommand(commandName: String): Boolean
  
  /**
   * 查找当前与 [document] 关联且可承载行内补全的主编辑器实例。
   *
   * @param document 当前命令关联的文档对象。
   * @return 匹配的主编辑器；非主编辑器或文档不一致时返回 null。
   */
  fun findMainEditor(document: Document): Editor?
  
  /**
   * 判断 [editor] 当前是否正处于 Live Template 编辑会话中。
   *
   * @param editor 目标编辑器。
   * @return 存在活动模板时返回 true。
   */
  fun hasActiveTemplate(editor: Editor): Boolean
  
  /**
   * 判断当前编辑器是否允许写入修改。
   *
   * @param editor 目标编辑器。
   * @return 可写时返回 true。
   */
  fun isModificationAllowed(editor: Editor): Boolean
  
  /**
   * 异步在事件派发线程（EDT）调度执行延迟任务。
   *
   * @param task 待异步调度的回调。
   */
  fun scheduleAsyncOnEdt(task: () -> Unit)
  
  /**
   * 延迟 [delay] 后在 EDT 线程执行防抖触发任务，并返回可取消句柄。
   *
   * @param delay 等待时长。
   * @param task 到期后在 EDT 执行的回调。
   * @return 用于作废尚未执行任务的取消句柄。
   */
  fun scheduleDebouncedEdt(delay: Duration, task: () -> Unit): AutoTriggerDebounceHandle {
    scheduleAsyncOnEdt(task)
    return AutoTriggerDebounceHandle {}
  }
}

/**
 * 可取消的自动补全防抖定时任务句柄。
 */
fun interface AutoTriggerDebounceHandle {
  
  /**
   * 取消尚未执行或尚未入队的定时任务。
   */
  fun cancel()
}
