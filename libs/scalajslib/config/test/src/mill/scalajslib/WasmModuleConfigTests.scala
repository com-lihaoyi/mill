package mill.scalajslib.config

import mill.*
import mill.api.Discover
import mill.scalajslib.TestScalaJSModule
import mill.scalajslib.api.*
import mill.testkit.{TestRootModule, UnitTester}
import utest.*

object WasmModuleConfigTests extends TestSuite {
  object Modules extends TestRootModule {
    object wasm extends ScalaJSConfigModule {
      def scalaVersion = "2.13.18"
      override def sources = Task.Sources(Modules.moduleDir / "src")
      override def moduleKind = ModuleKind.WasmModule
      override def mainClass = Some("app.App")
      object test extends ScalaJSConfigTests with TestScalaJSModule.Junit4ScalaJs {
        override def sources = Task.Sources(Modules.moduleDir / "test/src")
      }
    }
    object descriptors extends ScalaJSConfigModule {
      def scalaVersion = "2.13.18"
      override def sources = Task.Sources(Modules.moduleDir / "src")
      override def moduleKind = ModuleKind.WasmModule
      override def scalaJSExperimentalUseCustomDescriptors = true
      override def mainClass = Some("app.App")
    }
    object jsdomWasm extends ScalaJSConfigModule {
      def scalaVersion = "2.13.18"
      override def sources = Task.Sources(Modules.moduleDir / "src")
      override def moduleKind = ModuleKind.WasmModule
      override def jsEnvConfig = JsEnvConfig.JsDom()
      override def mainClass = Some("app.App")
    }
    override lazy val millDiscover = Discover[this.type]
  }
  val resourcePath = os.Path(sys.env("MILL_TEST_RESOURCE_DIR")) / "wasm-module"

  val tests = Tests {
    test("fast and full linking preserve Wasm module reports") {
      UnitTester(Modules, resourcePath).scoped { eval =>
        val Right(config) = eval(Modules.descriptors.scalaJSConfig).runtimeChecked
        assert(config.value.wasmFeatures.experimentalUseCustomDescriptors)
        for (task <- Seq(Modules.descriptors.fastLinkJS, Modules.descriptors.fullLinkJS)) {
          val Right(result) = eval(task).runtimeChecked
          val main = result.value.publicModules.head
          assert(main.moduleKind == ModuleKind.WasmModule)
          assert(main.jsFileName == "main.wasm")
          assert(os.read.bytes(result.value.dest.path / main.jsFileName).take(8).toSeq ==
            Seq[Byte](0, 97, 115, 109, 1, 0, 0, 0))
          assert(!os.list(result.value.dest.path).exists(_.ext == "js"))
        }
      }
    }
    test(
      "NodeJs environment runs and tests WasmModule while unsupported JSEnv fails with diagnostic"
    ) {
      UnitTester(Modules, resourcePath).scoped { eval =>
        val Right(_) = eval(Modules.wasm.run()).runtimeChecked
        val Right(testRes) = eval(Modules.wasm.test.testForked()).runtimeChecked
        assert(testRes.value.results.nonEmpty)
        assert(testRes.value.results.forall(_.status == "Success"))

        val Left(unsupportedRun) = eval(Modules.jsdomWasm.run()).runtimeChecked
        assert(unsupportedRun.toString.contains(
          "Running or testing a ModuleKind.WasmModule module is not supported by the"
        ))
      }
    }
  }
}
