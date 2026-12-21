package check

object DiagCheck {

  @deprecated("deprecated thing", "0.0.1")
  def thing = 2

  println(thing)

  // A warning with a fix the compiler offers: `.toFloat`
  def count: Int = 3
  val widened: Float = count

}
