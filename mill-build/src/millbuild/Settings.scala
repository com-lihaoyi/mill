package millbuild

object Settings {
  val pomOrg = "com.lihaoyi"
  val githubOrg = "com-lihaoyi"
  val githubRepo = "mill"
  val projectUrl = s"https://github.com/${githubOrg}/${githubRepo}"
  val changelogUrl = s"${projectUrl}#changelog"
  val newIssueUrl = s"${projectUrl}/issues/new/choose"
  val docUrl = "https://mill-build.org"
  val mavenRepoUrl = "https://repo1.maven.org/maven2"

  // the exact tags containing a doc root. Publish docs for
  // the last point version in each minor release series
  val legacyDocTags: Seq[String] = Seq(
    "0.9.12",
    "0.10.15"
  )
  // A git tag/branch, optional with the associated version number after a `:` when the branch name is not the version
  // (e.g. 'release-1.4.1:1.4.1')
  val docTags: Seq[String] = Seq(
    "0.11.13",
    "0.12.17",
    "1.0.6",
    "1.1.10",
    // can't build, as it requires Mill 2.0.0-M2 features, due to early bootstrapping
    // "2.0.0-M2",
    "1.3.1",
    "1.4.2"
  )
  val mimaBaseVersions: Seq[String] = Seq(
    "1.0.0",
    "1.0.1",
    "1.0.2",
    "1.0.3",
    "1.0.4",
    "1.0.5",
    "1.0.6",
    "1.1.0",
    "1.1.1",
    "1.1.2",
    "1.1.3",
    "1.1.4",
    "1.1.5",
    "1.1.6",
    "1.1.7",
    "1.1.8",
    "1.1.9",
    "1.1.10",
    "1.3.0",
    "1.3.1",
    "1.4.0",
    "1.4.1",
    "1.4.2"
  )

  val graalvmJvmId = "liberica-nik:25.0.5.0.3"
  val jvmIndexVersion = "github"
}
