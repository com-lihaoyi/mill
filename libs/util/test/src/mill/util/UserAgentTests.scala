package mill.util

import utest.*

object UserAgentTests extends TestSuite {
  val tests: Tests = Tests {
    test("mill") {
      assert(UserAgent.mill("1.3.1") == "Mill/1.3 (https://github.com/com-lihaoyi/mill)")
    }
    test("millUnparseableVersion") {
      assert(UserAgent.mill("") == "Mill (https://github.com/com-lihaoyi/mill)")
    }
    test("default") {
      assert(UserAgent(props = Map.empty) == UserAgent.mill(BuildInfo.millVersion))
    }
    test("client") {
      val agent = UserAgent(client = Some("Aether"), props = Map.empty)
      assert(agent == s"${UserAgent.mill(BuildInfo.millVersion)} Aether")
    }
    test("aether") {
      val agent = UserAgent.aether(props = Map.empty)
      assert(agent == s"${UserAgent.mill(BuildInfo.millVersion)} Aether")
      assert(UserAgent.aether(props = Map("mill.http.agent" -> "Custom/1.0")) == "Custom/1.0")
    }
    test("millProperty") {
      val props = Map("mill.http.agent" -> "Custom/1.0")
      assert(UserAgent(props = props) == "Custom/1.0")
      assert(UserAgent(client = Some("Aether"), props = props) == "Custom/1.0")
    }
    test("coursierPropertyIgnored") {
      val props = Map("coursier.http.agent" -> "Custom/1.0")
      assert(UserAgent(props = props) == UserAgent.mill(BuildInfo.millVersion))
    }
  }
}
