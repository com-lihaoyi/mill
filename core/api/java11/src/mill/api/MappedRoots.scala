package mill.api

import mill.api.daemon.internal.NonFatal
import mill.api.internal.NamedParameterOnlyDummy
import mill.constants.{DebugLog, PathVars}

import scala.annotation.unused
import scala.util.DynamicVariable
import scala.math.Ordering.Implicits.given

type MappedRoots = Seq[(key: String, path: os.Path)]

object MappedRoots extends MappedRootsImpl

trait MappedRootsImpl {

  private val rootMapping: DynamicVariable[MappedRoots] = DynamicVariable(Seq())

  /**
   * The current mappings, with the more specific mappings coming first.
   */
  def get: MappedRoots = rootMapping.value

  def toMap: Map[String, os.Path] = get.map(m => (m.key, m.path)).toMap

  def withMillDefaults[T](
      @unused t: NamedParameterOnlyDummy = new NamedParameterOnlyDummy,
      outPath: os.Path,
      workspacePath: os.Path = BuildCtx.workspaceRoot,
      homePath: os.Path = os.home,
      // We use null here, so we can calc some default from the value of homePath
      @com.lihaoyi.unroll
      coursierCachePath: os.Path = null
  )(thunk: => T): T = {
    val coursierCachePath0 = Option(coursierCachePath).getOrElse(coursierCachePathDefault(homePath))
    withMapping(
      Seq(
        (PathVars.MILL_OUT, outPath),
        (PathVars.WORKSPACE, workspacePath),
        (PathVars.COURSIER, coursierCachePath0),
        (PathVars.HOME, homePath)
      )
    )(thunk)
  }

  private def coursierCachePathDefault(home: os.Path): os.Path =
    try {
      import scala.reflect.Selectable.reflectiveSelectable

      // mill.util.CoursierConfig.default().cacheLocation
      val cl = getClass().getClassLoader().loadClass("mill.util.CoursierConfig")
      val mDefault = cl.getMethod("default")
      val cacheLocation =
        mDefault.invoke(null).asInstanceOf[{ def cacheLocation: String }].cacheLocation

      os.Path(cacheLocation)
    } catch {
      case NonFatal(_) =>
        DebugLog("Could not use CoursierConfig.default() via reflection")
        home / ".cache/coursier/v1"
    }

  private def logMapping(): Unit = {
    if (sys.env.getOrElse("MILL_LOG_DIRS", "0") == "1")
      System.err.println(s"Mapping: ${rootMapping.value}")
  }

  /**
   * Provide the current mapping and use it in the given `thunk`. The provided mapping might be re-ordered
   * according to [[MappedRootOrdering]] to ensure more specific roots match first.
   * Duplicates are not allowed, with `HOME` being the exception.
   */
  def withMapping[T](mapping: MappedRoots)(thunk: => T): T = withMapping(_ => mapping)(thunk)

  /**
   * Customize the current mapping adn use it in the given `thunk`. The provided mapping might be re-ordered
   * according to [[MappedRootOrdering]] to ensure more specific roots match first.
   * Duplicates are not allowed, with `HOME` being the exception.
   */
  def withMapping[T](mapping: MappedRoots => MappedRoots)(thunk: => T): T = {
    val newMapping = mapping(rootMapping.value)
    val changed = rootMapping.value != newMapping
    if (changed) {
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
    override def compare(x: (key: String, path: os.Path), y: (key: String, path: os.Path)): Int = {
      assert(x.key != y.key, s"All keys must be distinct. '${x}' is not.")

      val xx = x.path.segments.toSeq
      val yy = y.path.segments.toSeq

      if (xx == yy) {
        // Since HOME can be the same as some other path, we prefer the other mapping
        if (x.key == PathVars.HOME) 1
        else if (y.key == PathVars.HOME) -1
        else 0
      }
      // sub-paths come first
      else if (xx.startsWith(yy)) -1
      else if (yy.startsWith(xx)) 1
      else implicitly[Ordering[Seq[String]]].compare(xx, yy)
    }
  }

}
