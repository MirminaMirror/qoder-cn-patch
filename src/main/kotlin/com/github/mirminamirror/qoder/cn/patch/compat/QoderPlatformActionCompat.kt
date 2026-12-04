package com.github.mirminamirror.qoder.cn.patch.compat

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.actionSystem.ex.ActionUtil
import com.intellij.openapi.diagnostic.Logger
import java.awt.event.InputEvent
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/**
 * IntelliJ Platform `ActionUtil` 跨版本调度兼容层。
 *
 * 在 241+ 平台优先调用未过时的 `ActionUtil.updateAction` / `ActionUtil.performAction`，
 * 在 231–233 平台通过运行时解析回退到旧版 `ActionUtil` 方法，从而在不引入过时 API 字节码引用的前提下
 * 保持与各版本宿主一致的动作校验、Dumb 模式保护与回调行为。
 */
internal object QoderPlatformActionCompat {
  
  private val logger = Logger.getInstance(QoderPlatformActionCompat::class.java)
  
  private val modernUpdateMethod: Method? by lazy(LazyThreadSafetyMode.PUBLICATION) {
    resolveActionUtilMethod("updateAction", AnAction::class.java, AnActionEvent::class.java)
  }
  
  private val legacyUpdateMethod: Method? by lazy(LazyThreadSafetyMode.PUBLICATION) {
    resolveActionUtilMethod(
      "performDumbAwareUpdate",
      AnAction::class.java,
      AnActionEvent::class.java,
      Boolean::class.java,
    )
  }
  
  private val modernPerformMethod: Method? by lazy(LazyThreadSafetyMode.PUBLICATION) {
    resolveActionUtilMethod("performAction", AnAction::class.java, AnActionEvent::class.java)
  }
  
  private val legacyPerformMethod: Method? by lazy(LazyThreadSafetyMode.PUBLICATION) {
    resolveActionUtilMethod(
      "performActionDumbAwareWithCallbacks",
      AnAction::class.java,
      AnActionEvent::class.java,
    )
  }
  
  private val legacyInvokeMethod: Method? by lazy(LazyThreadSafetyMode.PUBLICATION) {
    resolveActionUtilMethod(
      "invokeAction",
      AnAction::class.java,
      DataContext::class.java,
      String::class.java,
      InputEvent::class.java,
      Runnable::class.java,
    )
  }
  
  /**
   * 执行目标动作的呈现状态更新。
   *
   * @param action 目标上游动作。
   * @param event 当前动作事件上下文。
   */
  fun updateAction(action: AnAction, event: AnActionEvent) {
    val modern = modernUpdateMethod
    if (modern != null) {
      invokeActionUtilMethod(modern, action, event)
      return
    }
    val legacy = legacyUpdateMethod
    if (legacy != null) {
      invokeActionUtilMethod(legacy, action, event, false)
      return
    }
    logger.warn("未解析到可用的 ActionUtil.updateAction 方法，跳过目标动作更新: ${action.javaClass.name}")
    event.presentation.isEnabledAndVisible = false
  }
  
  /**
   * 在当前事件上下文中触发目标动作执行（不额外复制演示模型）。
   *
   * @param action 目标上游动作。
   * @param event 当前动作事件上下文。
   */
  fun performAction(action: AnAction, event: AnActionEvent) {
    val modern = modernPerformMethod
    if (modern != null) {
      invokeActionUtilMethod(modern, action, event)
      return
    }
    val legacy = legacyPerformMethod
    if (legacy != null) {
      invokeActionUtilMethod(legacy, action, event)
      return
    }
    logger.warn("未解析到可用的 ActionUtil.performAction 方法，跳过目标动作执行: ${action.javaClass.name}")
  }
  
  /**
   * 更新并触发目标动作执行，兼容由外部动作事件转调官方选区动作的场景。
   *
   * @param action 目标上游动作。
   * @param event 当前动作事件上下文。
   */
  fun invokeAction(action: AnAction, event: AnActionEvent) {
    if (modernUpdateMethod != null && modernPerformMethod != null) {
      updateAction(action, event)
      if (event.presentation.isEnabled) {
        performAction(action, event)
      }
      return
    }
    val legacyInvoke = legacyInvokeMethod
    if (legacyInvoke != null) {
      invokeActionUtilMethod(legacyInvoke, action, event.dataContext, event.place, event.inputEvent, null)
      return
    }
    updateAction(action, event)
    if (event.presentation.isEnabled) {
      performAction(action, event)
    }
  }
  
  private fun invokeActionUtilMethod(method: Method, vararg args: Any?) {
    try {
      method.invoke(null, *args)
    } catch (e: InvocationTargetException) {
      when (val cause = e.targetException) {
        is RuntimeException -> throw cause
        else -> throw IllegalStateException("调用 ActionUtil.${method.name} 失败", cause ?: e)
      }
    } catch (e: ReflectiveOperationException) {
      throw IllegalStateException("反射调用 ActionUtil.${method.name} 失败", e)
    }
  }
  
  private fun resolveActionUtilMethod(
    methodName: String,
    vararg parameterTypes: Class<*>,
  ): Method? = runCatching {
    ActionUtil::class.java.getMethod(methodName, *parameterTypes)
  }.getOrNull()
}
