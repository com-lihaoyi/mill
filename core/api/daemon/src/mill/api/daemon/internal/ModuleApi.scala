package mill.api.daemon.internal

import mill.api.daemon.Segments

trait ModuleApi extends ModuleAdapterApi {
  def moduleDirectChildren: Seq[ModuleApi]
  private[mill] def moduleDirJava: java.nio.file.Path
  def moduleSegments: Segments
}
