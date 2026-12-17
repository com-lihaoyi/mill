package mill.javalib.api

import mill.api.PathRef
import scala.util.matching.Regex

object JvmWorkerUtil {

  def isDotty(scalaVersion: String): Boolean = scalaVersion.startsWith("0.")
  def isScala3(scalaVersion: String): Boolean = scalaVersion.startsWith("3.")
  def isScala3Milestone(scalaVersion: String): Boolean = scalaVersion.startsWith("3.0.0-M")
  def isDottyOrScala3(scalaVersion: String): Boolean =
    isDotty(scalaVersion) || isScala3(scalaVersion)

  def scalaOrganization(scalaVersion: String): String =
    if (isDotty(scalaVersion)) "ch.epfl.lamp"
    else "org.scala-lang"

  // eg, grepJar(classPath, name = "scala-library", versionPrefix = "2.13.")
  // return first path in `classPath` that match:
  // **/scala-library-2.13.*.jar or
  // **/2.13.*/jars/scala-library.jar
  def grepJar(
      classPath: Seq[PathRef],
      name: String,
      versionPrefix: String,
      sources: Boolean = false
  ): PathRef = {
    val suffix = if (sources) "-sources.jar" else ".jar"
    lazy val dir = if (sources) "srcs" else "jars"

    def mavenStyleMatch(fname: String): Boolean =
      fname.startsWith(s"$name-$versionPrefix") && fname.endsWith(suffix)

    def ivyStyleMatch(p: os.Path): Boolean = {
      val fname = s"$name$suffix"
      p.segments.toSeq match {
        case _ :+ v :+ `dir` :+ `fname` if v.startsWith(versionPrefix) => true
        case _ => false
      }
    }

    classPath.iterator
      .find(pathRef => mavenStyleMatch(pathRef.path.last) || ivyStyleMatch(pathRef.path))
      .getOrElse(throw Exception(
        s"Cannot find **/$name-$versionPrefix*$suffix or **/$versionPrefix*/$dir/$name$suffix in ${classPath.iterator.mkString("[", ", ", "]")}"
      ))
  }

  val PartialVersion: Regex = raw"""(\d+)\.(\d+)\..*""".r
  val ReleaseVersion: Regex = raw"""(\d+)\.(\d+)\.(\d+)""".r
  val MinorSnapshotVersion: Regex = raw"""(\d+)\.(\d+)\.([1-9]\d*)-SNAPSHOT""".r
  val DottyVersion: Regex = raw"""0\.(\d+)\.(\d+).*""".r
  val Scala3EarlyVersion: Regex = raw"""3\.0\.0-(\w+).*""".r
  val Scala3Version: Regex = raw"""3\.(\d+)\.(\d+).*""".r
  val DottyNightlyVersion: Regex = raw"""(0|3)\.(\d+)\.(\d+)-bin-(.*)-NIGHTLY""".r
  val NightlyVersion: Regex = raw"""(\d+)\.(\d+)\.(\d+)-bin-[a-f0-9]*""".r
  val TypelevelVersion: Regex = raw"""(\d+)\.(\d+)\.(\d+)-bin-typelevel.*""".r

  def scalaBinaryVersion(scalaVersion: String): String = scalaVersion match {
    case Scala3EarlyVersion(milestone) => s"3.0.0-$milestone"
    case Scala3Version(_, _) => "3"
    case ReleaseVersion(major, minor, _) => s"$major.$minor"
    case MinorSnapshotVersion(major, minor, _) => s"$major.$minor"
    case NightlyVersion(major, minor, _) => s"$major.$minor"
    case DottyVersion(minor, _) => s"0.$minor"
    case TypelevelVersion(major, minor, _) => s"$major.$minor"
    case _ => scalaVersion
  }

  private def minorMajorVersion(version: String): (major: Int, minor: Int) = version match {
    case PartialVersion(major, minor) => (major = major.toInt, minor = minor.toInt)
  }

  private val ScalaJSFullVersion = """^([0-9]+)\.([0-9]+)\.([0-9]+)(-.*)?$""".r

  def scalaJSBinaryVersion(scalaJSVersion: String): String = scalaJSVersion match {
    case _ if scalaJSVersion.startsWith("0.6.") =>
      throw Exception("Scala.js 0.6 is not supported")
    case ScalaJSFullVersion(major, minor, patch, suffix) =>
      if (suffix != null && minor == "0" && patch == "0")
        s"$major.$minor$suffix"
      else
        major
  }

  def scalaJSWorkerVersion(scalaJSVersion: String): String = scalaJSVersion match {
    case _ if scalaJSVersion.startsWith("0.6.") =>
      throw Exception("Scala.js 0.6 is not supported")
    case ScalaJSFullVersion(major, _, _, _) =>
      major
  }

  private val ScalaNativeFullVersion = """^([0-9]+)\.([0-9]+)\.([0-9]+)(-.*)?$""".r

  def scalaNativeBinaryVersion(version: String): String = version match {
    case ScalaNativeFullVersion(major, minor, patch, suffix) =>
      if (suffix != null && patch == "0")
        version
      else
        s"$major.$minor"
  }

  def scalaNativeWorkerVersion(version: String): String = version match {
    case ScalaNativeFullVersion(major, minor, _, _) =>
      s"$major.$minor"
  }

  lazy val millCompilerBridgeScalaVersions: Set[String] =
    Versions.millCompilerBridgeScalaVersions.split(",").toSet

  /**
   * Scala 2.13.12 and later publish their own compiler bridge, which unlike Zinc's forwards the
   * compiler's code actions (the `[quickfixable]` fixes).
   */
  def hasScala2SbtBridge(scalaVersion: String): Boolean = scalaVersion match {
    case s"2.13.$patch" => patch.toIntOption.exists(_ >= 12)
    case _ => false
  }

  /** @return true if the compiler bridge can be downloaded as an already compiled jar */
  def isBinaryBridgeAvailable(scalaVersion: String): Boolean =
    if (hasScala2SbtBridge(scalaVersion)) true
    else if (millCompilerBridgeScalaVersions.contains(scalaVersion)) true
    else scalaVersion match {
      case DottyNightlyVersion(major, minor, _, _) =>
        major.toInt > 0 || minor.toInt >= 14 // 0.14.0-bin or more (not 0.13.0-bin)
      case DottyVersion(minor, _) => minor.toInt >= 13 // 0.13.0-RC1 or more
      case Scala3EarlyVersion(_) | Scala3Version(_, _) => true
      case _ => false
    }

  /**
   * Returns the Scala compiler bridge dependency information for a given Scala version.
   *
   * @param scalaVersion The Scala version
   * @param scalaOrganization The Scala organization (typically "org.scala-lang")
   * @return A tuple of (dependency string in "org:name:version" format, artifact name, version)
   */
  def scalaCompilerBridgeDep(
      scalaVersion: String,
      scalaOrganization: String
  ): (String, String, String) = {
    if (isDottyOrScala3(scalaVersion)) {
      val name =
        if (isDotty(scalaVersion)) "dotty-sbt-bridge"
        else "scala3-sbt-bridge"
      (s"$scalaOrganization:$name:$scalaVersion", name, scalaVersion)
    } else if (hasScala2SbtBridge(scalaVersion)) {
      val name = "scala2-sbt-bridge"
      (s"$scalaOrganization:$name:$scalaVersion", name, scalaVersion)
    } else if (millCompilerBridgeScalaVersions.contains(scalaVersion)) {
      val name = s"mill-scala-compiler-bridge_$scalaVersion"
      (
        s"com.lihaoyi:$name:${Versions.millCompilerBridgeVersion}",
        name,
        Versions.millCompilerBridgeVersion
      )
    } else {
      val scalaBinVersion = scalaBinaryVersion(scalaVersion)
      val name = s"compiler-bridge_$scalaBinVersion"
      (s"org.scala-sbt:$name:${Versions.zinc}", name, Versions.zinc)
    }
  }

  /**
   * Given a version string using a semantic versioning scheme (like x.y.z) it
   * returns all the sub-versions in it (major, minor, patch, etc.).
   * For example, matchingVersions("2.0.0") returns "2.0.0", "2.0" and "2"
   */
  def matchingVersions(version: String): Seq[String] = {
    (for (segments <- version.split('.').inits.filter(_.nonEmpty))
      yield segments.mkString(".")).to(Seq)
  }

  /**
   * Given a version string and the sequence of all the possible versions strings
   * using a semantic versioning scheme (like x.y.z) it returns all the version
   * ranges that contain `version` for all sub-version (major, minor, patch) in
   * `allVersions`.
   * For example, `versionRanges("2.0", Seq("1.0", "2.0", "3.0"))` returns versions
   * like `"1+"`, `"3-"`, `"3.0-"`, `"2+"`, `"2-"` and so on.
   */
  def versionRanges(version: String, allVersions: Seq[String]): Seq[String] = {
    import scala.math.Ordering.Implicits.*
    val versionParts = version.split('.').map(_.toIntOption).takeWhile(_.isDefined).map(_.get).toSeq
    val all = allVersions.flatMap(
      _.split('.').inits
        .flatMap { l =>
          try { Some(l.map(_.toInt)) }
          catch { case _: NumberFormatException => None }
        }
        .map(_.toSeq)
    )
    val plus =
      all.filter(v => v.nonEmpty && v <= versionParts.take(v.length)).map(_.mkString(".") + "+")
    val minus =
      all.filter(v => v.nonEmpty && v >= versionParts.take(v.length)).map(_.mkString(".") + "-")
    (plus ++ minus).distinct.toSeq
  }

  /**
   * Checks whether the version of the scala-library should be `2.13.x` or just match the given `scalaVersion`
   *
   * Background:
   * To help in Scala 3 adoption and ensure binary compatibility,
   * Scala 3.x up to 3.7.x used the same Scala standard library as Scala 2.13.
   * Since this also hinders further improvements of the standard library,
   * Scala 3.8 will ship with a newer library built with a Scala 3 compiler.
   *
   * @param scalaVersion The Scala version
   * @return `true` if the scala-library version should be enforced to be a `2.13.`
   */
  def enforceScala213Library(scalaVersion: String): Boolean = {
    val sv = minorMajorVersion(scalaVersion)
    // Some Dotty versions and all Scala 3 versions before 3.8
    sv.major == 0 || (sv.major == 3 && sv.minor < 8)
  }

  /**
   * Returns true for Scala 3 versions that use scala3-library (pre-3.8).
   */
  def usesScala3Library(scalaVersion: String): Boolean =
    isScala3(scalaVersion) && enforceScala213Library(scalaVersion)

  /**
   * Returns true for Scala 3.8+ which uses scala-library directly
   * instead of scala3-library.
   */
  def usesScalaLibraryOnly(scalaVersion: String): Boolean =
    isScala3(scalaVersion) && !enforceScala213Library(scalaVersion)
}
