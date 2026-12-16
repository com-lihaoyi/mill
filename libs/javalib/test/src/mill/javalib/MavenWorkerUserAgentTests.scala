package mill.javalib

import com.sun.net.httpserver.HttpServer
import mill.api.Discover
import mill.javalib.MavenWorkerSupport.RemoteM2Publisher
import mill.javalib.publish.Artifact
import mill.testkit.{TestRootModule, UnitTester}
import mill.util.TokenReaders.*
import utest.*

import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentLinkedQueue
import scala.jdk.CollectionConverters.*

/**
 * Checks that the Maven Resolver-based worker that publishes to Maven repositories
 * (e.g. Sonatype Central snapshots) identifies as Mill, followed by `Aether`
 */
object MavenWorkerUserAgentTests extends TestSuite {

  object MavenWorkerTest extends TestRootModule {
    object pub extends JavaModule with MavenWorkerSupport
    lazy val millDiscover = Discover[this.type]
  }

  def tests: Tests = Tests {
    test("publishToRemoteSendsMillUserAgent") {
      // (method, user agent) of every request the worker makes
      val requests = ConcurrentLinkedQueue[(String, String)]()
      val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
      server.createContext(
        "/",
        exchange => {
          requests.add(
            (exchange.getRequestMethod, exchange.getRequestHeaders.getFirst("User-Agent"))
          )
          exchange.getRequestBody.readAllBytes()
          val status = if (exchange.getRequestMethod == "PUT") 201 else 404
          exchange.sendResponseHeaders(status, -1)
          exchange.close()
        }
      )
      server.start()
      try {
        UnitTester(MavenWorkerTest, null).scoped { eval =>
          val Right(result) = eval(MavenWorkerTest.pub.mavenWorker).runtimeChecked
          val worker = result.value

          val dir = os.temp.dir()
          val pom = dir / "foo-0.1.0.pom"
          os.write(pom, "<project/>")
          worker.publishToRemote(
            uri = s"http://localhost:${server.getAddress.getPort}/repo",
            workspace = dir / "workspace",
            username = "user",
            password = "password",
            artifacts = Seq(
              RemoteM2Publisher.M2Artifact.POM(pom, Artifact("com.example", "foo", "0.1.0"))
            )
          )
        }
      } finally server.stop(0)

      val recorded = requests.asScala.toSeq
      assert(recorded.exists(_._1 == "PUT"))
      val agents = recorded.map(_._2).distinct
      assert(agents == Seq(mill.util.UserAgent.millWithAether))
      assert(agents.forall(agent => agent.startsWith("Mill") && agent.endsWith(" Aether")))
    }
  }
}
