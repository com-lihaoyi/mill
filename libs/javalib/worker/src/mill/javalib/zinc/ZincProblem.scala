package mill.javalib.zinc

import mill.api.daemon.internal.*

import scala.jdk.CollectionConverters.*
import scala.jdk.OptionConverters.*

@internal
class ZincProblem(base: xsbti.Problem) extends Problem {
  override def category: String = base.category()

  override def severity: Severity = base.severity() match {
    case xsbti.Severity.Info => mill.api.daemon.internal.Info
    case xsbti.Severity.Warn => mill.api.daemon.internal.Warn
    case xsbti.Severity.Error => mill.api.daemon.internal.Error
  }

  override def message: String = base.message()

  override def position: ProblemPosition = ZincProblemPosition(base.position())

  override def diagnosticCode: Option[DiagnosticCode] =
    base.diagnosticCode().toScala.map(ZincDiagnosticCode(_))

  override def actions: Seq[ProblemAction] = base.actions().asScala.toSeq.map(ZincProblemAction(_))
}

@internal
final case class ZincProblemAction(base: xsbti.Action) extends ProblemAction {
  override def title: String = base.title()
  override def description: Option[String] = base.description().toScala
  override def edits: Seq[ProblemTextEdit] =
    base.edit().changes().asScala.toSeq.map(ZincProblemTextEdit(_))
}

@internal
final case class ZincProblemTextEdit(base: xsbti.TextEdit) extends ProblemTextEdit {
  override def position: ProblemPosition = ZincProblemPosition(base.position())
  override def newText: String = base.newText()
}
