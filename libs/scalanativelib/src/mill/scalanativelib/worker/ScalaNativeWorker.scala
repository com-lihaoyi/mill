package mill.scalanativelib.worker

import mill.api.Discover
import mill.{Task, Worker}
import mill.scalanativelib.worker.api.ScalaNativeWorkerApi
import mill.util.ClassLoaderCachedFactory

import java.util.ServiceLoader

private[scalanativelib] class ScalaNativeWorker(jobs: Int)
    extends ClassLoaderCachedFactory[ScalaNativeWorkerApi](jobs) {
  override def getValue(cl: ClassLoader) = {
    ServiceLoader.load(classOf[ScalaNativeWorkerApi], cl)
      .findFirst().get()
  }
}

private[scalanativelib] object ScalaNativeWorkerExternalModule extends mill.api.ExternalModule {
  def scalaNativeWorker: Worker[ScalaNativeWorker] =
    Task.Worker { ScalaNativeWorker(Task.ctx().jobs) }
  lazy val millDiscover = Discover[this.type]
}
