package com.github.mirminamirror.qoder.cn.patch.compat

import com.intellij.openapi.application.Application
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.progress.ProcessCanceledException
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException

/**
 * Qoder 上游插件双命名空间反射兼容内核。
 *
 * 按优先级自动探测 `com.qoder.intellij.*`（`2026.1126+`）与 `com.alibabacloud.intellij.qoder.*`
 * （`2026.814–2026.1030`），并对类、方法、枚举常量与服务查找维护正向及负向缓存。
 * 所有反射与目标调用异常均会被统一拦截告警，取消控制流异常（[ProcessCanceledException]、
 * [CancellationException]）直接原样透传，避免吞掉协程或进度取消信号。
 *
 * @param classLoaderProvider 用于加载上游插件类的类加载器提供器。
 * @param applicationProvider 用于回退查询应用级服务的宿主 [Application] 提供器。
 */
class QoderReflectionKernel(
  private val classLoaderProvider: () -> ClassLoader,
  private val applicationProvider: () -> Application?,
) {
  
  @Volatile
  private var preferredNamespace: QoderNamespace? = null
  
  private val classCache = ConcurrentHashMap<String, CacheEntry<Class<*>>>()
  private val constructorCache = ConcurrentHashMap<String, CacheEntry<Constructor<*>>>()
  private val methodCache = ConcurrentHashMap<String, CacheEntry<Method>>()
  private val enumCache = ConcurrentHashMap<String, CacheEntry<Any>>()
  private val staticFieldCache = ConcurrentHashMap<String, CacheEntry<Field>>()
  private val serviceCache = ConcurrentHashMap<String, Any>()
  private val loggedFailures = ConcurrentHashMap.newKeySet<String>()
  
  /**
   * 按相对类名解析上游类对象，支持跨命名空间回退与负向缓存。
   *
   * @param relativeName 相对于 Qoder 根包的类名（例如 `editor.CosyInlayManager`）。
   * @return 匹配到的 [Class]；不可用时返回 null。
   */
  fun resolveClass(relativeName: String): Class<*>? = classCache.resolveCached(relativeName) {
    val loader = classLoaderProvider()
    val preferred = preferredNamespace
    val candidates = if (preferred == null) {
      QoderNamespace.entries
    } else {
      listOf(preferred) + QoderNamespace.entries.filter { it != preferred }
    }
    
    for (candidate in candidates) {
      val loaded = loadClassOrNull("${candidate.basePackage}.$relativeName", loader)
      if (loaded != null) {
        if (preferredNamespace == null) {
          preferredNamespace = candidate
        }
        return@resolveCached loaded
      }
    }
    
    null
  }
  
  /**
   * 解析指定相对枚举类的枚举常量。
   *
   * @param relativeEnumName 相对于 Qoder 根包的枚举类名。
   * @param constantName 枚举常量名称。
   * @return 包含枚举类型与常量实例的 [EnumConstantResult]；未命中时返回 null。
   */
  fun resolveEnumConstant(relativeEnumName: String, constantName: String): EnumConstantResult? {
    val enumClass = resolveClass(relativeEnumName) ?: return null
    val constant = enumCache.resolveCached("$relativeEnumName#$constantName") {
      enumClass.enumConstants?.firstOrNull { (it as? Enum<*>)?.name == constantName }
    } ?: return null
    return EnumConstantResult(enumClass, constant)
  }
  
  /**
   * 解析并缓存官方应用级服务实例。
   *
   * 按 `2026.917+` `ApplicationServices` 静态门面、`ProductRuntime` 桥接器及宿主
   * [Application.getService] 的顺序逐级降级查找；仅在成功取得非空实例后缓存。
   *
   * @param relativeServiceName 相对于 Qoder 根包的服务接口或实现类名。
   * @param accessorName `ApplicationServices` 上对应的无参获取方法名。
   * @return 官方服务实例；未就绪或不存在时返回 null。
   */
  fun resolveApplicationService(relativeServiceName: String, accessorName: String): Any? {
    val cachedService = serviceCache[relativeServiceName]
    if (cachedService != null) return cachedService
    val serviceClass = resolveClass(relativeServiceName) ?: return null
    
    val service = resolveStaticMethod(
      relativeClassName = "service.ApplicationServices",
      methodName = accessorName,
      parameterTypes = emptyArray(),
    )?.invoke() ?: resolveStaticMethod(
      relativeClassName = "product.ProductRuntime",
      methodName = "applicationServiceOrNull",
      parameterTypes = arrayOf(Class::class.java),
    )?.invoke(serviceClass) ?: executeGuarded(
      failureKey = "appService:$relativeServiceName",
      failureMessage = "通过 Application.getService 获取服务失败: $relativeServiceName",
    ) {
      // serviceClass 为运行期跨命名空间动态加载的 Class<*>，DevKit 会静态推断为 Object 并误报未注册服务
      @Suppress("IncorrectServiceRetrieving")
      applicationProvider()?.getService(serviceClass)
    }
    
    return service?.also { serviceCache[relativeServiceName] = it }
  }
  
  /**
   * 解析官方类上匹配签名的公开静态方法句柄（不校验返回值具体类型）。
   *
   * @param relativeClassName 相对于 Qoder 根包的类名。
   * @param methodName 静态方法名。
   * @param parameterTypes 方法参数类型数组。
   * @return 方法句柄；类或方法缺失时返回 null。
   */
  fun resolveStaticMethod(
    relativeClassName: String,
    methodName: String,
    parameterTypes: Array<Class<*>>,
  ): ReflectedMethod<Any>? = resolveStaticMethodInternal(relativeClassName, methodName, parameterTypes, null)
  
  /**
   * 解析官方类上匹配签名与返回类型的公开静态方法句柄。
   *
   * @param R 期望的返回类型。
   * @param relativeClassName 相对于 Qoder 根包的类名。
   * @param methodName 静态方法名。
   * @param parameterTypes 方法参数类型数组。
   * @param expectedReturnType 期望的返回类型。
   * @return 已校验通过的方法句柄；类或方法缺失、返回类型不匹配时返回 null。
   */
  fun <R> resolveTypedStaticMethod(
    relativeClassName: String,
    methodName: String,
    parameterTypes: Array<Class<*>>,
    expectedReturnType: Class<R>,
  ): ReflectedMethod<R>? = resolveStaticMethodInternal(
    relativeClassName = relativeClassName,
    methodName = methodName,
    parameterTypes = parameterTypes,
    expectedReturnType = expectedReturnType,
  )
  
  /**
   * 解析目标对象上匹配签名的公开实例方法句柄（不校验返回值具体类型）。
   *
   * @param target 目标实例；为 null 时直接返回 null。
   * @param methodName 实例方法名。
   * @param parameterTypes 方法参数类型数组。
   * @return 方法句柄；目标为空或方法缺失时返回 null。
   */
  fun resolveInstanceMethod(
    target: Any?,
    methodName: String,
    parameterTypes: Array<Class<*>>,
  ): ReflectedMethod<Any>? = resolveInstanceMethodInternal(target, methodName, parameterTypes, null)
  
  /**
   * 解析目标对象上匹配签名与返回类型的公开实例方法句柄。
   *
   * @param R 期望的返回类型。
   * @param target 目标实例；为 null 时直接返回 null。
   * @param methodName 实例方法名。
   * @param parameterTypes 方法参数类型数组。
   * @param expectedReturnType 期望的返回类型。
   * @return 已校验通过的方法句柄；目标为空、方法缺失或返回类型不匹配时返回 null。
   */
  fun <R> resolveTypedInstanceMethod(
    target: Any?,
    methodName: String,
    parameterTypes: Array<Class<*>>,
    expectedReturnType: Class<R>,
  ): ReflectedMethod<R>? = resolveInstanceMethodInternal(
    target = target,
    methodName = methodName,
    parameterTypes = parameterTypes,
    expectedReturnType = expectedReturnType,
  )
  
  /**
   * 读取官方类上的公开静态字段值。
   *
   * @param relativeClassName 相对于 Qoder 根包的类名。
   * @param fieldName 静态字段名称。
   * @return 字段当前值；类或字段缺失时返回 null。
   */
  fun resolveStaticFieldValue(relativeClassName: String, fieldName: String): Any? {
    val field = findStaticField(relativeClassName, fieldName) ?: return null
    return try {
      field.get(null)
    } catch (t: Throwable) {
      handleExecutionFailure(
        failureKey = "field:$relativeClassName#$fieldName",
        failureMessage = "读取静态字段失败: $relativeClassName#$fieldName",
        error = t,
      )
    }
  }
  
  /**
   * 通过无参构造函数创建指定官方类的实例。
   *
   * @param relativeClassName 相对于 Qoder 根包的类名。
   * @return 新建实例；类缺失或构造失败时返回 null。
   */
  fun instantiate(relativeClassName: String): Any? {
    val constructor = findNoArgConstructor(relativeClassName) ?: return null
    return try {
      constructor.newInstance()
    } catch (t: Throwable) {
      handleExecutionFailure(
        failureKey = "ctor:$relativeClassName",
        failureMessage = "实例化官方类失败: $relativeClassName",
        error = t,
      )
    }
  }
  
  /**
   * 清空全部命名空间、反射与服务实例缓存。
   */
  fun clearCaches() {
    preferredNamespace = null
    classCache.clear()
    constructorCache.clear()
    methodCache.clear()
    enumCache.clear()
    staticFieldCache.clear()
    serviceCache.clear()
    loggedFailures.clear()
  }
  
  private fun <R> resolveStaticMethodInternal(
    relativeClassName: String,
    methodName: String,
    parameterTypes: Array<Class<*>>,
    expectedReturnType: Class<R>?,
  ): ReflectedMethod<R>? {
    val owner = resolveClass(relativeClassName) ?: return null
    val method = findMethod(owner, methodName, parameterTypes, expectedReturnType) ?: return null
    return BoundReflectedMethod(method, null, "$relativeClassName.$methodName", expectedReturnType)
  }
  
  private fun <R> resolveInstanceMethodInternal(
    target: Any?,
    methodName: String,
    parameterTypes: Array<Class<*>>,
    expectedReturnType: Class<R>?,
  ): ReflectedMethod<R>? {
    if (target == null) return null
    val owner = target.javaClass
    val method = findMethod(owner, methodName, parameterTypes, expectedReturnType) ?: return null
    return BoundReflectedMethod(method, target, "${owner.simpleName}.$methodName", expectedReturnType)
  }
  
  private fun findNoArgConstructor(relativeClassName: String): Constructor<*>? {
    val targetClass = resolveClass(relativeClassName) ?: return null
    return constructorCache.resolveCached(targetClass.name) {
      executeGuarded(
        failureKey = "ctorLookup:${targetClass.name}",
        failureMessage = "解析官方无参构造函数异常: ${targetClass.name}",
      ) {
        try {
          targetClass.getDeclaredConstructor()
        } catch (_: NoSuchMethodException) {
          null
        }
      } as? Constructor<*>
    }
  }
  
  private fun findStaticField(relativeClassName: String, fieldName: String): Field? {
    val owner = resolveClass(relativeClassName) ?: return null
    val cacheKey = "${owner.name}#$fieldName"
    return staticFieldCache.resolveCached(cacheKey) {
      executeGuarded(
        failureKey = "fieldLookup:$cacheKey",
        failureMessage = "解析官方静态字段异常: $cacheKey",
      ) {
        try {
          owner.getField(fieldName)
        } catch (_: NoSuchFieldException) {
          null
        }
      } as? Field
    }
  }
  
  private fun findMethod(
    owner: Class<*>,
    name: String,
    parameterTypes: Array<Class<*>>,
    expectedReturnType: Class<*>? = null,
  ): Method? {
    val cacheKey = buildMethodCacheKey(owner, name, parameterTypes, expectedReturnType)
    return methodCache.resolveCached(cacheKey) {
      val resolved = executeGuarded(
        failureKey = "lookup:$cacheKey",
        failureMessage = "解析官方方法签名异常: $cacheKey",
      ) {
        try {
          owner.getMethod(name, *parameterTypes)
        } catch (_: NoSuchMethodException) {
          null
        }
      } as? Method
      
      if (resolved != null && expectedReturnType != null &&
          !isReturnTypeCompatible(resolved.returnType, expectedReturnType)
      ) {
        warnOnce(
          key = "returnType:$cacheKey",
          message = "官方方法返回类型不匹配: $cacheKey，期望 ${expectedReturnType.name}，实际 ${resolved.returnType.name}",
        )
        null
      } else {
        resolved
      }
    }
  }
  
  private inline fun <T : Any> ConcurrentHashMap<String, CacheEntry<T>>.resolveCached(
    key: String,
    loader: () -> T?,
  ): T? = when (val cached = this@resolveCached[key]) {
    CacheEntry.Missing -> null
    is CacheEntry.Value -> cached.value
    null -> loader().also { loaded ->
      this@resolveCached[key] = loaded?.let { CacheEntry.Value(it) } ?: CacheEntry.Missing
    }
  }
  
  private fun invokeMethod(
    method: Method,
    target: Any?,
    diagnosticTag: String,
    vararg args: Any?,
  ): Any? = try {
    method.invoke(target, *args)
  } catch (t: Throwable) {
    handleExecutionFailure(
      failureKey = "invoke:$diagnosticTag",
      failureMessage = "调用官方方法异常: $diagnosticTag",
      error = t,
    )
  }
  
  private inline fun executeGuarded(
    failureKey: String,
    failureMessage: String,
    block: () -> Any?,
  ): Any? = try {
    block()
  } catch (t: Throwable) {
    handleExecutionFailure(failureKey, failureMessage, t)
  }
  
  private fun handleExecutionFailure(
    failureKey: String,
    failureMessage: String,
    error: Throwable,
  ): Any? {
    when (error) {
      is ProcessCanceledException, is CancellationException -> throw error
      is InvocationTargetException -> {
        val cause = error.targetException ?: error
        if (cause is ProcessCanceledException || cause is CancellationException) throw cause
        warnOnce(failureKey, failureMessage, cause)
      }
      else -> warnOnce(failureKey, failureMessage, error)
    }
    return null
  }
  
  private fun loadClassOrNull(fqcn: String, loader: ClassLoader): Class<*>? = try {
    Class.forName(fqcn, false, loader)
  } catch (_: ClassNotFoundException) {
    null
  } catch (e: LinkageError) {
    warnOnce("load:$fqcn", "加载官方类发生链接错误: $fqcn", e)
    null
  }
  
  private fun isReturnTypeCompatible(actual: Class<*>, expected: Class<*>): Boolean =
    if (actual == Void.TYPE || expected == Void.TYPE) {
      actual == expected
    } else {
      expected.kotlin.javaObjectType.isAssignableFrom(actual.kotlin.javaObjectType)
    }
  
  private fun buildMethodCacheKey(
    owner: Class<*>,
    name: String,
    parameterTypes: Array<Class<*>>,
    expectedReturnType: Class<*>?,
  ): String = buildString {
    append(owner.name).append('#').append(name).append('(')
    parameterTypes.joinTo(this, ",") { it.name }
    append("):").append(expectedReturnType?.name ?: "*")
  }
  
  private fun warnOnce(key: String, message: String, error: Throwable? = null) {
    if (loggedFailures.add(key)) {
      if (error == null) {
        logger.warn(message)
      } else {
        logger.warn(message, error)
      }
    }
  }
  
  /**
   * 已通过签名与返回类型校验的官方反射方法句柄。
   *
   * @param R 期望的返回类型。
   */
  interface ReflectedMethod<out R> {
    /**
     * 执行当前已解析的官方方法。
     *
     * @param args 传递给目标方法的实参。
     * @return 目标方法返回值；调用异常或 void 方法时返回 null。
     */
    operator fun invoke(vararg args: Any?): R?
  }
  
  private inner class BoundReflectedMethod<R>(
    private val method: Method,
    private val target: Any?,
    private val diagnosticTag: String,
    private val expectedReturnType: Class<R>?,
  ) : ReflectedMethod<R> {
    override fun invoke(vararg args: Any?): R? {
      val result = invokeMethod(method, target, diagnosticTag, *args) ?: return null
      if (expectedReturnType == Void.TYPE) return null
      // findMethod 已校验返回值类型兼容，基本类型 Class 不能直接调用 Class.cast，统一在内部收敛转换
      @Suppress("UNCHECKED_CAST")
      return result as? R
    }
  }
  
  /**
   * 上游枚举常量查找结果，携带运行时枚举 [Class] 以便精确匹配反射方法签名。
   *
   * @property enumClass 运行时加载得到的上游枚举类型。
   * @property constant 匹配的枚举常量实例。
   */
  data class EnumConstantResult(
    val enumClass: Class<*>,
    val constant: Any,
  )
  
  private enum class QoderNamespace(val basePackage: String) {
    Modern("com.qoder.intellij"),
    Legacy("com.alibabacloud.intellij.qoder"),
  }
  
  private sealed interface CacheEntry<out T> {
    class Value<out T>(val value: T) : CacheEntry<T>
    data object Missing : CacheEntry<Nothing>
  }
  
  private companion object {
    val logger: Logger = Logger.getInstance(QoderReflectionKernel::class.java)
  }
}
