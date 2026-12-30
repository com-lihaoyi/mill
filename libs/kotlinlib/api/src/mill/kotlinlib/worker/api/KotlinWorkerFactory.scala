package mill.kotlinlib.worker.api

trait KotlinWorkerFactory {

  def make(
      classpathSnapshotCache: os.Path,
      classpathSnapshotCacheIsStable: Boolean
  ): KotlinWorker

}
