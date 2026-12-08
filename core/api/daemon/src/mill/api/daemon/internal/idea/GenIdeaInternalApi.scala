package mill.api.daemon.internal.idea

import mill.api.daemon.internal.TaskApi
import mill.api.daemon.internal.ModuleApi

import java.nio.file.Path

trait GenIdeaInternalApi extends ModuleApi {

  private[mill] def genIdeaResolvedModule(
      ideaConfigVersion: Int,
      segments: mill.api.daemon.Segments
  ): TaskApi[ResolvedModule]

  private[mill] def ideaCompileOutput: TaskApi[Path]

}
