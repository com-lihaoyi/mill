package app

import org.junit.Assert.assertEquals
import org.junit.Test

class WasmJunitTests {
  @Test
  def twiceWorks(): Unit = {
    assertEquals(42, App.twice(21))
  }
}
