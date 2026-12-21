package mill.launcher

import mill.util.UserAgent
import utest.*

object CoursierClientTests extends TestSuite {
  val tests: Tests = Tests {
    test("coursierCacheSendsMillUserAgent") {
      val agent = CoursierClient.coursierCache().userAgent
      assert(agent == Some(UserAgent.millWithCoursier))
      assert(agent.exists(_.startsWith("Mill")))
    }
  }
}
