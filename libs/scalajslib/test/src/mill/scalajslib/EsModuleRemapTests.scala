package mill.scalajslib

import mill.api.ExecResult
import mill.api.Discover
import mill.testkit.UnitTester
import mill.testkit.TestRootModule
import utest.*
import mill.api.Task.Simple
import mill.T
import mill.scalajslib.api.*

object EsModuleRemapTests extends TestSuite {
  val remapTo = "https://cdn.jsdelivr.net/gh/stdlib-js/array-base-linspace@esm/index.mjs"

  object EsModuleRemap extends TestRootModule with ScalaJSModule {
    override def scalaVersion = "2.13.16"

    override def scalaJSVersion = "1.16.0"

    override def scalaJSSourceMap = false

    override def moduleKind = ModuleKind.ESModule

    override def scalaJSImportMap: T[Seq[ESModuleImportMapping]] = Seq(
      ESModuleImportMapping.Prefix("@stdlib/linspace", remapTo)
    )

    override lazy val millDiscover = {
      import mill.util.TokenReaders.given
      Discover[this.type]
    }
  }

  object EsModuleRemap123 extends TestRootModule with ScalaJSModule {
    override def scalaVersion = "2.13.18"
    override def scalaJSVersion = "1.23.0"
    override def scalaJSSourceMap = false
    override def moduleKind = ModuleKind.ESModule

    override def scalaJSImportMap: T[Seq[ESModuleImportMapping]] = Seq(
      ESModuleImportMapping.Prefix("@stdlib/linspace", remapTo)
    )

    override lazy val millDiscover = {
      import mill.util.TokenReaders.given
      Discover[this.type]
    }
  }

  object OldJsModule extends TestRootModule with ScalaJSModule {
    override def scalaVersion = "2.13.16"
    override def scalaJSVersion = "1.15.0"
    override def scalaJSSourceMap = false
    override def moduleKind = ModuleKind.ESModule

    override def scalaJSImportMap: T[Seq[ESModuleImportMapping]] = Seq(
      ESModuleImportMapping.Prefix("@stdlib/linspace", remapTo)
    )

    override lazy val millDiscover = {
      import mill.util.TokenReaders.given
      Discover[this.type]
    }
  }

  val millSourcePath = os.Path(sys.env("MILL_TEST_RESOURCE_DIR")) / "esModuleRemap"

  val tests: Tests = Tests {
    test("should remap the esmodule") {
      UnitTester(EsModuleRemap, millSourcePath).scoped { evaluator =>
        val Right(result) =
          evaluator(EsModuleRemap.fastLinkJS).runtimeChecked
        val publicModules = result.value.publicModules.toSeq
        assert(publicModules.length == 1)
        val main = publicModules.head
        assert(main.jsFileName == "main.js")
        val mainPath = result.value.dest.path / "main.js"
        assert(os.exists(mainPath))
        val rawJs = os.read.lines(mainPath)
        assert(rawJs(1).contains(remapTo))
      }
    }

    test("should remap the esmodule on Scala.js 1.23+") {
      UnitTester(EsModuleRemap123, millSourcePath).scoped { evaluator =>
        val Right(result) =
          evaluator(EsModuleRemap123.fastLinkJS).runtimeChecked
        val publicModules = result.value.publicModules.toSeq
        assert(publicModules.length == 1)
        val main = publicModules.head
        assert(main.jsFileName == "main.js")
        val mainPath = result.value.dest.path / "main.js"
        assert(os.exists(mainPath))
        val rawJs = os.read(mainPath)
        assert(rawJs.contains(remapTo))
      }
    }

    test("should throw for older scalaJS versions") {
      UnitTester(EsModuleRemap, millSourcePath).scoped { evaluator =>
        val Left(ExecResult.Exception(ex, _)) = evaluator(OldJsModule.fastLinkJS).runtimeChecked
        val error = ex.getMessage
        assert(error == "scalaJSImportMap is not supported with Scala.js < 1.16.")
      }
    }

  }
}
