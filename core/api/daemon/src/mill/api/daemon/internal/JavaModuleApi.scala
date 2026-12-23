package mill.api.daemon.internal

import mill.api.daemon.internal.bsp.BspJavaModuleApi
import mill.api.daemon.internal.eclipse.GenEclipseInternalApi
import mill.api.daemon.internal.idea.{GenIdeaInternalApi, GenIdeaModuleApi}
import mill.api.daemon.internal.{EvaluatorApi, ModuleApi, TaskApi, UnresolvedPathApi}

trait JavaModuleApi extends JavaModuleDepsApi with JavaModuleBspCompileApi {

  override def moduleDepsChecked: Seq[JavaModuleApi] = Nil

  override def recursiveModuleDeps: Seq[JavaModuleApi]

  override def compileModuleDepsChecked: Seq[JavaModuleApi]

  override def transitiveModuleCompileModuleDeps: Seq[JavaModuleApi]

  def javacOptions: TaskApi[Seq[String]]

  def mandatoryJavacOptions: TaskApi[Seq[String]]

  /**
   * Internal access to some BSP helper tasks
   */
  @deprecated("Use adaptTo[BspJavaModuleApi] instead", "Mill after 1.4.1")
  private[mill] def bspJavaModule: () => BspJavaModuleApi = () => adaptTo[BspJavaModuleApi].get

  /**
   * Internal access to some GenIdea helper tasks
   */
  @deprecated("Use adaptTo[GenIdeaInternalApi] instead", "Mill after 1.4.1")
  private[mill] def genIdeaInternal: () => GenIdeaInternalApi =
    () => adaptTo[GenIdeaInternalApi].get

  /**
   *  Internal access to some GenEclipse helper tasks. These are used when constructing the necessary information to
   *  create a resolved module. This in turn will be used later for creating the actual Eclipse JDT project files!
   */
  @deprecated("Use adaptTo[GenEclipseInternalApi] instead", "Mill after 1.4.1")
  private[mill] def genEclipseInternal: () => GenEclipseInternalApi =
    () => adaptTo[GenEclipseInternalApi].get

}

object JavaModuleApi

trait JavaModuleBspCompileApi extends ModuleApi {

  // BSP Tasks that sometimes need to be customized

  private[mill] def bspBuildTargetCompile(
      needsToMergeResourcesIntoCompileDest: Boolean
  ): TaskApi[java.nio.file.Path]

  private[mill] def bspCompileClassesPath(needsToMergeResourcesIntoCompileDest: Boolean)
      : TaskApi[UnresolvedPathApi[?]]

  private[mill] def bspCompileClasspath(
      needsToMergeResourcesIntoCompileDest: Boolean
  ): TaskApi[EvaluatorApi => Seq[String]]

}

trait JavaModuleDepsApi extends ModuleApi with GenIdeaModuleApi {

  def moduleDepsChecked: Seq[JavaModuleDepsApi]

  def recursiveModuleDeps: Seq[JavaModuleDepsApi]

  def compileModuleDepsChecked: Seq[JavaModuleDepsApi]

  def transitiveModuleCompileModuleDeps: Seq[JavaModuleDepsApi]

}
