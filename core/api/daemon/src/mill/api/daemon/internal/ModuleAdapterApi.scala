package mill.api.daemon.internal

import scala.reflect.{ClassTag, classTag}

trait ModuleAdapterApi {

  /**
   * If possible, adapt this module to the given type.
   *
   * In pattern matches, you can also use [[ModuleAdapter]] as an extractor.
   *
   * If your module supports additional adapters, you typically override 
   * this method and call `super.adaptTo`, if you couldn't provide an adapter.
   * 
   * @tparam T The adapted type
   * @return `Some(module)` if the module can be adapted, `None` otherwise.
   */
  def adaptTo[T: ClassTag]: Option[T] = {
    val rt: Class[?] = classTag[T].runtimeClass
    // In case we already implement the interface in question, use it directly
    if (rt.isAssignableFrom(this.getClass())) Some(this.asInstanceOf[T])
    else None
  }

}

object ModuleAdapter {
  def unapply[T: ClassTag](module: ModuleAdapterApi): Option[T] = module.adaptTo[T]
}
