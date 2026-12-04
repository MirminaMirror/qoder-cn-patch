package com.github.mirminamirror.qoder.cn.patch.compat

import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.application.ApplicationManager

/**
 * Qoder 上游兼容层网关共享装配入口。
 *
 * 仅用于 `plugin.xml` 无参注册的平台扩展点获取运行时默认网关实例。
 */
object QoderGatewayProvider {
  
  private val reflectionKernel = QoderReflectionKernel(
    classLoaderProvider = { QoderGatewayProvider::class.java.classLoader },
    applicationProvider = { ApplicationManager.getApplication() },
  )
  
  val completionGateway: QoderCompletionGateway = QoderReflectionCompletionGateway(reflectionKernel)
  
  val settingsGateway: QoderSettingsGateway = QoderReflectionSettingsGateway(reflectionKernel)
  
  val editorUiGateway: QoderEditorUiGateway = QoderReflectionEditorUiGateway(
    reflectionKernel = reflectionKernel,
    selectionChatActionInvoker = { actionEvent ->
      val event = actionEvent ?: return@QoderReflectionEditorUiGateway false
      val action = ActionManager.getInstance()?.getAction(
        QoderReflectionEditorUiGateway.SELECTION_CHAT_ACTION_ID,
      ) ?: return@QoderReflectionEditorUiGateway false
      QoderPlatformActionCompat.invokeAction(action, event)
      true
    },
  )
}
