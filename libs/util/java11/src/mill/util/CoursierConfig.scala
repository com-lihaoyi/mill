package mill.util

import com.lihaoyi.unroll
import coursier.CoursierEnv
import coursier.cache.{CacheEnv, CachePolicy}
import coursier.core.Repository
import coursier.credentials.Credentials
import coursier.params.Mirror

import scala.concurrent.duration.Duration

final case class CoursierConfig(
    repositories: Seq[Repository],
    confFiles: Seq[os.Path],
    mirrors: Seq[Mirror],
    cacheLocation: String,
    archiveCacheLocation: String,
    credentials: Seq[Credentials],
    ttl: Option[Duration],
    cachePolicies: Seq[CachePolicy],
    @unroll
    userAgent: Option[String] = None
)

object CoursierConfig {
  // as much as possible, prefer using CoursierConfigModule.coursierConfig(),
  // that reads up-to-date values from the environment and from Java properties
  @scala.annotation.static
  private[mill] def default(): CoursierConfig = {
    val envRepos = CoursierEnv.defaultRepositories(
      CoursierEnv.repositories.read(),
      CoursierEnv.scalaCliConfig.read()
    )
    CoursierConfig(
      repositories = Jvm.reposFromStrings(mill.api.BuildCtx.millRepositories).get ++ envRepos,
      confFiles = CacheEnv.defaultConfFiles(CacheEnv.scalaCliConfig.read())
        .map(os.Path(_)),
      mirrors = CoursierEnv.defaultMirrors(
        CoursierEnv.mirrors.read(),
        CoursierEnv.mirrorsExtra.read(),
        CoursierEnv.scalaCliConfig.read(),
        CoursierEnv.configDir.read()
      ),
      cacheLocation = CacheEnv.defaultCacheLocation(CacheEnv.cache.read()).toString,
      archiveCacheLocation =
        CacheEnv.defaultArchiveCacheLocation(CacheEnv.archiveCache.read()).toString,
      credentials = CacheEnv.defaultCredentials(
        CacheEnv.credentials.read(),
        CacheEnv.scalaCliConfig.read(),
        CacheEnv.configDir.read()
      ),
      ttl = CacheEnv.defaultTtl(
        CacheEnv.ttl.read()
      ),
      cachePolicies = CacheEnv.defaultCachePolicies(
        CacheEnv.cachePolicy.read()
      ),
      userAgent = Some(defaultUserAgent())
    )
  }

  /**
   * Java property that replaces the `Coursier/<version>` token of the `User-Agent`
   * Mill sends to repositories, the way it replaces coursier's own default agent
   */
  private[mill] val userAgentProperty = "coursier.http.agent"

  /**
   * The `User-Agent` Mill sends to repositories when fetching metadata or artifacts through
   * coursier, e.g. `Mill/1.3 (https://github.com/com-lihaoyi/mill) Coursier/2.1`.
   *
   * The `coursier.http.agent` Java property replaces the `Coursier/<version>` token,
   * and the `mill.http.agent` one the whole `User-Agent` (see [[UserAgent]]).
   */
  private[mill] def defaultUserAgent(props: Map[String, String] = sys.props.toMap): String =
    UserAgent(
      client = Some(props.getOrElse(userAgentProperty, coursierToken(BuildInfo.coursierVersion))),
      props = props
    )

  /**
   * A Mill-specific `User-Agent`, as Maven Central asks tools to send, e.g.
   * `Mill/1.3 (https://github.com/com-lihaoyi/mill) Coursier/2.1`
   */
  private[mill] def userAgent(millVersion: String, coursierVersion: String): String =
    s"${UserAgent.mill(millVersion)} ${coursierToken(coursierVersion)}"

  private def coursierToken(coursierVersion: String): String =
    s"Coursier${UserAgent.versionSuffix(coursierVersion)}"
}
