package mill.scalajslib.worker.api

private[scalajslib] enum ModuleKind {
  case NoModule
  case CommonJSModule
  case ESModule
  case WasmComponent

  /**
   * A bare WebAssembly module, without JavaScript interop or glue code.
   * Requires Scala.js >= 1.23.0. This module kind enables the Wasm backend
   * automatically. Running or testing via Mill requires `JsEnvConfig.NodeJs`
   * with a Wasm 3.0-capable Node.js runtime (such as Node.js 25+).
   */
  case WasmModule
}
