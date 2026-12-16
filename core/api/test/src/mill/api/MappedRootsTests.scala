package mill.api

import utest.*

import java.nio.file.Files
import mill.api.MappedRoots as MR
import mill.api.MappedRootsTests.withTmpDir

object MappedRootsTests extends TestSuite {
  val tests: Tests = Tests {
    test("encode") {
      test("outside-home") {
        withTmpDir { home =>
          withTmpDir { tmp =>
            val workspaceDir = tmp / "workspace"
            val outDir = workspaceDir / "out"
            MR.withMillDefaults(outPath = outDir, workspacePath = workspaceDir, homePath = home) {

              def check(path: os.Path, encContains: Seq[String], containsNot: Seq[String]) = {
                val enc = MR.encodeKnownRootsInPath(path)
                val dec = MR.decodeKnownRootsInPath(enc)
                assert(path.toString == dec)
                encContains.foreach(s => assert(enc.containsSlice(s)))
                containsNot.foreach(s => assert(!enc.containsSlice(s)))

                path -> enc
              }

              val file1 = tmp / "file1"
              val file2 = workspaceDir / "file2"
              val file3 = outDir / "file3"

              Seq(
                "mapping" -> MR.get,
                check(file1, Seq(file1.toString), Seq("$WORKSPACE", "$MILL_OUT")),
                check(file2, Seq("$WORKSPACE/file2"), Seq("$MILL_OUT")),
                check(file3, Seq("$MILL_OUT/file3"), Seq("$WORKSPACE"))
              )
            }
          }
        }
      }
      test("inside-home") {
        withTmpDir { home =>
          val workspaceDir = home / "workspace"
          val outDir = workspaceDir / "out"
          MR.withMillDefaults(outPath = outDir, workspacePath = workspaceDir, homePath = home) {

            def check(path: os.Path, encContains: Seq[String], containsNot: Seq[String]) = {
              val enc = MR.encodeKnownRootsInPath(path)
              val dec = MR.decodeKnownRootsInPath(enc)
              assert(path.toString == dec)
              encContains.foreach(s => assert(enc.containsSlice(s)))
              containsNot.foreach(s => assert(!enc.containsSlice(s)))

              path -> enc
            }

            val file1 = home / "file1"
            val file2 = workspaceDir / "file2"
            val file3 = outDir / "file3"

            Seq(
              "mapping" -> MR.get,
              check(file1, Seq("$HOME/file1"), Seq("$WORKSPACE", "$MILL_OUT")),
              check(file2, Seq("$WORKSPACE/file2"), Seq("$HOME", "$MILL_OUT")),
              check(file3, Seq("$MILL_OUT/file3"), Seq("$HOME", "$WORKSPACE"))
            )
          }
        }
      }
      test("same-as-home") {
        withTmpDir { home =>
          val workspaceDir = home
          val outDir = workspaceDir / "out"
          MR.withMillDefaults(outPath = outDir, workspacePath = workspaceDir, homePath = home) {

            def check(path: os.Path, encContains: Seq[String], containsNot: Seq[String]) = {
              val enc = MR.encodeKnownRootsInPath(path)
              val dec = MR.decodeKnownRootsInPath(enc)
              assert(path.toString == dec)
              encContains.foreach(s => assert(enc.containsSlice(s)))
              containsNot.foreach(s => assert(!enc.containsSlice(s)))

              path -> enc
            }

            val file1 = home / "file1"
            val file2 = workspaceDir / "file2"
            val file3 = outDir / "file3"

            Seq(
              "mapping" -> MR.get,
              check(file1, Seq("$WORKSPACE/file1"), Seq("$HOME", "$MILL_OUT")),
              check(file2, Seq("$WORKSPACE/file2"), Seq("$HOME", "$MILL_OUT")),
              check(file3, Seq("$MILL_OUT/file3"), Seq("$HOME", "$WORKSPACE"))
            )
          }
        }
      }
    }

    test("MappedRootOrdering") {
      test("sub-path-before-outer") {
        withTmpDir { tmp =>
          assert(
            Seq("A" -> tmp, "B" -> tmp / "out").sorted(using MR.MappedRootOrdering) ==
              Seq("B" -> tmp / "out", "A" -> tmp)
          )
        }
      }
      test("colliding-paths") {
        withTmpDir { tmp =>
          // sort is stable
          Seq("A" -> tmp, "B" -> tmp).sorted(using MR.MappedRootOrdering) ==
            Seq("A" -> tmp, "B" -> tmp)
          // But HOME is special cased
          Seq("HOME" -> tmp, "A" -> tmp, "B" -> tmp).sorted(using MR.MappedRootOrdering) ==
            Seq("A" -> tmp, "B" -> tmp, "HOME" -> tmp)
        }
      }
      test("project-inside-home") {
        withTmpDir { tmp =>
          val mapping = Seq(
            "HOME" -> tmp,
            "COURSIER" -> tmp / ".cache/coursier",
            "WORKSPACE" -> tmp / "work",
            "MILL_OUT" -> tmp / "work/out"
          )
          val expected = Seq(
            "COURSIER" -> tmp / ".cache/coursier",
            "MILL_OUT" -> tmp / "work/out",
            "WORKSPACE" -> tmp / "work",
            "HOME" -> tmp
          )
          assert(mapping.sorted(using MR.MappedRootOrdering) == expected)
        }
      }
      test("project-same-as-home") {
        withTmpDir { tmp =>
          val mapping = Seq(
            "HOME" -> tmp,
            "COURSIER" -> tmp / ".cache/coursier",
            "WORKSPACE" -> tmp,
            "MILL_OUT" -> tmp / "out"
          )
          val expected = Seq(
            "COURSIER" -> tmp / ".cache/coursier",
            "MILL_OUT" -> tmp / "out",
            "WORKSPACE" -> tmp,
            "HOME" -> tmp
          )
          assert(mapping.sorted(using MR.MappedRootOrdering) == expected)
        }
      }
      test("project-outside-home") {
        withTmpDir { tmp =>
          val home = tmp / "home"
          val mapping = Seq(
            "HOME" -> home,
            "COURSIER" -> home / ".cache/coursier",
            "WORKSPACE" -> tmp / "work",
            "MILL_OUT" -> tmp / "work/out"
          )
          val expected = Seq(
            "COURSIER" -> home / ".cache/coursier",
            "HOME" -> home,
            "MILL_OUT" -> tmp / "work/out",
            "WORKSPACE" -> tmp / "work"
          )
          assert(mapping.sorted(using MR.MappedRootOrdering) == expected)
        }
      }
    }
  }

  private def withTmpDir[T](body: os.Path => T): T = {
    val tmpDir = os.Path(Files.createTempDirectory(""))
    val res = body(tmpDir)
    os.remove.all(tmpDir)
    res
  }

}
