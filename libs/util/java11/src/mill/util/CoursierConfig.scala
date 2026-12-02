package mill.util

import com.lihaoyi.unroll
import coursier.CoursierEnv
import coursier.cache.{CacheEnv, CachePolicy}
import coursier.core.Repository
import coursier.credentials.Credentials
import coursier.params.Mirror

import scala.util.{Success, Try}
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

  /** Java property that overrides the `User-Agent` Mill sends to repositories, as for coursier */
  private[mill] val userAgentProperty = "coursier.http.agent"

  /**
   * The `User-Agent` Mill sends to repositories when fetching metadata or artifacts:
   * Mill's own one (see [[userAgent]]), unless overridden with the `coursier.http.agent`
   * Java property, the way coursier lets its default agent be overridden.
   */
  private[mill] def defaultUserAgent(props: Map[String, String] = sys.props.toMap): String =
    props.getOrElse(
      userAgentProperty,
      userAgent(BuildInfo.millVersion, BuildInfo.coursierVersion)
    )

  /**
   * The `User-Agent` Mill sends with requests that don't go through coursier
   * (e.g. Maven Resolver, `requests`): Mill's own one without the coursier token
   * (see [[millUserAgent]]), unless overridden with the `coursier.http.agent` Java property,
   * so that a single override applies to every request Mill makes.
   */
  private[mill] def defaultMillUserAgent(props: Map[String, String] = sys.props.toMap): String =
    props.getOrElse(userAgentProperty, millUserAgent(BuildInfo.millVersion))

  /**
   * A Mill-specific `User-Agent`, as Maven Central asks tools to send, e.g.
   * `Mill/1.3 (https://github.com/com-lihaoyi/mill) Coursier/2.1`
   */
  private[mill] def userAgent(millVersion: String, coursierVersion: String): String =
    s"${millUserAgent(millVersion)} Coursier${versionSuffix(coursierVersion)}"

  /**
   * A Mill-specific `User-Agent` for requests that don't go through coursier, e.g.
   * `Mill/1.3 (https://github.com/com-lihaoyi/mill)`, i.e. [[userAgent]] without the
   * `Coursier/<version>` token.
   */
  private[mill] def millUserAgent(millVersion: String): String =
    s"Mill${versionSuffix(millVersion)} (${BuildInfo.millProjectUrl})"

  private def versionSuffix(version: String): String =
    Try(Version.parse(version)) match {
      case Success(v) => s"/${v.major}${v.minor.fold("")("." + _)}"
      case _ => ""
    }
}
