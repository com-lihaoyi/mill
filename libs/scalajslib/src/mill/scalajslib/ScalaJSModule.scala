package mill
package scalajslib

import mainargs.{Flag, arg}
import mill.api.daemon.internal.{ScalaJSModuleApi, ScalaPlatform, internal}
import mill.api.daemon.internal.bsp.ScalaBuildTarget
import mill.api.Result
import mill.api.CrossVersion
import mill.scalalib.{Dep, DepSyntax, Lib, TestModule}
import mill.javalib.api.JvmWorkerUtil
import mill.javalib.api.JvmWorkerUtil.*
import mill.scalajslib.api.*
import mill.scalajslib.worker.{ScalaJSWorker, ScalaJSWorkerExternalModule}
import mill.*
import mill.javalib.testrunner.{TestResult, TestRunner, TestRunnerUtils}
import mill.util.Version
import upickle.implicits.namedTuples.default.given
import sbt.testing.Framework

/**
 * Core configuration required to compile a single Scala.js module
 */
trait ScalaJSModule extends scalalib.ScalaModule with ScalaJSModuleApi { outer =>

  def scalaJSVersion: T[String]

  trait ScalaJSTests extends ScalaTests with TestScalaJSModule {
    override def scalaJSVersion = outer.scalaJSVersion()
    override def scalaJSOrganization: T[String] = outer.scalaJSOrganization()
    override def moduleKind: T[ModuleKind] = outer.moduleKind()
    override def moduleSplitStyle: T[ModuleSplitStyle] = outer.moduleSplitStyle()
    override def esFeatures = outer.esFeatures()
    override def jsEnvConfig: T[JsEnvConfig] = outer.jsEnvConfig()
    override def scalaJSOptimizer: T[Boolean] = outer.scalaJSOptimizer()
    override def scalaJSUseWebAssembly: T[Boolean] = outer.scalaJSUseWebAssembly()
    override def scalaJSUseWebAssemblyJSPI: T[Boolean] = outer.scalaJSUseWebAssemblyJSPI()
    override def scalaJSExperimentalUseCustomDescriptors: T[Boolean] =
      outer.scalaJSExperimentalUseCustomDescriptors()
  }

  /**
   * The Maven organization of the Scala.js artifacts: the linker and test adapter
   * used by Mill's Scala.js worker, the Scala 2 compiler plugin, and the Scala.js
   * library, scalalib, test-bridge and JUnit runtime added to the module's dependencies.
   *
   * Override it to use a binary-compatible build or fork of Scala.js that is
   * published under another organization, e.g. a patched linker in a private
   * repository, or the experimental [[https://github.com/scala-wasm/scala-wasm scala-wasm]]
   * (`"io.github.scala-wasm"`), which can link WebAssembly components
   * ([[api.ModuleKind.WasmComponent]]). [[scalaJSVersion]] must then be a version of
   * that build. The JS environments (Node.js, jsdom, ...) are not affected.
   */
  def scalaJSOrganization: T[String] = Task { "org.scala-js" }

  def scalaJSBinaryVersion = Task { JvmWorkerUtil.scalaJSBinaryVersion(scalaJSVersion()) }

  def scalaJSWorkerVersion = Task { JvmWorkerUtil.scalaJSWorkerVersion(scalaJSVersion()) }

  override def scalaLibraryMvnDeps: T[Seq[Dep]] = Task {
    val sv = scalaVersion()
    val baseDeps =
      // For Scala 3.8+ on Scala.js, we still need scala3-library_sjs1_3
      // (JVM uses scala-library, but Scala.js artifacts are published as scala3-library)
      if (usesScalaLibraryOnly(sv))
        Seq(mvn"${JvmWorkerUtil.scalaOrganization(sv)}::scala3-library:$sv")
      else super.scalaLibraryMvnDeps()

    if (isScala3(sv)) {
      // Since Dotty/Scala3, Scala.JS is published with a platform suffix
      baseDeps.map(dep =>
        dep.copy(cross = dep.cross match {
          case c: CrossVersion.Constant => c.copy(platformed = true)
          case c: CrossVersion.Binary => c.copy(platformed = true)
          case c: CrossVersion.Full => c.copy(platformed = true)
        })
      )
    } else baseDeps
  }

  def scalaJSWorkerClasspath = Task {
    // Use the global jvmWorker's resolver rather than this module's resolver so
    // we don't incorrectly override the worker classpath's scala-library version
    jvmWorker().defaultResolver().classpath(Seq(
      Dep.millProjectModule(s"mill-libs-scalajslib-worker-${scalaJSWorkerVersion()}")
    ))
  }

  def scalaJSJsEnvMvnDeps: T[Seq[Dep]] = Task {
    val dep = jsEnvConfig() match {
      case _: JsEnvConfig.NodeJs =>
        mvn"${ScalaJSBuildInfo.scalajsEnvNodejs}"
      case _: JsEnvConfig.JsDom =>
        mvn"${ScalaJSBuildInfo.scalajsEnvJsdomNodejs}"
      case _: JsEnvConfig.ExoegoJsDomNodeJs =>
        mvn"${ScalaJSBuildInfo.scalajsEnvExoegoJsdomNodejs}"
      case _: JsEnvConfig.Phantom =>
        mvn"${ScalaJSBuildInfo.scalajsEnvPhantomJs}"
      case _: JsEnvConfig.Selenium =>
        mvn"${ScalaJSBuildInfo.scalajsEnvSelenium}"
      case _: JsEnvConfig.Playwright =>
        mvn"${ScalaJSBuildInfo.scalajsEnvPlaywright}"
    }

    Seq(dep)
  }

  def scalaJSLinkerClasspath: T[Seq[PathRef]] = Task {
    val commonDeps = Seq(
      mvn"${scalaJSOrganization()}:scalajs-sbt-test-adapter_2.13:${scalaJSVersion()}"
    )
    val scalajsImportMapDeps =
      if (scalaJSImportMap().isEmpty) Seq.empty[Dep]
      else if (Version.isAtLeast(scalaJSVersion(), "1.23")(using Version.IgnoreQualifierOrdering))
        Seq(mvn"${ScalaJSBuildInfo.scalajsImportMap}")
      else if (Version.isAtLeast(scalaJSVersion(), "1.16")(using Version.IgnoreQualifierOrdering))
        Seq(mvn"${ScalaJSBuildInfo.scalajsImportMap_1_16}")
      else Seq.empty[Dep]

    val envDeps = scalaJSBinaryVersion() match {
      case "0.6" =>
        Seq(
          mvn"${scalaJSOrganization()}::scalajs-tools:${scalaJSVersion()}",
          mvn"${scalaJSOrganization()}::scalajs-js-envs:${scalaJSVersion()}"
        )
      case "1" =>
        Seq(
          mvn"${scalaJSOrganization()}:scalajs-linker_2.13:${scalaJSVersion()}"
        ) ++ scalaJSJsEnvMvnDeps()
    }
    // Use the global jvmWorker's resolver rather than this module's resolver so
    // we don't incorrectly override the worker classpath's scala-library version
    jvmWorker().defaultResolver().classpath(
      (commonDeps.iterator ++ envDeps ++ scalajsImportMapDeps)
        .map(Lib.depToBoundDep(_, mill.util.BuildInfo.scalaVersion, ""))
    )
  }

  def scalaJSToolsClasspath: T[Seq[PathRef]] = Task {
    scalaJSWorkerClasspath() ++ scalaJSLinkerClasspath()
  }

  def fastLinkJS: T[Report] = Task(persistent = true) {
    linkTask(isFullLinkJS = false, forceOutJs = false)()
  }

  def fullLinkJS: T[Report] = Task(persistent = true) {
    linkTask(isFullLinkJS = true, forceOutJs = false)()
  }

  protected def linkTask(isFullLinkJS: Boolean, forceOutJs: Boolean): Task[Report] = Task.Anon {
    linkJs(
      worker = ScalaJSWorkerExternalModule.scalaJSWorker(),
      toolsClasspath = scalaJSToolsClasspath(),
      runClasspath = runClasspath(),
      mainClass = Result.fromEither(finalMainClassOpt()),
      forceOutJs = forceOutJs,
      testBridgeInit = false,
      isFullLinkJS = isFullLinkJS,
      optimizer = scalaJSOptimizer(),
      sourceMap = scalaJSSourceMap(),
      moduleKind = moduleKind(),
      esFeatures = esFeatures(),
      moduleSplitStyle = moduleSplitStyle(),
      outputPatterns = scalaJSOutputPatterns(),
      minify = scalaJSMinify(),
      importMap = scalaJSImportMap(),
      experimentalUseWebAssembly = scalaJSUseWebAssembly(),
      useWebAssemblyJSPI = scalaJSUseWebAssemblyJSPI(),
      experimentalUseCustomDescriptors = scalaJSExperimentalUseCustomDescriptors()
    )
  }

  override def runLocal(args: Task[Args] = Task.Anon(Args())): Command[Unit] =
    Task.Command { run(args)() }

  override def run(args: Task[Args] = Task.Anon(Args())): Command[Unit] = Task.Command {
    if (args().value.nonEmpty) {
      Task.log.warn("Passing command line arguments to run is not supported by Scala.js.")
    }
    finalMainClassOpt() match {
      case Left(err) => Task.fail(err)
      case Right(_) =>
        ScalaJSWorkerExternalModule.scalaJSWorker().run(
          scalaJSToolsClasspath(),
          ScalaJSModule.withEnv(jsEnvConfig(), if (propagateEnv()) Task.env else Map()),
          fastLinkJS()
        )
        ()
    }

  }

  override def runMainLocal(
      @arg(positional = true) mainClass: String,
      args: String*
  ): Command[Unit] = Task.Command[Unit] {
    Task.fail("runMain is not supported in Scala.js")
  }

  override def runMain(@arg(positional = true) mainClass: String, args: String*): Command[Unit] =
    Task.Command[Unit] {
      Task.fail("runMain is not supported in Scala.js")
    }

  private[scalajslib] def linkJs(
      worker: ScalaJSWorker,
      toolsClasspath: Seq[PathRef],
      runClasspath: Seq[PathRef],
      mainClass: Result[String],
      forceOutJs: Boolean,
      testBridgeInit: Boolean,
      isFullLinkJS: Boolean,
      optimizer: Boolean,
      sourceMap: Boolean,
      moduleKind: ModuleKind,
      esFeatures: ESFeatures,
      moduleSplitStyle: ModuleSplitStyle,
      outputPatterns: OutputPatterns,
      minify: Boolean,
      importMap: Seq[ESModuleImportMapping],
      experimentalUseWebAssembly: Boolean,
      useWebAssemblyJSPI: Boolean,
      experimentalUseCustomDescriptors: Boolean
  )(using ctx: mill.api.TaskCtx): Result[Report] = {
    val outputPath = ctx.dest

    os.makeDir.all(ctx.dest)

    worker.link(
      toolsClasspath = toolsClasspath,
      runClasspath = runClasspath,
      dest = outputPath.toIO,
      main = mainClass,
      forceOutJs = forceOutJs,
      testBridgeInit = testBridgeInit,
      isFullLinkJS = isFullLinkJS,
      optimizer = optimizer,
      sourceMap = sourceMap,
      moduleKind = moduleKind,
      esFeatures = esFeatures,
      moduleSplitStyle = moduleSplitStyle,
      outputPatterns = outputPatterns,
      minify = minify,
      importMap = importMap,
      experimentalUseWebAssembly = experimentalUseWebAssembly,
      useWebAssemblyJSPI = useWebAssemblyJSPI,
      experimentalUseCustomDescriptors = experimentalUseCustomDescriptors
    )
  }

  override def mandatoryScalacOptions: T[Seq[String]] = Task {
    // Scala 3 requires -scalajs flag to emit Scala.js IR (.sjsir files).
    // Scala 2 uses a compiler plugin instead (see scalacPluginMvnDeps).
    // Don't add flag twice, e.g. if a test suite inherits it both directly
    // from ScalaJSModule as well as from the enclosing non-test ScalaJSModule
    val useScalaJsFlag =
      isScala3(scalaVersion()) && !super.mandatoryScalacOptions().contains("-scalajs")

    super.mandatoryScalacOptions() ++ Option.when(useScalaJsFlag)("-scalajs")
  }

  override def scalacPluginMvnDeps = Task {
    super.scalacPluginMvnDeps() ++
      Option.when(!isScala3(scalaVersion())) {
        mvn"${scalaJSOrganization()}:::scalajs-compiler:${scalaJSVersion()}"
      }
  }

  /** Adds the Scala.js Library as mandatory dependency. */
  override def mandatoryMvnDeps = Task {
    val prev = super.mandatoryMvnDeps()
    val scalaVer = scalaVersion()
    val scalaJSVer = scalaJSVersion()
    val scalaJSOrg = scalaJSOrganization()

    val scalaJSLibrary =
      mvn"$scalaJSOrg::scalajs-library:$scalaJSVer".withDottyCompat(scalaVer)

    /* For Scala 2.x and Scala.js >= 1.15.0, explicitly add scalajs-scalalib,
     * in order to support forward binary incompatible changes in the standard library.
     */
    if (
      scalaVer.startsWith("2.") &&
      Version.isAtLeast(scalaJSVer, "1.15")(using Version.IgnoreQualifierOrdering)
    ) {
      val scalaJSScalalib = mvn"$scalaJSOrg::scalajs-scalalib:$scalaVer+$scalaJSVer"
      prev ++ Seq(scalaJSLibrary, scalaJSScalalib)
    } else {
      prev ++ Seq(scalaJSLibrary)
    }
  }

  // publish artifact with name "mill_sjs0.6.4_2.12" instead of "mill_sjs0.6_2.12"
  def crossFullScalaJSVersion: T[Boolean] = false
  def artifactScalaJSVersion: T[String] = Task {
    if (crossFullScalaJSVersion()) scalaJSVersion()
    else scalaJSBinaryVersion()
  }

  override def platformSuffix: T[String] = s"_sjs${artifactScalaJSVersion()}"

  def jsEnvConfig: T[JsEnvConfig] = Task { JsEnvConfig.NodeJs() }

  def moduleKind: T[ModuleKind] = Task { ModuleKind.NoModule }

  def esFeatures: T[ESFeatures] = Task {
    if (scalaJSVersion().startsWith("0.")) ESFeatures.Defaults.withESVersion(ESVersion.ES5_1)
    else ESFeatures.Defaults
  }

  def moduleSplitStyle: T[ModuleSplitStyle] = Task { ModuleSplitStyle.FewestModules }

  def scalaJSOptimizer: T[Boolean] = Task { true }

  def scalaJSImportMap: T[Seq[ESModuleImportMapping]] = Task {
    Seq.empty[ESModuleImportMapping]
  }

  /** Whether to emit a source map. */
  def scalaJSSourceMap: T[Boolean] = Task { true }

  /**
   * Specifies whether to use the WebAssembly backend. Requires Scala.js >= 1.17.0.
   * When using this setting, the following properties must also hold:
   *
   *  - `moduleKind = ModuleKind.ESModule` (and ECMAScript 2022+ with Scala.js >= 1.22.0)
   *  - `moduleSplitStyle = ModuleSplitStyle.FewestModules`
   *
   *  @note
   *    The WebAssembly backend ignores `@JSExport` and `@JSExportAll` unless
   *    [[scalaJSExperimentalUseCustomDescriptors]] is enabled with Scala.js >= 1.23.0.
   *    [[api.ModuleKind.WasmModule]] enables the backend automatically, without
   *    this setting or an ECMAScript version requirement, and disables JavaScript interop.
   */
  def scalaJSUseWebAssembly: T[Boolean] = Task { scalaJSExperimentalUseWebAssembly() }

  /**
   * Enables WebAssembly JavaScript Promise Integration (JSPI) for `js.async`/`js.await`.
   *
   * Requires Scala.js >= 1.22.0 and either [[scalaJSUseWebAssembly]] or
   * [[api.ModuleKind.WasmModule]]. Note that `js.async`/`js.await` require JavaScript
   * interop (`ModuleKind.ESModule`); this setting has no effect in bare
   * [[api.ModuleKind.WasmModule]] builds where JavaScript interop is disabled.
   */
  def scalaJSUseWebAssemblyJSPI: T[Boolean] = Task { false }

  /**
   * Enables experimental WebAssembly Custom Descriptors. Disabled by default.
   *
   * Requires Scala.js >= 1.23.0 and either [[scalaJSUseWebAssembly]] or
   * [[api.ModuleKind.WasmModule]]. The host must support the Custom Descriptors
   * proposal. For ESModule output, this enables `@JSExport` and `@JSExportAll`.
   */
  def scalaJSExperimentalUseCustomDescriptors: T[Boolean] = Task { false }

  /** @deprecated Use [[scalaJSUseWebAssembly]] instead */
  @deprecated("Use scalaJSUseWebAssembly instead", "Mill 1.2.0")
  def scalaJSExperimentalUseWebAssembly: T[Boolean] = Task { false }

  /** Name patterns for output. */
  def scalaJSOutputPatterns: T[OutputPatterns] = Task { OutputPatterns.Defaults }

  /**
   * Apply Scala.js-specific minification of the produced .js files in fullLinkJS.
   *
   *  When enabled, the linker more aggressively reduces the size of the
   *  generated code, at the cost of readability and debuggability. It does
   *  not perform size optimizations that would negatively impact run-time
   *  performance.
   *
   *  The focus is on optimizations that general-purpose JavaScript minifiers
   *  cannot do on their own. For the best results, we expect the Scala.js
   *  minifier to be used in conjunction with a general-purpose JavaScript
   *  minifier.
   */
  def scalaJSMinify: T[Boolean] = Task { true }

  override def prepareOffline(all: Flag): Command[Seq[PathRef]] = {
    val tasks =
      if (all.value) Seq(scalaJSToolsClasspath)
      else Seq()
    Task.Command {
      (
        super.prepareOffline(all)() ++
          Task.sequence(tasks)().flatten
      ).distinct
    }
  }

  @internal
  override def bspBuildTargetData: Task[Option[(String, AnyRef)]] = Task.Anon {
    Some((
      ScalaBuildTarget.dataKind,
      ScalaBuildTarget(
        scalaOrganization = JvmWorkerUtil.scalaOrganization(scalaVersion()),
        scalaVersion = scalaVersion(),
        scalaBinaryVersion = scalaBinaryVersion(scalaVersion()),
        platform = ScalaPlatform.JS,
        jars = scalaCompilerClasspath().iterator.map(_.path.toURI.toString).toSeq,
        jvmBuildTarget = None
      )
    ))
  }

  override def zincAuxiliaryClassFileExtensions: T[Seq[String]] =
    super.zincAuxiliaryClassFileExtensions() :+ "sjsir"

}

object ScalaJSModule {

  /**
   * Adds `env` to the environment of `config`, for the JavaScript environments
   * that take one. Variables set in `config` take precedence.
   */
  private[scalajslib] def withEnv(config: JsEnvConfig, env: Map[String, String]): JsEnvConfig =
    if (env.isEmpty) config
    else config match {
      case c: JsEnvConfig.NodeJs => c.copy(env = env ++ c.env)
      case c: JsEnvConfig.JsDom => c.copy(env = env ++ c.env)
      case c: JsEnvConfig.ExoegoJsDomNodeJs => c.copy(env = env ++ c.env)
      case c: JsEnvConfig.Phantom => c.copy(env = env ++ c.env)
      case other => other
    }
}

trait TestScalaJSModule extends ScalaJSModule with TestModule {
  override def resources: T[Seq[PathRef]] = super[ScalaJSModule].resources

  /**
   * Adds the Scala.js test bridge as a dependency, so that it is resolved together with
   * the module's other dependencies. Resolved on its own, its transitive Scala 2.13
   * `scalajs-scalalib` would not be evicted by the newer one of Scala 3.8+, and its IR
   * would shadow the Scala 3 standard library's at link time.
   */
  override def mandatoryMvnDeps: T[Seq[Dep]] = Task {
    super.mandatoryMvnDeps() ++ Seq(
      mvn"${scalaJSOrganization()}::scalajs-test-bridge:${scalaJSVersion()}"
        .withDottyCompat(scalaVersion())
    )
  }

  /**
   * Extra classpath entries for linking the tests, appended after [[runClasspath]].
   * Empty by default: the Scala.js library and test bridge are part of
   * [[mandatoryMvnDeps]], and so of [[runClasspath]].
   *
   * @deprecated Use [[mvnDeps]] or [[runMvnDeps]] of the test module instead.
   */
  @deprecated("Use mvnDeps or runMvnDeps of the test module instead", "Mill after 1.3.0")
  def scalaJSTestDeps: T[Seq[PathRef]] = Task { Seq.empty[PathRef] }

  protected def testLinkTask: Task[Report] = Task.Anon {
    linkJs(
      worker = ScalaJSWorkerExternalModule.scalaJSWorker(),
      toolsClasspath = scalaJSToolsClasspath(),
      runClasspath = runClasspath() ++ scalaJSTestDeps(),
      mainClass = Result.Failure("No main class specified or found"),
      forceOutJs = false,
      testBridgeInit = true,
      isFullLinkJS = false,
      optimizer = scalaJSOptimizer(),
      sourceMap = scalaJSSourceMap(),
      moduleKind = moduleKind(),
      esFeatures = esFeatures(),
      moduleSplitStyle = moduleSplitStyle(),
      outputPatterns = scalaJSOutputPatterns(),
      minify = scalaJSMinify(),
      importMap = scalaJSImportMap(),
      experimentalUseWebAssembly = scalaJSUseWebAssembly(),
      useWebAssemblyJSPI = scalaJSUseWebAssemblyJSPI(),
      experimentalUseCustomDescriptors = scalaJSExperimentalUseCustomDescriptors()
    )
  }

  def fastLinkJSTest: T[Report] = Task(persistent = true) {
    testLinkTask()
  }

  override def testLocal(args: String*): Command[(msg: String, results: Seq[TestResult])] =
    Task.Command { testForked(args*)() }

  /** Test framework instance and clean-up method to run Scala.js tests */
  protected def testFrameworkInstance: Task[(close: () => Unit, framework: Framework)] = Task.Anon {
    ScalaJSWorkerExternalModule.scalaJSWorker().getFramework(
      scalaJSToolsClasspath(),
      ScalaJSModule.withEnv(jsEnvConfig(), if (propagateEnv()) Task.env else Map()),
      testFramework(),
      fastLinkJSTest()
    )
  }

  override protected def testTask(
      args: Task[Seq[String]],
      globSelectors: Task[Seq[String]]
  ): Task[(msg: String, results: Seq[TestResult])] = Task.Anon {

    val (close, framework) = testFrameworkInstance()

    val (doneMsg, results) = TestRunner.runTestFramework(
      _ => framework,
      runClasspath().map(_.path),
      Seq(compile().classes.path),
      args(),
      Task.testReporter,
      aheadOfTimeDiscoveredTestClassesIfNeeded(),
      cls => TestRunnerUtils.globFilter(globSelectors())(cls.getName)
    )
    val res = TestModule.handleResults(doneMsg, results, Task.ctx(), testReportXml())
    // Hack to try and let the Node.js subprocess finish streaming its stdout
    // to the JVM. Without this, the stdout can still be streaming when `close()`
    // is called, and some of the output is dropped onto the floor.
    Thread.sleep(100)
    close()
    res
  }

}

object TestScalaJSModule {

  /**
   * TestModule that uses Scala.js' JUnit 4 compatibility library to run tests
   */
  trait Junit4ScalaJs extends TestScalaJSModule {

    // Seems to be mandatory - the junit4 @Test annotations are no where to be found
    // in test class files
    override protected def discoverTestsWithZinc = true

    override def testFramework: T[String] = "com.novocode.junit.JUnitFramework"
    override def mandatoryMvnDeps: T[Seq[Dep]] = Task {
      super.mandatoryMvnDeps() ++
        Seq(
          mvn"${scalaJSOrganization()}::scalajs-junit-test-runtime:${scalaJSVersion()}"
            .withDottyCompat(scalaVersion())
        )
    }

    override def scalacPluginMvnDeps: T[Seq[Dep]] = Task {
      val extra =
        if (scalaVersion().startsWith("2."))
          Seq(mvn"${scalaJSOrganization()}:::scalajs-junit-test-plugin:${scalaJSVersion()}")
        else
          Nil
      super.scalacPluginMvnDeps() ++ extra
    }
  }

}
