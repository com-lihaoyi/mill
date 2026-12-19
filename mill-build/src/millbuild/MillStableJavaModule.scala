package millbuild

import com.github.lolgab.mill.mima.*
import mill.*

/** Publishable module which contains strictly handled API. */
trait MillStableJavaModule extends MillPublishJavaModule with Mima {

  override def mimaBinaryIssueFilters: T[Seq[ProblemFilter]] = Seq(
    // never called directly, so doesn't matter if it exists or not
    ProblemFilter.exclude[Problem]("*<clinit>"),
    // private class
    ProblemFilter.exclude[Problem]("mill.javalib.RunModule#RunnerImpl*"),
    // forgot to mark this class experimental
    ProblemFilter.exclude[MissingClassProblem]("mill.kotlinlib.ksp.GeneratedKSPSources"),
    ProblemFilter.exclude[MissingClassProblem]("mill.kotlinlib.ksp.GeneratedKSPSources$"),
    // private class
    ProblemFilter.exclude[Problem]("mill.api.internal.Resolved*"),
    ProblemFilter.exclude[Problem]("mill.api.Cached*"),
    ProblemFilter.exclude[Problem]("mill.api.SimpleTaskTokenReader*"),
    ProblemFilter.exclude[Problem]("mill.util.RequestId*"),
    ProblemFilter.exclude[Problem]("mill.util.Timed*"),
    ProblemFilter.exclude[Problem]("mill.javalib.bsp.BspRunModule*"),
    // internal stuff
    ProblemFilter.exclude[Problem]("mill.javalib.api.internal.*"),
    ProblemFilter.exclude[Problem]("mill.javalib.internal.*"),
    ProblemFilter.exclude[Problem]("mill.api.daemon.internal.MillScalaParser.*"),
    // experimental stuff
    ProblemFilter.exclude[ReversedMissingMethodProblem](
      "mill.javalib.spring.boot.SpringBootToolsModule.*"
    ),
    // Replaced static-forwarder (to the same method in companion objects) by non-static method
    // This is a real breakage, but probably one that won't hurt any Mill user
    ProblemFilter.exclude[StaticVirtualMemberProblem]("mill.javalib.AssemblyModule.prepareOffline"),
    ProblemFilter.exclude[ReversedMissingMethodProblem](
      "mill.javalib.AssemblyModule.mill$javalib$AssemblyModule$$super$prepareOffline"
    ),
    // This API was broken because we leaked internal dependencies
    // see https://github.com/com-lihaoyi/mill/issues/6251
    ProblemFilter.exclude[IncompatibleMethTypeProblem](
      "mill.javalib.SonatypeCentralPublisher.this"
    ),
    ProblemFilter.exclude[IncompatibleMethTypeProblem](
      "mill.javalib.SonatypeCentralPublisher.publish"
    ),
    ProblemFilter.exclude[IncompatibleMethTypeProblem](
      "mill.javalib.SonatypeCentralPublisher.publishAll"
    ),
    ProblemFilter.exclude[IncompatibleMethTypeProblem](
      "mill.javalib.SonatypeCentralPublisher.publishAllByMap"
    ),
    // private method
    ProblemFilter.exclude[Problem](
      "mill.api.daemon.internal.ExecutionResultsApi.formatFailing"
    ),
    // Real breakage, but hopefully, it's not used by external plugins
    // See https://github.com/com-lihaoyi/mill/pull/5747#issuecomment-3641324806 and following discussion
    ProblemFilter.exclude[ReversedMissingMethodProblem](
      "mill.javalib.TestModule#Junit5.mill$javalib$TestModule$Junit5$$super$bomMvnDeps"
    ),

    // Seems like a false positive, since it will always get mixed into `RootModule0` which
    // provides the implementations
    ProblemFilter.exclude[InheritedNewAbstractMethodProblem]("mill.util.MainModule.moduleCtx"),
    ProblemFilter.exclude[InheritedNewAbstractMethodProblem](
      "mill.util.MainModule.moduleLinearized"
    ),
    ProblemFilter.exclude[InheritedNewAbstractMethodProblem](
      "mill.util.MainModule.mill$api$Module$_setter_$moduleLinearized_="
    ),
    // Moved to the upstream mill-constants artifact, but should still be on classpath so it's OK
    ProblemFilter.exclude[MissingClassProblem](
      "mill.api.daemon.MillException"
    ),
    // Private class
    ProblemFilter.exclude[MissingClassProblem](
      "mill.javalib.SonatypeCentralPublisher$PreparedArtifacts*"
    ),
    // private macro helpers, not part of public API
    ProblemFilter.exclude[DirectMissingMethodProblem]("mill.api.Task#Macros*"),
    // internal APIs, used in `.mill`/`.mill.yaml` generated code but not intended for plugins
    ProblemFilter.exclude[Problem]("mill.api.internal.SubfolderModule*"),
    ProblemFilter.exclude[Problem]("mill.api.internal.BuildFileCls*"),
    ProblemFilter.exclude[Problem]("mill.util.internal.DummyBuildFile*"),
    ProblemFilter.exclude[Problem]("mill.util.internal.DummyMiscInfo*"),
    ProblemFilter.exclude[Problem]("mill.api.internal.RootModule$Info*"),
    ProblemFilter.exclude[Problem]("mill.api.internal.RootModule#Info*"),
    ProblemFilter.exclude[Problem]("mill.api.daemon.internal.bsp.BspServerHandle.*"),
    // `BuildFileApi` is `mill.api.daemon.internal` (not part of the
    // user-facing API). Concurrency support replaced the mutable
    // `evalWatchedValues` buffer with an isolated-buffer scope helper
    // (`withEvalWatchedValues`); both old and new methods are internal.
    ProblemFilter.exclude[Problem]("mill.api.daemon.internal.BuildFileApi.*"),
    ProblemFilter.exclude[Problem]("mill.api.daemon.internal.BuildFileApi#Bootstrap.*"),
    // Incorrect return type, no choice but to change the signature
    ProblemFilter.exclude[Problem]("mill.kotlinlib.KotlinModule.kotlinUseEmbeddableCompiler"),
    ProblemFilter.exclude[Problem](
      "mill.kotlinlib.KotlinModule#KotlinTests0.kotlinUseEmbeddableCompiler"
    ),
    ProblemFilter.exclude[Problem](
      "mill.kotlinlib.KotlinModule#KotlinTests.kotlinUseEmbeddableCompiler"
    ),
    // new method with default impl
    ProblemFilter.exclude[ReversedMissingMethodProblem](
      "mill.kotlinlib.KotlinModule#KotlinTests.mill$kotlinlib$KotlinModule$KotlinTests$$super$kotlinFriendModules"
    ),
    ProblemFilter.exclude[ReversedMissingMethodProblem](
      "mill.kotlinlib.KotlinModule#KotlinTests0.mill$kotlinlib$KotlinModule$KotlinTests0$$super$kotlinFriendModules"
    ),
    // new override calling super, with default impl: adds the Scala.js test bridge to the dependencies
    ProblemFilter.exclude[ReversedMissingMethodProblem](
      "mill.scalajslib.TestScalaJSModule.mill$scalajslib$TestScalaJSModule$$super$mandatoryMvnDeps"
    ),
    // those three were `private[mill]` and not supposed to be used
    ProblemFilter.exclude[DirectMissingMethodProblem]("mill.util.CoursierConfig.userAgentProperty"),
    ProblemFilter.exclude[DirectMissingMethodProblem]("mill.util.CoursierConfig.defaultUserAgent"),
    ProblemFilter.exclude[DirectMissingMethodProblem](
      "mill.util.CoursierConfig.defaultUserAgent$default$1"
    ),
    // internal APIs
    ProblemFilter.exclude[Problem]("mill.api.daemon.internal.eclipse.*"),
    // internal APIs
    ProblemFilter.exclude[Problem]("mill.api.daemon.internal.idea.*"),
    // Added method with default-impl, assumed almost safe, since final module objects will be compiled against the new version.
    ProblemFilter.exclude[ReversedMissingMethodProblem](
      "mill.javalib.JavaModule.mill$javalib$JavaModule$$super$adaptTo"
    ),
    ProblemFilter.exclude[ReversedMissingMethodProblem](
      "mill.javalib.RunModule.mill$javalib$RunModule$$super$adaptTo"
    )
  )

  def mimaPreviousVersions: T[Seq[String]] = Settings.mimaBaseVersions

  def mimaExcludeAnnotations = Seq("mill.api.daemon.experimental", "mill.api.experimental")
}
