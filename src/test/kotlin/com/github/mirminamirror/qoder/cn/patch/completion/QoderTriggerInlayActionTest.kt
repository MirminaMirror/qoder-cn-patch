package com.github.mirminamirror.qoder.cn.patch.completion

import com.github.mirminamirror.qoder.cn.patch.compat.QoderCompletionGateway
import com.github.mirminamirror.qoder.cn.patch.compat.QoderCompletionLengthLevel
import com.github.mirminamirror.qoder.cn.patch.compat.QoderCompletionTriggerMode
import com.github.mirminamirror.qoder.cn.patch.compat.QoderInlayDisposeEvent
import com.github.mirminamirror.qoder.cn.patch.compat.QoderInlayTriggerEvent
import com.github.mirminamirror.qoder.cn.patch.testutil.IntelliJProxyDoubles
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ManualInlayTriggerHandler] 手动补全触发与 BGT 线程安全单元测试。
 */
class QoderTriggerInlayActionTest {
  
  @Test
  fun `bgt visibility check never calls requires-edt isEditorAvailable`() {
    val harness = TriggerHarness()
    
    assertTrue(harness.handler.canShowTriggerAction(harness.project, harness.editor))
    assertEquals(0, harness.isAvailableCallCount)
    
    harness.isViewer = true
    assertFalse(harness.handler.canShowTriggerAction(harness.project, harness.editor))
    
    harness.isViewer = false
    harness.isOneLineMode = true
    assertFalse(harness.handler.canShowTriggerAction(harness.project, harness.editor))
    
    assertFalse(harness.handler.canShowTriggerAction(null, harness.editor))
    assertFalse(harness.handler.canShowTriggerAction(harness.project, null))
    assertEquals(0, harness.isAvailableCallCount)
  }
  
  @Test
  fun `triggerCompletion cancels pending debounce and executes full manual sequence`() {
    val harness = TriggerHarness()
    
    harness.handler.triggerCompletion(harness.project, harness.editor, null)
    
    assertEquals(
      listOf(
        "isAvailable",
        "checkServiceReady:true",
        "cancelPendingDebounce",
        "dispose:TriggerAction",
        "caret:apply",
        "generate:ManualTrigger:Manual:null",
        "markTipsShown",
      ),
      harness.events,
    )
  }
  
  @Test
  fun `triggerCompletion aborts cleanly when editor unavailable or service unready`() {
    val unavailable = TriggerHarness()
    unavailable.isAvailable = false
    unavailable.handler.triggerCompletion(unavailable.project, unavailable.editor, null)
    assertEquals(listOf("isAvailable"), unavailable.events)
    
    val unready = TriggerHarness()
    unready.isServiceReady = false
    unready.handler.triggerCompletion(unready.project, unready.editor, null)
    assertEquals(listOf("isAvailable", "checkServiceReady:true"), unready.events)
  }
  
  @Test
  fun `triggerCompletion forwards fixed length overrides and variant actions run on BGT`() {
    val harness = TriggerHarness()
    val levels = listOf(
      QoderCompletionLengthLevel.LineLevel,
      QoderCompletionLengthLevel.Level1,
      QoderCompletionLengthLevel.Level2,
      QoderCompletionLengthLevel.Level3,
    )
    
    for (level in levels) {
      harness.events.clear()
      harness.handler.triggerCompletion(harness.project, harness.editor, level)
      assertEquals(
        listOf(
          "isAvailable",
          "checkServiceReady:true",
          "cancelPendingDebounce",
          "dispose:TriggerAction",
          "caret:apply",
          "generate:ManualTrigger:Manual:${level.defaultLabel}",
          "markTipsShown",
        ),
        harness.events,
      )
    }
    
    val actions = listOf(
      QoderTriggerInlayAction(),
      QoderTriggerLineInlayAction(),
      QoderTriggerShortInlayAction(),
      QoderTriggerLongInlayAction(),
      QoderTriggerExtraLongInlayAction(),
      QoderTriggerNextEditAction(),
    )
    for (action in actions) {
      assertEquals(ActionUpdateThread.BGT, action.actionUpdateThread)
    }
  }
  
  @Test
  fun `triggerNextEdit cancels pending debounce cleans stale highlight and dispatches NewNesRequestBuilder`() {
    val harness = TriggerHarness().apply { isCaretHighlightActive = true }
    harness.handler.triggerNextEdit(harness.project, harness.editor)
    assertEquals(
      listOf(
        "isAvailable",
        "checkServiceReady:true",
        "cancelPendingDebounce",
        "dispose:TriggerAction",
        "caret:restore",
        "triggerNextEdit",
      ),
      harness.events,
    )
  }
  
  private class TriggerHarness {
    val events = mutableListOf<String>()
    var isAvailable: Boolean = true
    var isServiceReady: Boolean = true
    var isViewer: Boolean = false
    var isOneLineMode: Boolean = false
    var isCaretHighlightActive: Boolean = false
    var isAvailableCallCount: Int = 0
    
    val project: Project = IntelliJProxyDoubles.createProxy { method, _ ->
      when (method.name) {
        "isDisposed" -> false
        else -> IntelliJProxyDoubles.unhandled
      }
    }
    
    val editor: Editor = IntelliJProxyDoubles.createProxy { method, _ ->
      when (method.name) {
        "isDisposed" -> false
        "isViewer" -> isViewer
        "isOneLineMode" -> isOneLineMode
        else -> IntelliJProxyDoubles.unhandled
      }
    }
    
    private val gateway = object : QoderCompletionGateway {
      override fun isEditorAvailable(editor: Editor?): Boolean {
        isAvailableCallCount++
        events.add("isAvailable")
        return isAvailable
      }
      
      override fun hasCompletionInlays(editor: Editor?): Boolean = false
      override fun isCosyInlayRenderer(renderer: Any?): Boolean = false
      override fun isNextPredictionEnabled(): Boolean = false
      override fun isLookupTriggerAllowed(editor: Editor): Boolean = true
      override fun isAutoTriggerEnabled(): Boolean = true
      override fun isCompletionTriggerAllowed(
        editor: Editor,
        oldOffset: Int,
        newOffset: Int,
        commandName: String,
      ): Boolean = true
      
      override fun triggerCursorPreCompletion(editor: Editor) {}
      
      override fun disposeAllInline(editor: Editor, event: QoderInlayDisposeEvent, commandName: String?) {
        val label = if (commandName == null) "dispose:${event.name}" else "dispose:${event.name}:$commandName"
        events.add(label)
      }
      
      override fun generateInlayPreview(
        editor: Editor,
        triggerEvent: QoderInlayTriggerEvent,
        triggerMode: QoderCompletionTriggerMode,
        lengthLevelOverride: QoderCompletionLengthLevel?,
      ) {
        events.add("generate:${triggerEvent.name}:${triggerMode.name}:${lengthLevelOverride?.defaultLabel}")
      }
      
      override fun triggerNextCompletion(editor: Editor) {}
      
      override fun triggerNextEdit(editor: Editor) {
        events.add("triggerNextEdit")
      }
      
      override fun checkServiceReady(project: Project, shouldShowTip: Boolean): Boolean {
        events.add("checkServiceReady:$shouldShowTip")
        return isServiceReady
      }
      
      override fun markInlineTriggerTipsShown() {
        events.add("markTipsShown")
      }
    }
    
    private val caretController = object : QoderCaretHighlightController {
      override fun isHighlightActive(editor: Editor): Boolean = isCaretHighlightActive
      override fun applyCompletionCaret(editor: Editor) {
        events.add("caret:apply")
      }
      
      override fun restoreOriginalCaret(editor: Editor) {
        isCaretHighlightActive = false
        events.add("caret:restore")
      }
    }
    
    val handler = ManualInlayTriggerHandler(
      completionGateway = gateway,
      caretHighlightControllerProvider = { caretController },
      pendingAutoTriggerCanceller = { events.add("cancelPendingDebounce") },
    )
  }
}
