package mill.api.daemon.internal

import mill.api.daemon.internal.bsp.BspRunModuleApi

trait RunModuleApi extends ModuleApi {

  /**
   * Internal access to some BSP helper tasks
   */
  @deprecated("Use module.adaptTo[BspRunModuleApi] instead", "Mill after 1.4.1")
  private[mill] def bspRunModule: () => BspRunModuleApi
}
