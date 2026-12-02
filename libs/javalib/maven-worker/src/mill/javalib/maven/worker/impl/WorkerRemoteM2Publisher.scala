package mill.javalib.maven.worker.impl

import mill.javalib.MavenWorkerSupport.RemoteM2Publisher
import org.eclipse.aether.{
  ConfigurationProperties,
  DefaultRepositorySystemSession,
  RepositorySystem
}
import org.eclipse.aether.artifact.{DefaultArtifact, Artifact as M2Artifact}
import org.eclipse.aether.deployment.{DeployRequest, DeployResult}
import org.eclipse.aether.repository.{LocalRepository, RemoteRepository}
import org.eclipse.aether.supplier.RepositorySystemSupplier
import org.eclipse.aether.util.repository.AuthenticationBuilder

import scala.annotation.nowarn
import scala.util.Using

object WorkerRemoteM2Publisher {

  /**
   * Publishes artifacts to a Maven API compatible repositories.
   *
   * Maven API compatible means it's a HTTP server that accepts PUT requests with certain headers to store files.
   * We use Eclipse Aether to deal with that.
   */
  def publish(
      uri: String,
      workspace: os.Path,
      username: String,
      password: String,
      artifacts: IterableOnce[M2Artifact]
  ): DeployResult = {
    setupPublishAndRun(workspace, artifacts) { (system, session, deployRequest) =>
      val authentication =
        AuthenticationBuilder().addUsername(username).addPassword(password).build()
      val remoteRepository = RemoteRepository.Builder("central-snapshots", "default", uri)
        .setAuthentication(authentication).build()
      deployRequest.setRepository(remoteRepository)

      system.deploy(session, deployRequest)
    }
  }

  /**
   * Publishes artifacts to a local directory.
   */
  def publishLocal(
      publishTo: os.Path,
      workspace: os.Path,
      artifacts: IterableOnce[M2Artifact]
  ): DeployResult = {
    setupPublishAndRun(workspace, artifacts) { (system, session, deployRequest) =>
      val remoteRepository =
        RemoteRepository.Builder("local", "default", s"file://$publishTo").build()
      deployRequest.setRepository(remoteRepository)

      system.deploy(session, deployRequest)
    }
  }

  /**
   * Sets up a session and a deploy request and runs the given function.
   */
  def setupPublishAndRun[A](
      workspace: os.Path,
      artifacts: IterableOnce[M2Artifact]
  )(run: (RepositorySystem, DefaultRepositorySystemSession, DeployRequest) => A): A = {
    Using.Manager { use =>
      val system = use(RepositorySystemSupplier().get())
      @nowarn(
        "msg=deprecated"
      ) // The suggested `system.createSessionBuilder` throws classload errors for some reason
      val session = DefaultRepositorySystemSession()
      val localRepository = LocalRepository(workspace.toNIO)
      val localRepositoryManager = system.newLocalRepositoryManager(session, localRepository)
      session.setLocalRepositoryManager(localRepositoryManager)
      configureUserAgent(session)

      val deployRequest = DeployRequest()
      artifacts.iterator.foreach(deployRequest.addArtifact)

      run(system, session, deployRequest)
    }.get
  }

  /**
   * Makes Maven Resolver identify as Mill rather than as `Aether`, as Sonatype asks tools to:
   * https://central.sonatype.org/faq/429-tooling-provider/
   */
  private[worker] def configureUserAgent(session: DefaultRepositorySystemSession): Unit = {
    val userAgent = mill.util.CoursierConfig.defaultMillUserAgent()
    // The HTTP transport reads this key since Maven Resolver 2.0 ...
    session.setConfigProperty(ConfigurationProperties.USER_AGENT, userAgent)
    // ... and the one below before, so set both, in case an older transport gets used
    session.setConfigProperty(legacyUserAgentProperty, userAgent)
  }

  /** The user agent key of Maven Resolver 1.x, `ConfigurationProperties.USER_AGENT` back then */
  private[worker] val legacyUserAgentProperty = "aether.connector.userAgent"

  def asM2Artifact(artifact: RemoteM2Publisher.M2Artifact): DefaultArtifact =
    artifact match {
      case RemoteM2Publisher.M2Artifact.POM(pom, artifact) =>
        DefaultArtifact(artifact.group, artifact.id, null, "pom", artifact.version, null, pom.toIO)

      case RemoteM2Publisher.M2Artifact.Default(info, artifact) =>
        DefaultArtifact(
          artifact.group,
          artifact.id,
          info.classifier.orNull,
          info.ext,
          artifact.version,
          null,
          info.file.path.toIO
        )
    }
}
