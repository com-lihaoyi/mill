package mill.javalib.zinc

import mill.api.JsonFormatters.*
import mill.api.PathRef
import mill.api.daemon.internal.CompileProblemReporter
import mill.api.daemon.{Logger, Result}
import mill.client.lock.*
import mill.javalib.api.internal.*
import mill.javalib.api.{CompilationResult, JvmWorkerUtil, Versions}
import mill.javalib.api.internal.ZincCompilerBridgeProvider
import mill.javalib.api.internal.ZincCompilerBridgeProvider.AcquireResult
import mill.javalib.worker.*
import mill.javalib.zinc.ZincWorker.*
import mill.util.{CachedFactory, CachedFactoryWithInitData, Jvm, RefCountedClassLoaderCache}
import sbt.internal.inc
import sbt.internal.inc.*
import sbt.internal.inc.classpath.ClasspathUtil
import sbt.internal.inc.consistent.ConsistentFileAnalysisStore
import sbt.internal.util.ConsoleOut
import sbt.mill.SbtLoggerUtils
import xsbti.compile.*
import xsbti.compile.analysis.ReadWriteMappers
import xsbti.{PathBasedFile, VirtualFile}

import java.io.File
import java.net.URLClassLoader
import java.nio.file.Paths
import java.util.Optional
import scala.collection.immutable.ListMap
import scala.collection.mutable

/**
 * @param jobs number of parallel jobs
 * @param useFileLocks use file-based locking instead of PID-based locking
 */
class ZincWorker(jobs: Int, useFileLocks: Boolean = false) extends AutoCloseable { self =>
  private val incrementalCompiler = new sbt.internal.inc.IncrementalCompilerImpl()
  private val compilerBridgeLocks: mutable.Map[String, MemoryLock] = mutable.Map.empty

  private val classloaderCache = new RefCountedClassLoaderCache(
    sharedLoader = getClass.getClassLoader,
    sharedPrefixes = Seq("xsbti")
  ) {
    override def extraRelease(cl: ClassLoader): Unit =
      try {
        for {
          cls <- {
            try Some(cl.loadClass("scala.tools.nsc.classpath.FileBasedCache$"))
            catch {
              case _: ClassNotFoundException => None
            }
          }
          moduleField <- {
            try Some(cls.getField("MODULE$"))
            catch {
              case _: NoSuchFieldException => None
            }
          }
          module = moduleField.get(null)
          timerField <- {
            try Some(cls.getDeclaredField("scala$tools$nsc$classpath$FileBasedCache$$timer"))
            catch {
              case _: NoSuchFieldException => None
            }
          }
          _ = timerField.setAccessible(true)
          timerOpt0 = timerField.get(module)
          getOrElseMethod <- timerOpt0.getClass.getMethods.find(_.getName == "getOrElse")
          timer <-
            Option(getOrElseMethod.invoke(timerOpt0, null).asInstanceOf[java.util.Timer])
        } {
          timer.cancel()
        }
      } catch {
        // Some JDK/classloader combinations can throw linkage errors while reflecting
        // over the Scala compiler internals. Timer cleanup is best-effort.
        case _: LinkageError => ()
      }
  }

  private val scalaCompilerCache =
    new CachedFactoryWithInitData[
      ScalaCompilerCacheKey,
      ZincCompilerBridgeProvider,
      ScalaCompilerCached
    ] {
      override def maxCacheSize: Int = jobs

      override def setup(
          key: ScalaCompilerCacheKey,
          compilerBridgeProvider: ZincCompilerBridgeProvider
      ): ScalaCompilerCached = {
        import key.*

        val combinedCompilerJars = combinedCompilerClasspath.iterator.map(_.path.toIO).toArray

        val compiledCompilerBridge = compilerBridgeOpt.map(_.path).getOrElse {
          compileBridgeIfNeeded(
            scalaVersion,
            scalaOrganization,
            compilerClasspath.map(_.path),
            compilerBridgeProvider,
            forkJavaRelease = forkJavaHome
              .map(home => Jvm.getJavaMajorVersion(Some(home)))
              .filter(_ > 0)
          )
        }
        val classLoader = classloaderCache.get(key.combinedCompilerClasspath)
        val scalaInstance = new inc.ScalaInstance(
          version = key.scalaVersion,
          loader = classLoader,
          loaderCompilerOnly = classLoader,
          loaderLibraryOnly = ClasspathUtil.rootLoader,
          libraryJars = Array(libraryJarNameGrep(
            compilerClasspath,
            // if Dotty or Scala 3.0 - 3.7, use the 2.13 version of the standard library
            if (JvmWorkerUtil.enforceScala213Library(key.scalaVersion)) "2.13."
            // otherwise use the library matching the Scala version
            else key.scalaVersion
          ).path.toIO),
          compilerJars = combinedCompilerJars,
          allJars = combinedCompilerJars,
          explicitActual = None
        )
        val compilers = incrementalCompiler.compilers(
          javaTools = getLocalOrCreateJavaTools(key.forkJavaHome),
          scalac = ZincUtil.scalaCompiler(scalaInstance, compiledCompilerBridge.toIO)
        )
        ScalaCompilerCached(classLoader, compilers)
      }

      override def teardown(key: ScalaCompilerCacheKey, value: ScalaCompilerCached): Unit = {
        classloaderCache.release(key.combinedCompilerClasspath)
      }
    }

  private val javaOnlyCompilerCache = new CachedFactory[JavaCompilerCacheKey, Compilers] {

    override def setup(key: JavaCompilerCacheKey): Compilers = {
      // Only options relevant for the compiler runtime influence the cached instance
      // Keep the classpath as written by the user
      val classpathOptions = ClasspathOptions.of(
        /*bootLibrary*/ false,
        /*compiler*/ false,
        /*extra*/ false,
        /*autoBoot*/ false,
        /*filterLibrary*/ false
      )

      val dummyFile = new java.io.File("")
      // Zinc does not have an entry point for Java-only compilation, so we need
      // to make up a dummy ScalaCompiler instance.
      val scalac = ZincUtil.scalaCompiler(
        new inc.ScalaInstance(
          version = "",
          loader = null,
          loaderCompilerOnly = null,
          loaderLibraryOnly = null,
          libraryJars = Array(dummyFile),
          compilerJars = Array(dummyFile),
          allJars = new Array(0),
          explicitActual = Some("")
        ),
        dummyFile,
        classpathOptions // this is used for javac too
      )

      val javaTools = getLocalOrCreateJavaTools(key.forkJavaHome)
      val compilers = incrementalCompiler.compilers(javaTools, scalac)
      compilers
    }

    override def teardown(key: JavaCompilerCacheKey, value: Compilers): Unit = ()

    override def maxCacheSize: Int = jobs
  }

  def compileJava(
      op: ZincOp.CompileJava,
      reporter: Option[CompileProblemReporter],
      reportCachedProblems: Boolean,
      localConfig: ZincWorker.LocalConfig,
      processConfig: ZincWorker.ProcessConfig
  ): Result[CompilationResult] = {
    val cacheKey = JavaCompilerCacheKey(op.javacOptions, localConfig.forkJavaHome)
    javaOnlyCompilerCache.withValue(cacheKey) { compilers =>
      compileInternal(
        upstreamCompileOutput = op.upstreamCompileOutput,
        sources = op.sources,
        compileClasspath = op.compileClasspath,
        javacOptions = op.javacOptions,
        scalacOptions = Nil,
        compilers = compilers,
        reporter = reporter,
        reportCachedProblems = reportCachedProblems,
        incrementalCompilation = op.incrementalCompilation,
        auxiliaryClassFileExtensions = Seq.empty,
        localConfig = localConfig,
        processConfig = processConfig,
        workDir = op.workDir
      )
    }
  }

  def compileMixed(
      op: ZincOp.CompileMixed,
      reporter: Option[CompileProblemReporter],
      reportCachedProblems: Boolean,
      localConfig: ZincWorker.LocalConfig,
      processConfig: ZincWorker.ProcessConfig
  ): Result[CompilationResult] = {
    withScalaCompilers(
      scalaVersion = op.scalaVersion,
      scalaOrganization = op.scalaOrganization,
      compilerClasspath = op.compilerClasspath,
      scalacPluginClasspath = op.scalacPluginClasspath,
      compilerBridgeOpt = op.compilerBridgeOpt,
      javacOptions = op.javacOptions,
      forkJavaHome = localConfig.forkJavaHome,
      processConfig.compilerBridgeProvider
    ) { compilers =>
      compileInternal(
        upstreamCompileOutput = op.upstreamCompileOutput,
        sources = op.sources,
        compileClasspath = op.compileClasspath,
        javacOptions = op.javacOptions,
        scalacOptions = op.scalacOptions,
        compilers = compilers,
        reporter = reporter,
        reportCachedProblems = reportCachedProblems,
        incrementalCompilation = op.incrementalCompilation,
        auxiliaryClassFileExtensions = op.auxiliaryClassFileExtensions,
        localConfig = localConfig,
        processConfig = processConfig,
        workDir = op.workDir
      )
    }
  }

  def scaladocJar(
      op: ZincOp.ScaladocJar,
      processConfig: ZincWorker.ProcessConfig
  ): Boolean = {
    withScalaCompilers(
      scalaVersion = op.scalaVersion,
      scalaOrganization = op.scalaOrganization,
      compilerClasspath = op.compilerClasspath,
      scalacPluginClasspath = op.scalacPluginClasspath,
      compilerBridgeOpt = op.compilerBridgeOpt,
      javacOptions = Nil,
      forkJavaHome = None,
      compilerBridgeProvider = processConfig.compilerBridgeProvider
    ) { compilers =>
      // Not sure why dotty scaladoc is flaky, but add retries to workaround it
      // https://github.com/com-lihaoyi/mill/issues/4556
      mill.util.Retry(
        count = 2,
        failWithFirstError = true,
        logger = msg => processConfig.log.debug(msg)
      ) {
        // Make retries idempotent: scaladoc rejects `-d` if the dir is missing,
        // and a failed first attempt can leave it in a state the second
        // rejects, masking the real error from the first run.
        os.makeDir.all(op.workDir)
        if (
          JvmWorkerUtil.isDotty(op.scalaVersion) || JvmWorkerUtil.isScala3Milestone(op.scalaVersion)
        ) {
          // dotty 0.x and scala 3 milestones use the dotty-doc tool
          val dottydocClass =
            compilers.scalac().scalaInstance().loader().loadClass(
              "dotty.tools.dottydoc.DocDriver"
            )
          val dottydocMethod = dottydocClass.getMethod("process", classOf[Array[String]])
          val reporter =
            dottydocMethod.invoke(dottydocClass.getConstructor().newInstance(), op.args.toArray)
          val hasErrorsMethod = reporter.getClass.getMethod("hasErrors")
          !hasErrorsMethod.invoke(reporter).asInstanceOf[Boolean]
        } else if (JvmWorkerUtil.isScala3(op.scalaVersion)) {
          // DottyDoc makes use of `com.fasterxml.jackson.databind.Module` which
          // requires the ContextClassLoader to be set appropriately
          mill.api.daemon.ClassLoader.withContextClassLoader(this.getClass.getClassLoader) {
            val scaladocClass =
              compilers.scalac().scalaInstance().loader().loadClass("dotty.tools.scaladoc.Main")

            val scaladocMethod = scaladocClass.getMethod("run", classOf[Array[String]])
            val reporter =
              scaladocMethod.invoke(scaladocClass.getConstructor().newInstance(), op.args.toArray)
            val hasErrorsMethod = reporter.getClass.getMethod("hasErrors")
            !hasErrorsMethod.invoke(reporter).asInstanceOf[Boolean]
          }
        } else {
          val scaladocClass =
            compilers.scalac().scalaInstance().loader().loadClass("scala.tools.nsc.ScalaDoc")
          val scaladocMethod = scaladocClass.getMethod("process", classOf[Array[String]])
          scaladocMethod.invoke(
            scaladocClass.getConstructor().newInstance(),
            op.args.toArray
          ).asInstanceOf[Boolean]
        }
      }
    }
  }

  def close(): Unit = {
    scalaCompilerCache.close()
    javaOnlyCompilerCache.close()
    classloaderCache.close()
  }

  private def withScalaCompilers[T](
      scalaVersion: String,
      scalaOrganization: String,
      compilerClasspath: Seq[PathRef],
      scalacPluginClasspath: Seq[PathRef],
      compilerBridgeOpt: Option[PathRef],
      javacOptions: Seq[String],
      forkJavaHome: Option[os.Path],
      compilerBridgeProvider: ZincCompilerBridgeProvider
  )(f: Compilers => T) = {
    val cacheKey = ScalaCompilerCacheKey(
      scalaVersion,
      compilerClasspath,
      scalacPluginClasspath,
      compilerBridgeOpt,
      scalaOrganization,
      javacOptions,
      forkJavaHome
    )
    scalaCompilerCache.withValue(cacheKey, compilerBridgeProvider) { cached =>
      f(cached.compilers)
    }
  }

  private def compileInternal(
      upstreamCompileOutput: Seq[CompilationResult],
      sources: Seq[os.Path],
      compileClasspath: Seq[PathRef],
      javacOptions: Seq[String],
      scalacOptions: Seq[String],
      compilers: Compilers,
      reporter: Option[CompileProblemReporter],
      reportCachedProblems: Boolean,
      incrementalCompilation: Boolean,
      auxiliaryClassFileExtensions: Seq[String],
      zincCache: os.SubPath = os.sub / "zinc",
      localConfig: ZincWorker.LocalConfig,
      processConfig: ZincWorker.ProcessConfig,
      workDir: os.Path
  ): Result[CompilationResult] = {

    os.makeDir.all(workDir)
    // Forked `javac` warns on missing classpath entries (e.g. an unused
    // `compile-resources` directory) and `-Werror` would escalate that to a
    // compile failure; the in-process JDK tool API silently tolerates them.
    val compileClasspathPaths = compileClasspath.iterator.map(_.path).filter(os.exists).toSeq

    val incrementalAnnotationProcessing =
      IncrementalAnnotationProcessing.detect(
        javacOptions = javacOptions,
        compileClasspath = compileClasspathPaths,
        sources = sources,
        workDir = workDir,
        incrementalCompilation = incrementalCompilation,
        log = processConfig.log
      )

    val effectiveIncrementalCompilation = incrementalAnnotationProcessing match {
      case IncrementalAnnotationProcessing.Mode.Enabled(plan) if plan.requiresFullRecompile =>
        false
      case _ => incrementalCompilation
    }

    val classesDir = workDir / "classes"
    if (!effectiveIncrementalCompilation) {
      // Non-incremental compiles need a clean output directory; otherwise stale classes from
      // deleted sources remain visible on the classpath and can mask compilation failures.
      os.remove.all(classesDir)
      os.remove.all(IncrementalAnnotationProcessing.snapshotPath(workDir))
    } else incrementalAnnotationProcessing match {
      case IncrementalAnnotationProcessing.Mode.Enabled(plan) =>
        IncrementalAnnotationProcessing.prepareBeforeCompile(
          staleProducts = plan.staleProducts
        )
      case IncrementalAnnotationProcessing.Mode.None =>
        IncrementalAnnotationProcessing.previousExtraProducts(workDir).foreach(os.remove.all(_))
        os.remove.all(IncrementalAnnotationProcessing.snapshotPath(workDir))
    }

    if (localConfig.logDebugEnabled) {
      processConfig.log.debug(
        s"""Compiling:
           |  javacOptions: ${javacOptions.map("'" + _ + "'").mkString(" ")}
           |  scalacOptions: ${scalacOptions.map("'" + _ + "'").mkString(" ")}
           |  sources: ${sources.map("'" + _ + "'").mkString(" ")}
           |  classpath: ${compileClasspathPaths.map("'" + _ + "'").mkString(" ")}
           |  output: $classesDir"""
          .stripMargin
      )
    }

    reporter.foreach(_.start())

    val consoleAppender = SbtLoggerUtils.ConciseLevelConsoleAppender(
      name = "ZincLogAppender",
      logInfo = s => processConfig.log.info(s),
      logTicker = s => processConfig.log.ticker(s),
      ansiCodesSupported0 = localConfig.logPromptColored
    )
    val loggerId = Thread.currentThread().getId.toString
    val zincLogLevel =
      if (localConfig.logDebugEnabled) sbt.util.Level.Debug else sbt.util.Level.Info
    val logger = SbtLoggerUtils.createLogger(loggerId, consoleAppender, zincLogLevel)

    val maxErrors = reporter.map(_.maxErrors).getOrElse(CompileProblemReporter.defaultMaxErrors)

    // Zinc's file ids, in memory and in the analysis, are relative to Mill's roots (e.g.
    // `${WORKSPACE}/foo/src/A.scala`), so the analysis stays valid in a checkout moved or copied
    // together with `out/`, and a compile there never touches the original's files
    val converter = fileConverter(localConfig.rootPaths)
    val mappers = ZincRootMappers(localConfig.rootPaths, converter)

    val analysisMap0 = upstreamCompileOutput.map(c => c.classes.path -> c.analysisFile).toMap

    def analysisMap(f: VirtualFile): Optional[CompileAnalysis] = {
      val analysisFile = f match {
        case pathBased: PathBasedFile => analysisMap0.get(os.Path(pathBased.toPath))
        case _ => None
      }
      analysisFile match {
        case Some(zincPath) => fileAnalysisStore(zincPath, mappers).get().map(_.getAnalysis)
        case None => Optional.empty[CompileAnalysis]
      }
    }

    val lookup = MockedLookup(analysisMap)

    val store = fileAnalysisStore(workDir / zincCache, mappers)

    val classpath = (compileClasspathPaths.iterator ++ Some(classesDir))
      .map(path => converter.toVirtualFile(path.toNIO))
      .toArray
    val virtualSources = sources.iterator
      .map(path => converter.toVirtualFile(path.toNIO))
      .toArray

    val externalHooks = new DefaultExternalHooks(
      Optional.of(
        MillExternalLookup(
          classpathHashes = ZincWorker.classpathFileHashes(
            compileClasspath = compileClasspath,
            classesDir = classesDir
          ),
          incrementalAnnotationProcessing match {
            case IncrementalAnnotationProcessing.Mode.Enabled(plan) => plan.lookupData
            case _ => None
          }
        )
      ),
      Optional.empty()
    )
    val incOptions0 = IncOptions.of().withAuxiliaryClassFiles(
      auxiliaryClassFileExtensions.map(AuxiliaryClassFileExtension(_)).toArray
    ).withExternalHooks(externalHooks)
    // Exclude `-color:*` from Zinc's MiniSetup equivalence check. The option
    // is injected per-client below based on TTY state, so without this,
    // alternating TTY and non-TTY clients against the same daemon would
    // invalidate the stored analysis and cold-rebuild the whole module on
    // every edit. See https://github.com/com-lihaoyi/mill/issues/7015
    val incOptions = incOptions0.withIgnoredScalacOptions(Array("-color:.*"))
    val compileProgress = reporter.map { reporter =>
      new CompileProgress {
        override def advance(
            current: Int,
            total: Int,
            prevPhase: String,
            nextPhase: String
        ): Boolean = {
          reporter.notifyProgress(progress = current, total = total)
          true
        }
      }
    }

    val addColorNeverOption = Option.when(
      !localConfig.logPromptColored &&
        compilers.scalac().scalaInstance().version().startsWith("3.") &&
        // might be too broad
        !scalacOptions.exists(_.startsWith("-color:"))
    ) {
      "-color:never"
    }

    val finalScalacOptions = addColorNeverOption.toSeq ++ scalacOptions

    // Every reported problem, also those replayed from the analysis, is shown and forwarded with
    // real paths in place of Zinc's file ids
    val positionMapper = VirtualFileUtil.sourcePositionMapper(converter)
    val newReporter = reporter match {
      case None =>
        new ManagedLoggedReporter(maxErrors, logger, positionMapper) with RecordingReporter
          with TransformingReporter(localConfig.logPromptColored, localConfig.workspaceRoot) {}
      case Some(forwarder) =>
        new ManagedLoggedReporter(maxErrors, logger, positionMapper)
          with ForwardingReporter(forwarder)
          with RecordingReporter
          with TransformingReporter(localConfig.logPromptColored, localConfig.workspaceRoot) {}
    }

    val inputs = incrementalCompiler.inputs(
      classpath = classpath,
      sources = virtualSources,
      classesDirectory = classesDir.toNIO,
      earlyJarPath = None,
      scalacOptions = finalScalacOptions.toArray,
      javacOptions = javacOptions.toArray,
      maxErrors = maxErrors,
      sourcePositionMappers = Array(),
      order = CompileOrder.Mixed,
      compilers = compilers,
      setup = incrementalCompiler.setup(
        lookup = lookup,
        skip = false,
        cacheFile = zincCache.toNIO,
        cache = new FreshCompilerCache,
        incOptions = incOptions,
        reporter = newReporter,
        progress = compileProgress,
        earlyAnalysisStore = None,
        extra = Array()
      ),
      pr = if (effectiveIncrementalCompilation) {
        val prev = store.get()
        PreviousResult.of(prev.map(_.getAnalysis), prev.map(_.getMiniSetup))
      } else {
        PreviousResult.of(Optional.empty[CompileAnalysis], Optional.empty[MiniSetup])
      },
      temporaryClassesDirectory = java.util.Optional.empty(),
      converter = converter,
      stampReader = Stamps.timeWrapBinaryStamps(converter)
    )

    val scalaColorProp = "scala.color"
    val previousScalaColor = sys.props(scalaColorProp)
    try {
      sys.props(scalaColorProp) = if (localConfig.logPromptColored) "true" else "false"
      incrementalAnnotationProcessing match {
        case IncrementalAnnotationProcessing.Mode.Enabled(plan) =>
          IncrementalAnnotationProcessing.installTracker(plan.tracker)
        case _ =>
      }

      val newResult = incrementalCompiler.compile(in = inputs, logger = logger)

      if (reportCachedProblems) newReporter.logOldProblems(newResult.analysis())

      store.set(AnalysisContents.create(newResult.analysis(), newResult.setup()))

      incrementalAnnotationProcessing match {
        case IncrementalAnnotationProcessing.Mode.Enabled(plan) =>
          IncrementalAnnotationProcessing.persist(
            workDir = workDir,
            classesDir = classesDir,
            analysis = newResult.analysis().asInstanceOf[Analysis],
            auxiliaryClassFileExtensions = auxiliaryClassFileExtensions,
            sourceStamps = plan.sourceStamps,
            tracker = plan.tracker
          )
        case _ =>
      }

      Result.Success(CompilationResult(workDir / zincCache, PathRef(classesDir)))
    } catch {
      case e: CompileFailed =>
        incrementalAnnotationProcessing match {
          case IncrementalAnnotationProcessing.Mode.Enabled(plan) =>
            plan.tracker.cleanupFailedCompile()
          case _ =>
        }
        Result.Failure(e.toString)
    } finally {
      IncrementalAnnotationProcessing.clearTracker()
      for (rep <- reporter) {
        for (f <- sources) rep.fileVisited(f.toNIO)
        rep.finish()
      }
      previousScalaColor match {
        case null => sys.props.remove(scalaColorProp)
        case _ => sys.props(scalaColorProp) = previousScalaColor
      }
    }
  }

  /**
   * If needed, compile (for Scala 2) or download (for Dotty) the compiler bridge.
   *
   * @return a path to the directory containing the compiled classes, or to the downloaded jar file
   */
  private def compileBridgeIfNeeded(
      scalaVersion: String,
      scalaOrganization: String,
      compilerClasspath: Seq[os.Path],
      compilerBridgeProvider: ZincCompilerBridgeProvider,
      forkJavaRelease: Option[Int]
  ): os.Path = {
    val workingDir = compilerBridgeProvider.workspace / s"zinc-${Versions.zinc}" / scalaVersion

    os.makeDir.all(compilerBridgeProvider.workspace / "compiler-bridge-locks")
    val memoryLock = synchronized(
      compilerBridgeLocks.getOrElseUpdate(scalaVersion, new MemoryLock)
    )
    val compiledDest = workingDir / "compiled"
    val doneFile = compiledDest / "DONE"
    // Use a double-lock here because we need mutex both between threads within this
    // process, as well as between different processes since sometimes we are initializing
    // the compiler bridge inside a separate `ZincWorkerMain` subprocess
    val doubleLock = DoubleLock(
      memoryLock,
      Lock.forDirectory(
        (compilerBridgeProvider.workspace / "compiler-bridge-locks" / scalaVersion).toString,
        useFileLocks
      )
    )
    try {
      doubleLock.lock()
      if (os.exists(doneFile)) compiledDest
      else {
        val acquired =
          compilerBridgeProvider.acquire(
            scalaVersion = scalaVersion,
            scalaOrganization = scalaOrganization
          )

        acquired match {
          case AcquireResult.Compiled(bridgeJar) => bridgeJar
          case AcquireResult.NotCompiled(bridgeClasspath, bridgeSourcesJar) =>
            // When targeting a JDK older than the one we run on, the user code gets
            // compiled with `-release`, and so must the bridge: older Scala versions
            // can't read the class files of the newer JDK we run on otherwise
            val releaseOptions =
              forkJavaRelease.toSeq.flatMap(major => Seq("-release", major.toString))
            ZincCompilerBridgeProvider.compile(
              compilerBridgeProvider.logTicker,
              workingDir,
              compiledDest,
              scalaVersion,
              compilerClasspath,
              bridgeClasspath,
              bridgeSourcesJar,
              scalacOptions = releaseOptions
            )
            os.write(doneFile, "")
            compiledDest
        }
      }
    } finally doubleLock.close()
  }

  def apply(
      op: ZincOp,
      reporter: Option[CompileProblemReporter],
      reportCachedProblems: Boolean,
      localConfig: ZincWorker.LocalConfig,
      processConfig: ZincWorker.ProcessConfig
  ): op.Response = {
    op match {
      case msg: ZincOp.CompileJava =>
        compileJava(
          msg,
          reporter,
          reportCachedProblems,
          localConfig,
          processConfig
        ).asInstanceOf[op.Response]

      case msg: ZincOp.CompileMixed =>
        compileMixed(
          msg,
          reporter,
          reportCachedProblems,
          localConfig,
          processConfig
        ).asInstanceOf[op.Response]

      case msg: ZincOp.ScaladocJar =>
        scaladocJar(msg, processConfig).asInstanceOf[op.Response]

      case msg: ZincOp.DiscoverTests =>
        mill.javalib.testrunner.DiscoverTests(msg).asInstanceOf[op.Response]

      case msg: ZincOp.DiscoverTestsZinc =>
        TestDiscovery(msg).asInstanceOf[op.Response]

      case msg: ZincOp.GetTestTasks =>
        mill.javalib.testrunner.GetTestTasks(msg).asInstanceOf[op.Response]

      case msg: ZincOp.DiscoverJunit5Tests =>
        mill.javalib.testrunner.DiscoverJunit5Tests(msg).asInstanceOf[op.Response]
    }
  }
}

object ZincWorker {
  private val DirectoryFileHash = 42

  /**
   * Dependencies of the invocation.
   *
   * Can come either from the local [[ZincWorker]] running in [[JvmWorkerImpl]] or from a zinc worker running
   * in a different process.
   */
  case class ProcessConfig(
      log: Logger.Actions,
      consoleOut: ConsoleOut,
      compilerBridgeProvider: ZincCompilerBridgeProvider
  )

  /** The invocation context, always comes from the Mill's process. */
  case class LocalConfig(
      dest: os.Path,
      logDebugEnabled: Boolean,
      logPromptColored: Boolean,
      workspaceRoot: os.Path,
      /** If set, forks `javac`/`javadoc` to this JDK instead of using the in-process tool API. */
      forkJavaHome: Option[os.Path] = None,
      /**
       * Mill's mapped roots as `(key, absolute path)`, which Zinc's file ids and analysis are
       * relative to, see [[fileConverter]] and [[ZincRootMappers]]. Strings, since `os.Path`s
       * would be serialized relative to these same roots.
       */
      rootPaths: Seq[(String, String)]
  ) derives upickle.ReadWriter

  private case class ScalaCompilerCacheKey(
      scalaVersion: String,
      compilerClasspath: Seq[PathRef],
      scalacPluginClasspath: Seq[PathRef],
      compilerBridgeOpt: Option[PathRef],
      scalaOrganization: String,
      javacOptions: Seq[String],
      forkJavaHome: Option[os.Path]
  ) {
    val combinedCompilerClasspath: Seq[PathRef] = compilerClasspath ++ scalacPluginClasspath
  }

  private case class ScalaCompilerCached(classLoader: URLClassLoader, compilers: Compilers)

  private case class JavaCompilerCacheKey(javacOptions: Seq[String], forkJavaHome: Option[os.Path])

  private def getLocalOrCreateJavaTools(forkJavaHome: Option[os.Path]): JavaTools = {
    val (compiler, docs) = forkJavaHome match {
      case Some(home) =>
        (javac.JavaCompiler.fork(Some(home.toNIO)), javac.Javadoc.fork(Some(home.toNIO)))
      case None =>
        val c = IncrementalTrackingJavaCompiler.local.getOrElse(javac.JavaCompiler.fork())
        val d = javac.Javadoc.local.getOrElse(javac.Javadoc.fork())
        (c, d)
    }
    javac.JavaTools(compiler, docs)
  }

  private def libraryJarNameGrep(compilerClasspath: Seq[PathRef], scalaVersion: String): PathRef =
    JvmWorkerUtil.grepJar(compilerClasspath, "scala-library", scalaVersion, sources = false)

  /**
   * Zinc's converter between paths and file ids, ids being `${KEY}/rel/path` for paths under a
   * root. Machine paths outside the roots keep their absolute path as id. It also keeps JDK
   * classes out of the binary dependencies, see https://github.com/com-lihaoyi/mill/pull/1904
   */
  private[zinc] def fileConverter(rootPaths: Seq[(String, String)]): MappedFileConverter =
    MappedFileConverter(
      // Zinc maps a path with the first root it is under, so the most specific must come first
      // This matched the logic of [[mill.api.MappedRoots#MappedRootsOrdering]].
      ListMap.from(rootPaths.map((key, root) => key -> Paths.get(root))),
      allowMachinePath = true
    )

  private def fileAnalysisStore(path: os.Path, mappers: ReadWriteMappers): AnalysisStore =
    ConsistentFileAnalysisStore.binary(
      file = path.toIO,
      mappers = mappers,
      reproducible = true,
      // No need to utilize more than 8 cores to serialize a small file
      parallelism = math.min(Runtime.getRuntime.availableProcessors(), 8)
    )

  private[zinc] def classpathFileHashes(
      compileClasspath: Seq[PathRef],
      classesDir: os.Path
  ): Array[FileHash] = {
    val pathHashes = compileClasspath.iterator.map(ref => ref.path -> ref.sig).toMap

    (compileClasspath.iterator.map(_.path) ++ Iterator.single(classesDir))
      .map { path =>
        val hash =
          if (os.isDir(path)) DirectoryFileHash
          else pathHashes.getOrElse(path, PathRef(path, quick = true).sig)
        FileHash.of(path.toNIO, hash)
      }
      .toArray
  }
}
