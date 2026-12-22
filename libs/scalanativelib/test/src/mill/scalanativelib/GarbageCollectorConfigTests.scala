package mill.scalanativelib

import java.lang.reflect.Modifier
import mill.given
import mill.api.{Discover, ExecResult, ExecutionPaths}
import mill.scalanativelib.api.GarbageCollectorConfig
import mill.testkit.{TestRootModule, UnitTester}
import utest.*

object GarbageCollectorConfigTests extends TestSuite {
  trait Base extends TestRootModule with ScalaNativeModule {
    def scalaVersion = "3.3.7"
  }

  object LegacyDefault extends Base {
    def scalaNativeVersion = "0.5.12"
    override lazy val millDiscover = Discover[this.type]
  }

  object LegacyConfigured extends Base {
    def scalaNativeVersion = "0.5.12"
    override def nativeGarbageCollectorConfig = GarbageCollectorConfig.empty.withThreads(1)
    override lazy val millDiscover = Discover[this.type]
  }

  object Configured0513 extends Base {
    def scalaNativeVersion = "0.5.13"
    override def nativeGC = "immix"
    override def nativeGarbageCollectorConfig = GarbageCollectorConfig.empty
      .withInitialHeapSizeBytes(16L * 1024 * 1024)
      .withMaxHeapSizeBytes(128L * 1024 * 1024)
      .withStatsEnabled(false)
    override lazy val millDiscover = Discover[this.type]
  }

  object MetricsOn0513 extends Base {
    def scalaNativeVersion = "0.5.13"
    override def nativeGarbageCollectorConfig =
      GarbageCollectorConfig.empty.withMetricsEnabled(false)
    override lazy val millDiscover = Discover[this.type]
  }

  object TextualIROn0513 extends Base {
    def scalaNativeVersion = "0.5.13"
    override def nativeEmitTextualIR = true
    override lazy val millDiscover = Discover[this.type]
  }

  object Configured0514 extends Base {
    def scalaNativeVersion = "0.5.14"
    override def nativeGC = "immix"
    override def nativeGarbageCollectorConfig = GarbageCollectorConfig.empty
      .withInitialHeapSizeBytes(16L * 1024 * 1024)
      .withMaxHeapSizeBytes(128L * 1024 * 1024)
      .withStatsEnabled(false)
      .withMetricsEnabled(false)
    override lazy val millDiscover = Discover[this.type]
  }

  object TextualIR0514 extends Base {
    def scalaNativeVersion = "0.5.14"
    override def nativeEmitTextualIR = true
    override lazy val millDiscover = Discover[this.type]
  }

  object Invalid extends Base {
    def scalaNativeVersion = "0.5.14"
    override def nativeGarbageCollectorConfig =
      GarbageCollectorConfig.empty.withInitialHeapSizeBytes(-1)
    override lazy val millDiscover = Discover[this.type]
  }

  val millSourcePath = os.Path(sys.env("MILL_TEST_RESOURCE_DIR")) / "features"

  val tests: Tests = Tests {
    test("options are immutable, binary-compatibly encapsulated, and round-trip") {
      val cls = classOf[GarbageCollectorConfig]
      val empty = GarbageCollectorConfig.empty
      val options = empty
        .withMaxHeapSizeBytes(128L * 1024 * 1024)
        .withStatsEnabled(false)
        .withMetricsEnabled(false)
      val restored = upickle.default.read[GarbageCollectorConfig](upickle.default.write(options))
      val defaults = upickle.default.read[GarbageCollectorConfig]("{}")
      val withFutureKey = upickle.default.read[GarbageCollectorConfig]("""{"futureOption": true}""")
      assert(
        Modifier.isFinal(cls.getModifiers),
        !classOf[Product].isAssignableFrom(cls),
        cls.getConstructors.forall(_.getParameterCount == 1),
        !cls.getMethods.exists(m =>
          m.getName == "copy" || m.getName == "unapply" || m.getName.contains("data")
        ),
        empty.toString == "GarbageCollectorConfig()",
        options.toString ==
          "GarbageCollectorConfig(maxHeapSizeBytes = 134217728, statsEnabled = false, metricsEnabled = false)",
        empty.maxHeapSizeBytes.isEmpty,
        empty.statsEnabled.isEmpty,
        empty.metricsEnabled.isEmpty,
        options.maxHeapSizeBytes.contains(128L * 1024 * 1024),
        options.statsEnabled.contains(false),
        options.metricsEnabled.contains(false),
        restored == options,
        restored.hashCode() == options.hashCode(),
        defaults == empty,
        withFutureKey == empty
      )
    }

    test("an older toolchain still links without tuning") -
      UnitTester(LegacyDefault, millSourcePath).scoped { eval =>
        val Right(_) = eval(LegacyDefault.nativeLink).runtimeChecked
      }

    test("configured tuning rejects an older toolchain") -
      UnitTester(LegacyConfigured, millSourcePath).scoped { eval =>
        val Left(ExecResult.Failure(msg = msg)) =
          eval(LegacyConfigured.validatedGarbageCollectorConfig).runtimeChecked
        assert(msg.contains("requires Scala Native 0.5.13 or newer (got 0.5.12)"))
      }

    test("Scala Native 0.5.13 links with 0.5.13 tuning and rejects 0.5.14-only options") {
      UnitTester(Configured0513, millSourcePath).scoped { eval =>
        val Right(_) = eval(Configured0513.nativeLink).runtimeChecked
      }
      UnitTester(MetricsOn0513, millSourcePath).scoped { eval =>
        val Left(ExecResult.Failure(msg = msg)) =
          eval(MetricsOn0513.validatedGarbageCollectorConfig).runtimeChecked
        assert(msg.contains("requires Scala Native 0.5.14 or newer (got 0.5.13)"))
      }
      UnitTester(TextualIROn0513, millSourcePath).scoped { eval =>
        val Left(ExecResult.Failure(msg = msg)) =
          eval(TextualIROn0513.validatedEmitTextualIR).runtimeChecked
        assert(msg.contains("requires Scala Native 0.5.14 or newer (got 0.5.13)"))
      }
    }

    test("Scala Native 0.5.14 links with metricsEnabled tuning and emits bitcode by default") -
      UnitTester(Configured0514, millSourcePath).scoped { eval =>
        val Right(_) = eval(Configured0514.nativeLink).runtimeChecked
        val workdir = ExecutionPaths.resolve(eval.outPath, Configured0514.nativeWorkdir).dest
        val files = os.walk(workdir)
        assert(
          files.exists(_.ext == "bc"),
          !files.exists(_.ext == "ll")
        )
      }

    test("Scala Native 0.5.14 nativeEmitTextualIR emits textual LLVM IR") -
      UnitTester(TextualIR0514, millSourcePath).scoped { eval =>
        val Right(_) = eval(TextualIR0514.nativeLink).runtimeChecked
        val workdir = ExecutionPaths.resolve(eval.outPath, TextualIR0514.nativeWorkdir).dest
        val files = os.walk(workdir)
        assert(
          files.exists(_.ext == "ll"),
          !files.exists(_.ext == "bc")
        )
      }

    test("invalid tuning names the task and the rejected setting") -
      UnitTester(Invalid, millSourcePath).scoped { eval =>
        val Left(ExecResult.Failure(msg = msg)) = eval(Invalid.nativeLink).runtimeChecked
        assert(msg.contains("Invalid nativeGarbageCollectorConfig"), msg.contains("negative"))
      }
  }
}
