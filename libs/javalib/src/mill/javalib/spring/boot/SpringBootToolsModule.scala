package mill.javalib.spring.boot

import mainargs.Flag
import mill.*
import mill.api.{Discover, ExternalModule}
import mill.javalib.{CoursierModule, Dep, DepSyntax, OfflineSupportModule}
import mill.javalib.api.Versions
import mill.javalib.spring.boot.worker.SpringBootTools

import java.util.ServiceLoader

trait SpringBootToolsModule extends CoursierModule, OfflineSupportModule {

  /**
   * The Spring-Boot tools version to use.
   * Defaults to the version which was used at built-time of this Mill release.
   * Versions since `3.x` require at least Java 17.
   */
  def springBootToolsVersion: T[String] = Task {
    Versions.springBuildToolsVersion
  }

  def springBootToolsDeps: T[Seq[Dep]] = Seq(
    mvn"org.springframework.boot:spring-boot-loader-tools:${springBootToolsVersion()}"
  )

  private def fullWorkerDeps: T[Seq[Dep]] = Task {
    springBootToolsDeps() ++ Seq(
      mvn"${Versions.millSpringBootWorkerDep}:${Versions.millVersion}"
    )
  }

  def springBootToolsClasspath: T[Seq[PathRef]] = Task {
    defaultResolver().classpath(fullWorkerDeps())
  }

  def springBootToolsClassLoader: Worker[ClassLoader & AutoCloseable] = Task.Worker {
    mill.util.Jvm.createClassLoader(
      springBootToolsClasspath().map(_.path),
      getClass().getClassLoader()
    )
  }

  def springBootToolsWorker: Worker[SpringBootTools] = Task.Worker {
    ServiceLoader.load(classOf[SpringBootTools], springBootToolsClassLoader())
      .findFirst().get()
  }

  override def prepareOffline(all: Flag): Task.Command[Seq[PathRef]] = Task.Command {
    (super.prepareOffline(all)() ++ springBootToolsClasspath()).distinct
  }

}

object SpringBootToolsModule extends ExternalModule with SpringBootToolsModule {
  lazy val millDiscover = Discover[this.type]
}
