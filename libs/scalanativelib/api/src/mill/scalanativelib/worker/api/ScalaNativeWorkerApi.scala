package mill.scalanativelib.worker.api

import java.io.File
import java.nio.file.Path

private[scalanativelib] trait ScalaNativeWorkerApi {

  def discoverClang(): File
  def discoverClangPP(): File
  def discoverCompileOptions(): Seq[String]
  def discoverLinkingOptions(): Seq[String]
  def defaultGarbageCollector(): String

  def config(
      mainClass: Either[String, String],
      classpath: Seq[File],
      nativeWorkdir: File,
      nativeClang: File,
      nativeClangPP: File,
      nativeTarget: Option[String],
      nativeCompileOptions: Seq[String],
      nativeLinkingOptions: Seq[String],
      nativeGC: String,
      nativeLinkStubs: Boolean,
      nativeLTO: String,
      releaseMode: String,
      nativeOptimize: Boolean,
      nativeEmbedResources: Boolean,
      nativeIncrementalCompilation: Boolean,
      nativeDump: Boolean,
      nativeMultithreading: Option[Boolean],
      nativeServiceProviders: Map[String, Seq[String]],
      logLevel: NativeLogLevel,
      buildTarget: BuildTarget,
      sourceLevelDebuggingConfig: SourceLevelDebuggingConfig,
      baseName: String
  ): Either[String, Object]

  /**
   * Binary-compatible overload carrying Scala Native 0.5.13+ options in an `@unroll`-extensible
   * [[NativeConfigOptions]] case class (`@unroll` cannot be applied directly to the abstract
   * `config` trait method above without breaking MiMa `ReversedMissingMethodProblem`).
   */
  def config(
      mainClass: Either[String, String],
      classpath: Seq[File],
      nativeWorkdir: File,
      nativeClang: File,
      nativeClangPP: File,
      nativeTarget: Option[String],
      nativeCompileOptions: Seq[String],
      nativeLinkingOptions: Seq[String],
      nativeGC: String,
      nativeLinkStubs: Boolean,
      nativeLTO: String,
      releaseMode: String,
      nativeOptimize: Boolean,
      nativeEmbedResources: Boolean,
      nativeIncrementalCompilation: Boolean,
      nativeDump: Boolean,
      nativeMultithreading: Option[Boolean],
      nativeServiceProviders: Map[String, Seq[String]],
      logLevel: NativeLogLevel,
      buildTarget: BuildTarget,
      sourceLevelDebuggingConfig: SourceLevelDebuggingConfig,
      baseName: String,
      extraOptions: NativeConfigOptions
  ): Either[String, Object] =
    if (extraOptions == NativeConfigOptions.empty)
      config(
        mainClass,
        classpath,
        nativeWorkdir,
        nativeClang,
        nativeClangPP,
        nativeTarget,
        nativeCompileOptions,
        nativeLinkingOptions,
        nativeGC,
        nativeLinkStubs,
        nativeLTO,
        releaseMode,
        nativeOptimize,
        nativeEmbedResources,
        nativeIncrementalCompilation,
        nativeDump,
        nativeMultithreading,
        nativeServiceProviders,
        logLevel,
        buildTarget,
        sourceLevelDebuggingConfig,
        baseName
      )
    else Left("The Scala Native worker does not support Scala Native 0.5.13+ options; update Mill")

  def nativeLink(nativeConfig: Object, outPath: File): File

  def getFramework(
      testBinary: File,
      envVars: Map[String, String],
      logLevel: NativeLogLevel,
      frameworkName: String
  ): (() => Unit, sbt.testing.Framework)
}

private[scalanativelib] sealed abstract class NativeLogLevel(val value: Int)
private[scalanativelib] object NativeLogLevel {
  case object Error extends NativeLogLevel(200)
  case object Warn extends NativeLogLevel(300)
  case object Info extends NativeLogLevel(400)
  case object Debug extends NativeLogLevel(500)
  case object Trace extends NativeLogLevel(600)
}

private[scalanativelib] sealed trait BuildTarget
private[scalanativelib] object BuildTarget {
  case object Application extends BuildTarget
  case object LibraryDynamic extends BuildTarget
  case object LibraryStatic extends BuildTarget
}

private[scalanativelib] case class SourceLevelDebuggingConfig(
    enabled: Boolean,
    generateFunctionSourcePositions: Boolean,
    generateLocalVariables: Boolean,
    customSourceRoots: Seq[Path]
)

/**
 * Worker-bridge mirror of `mill.scalanativelib.api.GarbageCollectorConfig`, kept free of
 * external serialization dependencies (`upickle`, `os-lib`). Append future parameters at the end
 * with `@com.lihaoyi.unroll` and `= None` defaults to preserve binary compatibility.
 */
private[scalanativelib] final case class GarbageCollectorConfig(
    initialHeapSizeBytes: Option[Long] = None,
    maxHeapSizeBytes: Option[Long] = None,
    threadHeapBlockSizeBytes: Option[Long] = None,
    threads: Option[Int] = None,
    timeRatio: Option[Double] = None,
    freeRatio: Option[Double] = None,
    maxFreeRatio: Option[Double] = None,
    syncTimeoutMillis: Option[Long] = None,
    syncWarningIntervalMillis: Option[Long] = None,
    logLevel: Option[String] = None,
    logFile: Option[Path] = None,
    statsFile: Option[Path] = None,
    statsEnabled: Option[Boolean] = None,
    metricsEnabled: Option[Boolean] = None,
    trapBasedYieldPoints: Option[Boolean] = None
)

private[scalanativelib] object GarbageCollectorConfig {
  val empty: GarbageCollectorConfig = GarbageCollectorConfig()
}

/**
 * Extensible container for Scala Native 0.5.13+ `NativeConfig` options passed across the
 * Mill-to-worker classloader boundary without adding new `ScalaNativeWorkerApi.config` overloads.
 * Append future parameters at the end with `@com.lihaoyi.unroll` and default values.
 */
private[scalanativelib] final case class NativeConfigOptions(
    garbageCollectorConfig: GarbageCollectorConfig = GarbageCollectorConfig.empty,
    emitTextualIR: Boolean = false
)

private[scalanativelib] object NativeConfigOptions {
  val empty: NativeConfigOptions = NativeConfigOptions()
}
