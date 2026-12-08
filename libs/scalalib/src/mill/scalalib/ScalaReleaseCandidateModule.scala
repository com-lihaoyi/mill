package mill.scalalib

import mill.*
import mill.api.Result
import mill.util.{Jvm, Version}

/**
 * Mix this trait into a [[ScalaModule]] to build it with a Scala 3 release candidate version.
 *
 * It sets [[scalaVersion]] to the newest Scala 3 release candidate (e.g. `3.8.0-RC3`)
 * found in [[repositories]], optionally restricted to the versions matching
 * [[scalaReleaseCandidateVersionPrefix]]. The newest release candidate is picked even
 * when a newer stable Scala version exists.
 *
 * This is meant for testing your project against upcoming Scala releases, e.g. in a
 * dedicated CI job, not for building artifacts you publish or deploy.
 */
trait ScalaReleaseCandidateModule extends ScalaModule {

  /**
   * Restricts the release candidate versions [[scalaReleaseCandidateVersion]] picks from
   * to the ones starting with this prefix, e.g. `"3.8"` or `"3.3"` (for the LTS line).
   * The prefix is matched on whole version segments, so `"3.1"` doesn't match `3.10.x`
   * release candidates. Empty by default, meaning the newest release candidate overall
   * is picked.
   */
  def scalaReleaseCandidateVersionPrefix: T[String] = Task { "" }

  /**
   * All the Scala 3 release candidate versions available in [[repositories]].
   *
   * This is re-checked on every run, but the repository metadata listing the
   * versions is cached by coursier (see `COURSIER_TTL`, 24 hours by default),
   * and only the cached metadata is used when running with `--offline`.
   */
  def scalaReleaseCandidateVersions: T[Seq[String]] = Task.Uncached {
    val result = Jvm.versions(
      repositories = repositoriesTask(),
      module = coursier.Module(
        coursier.Organization("org.scala-lang"),
        coursier.ModuleName("scala3-compiler_3")
      ),
      ctx = Some(Task.ctx()),
      coursierCacheCustomizer = coursierCacheCustomizer(),
      config = coursierConfigModule().coursierConfig()
    )
    val releaseCandidates = result.versions.available
      .filter(ScalaReleaseCandidateModule.ReleaseCandidateVersion.matches)
    if (releaseCandidates.nonEmpty) Result.Success(releaseCandidates)
    else {
      val errors = result.results.collect { case (repo, Left(err)) => s"  ${repo.repr}: $err" }
      val errorsMsg =
        if (errors.isEmpty) "" else errors.mkString("\nRepository errors:\n", "\n", "")
      Result.Failure(s"No Scala release candidate version found$errorsMsg")
    }
  }

  /**
   * The newest version from [[scalaReleaseCandidateVersions]] matching
   * [[scalaReleaseCandidateVersionPrefix]].
   *
   * This is only re-computed when [[scalaReleaseCandidateVersions]] or
   * [[scalaReleaseCandidateVersionPrefix]] change, and warns when the picked version
   * differs from the one picked previously.
   */
  def scalaReleaseCandidateVersion: T[String] = Task(persistent = true) {
    val prefix = scalaReleaseCandidateVersionPrefix()
    ScalaReleaseCandidateModule.latestReleaseCandidateVersion(
      scalaReleaseCandidateVersions(),
      prefix
    ) match {
      case Some(version) =>
        val previousFile = Task.dest / "previous-version.txt"
        val previous = Option.when(os.isFile(previousFile))(os.read(previousFile))
        ScalaReleaseCandidateModule.versionChangeMessage(previous, version)
          .foreach(Task.log.warn(_))
        os.write.over(previousFile, version)
        Result.Success(version)
      case None =>
        Result.Failure(s"No Scala release candidate version with prefix '$prefix' found")
    }
  }

  override def scalaVersion: T[String] = Task { scalaReleaseCandidateVersion() }
}

object ScalaReleaseCandidateModule {

  /**
   * Matches Scala 3 release candidate versions, e.g. `3.8.0-RC3`
   */
  val ReleaseCandidateVersion: scala.util.matching.Regex = raw"""3\.\d+\.\d+-RC(\d+)""".r

  private[scalalib] def versionChangeMessage(
      previous: Option[String],
      current: String
  ): Option[String] = {
    val disclaimer = "Scala release candidate versions are meant for testing upcoming " +
      "Scala releases, not for building published or deployed artifacts"
    previous match {
      case Some(`current`) => None
      case Some(prev) =>
        Some(s"Scala release candidate version changed from $prev to $current. $disclaimer")
      case None => Some(s"Using Scala release candidate version $current. $disclaimer")
    }
  }

  /**
   * Picks the newest Scala 3 release candidate version from `versions`, among the ones
   * matching `prefix` on whole version segments (an empty prefix matches all).
   */
  def latestReleaseCandidateVersion(versions: Seq[String], prefix: String): Option[String] = {
    def matchesPrefix(version: String) =
      prefix.isEmpty || version == prefix || version.startsWith(prefix) && {
        val next = version.charAt(prefix.length)
        next == '.' || next == '-'
      }

    // The `-RCn` qualifiers are compared numerically, as `Version` compares
    // qualifiers alphabetically, which would sort `RC10` before `RC9`
    versions
      .collect {
        case v @ ReleaseCandidateVersion(rc) if matchesPrefix(v) => (v, Version.parse(v), rc.toInt)
      }
      .maxByOption((_, version, rc) => (version, rc))(using
        Ordering.Tuple2(using Version.IgnoreQualifierOrdering, Ordering.Int)
      )
      .map(_._1)
  }
}
