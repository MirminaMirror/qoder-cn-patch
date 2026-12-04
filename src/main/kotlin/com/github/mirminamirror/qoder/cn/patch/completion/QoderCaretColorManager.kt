package com.github.mirminamirror.qoder.cn.patch.completion

import com.github.mirminamirror.qoder.cn.patch.compat.QoderCompletionGateway
import com.github.mirminamirror.qoder.cn.patch.compat.QoderGatewayProvider
import com.github.mirminamirror.qoder.cn.patch.configurable.QoderPatchState
import com.github.mirminamirror.qoder.cn.patch.util.parseCaretColor
import com.github.mirminamirror.qoder.cn.patch.util.runOnEdt
import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.Caret
import com.intellij.openapi.editor.CaretVisualAttributes
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.util.Key
import com.intellij.util.concurrency.AppExecutorUtil
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * 编辑器补全光标视觉高亮生命周期控制契约。
 */
interface QoderCaretHighlightController {
  
  /**
   * 判断指定编辑器当前是否正处于补全光标高亮状态。
   *
   * @param editor 目标编辑器。
   * @return 已激活高亮且编辑器未释放时返回 true。
   */
  fun isHighlightActive(editor: Editor): Boolean
  
  /**
   * 在满足用户配置时对指定编辑器应用补全高亮光标样式，并刷新超时兜底任务。
   *
   * @param editor 目标编辑器。
   */
  fun applyCompletionCaret(editor: Editor)
  
  /**
   * 幂等恢复指定编辑器各光标在补全前的原始视觉样式。
   *
   * @param editor 目标编辑器。
   */
  fun restoreOriginalCaret(editor: Editor)
}

/**
 * Qoder 代码补全期间的应用级光标高亮管理服务。
 *
 * 在补全发起或官方行内建议渲染时切换编辑器光标颜色与加粗状态，并在补全结束、光标移开、
 * 编辑器销毁或兜底超时到达时幂等恢复原始光标样式。
 */
@Service(Service.Level.APP)
class QoderCaretColorManager : QoderCaretHighlightController, Disposable {
  
  private val controller = DefaultQoderCaretHighlightController(
    completionGateway = QoderGatewayProvider.completionGateway,
    settingsProvider = ::readCurrentHighlightSettings,
    edtRunner = ::runOnEdt,
    timeoutScheduler = ::scheduleWithAppExecutor,
  )
  
  override fun isHighlightActive(editor: Editor): Boolean =
    controller.isHighlightActive(editor)
  
  override fun applyCompletionCaret(editor: Editor) {
    controller.applyCompletionCaret(editor)
  }
  
  override fun restoreOriginalCaret(editor: Editor) {
    controller.restoreOriginalCaret(editor)
  }
  
  override fun dispose() {
    controller.dispose()
  }
  
  companion object {
    
    /**
     * 获取应用级 [QoderCaretColorManager] 服务实例。
     *
     * @return 当前应用容器托管的单例。
     */
    @JvmStatic
    fun getInstance(): QoderCaretColorManager = service()
    
    private fun readCurrentHighlightSettings(): CaretHighlightSettings {
      val state = QoderPatchState.getInstance()
      return CaretHighlightSettings(
        isColorEnabled = state.isCompletionCaretColorEnabled,
        colorHex = state.completionCaretColorHex,
        isBold = state.isCompletionCaretBold,
      )
    }
    
    private fun scheduleWithAppExecutor(delay: Duration, onTimeout: () -> Unit): CaretTimeoutHandle {
      val future: ScheduledFuture<*> = AppExecutorUtil.getAppScheduledExecutorService().schedule(
        onTimeout,
        delay.inWholeMilliseconds,
        TimeUnit.MILLISECONDS,
      )
      return CaretTimeoutHandle { future.cancel(false) }
    }
  }
}

/**
 * 纯逻辑的 [QoderCaretHighlightController] 默认实现。
 *
 * 按编辑器维度聚合原始光标快照与单个防呆超时句柄，确保多光标互不覆盖、重复触发时自动取消旧定时器，
 * 并通过 [edtRunner] 将一切编辑器样式变更严格收敛至 EDT 线程。
 *
 * @param completionGateway 用于核验编辑器是否仍存在补全浮层的官方网关。
 * @param settingsProvider 动态读取用户最新高亮配置快照的提供器。
 * @param edtRunner 负责将代码块派发到 EDT 执行的调度函数。
 * @param timeoutScheduler 延迟超时调度函数。
 */
class DefaultQoderCaretHighlightController(
  private val completionGateway: QoderCompletionGateway,
  private val settingsProvider: () -> CaretHighlightSettings,
  private val edtRunner: (action: () -> Unit) -> Unit,
  private val timeoutScheduler: (delay: Duration, onTimeout: () -> Unit) -> CaretTimeoutHandle,
) : QoderCaretHighlightController {
  
  private val trackedEditors: MutableSet<Editor> = Collections.newSetFromMap(WeakHashMap())
  
  override fun isHighlightActive(editor: Editor): Boolean =
    !editor.isDisposed && editor.getUserData(highlightSessionKey)?.isHighlightActive == true
  
  override fun applyCompletionCaret(editor: Editor) {
    if (editor.isDisposed) return
    val initialSettings = settingsProvider()
    if (!initialSettings.isColorEnabled) return
    
    edtRunner {
      if (editor.isDisposed) return@edtRunner
      val latestSettings = settingsProvider()
      if (!latestSettings.isColorEnabled) {
        restoreOriginalCaretOnEdt(editor)
        return@edtRunner
      }
      
      val session = getOrCreateSession(editor)
      captureOriginalAttributesIfNeeded(editor, session)
      
      val targetColor = latestSettings.colorHex.parseCaretColor()
      val weight = if (latestSettings.isBold) {
        CaretVisualAttributes.Weight.HEAVY
      } else {
        CaretVisualAttributes.Weight.NORMAL
      }
      val highlightAttrs = CaretVisualAttributes(targetColor, weight)
      for (caret in editor.caretModel.allCarets) {
        caret.visualAttributes = highlightAttrs
      }
      
      rescheduleFallbackTimeout(editor, session)
    }
  }
  
  override fun restoreOriginalCaret(editor: Editor) {
    if (editor.isDisposed) return
    edtRunner {
      restoreOriginalCaretOnEdt(editor)
    }
  }
  
  /**
   * 释放控制器持有的全部定时任务与编辑器高亮会话。
   */
  fun dispose() {
    val editors = synchronized(trackedEditors) {
      trackedEditors.toList().also { trackedEditors.clear() }
    }
    for (editor in editors) {
      val session = editor.getUserData(highlightSessionKey)
      session?.pendingTimeoutHandle?.cancel()
      session?.pendingTimeoutHandle = null
      if (!editor.isDisposed) {
        edtRunner {
          restoreOriginalCaretOnEdt(editor)
        }
      }
    }
  }
  
  private fun getOrCreateSession(editor: Editor): CaretHighlightSession =
    editor.getUserData(highlightSessionKey) ?: CaretHighlightSession().also {
      editor.putUserData(highlightSessionKey, it)
      synchronized(trackedEditors) {
        trackedEditors.add(editor)
      }
    }
  
  private fun captureOriginalAttributesIfNeeded(
    editor: Editor,
    session: CaretHighlightSession,
  ) {
    if (!session.isHighlightActive) {
      session.originalAttributes.clear()
      session.isHighlightActive = true
    }
    for (caret in editor.caretModel.allCarets) {
      if (!session.originalAttributes.containsKey(caret)) {
        session.originalAttributes[caret] = caret.visualAttributes
      }
    }
  }
  
  private fun rescheduleFallbackTimeout(
    editor: Editor,
    session: CaretHighlightSession,
  ) {
    session.pendingTimeoutHandle?.cancel()
    val expectedGeneration = ++session.timeoutGeneration
    session.pendingTimeoutHandle = timeoutScheduler(defaultFallbackRestoreDelay) {
      if (editor.isDisposed) return@timeoutScheduler
      edtRunner {
        if (!editor.isDisposed &&
            editor.getUserData(highlightSessionKey) === session &&
            session.timeoutGeneration == expectedGeneration &&
            !completionGateway.hasCompletionInlays(editor)
        ) {
          restoreOriginalCaretOnEdt(editor)
        }
      }
    }
  }
  
  private fun restoreOriginalCaretOnEdt(editor: Editor) {
    if (editor.isDisposed) return
    synchronized(trackedEditors) {
      trackedEditors.remove(editor)
    }
    val session = editor.getUserData(highlightSessionKey) ?: return
    session.pendingTimeoutHandle?.cancel()
    session.pendingTimeoutHandle = null
    session.timeoutGeneration++
    if (!session.isHighlightActive) return
    
    session.isHighlightActive = false
    editor.putUserData(highlightSessionKey, null)
    
    for (caret in editor.caretModel.allCarets) {
      caret.visualAttributes = session.originalAttributes[caret] ?: defaultNormalCaretAttributes
    }
  }
  
  private class CaretHighlightSession {
    var isHighlightActive: Boolean = false
    val originalAttributes: MutableMap<Caret, CaretVisualAttributes?> = WeakHashMap()
    var pendingTimeoutHandle: CaretTimeoutHandle? = null
    var timeoutGeneration: Long = 0L
  }
  
  private companion object {
    val defaultFallbackRestoreDelay: Duration = 15.seconds
    
    val defaultNormalCaretAttributes = CaretVisualAttributes(null, CaretVisualAttributes.Weight.NORMAL)
    
    val highlightSessionKey: Key<CaretHighlightSession?> =
      Key.create("qoder.cn.patch.caretHighlightSession")
  }
}

/**
 * 补全期间光标高亮配置快照。
 *
 * @property isColorEnabled 是否在补全期间切换光标颜色。
 * @property colorHex 自定义光标十六进制颜色字符串。
 * @property isBold 是否在补全期间加粗显示光标。
 */
data class CaretHighlightSettings(
  val isColorEnabled: Boolean,
  val colorHex: String,
  val isBold: Boolean,
)

/**
 * 可取消的超时恢复句柄，隔离底层定时调度细节。
 */
fun interface CaretTimeoutHandle {
  
  /**
   * 取消尚未执行的超时任务。
   */
  fun cancel()
}
