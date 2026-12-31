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

import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExtensionLoaderProviderTest {

  private static final String KEY =
      Providers.CONFIGURATION_KEY_PREFIX + GreeterProvider.class.getName();
  private static final String DISABLED_KEY = KEY + Providers.DISABLED_KEY_SUFFIX;
  private static final String ALLOWED_KEY = KEY + Providers.ALLOWED_KEY_SUFFIX;
  private static final String HELLO = "hello";

  @AfterEach
  void clearConfiguration() {
    System.clearProperty(DISABLED_KEY);
    System.clearProperty(ALLOWED_KEY);
    HelloProvider.INSTANCES.set(0);
  }

  @Test
  void testCreatesThroughProviderOfTheName() {
    assertInstanceOf(HelloGreeter.class,
        ExtensionLoader.instantiateExtension(GreeterProvider.class, Greeter.class, HELLO));
  }

  @Test
  void testFallsBackToClassName() {
    assertInstanceOf(GreeterImpl.class, ExtensionLoader.instantiateExtension(
        GreeterProvider.class, Greeter.class, GreeterImpl.class.getName()));
  }

  @Test
  void testDisabledNameFallsBackToClassName() {
    System.setProperty(DISABLED_KEY, HELLO);
    final ExtensionNotLoadedException e = assertThrows(ExtensionNotLoadedException.class,
        () -> ExtensionLoader.instantiateExtension(GreeterProvider.class, Greeter.class, HELLO));
    assertNotLoaded(e);
    assertInstanceOf(ExtensionNotLoadedException.class, e.getCause());
  }

  @Test
  void testUnicodeBlankNameIsNotLoaded() {
    assertThrows(ExtensionNotLoadedException.class,
        () -> ExtensionLoader.instantiateExtension(GreeterProvider.class, Greeter.class, "\u00A0"));
  }

  @Test
  void testFailureOfTheProviderIsWrapped() {
    final ExtensionNotLoadedException e = assertThrows(ExtensionNotLoadedException.class,
        () -> ExtensionLoader.instantiateExtension(GreeterProvider.class, Greeter.class,
            FailingProvider.NAME));
    assertInstanceOf(IllegalArgumentException.class, e.getCause());
    assertEquals(FailingProvider.MESSAGE, e.getCause().getMessage());
  }

  @ParameterizedTest
  @MethodSource("excludingConfigurations")
  void testExcludedProviderIsNeverInstantiated(String key, String value) {
    System.setProperty(key, value);
    assertNotLoaded(assertThrows(ExtensionNotLoadedException.class,
        () -> ExtensionLoader.instantiateExtension(GreeterProvider.class, Greeter.class, HELLO)));
    assertEquals(0, HelloProvider.INSTANCES.get());
  }

  private void assertNotLoaded(ExtensionNotLoadedException e) {
    assertTrue(e.getMessage().startsWith("No " + GreeterProvider.class.getName()
        + " provider is named 'hello'. Class 'hello' is not in an allowed package."),
        e.getMessage());
  }

  static Stream<Arguments> excludingConfigurations() {
    return Stream.of(
        Arguments.of(ALLOWED_KEY, "com.example.Other"),
        Arguments.of(DISABLED_KEY, HelloProvider.class.getName()));
  }

  @ParameterizedTest
  @MethodSource("nullArguments")
  void testRejectsNullArguments(Executable call, String message) {
    final IllegalArgumentException e = assertThrows(IllegalArgumentException.class, call);
    assertEquals(message, e.getMessage());
  }

  static Stream<Arguments> nullArguments() {
    return Stream.of(
        Arguments.of((Executable) () -> ExtensionLoader.instantiateExtension(
            (Class<GreeterProvider>) null, Greeter.class, HELLO), "spi must not be null"),
        Arguments.of((Executable) () -> ExtensionLoader.instantiateExtension(
            GreeterProvider.class, null, HELLO), "type must not be null"),
        Arguments.of((Executable) () -> ExtensionLoader.instantiateExtension(
            GreeterProvider.class, Greeter.class, null), "nameOrClass must not be null"));
  }

  public interface Greeter {
  }

  public interface GreeterProvider extends Provider<Greeter> {
  }

  public static class HelloGreeter implements Greeter {
  }

  public static class GreeterImpl implements Greeter {
  }

  public static class HelloProvider implements GreeterProvider {

    static final AtomicInteger INSTANCES = new AtomicInteger();

    public HelloProvider() {
      INSTANCES.incrementAndGet();
    }

    @Override
    public String name() {
      return HELLO;
    }

    @Override
    public boolean supports(ProviderSpec spec) {
      return true;
    }

    @Override
    public Greeter create(ProviderSpec spec) {
      return new HelloGreeter();
    }
  }

  public static class FailingProvider implements GreeterProvider {

    static final String NAME = "failing";
    static final String MESSAGE = "Unsupported spec";

    @Override
    public String name() {
      return NAME;
    }

    @Override
    public boolean supports(ProviderSpec spec) {
      return false;
    }

    @Override
    public Greeter create(ProviderSpec spec) {
      throw new IllegalArgumentException(MESSAGE);
    }
  }
}
