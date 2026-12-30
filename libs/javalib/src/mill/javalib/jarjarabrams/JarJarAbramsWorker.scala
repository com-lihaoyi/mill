package mill.javalib.jarjarabrams

import java.io.InputStream

trait JarJarAbramsWorker {
  type UnopenedInputStream = () => InputStream

  def apply(
      relocates: Seq[(String, String)],
      name: String,
      inputStream: UnopenedInputStream
  ): Option[(String, UnopenedInputStream)]
}
