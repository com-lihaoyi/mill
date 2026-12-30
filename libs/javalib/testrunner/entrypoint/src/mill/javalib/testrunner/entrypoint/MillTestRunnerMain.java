package mill.javalib.testrunner.entrypoint;

import java.lang.reflect.Method;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ServiceLoader;
import java.util.stream.Stream;

/**
 * Bootstrap main method to take the actual testrunner classpath as a CLI arg
 * to load into a classloader and instantiate using reflection. This allows us
 * to run user code in the top-level classloader, without worrying about
 * conflict with the testrunner classpath or issues due to user code running in
 * nested classloaders.
 */
public class MillTestRunnerMain {
  /**
   *
   * @param args arg1: classpath, arg2 testArgs-file
   */
  public static void main(String[] args) throws Exception {
    URL[] testRunnerClasspath = Stream.of(args[0].split(","))
        .map(s -> {
          try {
            return new URL(s);
          } catch (MalformedURLException e) {
            throw new RuntimeException(e);
          }
        })
        .toArray(URL[]::new);

    URLClassLoader cl = new URLClassLoader(testRunnerClasspath, null) {
      public Class<?> findClass(String name) throws ClassNotFoundException {
        if (name.startsWith("sbt.testing")) {
          return MillTestRunnerMain.class.getClassLoader().loadClass(name);
        } else {
          return super.findClass(name);
        }
      }
    };

	  ServiceLoader.load(MillTestRunner.class, cl)
		  .findFirst().get()
		  .run(args, MillTestRunnerMain.class.getClassLoader());
  }
}
