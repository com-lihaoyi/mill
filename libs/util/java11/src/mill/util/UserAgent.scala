package mill.util

import mill.constants.EnvVars

import scala.util.{Success, Try}

/**
 * The `User-Agent` Mill sends with its HTTP requests.
 *
 * For example, Maven Central asks tools to do it.
 * https://central.sonatype.org/faq/429-tooling-provider/#identify-your-tool-in-the-user-agent
 *
 * You can override the user agent used by Mill with the environment variable [[EnvVars.MILL_USER_AGENT]].
 */
private[mill] object UserAgent {

  /** Mill's `User-Agent`, e.g. `Mill/1.4 (https://github.com/com-lihaoyi/mill)` */
  def mill: String =
    sys.props.get(EnvVars.MILL_USER_AGENT).map(_.trim).filter(_.nonEmpty)
      .getOrElse(s"Mill${versionSuffix(BuildInfo.millVersion)} (${BuildInfo.millProjectUrl})")

  /**
   * The `User-Agent` Mill sends: Mill's own one (see [[mill]]), followed by the client
   * that makes the requests on Mill's behalf if any (e.g. `Coursier/2.1` or `Aether`),
   * unless overridden as a whole with the `mill.http.agent` Java property.
   */
  def millWithExtra(extra: String*): String =
    // if overridden via env var, ignore the extra strings
    sys.props.get(EnvVars.MILL_USER_AGENT).map(_.trim).filter(_.nonEmpty)
      .getOrElse {
        (mill +: extra).mkString(" ")
      }

  /**
   * The `User-Agent` Mill sends to repositories when fetching metadata or artifacts through
   * coursier, e.g. `Mill/1.3 (https://github.com/com-lihaoyi/mill) Coursier/2.1`.
   */
  def millWithCoursier: String =
    millWithExtra(s"Coursier${UserAgent.versionSuffix(BuildInfo.coursierVersion)}")

  /**
   * The `User-Agent` of requests Maven Resolver makes on Mill's behalf, e.g.
   * `Mill/1.3 (https://github.com/com-lihaoyi/mill) Aether`, `Aether` being the agent
   * Maven Resolver sends by default.
   */
  def millWithAether: String =
    millWithExtra("Aether")

  /** `<major>.<minor>` for a version like `1.3.1`, or nothing if it can't be parsed */
  private def versionSuffix(version: String): String =
    Try(Version.parse(version)) match {
      case Success(v) => s"/${v.major}${v.minor.fold("")("." + _)}"
      case _ => ""
    }

}
