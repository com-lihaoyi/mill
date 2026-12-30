package mill.javalib.scalameta

trait SemanticDbProcessor {
  def postProcess(
      originalCode: String,
      originalPath: os.RelPath,
      adjust: Int => Option[Int],
      orig: os.Path
  ): Array[Byte]
}
