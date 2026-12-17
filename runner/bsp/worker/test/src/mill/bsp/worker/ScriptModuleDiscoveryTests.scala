package mill.bsp.worker

import mill.api.daemon.internal.MillBuildRootModuleApi
import utest.*

object ScriptModuleDiscoveryTests extends TestSuite {

  // mirrors the `//| bspScriptIgnore:` header of the bsp-server integration fixture
  val fixtureIgnore = Seq(
    "scripts/ignored.java",
    "scripts/ignored-folder",
    "scripts/ignored-folder-2",
    "!scripts/ignored-folder-2/negated-not-ignored.java"
  )

  def skipOf(
      ignore: Seq[String],
      sources: Seq[os.SubPath] = Nil,
      resources: Seq[os.SubPath] = Nil,
      debug: (() => String) => Unit = _ => ()
  ): (relativePath: String, isDirectory: Boolean) => Boolean =
    ScriptModuleDiscovery.ignorePathRules(ignore, sources, resources, debug)

  val tests = Tests {

    test("scripts files and directories are not skipped") {
      val isSkipped = skipOf(fixtureIgnore)
      assert(!isSkipped("script.scala", false))
      assert(!isSkipped("scripts", true))
      assert(!isSkipped("scripts/folder1/script.scala", false))
      assert(!isSkipped("scripts/folder2/Foo.java", false))
      assert(!isSkipped("scripts/foldershared", true))
    }

    test("ignored files and directories are skipped") {
      val isSkipped = skipOf(fixtureIgnore)
      assert(isSkipped("scripts/ignored.java", false))
      assert(isSkipped("scripts/ignored-folder", true))
      assert(isSkipped("scripts/ignored-folder/a-file.scala", false))
      assert(isSkipped("scripts/ignored-folder/a-dir", true))
      assert(isSkipped("scripts/ignored-folder/a-dir/a-file.scala", false))
    }

    test("negated files and not ignored.") {
      val isSkipped = skipOf(fixtureIgnore)
      // this directory is not skipped, as it has a negated file in it
      assert(!isSkipped("scripts/ignored-folder-2", true))
      assert(!isSkipped("scripts", true))
      // the negated file itself is included
      assert(!isSkipped("scripts/ignored-folder-2/negated-not-ignored.java", false))
      // but related files are ignored
      assert(isSkipped("scripts/ignored-folder-2/also-ignored-2.java", false))
    }

    test("comment lines are skipped") {
      val isSkipped = skipOf(Seq("# scripts/other.java", "scripts/ignored.java"))
      assert(isSkipped("scripts/ignored.java", false))
      assert(!isSkipped("scripts/other.java", false))
    }

    test("pathsInsideModuleSourcesAreSkipped") {
      val isSkipped = skipOf(
        Nil,
        sources = Seq(os.SubPath("module/src")),
        resources = Seq(os.SubPath("module/resources"))
      )
      assert(isSkipped("module/src", true))
      assert(isSkipped("module/src/Foo.scala", false))
      assert(isSkipped("module/src/deep/Bar.java", false))
      assert(isSkipped("module/resources/app.conf", false))
      // directories outside source modules are not skipped
      assert(!isSkipped("module", true))
      assert(!isSkipped("module/Foo.scala", false))
    }

    test("explicitly add file via exclamation mark, despite being in a module") {
      val isSkip = skipOf(
        Seq("!module/src/Keep.scala"),
        sources = Seq(os.SubPath("module/src"))
      )
      assert(!isSkip("module/src/Keep.scala", false))
      // non-negated siblings are still excluded via the module-sources check
      assert(isSkip("module/src/Other.scala", false))
    }
  }
}
