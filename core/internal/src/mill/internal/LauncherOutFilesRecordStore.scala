package mill.internal

import mill.constants.DaemonFiles

import scala.jdk.OptionConverters.RichOptional

private[mill] object LauncherOutFilesRecordStore {
  case class Record(
      runId: String,
      pid: Long,
      command: String,
      processStartMillis: Option[Long],
      createdMillis: Long
  )

  def path(out: os.Path, runId: String): os.Path =
    out / os.RelPath(DaemonFiles.perLauncherFilePath(runId))

  private def processStartMillis(pid: Long): Option[Long] =
    java.lang.ProcessHandle.of(pid).toScala.flatMap(processStartMillis)

  /**
   * @return the start time of `ph`, or `None` if it is unavailable. On macOS, `info()` throws
   *         a `RuntimeException`, losing the start time, when the OS refuses to let it read the
   *         arguments of `ph`, e.g. in a sandbox (https://bugs.openjdk.org/browse/JDK-8397824).
   */
  private def processStartMillis(ph: ProcessHandle): Option[Long] =
    try ph.info().startInstant().toScala.map(_.toEpochMilli)
    catch { case _: RuntimeException => None }

  private[internal] def isLive(ph: ProcessHandle, recordedStartMillis: Option[Long]): Boolean =
    ph.isAlive && ((recordedStartMillis, processStartMillis(ph)) match {
      // Defeat PID reuse: a recycled PID with a different start
      // time means the original record is stale.
      case (Some(recorded), Some(actual)) => recorded == actual
      // Start time unavailable — PID-only check.
      case _ => true
    })

  def write(out: os.Path, runId: String, pid: Long, command: String): Unit = {
    val commandJson = ujson.write(ujson.Str(command))
    val startMillisJson = processStartMillis(pid).fold("null")(_.toString)
    val createdMillis = System.currentTimeMillis()
    val json =
      s"""{"pid":$pid,"command":$commandJson,"startMillis":$startMillisJson,"createdMillis":$createdMillis}"""
    val file = path(out, runId)
    try mill.api.BuildCtx.withFilesystemCheckerDisabled {
        os.makeDir.all(file / os.up)
        os.write.over(file, json)
      }
    catch { case _: Throwable => () }
  }

  def remove(out: os.Path, runId: String): Unit =
    try mill.api.BuildCtx.withFilesystemCheckerDisabled(os.remove(
        path(out, runId),
        checkExists = false
      ))
    catch { case _: Throwable => () }

  def sweepActive(out: os.Path): Seq[Record] = scanActive(out, removeStale = true)

  def mostRecentActive(out: os.Path): Option[Record] =
    scanActive(out, removeStale = false, keepUnreadable = false).lastOption

  private def scanActive(
      out: os.Path,
      removeStale: Boolean,
      keepUnreadable: Boolean = true
  ): Seq[Record] = {
    val dir = out / os.RelPath(DaemonFiles.millRun)
    if (!os.exists(dir)) Nil
    else
      os.list(dir)
        .filter(os.isFile(_))
        .flatMap(file => readActiveRecord(file, removeStale, keepUnreadable).map(file -> _))
        .sortBy { case (file, record) =>
          (record.createdMillis, lastModifiedMillis(file))
        }
        .map(_._2)
  }

  private def lastModifiedMillis(path: os.Path): Long =
    try os.mtime(path)
    catch { case _: Throwable => 0L }

  private def readActiveRecord(
      file: os.Path,
      removeStale: Boolean,
      keepUnreadable: Boolean
  ): Option[Record] = {
    val recordOpt =
      try {
        val json = ujson.read(os.read(file)).obj
        for {
          pid <- json.get("pid").map(_.num.toLong)
        } yield Record(
          runId = file.baseName,
          pid = pid,
          command = json.get("command").map(_.str).getOrElse(""),
          processStartMillis = json.get("startMillis").flatMap {
            case ujson.Null => None
            case v => v.numOpt.map(_.toLong)
          },
          createdMillis = json.get("createdMillis").flatMap(_.numOpt.map(_.toLong))
            .getOrElse(lastModifiedMillis(file))
        )
      } catch {
        case _: Throwable if keepUnreadable =>
          Some(Record(file.baseName, -1L, "", None, lastModifiedMillis(file)))
        case _: Throwable => None
      }

    def liveProcess(record: Record): Boolean =
      java.lang.ProcessHandle.of(record.pid).toScala.exists(isLive(_, record.processStartMillis))

    recordOpt match {
      case Some(record) if record.pid == -1L && keepUnreadable =>
        Some(record)
      case Some(record) if liveProcess(record) =>
        Some(record)
      case _ =>
        if (removeStale) {
          try os.remove(file, checkExists = false)
          catch { case _: Throwable => () }
        }
        None
    }
  }

}
