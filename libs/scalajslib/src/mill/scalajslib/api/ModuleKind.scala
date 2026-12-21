package mill.scalajslib.api

import upickle.ReadWriter

enum ModuleKind derives ReadWriter {
  case NoModule
  case CommonJSModule
  case ESModule

  /**
   * A WebAssembly component implementing the Component Model.
   * Requires a Scala.js linker that supports the Component Model (such as
   * [[https://github.com/scala-wasm/scala-wasm scala-wasm]], configured via
   * [[mill.scalajslib.ScalaJSModule.scalaJSOrganization]]) and
   * [[mill.scalajslib.ScalaJSModule.scalaJSUseWebAssembly]].
   */
  case WasmComponent

  /**
   * A bare WebAssembly module, without JavaScript interop or glue code.
   * Requires Scala.js >= 1.23.0. This module kind enables the Wasm backend
   * automatically. Running or testing via Mill requires `JsEnvConfig.NodeJs`
   * with a Wasm 3.0-capable Node.js runtime (such as Node.js 25+) and, for
   * tests, a framework whose runtime does not use JavaScript interop (such as
   * [[mill.scalajslib.TestScalaJSModule.Junit4ScalaJs]]).
   */
  case WasmModule
}
