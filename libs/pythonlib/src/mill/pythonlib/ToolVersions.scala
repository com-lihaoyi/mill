package mill.pythonlib

/** Default versions of the Python tools Mill runs, from `tools/requirements.txt`. */
private[pythonlib] object ToolVersions {

  private val versions: Map[String, String] = {
    val resource = "tools/requirements.txt"
    val stream = Option(getClass.getResourceAsStream(resource))
      .getOrElse(sys.error(s"Missing resource mill/pythonlib/$resource"))
    try
      scala.io.Source.fromInputStream(stream, "UTF-8").getLines()
        .map(_.trim)
        .filter(line => line.nonEmpty && !line.startsWith("#"))
        .map { line =>
          line.split("==") match {
            case Array(name, version) => name.trim -> version.trim
            case _ => sys.error(s"Unexpected line in mill/pythonlib/$resource: $line")
          }
        }
        .toMap
    finally stream.close()
  }

  def version(tool: String): String =
    versions.getOrElse(tool, sys.error(s"No version for $tool in mill/pythonlib/tools/requirements.txt"))

  /** A pinned requirement such as `ruff==0.16.10`. */
  def requirement(tool: String): String = s"$tool==${version(tool)}"
}
