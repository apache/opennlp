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

package opennlp.shaded;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;

import org.apache.commons.xml.secure.SecureDocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the packaged jar of this module.
 */
public class ShadedJarIT {

  private static final String MODULE_NAME = "org.apache.opennlp.core.shaded";
  private static final Path SHADED_JAR = Path.of(System.getProperty("opennlp.shaded.jar"));

  /**
   * Tests that the jar works as an automatic module next to its mandatory dependencies, whose
   * modules are named like their packages. The optional zlibsvm is not on the module path.
   */
  @Test
  void testJarWorksOnModulePath(@TempDir Path tempDir) throws Exception {
    final String modulePath = String.join(File.pathSeparator, SHADED_JAR.toString(),
        locationOf(Logger.class), locationOf(SecureDocumentBuilderFactory.class));
    final Path output = tempDir.resolve("output.txt");
    final Process process = new ProcessBuilder(
        Path.of(System.getProperty("java.home"), "bin", "java").toString(),
        "--module-path", modulePath,
        "--add-modules", String.join(",", MODULE_NAME, Logger.class.getPackageName(),
            SecureDocumentBuilderFactory.class.getPackageName()),
        "--class-path", locationOf(ModulePathMain.class),
        ModulePathMain.class.getName(),
        MODULE_NAME, "MAXENT", "PERCEPTRON", "NAIVEBAYES")
        .redirectErrorStream(true)
        .redirectOutput(output.toFile())
        .start();
    try {
      assertTrue(process.waitFor(2, TimeUnit.MINUTES), "The JVM did not finish in time");
    } finally {
      process.destroyForcibly();
    }
    assertEquals(0, process.exitValue(),
        () -> "Unexpected exit value, the output was:\n" + read(output));
  }

  /**
   * Tests that the jar contains classes of OpenNLP only, so no third-party code is redistributed.
   */
  @Test
  void testJarContainsOnlyOpenNLPClasses() throws IOException {
    try (JarFile jar = new JarFile(SHADED_JAR.toFile())) {
      final List<String> foreign = jar.stream().map(entry -> entry.getName())
          .filter(name -> name.endsWith(".class") && !name.startsWith("opennlp/"))
          .toList();
      assertEquals(List.of(), foreign);
    }
  }

  /**
   * Tests that the license files cover the Unicode data that opennlp-runtime bundles.
   */
  @ParameterizedTest
  @ValueSource(strings = {"META-INF/LICENSE", "META-INF/NOTICE"})
  void testLicenseFilesCoverUnicodeData(String name) throws IOException {
    try (JarFile jar = new JarFile(SHADED_JAR.toFile())) {
      assertNotNull(jar.getEntry(name));
      try (InputStream in = jar.getInputStream(jar.getEntry(name))) {
        final String content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(content.contains("Unicode, Inc."), name + " does not mention Unicode, Inc.");
      }
    }
  }

  private static String locationOf(Class<?> type) throws URISyntaxException {
    return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
  }

  private static String read(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException e) {
      return "unreadable: " + e;
    }
  }
}
