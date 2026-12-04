package com.github.mirminamirror.qoder.cn.patch.completion

import com.github.mirminamirror.qoder.cn.patch.compat.QoderCompletionGateway
import com.github.mirminamirror.qoder.cn.patch.compat.QoderGatewayProvider
import com.intellij.openapi.Disposable
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.Inlay
import com.intellij.openapi.editor.InlayModel
import com.intellij.openapi.editor.event.CaretEvent
import com.intellij.openapi.editor.event.CaretListener
import com.intellij.openapi.editor.event.EditorFactoryEvent
import com.intellij.openapi.editor.event.EditorFactoryListener
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.Key

/**
 * 编辑器生命周期监听器，负责在编辑器创建与释放时维护补全光标高亮所需监听器及资源回收。
 */
class QoderCaretEditorListener : EditorFactoryListener {
  
  private val handler = QoderCaretLifecycleHandler(
    completionGateway = QoderGatewayProvider.completionGateway,
    caretHighlightControllerProvider = { QoderCaretColorManager.getInstance() },
  )
  
  override fun editorCreated(event: EditorFactoryEvent) {
    handler.onEditorCreated(event.editor)
  }
  
  override fun editorReleased(event: EditorFactoryEvent) {
    handler.onEditorReleased(event.editor)
  }
}

/**
 * 编辑器级 Inlay 与光标移动监听协调器。
 *
 * 为每个编辑器分配独立的可释放节点，在编辑器关闭或宿主释放时一并注销监听器，
 * 并利用无反射活跃标记剪枝高频光标移动事件。
 *
 * @param completionGateway 官方补全 Inlay 识别网关。
 * @param caretHighlightControllerProvider 光标高亮控制器提供器。
 */
class QoderCaretLifecycleHandler(
  private val completionGateway: QoderCompletionGateway,
  private val caretHighlightControllerProvider: () -> QoderCaretHighlightController,
) {
  
  /**
   * 为新打开的编辑器挂载官方补全 Inlay 与光标位置变化监听器。
   *
   * @param editor 新创建的编辑器实例；已释放时直接跳过。
   */
  fun onEditorCreated(editor: Editor) {
    if (editor.isDisposed) return
    val parentDisposable = caretHighlightControllerProvider() as? Disposable
    val listenerDisposable = if (parentDisposable != null) {
      Disposer.newDisposable(parentDisposable, "QoderCaretEditorListener")
    } else {
      Disposer.newDisposable("QoderCaretEditorListener")
    }
    editor.putUserData(editorListenerDisposableKey, listenerDisposable)
    
    editor.inlayModel.addListener(
      object : InlayModel.Listener {
        override fun onAdded(inlay: Inlay<*>) {
          if (completionGateway.isCosyInlayRenderer(inlay.renderer)) {
            caretHighlightControllerProvider().applyCompletionCaret(editor)
          }
        }
        
        override fun onRemoved(inlay: Inlay<*>) {
          if (completionGateway.isCosyInlayRenderer(inlay.renderer) &&
              !completionGateway.hasCompletionInlays(editor)
          ) {
            caretHighlightControllerProvider().restoreOriginalCaret(editor)
          }
        }
        
        override fun onUpdated(inlay: Inlay<*>, changeFlags: Int) {
          if (completionGateway.isCosyInlayRenderer(inlay.renderer)) {
            caretHighlightControllerProvider().applyCompletionCaret(editor)
          }
        }
      },
      listenerDisposable,
    )
    
    editor.caretModel.addCaretListener(
      object : CaretListener {
        override fun caretPositionChanged(event: CaretEvent) {
          val controller = caretHighlightControllerProvider()
          if (!controller.isHighlightActive(editor)) return
          if (!completionGateway.hasCompletionInlays(editor)) {
            controller.restoreOriginalCaret(editor)
          }
        }
      },
      listenerDisposable,
    )
  }
  
  /**
   * 编辑器关闭前强制恢复原始光标样式并注销对应监听生命周期节点。
   *
   * @param editor 即将释放的编辑器实例。
   */
  fun onEditorReleased(editor: Editor) {
    caretHighlightControllerProvider().restoreOriginalCaret(editor)
    val disposable = editor.getUserData(editorListenerDisposableKey)
    if (disposable != null) {
      editor.putUserData(editorListenerDisposableKey, null)
      Disposer.dispose(disposable)
    }
  }
  
  private companion object {
    val editorListenerDisposableKey: Key<Disposable?> =
      Key.create("qoder.cn.patch.caretEditorListenerDisposable")
  }
}
