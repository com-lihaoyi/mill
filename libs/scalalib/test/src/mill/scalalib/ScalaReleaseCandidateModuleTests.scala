package mill.scalalib

import mill.*
import mill.api.Discover
import mill.testkit.{TestRootModule, UnitTester}
import utest.*

import java.io.{ByteArrayOutputStream, PrintStream}

object ScalaReleaseCandidateModuleTests extends TestSuite {

  object LatestReleaseCandidate extends TestRootModule {
    object foo extends ScalaReleaseCandidateModule {
      override def mvnDeps = Seq(
        mvn"org.scala-lang.modules::scala-xml:2.4.0"
      )
    }

    lazy val millDiscover = Discover[this.type]
  }

  object PrefixedReleaseCandidate extends TestRootModule {
    object foo extends ScalaReleaseCandidateModule {
      override def scalaReleaseCandidateVersionPrefix = "3.3"
    }

    lazy val millDiscover = Discover[this.type]
  }

  object NoMatch extends TestRootModule {
    object foo extends ScalaReleaseCandidateModule {
      override def scalaReleaseCandidateVersionPrefix = "2.13"
    }

    lazy val millDiscover = Discover[this.type]
  }

  object FixedReleaseCandidates extends TestRootModule {
    var versions = Seq("3.7.0-RC1", "3.8.0-RC1")
    var prefix = ""

    object foo extends ScalaReleaseCandidateModule {
      override def scalaReleaseCandidateVersions = Task.Input { versions }
      override def scalaReleaseCandidateVersionPrefix = Task.Input { prefix }
    }

    lazy val millDiscover = Discover[this.type]
  }

  val resourcePath = os.Path(sys.env("MILL_TEST_RESOURCE_DIR")) / "dotty213"

  def isReleaseCandidate(version: String): Boolean =
    ScalaReleaseCandidateModule.ReleaseCandidateVersion.matches(version)

  def releaseCandidateLogs(err: ByteArrayOutputStream): Seq[String] = {
    val log = err.toString
    err.reset()
    log.linesIterator.filter(_.contains("Scala release candidate version")).toSeq
  }

  def tests: Tests = Tests {

    test("latestReleaseCandidateVersion") {
      val versions = Seq(
        "3.3.6",
        "3.3.7-RC1",
        "3.3.7-RC2",
        "3.7.4",
        "3.8.0-RC1",
        "3.8.0-RC3",
        "3.8.0-RC1-bin-20250825-ee2f641-NIGHTLY",
        "3.8.3-RC1-bin-20260128-3882481-NIGHTLY",
        "3.9.0",
        "3.10.0-RC1",
        "3.11.0-RC1-SNAPSHOT"
      )

      test("noPrefix") {
        val res = ScalaReleaseCandidateModule.latestReleaseCandidateVersion(versions, "")
        assert(res == Some("3.10.0-RC1"))
      }
      test("minorPrefix") {
        val res = ScalaReleaseCandidateModule.latestReleaseCandidateVersion(versions, "3.8")
        assert(res == Some("3.8.0-RC3"))
      }
      test("ltsPrefix") {
        val res = ScalaReleaseCandidateModule.latestReleaseCandidateVersion(versions, "3.3")
        assert(res == Some("3.3.7-RC2"))
      }
      test("prefixDoesNotMatchPartialSegment") {
        val res = ScalaReleaseCandidateModule.latestReleaseCandidateVersion(versions, "3.1")
        assert(res == None)
      }
      test("patchPrefix") {
        val res = ScalaReleaseCandidateModule.latestReleaseCandidateVersion(versions, "3.3.7")
        assert(res == Some("3.3.7-RC2"))
      }
      test("fullVersionPrefix") {
        val res = ScalaReleaseCandidateModule.latestReleaseCandidateVersion(versions, "3.8.0-RC1")
        assert(res == Some("3.8.0-RC1"))
      }
      test("releaseCandidateNumbersComparedNumerically") {
        val res = ScalaReleaseCandidateModule.latestReleaseCandidateVersion(
          Seq("3.8.0-RC9", "3.8.0-RC10", "3.8.0-RC2"),
          ""
        )
        assert(res == Some("3.8.0-RC10"))
      }
      test("newerPatchWins") {
        val res = ScalaReleaseCandidateModule.latestReleaseCandidateVersion(
          Seq("3.8.1-RC1", "3.8.0-RC5"),
          ""
        )
        assert(res == Some("3.8.1-RC1"))
      }
      test("noReleaseCandidates") {
        val res = ScalaReleaseCandidateModule.latestReleaseCandidateVersion(
          Seq("3.7.4", "3.8.0-RC1-bin-20250825-ee2f641-NIGHTLY"),
          ""
        )
        assert(res == None)
      }
    }

    test("versionChangeMessage") {
      val first = ScalaReleaseCandidateModule.versionChangeMessage(None, "3.8.0-RC1")
      assert(first.exists(_.startsWith("Using Scala release candidate version 3.8.0-RC1.")))
      val changed = ScalaReleaseCandidateModule.versionChangeMessage(Some("3.8.0-RC1"), "3.8.0-RC2")
      assert(changed.exists(
        _.startsWith("Scala release candidate version changed from 3.8.0-RC1 to 3.8.0-RC2.")
      ))
      assert(ScalaReleaseCandidateModule.versionChangeMessage(
        Some("3.8.0-RC1"),
        "3.8.0-RC1"
      ) == None)
    }

    test("latestReleaseCandidate") {
      val err = new ByteArrayOutputStream()
      UnitTester(
        LatestReleaseCandidate,
        resourcePath,
        errStream = new PrintStream(err, true)
      ).scoped { eval =>
        val Right(result) = eval.apply(LatestReleaseCandidate.foo.scalaVersion).runtimeChecked
        val version = result.value
        assert(isReleaseCandidate(version))
        val logs = releaseCandidateLogs(err)
        assert(
          logs.size == 1 && logs.head.contains(s"Using Scala release candidate version $version")
        )

        val Right(runResult) = eval.apply(LatestReleaseCandidate.foo.run()).runtimeChecked
        assert(runResult.evalCount > 0)
      }
    }

    test("cachedSelection") {
      val err = new ByteArrayOutputStream()
      UnitTester(
        PrefixedReleaseCandidate,
        resourcePath,
        errStream = new PrintStream(err, true)
      ).scoped { eval =>
        val Right(first) = eval.apply(PrefixedReleaseCandidate.foo.scalaVersion).runtimeChecked
        assert(isReleaseCandidate(first.value))
        assert(first.value.startsWith("3.3."))
        assert(releaseCandidateLogs(err).size == 1)

        val Right(second) = eval.apply(PrefixedReleaseCandidate.foo.scalaVersion).runtimeChecked
        assert(second.value == first.value)
        assert(second.evalCount == 0)
        assert(releaseCandidateLogs(err).isEmpty)
      }
    }

    test("offline") {
      val onlineVersion = UnitTester(PrefixedReleaseCandidate, resourcePath).scoped { eval =>
        val Right(result) = eval.apply(PrefixedReleaseCandidate.foo.scalaVersion).runtimeChecked
        result.value
      }
      UnitTester(PrefixedReleaseCandidate, resourcePath, offline = true).scoped { eval =>
        val Right(result) = eval.apply(PrefixedReleaseCandidate.foo.scalaVersion).runtimeChecked
        assert(result.value == onlineVersion)
      }
    }

    test("noMatchingReleaseCandidate") - UnitTester(NoMatch, resourcePath).scoped { eval =>
      val Left(failure) = eval.apply(NoMatch.foo.scalaVersion).runtimeChecked
      assert(failure.toString.contains("'2.13'"))
    }

    test("prefixChange") {
      FixedReleaseCandidates.versions = Seq("3.7.0-RC1", "3.8.0-RC1")
      FixedReleaseCandidates.prefix = ""
      UnitTester(FixedReleaseCandidates, resourcePath).scoped { eval =>
        val Right(all) = eval.apply(FixedReleaseCandidates.foo.scalaVersion).runtimeChecked
        assert(all.value == "3.8.0-RC1")

        FixedReleaseCandidates.prefix = "3.7"
        val Right(prefixed) = eval.apply(FixedReleaseCandidates.foo.scalaVersion).runtimeChecked
        assert(prefixed.value == "3.7.0-RC1")

        FixedReleaseCandidates.prefix = "3.6"
        val Left(failure) = eval.apply(FixedReleaseCandidates.foo.scalaVersion).runtimeChecked
        assert(failure.toString.contains("'3.6'"))
      }
    }

    test("reportVersionChange") {
      FixedReleaseCandidates.versions = Seq("3.8.0-RC1")
      FixedReleaseCandidates.prefix = "3.8"
      val err = new ByteArrayOutputStream()
      UnitTester(
        FixedReleaseCandidates,
        resourcePath,
        errStream = new PrintStream(err, true)
      ).scoped { eval =>
        val Right(first) = eval.apply(FixedReleaseCandidates.foo.scalaVersion).runtimeChecked
        assert(first.value == "3.8.0-RC1")
        val firstLogs = releaseCandidateLogs(err)
        assert(
          firstLogs.size == 1 &&
            firstLogs.head.contains("Using Scala release candidate version 3.8.0-RC1")
        )

        // A new release candidate outside of the prefix doesn't change the picked version
        FixedReleaseCandidates.versions = Seq("3.8.0-RC1", "3.9.0-RC1")
        val Right(unrelated) = eval.apply(FixedReleaseCandidates.foo.scalaVersion).runtimeChecked
        assert(unrelated.value == "3.8.0-RC1")
        assert(releaseCandidateLogs(err).isEmpty)

        FixedReleaseCandidates.versions = Seq("3.8.0-RC1", "3.8.0-RC2", "3.9.0-RC1")
        val Right(changed) = eval.apply(FixedReleaseCandidates.foo.scalaVersion).runtimeChecked
        assert(changed.value == "3.8.0-RC2")
        val changedLogs = releaseCandidateLogs(err)
        assert(
          changedLogs.size == 1 &&
            changedLogs.head.contains(
              "Scala release candidate version changed from 3.8.0-RC1 to 3.8.0-RC2"
            )
        )
      }
    }
  }
}
