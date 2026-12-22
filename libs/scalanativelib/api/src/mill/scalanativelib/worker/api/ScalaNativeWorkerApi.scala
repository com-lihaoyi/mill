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
   * Binary-compatible overload carrying Scala Native 0.5.13+ options in an extensible
   * [[NativeConfigOptions]] value object so future options do not require new positional overloads.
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
 * external serialization dependencies (`upickle`) and backed by a `private` constructor so future
 * fields can be added via `with*` methods without breaking MiMa binary compatibility.
 */
private[scalanativelib] final class GarbageCollectorConfig private (
    val initialHeapSizeBytes: Option[Long],
    val maxHeapSizeBytes: Option[Long],
    val threadHeapBlockSizeBytes: Option[Long],
    val threads: Option[Int],
    val timeRatio: Option[Double],
    val freeRatio: Option[Double],
    val maxFreeRatio: Option[Double],
    val syncTimeoutMillis: Option[Long],
    val syncWarningIntervalMillis: Option[Long],
    val logLevel: Option[String],
    val logFile: Option[String],
    val statsFile: Option[String],
    val statsEnabled: Option[Boolean],
    val metricsEnabled: Option[Boolean],
    val trapBasedYieldPoints: Option[Boolean]
) {
  private def copy(
      initialHeapSizeBytes: Option[Long] = initialHeapSizeBytes,
      maxHeapSizeBytes: Option[Long] = maxHeapSizeBytes,
      threadHeapBlockSizeBytes: Option[Long] = threadHeapBlockSizeBytes,
      threads: Option[Int] = threads,
      timeRatio: Option[Double] = timeRatio,
      freeRatio: Option[Double] = freeRatio,
      maxFreeRatio: Option[Double] = maxFreeRatio,
      syncTimeoutMillis: Option[Long] = syncTimeoutMillis,
      syncWarningIntervalMillis: Option[Long] = syncWarningIntervalMillis,
      logLevel: Option[String] = logLevel,
      logFile: Option[String] = logFile,
      statsFile: Option[String] = statsFile,
      statsEnabled: Option[Boolean] = statsEnabled,
      metricsEnabled: Option[Boolean] = metricsEnabled,
      trapBasedYieldPoints: Option[Boolean] = trapBasedYieldPoints
  ): GarbageCollectorConfig =
    new GarbageCollectorConfig(
      initialHeapSizeBytes = initialHeapSizeBytes,
      maxHeapSizeBytes = maxHeapSizeBytes,
      threadHeapBlockSizeBytes = threadHeapBlockSizeBytes,
      threads = threads,
      timeRatio = timeRatio,
      freeRatio = freeRatio,
      maxFreeRatio = maxFreeRatio,
      syncTimeoutMillis = syncTimeoutMillis,
      syncWarningIntervalMillis = syncWarningIntervalMillis,
      logLevel = logLevel,
      logFile = logFile,
      statsFile = statsFile,
      statsEnabled = statsEnabled,
      metricsEnabled = metricsEnabled,
      trapBasedYieldPoints = trapBasedYieldPoints
    )

  def withInitialHeapSizeBytes(value: Option[Long]): GarbageCollectorConfig =
    copy(initialHeapSizeBytes = value)
  def withMaxHeapSizeBytes(value: Option[Long]): GarbageCollectorConfig =
    copy(maxHeapSizeBytes = value)
  def withThreadHeapBlockSizeBytes(value: Option[Long]): GarbageCollectorConfig =
    copy(threadHeapBlockSizeBytes = value)
  def withThreads(value: Option[Int]): GarbageCollectorConfig =
    copy(threads = value)
  def withTimeRatio(value: Option[Double]): GarbageCollectorConfig =
    copy(timeRatio = value)
  def withFreeRatio(value: Option[Double]): GarbageCollectorConfig =
    copy(freeRatio = value)
  def withMaxFreeRatio(value: Option[Double]): GarbageCollectorConfig =
    copy(maxFreeRatio = value)
  def withSyncTimeoutMillis(value: Option[Long]): GarbageCollectorConfig =
    copy(syncTimeoutMillis = value)
  def withSyncWarningIntervalMillis(value: Option[Long]): GarbageCollectorConfig =
    copy(syncWarningIntervalMillis = value)
  def withLogLevel(value: Option[String]): GarbageCollectorConfig =
    copy(logLevel = value)
  def withLogFile(value: Option[String]): GarbageCollectorConfig =
    copy(logFile = value)
  def withStatsFile(value: Option[String]): GarbageCollectorConfig =
    copy(statsFile = value)
  def withStatsEnabled(value: Option[Boolean]): GarbageCollectorConfig =
    copy(statsEnabled = value)
  def withMetricsEnabled(value: Option[Boolean]): GarbageCollectorConfig =
    copy(metricsEnabled = value)
  def withTrapBasedYieldPoints(value: Option[Boolean]): GarbageCollectorConfig =
    copy(trapBasedYieldPoints = value)

  private def fields: List[Any] = List(
    initialHeapSizeBytes,
    maxHeapSizeBytes,
    threadHeapBlockSizeBytes,
    threads,
    timeRatio,
    freeRatio,
    maxFreeRatio,
    syncTimeoutMillis,
    syncWarningIntervalMillis,
    logLevel,
    logFile,
    statsFile,
    statsEnabled,
    metricsEnabled,
    trapBasedYieldPoints
  )

  override def equals(other: Any): Boolean = other match {
    case that: GarbageCollectorConfig => fields == that.fields
    case _ => false
  }

  override def hashCode(): Int = fields.hashCode()
}

private[scalanativelib] object GarbageCollectorConfig {
  val empty: GarbageCollectorConfig = new GarbageCollectorConfig(
    initialHeapSizeBytes = None,
    maxHeapSizeBytes = None,
    threadHeapBlockSizeBytes = None,
    threads = None,
    timeRatio = None,
    freeRatio = None,
    maxFreeRatio = None,
    syncTimeoutMillis = None,
    syncWarningIntervalMillis = None,
    logLevel = None,
    logFile = None,
    statsFile = None,
    statsEnabled = None,
    metricsEnabled = None,
    trapBasedYieldPoints = None
  )
}

/**
 * Extensible container for Scala Native 0.5.13+ `NativeConfig` options passed across the
 * Mill-to-worker classloader boundary without adding new `ScalaNativeWorkerApi.config` overloads.
 */
private[scalanativelib] final class NativeConfigOptions private (
    val garbageCollectorConfig: GarbageCollectorConfig,
    val emitTextualIR: Boolean
) {
  def withGarbageCollectorConfig(value: GarbageCollectorConfig): NativeConfigOptions =
    new NativeConfigOptions(garbageCollectorConfig = value, emitTextualIR = emitTextualIR)

  def withEmitTextualIR(value: Boolean): NativeConfigOptions =
    new NativeConfigOptions(garbageCollectorConfig = garbageCollectorConfig, emitTextualIR = value)

  override def equals(other: Any): Boolean = other match {
    case that: NativeConfigOptions =>
      garbageCollectorConfig == that.garbageCollectorConfig &&
      emitTextualIR == that.emitTextualIR
    case _ => false
  }

  override def hashCode(): Int = (garbageCollectorConfig, emitTextualIR).hashCode()
}

private[scalanativelib] object NativeConfigOptions {
  val empty: NativeConfigOptions = new NativeConfigOptions(
    garbageCollectorConfig = GarbageCollectorConfig.empty,
    emitTextualIR = false
  )
}
