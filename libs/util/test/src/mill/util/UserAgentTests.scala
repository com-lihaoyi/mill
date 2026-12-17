package mill.util

import utest.*

object UserAgentTests extends TestSuite {
  val tests: Tests = Tests {
    test("mill") {
      assert(
        UserAgent.mill.contains("Mill"),
        UserAgent.mill.contains("(https://github.com/com-lihaoyi/mill)")
      )
    }
    test("client") {
      val agent = UserAgent.millWithExtra("OtherClient/1.1", "wget")
      assert(agent == s"${UserAgent.mill} OtherClient/1.1 wget")
      agent
    }
    test("aether") {
      val agent = UserAgent.millWithAether
      assert(agent.startsWith(s"${UserAgent.mill} Aether"))
      agent
    }
  }
}
