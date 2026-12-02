package mill.javalib.publish

import utest.*

object SonatypeHttpApiTests extends TestSuite {
  val tests: Tests = Tests {
    test("userAgent") {
      val api = SonatypeHttpApi(
        uri = "https://example.com",
        credentials = "user:password",
        readTimeout = 1000,
        connectTimeout = 1000
      )
      // set on the session, so that every request (artifact uploads included) sends it
      val agent = api.http.headers.get("User-Agent")
      assert(agent == Some(mill.util.CoursierConfig.defaultMillUserAgent()))
      assert(agent.exists(_.startsWith("Mill")))
    }
  }
}
