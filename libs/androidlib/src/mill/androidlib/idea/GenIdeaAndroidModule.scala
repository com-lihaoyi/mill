package mill.androidlib.idea

import mill.androidlib.AndroidModule
import mill.api.daemon.experimental
import mill.api.daemon.internal.internal
import mill.api.{ModuleCtx, Task, PathRef}

@experimental
trait GenIdeaAndroidModule extends mill.javalib.idea.GenIdeaModule {

  def javaModuleRef: mill.api.ModuleRef[AndroidModule]

  override private[mill] def extDependencies = Task {
    // TODO: point the .idea libraries at the archive cache classes.jar and coursier's sources jars,
    // instead of using the androidAarIdeLibraries copies
    super.extDependencies().filter(_.path.ext != "aar")
      ++ javaModuleRef().androidAarIdeLibraries().map(_.jar)
  }

  /** Reuses the sources resolution of [[AndroidModule.bspMvnDependencySources]]. */
  override private[mill] def externalSources = Task {
    javaModuleRef().bspMvnDependencySources()
  }

  /**
   * Generated R.java sources are not passed to [[AndroidModule.generatedSources]],
   * but they should still be passed down to the IDE for correct source navigation.
   */
  override private[mill] def moduleGeneratedSources = Task {
    val superSources = super.moduleGeneratedSources()
    val rSourcesDirs =
      Seq(javaModuleRef().androidLinkedResources().generatedSourcesDir)

    superSources ++ rSourcesDirs
  }

}

@internal
object GenIdeaAndroidModule {
  trait Wrap(javaModule0: AndroidModule) extends mill.api.Module {
    override def moduleCtx: ModuleCtx = javaModule0.moduleCtx

    @internal
    object internalGenIdea extends GenIdeaAndroidModule {
      def javaModuleRef = mill.api.ModuleRef(javaModule0)
    }
  }
}
