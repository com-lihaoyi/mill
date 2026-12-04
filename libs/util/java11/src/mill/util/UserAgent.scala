package mill.util

import scala.util.{Success, Try}

/**
 * The `User-Agent` Mill sends with its HTTP requests, as Maven Central asks tools to:
 * https://central.sonatype.org/faq/429-tooling-provider/#identify-your-tool-in-the-user-agent
 */
private[mill] object UserAgent {

  /** Java property that replaces the whole `User-Agent` of every request Mill makes */
  val property = "mill.http.agent"

  /**
   * The `User-Agent` Mill sends: Mill's own one (see [[mill]]), followed by the client
   * that makes the requests on Mill's behalf if any (e.g. `Coursier/2.1` or `Aether`),
   * unless overridden as a whole with the `mill.http.agent` Java property.
   */
  def apply(client: Option[String] = None, props: Map[String, String] = sys.props.toMap): String =
    props.getOrElse(property, (mill(BuildInfo.millVersion) +: client.toSeq).mkString(" "))

  /**
   * The `User-Agent` of requests Maven Resolver makes on Mill's behalf, e.g.
   * `Mill/1.3 (https://github.com/com-lihaoyi/mill) Aether`, `Aether` being the agent
   * Maven Resolver sends by default.
   */
  def aether(props: Map[String, String] = sys.props.toMap): String =
    apply(client = Some("Aether"), props = props)

  /** Mill's own part of the `User-Agent`, e.g. `Mill/1.3 (https://github.com/com-lihaoyi/mill)` */
  def mill(millVersion: String): String =
    s"Mill${versionSuffix(millVersion)} (${BuildInfo.millProjectUrl})"

  /** `/<major>.<minor>` for a version like `1.3.1`, or nothing if it can't be parsed */
  def versionSuffix(version: String): String =
    Try(Version.parse(version)) match {
      case Success(v) => s"/${v.major}${v.minor.fold("")("." + _)}"
      case _ => ""
    }
}
