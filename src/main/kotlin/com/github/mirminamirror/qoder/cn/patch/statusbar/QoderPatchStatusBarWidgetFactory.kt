package com.github.mirminamirror.qoder.cn.patch.statusbar

import com.github.mirminamirror.qoder.cn.patch.configurable.ConfigurableBundle
import com.github.mirminamirror.qoder.cn.patch.configurable.QoderPatchConfigurable
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.StatusBar
import com.intellij.openapi.wm.StatusBarWidget
import com.intellij.openapi.wm.StatusBarWidgetFactory

/**
 * 状态栏设置入口组件工厂。
 *
 * 所返回的组件标识符 [getId] 必须与 `plugin.xml` 中的 `statusBarWidgetFactory` 注册项保持一致。
 */
class QoderPatchStatusBarWidgetFactory : StatusBarWidgetFactory {
  
  override fun getId(): String = WIDGET_ID
  
  override fun getDisplayName(): String = ConfigurableBundle.message("statusbar.widget.displayName")
  
  override fun isAvailable(project: Project): Boolean = true
  
  override fun createWidget(project: Project): StatusBarWidget =
    QoderPatchStatusBarWidget(project, ::openPatchSettingsDialog)
  
  override fun canBeEnabledOn(statusBar: StatusBar): Boolean = true
  
  override fun disposeWidget(widget: StatusBarWidget) {
    widget.dispose()
  }
  
  private fun openPatchSettingsDialog(targetProject: Project) {
    ShowSettingsUtil.getInstance().showSettingsDialog(targetProject, QoderPatchConfigurable::class.java)
  }
  
  companion object {
    /** 状态栏组件的全局唯一标识符。 */
    const val WIDGET_ID: String = "QoderPatchStatusBarWidget"
  }
}
