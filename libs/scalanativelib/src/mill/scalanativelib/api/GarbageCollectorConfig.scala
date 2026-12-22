package mill.scalanativelib.api

import mill.api.JsonFormatters.pathReadWrite
import upickle.ReadWriter

/**
 * Build-time settings for the Scala Native garbage collector selected with `nativeGC`
 * (requires Scala Native 0.5.13 or newer).
 *
 * This case class is a 1-to-1 mirror of upstream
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
 *   - Upstream types from `org.scala-native:tools` are mapped to standard Scala / Mill types so
 *     this API stays independent of Scala Native toolchain jars:
 *     `MemorySize` -> `Long` (`*Bytes`), `FiniteDuration` -> `Long` (`*Millis`),
 *     `GarbageCollectorConfig.LogLevel` -> `String`, and `java.nio.file.Path` -> `os.Path`
 *     (serialized relocatably via `mill.api.JsonFormatters` / `MappedRoots`; `os.Path` is used
 *     rather than `PathRef` because log and stats files are runtime output paths that do not exist
 *     at link time).
 *   - To evolve this `case class` in a MiMa binary-compatible way across Mill 1.x releases,
 *     append new `Option[...] = None` parameters at the end annotated with `@com.lihaoyi.unroll`
 *     (never remove or reorder existing parameters), add the corresponding `with*` builder method,
 *     append a matching `@com.lihaoyi.unroll` parameter to `worker.api.GarbageCollectorConfig` and
 *     `ScalaNativeModule.toWorkerApi` (with a `Version.isAtLeast` guard if needed), and forward it
 *     via a version-isolated helper object in `libs/scalanativelib/worker/0.5`.
 */
final case class GarbageCollectorConfig(
    /**
     * Initial size of the heap in bytes.
     *
     *   - Environment variable: `GC_INITIAL_HEAP_SIZE`
     *   - Supported by: `immix`, `commix`, `boehm`, `none` (without multithreading)
     *   - Default: chosen by the garbage collector
     *   - Since: Scala Native 0.5.13
     */
    initialHeapSizeBytes: Option[Long] = None,
    /**
     * Maximum size of the heap in bytes.
     *
     *   - Environment variable: `GC_MAXIMUM_HEAP_SIZE`
     *   - Supported by: `immix`, `commix`, `boehm`, `none` (without multithreading)
     *   - Default: physical memory size
     *   - Since: Scala Native 0.5.13
     */
    maxHeapSizeBytes: Option[Long] = None,
    /**
     * Size in bytes of the memory blocks each thread allocates from under the multithreaded `none`
     * pseudo-collector. Must exceed the largest single object or array allocation.
     *
     *   - Environment variable: `GC_THREAD_HEAP_BLOCK_SIZE`
     *   - Supported by: `none` (with multithreading)
     *   - Default: 64 MB
     *   - Since: Scala Native 0.5.13
     */
    threadHeapBlockSizeBytes: Option[Long] = None,
    /**
     * Number of garbage collector worker threads. The value compiled into the binary is capped at
     * `processors - 1` at startup (the `GC_NPROCS` runtime environment override is not).
     *
     *   - Environment variable: `GC_NPROCS`
     *   - Supported by: `commix`
     *   - Default: `min(processors - 1, 8)`
     *   - Since: Scala Native 0.5.13
     */
    threads: Option[Int] = None,
    /**
     * Maximum fraction of program run time (`0.0` to `1.0`) that collections may take before the
     * heap grows.
     *
     *   - Environment variable: `GC_TIME_RATIO`
     *   - Supported by: `immix`, `commix`
     *   - Default: `0.05`
     *   - Since: Scala Native 0.5.13
     */
    timeRatio: Option[Double] = None,
    /**
     * Target fraction of the heap (`0.0` to `1.0`) that should be free after a collection.
     *
     *   - Environment variable: `GC_FREE_RATIO`
     *   - Supported by: `commix`
     *   - Default: `0.5`
     *   - Since: Scala Native 0.5.13
     */
    freeRatio: Option[Double] = None,
    /**
     * Fraction of the heap (`0.0` to `1.0`) above which a free heap stops growing for
     * [[timeRatio]].
     *
     *   - Environment variable: `GC_MAX_FREE_RATIO`
     *   - Supported by: `immix`, `commix`
     *   - Default: `0.8`
     *   - Since: Scala Native 0.5.13
     */
    maxFreeRatio: Option[Double] = None,
    /**
     * Maximum time in whole milliseconds that a collection waits for all threads to reach a
     * safepoint before aborting (`0` waits indefinitely).
     *
     *   - Environment variable: `SCALANATIVE_GC_SYNC_TIMEOUT_MS`
     *   - Supported by: `immix`, `commix`
     *   - Default: `60000` (60 seconds)
     *   - Since: Scala Native 0.5.13
     */
    syncTimeoutMillis: Option[Long] = None,
    /**
     * Interval in whole milliseconds between warnings printed while waiting for threads to reach a
     * safepoint.
     *
     *   - Environment variable: `SCALANATIVE_GC_SYNC_WARNING_INTERVAL_MS`
     *   - Supported by: `immix`, `commix`
     *   - Default: `10000` (10 seconds)
     *   - Since: Scala Native 0.5.13
     */
    syncWarningIntervalMillis: Option[Long] = None,
    /**
     * Verbosity of the garbage collector log (`"debug"`, `"info"`, `"warn"`, `"error"`, or
     * `"none"`, case-insensitive).
     *
     *   - Environment variable: `SCALANATIVE_GC_LOG_LEVEL`
     *   - Supported by: `immix`, `commix`, `boehm`, `none`
     *   - Default: `"warn"`
     *   - Since: Scala Native 0.5.13
     */
    logLevel: Option[String] = None,
    /**
     * File path the garbage collector log is appended to (serialized relocatably via Mill's
     * `MappedRoots`). To resolve a relative path against the running program's working directory
     * at startup instead, set `GC_LOG_FILE` at runtime.
     *
     *   - Environment variable: `GC_LOG_FILE`
     *   - Supported by: `immix`, `commix`, `none`
     *   - Default: standard error stream
     *   - Since: Scala Native 0.5.13
     */
    logFile: Option[os.Path] = None,
    /**
     * File path per-collection statistics are written to (requires [[statsEnabled]] to be `true`;
     * serialized relocatably via Mill's `MappedRoots`). To resolve a relative path against the
     * running program's working directory at startup instead, set `GC_STATS_FILE` at runtime.
     *
     *   - Environment variable: `GC_STATS_FILE`
     *   - Supported by: `immix`, `commix` (with `statsEnabled = true`)
     *   - Default: no statistics file
     *   - Since: Scala Native 0.5.13
     */
    statsFile: Option[os.Path] = None,
    /**
     * Compiles support for [[statsFile]] collection statistics into the garbage collector.
     *
     *   - Environment variable: none (compile-time only; cannot be changed when the program starts)
     *   - Supported by: `immix`, `commix`
     *   - Default: `false`
     *   - Since: Scala Native 0.5.13
     */
    statsEnabled: Option[Boolean] = None,
    /**
     * Enables per-thread allocated-bytes and memory-pool counters exposed via
     * `java.lang.management` (collection counts and times remain available regardless).
     *
     *   - Environment variable: none (compile-time only; cannot be changed when the program starts)
     *   - Supported by: `immix`, `commix`, `boehm`, `none`
     *   - Default: `true`
     *   - Since: Scala Native 0.5.14 (`scala-native/scala-native#5570`)
     */
    metricsEnabled: Option[Boolean] = None,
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
    trapBasedYieldPoints: Option[Boolean] = None
) derives ReadWriter {

  /** Return a copy with [[initialHeapSizeBytes]] set to `value` bytes (Scala Native 0.5.13+). */
  def withInitialHeapSizeBytes(value: Long): GarbageCollectorConfig =
    copy(initialHeapSizeBytes = Some(value))

  /** Return a copy with [[maxHeapSizeBytes]] set to `value` bytes (Scala Native 0.5.13+). */
  def withMaxHeapSizeBytes(value: Long): GarbageCollectorConfig =
    copy(maxHeapSizeBytes = Some(value))

  /** Return a copy with [[threadHeapBlockSizeBytes]] set to `value` bytes (Scala Native 0.5.13+). */
  def withThreadHeapBlockSizeBytes(value: Long): GarbageCollectorConfig =
    copy(threadHeapBlockSizeBytes = Some(value))

  /** Return a copy with [[threads]] set to `value` GC worker threads (Scala Native 0.5.13+). */
  def withThreads(value: Int): GarbageCollectorConfig =
    copy(threads = Some(value))

  /** Return a copy with [[timeRatio]] set to `value` (`0.0` to `1.0`, Scala Native 0.5.13+). */
  def withTimeRatio(value: Double): GarbageCollectorConfig =
    copy(timeRatio = Some(value))

  /** Return a copy with [[freeRatio]] set to `value` (`0.0` to `1.0`, Scala Native 0.5.13+). */
  def withFreeRatio(value: Double): GarbageCollectorConfig =
    copy(freeRatio = Some(value))

  /** Return a copy with [[maxFreeRatio]] set to `value` (`0.0` to `1.0`, Scala Native 0.5.13+). */
  def withMaxFreeRatio(value: Double): GarbageCollectorConfig =
    copy(maxFreeRatio = Some(value))

  /** Return a copy with [[syncTimeoutMillis]] set to `value` ms (Scala Native 0.5.13+). */
  def withSyncTimeoutMillis(value: Long): GarbageCollectorConfig =
    copy(syncTimeoutMillis = Some(value))

  /** Return a copy with [[syncWarningIntervalMillis]] set to `value` ms (Scala Native 0.5.13+). */
  def withSyncWarningIntervalMillis(value: Long): GarbageCollectorConfig =
    copy(syncWarningIntervalMillis = Some(value))

  /**
   * Return a copy with [[logLevel]] set to `value` (`"debug"`, `"info"`, `"warn"`, `"error"`, or
   * `"none"`, Scala Native 0.5.13+).
   */
  def withLogLevel(value: String): GarbageCollectorConfig =
    copy(logLevel = Some(value))

  /** Return a copy with [[logFile]] set to `value` (Scala Native 0.5.13+). */
  def withLogFile(value: os.Path): GarbageCollectorConfig =
    copy(logFile = Some(value))

  /** Return a copy with [[statsFile]] set to `value` (Scala Native 0.5.13+). */
  def withStatsFile(value: os.Path): GarbageCollectorConfig =
    copy(statsFile = Some(value))

  /** Return a copy with [[statsEnabled]] set to `value` (compile-time only, Scala Native 0.5.13+). */
  def withStatsEnabled(value: Boolean): GarbageCollectorConfig =
    copy(statsEnabled = Some(value))

  /**
   * Return a copy with [[metricsEnabled]] set to `value` (compile-time only, requires Scala Native
   * 0.5.14+).
   */
  def withMetricsEnabled(value: Boolean): GarbageCollectorConfig =
    copy(metricsEnabled = Some(value))

  /** Return a copy with [[trapBasedYieldPoints]] set to `value` (Scala Native 0.5.13+). */
  def withTrapBasedYieldPoints(value: Boolean): GarbageCollectorConfig =
    copy(trapBasedYieldPoints = Some(value))

  override def toString(): String =
    productElementNames
      .zip(productIterator)
      .collect { case (name, Some(value)) => s"$name = $value" }
      .mkString("GarbageCollectorConfig(", ", ", ")")
}

object GarbageCollectorConfig {

  /** Empty configuration with all settings left at Scala Native's defaults. */
  val empty: GarbageCollectorConfig = GarbageCollectorConfig()
}
