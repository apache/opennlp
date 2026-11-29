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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AbstractDLNativeLibraryErrorTest {

  // The JVM running this test loads ONNX Runtime from the test classpath, so its own
  // platform is one the classpath bundles.
  private static final String HOST_OS = System.getProperty("os.name");
  private static final String HOST_ARCH = System.getProperty("os.arch");

  // No ONNX Runtime artifact bundles a native library for FreeBSD.
  private static final String UNBUNDLED_OS = "FreeBSD";
  private static final String UNBUNDLED_ARCH = "amd64";

  @Test
  void returnsTheOperationResult() {
    final Object result = new Object();
    assertSame(result, AbstractDL.initializeNative(() -> result, UNBUNDLED_OS, UNBUNDLED_ARCH));
  }

  @Test
  void addsPlatformGuidanceWhenTheClasspathBundlesNoNativeLibrary() {
    final UnsatisfiedLinkError original = new UnsatisfiedLinkError("no onnxruntime in java.library.path");

    final UnsatisfiedLinkError wrapped = assertThrows(UnsatisfiedLinkError.class,
        () -> AbstractDL.initializeNative(() -> {
          throw original;
        }, UNBUNDLED_OS, UNBUNDLED_ARCH));

    assertSame(original, wrapped.getCause());
    assertTrue(wrapped.getMessage().contains(UNBUNDLED_OS + "/" + UNBUNDLED_ARCH),
        wrapped.getMessage());
    assertTrue(wrapped.getMessage().contains("ONNX Runtime platforms"), wrapped.getMessage());
  }

  @Test
  void keepsTheLoaderErrorOnABundledPlatform() {
    // A bundled platform can still fail to load, e.g. a missing libgomp or a musl libc.
    final UnsatisfiedLinkError original = new UnsatisfiedLinkError("libgomp.so.1: cannot open");

    assertSame(original, assertThrows(UnsatisfiedLinkError.class,
        () -> AbstractDL.initializeNative(() -> {
          throw original;
        }, HOST_OS, HOST_ARCH)));
  }

  @Test
  void recognizesTheBundledHostPlatform() {
    assertTrue(AbstractDL.bundlesNativeLibrary(HOST_OS, HOST_ARCH));
    assertFalse(AbstractDL.bundlesNativeLibrary(UNBUNDLED_OS, UNBUNDLED_ARCH));
    assertFalse(AbstractDL.bundlesNativeLibrary("Linux", "riscv64"));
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
        }, HOST_OS, HOST_ARCH)));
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
