package com.github.mirminamirror.qoder.cn.patch.util

import com.intellij.openapi.application.Application
import com.intellij.openapi.application.ApplicationManager

/**
 * 确保给定操作在 IntelliJ 事件派发线程（EDT）执行。
 *
 * 当前已位于 EDT 时立即同步执行；否则通过 [Application.invokeLater] 投递至 EDT 队列异步执行。
 *
 * @param action 必须在 EDT 执行的回调逻辑。
 */
fun runOnEdt(action: () -> Unit) {
  val application = ApplicationManager.getApplication() ?: return
  if (application.isDispatchThread) {
    action()
  } else {
    application.invokeLater(action)
  }
}
