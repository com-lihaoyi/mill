package mill.resolve

import mainargs.{MainData, TokenGrouping}
import mill.api.internal.{Reflect, Resolved, RootModule0, SimpleTaskTokenReader}
import mill.api.{
  DefaultTaskModule,
  Discover,
  ExternalModule,
  Module,
  Result,
  Segments,
  SelectMode,
  Task
}
import mill.api.internal.ParseArgs

object Resolve {
  private[mill] object ScriptModuleQuery {
    val AllPrecompiledModules = "\u0000mill.resolve.allPrecompiledModules"
    val DirectPrecompiledModules = "\u0000mill.resolve.directPrecompiledModules"
  }

  object Segments extends Resolve[Segments] {
    def handleResolved(
        rootModule: RootModule0,
        rootModulePrefix: String,
        resolved: Seq[Resolved],
        args: Seq[String],
        selector: Segments,
        nullCommandDefaults: Boolean,
        allowPositionalCommandArgs: Boolean,
        resolveToModuleTasks: Boolean,
        cache: ResolveCore.Cache
    ) = {
      Result.Success(resolved.map(_.fullSegments))
    }

    override def deduplicate(items: List[Segments]): List[Segments] = items.distinct
  }

  object Raw extends Resolve[Resolved] {
    def handleResolved(
        rootModule: RootModule0,
        rootModulePrefix: String,
        resolved: Seq[Resolved],
        args: Seq[String],
        selector: Segments,
        nullCommandDefaults: Boolean,
        allowPositionalCommandArgs: Boolean,
        resolveToModuleTasks: Boolean,
        cache: ResolveCore.Cache
    ) = {
      Result.Success(resolved)
    }

    override def deduplicate(items: List[Resolved]): List[Resolved] = items.distinct
  }

  object Inspect extends Resolve[Either[Module, Task.Named[?]]] {
    def handleResolved(
        rootModule: RootModule0,
        rootModulePrefix: String,
        resolved: Seq[Resolved],
        args: Seq[String],
        selector: Segments,
        nullCommandDefaults: Boolean,
        allowPositionalCommandArgs: Boolean,
        resolveToModuleTasks: Boolean,
        cache: ResolveCore.Cache
    ) = {

      val taskList: Seq[Result[Either[Module, Option[Task.Named[?]]]]] = resolved.map {
        case m: Resolved.Module =>
          ResolveCore.instantiateModule(
            rootModule,
            rootModulePrefix,
            m.taskSegments,
            cache
          ).map(Left(_))

        case t =>
          Resolve
            .Tasks
            .handleTask(
              rootModule,
              rootModulePrefix,
              args,
              nullCommandDefaults,
              allowPositionalCommandArgs,
              cache,
              t
            )
            .map(Right(_))
      }

      val sequenced = Result.sequence(taskList)

      sequenced.map(flattened =>
        flattened.flatMap {
          case Left(m) => Some(Left(m))
          case Right(None) => None
          case Right(Some(t)) => Some(Right(t))
        }
      )
    }

  }

  object Tasks extends Resolve[Task.Named[Any]] {
    private[Resolve] def handleTask(
        rootModule: RootModule0,
        rootModulePrefix: String,
        args: Seq[String],
        nullCommandDefaults: Boolean,
        allowPositionalCommandArgs: Boolean,
        cache: ResolveCore.Cache,
        task: Resolved
    ) = task match {
      case r: Resolved.NamedTask =>
        ResolveCore
          .instantiateModule(rootModule, rootModulePrefix, r.taskSegments.init, cache)
          .flatMap(instantiateNamedTask(r, _, cache))
          .map(Some(_))

      case r: Resolved.Command =>
        ResolveCore
          .instantiateModule(rootModule, rootModulePrefix, r.taskSegments.init, cache)
          .flatMap { mod =>
            instantiateCommand(
              rootModule,
              r,
              mod,
              args,
              nullCommandDefaults,
              allowPositionalCommandArgs
            )
          }
          .map(Some(_))

      case r: Resolved.Module =>
        ResolveCore.instantiateModule(
          rootModule,
          rootModulePrefix,
          r.taskSegments,
          cache
        ).flatMap {
          case value: DefaultTaskModule =>
            val defaultTaskName = value.defaultTask()
            val directChildrenOrErr = ResolveCore.resolveDirectChildren(
              rootModule,
              r.rootModulePrefix,
              value.getClass,
              Some(defaultTaskName),
              value.moduleSegments,
              cache = cache
            )

            directChildrenOrErr.flatMap(directChildren =>
              directChildren.headOption match {
                case None =>
                  val msg =
                    s"Cannot resolve default task '${defaultTaskName}' of module '${value.moduleSegments.render}'. "
                  val issue = defaultTaskName match {
                    case null => "The task name must not be null."
                    case s if s.isBlank => "The task name must not be empty or blank."
                    case _ => s"Check that the task name is spelled correctly."
                  }
                  Result.Failure(msg + issue)

                case Some(r: Resolved.NamedTask) =>
                  instantiateNamedTask(r, value, cache).map(Some(_))
                case Some(r: Resolved.Command) =>
                  instantiateCommand(
                    rootModule,
                    r,
                    value,
                    args,
                    nullCommandDefaults,
                    allowPositionalCommandArgs
                  ).map(Some(_))
                case r => sys.error("Unexpected direct child " + r + " of " + r)
              }
            )
          case _ => Result.Success(None)
        }

    }
    def handleResolved(
        rootModule: RootModule0,
        rootModulePrefix: String,
        resolved: Seq[Resolved],
        args: Seq[String],
        selector: Segments,
        nullCommandDefaults: Boolean,
        allowPositionalCommandArgs: Boolean,
        resolveToModuleTasks: Boolean,
        cache: ResolveCore.Cache
    ) = {

      val taskList: Seq[Result[Option[Task.Named[?]]]] = resolved.map(handleTask(
        rootModule,
        rootModulePrefix,
        args,
        nullCommandDefaults,
        allowPositionalCommandArgs,
        cache,
        _
      ))

      val sequenced = Result.sequence(taskList).map(_.flatten)

      sequenced.flatMap(flattened =>
        if (flattened.isEmpty)
          Result.Failure(s"Cannot find default task to evaluate for module ${selector.render}")
        else {
          // Only commands take arguments. Arguments given to any other task are
          // most likely further tasks that were meant to be separated with `+`
          val nonCommands = flattened.filter(!_.isInstanceOf[Task.Command[?]])
          if (args.nonEmpty && nonCommands.nonEmpty)
            Result.Failure(nonCommandArgsError(nonCommands.map(_.ctx.segments.render), args))
          else Result.Success(flattened.asInstanceOf[Seq[Task.Named[Any]]])
        }
      )
    }

    private def nonCommandArgsError(taskNames: Seq[String], args: Seq[String]): String = {
      val (subject, verb, were) =
        if (taskNames.size == 1) ("Task", "does", "was")
        else ("Tasks", "do", "were")
      val sep = ParseArgs.TaskSeparator
      s"$subject ${taskNames.mkString(", ")} $verb not take any arguments, " +
        s"but $were given: ${args.mkString(" ")}. " +
        s"To run multiple tasks, separate them with `$sep`, e.g. `foo.compile $sep bar.compile`"
    }

    override def deduplicate(items: List[Task.Named[Any]]): List[Task.Named[Any]] =
      items.distinctBy(_.ctx.segments)
  }

  private def instantiateNamedTask(
      r: Resolved.NamedTask,
      p: Module,
      cache: ResolveCore.Cache
  ): Result[Task.Named[?]] = {
    val taskName = r.taskSegments.last.value
    r.superSuffix match {
      // Super task - invoke the parent class method directly
      case Some(parentClass) => instantiateSuperTask(p, parentClass, taskName, cache)
      case None => // Regular task instantiation
        val (definition, _) = Reflect
          .reflect(
            p.getClass,
            classOf[Task.Named[?]],
            _ == taskName,
            true,
            getMethods = cache.getMethods
          )
          .head

        mill.api.ExecResult.catchWrapException(definition.invoke(p).asInstanceOf[Task.Named[?]])
    }
  }

  private def instantiateSuperTask(
      p: Module,
      parentClass: Class[?],
      taskName: String,
      cache: ResolveCore.Cache
  ): Result[Task.Named[?]] = {
    import java.lang.invoke.{MethodHandles, MethodType}

    mill.api.ExecResult.catchWrapException {
      // Find the method on the parent class to get its exact return type
      val (method, _) = Reflect
        .reflect(
          parentClass,
          classOf[Task.Named[?]],
          _ == taskName,
          noParams = true,
          getMethods = cache.getMethods
        )
        .headOption
        .getOrElse(
          throw new NoSuchMethodException(
            s"Cannot find method $taskName on class ${parentClass.getName}"
          )
        )

      // Use MethodHandle.findSpecial to invoke the parent class method directly,
      // bypassing virtual dispatch. We use `parentClass` itself as the special-caller
      // (rather than `p.getClass`) so that interface (trait) methods are invoked
      // correctly even when `parentClass` is only an indirect superinterface of `p`'s
      // concrete class: `invokespecial` of an interface method requires that interface
      // to be a *direct* superinterface of the special-caller, which is only guaranteed
      // when the special-caller is the declaring interface itself.
      val lookup = MethodHandles.privateLookupIn(parentClass, MethodHandles.lookup())
      val methodType = MethodType.methodType(method.getReturnType)
      val handle = lookup.findSpecial(parentClass, taskName, methodType, parentClass)

      handle.invoke(p).asInstanceOf[Task.Named[?]]
    }
  }

  private def instantiateCommand(
      rootModule: RootModule0,
      r: Resolved.Command,
      p: Module,
      args: Seq[String],
      nullCommandDefaults: Boolean,
      allowPositionalCommandArgs: Boolean
  ) = {
    mill.api.ExecResult.catchWrapException {
      val invoked = invokeCommand0(
        p,
        r.taskSegments.last.value,
        p match {
          case e: ExternalModule => e.moduleCtx.discover
          case _ => rootModule.moduleCtx.discover
        },
        args,
        nullCommandDefaults,
        allowPositionalCommandArgs
      )

      invoked
    }.flatten
  }

  private def invokeCommand0(
      module: mill.api.Module,
      name: String,
      discover: Discover,
      rest: Seq[String],
      nullCommandDefaults: Boolean,
      allowPositionalCommandArgs: Boolean
  ): Result[Task.Command[?]] = {
    val ep = discover.resolveEntrypoint(module.getClass, name)
      .getOrElse(
        sys.error(
          s"Unable to resolve command $name on module $module of class ${module.getClass}"
        )
      )
    def withNullDefault(a: mainargs.ArgSig): mainargs.ArgSig = {
      if (a.default.nonEmpty) a
      else if (nullCommandDefaults) {
        a.reader match {
          // For TokensReader.Class (e.g., mainargs.ParserForClass), we replace the reader
          // with a Constant reader that returns null. This prevents mainargs from trying
          // to recursively parse nested fields that may have required parameters without
          // defaults, which would cause None.get failures in mainargs.Invoker.makeReadCall
          case _: mainargs.TokensReader.Class[?] =>
            val nullReader = new mainargs.TokensReader.Constant[Any] {
              def read() = Right(null)
            }
            a.copy(default = Some(_ => null), reader = nullReader)
          case _ =>
            a.copy(default =
              if (a.reader.isInstanceOf[SimpleTaskTokenReader[?]]) Some(_ => Task.Anon(null))
              else Some(_ => null)
            )
        }
      } else a
    }

    val flattenedArgSigsWithDefaults = ep
      .flattenedArgSigs
      .map { case (arg, term) => (withNullDefault(arg), term) }

    mainargs.TokenGrouping.groupArgs(
      rest,
      flattenedArgSigsWithDefaults,
      allowPositional = allowPositionalCommandArgs,
      allowRepeats = false,
      allowLeftover = ep.argSigs0.exists(_.reader.isLeftover),
      nameMapper = mainargs.Util.kebabCaseNameMapper
    ).flatMap { (grouped: TokenGrouping[Any]) =>
      val mainData = ep.asInstanceOf[MainData[Any, Any]]
      val mainDataWithDefaults = mainData
        .copy(argSigs0 = mainData.argSigs0.map(withNullDefault))

      mainargs.Invoker.invoke(
        module,
        mainDataWithDefaults,
        grouped
      )
    } match {
      case mainargs.Result.Success(v: Task.Command[_]) => Result.Success(v)
      case mainargs.Result.Failure.Exception(e) =>
        Result.Failure.fromException(e, new java.lang.Exception().getStackTrace.length)
      case f: mainargs.Result.Failure =>
        Result.Failure(
          mainargs.Renderer.renderResult(
            ep,
            f,
            totalWidth = 100,
            printHelpOnError = true,
            docsOnNewLine = false,
            customName = None,
            customDoc = None,
            sorted = true,
            nameMapper = mainargs.Util.nullNameMapper
          )
        )
      case _ => ???
    }
  }
}

trait Resolve[T] {
  def handleResolved(
      rootModule: RootModule0,
      rootModulePrefix: String,
      resolved: Seq[Resolved],
      args: Seq[String],
      segments: Segments,
      nullCommandDefaults: Boolean,
      allowPositionalCommandArgs: Boolean,
      resolveToModuleTasks: Boolean,
      cache: ResolveCore.Cache
  ): Result[Seq[T]]

  def resolve(
      rootModule: RootModule0,
      scriptArgs: Seq[String],
      selectMode: SelectMode,
      allowPositionalCommandArgs: Boolean = false,
      resolveToModuleTasks: Boolean = false,
      scriptModuleResolver: String => Seq[Result[mill.api.ExternalModule]]
  ): Result[List[T]] = {
    val nullCommandDefaults = selectMode == SelectMode.Multi
    val cache = ResolveCore.Cache()
    def handleScriptModule(args: Seq[String], fallback: => Result[Seq[T]]): Result[Seq[T]] = {
      val (first, selector, remaining) = args match {
        case Seq(s"$prefix:$suffix", rest*) => (prefix, Some(suffix), rest)
        case Seq(head, rest*) => (head, None, rest)
      }

      def handleResolved(
          resolved: Result[ExternalModule],
          segments: Seq[String],
          remaining: Seq[String]
      ) = {
        resolved.flatMap(scriptModule =>
          resolveNonEmptyAndHandle(
            remaining,
            scriptModule,
            s"$first:",
            Segments.labels(segments*),
            nullCommandDefaults,
            allowPositionalCommandArgs,
            resolveToModuleTasks
          )
        )
      }

      scriptModuleResolver(first) match {
        case Seq(resolved) => handleResolved(resolved, selector.toSeq, remaining)
        case Nil =>
          // For pre-compiled modules referenced by normal package paths (e.g., "foo.bar.task"),
          // try progressive splits: resolve "foo" as a directory-based module, then resolve
          // "bar.task" as segments on that module. Also handles "build.foo.bar.task" by
          // stripping the "build" prefix.
          if (selector.isEmpty) {
            val segments = first.split("\\.").toSeq
            val startIdx =
              if (segments.headOption.contains(mill.constants.CodeGenConstants.rootModuleAlias)) 1
              else 0
            val effectiveSegments = segments.drop(startIdx)

            val resolvedScriptModules = effectiveSegments match {
              case wildcard +: taskSegments if wildcard == "__" || wildcard == "_" =>
                val query =
                  if (wildcard == "__") Resolve.ScriptModuleQuery.AllPrecompiledModules
                  else Resolve.ScriptModuleQuery.DirectPrecompiledModules
                scriptModuleResolver(query).map((_, taskSegments))

              case _ =>
                (1 until effectiveSegments.length).view.flatMap { i =>
                  val modulePath = effectiveSegments.take(i).mkString("/")
                  val taskSegments = effectiveSegments.drop(i)
                  scriptModuleResolver(modulePath) match {
                    case Seq(resolved) => Some((resolved, taskSegments))
                    case Nil => None
                  }
                }.headOption.toSeq
            }

            resolvedScriptModules match {
              case Nil => fallback
              case resolved =>
                Result.sequence(resolved.map { case (module, taskSegments) =>
                  handleResolved(module, taskSegments, remaining)
                }).map(_.flatten)
            }
          } else fallback
      }
    }
    val resolvedGroups = ParseArgs.separate(scriptArgs).map { group =>
      ParseArgs.extractAndValidate(group, selectMode == SelectMode.Multi) match {
        case f: Result.Failure => handleScriptModule(group, f)
        case Result.Success((selectors, args)) =>
          val selected: Seq[Result[Seq[T]]] = selectors.map { case (rootModulePrefix, sel) =>
            // This one selector, not the whole group: the group may hold several selectors or a
            // brace pattern expanding to many, and probing it as a script path for each of them
            // costs time and memory quadratic in its length.
            val selectorArgs = (rootModulePrefix + sel.render) +: args
            resolveRootModule(rootModule, rootModulePrefix) match {
              case f: Result.Failure => handleScriptModule(selectorArgs, f)
              case Result.Success(rootModuleSels) =>
                val res = resolveNonEmptyAndHandle1(
                  rootModuleSels,
                  rootModulePrefix,
                  sel,
                  cache
                )

                def notFoundResult = resolveNonEmptyAndHandle2(
                  rootModuleSels,
                  rootModulePrefix,
                  args,
                  sel,
                  nullCommandDefaults,
                  allowPositionalCommandArgs,
                  resolveToModuleTasks,
                  cache,
                  res
                )
                res match {
                  case _: ResolveCore.NotFound => handleScriptModule(selectorArgs, notFoundResult)
                  case res => notFoundResult
                }
            }
          }
          Result.sequence(selected).map(_.flatten)
      }
    }

    Result.sequence(resolvedGroups).map(_.flatten.toList).map(deduplicate)
  }

  def resolveNonEmptyAndHandle(
      args: Seq[String],
      rootModule: RootModule0,
      rootModulePrefix: String,
      sel: Segments,
      nullCommandDefaults: Boolean,
      allowPositionalCommandArgs: Boolean,
      resolveToModuleTasks: Boolean
  ): Result[Seq[T]] = {
    val cache = ResolveCore.Cache()
    resolveNonEmptyAndHandle2(
      rootModule,
      rootModulePrefix: String,
      args,
      sel,
      nullCommandDefaults,
      allowPositionalCommandArgs,
      resolveToModuleTasks,
      cache,
      resolveNonEmptyAndHandle1(rootModule, rootModulePrefix, sel, cache)
    )
  }
  def resolveNonEmptyAndHandle1(
      rootModule: RootModule0,
      rootModulePrefix: String,
      sel: Segments,
      cache: ResolveCore.Cache
  ): ResolveCore.Result = {
    val rootResolved =
      Resolved.Module(rootModule, rootModulePrefix, Segments(), rootModule.getClass)
    ResolveCore.resolve(
      rootModule = rootModule,
      rootModulePrefix,
      remainingQuery = sel.value.toList,
      current = rootResolved,
      querySoFar = Segments(),
      seenModules = Set.empty,
      cache = cache
    )
  }

  def resolveNonEmptyAndHandle2(
      rootModule: RootModule0,
      rootModulePrefix: String,
      args: Seq[String],
      sel: Segments,
      nullCommandDefaults: Boolean,
      allowPositionalCommandArgs: Boolean,
      resolveToModuleTasks: Boolean,
      cache: ResolveCore.Cache,
      result: ResolveCore.Result
  ): Result[Seq[T]] = {
    val resolved = result match {
      case ResolveCore.Success(value) => Result.Success(value)
      case ResolveCore.NotFound(segments, found, next, possibleNexts) =>
        val allPossibleNames = rootModule
          .moduleCtx
          .discover
          .classInfo
          .values
          .flatMap(_.declaredTasks)
          .map(_.name)
          .toSet

        Result.Failure(ResolveNotFoundHandler(
          selector = sel,
          segments = segments,
          found = found,
          next = next,
          possibleNexts = possibleNexts,
          allPossibleNames = allPossibleNames
        ))
      case ResolveCore.Error(failures) => failures
    }

    resolved.flatMap { r =>
      handleResolved(
        rootModule,
        rootModulePrefix,
        r.sorted,
        args,
        sel,
        nullCommandDefaults,
        allowPositionalCommandArgs,
        resolveToModuleTasks,
        cache = cache
      )
    }
  }

  def deduplicate(items: List[T]): List[T] = items

  def resolveRootModule(
      rootModule: RootModule0,
      rootModulePrefix: String
  ): Result[RootModule0] = {
    if (rootModulePrefix == "") Result.Success(rootModule)
    else {
      for {
        moduleCls <-
          try Result.Success(
              rootModule.getClass.getClassLoader.loadClass(rootModulePrefix.stripSuffix("/") + "$")
            )
          catch {
            case _: ClassNotFoundException =>
              try Result.Success(rootModule.getClass.getClassLoader.loadClass(
                  rootModulePrefix.stripSuffix("/") + ".package$"
                ))
              catch {
                case _: ClassNotFoundException =>
                  Result.Failure("Cannot resolve external module " + rootModulePrefix)
              }
          }
        rootModule <- moduleCls.getField("MODULE$").get(moduleCls) match {
          case alias: mill.api.ExternalModule.Alias => Result.Success(alias.value)
          case rootModule: RootModule0 => Result.Success(rootModule)
          case _ => Result.Failure("Class " + rootModulePrefix + " is not an BaseModule")
        }
      } yield rootModule
    }
  }
}
