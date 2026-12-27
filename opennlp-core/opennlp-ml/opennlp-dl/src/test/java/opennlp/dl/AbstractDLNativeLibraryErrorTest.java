/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package opennlp.dl;

import java.net.URL;
import java.net.URLClassLoader;

import ai.onnxruntime.OrtEnvironment;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AbstractDLNativeLibraryErrorTest {

  // Both ONNX Runtime artifacts bundle a native library for Linux x86-64.
  private static final String BUNDLED_OS = "Linux";
  private static final String BUNDLED_ARCH = "amd64";
  // The JVM reports x86-64 as amd64 or x86_64, depending on the platform.
  private static final String BUNDLED_ARCH_ALIAS = "x86_64";

  // No ONNX Runtime artifact bundles a native library for FreeBSD.
  private static final String UNBUNDLED_OS = "FreeBSD";
  private static final String UNBUNDLED_ARCH = "amd64";
  // No ONNX Runtime artifact bundles a native library for RISC-V, also not on Linux.
  private static final String UNBUNDLED_LINUX_ARCH = "riscv64";

  private static final String LOADER_MESSAGE = "no onnxruntime in java.library.path";

  @Test
  void returnsTheOperationResult() {
    final Object result = new Object();
    assertSame(result, AbstractDL.initializeNative(() -> result, UNBUNDLED_OS, UNBUNDLED_ARCH));
  }

  @Test
  void runsTheOperationWithTheContextClassLoaderOfOnnxRuntime() throws Exception {
    final Thread thread = Thread.currentThread();
    final ClassLoader previous = thread.getContextClassLoader();
    try (URLClassLoader application = new URLClassLoader(new URL[0], null)) {
      thread.setContextClassLoader(application);

      assertSame(OrtEnvironment.class.getClassLoader(), AbstractDL.initializeNative(
          thread::getContextClassLoader, BUNDLED_OS, BUNDLED_ARCH));
      assertSame(application, thread.getContextClassLoader());
    } finally {
      thread.setContextClassLoader(previous);
    }
  }

  @Test
  void restoresTheContextClassLoaderWhenTheOperationFails() throws Exception {
    final Thread thread = Thread.currentThread();
    final ClassLoader previous = thread.getContextClassLoader();
    try (URLClassLoader application = new URLClassLoader(new URL[0], null)) {
      thread.setContextClassLoader(application);
      final UnsatisfiedLinkError original = new UnsatisfiedLinkError(LOADER_MESSAGE);

      assertSame(original, assertThrows(UnsatisfiedLinkError.class,
          () -> AbstractDL.initializeNative(() -> {
            throw original;
          }, BUNDLED_OS, BUNDLED_ARCH)));
      assertSame(application, thread.getContextClassLoader());
    } finally {
      thread.setContextClassLoader(previous);
    }
  }

  @Test
  void addsPlatformGuidanceWhenTheClasspathBundlesNoNativeLibrary() {
    final UnsatisfiedLinkError original = new UnsatisfiedLinkError(LOADER_MESSAGE);

    final UnsatisfiedLinkError wrapped = assertThrows(UnsatisfiedLinkError.class,
        () -> AbstractDL.initializeNative(() -> {
          throw original;
        }, UNBUNDLED_OS, UNBUNDLED_ARCH));

    assertSame(original, wrapped.getCause());
    assertTrue(wrapped.getMessage().contains(UNBUNDLED_OS + "/" + UNBUNDLED_ARCH),
        wrapped.getMessage());
    assertTrue(wrapped.getMessage().contains("ONNX Runtime platforms"), wrapped.getMessage());
    assertTrue(wrapped.getMessage().contains(LOADER_MESSAGE), wrapped.getMessage());
  }

  @Test
  void keepsTheLoaderErrorOnABundledPlatform() {
    // A bundled platform can still fail to load, e.g. a missing libgomp or a musl libc.
    final UnsatisfiedLinkError original = new UnsatisfiedLinkError("libgomp.so.1: cannot open");

    assertSame(original, assertThrows(UnsatisfiedLinkError.class,
        () -> AbstractDL.initializeNative(() -> {
          throw original;
        }, BUNDLED_OS, BUNDLED_ARCH)));
  }

  @Test
  void recognizesBundledPlatforms() {
    assertTrue(AbstractDL.bundlesNativeLibrary(BUNDLED_OS, BUNDLED_ARCH));
    assertTrue(AbstractDL.bundlesNativeLibrary(BUNDLED_OS, BUNDLED_ARCH_ALIAS));
    assertFalse(AbstractDL.bundlesNativeLibrary(UNBUNDLED_OS, UNBUNDLED_ARCH));
    assertFalse(AbstractDL.bundlesNativeLibrary(BUNDLED_OS, UNBUNDLED_LINUX_ARCH));
    assertFalse(AbstractDL.bundlesNativeLibrary(null, BUNDLED_ARCH));
    assertFalse(AbstractDL.bundlesNativeLibrary(BUNDLED_OS, null));
  }

  @Test
  void addsPlatformGuidanceAfterAFailedStaticInitializer() {
    final ExceptionInInitializerError initFailure = new ExceptionInInitializerError(
        "Exception java.lang.UnsatisfiedLinkError: no onnxruntime [in thread \"main\"]");
    final NoClassDefFoundError original = new NoClassDefFoundError(
        "Could not initialize class ai.onnxruntime.OrtEnvironment");
    original.initCause(initFailure);

    final NoClassDefFoundError wrapped = assertThrows(NoClassDefFoundError.class,
        () -> AbstractDL.initializeNative(() -> {
          throw original;
        }, UNBUNDLED_OS, UNBUNDLED_ARCH));

    assertSame(original, wrapped.getCause());
    assertTrue(wrapped.getMessage().contains(UNBUNDLED_OS + "/" + UNBUNDLED_ARCH),
        wrapped.getMessage());
  }

  @Test
  void addsPlatformGuidanceWhenTheStaticInitializerFirstFails() {
    // ONNX Runtime rejects an operating system it does not know in a static initializer.
    final ExceptionInInitializerError original = new ExceptionInInitializerError(
        new IllegalStateException("Unsupported os:freebsd"));

    final NoClassDefFoundError wrapped = assertThrows(NoClassDefFoundError.class,
        () -> AbstractDL.initializeNative(() -> {
          throw original;
        }, UNBUNDLED_OS, UNBUNDLED_ARCH));

    assertSame(original, wrapped.getCause());
  }

  @Test
  void keepsAFailedStaticInitializerOnABundledPlatform() {
    final ExceptionInInitializerError original = new ExceptionInInitializerError(
        new IllegalStateException("temp directory not writable"));

    assertSame(original, assertThrows(ExceptionInInitializerError.class,
        () -> AbstractDL.initializeNative(() -> {
          throw original;
        }, BUNDLED_OS, BUNDLED_ARCH)));
  }

  @Test
  void doesNotMaskAnUnrelatedMissingClass() {
    final NoClassDefFoundError original = new NoClassDefFoundError("other/Dependency");

    assertSame(original, assertThrows(NoClassDefFoundError.class,
        () -> AbstractDL.initializeNative(() -> {
          throw original;
        }, UNBUNDLED_OS, UNBUNDLED_ARCH)));
  }
}
