package com.github.mirminamirror.qoder.cn.patch.statusbar

import com.github.mirminamirror.qoder.cn.patch.configurable.ConfigurableBundle
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.StatusBar
import com.intellij.openapi.wm.StatusBarWidget
import com.intellij.openapi.wm.impl.status.EditorBasedWidget
import com.intellij.util.Consumer
import java.awt.Component
import java.awt.event.MouseEvent

/**
 * 状态栏 `Qoder Completion` 快捷设置入口组件。
 *
 * 仅在存在活动编辑器上下文时显示；点击后调用 [openSettingsAction] 打开补丁插件设置页。
 *
 * @param project 关联的 IntelliJ 工程实例。
 * @param openSettingsAction 用户点击组件时执行的设置弹窗打开动作。
 */
class QoderPatchStatusBarWidget(
  project: Project,
  private val openSettingsAction: (Project) -> Unit,
) : EditorBasedWidget(project), StatusBarWidget.TextPresentation {
  
  override fun getAlignment(): Float = Component.CENTER_ALIGNMENT
  
  override fun ID(): String = QoderPatchStatusBarWidgetFactory.WIDGET_ID
  
  override fun getPresentation(): StatusBarWidget.WidgetPresentation = this
  
  override fun getText(): String = "Qoder Completion"
  
  override fun getTooltipText(): String = ConfigurableBundle.message("statusbar.widget.tooltip")
  
  override fun getClickConsumer(): Consumer<MouseEvent> = Consumer {
    if (!project.isDisposed) {
      openSettingsAction(project)
    }
  }
  
  override fun install(statusBar: StatusBar) {
    // 纯文本点击式组件无需订阅额外编辑器事件
  }
}
