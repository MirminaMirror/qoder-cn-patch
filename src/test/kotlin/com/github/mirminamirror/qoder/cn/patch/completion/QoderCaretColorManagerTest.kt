package com.github.mirminamirror.qoder.cn.patch.completion

import com.github.mirminamirror.qoder.cn.patch.compat.QoderCompletionGateway
import com.github.mirminamirror.qoder.cn.patch.compat.QoderCompletionLengthLevel
import com.github.mirminamirror.qoder.cn.patch.compat.QoderCompletionTriggerMode
import com.github.mirminamirror.qoder.cn.patch.compat.QoderInlayDisposeEvent
import com.github.mirminamirror.qoder.cn.patch.compat.QoderInlayTriggerEvent
import com.github.mirminamirror.qoder.cn.patch.testutil.IntelliJProxyDoubles
import com.intellij.openapi.Disposable
import com.intellij.openapi.editor.Caret
import com.intellij.openapi.editor.CaretModel
import com.intellij.openapi.editor.CaretVisualAttributes
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorCustomElementRenderer
import com.intellij.openapi.editor.Inlay
import com.intellij.openapi.editor.InlayModel
import com.intellij.openapi.editor.LogicalPosition
import com.intellij.openapi.editor.event.CaretEvent
import com.intellij.openapi.editor.event.CaretListener
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.UserDataHolderBase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import kotlin.time.Duration.Companion.seconds

/**
 * [QoderCaretColorManager] 与 [QoderCaretLifecycleHandler] 并发与生命周期单元测试。
 */
class QoderCaretColorManagerTest {
  
  @Test
  fun `apply and restore preserve distinct original attributes across multiple carets`() {
    val harness = CaretHarness()
    val originalPrimary = CaretVisualAttributes(Color.BLUE, CaretVisualAttributes.Weight.THIN)
    val originalSecondary = CaretVisualAttributes(Color.GREEN, CaretVisualAttributes.Weight.NORMAL)
    harness.primaryCaretAttrs = originalPrimary
    harness.secondaryCaretAttrs = originalSecondary
    
    harness.manager.applyCompletionCaret(harness.editor)
    
    assertTrue(harness.manager.isHighlightActive(harness.editor))
    assertEquals(Color(0x11, 0x22, 0x33), harness.primaryCaretAttrs?.color)
    assertEquals(CaretVisualAttributes.Weight.HEAVY, harness.primaryCaretAttrs?.weight)
    assertEquals(Color(0x11, 0x22, 0x33), harness.secondaryCaretAttrs?.color)
    
    harness.manager.restoreOriginalCaret(harness.editor)
    
    assertFalse(harness.manager.isHighlightActive(harness.editor))
    assertEquals(originalPrimary, harness.primaryCaretAttrs)
    assertEquals(originalSecondary, harness.secondaryCaretAttrs)
  }
  
  @Test
  fun `reapplying highlight cancels previous timeout handle to prevent stale restore`() {
    val harness = CaretHarness()
    harness.hasInlays = false
    
    harness.manager.applyCompletionCaret(harness.editor)
    assertEquals(1, harness.scheduledTimers.size)
    val firstTimer = harness.scheduledTimers[0]
    
    harness.manager.applyCompletionCaret(harness.editor)
    assertTrue(firstTimer.isCancelled)
    assertEquals(2, harness.scheduledTimers.size)
    val secondTimer = harness.scheduledTimers[1]
    assertFalse(secondTimer.isCancelled)
    
    // 若旧定时器依然被调用方尝试执行，应由于 cancelled 标记而不破坏第二轮高亮
    firstTimer.fireIfNotCancelled()
    assertTrue(harness.manager.isHighlightActive(harness.editor))
    
    // 第二轮定时器在无 Inlay 时触发才执行复原
    secondTimer.fireIfNotCancelled()
    assertFalse(harness.manager.isHighlightActive(harness.editor))
  }
  
  @Test
  fun `timeout preserves highlight while completion inlays still exist`() {
    val harness = CaretHarness()
    harness.hasInlays = true
    
    harness.manager.applyCompletionCaret(harness.editor)
    harness.scheduledTimers.single().fireIfNotCancelled()
    
    assertTrue(harness.manager.isHighlightActive(harness.editor))
  }
  
  @Test
  fun `lifecycle handler skips inlay scan on caret move when highlight is inactive`() {
    val harness = CaretHarness()
    harness.lifecycleHandler.onEditorCreated(harness.editor)
    
    // 高亮未激活时移动光标，不应触发反射/全文档 Inlay 扫描
    harness.fireCaretMoved()
    assertEquals(0, harness.hasInlaysQueryCount)
    
    // 模拟 Qoder Inlay 渲染触发高亮后再移动光标，应核查 Inlays 并恢复
    val cosyRenderer = Any()
    harness.cosyRenderers.add(cosyRenderer)
    harness.hasInlays = true
    harness.fireInlayAdded(cosyRenderer)
    assertTrue(harness.manager.isHighlightActive(harness.editor))
    
    harness.hasInlays = false
    harness.fireCaretMoved()
    assertEquals(1, harness.hasInlaysQueryCount)
    assertFalse(harness.manager.isHighlightActive(harness.editor))
  }
  
  @Test
  fun `editor release restores caret and disposes registered listeners`() {
    val harness = CaretHarness()
    harness.lifecycleHandler.onEditorCreated(harness.editor)
    val cosyRenderer = Any()
    harness.cosyRenderers.add(cosyRenderer)
    harness.fireInlayAdded(cosyRenderer)
    assertTrue(harness.manager.isHighlightActive(harness.editor))
    
    harness.lifecycleHandler.onEditorReleased(harness.editor)
    
    assertFalse(harness.manager.isHighlightActive(harness.editor))
    assertTrue(harness.isInlayListenerDisposed)
    assertTrue(harness.isCaretListenerDisposed)
  }
  
  @Test
  fun `disposing disposable controller cleans up non-disposable editor listeners`() {
    val harness = CaretHarness()
    val disposableController = object : QoderCaretHighlightController by harness.manager, Disposable {
      override fun dispose() = Unit
    }
    val handler = QoderCaretLifecycleHandler(
      completionGateway = harness.gateway,
      caretHighlightControllerProvider = { disposableController },
    )
    
    handler.onEditorCreated(harness.editor)
    assertFalse(harness.isInlayListenerDisposed)
    assertFalse(harness.isCaretListenerDisposed)
    
    Disposer.dispose(disposableController)
    assertTrue(harness.isInlayListenerDisposed)
    assertTrue(harness.isCaretListenerDisposed)
  }
  
  @Test
  fun `disposing coordinator cancels pending timers and restores highlighted carets`() {
    val harness = CaretHarness()
    val originalPrimary = CaretVisualAttributes(Color.GRAY, CaretVisualAttributes.Weight.NORMAL)
    harness.primaryCaretAttrs = originalPrimary
    
    harness.manager.applyCompletionCaret(harness.editor)
    assertTrue(harness.manager.isHighlightActive(harness.editor))
    assertEquals(1, harness.scheduledTimers.size)
    assertFalse(harness.scheduledTimers.single().isCancelled)
    
    harness.manager.dispose()
    
    assertTrue(harness.scheduledTimers.single().isCancelled)
    assertFalse(harness.manager.isHighlightActive(harness.editor))
    assertEquals(originalPrimary, harness.primaryCaretAttrs)
  }
  
  private class TimerRecord(private val task: () -> Unit) : CaretTimeoutHandle {
    var isCancelled: Boolean = false
      private set
    
    override fun cancel() {
      isCancelled = true
    }
    
    fun fireIfNotCancelled() {
      if (!isCancelled) {
        task()
      }
    }
  }
  
  private class CaretHarness {
    val userData = UserDataHolderBase()
    val scheduledTimers = mutableListOf<TimerRecord>()
    val cosyRenderers = mutableSetOf<Any>()
    var hasInlays: Boolean = false
    var hasInlaysQueryCount: Int = 0
    var isInlayListenerDisposed: Boolean = false
    var isCaretListenerDisposed: Boolean = false
    
    var primaryCaretAttrs: CaretVisualAttributes? =
      CaretVisualAttributes(null, CaretVisualAttributes.Weight.NORMAL)
    var secondaryCaretAttrs: CaretVisualAttributes? =
      CaretVisualAttributes(null, CaretVisualAttributes.Weight.NORMAL)
    
    private var inlayListener: InlayModel.Listener? = null
    private var caretListener: CaretListener? = null
    
    private val primaryCaret = createCaretProxy({ primaryCaretAttrs }, { primaryCaretAttrs = it })
    private val secondaryCaret = createCaretProxy({ secondaryCaretAttrs }, { secondaryCaretAttrs = it })
    
    private val caretModel: CaretModel = IntelliJProxyDoubles.createProxy { method, args ->
      when (method.name) {
        "getPrimaryCaret" -> primaryCaret
        "getAllCarets" -> listOf(primaryCaret, secondaryCaret)
        "addCaretListener" -> {
          caretListener = args[0] as? CaretListener
          val parentDisposable = args[1] as? Disposable
          if (parentDisposable != null) {
            Disposer.register(parentDisposable) { isCaretListenerDisposed = true }
          }
          null
        }
        else -> IntelliJProxyDoubles.unhandled
      }
    }
    
    private val inlayModel: InlayModel = IntelliJProxyDoubles.createProxy { method, args ->
      when (method.name) {
        "addListener" -> {
          inlayListener = args[0] as? InlayModel.Listener
          val parentDisposable = args[1] as? Disposable
          if (parentDisposable != null) {
            Disposer.register(parentDisposable) { isInlayListenerDisposed = true }
          }
          null
        }
        else -> IntelliJProxyDoubles.unhandled
      }
    }
    
    val editor: Editor = IntelliJProxyDoubles.createProxy { method, args ->
      when (method.name) {
        "getUserData", "putUserData" -> method.invoke(userData, *args)
        "getCaretModel" -> caretModel
        "getInlayModel" -> inlayModel
        "isDisposed" -> false
        else -> IntelliJProxyDoubles.unhandled
      }
    }
    
    val gateway: QoderCompletionGateway = object : QoderCompletionGateway {
      override fun isEditorAvailable(editor: Editor?): Boolean = true
      
      override fun hasCompletionInlays(editor: Editor?): Boolean {
        hasInlaysQueryCount++
        return hasInlays
      }
      
      override fun isCosyInlayRenderer(renderer: Any?): Boolean = renderer != null && renderer in cosyRenderers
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
      override fun disposeAllInline(editor: Editor, event: QoderInlayDisposeEvent, commandName: String?) {}
      override fun generateInlayPreview(
        editor: Editor,
        triggerEvent: QoderInlayTriggerEvent,
        triggerMode: QoderCompletionTriggerMode,
        lengthLevelOverride: QoderCompletionLengthLevel?,
      ) {
      }
      
      override fun triggerNextCompletion(editor: Editor) {}
      override fun triggerNextEdit(editor: Editor) {}
      override fun checkServiceReady(project: Project, shouldShowTip: Boolean): Boolean = true
      override fun markInlineTriggerTipsShown() {}
    }
    
    val manager = DefaultQoderCaretHighlightController(
      completionGateway = gateway,
      settingsProvider = {
        CaretHighlightSettings(
          isColorEnabled = true,
          colorHex = "#112233",
          isBold = true,
        )
      },
      edtRunner = { action -> action() },
      timeoutScheduler = { delay, task ->
        assertEquals(15.seconds, delay)
        TimerRecord(task).also { scheduledTimers.add(it) }
      },
    )
    
    val lifecycleHandler = QoderCaretLifecycleHandler(
      completionGateway = gateway,
      caretHighlightControllerProvider = { manager },
    )
    
    fun fireInlayAdded(rendererToken: Any) {
      val renderer = IntelliJProxyDoubles.createProxy<EditorCustomElementRenderer> { _, _ ->
        IntelliJProxyDoubles.unhandled
      }
      // 直接借助同一 token 验证 isCosyInlayRenderer 分派路径
      cosyRenderers.add(renderer)
      val inlay = IntelliJProxyDoubles.createProxy<Inlay<*>> { method, _ ->
        when (method.name) {
          "getRenderer" -> if (rendererToken in cosyRenderers) renderer else rendererToken
          else -> IntelliJProxyDoubles.unhandled
        }
      }
      inlayListener?.onAdded(inlay)
    }
    
    fun fireCaretMoved() {
      val pos = LogicalPosition(0, 0)
      caretListener?.caretPositionChanged(CaretEvent(primaryCaret, pos, pos))
    }
    
    private fun createCaretProxy(
      getter: () -> CaretVisualAttributes?,
      setter: (CaretVisualAttributes?) -> Unit,
    ): Caret = IntelliJProxyDoubles.createProxy { method, args ->
      when (method.name) {
        "getEditor" -> editor
        "getVisualAttributes" -> getter()
        "setVisualAttributes" -> {
          setter(args[0] as? CaretVisualAttributes)
          null
        }
        else -> IntelliJProxyDoubles.unhandled
      }
    }
  }
}
