package mill.api.daemon.internal

import mill.api.daemon.internal.TaskApi

trait MillBuildRootModuleApi {

  def bspScriptOptions: TaskApi[BspScriptOptions]

}

object MillBuildRootModuleApi {
  val defaultBspScriptIgnore: Seq[String] = Seq(
    "**/src/",
    "**/src-*/",
    "**/resources/",
    "**/out/",
    "**/.bsp/mill-bsp-out/",
    "**/target/"
  )

  def bspScriptOptions(evaluators: Seq[EvaluatorApi]): BspScriptOptions = {
    val finalResult = evaluators.iterator
      .flatMap { ev =>
        val bspScriptIgnoreTasks: Seq[TaskApi[BspScriptOptions]] =
          Seq(ev.rootModule).collect { case m: MillBuildRootModuleApi => m.bspScriptOptions }
        if (bspScriptIgnoreTasks.nonEmpty) {
          ev.executeApi(bspScriptIgnoreTasks)
            .values
            .get
            .headOption
        } else None
      }
      .nextOption()
      .getOrElse(BspScriptOptions(true, defaultBspScriptIgnore))
    finalResult
  }
}
