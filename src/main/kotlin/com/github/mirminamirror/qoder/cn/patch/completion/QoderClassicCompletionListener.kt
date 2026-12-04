package com.github.mirminamirror.qoder.cn.patch.completion

import com.github.mirminamirror.qoder.cn.patch.compat.QoderGatewayProvider
import com.github.mirminamirror.qoder.cn.patch.configurable.QoderPatchState
import com.intellij.codeInsight.template.TemplateManager
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.CommandEvent
import com.intellij.openapi.command.CommandListener
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorKind
import com.intellij.openapi.editor.EditorModificationUtil
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.util.Alarm
import java.util.ResourceBundle
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * 项目级经典行内补全协调服务，托管 [ClassicCompletionCoordinator] 状态机及防抖 [Alarm] 生命周期。
 *
 * 独立作为项目级服务持有 [Disposable] 与 [Alarm]，既避免动态卸载插件时对 [Project] 的生命周期泄漏，
 * 也支持手动触发 Action 在需要时直接作废挂起的自动打字防抖定时器。
 *
 * @param project 服务所属的 IntelliJ 工程实例。
 */
@Service(Service.Level.PROJECT)
class QoderClassicCompletionService(private val project: Project) : Disposable {
  
  private val debounceAlarm = Alarm(Alarm.ThreadToUse.SWING_THREAD, this)
  
  /** 当前工程内的经典行内补全协调器实例。 */
  val coordinator: ClassicCompletionCoordinator = ClassicCompletionCoordinator(
    completionGateway = QoderGatewayProvider.completionGateway,
    caretHighlightController = QoderCaretColorManager.getInstance(),
    host = ProjectClassicCompletionHost(project, debounceAlarm),
  )
  
  /**
   * 立即作废当前工程挂起的自动补全防抖任务。
   */
  fun cancelPendingAutoTrigger() {
    coordinator.cancelPendingAutoTrigger()
    debounceAlarm.cancelAllRequests()
  }
  
  override fun dispose() {
    cancelPendingAutoTrigger()
  }
  
  private class ProjectClassicCompletionHost(
    private val project: Project,
    private val debounceAlarm: Alarm,
  ) : ClassicCompletionHost {
    
    override val isFallbackEnabled: Boolean
      get() = QoderPatchState.getInstance().isClassicCompletionEnabled
    
    override val isDisposed: Boolean
      get() = project.isDisposed
    
    override val autoTriggerDebounceDelay: Duration
      get() = QoderPatchState.getInstance().autoTriggerDebounceDelayMs.coerceAtLeast(0).milliseconds
    
    override fun isTypingCommand(commandName: String): Boolean =
      commandName in typingCommandNames
    
    override fun findMainEditor(document: Document): Editor? {
      val editor = FileEditorManager.getInstance(project).selectedTextEditor ?: return null
      if (editor.editorKind != EditorKind.MAIN_EDITOR) return null
      return if (editor.document === document) editor else null
    }
    
    override fun hasActiveTemplate(editor: Editor): Boolean =
      TemplateManager.getInstance(project).getActiveTemplate(editor) != null
    
    override fun isModificationAllowed(editor: Editor): Boolean =
      EditorModificationUtil.checkModificationAllowed(editor)
    
    override fun scheduleAsyncOnEdt(task: () -> Unit) {
      ApplicationManager.getApplication()?.invokeLater(task)
    }
    
    override fun scheduleDebouncedEdt(delay: Duration, task: () -> Unit): AutoTriggerDebounceHandle {
      val cancelled = AtomicBoolean(false)
      debounceAlarm.cancelAllRequests()
      if (!project.isDisposed) {
        debounceAlarm.addRequest(
          {
            if (!cancelled.get() && !project.isDisposed) {
              task()
            }
          },
          delay.inWholeMilliseconds,
        )
      }
      return AutoTriggerDebounceHandle {
        cancelled.set(true)
        debounceAlarm.cancelAllRequests()
      }
    }
    
    companion object {
      // 避开被 IntelliJ Platform 标记 @Internal 的 EditorBundle 静态引用，同时兼容多语言包打字命令名
      private val typingCommandNames: Set<String> = buildSet {
        add("Typing")
        add("输入")
        runCatching {
          ResourceBundle.getBundle("messages.EditorBundle").getString("typing.in.editor.command.name")
        }.getOrNull()?.takeIf { it.isNotBlank() }?.let(::add)
      }
    }
  }
}

/**
 * 项目级经典行内补全兜底命令监听器。
 *
 * 将当前工程内的 `CommandListener` 事件委托给 [QoderClassicCompletionService]，
 * 在官方 NEXT 编码预测关闭且插件兜底开关开启时恢复自动补全与采纳后连环预测行为。
 *
 * @param project 监听器所属的 IntelliJ 工程实例。
 */
class QoderClassicCompletionListener(private val project: Project) : CommandListener {
  
  override fun commandStarted(event: CommandEvent) {
    if (event.project !== project || project.isDisposed) return
    project.service<QoderClassicCompletionService>().coordinator.onCommandStarted(event.document)
  }
  
  override fun commandFinished(event: CommandEvent) {
    if (event.project !== project || project.isDisposed) return
    project.service<QoderClassicCompletionService>().coordinator.onCommandFinished(
      event.document,
      event.commandName,
    )
  }
}
