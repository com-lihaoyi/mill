package mill.api

import mill.api.internal.NamedParameterOnlyDummy
import mill.constants.PathVars
import os.Path

import scala.annotation.unused
import scala.util.DynamicVariable

type MappedRoots = Seq[(key: String, path: os.Path)]

object MappedRoots extends MappedRootsImpl

trait MappedRootsImpl {

  private val rootMapping: DynamicVariable[MappedRoots] = DynamicVariable(Seq())

  def get: MappedRoots = rootMapping.value

  def toMap: Map[String, os.Path] = get.map(m => (m.key, m.path)).toMap

  def withMillDefaults[T](
      @unused t: NamedParameterOnlyDummy = new NamedParameterOnlyDummy,
      outPath: os.Path,
      workspacePath: os.Path = BuildCtx.workspaceRoot,
      homePath: os.Path = os.home
  )(thunk: => T): T = withMapping(
    Seq(
      (PathVars.MILL_OUT, outPath),
      (PathVars.WORKSPACE, workspacePath),
      // TODO: add coursier here
      (PathVars.HOME, homePath)
    )
  )(thunk)

  private def logMapping(): Unit = {
    if (sys.env.getOrElse("MILL_LOG_DIRS", "0") == "1")
      System.err.println(s"Mapping: ${rootMapping.value}")
  }

  def withMapping[T](mapping: MappedRoots)(thunk: => T): T = withMapping(_ => mapping)(thunk)

  def withMapping[T](mapping: MappedRoots => MappedRoots)(thunk: => T): T = {
    val newMapping = mapping(rootMapping.value)
    val changed = rootMapping.value != newMapping
    if (changed) {
      // TODO: check for a stable ordering, sub-paths first
      // Since non-unique paths are allowed (e.g. WORKSPACE == HOME), we should de-prioritize HOME

      var seenKeys = Set[String]()
      var seenPaths = Set[os.Path]()
      newMapping.foreach { case m =>
        require(!m.key.startsWith("$"), "Key must not start with a `$`.")
        require(m.key != PathVars.ROOT, s"Invalid key, '${PathVars.ROOT}' is a reserved key name.")
        require(
          !seenKeys.contains(m.key),
          s"Key must be unique, but '${m.key}' was given multiple times."
        )
        // HOME is a special case
        if (m.key != PathVars.HOME) require(
          !seenPaths.contains(m.path),
          s"Paths must be unique, but '${m.path}' was given multiple times."
        )
        seenKeys += m.key
        seenPaths += m.path
      }
      try rootMapping.withValue(newMapping.sorted(using MappedRootOrdering)) {
          logMapping()
          thunk
        }
      finally logMapping()
    } else {
      thunk
    }
  }

  def encodeKnownRootsInPath(p: os.Path): String = {
    MappedRoots.get.collectFirst {
      case rep if p.startsWith(rep.path) =>
        s"$$${rep.key}${
            if (p != rep.path) {
              s"/${p.subRelativeTo(rep.path).toString()}"
            } else ""
          }"
    }.getOrElse(p.toString)
  }

  def decodeKnownRootsInPath(encoded: String): String = {
    if (encoded.startsWith("$")) {
      val offset = 1 // "$".length
      MappedRoots.get.collectFirst {
        case mapping if encoded.startsWith(mapping.key, offset) =>
          s"${mapping.path.toString}${encoded.substring(mapping.key.length + offset)}"
      }.getOrElse(encoded)
    } else {
      encoded
    }
  }

  /**
   * Use this to assert at runtime, that a root path with the given `key` is defined.
   *
   * @throws NoSuchElementException when no path was mapped under the given `key`.
   */
  def requireMappedPaths(key: String*): Unit = {
    val map = toMap
    for {
      singleKey <- key
    } {
      if (!map.contains(singleKey))
        throw new NoSuchElementException(s"No root path mapping defined for '${key}'")
    }
  }

  object MappedRootOrdering extends Ordering[(key: String, path: os.Path)] {
    override def compare(x: (key: String, path: Path), y: (key: String, path: Path)): Int = {
      val xx = x.path.segments.toSeq
      val yy = y.path.segments.toSeq

      if (xx == yy) {
        // Since HOME can be the same as some other path, we prefer the other mapping
        if (x.key != y.key && x.key == PathVars.HOME) 1
        else if (x.key != y.key && y.key == PathVars.HOME) -1
        else 0
      }
      // Prefer the more concrete mapping
      else if (xx.startsWith(yy)) -1
      else if (yy.startsWith(xx)) 1
      else 0
    }
  }

}
