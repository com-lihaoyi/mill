package mill.scalanativelib.api

import upickle.{ReadWriter, readwriter}

/**
 * Build-time settings for the Scala Native garbage collector selected with `nativeGC`
 * (requires Scala Native 0.5.13 or newer).
 *
 * This class is a hand-written 1-to-1 mirror of upstream
 * `scala.scalanative.build.GarbageCollectorConfig` (added in Scala Native 0.5.13 via
 * `scala-native/scala-native#5277` and extended in 0.5.14 via `scala-native/scala-native#5570`):
 *   - Upstream source:
 *     https://github.com/scala-native/scala-native/blob/v0.5.14/tools/src/main/scala/scala/scalanative/build/GarbageCollectorConfig.scala
 *   - Runtime and collector settings documentation:
 *     https://scala-native.org/en/latest/user/runtime.html
 *   - Release notes:
 *     https://github.com/scala-native/scala-native/releases/tag/v0.5.13
 *     https://github.com/scala-native/scala-native/releases/tag/v0.5.14
 *
 * Every setting is optional (`None` by default). Unset options keep Scala Native's build-time
 * environment/default resolution, and settings backed by runtime environment variables (such as
 * `GC_MAXIMUM_HEAP_SIZE`) can still be overridden when starting the compiled binary. Settings not
 * supported by the selected collector, or invalid values, fail `nativeLink`.
 *
 * Maintainer note (binary compatibility & future additions):
 *   - Upstream types from `org.scala-native:tools` are mapped to standard Scala types so
 *     `mill.scalanativelib.api` stays independent of Scala Native toolchain jars:
 *     `MemorySize` -> `Long` (`*Bytes`), `FiniteDuration` -> `Long` (`*Millis`),
 *     `GarbageCollectorConfig.LogLevel` -> `String`, and `java.nio.file.Path` -> `String`
 *     (paths are resolved against the running binary's working directory, not at build time).
 *   - Keep this type a `final class` with a `private` constructor taking the private `Data`
 *     carrier (rather than a `case class` or `trait`) so its JVM constructor signature stays
 *     invariant and adding new `Option` getters and `with*` builders in future Mill 1.x releases
 *     remains MiMa binary-compatible and `upickle`-compatible.
 *   - When upstream adds a new setting: (1) add an `Option[...] = None` field to `Data` plus
 *     getter/`with*` methods here, (2) add it to `worker.api.GarbageCollectorConfig` and
 *     `ScalaNativeModule.toWorkerApi` (with a `Version.isAtLeast` guard if needed), and
 *     (3) forward it via a version-isolated helper object in `libs/scalanativelib/worker/0.5`.
 */
final class GarbageCollectorConfig private (private val data: GarbageCollectorConfig.Data) {

  /**
   * Initial size of the heap in bytes.
   *
   *   - Environment variable: `GC_INITIAL_HEAP_SIZE`
   *   - Supported by: `immix`, `commix`, `boehm`, `none` (without multithreading)
   *   - Default: chosen by the garbage collector
   *   - Since: Scala Native 0.5.13
   */
  def initialHeapSizeBytes: Option[Long] = data.initialHeapSizeBytes

  /**
   * Maximum size of the heap in bytes.
   *
   *   - Environment variable: `GC_MAXIMUM_HEAP_SIZE`
   *   - Supported by: `immix`, `commix`, `boehm`, `none` (without multithreading)
   *   - Default: physical memory size
   *   - Since: Scala Native 0.5.13
   */
  def maxHeapSizeBytes: Option[Long] = data.maxHeapSizeBytes

  /**
   * Size in bytes of the memory blocks each thread allocates from under the multithreaded `none`
   * pseudo-collector. Must exceed the largest single object or array allocation.
   *
   *   - Environment variable: `GC_THREAD_HEAP_BLOCK_SIZE`
   *   - Supported by: `none` (with multithreading)
   *   - Default: 64 MB
   *   - Since: Scala Native 0.5.13
   */
  def threadHeapBlockSizeBytes: Option[Long] = data.threadHeapBlockSizeBytes

  /**
   * Number of garbage collector worker threads. The value compiled into the binary is capped at
   * `processors - 1` at startup (the `GC_NPROCS` runtime environment override is not).
   *
   *   - Environment variable: `GC_NPROCS`
   *   - Supported by: `commix`
   *   - Default: `min(processors - 1, 8)`
   *   - Since: Scala Native 0.5.13
   */
  def threads: Option[Int] = data.threads

  /**
   * Maximum fraction of program run time (`0.0` to `1.0`) that collections may take before the
   * heap grows.
   *
   *   - Environment variable: `GC_TIME_RATIO`
   *   - Supported by: `immix`, `commix`
   *   - Default: `0.05`
   *   - Since: Scala Native 0.5.13
   */
  def timeRatio: Option[Double] = data.timeRatio

  /**
   * Target fraction of the heap (`0.0` to `1.0`) that should be free after a collection.
   *
   *   - Environment variable: `GC_FREE_RATIO`
   *   - Supported by: `commix`
   *   - Default: `0.5`
   *   - Since: Scala Native 0.5.13
   */
  def freeRatio: Option[Double] = data.freeRatio

  /**
   * Fraction of the heap (`0.0` to `1.0`) above which a free heap stops growing for [[timeRatio]].
   *
   *   - Environment variable: `GC_MAX_FREE_RATIO`
   *   - Supported by: `immix`, `commix`
   *   - Default: `0.8`
   *   - Since: Scala Native 0.5.13
   */
  def maxFreeRatio: Option[Double] = data.maxFreeRatio

  /**
   * Maximum time in whole milliseconds that a collection waits for all threads to reach a
   * safepoint before aborting (`0` waits indefinitely).
   *
   *   - Environment variable: `SCALANATIVE_GC_SYNC_TIMEOUT_MS`
   *   - Supported by: `immix`, `commix`
   *   - Default: `60000` (60 seconds)
   *   - Since: Scala Native 0.5.13
   */
  def syncTimeoutMillis: Option[Long] = data.syncTimeoutMillis

  /**
   * Interval in whole milliseconds between warnings printed while waiting for threads to reach a
   * safepoint.
   *
   *   - Environment variable: `SCALANATIVE_GC_SYNC_WARNING_INTERVAL_MS`
   *   - Supported by: `immix`, `commix`
   *   - Default: `10000` (10 seconds)
   *   - Since: Scala Native 0.5.13
   */
  def syncWarningIntervalMillis: Option[Long] = data.syncWarningIntervalMillis

  /**
   * Verbosity of the garbage collector log (`"debug"`, `"info"`, `"warn"`, `"error"`, or `"none"`,
   * case-insensitive).
   *
   *   - Environment variable: `SCALANATIVE_GC_LOG_LEVEL`
   *   - Supported by: `immix`, `commix`, `boehm`, `none`
   *   - Default: `"warn"`
   *   - Since: Scala Native 0.5.13
   */
  def logLevel: Option[String] = data.logLevel

  /**
   * File path the garbage collector log is appended to. Relative paths are resolved against the
   * working directory of the running program.
   *
   *   - Environment variable: `GC_LOG_FILE`
   *   - Supported by: `immix`, `commix`, `none`
   *   - Default: standard error stream
   *   - Since: Scala Native 0.5.13
   */
  def logFile: Option[String] = data.logFile

  /**
   * File path per-collection statistics are written to (requires [[statsEnabled]] to be `true`).
   * Relative paths are resolved against the working directory of the running program.
   *
   *   - Environment variable: `GC_STATS_FILE`
   *   - Supported by: `immix`, `commix` (with `statsEnabled = true`)
   *   - Default: no statistics file
   *   - Since: Scala Native 0.5.13
   */
  def statsFile: Option[String] = data.statsFile

  /**
   * Compiles support for [[statsFile]] collection statistics into the garbage collector.
   *
   *   - Environment variable: none (compile-time only; cannot be changed when the program starts)
   *   - Supported by: `immix`, `commix`
   *   - Default: `false`
   *   - Since: Scala Native 0.5.13
   */
  def statsEnabled: Option[Boolean] = data.statsEnabled

  /**
   * Enables per-thread allocated-bytes and memory-pool counters exposed via `java.lang.management`
   * (collection counts and times remain available regardless).
   *
   *   - Environment variable: none (compile-time only; cannot be changed when the program starts)
   *   - Supported by: `immix`, `commix`, `boehm`, `none`
   *   - Default: `true`
   *   - Since: Scala Native 0.5.14 (`scala-native/scala-native#5570`)
   */
  def metricsEnabled: Option[Boolean] = data.metricsEnabled

  /**
   * Stops threads for a collection using a memory-protection trap page instead of polling a flag.
   * Traps are faster at runtime, while debuggers report them as memory access faults (`SIGSEGV` /
   * `SIGBUS`).
   *
   *   - Environment variable: `SCALANATIVE_GC_TRAP_BASED_YIELDPOINTS` (`1` or `0`, read at build
   *     time only)
   *   - Supported by: `immix`, `commix` (with multithreading)
   *   - Default: `true` in release modes, `false` in debug mode
   *   - Since: Scala Native 0.5.13
   */
  def trapBasedYieldPoints: Option[Boolean] = data.trapBasedYieldPoints

  /** Return a copy with [[initialHeapSizeBytes]] set to `value` bytes (Scala Native 0.5.13+). */
  def withInitialHeapSizeBytes(value: Long): GarbageCollectorConfig =
    new GarbageCollectorConfig(data.copy(initialHeapSizeBytes = Some(value)))

  /** Return a copy with [[maxHeapSizeBytes]] set to `value` bytes (Scala Native 0.5.13+). */
  def withMaxHeapSizeBytes(value: Long): GarbageCollectorConfig =
    new GarbageCollectorConfig(data.copy(maxHeapSizeBytes = Some(value)))

  /** Return a copy with [[threadHeapBlockSizeBytes]] set to `value` bytes (Scala Native 0.5.13+). */
  def withThreadHeapBlockSizeBytes(value: Long): GarbageCollectorConfig =
    new GarbageCollectorConfig(data.copy(threadHeapBlockSizeBytes = Some(value)))

  /** Return a copy with [[threads]] set to `value` GC worker threads (Scala Native 0.5.13+). */
  def withThreads(value: Int): GarbageCollectorConfig =
    new GarbageCollectorConfig(data.copy(threads = Some(value)))

  /** Return a copy with [[timeRatio]] set to `value` (`0.0` to `1.0`, Scala Native 0.5.13+). */
  def withTimeRatio(value: Double): GarbageCollectorConfig =
    new GarbageCollectorConfig(data.copy(timeRatio = Some(value)))

  /** Return a copy with [[freeRatio]] set to `value` (`0.0` to `1.0`, Scala Native 0.5.13+). */
  def withFreeRatio(value: Double): GarbageCollectorConfig =
    new GarbageCollectorConfig(data.copy(freeRatio = Some(value)))

  /** Return a copy with [[maxFreeRatio]] set to `value` (`0.0` to `1.0`, Scala Native 0.5.13+). */
  def withMaxFreeRatio(value: Double): GarbageCollectorConfig =
    new GarbageCollectorConfig(data.copy(maxFreeRatio = Some(value)))

  /** Return a copy with [[syncTimeoutMillis]] set to `value` ms (Scala Native 0.5.13+). */
  def withSyncTimeoutMillis(value: Long): GarbageCollectorConfig =
    new GarbageCollectorConfig(data.copy(syncTimeoutMillis = Some(value)))

  /** Return a copy with [[syncWarningIntervalMillis]] set to `value` ms (Scala Native 0.5.13+). */
  def withSyncWarningIntervalMillis(value: Long): GarbageCollectorConfig =
    new GarbageCollectorConfig(data.copy(syncWarningIntervalMillis = Some(value)))

  /**
   * Return a copy with [[logLevel]] set to `value` (`"debug"`, `"info"`, `"warn"`, `"error"`, or
   * `"none"`, Scala Native 0.5.13+).
   */
  def withLogLevel(value: String): GarbageCollectorConfig =
    new GarbageCollectorConfig(data.copy(logLevel = Some(value)))

  /** Return a copy with [[logFile]] set to `value` (Scala Native 0.5.13+). */
  def withLogFile(value: String): GarbageCollectorConfig =
    new GarbageCollectorConfig(data.copy(logFile = Some(value)))

  /** Return a copy with [[statsFile]] set to `value` (Scala Native 0.5.13+). */
  def withStatsFile(value: String): GarbageCollectorConfig =
    new GarbageCollectorConfig(data.copy(statsFile = Some(value)))

  /** Return a copy with [[statsEnabled]] set to `value` (compile-time only, Scala Native 0.5.13+). */
  def withStatsEnabled(value: Boolean): GarbageCollectorConfig =
    new GarbageCollectorConfig(data.copy(statsEnabled = Some(value)))

  /**
   * Return a copy with [[metricsEnabled]] set to `value` (compile-time only, requires Scala Native
   * 0.5.14+).
   */
  def withMetricsEnabled(value: Boolean): GarbageCollectorConfig =
    new GarbageCollectorConfig(data.copy(metricsEnabled = Some(value)))

  /** Return a copy with [[trapBasedYieldPoints]] set to `value` (Scala Native 0.5.13+). */
  def withTrapBasedYieldPoints(value: Boolean): GarbageCollectorConfig =
    new GarbageCollectorConfig(data.copy(trapBasedYieldPoints = Some(value)))

  override def equals(other: Any): Boolean = other match {
    case that: GarbageCollectorConfig => data == that.data
    case _ => false
  }

  override def hashCode(): Int = data.hashCode()

  override def toString(): String = {
    val entries = List(
      "initialHeapSizeBytes" -> data.initialHeapSizeBytes,
      "maxHeapSizeBytes" -> data.maxHeapSizeBytes,
      "threadHeapBlockSizeBytes" -> data.threadHeapBlockSizeBytes,
      "threads" -> data.threads,
      "timeRatio" -> data.timeRatio,
      "freeRatio" -> data.freeRatio,
      "maxFreeRatio" -> data.maxFreeRatio,
      "syncTimeoutMillis" -> data.syncTimeoutMillis,
      "syncWarningIntervalMillis" -> data.syncWarningIntervalMillis,
      "logLevel" -> data.logLevel,
      "logFile" -> data.logFile,
      "statsFile" -> data.statsFile,
      "statsEnabled" -> data.statsEnabled,
      "metricsEnabled" -> data.metricsEnabled,
      "trapBasedYieldPoints" -> data.trapBasedYieldPoints
    ).collect { case (name, Some(value)) => s"$name = $value" }
    entries.mkString("GarbageCollectorConfig(", ", ", ")")
  }
}

object GarbageCollectorConfig {
  private final case class Data(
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
      logFile: Option[String] = None,
      statsFile: Option[String] = None,
      statsEnabled: Option[Boolean] = None,
      metricsEnabled: Option[Boolean] = None,
      trapBasedYieldPoints: Option[Boolean] = None
  ) derives ReadWriter

  /** Empty configuration with all settings left at Scala Native's defaults. */
  val empty: GarbageCollectorConfig = new GarbageCollectorConfig(Data())

  given readWriter: ReadWriter[GarbageCollectorConfig] =
    readwriter[Data].bimap(
      config =>
        Data(
          initialHeapSizeBytes = config.initialHeapSizeBytes,
          maxHeapSizeBytes = config.maxHeapSizeBytes,
          threadHeapBlockSizeBytes = config.threadHeapBlockSizeBytes,
          threads = config.threads,
          timeRatio = config.timeRatio,
          freeRatio = config.freeRatio,
          maxFreeRatio = config.maxFreeRatio,
          syncTimeoutMillis = config.syncTimeoutMillis,
          syncWarningIntervalMillis = config.syncWarningIntervalMillis,
          logLevel = config.logLevel,
          logFile = config.logFile,
          statsFile = config.statsFile,
          statsEnabled = config.statsEnabled,
          metricsEnabled = config.metricsEnabled,
          trapBasedYieldPoints = config.trapBasedYieldPoints
        ),
      new GarbageCollectorConfig(_)
    )
}
