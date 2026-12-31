package mill.javalib.jarjarabrams.impl

import mill.javalib.jarjarabrams.JarJarAbramsWorker
import com.eed3si9n.jarjarabrams.{ShadePattern, Shader}

import java.io.{ByteArrayInputStream, InputStream}

object JarJarAbramsWorkerImpl extends JarJarAbramsWorker {
  type UnopenedInputStream = () => InputStream

  override def apply(
      relocates: Seq[(String, String)],
      name: String,
      inputStream: UnopenedInputStream
  ): Option[(String, UnopenedInputStream)] = {
    val shadeRules = relocates.map {
      case (from, to) => ShadePattern.Rename(List(from -> to)).inAll
    }
    if (shadeRules.isEmpty) Some(name -> inputStream)
    else {
      val shader = Shader.bytecodeShader(shadeRules, verbose = false, skipManifest = true)
      val is = inputStream()
      shader(is.readAllBytes(), name).map {
        case (bytes, name) =>
          name ->
            (() => new ByteArrayInputStream(bytes) { override def close(): Unit = is.close() })
      }
    }
  }
}
