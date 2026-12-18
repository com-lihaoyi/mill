package mill.javalib.api.internal

import mill.api.JsonFormatters.*
import mill.api.daemon.internal.{Problem, ProblemAction, ProblemTextEdit, Severity}

/** A [[Problem]] that is sent over RPC. */
case class RpcProblem(
    category: String,
    severity: Severity,
    message: String,
    position: RpcProblemPosition,
    diagnosticCode: Option[RpcDiagnosticCode],
    override val actions: Seq[RpcProblemAction] = Nil
) extends Problem derives upickle.ReadWriter
object RpcProblem {
  def apply(p: Problem): RpcProblem = apply(
    category = p.category,
    severity = p.severity,
    message = p.message,
    position = RpcProblemPosition(p.position),
    diagnosticCode = p.diagnosticCode.map(RpcDiagnosticCode.apply),
    actions = p.actions.map(RpcProblemAction.apply)
  )
}

/** A [[ProblemAction]] that is sent over RPC. */
case class RpcProblemAction(
    title: String,
    description: Option[String],
    edits: Seq[RpcProblemTextEdit]
) extends ProblemAction derives upickle.ReadWriter
object RpcProblemAction {
  def apply(a: ProblemAction): RpcProblemAction = apply(
    title = a.title,
    description = a.description,
    edits = a.edits.map(RpcProblemTextEdit.apply)
  )
}

/** A [[ProblemTextEdit]] that is sent over RPC. */
case class RpcProblemTextEdit(
    position: RpcProblemPosition,
    newText: String
) extends ProblemTextEdit derives upickle.ReadWriter
object RpcProblemTextEdit {
  def apply(e: ProblemTextEdit): RpcProblemTextEdit = apply(
    position = RpcProblemPosition(e.position),
    newText = e.newText
  )
}
