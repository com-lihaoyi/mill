package mill.scalanativelib.worker

import java.nio.file.Paths
import scala.concurrent.duration.*
import scala.scalanative.build.{Config, GarbageCollectorConfig as NativeGC, MemorySize}
import mill.scalanativelib.worker.api.GarbageCollectorConfig

/**
 * Bridges `worker.api.GarbageCollectorConfig` to `scala.scalanative.build.GarbageCollectorConfig`
 * (added in Scala Native 0.5.13, `scala-native/scala-native#5277`).
 *
 * Maintainer note: keep 0.5.13+ and 0.5.14+ toolchain calls in dedicated `private object`s so the
 * JVM verifies and resolves their `scala.scalanative.build` symbols lazily only after
 * `ScalaNativeModule` has validated `scalaNativeVersion` (avoiding `NoClassDefFoundError` /
 * `NoSuchMethodError` when linking modules configured with older 0.5.x versions).
 */
private object GarbageCollectorConfig0513 {
  def apply(config: Config, options: GarbageCollectorConfig): Config =
    config.withCompilerConfig(config.compilerConfig.withGarbageCollectorConfig { defaults =>
      var result = defaults
      def set[A](value: Option[A])(f: (NativeGC, A) => NativeGC): Unit =
        value.foreach(v => result = f(result, v))

      set(options.initialHeapSizeBytes)((c, n) => c.withInitialHeapSize(MemorySize.bytes(n)))
      set(options.maxHeapSizeBytes)((c, n) => c.withMaxHeapSize(MemorySize.bytes(n)))
      set(options.threadHeapBlockSizeBytes)((c, n) =>
        c.withThreadHeapBlockSize(MemorySize.bytes(n))
      )
      set(options.threads)(_.withThreads(_))
      set(options.timeRatio)(_.withTimeRatio(_))
      set(options.freeRatio)(_.withFreeRatio(_))
      set(options.maxFreeRatio)(_.withMaxFreeRatio(_))
      set(options.syncTimeoutMillis)((c, n) => c.withSyncTimeout(n.millis))
      set(options.syncWarningIntervalMillis)((c, n) => c.withSyncWarningInterval(n.millis))
      set(options.logLevel)((c, s) => c.withLogLevel(NativeGC.LogLevel(s)))
      set(options.logFile)((c, s) => c.withLogFile(Paths.get(s)))
      set(options.statsFile)((c, s) => c.withStatsFile(Paths.get(s)))
      set(options.statsEnabled)(_.withStatsEnabled(_))
      options.metricsEnabled.foreach(v => result = GarbageCollectorConfig0514(result, v))
      set(options.trapBasedYieldPoints)(_.withTrapBasedYieldPoints(_))
      result
    })
}

// Isolated so 0.5.13 classpaths without `withMetricsEnabled` (#5570) never resolve 0.5.14 symbols.
private object GarbageCollectorConfig0514 {
  def apply(gc: NativeGC, metricsEnabled: Boolean): NativeGC =
    gc.withMetricsEnabled(metricsEnabled)
}

// Isolated so < 0.5.14 classpaths without `withEmitTextualIR` (#5722) never resolve 0.5.14 symbols.
private object NativeConfig0514 {
  def withEmitTextualIR(config: Config, emitTextualIR: Boolean): Config =
    config.withCompilerConfig(config.compilerConfig.withEmitTextualIR(emitTextualIR))
}
