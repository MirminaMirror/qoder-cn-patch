package com.github.mirminamirror.qoder.cn.patch.actions

import com.github.mirminamirror.qoder.cn.patch.compat.QoderEditorUiGateway
import com.github.mirminamirror.qoder.cn.patch.configurable.ConfigurableBundle
import com.github.mirminamirror.qoder.cn.patch.statusbar.QoderPatchStatusBarWidget
import com.github.mirminamirror.qoder.cn.patch.statusbar.QoderPatchStatusBarWidgetFactory
import com.github.mirminamirror.qoder.cn.patch.testutil.IntelliJProxyDoubles
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.Presentation
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.SelectionModel
import com.intellij.openapi.project.Project
import com.intellij.util.messages.MessageBus
import com.intellij.util.messages.MessageBusConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.awt.Component
import java.awt.event.MouseEvent

/**
 * 右键委托 Action、选区对话与状态栏组件单元测试。
 */
class QoderActionsAndStatusBarTest {
  
  @Test
  fun `delegating action uses localized bundle title and hides when upstream action missing`() {
    val dummyTarget = object : AnAction() {
      override fun actionPerformed(e: AnActionEvent) {}
    }
    
    val titleKey = "action.com.github.mirminamirror.qoder.cn.patch.OptimizeCode.text"
    val presentAction = object : BaseQoderDelegatingAction("upstream.optimize", titleKey) {
      override fun resolveTargetAction(actionId: String): AnAction = dummyTarget
    }
    assertEquals(ActionUpdateThread.BGT, presentAction.actionUpdateThread)
    
    val presentation = Presentation()
    presentAction.updatePresentation(presentation) {
      presentation.isEnabledAndVisible = true
    }
    assertTrue(presentation.isEnabledAndVisible)
    assertEquals(ConfigurableBundle.message(titleKey), presentation.text)
    
    var invokedTarget: AnAction? = null
    presentAction.performDelegatedAction { target ->
      invokedTarget = target
    }
    assertSame(dummyTarget, invokedTarget)
    
    val missingAction = object : BaseQoderDelegatingAction("upstream.optimize", titleKey) {
      override fun resolveTargetAction(actionId: String): AnAction? = null
    }
    val missingPresentation = Presentation()
    missingAction.updatePresentation(missingPresentation) {
      missingPresentation.isEnabledAndVisible = true
    }
    assertFalse(missingPresentation.isEnabledAndVisible)
    missingAction.performDelegatedAction { fail("Should not forward when upstream action is missing") }
  }
  
  @Test
  fun `selection chat handler checks non-blank selection and delegates to gateway`() {
    val triggeredEditors = mutableListOf<Editor>()
    val handler = SelectionChatHandler(
      editorUiGateway = object : QoderEditorUiGateway {
        override fun showSelectionChatAtCaret(editor: Editor, actionEvent: AnActionEvent?) {
          triggeredEditors.add(editor)
        }
      },
    )
    
    assertFalse(handler.canTriggerSelectionChat(null))
    assertFalse(handler.canTriggerSelectionChat(createEditor(hasSelection = false, selectedText = null)))
    assertFalse(handler.canTriggerSelectionChat(createEditor(hasSelection = true, selectedText = "   ")))
    
    val validEditor = createEditor(hasSelection = true, selectedText = "val x = 1")
    assertTrue(handler.canTriggerSelectionChat(validEditor))
    handler.triggerSelectionChat(validEditor, null)
    assertEquals(1, triggeredEditors.size)
    assertSame(validEditor, triggeredEditors.single())
  }
  
  @Test
  fun `status bar factory and widget align id with plugin xml and open settings on click`() {
    val project = createDummyProject()
    val factory = QoderPatchStatusBarWidgetFactory()
    assertEquals("QoderPatchStatusBarWidget", factory.id)
    assertEquals(ConfigurableBundle.message("statusbar.widget.displayName"), factory.displayName)
    assertTrue(factory.isAvailable(project))
    
    var openedProject: Project? = null
    val widget = QoderPatchStatusBarWidget(project) { openedProject = it }
    assertEquals(factory.id, widget.ID())
    assertEquals("Qoder Completion", widget.getText())
    assertEquals(ConfigurableBundle.message("statusbar.widget.tooltip"), widget.getTooltipText())
    
    val clickEvent = MouseEvent(object : Component() {}, MouseEvent.MOUSE_CLICKED, 0L, 0, 0, 0, 1, false)
    widget.getClickConsumer().consume(clickEvent)
    assertSame(project, openedProject)
  }
  
  private fun createEditor(hasSelection: Boolean, selectedText: String?): Editor {
    val selectionModel = IntelliJProxyDoubles.createProxy<SelectionModel> { method, _ ->
      when (method.name) {
        "hasSelection" -> hasSelection
        "getSelectedText" -> selectedText
        else -> IntelliJProxyDoubles.unhandled
      }
    }
    
    return IntelliJProxyDoubles.createProxy { method, _ ->
      when (method.name) {
        "getSelectionModel" -> selectionModel
        "isDisposed" -> false
        else -> IntelliJProxyDoubles.unhandled
      }
    }
  }
  
  private fun createDummyProject(): Project {
    val busConnection = IntelliJProxyDoubles.createProxy<MessageBusConnection> { _, _ ->
      IntelliJProxyDoubles.unhandled
    }
    val messageBus = IntelliJProxyDoubles.createProxy<MessageBus> { method, _ ->
      when (method.name) {
        "connect" -> busConnection
        else -> IntelliJProxyDoubles.unhandled
      }
    }
    return IntelliJProxyDoubles.createProxy { method, _ ->
      when (method.name) {
        "isDisposed" -> false
        "getMessageBus" -> messageBus
        else -> IntelliJProxyDoubles.unhandled
      }
    }
  }
}
