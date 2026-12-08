package mill.bsp.worker

import java.util.concurrent.CompletableFuture
import scala.jdk.CollectionConverters.*
import ch.epfl.scala.bsp4j.{
  JavaBuildServer,
  JavacOptionsItem,
  JavacOptionsParams,
  JavacOptionsResult
}
import mill.api.daemon.internal.ModuleAdapter
import mill.api.daemon.internal.bsp.BspJavaModuleApi
import mill.bsp.worker.Utils.sanitizeUri

private trait EndpointsJava extends JavaBuildServer with EndpointsApi {

  override def buildTargetJavacOptions(javacOptionsParams: JavacOptionsParams)
      : CompletableFuture[JavacOptionsResult] =
    handlerTasks(
      targetIds = _ => javacOptionsParams.getTargets.asScala,
      tasks = {
        // We ignore all non-JavaModule
        case ModuleAdapter[BspJavaModuleApi](m) =>
          m.bspBuildTargetJavacOptions(
            sessionInfo.clientType.mergeResourcesIntoClasses,
            sessionInfo.clientWantsSemanticDb
          )
      },
      requestDescription = "Getting javac options of {}",
      originId = ""
    ) { (ctx, _) =>
      val res = ctx.value(ctx.evaluator)
      new JavacOptionsItem(
        ctx.id,
        res.javacOptions.asJava,
        res.classpath.asJava,
        sanitizeUri(res.classesPath)
      )

    } { (values, _, _) =>
      JavacOptionsResult(values)
    }
}
