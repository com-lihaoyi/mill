package mill.util

import utest.*

object CoursierConfigTests extends TestSuite {
  val tests: Tests = Tests {
    test("userAgent") {
      test("defaultConfig") {
        assert(CoursierConfig.default().userAgent == Some(UserAgent.millWithCoursier))
      }
    }
  }
}
