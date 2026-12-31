package mill.javalib.worker

import mill.javalib.api.JvmWorkerFactoryApi
import mill.javalib.api.internal.InternalJvmWorkerApi

class JvmWorkerFactory extends JvmWorkerFactoryApi {

  def make(args: mill.javalib.api.JvmWorkerArgs): InternalJvmWorkerApi =
    new JvmWorkerImpl(args)
}
