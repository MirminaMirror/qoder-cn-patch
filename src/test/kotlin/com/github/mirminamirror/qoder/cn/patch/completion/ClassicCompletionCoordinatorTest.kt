package com.github.mirminamirror.qoder.cn.patch.completion

import com.github.mirminamirror.qoder.cn.patch.compat.QoderCompletionGateway
import com.github.mirminamirror.qoder.cn.patch.compat.QoderCompletionLengthLevel
import com.github.mirminamirror.qoder.cn.patch.compat.QoderCompletionTriggerMode
import com.github.mirminamirror.qoder.cn.patch.compat.QoderInlayDisposeEvent
import com.github.mirminamirror.qoder.cn.patch.compat.QoderInlayTriggerEvent
import com.github.mirminamirror.qoder.cn.patch.testutil.IntelliJProxyDoubles
import com.intellij.openapi.editor.CaretModel
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.SelectionModel
import com.intellij.openapi.project.Project
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * [ClassicCompletionCoordinator] 调度状态机单元测试。
 */
class ClassicCompletionCoordinatorTest {
  
  @Test
  fun `typing command triggers dispose highlight and auto preview in order`() {
    val harness = CoordinatorHarness()
    harness.caretOffset = 10
    harness.modificationStamp = 1L
    
    harness.coordinator.onCommandStarted(harness.document)
    harness.modificationStamp = 2L
    harness.caretOffset = 11
    harness.coordinator.onCommandFinished(harness.document, "Typing")
    
    assertEquals(
      listOf(
        "dispose:Typing",
        "triggerCheck:10:11:Typing",
        "caret:apply",
        "generate:Typing:Auto",
      ),
      harness.events,
    )
  }
  
  @Test
  fun `chinese typing command name is supported identically`() {
    val harness = CoordinatorHarness()
    
    harness.coordinator.onCommandStarted(harness.document)
    harness.modificationStamp = 2L
    harness.coordinator.onCommandFinished(harness.document, "输入")
    
    assertTrue(harness.events.contains("generate:Typing:Auto"))
  }
  
  @Test
  fun `official next prediction or disabled fallback suppresses classic completion`() {
    val nextEnabledHarness = CoordinatorHarness().apply { isNextEnabled = true }
    nextEnabledHarness.coordinator.onCommandStarted(nextEnabledHarness.document)
    nextEnabledHarness.modificationStamp = 2L
    nextEnabledHarness.coordinator.onCommandFinished(nextEnabledHarness.document, "Typing")
    assertTrue(nextEnabledHarness.events.isEmpty())
    
    val fallbackOffHarness = CoordinatorHarness().apply { isFallbackEnabled = false }
    fallbackOffHarness.coordinator.onCommandStarted(fallbackOffHarness.document)
    fallbackOffHarness.modificationStamp = 2L
    fallbackOffHarness.coordinator.onCommandFinished(fallbackOffHarness.document, "Typing")
    assertTrue(fallbackOffHarness.events.isEmpty())
    
    val autoOffHarness = CoordinatorHarness().apply { isAutoTriggerEnabled = false }
    autoOffHarness.coordinator.onCommandStarted(autoOffHarness.document)
    autoOffHarness.modificationStamp = 2L
    autoOffHarness.coordinator.onCommandFinished(autoOffHarness.document, "Typing")
    assertTrue(autoOffHarness.events.isEmpty())
  }
  
  @Test
  fun `debounced typing delays caret highlight and request until user pauses`() {
    val harness = CoordinatorHarness().apply {
      autoTriggerDebounceDelay = 400.milliseconds
      isCaretHighlightActive = true
    }
    
    harness.coordinator.onCommandStarted(harness.document)
    harness.modificationStamp = 2L
    harness.caretOffset = 11
    harness.coordinator.onCommandFinished(harness.document, "Typing")
    // 第一次敲键尚未到期：只清理旧浮层并恢复旧高亮，既不重新变色也不立即触发请求
    assertEquals(listOf("dispose:Typing", "caret:restore"), harness.events)
    assertEquals(1, harness.pendingDebouncedCount())
    
    // 在防抖到期前继续敲键，取消上一轮并重新计时
    harness.events.clear()
    harness.isCaretHighlightActive = false
    harness.coordinator.onCommandStarted(harness.document)
    harness.modificationStamp = 3L
    harness.caretOffset = 12
    harness.coordinator.onCommandFinished(harness.document, "Typing")
    assertEquals(listOf("dispose:Typing"), harness.events)
    assertEquals(1, harness.pendingDebouncedCount())
    
    // 停顿到期后校验 TriggerExecutor 通过并依次应用光标高亮与触发补全
    harness.events.clear()
    harness.flushDebouncedEdt()
    assertEquals(
      listOf("triggerCheck:11:12:Typing", "caret:apply", "generate:Typing:Auto"),
      harness.events,
    )
  }
  
  @Test
  fun `debounced typing cancels safely on non-typing edits caret moves or trigger rejection`() {
    val backspaceCancelled = CoordinatorHarness().apply { autoTriggerDebounceDelay = 400.milliseconds }
    backspaceCancelled.coordinator.onCommandStarted(backspaceCancelled.document)
    backspaceCancelled.modificationStamp = 2L
    backspaceCancelled.caretOffset = 11
    backspaceCancelled.coordinator.onCommandFinished(backspaceCancelled.document, "Typing")
    backspaceCancelled.events.clear()
    
    backspaceCancelled.coordinator.onCommandStarted(backspaceCancelled.document)
    backspaceCancelled.modificationStamp = 3L
    backspaceCancelled.caretOffset = 10
    backspaceCancelled.coordinator.onCommandFinished(backspaceCancelled.document, "Backspace")
    backspaceCancelled.flushDebouncedEdt()
    assertTrue(backspaceCancelled.events.isEmpty())
    
    val triggerRejected = CoordinatorHarness().apply {
      autoTriggerDebounceDelay = 400.milliseconds
      isCompletionTriggerAllowed = false
    }
    triggerRejected.coordinator.onCommandStarted(triggerRejected.document)
    triggerRejected.modificationStamp = 2L
    triggerRejected.caretOffset = 11
    triggerRejected.coordinator.onCommandFinished(triggerRejected.document, "Typing")
    triggerRejected.events.clear()
    triggerRejected.flushDebouncedEdt()
    assertEquals(listOf("triggerCheck:0:11:Typing"), triggerRejected.events)
    
    val manualCancelled = CoordinatorHarness().apply { autoTriggerDebounceDelay = 400.milliseconds }
    manualCancelled.coordinator.onCommandStarted(manualCancelled.document)
    manualCancelled.modificationStamp = 2L
    manualCancelled.caretOffset = 11
    manualCancelled.coordinator.onCommandFinished(manualCancelled.document, "Typing")
    manualCancelled.events.clear()
    manualCancelled.coordinator.cancelPendingAutoTrigger()
    manualCancelled.flushDebouncedEdt()
    assertTrue(manualCancelled.events.isEmpty())
  }
  
  @Test
  fun `typing guards block active template selection multi-caret read-only unchanged stamp and lookup`() {
    val cases = listOf(
      TypingBlockCase("template") { it.hasActiveTemplate = true },
      TypingBlockCase("selection") { it.selectedText = "foo" },
      TypingBlockCase("multiCaret") { it.caretCount = 2 },
      TypingBlockCase("readOnly") { it.isModificationAllowed = false },
      TypingBlockCase("unchangedStamp") { it.shouldKeepStampUnchanged = true },
      TypingBlockCase("lookupBlocked") { it.isLookupAllowed = false },
      TypingBlockCase("editorUnavailable") { it.isEditorAvailable = false },
    )
    
    for (blockCase in cases) {
      val harness = CoordinatorHarness()
      blockCase.mutator(harness)
      harness.coordinator.onCommandStarted(harness.document)
      if (!harness.shouldKeepStampUnchanged) {
        harness.modificationStamp = 2L
      }
      harness.coordinator.onCommandFinished(harness.document, "Typing")
      assertTrue(
        "Case '${blockCase.label}' should not trigger typing completion: ${harness.events}",
        harness.events.isEmpty(),
      )
    }
  }
  
  @Test
  fun `apply completion command schedules async highlight and next completion`() {
    val harness = CoordinatorHarness()
    
    harness.coordinator.onCommandStarted(harness.document)
    harness.coordinator.onCommandFinished(harness.document, ClassicCompletionCoordinator.APPLY_COMPLETION_COMMAND)
    assertTrue(harness.events.isEmpty())
    
    harness.flushAsyncEdt()
    assertEquals(listOf("caret:apply", "nextCompletion"), harness.events)
  }
  
  @Test
  fun `apply completion async task aborts safely when editor or project disposed`() {
    val harness = CoordinatorHarness()
    
    harness.coordinator.onCommandStarted(harness.document)
    harness.coordinator.onCommandFinished(harness.document, ClassicCompletionCoordinator.APPLY_COMPLETION_COMMAND)
    harness.isEditorDisposed = true
    harness.flushAsyncEdt()
    
    assertTrue(harness.events.isEmpty())
  }
  
  @Test
  fun `caret movement prewarms disposes inlays and restores caret while skipping ignored commands`() {
    val harness = CoordinatorHarness()
    harness.coordinator.onCommandStarted(harness.document)
    harness.caretOffset = 25
    harness.coordinator.onCommandFinished(harness.document, "Left")
    
    assertEquals(
      listOf(
        "preCompletion",
        "dispose:ChangeCaret:Left",
        "caret:restore",
      ),
      harness.events,
    )
    
    harness.events.clear()
    for (editingCommand in listOf("Undo", "Backspace", "粘贴")) {
      harness.coordinator.onCommandStarted(harness.document)
      harness.modificationStamp += 1
      harness.caretOffset += 1
      harness.coordinator.onCommandFinished(harness.document, editingCommand)
      assertTrue("Document-modifying command '$editingCommand' must not fire caret move", harness.events.isEmpty())
    }
    
    for (upstreamCommand in listOf("Tongyi Action", "Qoder Internal", "Cosy Preview")) {
      harness.coordinator.onCommandStarted(harness.document)
      harness.caretOffset += 1
      harness.coordinator.onCommandFinished(harness.document, upstreamCommand)
      assertTrue("Upstream command '$upstreamCommand' must not fire caret move", harness.events.isEmpty())
    }
  }
  
  @Test
  fun `nested commands do not corrupt outer snapshot or trigger prematurely`() {
    val harness = CoordinatorHarness()
    
    harness.coordinator.onCommandStarted(harness.document)
    harness.modificationStamp = 2L
    harness.coordinator.onCommandStarted(null)
    harness.coordinator.onCommandFinished(null, "InnerWrite")
    
    // 内层命令结束时外层尚未收尾，不应提前触发
    assertTrue(harness.events.isEmpty())
    
    harness.coordinator.onCommandFinished(harness.document, "Typing")
    assertEquals(
      listOf("dispose:Typing", "triggerCheck:0:0:Typing", "caret:apply", "generate:Typing:Auto"),
      harness.events,
    )
  }
  
  @Test
  fun `unpaired commandFinished cannot reuse stale snapshot`() {
    val harness = CoordinatorHarness()
    harness.coordinator.onCommandStarted(harness.document)
    harness.modificationStamp = 2L
    harness.coordinator.onCommandFinished(harness.document, "Typing")
    harness.events.clear()
    
    // 未配对的 commandFinished 不应复用前次快照
    harness.modificationStamp = 3L
    harness.coordinator.onCommandFinished(harness.document, "Typing")
    assertTrue(harness.events.isEmpty())
  }
  
  private class TypingBlockCase(
    val label: String,
    val mutator: (CoordinatorHarness) -> Unit,
  )
  
  private class CoordinatorHarness {
    val events = mutableListOf<String>()
    private val pendingAsyncTasks = mutableListOf<() -> Unit>()
    private val pendingDebouncedTasks = mutableListOf<DebouncedEntry>()
    
    var isFallbackEnabled: Boolean = true
    var isNextEnabled: Boolean = false
    var isAutoTriggerEnabled: Boolean = true
    var isCompletionTriggerAllowed: Boolean = true
    var isCaretHighlightActive: Boolean = false
    var autoTriggerDebounceDelay: Duration = Duration.ZERO
    var modificationStamp: Long = 1L
    var caretOffset: Int = 0
    var caretCount: Int = 1
    var selectedText: String? = null
    var hasActiveTemplate: Boolean = false
    var isModificationAllowed: Boolean = true
    var isLookupAllowed: Boolean = true
    var isEditorAvailable: Boolean = true
    var isEditorDisposed: Boolean = false
    var isProjectDisposed: Boolean = false
    var shouldKeepStampUnchanged: Boolean = false
    
    val document: Document = IntelliJProxyDoubles.createProxy { method, _ ->
      when (method.name) {
        "getModificationStamp" -> modificationStamp
        else -> IntelliJProxyDoubles.unhandled
      }
    }
    
    private val caretModel: CaretModel = IntelliJProxyDoubles.createProxy { method, _ ->
      when (method.name) {
        "getOffset" -> caretOffset
        "getCaretCount" -> caretCount
        else -> IntelliJProxyDoubles.unhandled
      }
    }
    
    private val selectionModel: SelectionModel = IntelliJProxyDoubles.createProxy { method, _ ->
      when (method.name) {
        "getSelectedText" -> selectedText
        else -> IntelliJProxyDoubles.unhandled
      }
    }
    
    private val editor: Editor = IntelliJProxyDoubles.createProxy { method, _ ->
      when (method.name) {
        "getDocument" -> document
        "getCaretModel" -> caretModel
        "getSelectionModel" -> selectionModel
        "isDisposed" -> isEditorDisposed
        else -> IntelliJProxyDoubles.unhandled
      }
    }
    
    private val gateway = object : QoderCompletionGateway {
      override fun isEditorAvailable(editor: Editor?): Boolean = isEditorAvailable
      override fun hasCompletionInlays(editor: Editor?): Boolean = false
      override fun isCosyInlayRenderer(renderer: Any?): Boolean = false
      override fun isNextPredictionEnabled(): Boolean = isNextEnabled
      override fun isLookupTriggerAllowed(editor: Editor): Boolean = isLookupAllowed
      override fun isAutoTriggerEnabled(): Boolean = isAutoTriggerEnabled
      
      override fun isCompletionTriggerAllowed(
        editor: Editor,
        oldOffset: Int,
        newOffset: Int,
        commandName: String,
      ): Boolean {
        events.add("triggerCheck:$oldOffset:$newOffset:$commandName")
        return isCompletionTriggerAllowed
      }
      
      override fun triggerCursorPreCompletion(editor: Editor) {
        events.add("preCompletion")
      }
      
      override fun disposeAllInline(
        editor: Editor,
        event: QoderInlayDisposeEvent,
        commandName: String?,
      ) {
        val label = if (commandName == null) "dispose:${event.name}" else "dispose:${event.name}:$commandName"
        events.add(label)
      }
      
      override fun generateInlayPreview(
        editor: Editor,
        triggerEvent: QoderInlayTriggerEvent,
        triggerMode: QoderCompletionTriggerMode,
        lengthLevelOverride: QoderCompletionLengthLevel?,
      ) {
        events.add("generate:${triggerEvent.name}:${triggerMode.name}")
      }
      
      override fun triggerNextCompletion(editor: Editor) {
        events.add("nextCompletion")
      }
      
      override fun triggerNextEdit(editor: Editor) {}
      
      override fun checkServiceReady(project: Project, shouldShowTip: Boolean): Boolean = true
      override fun markInlineTriggerTipsShown() {}
    }
    
    private val caretController = object : QoderCaretHighlightController {
      override fun isHighlightActive(editor: Editor): Boolean = isCaretHighlightActive
      
      override fun applyCompletionCaret(editor: Editor) {
        isCaretHighlightActive = true
        events.add("caret:apply")
      }
      
      override fun restoreOriginalCaret(editor: Editor) {
        isCaretHighlightActive = false
        events.add("caret:restore")
      }
    }
    
    private val host = object : ClassicCompletionHost {
      override val isFallbackEnabled: Boolean
        get() = this@CoordinatorHarness.isFallbackEnabled
      
      override val isDisposed: Boolean
        get() = isProjectDisposed
      
      override val autoTriggerDebounceDelay: Duration
        get() = this@CoordinatorHarness.autoTriggerDebounceDelay
      
      override fun isTypingCommand(commandName: String): Boolean =
        commandName == "Typing" || commandName == "输入"
      
      override fun findMainEditor(document: Document): Editor? =
        if (document === this@CoordinatorHarness.document) editor else null
      
      override fun hasActiveTemplate(editor: Editor): Boolean = hasActiveTemplate
      override fun isModificationAllowed(editor: Editor): Boolean = isModificationAllowed
      override fun scheduleAsyncOnEdt(task: () -> Unit) {
        pendingAsyncTasks.add(task)
      }
      
      override fun scheduleDebouncedEdt(delay: Duration, task: () -> Unit): AutoTriggerDebounceHandle {
        val entry = DebouncedEntry(task = task)
        pendingDebouncedTasks.add(entry)
        return AutoTriggerDebounceHandle { entry.isCancelled = true }
      }
    }
    
    val coordinator = ClassicCompletionCoordinator(
      completionGateway = gateway,
      caretHighlightController = caretController,
      host = host,
    )
    
    fun pendingDebouncedCount(): Int = pendingDebouncedTasks.count { !it.isCancelled }
    
    fun flushDebouncedEdt() {
      val batch = pendingDebouncedTasks.filter { !it.isCancelled }
      pendingDebouncedTasks.clear()
      for (entry in batch) {
        entry.task()
      }
    }
    
    fun flushAsyncEdt() {
      val batch = pendingAsyncTasks.toList()
      pendingAsyncTasks.clear()
      for (task in batch) {
        task()
      }
    }
    
    private class DebouncedEntry(
      val task: () -> Unit,
      var isCancelled: Boolean = false,
    )
  }
}
