import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType
import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import java.io.StringReader
import java.util.Properties

plugins {
  id("org.jetbrains.kotlin.jvm")
  id("org.jetbrains.intellij.platform")
  id("org.jetbrains.changelog")
}

kotlin {
  jvmToolchain(17)
}

intellijPlatform {
  // buildSearchableOptions = false
  pluginConfiguration {
    ideaVersion {
      sinceBuild.set("231")
      untilBuild.set(provider { null })
    }
  }
  
  pluginVerification {
    ides {
      val isRecommendedVerification = providers
        .gradleProperty("recommendedVerification").map { it.isBlank() || it.toBoolean() }
        .orElse(providers.environmentVariable("GITHUB_ACTIONS").map { it.toBoolean() })
        .getOrElse(false)
      
      if (isRecommendedVerification) {
        recommended()
      } else {
        create(IntelliJPlatformType.IntellijIdeaCommunity, "2023.3")
        create(IntelliJPlatformType.IntellijIdeaUltimate, "2026.2.3")
      }
    }
  }
}

dependencies {
  testImplementation("junit:junit:4.13.2")
  
  intellijPlatform {
    intellijIdeaCommunity("2023.3")
    plugin("com.alibabacloud.intellij.cosy", "2026.814.61156701")
    testFramework(TestFrameworkType.Platform)
  }
}

tasks.verifyPlugin {
  offline.convention(!providers.environmentVariable("GITHUB_ACTIONS").isPresent)
  externalPrefixes.add("com.alibabacloud")
}

// 沙盒运行环境配置：必须通过 Gradle 属性或 local.properties 显式提供，不作静默回退
val localPropertiesProvider = providers.fileContents(layout.projectDirectory.file("local.properties"))
  .asText
  .map { content ->
    Properties().apply { load(StringReader(content)) }
  }
  .orElse(Properties())

fun resolveRunIdeOption(key: String): Provider<String> = providers.gradleProperty(key)
  .orElse(localPropertiesProvider.map { props -> props.getProperty(key).orEmpty() })
  .map { it.trim() }

val runIdeSourceValue = resolveRunIdeOption("runIdeSource").orNull.orEmpty().lowercase()
val runIdeLocalPathValue = resolveRunIdeOption("runIdeLocalPath").orNull.orEmpty()
val runIdeTypeValue = resolveRunIdeOption("runIdeType").orNull.orEmpty()
val runIdeVersionValue = resolveRunIdeOption("runIdeVersion").orNull.orEmpty()
val runIdeQoderSourceValue = resolveRunIdeOption("runIdeQoderSource").orNull.orEmpty().lowercase()
val runIdeQoderLocalPathValue = resolveRunIdeOption("runIdeQoderLocalPath").orNull.orEmpty()
val runIdeQoderVersionValue = resolveRunIdeOption("runIdeQoderVersion").orNull.orEmpty()

val runIdeConfigError =
  when (runIdeSourceValue) {
    "" -> "未配置 runIdeSource：请在 local.properties（缺失时已在根目录生成空模板）或 Gradle 属性中设置 runIdeSource=local 或 runIdeSource=remote。"
    "local" -> if (runIdeLocalPathValue.isBlank()) {
      "runIdeSource=local 时必须配置非空的 runIdeLocalPath。"
    } else {
      null
    }
    "remote" -> if (runIdeTypeValue.isBlank() || runIdeVersionValue.isBlank()) {
      "runIdeSource=remote 时必须同时配置 runIdeType 与 runIdeVersion。"
    } else {
      null
    }
    else -> "不支持的 runIdeSource=\"$runIdeSourceValue\"，仅支持 local 或 remote。"
  } ?: when (runIdeQoderSourceValue) {
    "", "default" -> null
    "local" -> if (runIdeQoderLocalPathValue.isBlank()) {
      "runIdeQoderSource=local 时必须配置非空的 runIdeQoderLocalPath。"
    } else {
      null
    }
    "remote" -> if (runIdeQoderVersionValue.isBlank()) {
      "runIdeQoderSource=remote 时必须配置非空的 runIdeQoderVersion。"
    } else {
      null
    }
    else -> "不支持的 runIdeQoderSource=\"$runIdeQoderSourceValue\"，仅支持 default、local 或 remote。"
  }

if (runIdeConfigError != null) {
  val targetLocalPropertiesFile = layout.projectDirectory.file("local.properties").asFile
  val validationMessage: String = runIdeConfigError
  tasks.register("runIdeConfigured") {
    group = "intellij platform"
    description = "Runs the configured sandbox IDE (requires explicit Gradle properties or local.properties)."
    doLast {
      if (!targetLocalPropertiesFile.exists()) {
        targetLocalPropertiesFile.writeText(
          """
          |# 沙盒运行配置（优先级：Gradle 属性 > 本文件）
          |# IDE 来源：local（使用本地 IDE 目录）或 remote（按平台类型与版本号解析）
          |runIdeSource=
          |# runIdeSource=local 时填写本地 IDE 根目录路径
          |runIdeLocalPath=
          |# runIdeSource=remote 时填写平台类型（如 IntellijIdea）与版本号（如 2026.3.1）
          |runIdeType=
          |runIdeVersion=
          |# Qoder 插件来源（可选）：default（使用根依赖）、local（本地插件目录）或 remote（指定版本号）
          |runIdeQoderSource=
          |# runIdeQoderSource=local 时填写本地 qoder-cn-jetbrains 插件目录路径
          |runIdeQoderLocalPath=
          |# runIdeQoderSource=remote 时填写 Qoder 插件版本号（如 2026.1203.97337645）
          |runIdeQoderVersion=
          |""".trimMargin(),
        )
      }
      throw GradleException(validationMessage)
    }
  }
} else {
  intellijPlatformTesting {
    runIde {
      register("runIdeConfigured") {
        if (runIdeSourceValue == "local") {
          localPath.set(file(runIdeLocalPathValue))
        } else {
          type.set(IntelliJPlatformType.valueOf(runIdeTypeValue))
          version.set(runIdeVersionValue)
        }
        if (runIdeQoderSourceValue == "remote") {
          val qoderVersion = runIdeQoderVersionValue
          plugins {
            plugin("com.alibabacloud.intellij.cosy", qoderVersion)
          }
          prepareSandboxTask {
            pluginsClasspath.setFrom(
              intelliJPlatformPluginConfiguration.elements.map { locations ->
                locations.filterNot {
                  val path = it.asFile.invariantSeparatorsPath
                  path.contains("com.alibabacloud.intellij.cosy") && !path.contains(qoderVersion)
                }
              },
            )
          }
        } else if (runIdeQoderSourceValue == "local") {
          val qoderPluginDir = file(runIdeQoderLocalPathValue)
          prepareSandboxTask {
            pluginsClasspath.setFrom(
              intelliJPlatformPluginConfiguration.elements.map { locations ->
                locations.filterNot {
                  it.asFile.invariantSeparatorsPath.contains("com.alibabacloud.intellij.cosy")
                }
              },
            )
            from(qoderPluginDir) {
              into(qoderPluginDir.name)
            }
          }
        }
      }
    }
  }
}
