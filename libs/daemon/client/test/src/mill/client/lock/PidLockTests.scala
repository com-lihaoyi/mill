package mill.client.lock

import utest.*

import java.time.Instant
import java.util.Optional

object PidLockTests extends TestSuite {
  val tests: Tests = Tests {
    test("startMillis") {
      test("available") {
        val ph = processHandle(Optional.of(Instant.ofEpochMilli(1000L)))
        assert(PidLock.startMillis(ph) == Some(1000L))
      }
      test("empty") {
        assert(PidLock.startMillis(processHandle(Optional.empty())) == None)
      }
      test("infoThrows") {
        val ph = processHandle(throw new RuntimeException("Operation not permitted"))
        assert(PidLock.startMillis(ph) == None)
      }
    }
  }

  /** Stubs `info().startInstant()`; `start` is evaluated by `info()` */
  private def processHandle(start: => Optional[Instant]): ProcessHandle = {
    def stub[T](cls: Class[T])(results: PartialFunction[String, AnyRef]): T =
      cls.cast(java.lang.reflect.Proxy.newProxyInstance(
        getClass.getClassLoader,
        Array[Class[?]](cls),
        (_, method, _) =>
          method.getName match {
            case "toString" => s"stub ${cls.getSimpleName}" // for utest's failure messages
            case name => results(name)
          }
      ))

    stub(classOf[ProcessHandle]) { case "info" =>
      val startInstant = start
      stub(classOf[ProcessHandle.Info]) { case "startInstant" => startInstant }
    }
  }
}
