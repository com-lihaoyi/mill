/*
 * Original code copied from https://github.com/lefou/mill-kotlin
 * Original code published under the Apache License Version 2
 * Original Copyright 2020-2024 Tobias Roeser
 */
package mill.kotlinlib

import mill.*
import mill.api.{Discover, ExternalModule, TaskCtx}
import mill.kotlinlib.worker.api.{KotlinWorker, KotlinWorkerFactory, renderIntAsHex}
import mill.util.ClassLoaderCachedFactory

import java.util.ServiceLoader

class KotlinWorkerManager()(using ctx: TaskCtx)
    extends ClassLoaderCachedFactory[KotlinWorker](ctx.jobs) {

  @deprecated("Use the other overload instead.", "Mill after 1.2.0-RC1")
  override def getValue(cachedClassLoader: ClassLoader): KotlinWorker =
    KotlinWorkerManager.get(cachedClassLoader)

  override def getValue(cachedClassLoader: ClassLoader, classpath: Seq[PathRef]): KotlinWorker =
    KotlinWorkerManager.get(
      toolsClassLoader = cachedClassLoader,
      cachePathHashCode = classpath.map(_.sig).hashCode(),
      cachePathIsStable = true
    )
}

object KotlinWorkerManager extends ExternalModule {
  def kotlinWorker: Worker[KotlinWorkerManager] = Task.Worker {
    KotlinWorkerManager()
  }

  @deprecated("Use the other overload instead.", "Mill after 1.2.0-RC1")
  def get(toolsClassLoader: ClassLoader)(using ctx: TaskCtx): KotlinWorker =
    get(toolsClassLoader, toolsClassLoader.hashCode(), cachePathIsStable = false)

  private def get(
      toolsClassLoader: ClassLoader,
      cachePathHashCode: Int,
      cachePathIsStable: Boolean
  )(using
      ctx: TaskCtx
  ): KotlinWorker = {

    val factory = ServiceLoader.load(classOf[KotlinWorkerFactory], toolsClassLoader)
      .findFirst().get()

    // FIXME: this prevents reuse over JVM restarts but is safe with different snapshotting algorithms in different
    //  classloaders
    val classpathSnapshotCache =
      ctx.dest / s"${
          if (cachePathIsStable) "stable-" else ""
        }classpath-snapshots" / renderIntAsHex(cachePathHashCode)

    factory.make(classpathSnapshotCache, cachePathIsStable)
  }

  override def millDiscover: Discover = Discover[this.type]
}
