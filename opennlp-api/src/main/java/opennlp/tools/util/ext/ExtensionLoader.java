/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package opennlp.tools.util.ext;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.util.Arrays;
import java.util.Collections;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

import opennlp.tools.commons.Internal;
import opennlp.tools.util.ParamChecks;
import opennlp.tools.util.StringUtil;

/**
 * The {@link ExtensionLoader} is responsible to load extensions to the OpenNLP library.
 * <p>
 * Only classes whose fully-qualified name starts with a registered package prefix are
 * permitted. The default allowed prefix is {@code opennlp.}, which covers all built-in
 * factories and serializers.
 * <p>
 * To allow custom extension classes from other packages, either:
 * <ul>
 *   <li>Call {@link #registerAllowedPackage(String)} programmatically before loading
 *       any model that uses the custom class.</li>
 *   <li>Set the system property {@code OPENNLP_EXT_ALLOWED_PACKAGES} to a
 *       comma-separated list of package prefixes at JVM startup, e.g.
 *       {@code -DOPENNLP_EXT_ALLOWED_PACKAGES=com.acme.nlp.,com.other.}.</li>
 * </ul>
 * <p>
 * {@link #instantiateExtension(Class, Class, String)} resolves a name through the providers of
 * an SPI first and needs no allowed package for them.
 * <p>
 * <b>Note:</b>
 * Do not use this class, internal use only!
 */
@Internal
public class ExtensionLoader {

  /**
   * System property for supplying additional allowed package prefixes.
   * Value is a comma-separated list, e.g. {@code com.acme.nlp.,com.other.}.
   * <p>
   * This property is read once at class-load time. If it cannot be set via
   * {@code -D} at JVM startup (e.g. in embedded or test scenarios), call
   * {@link #registerAllowedPackage(String)} before loading any model that
   * uses a custom factory or serializer.
   */
  public static final String ALLOWED_PACKAGES_PROPERTY = "OPENNLP_EXT_ALLOWED_PACKAGES";

  /**
   * Package prefixes whose classes are permitted to be instantiated as extensions.
   * Seeded from {@code opennlp.} plus any prefixes in {@link #ALLOWED_PACKAGES_PROPERTY}.
   */
  private static final Set<String> ALLOWED_PREFIXES = initAllowedPrefixes();

  private static Set<String> initAllowedPrefixes() {
    Set<String> prefixes = new CopyOnWriteArraySet<>(Collections.singleton("opennlp."));
    String prop = System.getProperty(ALLOWED_PACKAGES_PROPERTY, "");
    if (!prop.isBlank()) {
      Arrays.stream(StringUtil.split(prop, ','))
          .map(String::trim)
          .filter(s -> !s.isBlank())
          .map(s -> s.endsWith(".") ? s : s + ".")
          .forEach(prefixes::add);
    }
    return prefixes;
  }

  private ExtensionLoader() {
  }

  /**
   * Registers an additional package prefix whose classes are permitted to be
   * loaded as OpenNLP extensions. Call this once at application startup, before
   * loading any model that uses a custom factory or serializer from that package.
   * <p>
   * The prefix is normalized to end with {@code '.'} to prevent collision attacks
   * (e.g. registering {@code "com.acme"} cannot be exploited via {@code "com.acmeevil.*"}).
   *
   * @param packagePrefix The package prefix to allow, e.g. {@code "com.example.nlp"}.
   *                      Must not be {@code null} or blank.
   * @throws IllegalArgumentException if {@code packagePrefix} is {@code null} or blank.
   */
  public static void registerAllowedPackage(String packagePrefix) {
    ParamChecks.requireNonNullArg(packagePrefix, "packagePrefix");
    if (packagePrefix.isBlank()) {
      throw new IllegalArgumentException("packagePrefix must not be blank");
    }
    String normalized = packagePrefix.endsWith(".") ? packagePrefix : packagePrefix + ".";
    ALLOWED_PREFIXES.add(normalized);
  }

  /**
   * Removes a previously registered package prefix. Has no effect if the prefix
   * was not registered. The default {@code opennlp.} prefix can also be removed,
   * though this is not recommended.
   * <p>
   * The prefix is normalized to end with {@code '.'} before removal, matching the
   * normalization applied in {@link #registerAllowedPackage(String)}.
   *
   * @param packagePrefix The package prefix to remove, e.g. {@code "com.example.nlp"}.
   *                      Must not be {@code null}.
   * @throws IllegalArgumentException if {@code packagePrefix} is {@code null}.
   */
  public static void unregisterAllowedPackage(String packagePrefix) {
    ParamChecks.requireNonNullArg(packagePrefix, "packagePrefix");
    String normalized = packagePrefix.endsWith(".") ? packagePrefix : packagePrefix + ".";
    ALLOWED_PREFIXES.remove(normalized);
  }

  /**
   * Resolves the class with the given name as a subtype of {@code clazz} without
   * instantiating it.
   * <p>
   * The class name is checked against the allowed package prefixes before the class
   * is looked up. The class is located without being initialized, so its static
   * initializers only run once the caller creates an instance of it.
   * This allows callers that need a constructor with arguments to apply the same
   * package check as {@link #instantiateExtension(Class, String)}.
   * <p>
   * Like {@link #instantiateExtension(Class, String)}, the class is resolved through
   * the class loader that loaded {@link ExtensionLoader}, so it must be visible to that
   * loader.
   *
   * @param clazz A reference to the expected super type {@link Class<T>}.
   *              Must not be {@code null}.
   * @param extensionClassName The (fully-qualified) name of the class to resolve.
   * @param <T> The expected super type.
   *
   * @return The resolved class, typed as a subclass of {@code clazz}.
   *
   * @throws ExtensionNotLoadedException Thrown if {@code extensionClassName} is {@code null},
   *         is not in an allowed package, or does not denote a subtype of {@code clazz}.
   * @throws ClassNotFoundException Thrown if the class is in an allowed package but
   *         could not be located on the class path.
   * @throws IllegalArgumentException Thrown if {@code clazz} is {@code null}.
   *
   * @since 3.0.0
   */
  public static <T> Class<? extends T> loadExtensionClass(Class<T> clazz, String extensionClassName)
      throws ClassNotFoundException {
    ParamChecks.requireNonNullArg(clazz, "clazz");
    if (extensionClassName == null) {
      throw new ExtensionNotLoadedException("extensionClassName must not be null");
    }

    // Validate BEFORE Class.forName(), see instantiateExtension(Class, String).
    checkAllowedPackage(extensionClassName);

    final Class<?> extClazz = Class.forName(extensionClassName, false,
        ExtensionLoader.class.getClassLoader());
    if (!clazz.isAssignableFrom(extClazz)) {
      throw new ExtensionNotLoadedException("Extension class '" + extClazz.getName() +
          "' needs to have type: " + clazz.getName());
    }
    return extClazz.asSubclass(clazz);
  }

  /**
   * Checks that {@code className} starts with one of the allowed package prefixes.
   *
   * @param className The (fully-qualified) class name to check. Must not be {@code null}.
   * @throws ExtensionNotLoadedException Thrown if the class is not in an allowed package.
   */
  private static void checkAllowedPackage(String className) {
    boolean allowed = ALLOWED_PREFIXES.stream().anyMatch(className::startsWith);
    if (!allowed) {
      throw new ExtensionNotLoadedException(
          "Class '" + className + "' is not in an allowed package. " +
          "Register the package via ExtensionLoader.registerAllowedPackage() or set " +
          "the system property " + ALLOWED_PACKAGES_PROPERTY + " at JVM startup.");
    }
  }

  /**
   * Creates an extension through the provider of {@code spi} named {@code nameOrClass} or, if no
   * provider has that name, by class name as {@link #instantiateExtension(Class, String)} does.
   * Providers are looked up as by {@link Providers#of(Class)}, so the {@code .disabled} and
   * {@code .allowed} keys of {@code spi} apply, and the provider creates the extension from
   * {@link ProviderSpec#empty()}.
   *
   * @param spi The SPI. Must not be {@code null}.
   * @param type The type of the extension. Must not be {@code null}.
   * @param nameOrClass A provider name or a fully qualified class name. Must not be {@code null}.
   * @param <T> The type of the extension.
   * @param <P> The type of the SPI.
   * @return The extension. Never {@code null}.
   * @throws IllegalArgumentException Thrown if an argument is {@code null}.
   * @throws ExtensionNotLoadedException Thrown if no provider has the name and the class cannot
   *         be loaded, or if the provider throws an exception or creates no instance of
   *         {@code type}.
   * @throws AmbiguousProviderException Thrown if several providers of that name have the highest
   *         priority.
   * @throws ProviderResolutionException Thrown if the providers cannot be looked up.
   * @since 3.1.0
   */
  public static <T, P extends Provider<? extends T>> T instantiateExtension(
      Class<P> spi, Class<T> type, String nameOrClass) {
    ParamChecks.requireNonNullArg(spi, "spi");
    ParamChecks.requireNonNullArg(type, "type");
    ParamChecks.requireNonNullArg(nameOrClass, "nameOrClass");

    if (!StringUtil.isUnicodeBlank(nameOrClass)) {
      final Optional<P> provider = Providers.of(spi).byName(nameOrClass);
      if (provider.isPresent()) {
        final Object created;
        try {
          created = provider.get().create(ProviderSpec.empty());
        } catch (IOException | RuntimeException e) {
          throw new ExtensionNotLoadedException(e);
        }
        if (!type.isInstance(created)) {
          throw new ExtensionNotLoadedException("The " + spi.getName() + " provider '"
              + nameOrClass + "' did not create a " + type.getName());
        }
        return type.cast(created);
      }
    }
    try {
      return instantiateExtension(type, nameOrClass);
    } catch (ExtensionNotLoadedException e) {
      final ExtensionNotLoadedException notLoaded = new ExtensionNotLoadedException("No "
          + spi.getName() + " provider is named '" + nameOrClass + "'. " + e.getMessage());
      notLoaded.initCause(e);
      throw notLoaded;
    }
  }

  /**
   * Instantiates a user provided extension to OpenNLP.
   * <p>
   * The extension is loaded from the class path.
   * <p>
   * Initially, the load is conducted using the public no-arg constructor.
   * If no such constructor is not found, it is checked if the class follows the
   * {@code Singleton} pattern: a static field named {@code INSTANCE} that
   * returns an object of the type {@link T}.
   *
   * @param clazz A reference to {@link Class<T>}.
   * @param extensionClassName The (fully-qualified) name of the class
   *                           by which the extension shall be loaded.
   *
   * @return the instance of the extension class
   *
   * @throws ExtensionNotLoadedException Thrown if the load operation failed or
   *         the class is not in an allowed package.
   */
  @SuppressWarnings("unchecked")
  public static <T> T instantiateExtension(Class<T> clazz, String extensionClassName) {

    if (extensionClassName == null) {
      throw new ExtensionNotLoadedException("extensionClassName must not be null");
    }

    // Validate BEFORE Class.forName() — Class.forName() executes static initializers
    // (CWE-470), which must not run for untrusted class names.
    checkAllowedPackage(extensionClassName);

    // First try to load extension and instantiate extension from class path
    try {
      Class<?> extClazz = Class.forName(extensionClassName);

      if (clazz.isAssignableFrom(extClazz)) {

        try {
          return (T) extClazz.getDeclaredConstructor().newInstance();
        } catch (InstantiationException | NoSuchMethodException e) {
          throw new ExtensionNotLoadedException(e);
        } catch (IllegalAccessException e) {
          // constructor is private. Try to load using INSTANCE
          Field instanceField;
          try {
            instanceField = extClazz.getDeclaredField("INSTANCE");
          } catch (NoSuchFieldException | SecurityException e1) {
            throw new ExtensionNotLoadedException(e1);
          }
          if (instanceField != null) {
            try {
              return (T) instanceField.get(null);
            } catch (IllegalArgumentException | IllegalAccessException e1) {
              throw new ExtensionNotLoadedException(e1);
            }
          }
          throw new ExtensionNotLoadedException(e);
        } catch (InvocationTargetException e) {
          throw new RuntimeException(e);
        }
      }
      else {
        throw new ExtensionNotLoadedException("Extension class '" + extClazz.getName() +
                "' needs to have type: " + clazz.getName());
      }
    } catch (ClassNotFoundException e) {
      // Class is not on classpath
    }

    throw new ExtensionNotLoadedException("Unable to find implementation for " +
          clazz.getName() + ", the class or service " + extensionClassName +
          " could not be located!");
  }
}
