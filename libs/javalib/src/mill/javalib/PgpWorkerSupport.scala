package mill.javalib

import mill.*
import mill.javalib.api.PgpWorkerApi
import mill.util.Jvm

import java.util.ServiceLoader
import scala.annotation.nowarn

private[mill] trait PgpWorkerSupport extends CoursierModule with OfflineSupportModule {
  protected def pgpWorkerClasspath: T[Seq[PathRef]] = Task {
    defaultResolver().classpath(Seq(
      Dep.millProjectModule("mill-libs-javalib-pgp-worker")
    ))
  }

  private def pgpWorkerClassloader: Task.Worker[ClassLoader & AutoCloseable] = Task.Worker {
    val classPath = pgpWorkerClasspath().map(_.path)
    Jvm.createClassLoader(classPath = classPath, parent = getClass.getClassLoader)
  }

  @nowarn("msg=.*Workers should implement AutoCloseable.*")
  private[mill] def pgpWorker: Task.Worker[PgpWorkerApi] =
    Task.Worker {
      ServiceLoader.load(classOf[PgpWorkerApi], pgpWorkerClassloader())
        .findFirst().get()
    }
}
