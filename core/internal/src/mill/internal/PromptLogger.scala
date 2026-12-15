package mill.internal

import mill.api.{SystemStreams, Logger}
import mill.constants.ProxyStream
import mill.internal.PromptLoggerUtil.*
import pprint.Util.literalize

import java.io.*

/**
 * Gnarly multithreaded stateful code to handle the terminal prompt and log prefixer
 * that Mill shows to tell the user what is running.
 *
 * Most operations that update mutable state *or* writes to parent [[systemStreams0]] is
 * synchronized under the [[PromptLogger]] object. Notably, child writes to
 * [[streams]] are *not* synchronized, and instead goes into a [[PipeStreams]]
 * buffer to be read out and handled asynchronously.
 */
class PromptLogger(
    colored: Boolean,
    enableTicker: Boolean,
    infoColor: fansi.Attrs,
    warnColor: fansi.Attrs,
    errorColor: fansi.Attrs,
    successColor: fansi.Attrs,
    highlightColor: fansi.Attrs,
    systemStreams0: SystemStreams,
    debugEnabled: Boolean,
    titleText: String,
    terminalDimsCallback: () => Option[(Option[Int], Option[Int])],
    currentTimeMillis: () => Long,
    autoUpdate: Boolean = true,
    val chromeProfileLogger: JsonArrayLogger.ChromeProfile
) extends Logger.Upstream with AutoCloseable {
  prompt.beginChromeProfileEntry("mill " + titleText)
  override def toString: String = s"PromptLogger(${literalize(titleText)})"
  import PromptLogger.*

  override def logKey: Seq[String] = Nil
  override def redirectOutToErr: Boolean = false
  override def unprefixedStreams: SystemStreams = streams

  @volatile private var termDimensions: (Option[Int], Option[Int]) = (None, None)

  terminalDimsCallback().foreach(termDimensions = _)

  def isInteractive() = termDimensions._1.nonEmpty

  private object promptLineState extends PromptLineState(
        titleText,
        currentTimeMillis(),
        () => termDimensions,
        currentTimeMillis,
        highlightColor
      )

  private object streamManager extends StreamManager(
        enableTicker,
        systemStreams0,
        () => promptLineState.getCurrentPrompt(),
        interactive = () => isInteractive(),
        paused = () => runningState.paused,
        synchronizer = this
      )

  private object runningState extends RunningState(
        enableTicker,
        () => promptUpdaterThread.foreach(_.interrupt()),
        clearOnPause = () => streamManager.refreshPrompt(),
        synchronizer = this
      )

  if (enableTicker) refreshPrompt()

  val promptUpdaterThread = Option.when(enableTicker && autoUpdate) {
    mill.api.daemon.StartThread("prompt-logger-updater-thread") {
      var lastUpdate = System.currentTimeMillis()
      while (!runningState.stopped) {
        try Thread.sleep(promptUpdateIntervalMillis)
        catch {
          case _: InterruptedException => /*do nothing*/
        }

        terminalDimsCallback().foreach(termDimensions = _)

        val now = System.currentTimeMillis()
        if (
          isInteractive() ||
          (now - lastUpdate > nonInteractivePromptUpdateIntervalMillis)
        ) {
          lastUpdate = now
          synchronized {
            if (!runningState.paused && !runningState.stopped) refreshPrompt()
          }
        }
      }
    }
  }

  def refreshPrompt(ending: Boolean = false): Unit = synchronized {
    val updated = promptLineState.updatePrompt(ending)
    if (updated || ending) streamManager.refreshPrompt()
  }

  def info(s: String): Unit = streams.err.println(s)

  def warn(s: String): Unit = streams.err.println(s)

  def error(s: String): Unit = streams.err.println(s)

  object prompt extends Logger.Prompt {
    val logLockObject = Object()
    def logLock[T](block: => T): T = logLockObject.synchronized {
      block
    }
    def beginChromeProfileEntry(text: String): Unit = {
      logBeginChromeProfileEntry(text, System.nanoTime())
    }

    def endChromeProfileEntry(): Unit = {
      logEndChromeProfileEntry(System.nanoTime())
    }

    override def logBeginChromeProfileEntry(message: String, nanoTime: Long) = {
      chromeProfileLogger.logBegin(
        message,
        "job",
        nanoTime / 1000,
        threadNumberer.getThreadId(Thread.currentThread())
      )
    }

    override def logEndChromeProfileEntry(nanoTime: Long) = {
      chromeProfileLogger.logEnd(
        nanoTime / 1000,
        threadNumberer.getThreadId(Thread.currentThread())
      )
    }

    val threadNumberer = ThreadNumberer()
    override def setPromptHeaderPrefix(s: String): Unit = PromptLogger.this.synchronized {
      promptLineState.setHeaderPrefix(s)
    }

    override def clearPromptStatuses(): Unit = PromptLogger.this.synchronized {
      promptLineState.clearStatuses()
    }

    override def removePromptLine(key: Seq[String], message: String): Unit =
      PromptLogger.this.synchronized {
        promptLineState.setCurrent(key, None)
        if (message != "") endChromeProfileEntry()
      }

    override def setPromptDetail(key: Seq[String], s: String): Unit =
      PromptLogger.this.synchronized {
        promptLineState.setDetail(key, s)
      }

    // Make sure we preserve each task's end-of-line ANSI colors every time we write out the buffer,
    // and re-apply them after every line prefix. This helps ensure the line prefix color/resets does
    // not muck up the rendering of color sequences that affect multiple lines in the terminal
    private val endOfLastLineColors = collection.mutable.Map.empty[Seq[String], Long]
    // Track whether we last printed an incomplete line, because if we did then next
    // time a line is reported we shouldn't print the prefix
    private var incompleteLine = false

    override def logPrefixedLine(
        key: Seq[String],
        logMsg: ByteArrayOutputStream,
        logToOut: Boolean
    ): Unit = {
      val logStream = if (logToOut) streams.out else streams.err
      if (enableTicker) {
        // Split the log message into lines outside the synchronized block since
        // splitPreserveEOL is a pure function with no shared-state dependencies
        val lines0 = Util.splitPreserveEOL(logMsg.toByteArray)
        val (lines, seenBefore, res) = PromptLogger.this.synchronized {
          val seenBefore = reportedIdentifiers(key)
          val res =
            if (reportedIdentifiers(key) && lines0.isEmpty) None
            else {
              reportedIdentifiers.add(key)
              seenIdentifiers.get(key)
            }

          val lines = for (line <- lines0) yield {
            val (lineNoEol, eol) = line.indexWhere(c => c == '\n' || c == '\r') match {
              // Some lines may not have an EOL, in which case eol is empty string
              case -1 => (line, Array.empty[Byte])
              case eolIndex => line.splitAt(eolIndex)
            }

            val continuationColoredLine =
              fansi.Attrs.emitAnsiCodes(0, endOfLastLineColors.getOrElse(key, 0L)).getBytes ++
                lineNoEol

            // Make sure we add a suffix "x" to the `bufferString` before computing the last
            // color. This ensures that any trailing colors in the original `bufferString` do not
            // get ignored since they would affect zero characters.
            val extendedString = fansi.Str.apply(
              String(continuationColoredLine) + "x",
              fansi.ErrorMode.Sanitize
            )

            val endOfCurrentLineColor = extendedString.getColor(extendedString.length - 1)

            if (endOfCurrentLineColor == 0) {
              endOfLastLineColors.remove(key)
              continuationColoredLine ++ eol
            } else {
              endOfLastLineColors(key) = endOfCurrentLineColor
              continuationColoredLine ++
                fansi.Attrs.emitAnsiCodes(endOfCurrentLineColor, 0).getBytes ++
                eol
            }
          }

          (lines, seenBefore, res)
        }

        // Synchronize this whole block on the stream manager output pipe to avoid
        // interleaving with other writes to the streams.
        logStream.synchronized {
          for ((_, message) <- res) {
            val longPrefix = Logger.formatPrefix0(key) + spaceNonEmpty(message)
            val prefix = Logger.formatPrefix0(key)

            def printPrefixed(prefix: String, line: Array[Byte]) = {
              if (!incompleteLine) {
                logStream.print(infoColor(prefix))
                if (line.nonEmpty && prefix.nonEmpty) logStream.print(" ")
              }
              // Make sur we flush after each write, because we are possibly writing to stdout
              // and stderr in quick succession so we want to try our best to ensure the order
              // is preserved and doesn't get messed up by buffering in the streams
              logStream.write(line)
              logStream.flush()
              incompleteLine = line.lastOption.exists(last => last != '\n' && last != '\r')
            }

            // Strip non-color ansi codes so things like line clearing or cursor
            // movement don't mess up Mill's log formatting in the terminal.
            // Fast path: skip the expensive fansi parse when no ESC byte is present.
            def stripAnsi(s: Array[Byte]): Array[Byte] = {
              val EscByte = 27.toByte
              var i = 0
              while (i < s.length && s(i) != EscByte) i += 1
              if (i == s.length) s
              else {
                val str = String(s, "UTF-8")
                try {
                  fansi.Str(str, fansi.ErrorMode.Strip).render.getBytes("UTF-8")
                } catch {
                  case ex: IllegalStateException if ex.getMessage() == "No match found" =>
                    // Fall back to sanitizing the string
                    // work around upstream regex parse issue
                    // see https://github.com/com-lihaoyi/mill/issues/7847
                    fansi.Str(str, fansi.ErrorMode.Sanitize).render.getBytes("UTF-8")
                }
              }

            }

            if (!seenBefore) {
              lines match {
                case Seq(firstLine, restLines*) =>
                  val combineMessageAndLog =
                    longPrefix.length + 1 + firstLine.length <
                      termDimensions._1.getOrElse(defaultTermWidth)

                  if (combineMessageAndLog)
                    printPrefixed(infoColor(longPrefix), stripAnsi(firstLine))
                  else {
                    logStream.print(infoColor(longPrefix))
                    logStream.print('\n')
                    printPrefixed(infoColor(prefix), stripAnsi(firstLine))
                  }

                  restLines.foreach(l => printPrefixed(infoColor(prefix), stripAnsi(l)))

                case Seq() =>
                  logStream.print(infoColor(longPrefix))
                  logStream.print("\n")
                  logStream.flush()
              }
            } else lines.foreach(l => printPrefixed(infoColor(prefix), stripAnsi(l)))
          }
        }
      } else logStream.synchronized { logMsg.writeTo(logStream) }
    }

    override def setPromptLine(key: Seq[String], keySuffix: String, message: String): Unit =
      PromptLogger.this.synchronized {
        if (message != "") beginChromeProfileEntry(message)
        promptLineState.setCurrent(
          key,
          Some(fansi.Str(
            Logger.formatPrefix0(key) ++ spaceNonEmpty(this.highlightColor(message).toString)
          ))
        )
        seenIdentifiers(key) = (keySuffix, message)
      }

    override def withPromptPaused[T](t: => T): T = {
      // Drain the pipe before pausing so any pending output (e.g. exclusive task
      // header written via logPrefixedLine) reaches the terminal before the task
      // starts writing directly to exclusiveSystemStreams (which bypasses the pipe).
      streamManager.awaitPumperEmpty()
      runningState.withPromptPaused0(true, t)
    }

    override def withPromptUnpaused[T](t: => T): T =
      runningState.withPromptPaused0(false, t)

    def enableTicker = PromptLogger.this.enableTicker
    def debugEnabled = PromptLogger.this.debugEnabled

    def infoColor(s: String): String = PromptLogger.this.infoColor(s).render
    def warnColor(s: String): String = PromptLogger.this.warnColor(s).render
    def errorColor(s: String): String = PromptLogger.this.errorColor(s).render
    def successColor(s: String): String = PromptLogger.this.successColor(s).render
    override def highlightColor(s: String): String = PromptLogger.this.highlightColor(s).render
    def colored: Boolean = PromptLogger.this.colored
  }
  def ticker(s: String): Unit = ()

  def streamsAwaitPumperEmpty(): Unit = streamManager.awaitPumperEmpty()
  private val seenIdentifiers = collection.mutable.Map.empty[Seq[String], (String, String)]
  private val reportedIdentifiers = collection.mutable.Set.empty[Seq[String]]

  def debug(s: String): Unit = if (debugEnabled) streams.err.println(s)

  override def close(): Unit = {
    synchronized {
      if (enableTicker) refreshPrompt(ending = true)
    }

    // Has to be outside the synchronized block so it can allow the pumper thread
    // to continue pumping out the last data in the streams and terminate
    streamManager.close()
    synchronized {
      runningState.stop()
    }

    // Needs to be outside the lock so we don't deadlock with `promptUpdaterThread`
    // trying to take the lock one last time to check running/paused status before exiting
    promptUpdaterThread.foreach(_.join())
    prompt.endChromeProfileEntry()
    chromeProfileLogger.close()
  }

  def streams = streamManager.proxySystemStreams
}

object PromptLogger {

  /**
   * Manages the paused/unpaused/stopped state of the prompt logger. Encapsulate in a separate
   * class because it has to maintain some invariants and ensure bookkeeping is properly done
   * when the paused state change, e.g. interrupting the prompt updater thread and clearing
   * the screen when the ticker is paused.
   */
  class RunningState(
      enableTicker: Boolean,
      promptUpdaterThreadInterrupt: () => Unit,
      clearOnPause: () => Unit,
      // Share the same synchronized lock as the parent PromptLogger, to simplify
      // reasoning about concurrency since it's not performance critical
      synchronizer: AnyRef
  ) {
    @volatile private var stopped0 = false
    @volatile private var paused0 = false
    def stopped = stopped0
    def paused = paused0
    def stop(): Unit = {
      stopped0 = true
      promptUpdaterThreadInterrupt()
    }

    def setPaused(prevPaused: Boolean, nextPaused: Boolean): Unit = synchronizer.synchronized {
      if (prevPaused != nextPaused) {
        paused0 = nextPaused
        if (nextPaused) {
          promptUpdaterThreadInterrupt()
          clearOnPause()
        }
      }
    }

    def withPromptPaused0[T](innerPaused: Boolean, t: => T): T = {
      if (!enableTicker) t
      else {
        val outerPaused = paused0
        try {
          setPaused(outerPaused, innerPaused)
          t
        } finally setPaused(innerPaused, outerPaused)
      }
    }
  }

  /**
   * Counts the bytes written into a pipe through [[output]] and those a pumper reports as
   * passed on with [[pumped]], so that [[awaitPumped]] can wait until all output has arrived.
   * An empty pipe isn't enough for that: the pumper reads a frame first and writes it after.
   */
  private class PumpProgress(pipeOutput: OutputStream) {
    private var sent = 0L
    private var passedOn = 0L

    val output: OutputStream = new OutputStream {
      override def write(b: Int): Unit = {
        pipeOutput.write(b)
        PumpProgress.this.synchronized { sent += 1 }
      }
      override def write(b: Array[Byte], off: Int, len: Int): Unit = {
        pipeOutput.write(b, off, len)
        PumpProgress.this.synchronized { sent += len }
      }
    }

    def pumped(bytes: Int): Unit = synchronized {
      passedOn += bytes
      notifyAll()
    }

    def awaitPumped(): Unit = synchronized {
      while (passedOn < sent) wait()
    }
  }

  /**
   * Manages the system stream management logic necessary as part of the prompt. Intercepts
   * both stdout/stderr streams, ensuring the prompt is cleared before any output is printed,
   * and ensuring the prompt is re-printed after the streams have become quiescent.
   */
  private class StreamManager(
      enableTicker: Boolean,
      systemStreams0: SystemStreams,
      getCurrentPrompt: () => Array[Byte],
      interactive: () => Boolean,
      paused: () => Boolean,
      synchronizer: AnyRef
  ) {

    // We force both stdout and stderr streams into a single `Piped*Stream` pair via
    // `ProxyStream`, as we need to preserve the ordering of writes to each individual
    // stream, and also need to know when *both* streams are quiescent so that we can
    // print the prompt at the bottom
    val pipe = PipeStreams()
    private val progress = PumpProgress(pipe.output)
    val proxyOut = ProxyStream.Output(progress.output, ProxyStream.OUT)
    val proxyErr = ProxyStream.Output(progress.output, ProxyStream.ERR)
    val proxySystemStreams = SystemStreams(
      PrintStream(proxyOut),
      PrintStream(proxyErr),
      systemStreams0.in
    )

    def awaitPumperEmpty(): Unit = progress.awaitPumped()

    @volatile var lastPromptHeight = 0

    private val clearScreenBytes = AnsiNav.clearScreen(0).getBytes

    def currentPromptBytes(): Array[Byte] = {
      val isInteractive = interactive()
      val promptBytes = if (!paused()) {
        val currentPrompt = getCurrentPrompt()
        if (isInteractive) lastPromptHeight = String(currentPrompt).linesIterator.size
        else lastPromptHeight = 0
        currentPrompt
      } else {
        lastPromptHeight = 0
        Array.emptyByteArray
      }

      if (isInteractive) promptBytes ++ clearScreenBytes else promptBytes
    }

    def writeCurrentPrompt(): Unit = systemStreams0.err.write(currentPromptBytes())

    def moveUpBytes() = {
      if (lastPromptHeight == 0) Array.emptyByteArray
      else (AnsiNav.left(9999) + AnsiNav.up(lastPromptHeight)).getBytes
    }

    def refreshPrompt(): Unit = synchronizer.synchronized {
      // Keep a repaint in one upstream write so RPC transport cannot expose the cursor mid-redraw.
      systemStreams0.err.write(moveUpBytes() ++ currentPromptBytes())
    }

    object pumper extends ProxyStream.Pumper(
          pipe.input,
          systemStreams0.out,
          systemStreams0.err,
          synchronizer
        ) {
      private var lastCharWritten = 0.toChar

      // Bytes written since the last `preRead`, reported to `progress` only there,
      // so that waiters also see the prompt re-printed below them
      private var unreported = 0

      override def preRead(src: InputStream): Unit = {
        reprintPromptIfQuiescent(src)
        if (unreported > 0) {
          progress.pumped(unreported)
          unreported = 0
        }
      }

      // Make sure we synchronize everywhere
      private def reprintPromptIfQuiescent(src: InputStream): Unit = synchronizer.synchronized {

        if (
          enableTicker &&
          // Only bother printing the prompt after the streams have become quiescent
          // and there is no more stuff to print. This helps us avoid printing the prompt on
          // every small write when most such prompts will get immediately over-written
          // by subsequent writes
          src.available() == 0 &&
          // For non-interactive mode, the prompt is printed at regular intervals in
          // `promptUpdaterThread`, and isn't printed as part of normal writes
          interactive() &&
          // Do not print the prompt when it is paused. Ideally stream redirecting would
          // prevent any writes from coming to this stream when paused, somehow writes
          // sometimes continue to come in, so just handle them gracefully.
          !paused() &&
          // Only print the prompt when the last character that was written is a newline,
          // to ensure we don't cut off lines halfway
          lastCharWritten == '\n'
        ) {
          synchronizer.synchronized {
            // `preRead` may be run more than once per `write` call, and so we
            // only write out the current prompt if it has not already been written
            if (lastPromptHeight == 0) writeCurrentPrompt()
            systemStreams0.err.flush()
          }
        }
      }

      override def write(dest: OutputStream, buf: Array[Byte], end: Int): Unit =
        try write0(dest, buf, end)
        finally unreported += end + 1 // the frame's data and its one-byte header

      private def write0(dest: OutputStream, buf: Array[Byte], end: Int): Unit = {
        if (enableTicker && interactive()) {
          lastCharWritten = buf(end - 1).toChar
          synchronizer.synchronized {
            systemStreams0.err.write(moveUpBytes())
            lastPromptHeight = 0
          }
          // Clear each line as they are drawn, rather than relying on clearing
          // the entire screen before each batch of writes, to try and reduce the
          // amount of terminal flickering in slow terminals (e.g. windows)
          // https://stackoverflow.com/questions/71452837/how-to-reduce-flicker-in-terminal-re-drawing
          PromptLoggerUtil.streamToPrependNewlines(dest, buf, end, AnsiNav.clearLine(0).getBytes)
        } else {
          dest.write(buf, 0, end)
        }
      }
    }

    val pumperThread = Thread(pumper, "prompt-logger-stream-pumper-thread")
    pumperThread.start()

    def close(): Unit = {
      // Close the write side of the pipe first but do not close the read side, so
      // the `pumperThread` can continue reading remaining text in the pipe buffer
      // before terminating on its own
      ProxyStream.sendEnd(
        pipe.output,
        0 // exit code value is not used since this ProxyStream doesn't wrap a subprocess
      )

      pipe.output.close()
      pumperThread.join()
    }
  }

  /**
   * Manages the state and logic necessary to render the status lines making up the prompt.
   * Needs to maintain state to implement debouncing logic to ensure the prompt changes
   * "smoothly" even as the underlying statuses may be rapidly changed during evaluation.
   */
  private class PromptLineState(
      titleText: fansi.Str,
      startTimeMillis: Long,
      consoleDims: () => (Option[Int], Option[Int]),
      currentTimeMillis: () => Long,
      highlightColor: fansi.Attrs
  ) {
    private val statuses = collection.mutable.SortedMap
      .empty[Seq[String], Status](using PromptLoggerUtil.seqStringOrdering)

    private var headerPrefix = ""
    // Pre-compute the prelude and current prompt as byte arrays so that
    // writing them out is fast, since they get written out very frequently

    @volatile private var currentPromptBytes: Array[Byte] = Array[Byte]()

    def getCurrentPrompt() = currentPromptBytes

    def updatePrompt(ending: Boolean = false): Boolean = {
      val now = currentTimeMillis()
      for (k <- statuses.keySet) {
        val removedTime = statuses(k).beginTransitionTime
        if (statuses(k).next.isEmpty && (now - removedTime > statusRemovalRemoveDelayMillis)) {
          statuses.remove(k)
        }
      }

      // For the ending prompt, make sure we clear out all
      // the statuses to only show the header alone
      if (ending) statuses.clear()

      val (termWidth0, termHeight0) = consoleDims()
      val interactive = consoleDims()._1.nonEmpty
      // don't show prompt for non-interactive terminal
      val currentPromptLines = renderPrompt(
        termWidth0.getOrElse(defaultTermWidth),
        termHeight0.getOrElse(defaultTermHeight),
        now,
        startTimeMillis,
        if (headerPrefix.isEmpty) "" else s"$headerPrefix]",
        if (ending) titleText else highlightColor(titleText),
        statuses.toSeq.map { case (k, v) => (k.mkString("-"), v) },
        interactive = interactive
      )

      val oldPromptBytes = currentPromptBytes
      currentPromptBytes =
        renderPromptWrapped(currentPromptLines.map(_.toString), interactive).getBytes

      !java.util.Arrays.equals(oldPromptBytes, currentPromptBytes)
    }

    def clearStatuses(): Unit = { statuses.clear() }
    def setHeaderPrefix(s: String): Unit = { headerPrefix = s }

    def setDetail(key: Seq[String], detail: String): Unit = {
      statuses.updateWith(key)(_.map(se => se.copy(next = se.next.map(_.copy(detail = detail)))))
    }

    def setCurrent(key: Seq[String], sOpt: Option[fansi.Str]): Option[Status] = {

      val now = currentTimeMillis()
      def stillTransitioning(status: Status) = {
        status.beginTransitionTime + statusRemovalHideDelayMillis > now
      }
      val sOptEntry = sOpt.map(StatusEntry(_, now, ""))
      statuses.updateWith(key) {
        case None =>
          statuses.find { case (_, v) => v.next.isEmpty } match {
            case Some((reusableKey, reusableValue)) =>
              statuses.remove(reusableKey)
              Some(reusableValue.copy(next = sOptEntry))
            case None => Some(Status(sOptEntry, now, None))
          }

        case Some(existing) =>
          Some(
            // If still performing a transition, do not update the `prevTransitionTime`
            // since we do not want to delay the transition that is already in progress
            if (stillTransitioning(existing)) existing.copy(next = sOptEntry)
            else existing.copy(next = sOptEntry, beginTransitionTime = now, prev = existing.next)
          )
      }
    }
  }

}
