package mill.androidlib.bsp

import java.nio.file.Path

import mill.Task
import mill.api.daemon.internal.internal
import mill.api.{ModuleCtx, experimental}
import mill.androidlib.AndroidModule
import mill.javalib.bsp.BspModule
import mill.api.JsonFormatters.given

@experimental
trait BspAndroidModule extends mill.javalib.bsp.BspJavaModule {

  def javaModuleRef: mill.api.ModuleRef[AndroidModule & BspModule]

  /** Reports AAR sources next to their copied jars, where clients can pair them. */
  override def bspBuildTargetDependencySources
      : Task.Simple[(
          resolvedDepsSources: Seq[Path],
          unmanagedClasspath: Seq[Path]
      )] = Task {
    val deps = super.bspBuildTargetDependencySources()
    val aarSources = javaModuleRef().androidAarIdeLibraries().flatMap(_.sources).map(_.path.toNIO)
    val aarSourceNames = aarSources.map(_.getFileName).toSet
    (
      resolvedDepsSources =
        deps.resolvedDepsSources.filterNot(p => aarSourceNames(p.getFileName)) ++ aarSources,
      unmanagedClasspath = deps.unmanagedClasspath
    )
  }
}

object BspAndroidModule {
  trait Wrap(jm0: AndroidModule & BspModule) extends mill.api.Module {
    override def moduleCtx: ModuleCtx = jm0.moduleCtx
    override protected[mill] implicit def moduleNestedCtx: ModuleCtx.Nested = jm0.moduleNestedCtx
    @internal
    object internalBspJavaModule extends BspAndroidModule {
      private[mill] def isScript = jm0.isScript
      def javaModuleRef = mill.api.ModuleRef(jm0)
    }
  }

}
