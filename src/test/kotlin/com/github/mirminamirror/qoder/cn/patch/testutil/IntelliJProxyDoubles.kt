package com.github.mirminamirror.qoder.cn.patch.testutil

import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * 单元测试共享的 IntelliJ Platform 接口动态代理测试桩工具。
 */
object IntelliJProxyDoubles {
  
  /** 表示动态代理拦截器未处理当前调用，应回退为安全默认返回值。 */
  val unhandled: Any = Any()
  
  /**
   * 创建实现平台接口 [T] 的动态代理实例。
   *
   * 当 [interceptor] 返回 [unhandled] 时，自动依据目标方法返回类型返回安全零值或 null。
   *
   * @param T 目标接口类型。
   * @param interceptor 拦截接口方法调用的处理函数。
   * @return 实现接口 [T] 的动态代理实例。
   */
  inline fun <reified T> createProxy(
    crossinline interceptor: (method: Method, args: Array<Any?>) -> Any?,
  ): T {
    val targetInterface = T::class.java
    val instance = Proxy.newProxyInstance(
      targetInterface.classLoader,
      arrayOf(targetInterface),
    ) { _, method, rawArgs ->
      val args = rawArgs ?: emptyArray<Any?>()
      val result = interceptor(method, args)
      if (result === unhandled) {
        defaultReturnValue(method.returnType)
      } else {
        result
      }
    }
    return targetInterface.cast(instance)
  }
  
  /**
   * 返回与 Java 返回类型兼容的安全默认值。
   *
   * @param returnType 方法声明的返回类型。
   * @return 基本类型返回对应的零值，引用类型返回 null。
   */
  fun defaultReturnValue(returnType: Class<*>): Any? = when (returnType) {
    Boolean::class.javaPrimitiveType -> false
    Int::class.javaPrimitiveType -> 0
    Long::class.javaPrimitiveType -> 0L
    else -> null
  }
}
