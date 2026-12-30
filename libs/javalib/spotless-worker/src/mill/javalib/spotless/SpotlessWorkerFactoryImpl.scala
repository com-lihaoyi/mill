package mill.javalib.spotless

import mill.api.TaskCtx
import mill.javalib.CoursierModule

class SpotlessWorkerFactoryImpl extends SpotlessWorkerFactory {
  def make(
            moduleDir: os.Path,
            globalExcludes: Seq[String],
            formats: Seq[Format],
            resolver: CoursierModule.Resolver,
            ctx: TaskCtx
  ): SpotlessWorker = new SpotlessWorkerImpl(
    Cleaners(moduleDir, globalExcludes, formats, toProvisioner(resolver)(using ctx)),
    GitRatchet(moduleDir)
  )
}
