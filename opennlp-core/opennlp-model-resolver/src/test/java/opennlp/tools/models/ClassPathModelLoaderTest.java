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

package opennlp.tools.models;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import opennlp.tools.models.simple.SimpleClassPathModelFinder;
import opennlp.tools.postag.POSModel;
import opennlp.tools.sentdetect.SentenceModel;
import opennlp.tools.tokenize.TokenizerModel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ClassPathModelLoaderTest {

  // SUT
  private ClassPathModelLoader loader;

  @BeforeEach
  void setUp() {
    loader = new ClassPathModelLoader();
  }

  @Test
  void testLoadModelWithEmptyClassPathEntriesShouldReturnNull() throws IOException {
    assertNull(loader.load(Collections.emptySet(), "en", "pos", POSModel.class));
  }

  @Test
  void testLoadModelWithUnsupportedLanguageCodeShouldReturnNull() throws IOException {
    assertNull(loader.load(Collections.emptySet(), "xy", "pos", POSModel.class));
  }

  @Test
  void testLoadModelWithIllegalModelTypeShouldReturnNull() throws IOException {
    assertNull(loader.load(Collections.emptySet(), "en", "xyz", POSModel.class));
  }

  @Test
  void testLoadModelWithInconsistentClassTypeShouldTrow() {
    SimpleClassPathModelFinder finder = new SimpleClassPathModelFinder();
    // Check if a mismatch is correctly detected and thrown
    assertThrows(ClassPathLoaderException.class, () ->
            loader.load(finder.findModels(true), "en", "pos", TokenizerModel.class));
  }

  /*
   * A shaded jar: the models of two model jars, but only the model.properties of the sentence detector,
   * as when the jars are merged and one model.properties overwrites the other.
   */
  @Test
  void testLoadModelsFromShadedJar(@TempDir Path dir) throws IOException {
    final Set<ClassPathModelEntry> entries = findModels(shadedJar(dir, "app.jar"), "app.jar");

    assertEquals(2, entries.size());
    assertNotNull(loader.load(entries, "en", ModelType.SENTENCE_DETECTOR, SentenceModel.class));
    // model.properties describes the sentence detector, the tokenizer's metadata come from its manifest
    assertNotNull(loader.load(entries, "en", ModelType.TOKENIZER, TokenizerModel.class));
    assertNull(loader.load(entries, "de", ModelType.TOKENIZER, TokenizerModel.class));
  }

  @Test
  void testReadMetadataUsesManifestIfSharedPropertiesDescribeAnotherModel(@TempDir Path dir)
      throws IOException {
    final Set<ClassPathModelEntry> entries = findModels(shadedJar(dir, "app.jar"), "app.jar");
    final ClassPathModelEntry tokenizer = entries.stream()
        .filter(e -> e.model().toString().contains("-tokens-")).findFirst().orElseThrow();
    final ClassPathModelEntry sentence = entries.stream()
        .filter(e -> e.model().toString().contains("-sentence-")).findFirst().orElseThrow();

    // the finder pairs the shared model.properties only with the model it names
    assertTrue(tokenizer.properties().isEmpty());
    final Properties fromManifest = loader.readMetadata(tokenizer);
    assertEquals(ClassPathModelLoader.fileName(tokenizer.model()), fromManifest.getProperty("model.name"));
    assertEquals("en", fromManifest.getProperty("model.language"));

    final Properties fromProperties = loader.readMetadata(sentence);
    assertEquals(ClassPathModelLoader.fileName(sentence.model()), fromProperties.getProperty("model.name"));
    assertNotNull(fromProperties.getProperty("model.sha256"));
  }

  /*
   * The model.properties of a jar with one model is used, whatever its model.name is.
   */
  @Test
  void testPropertiesOfSingleModelJarAreUsedWithAnyName(@TempDir Path dir) throws IOException {
    final ClassPathModelEntry tokenizer = testModel("-tokens-");
    final Path jar = dir.resolve("opennlp-models-custom.jar");
    try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
      copy(zip, "models/custom.bin", tokenizer.model());
      zip.putNextEntry(new ZipEntry("model.properties"));
      zip.write("model.name=my-token-model\nmodel.language=en\n".getBytes(StandardCharsets.UTF_8));
      zip.closeEntry();
    }

    final Set<ClassPathModelEntry> entries = findModels(jar, "opennlp-models-custom.jar");
    assertEquals(1, entries.size());
    final ClassPathModelEntry entry = entries.iterator().next();
    assertTrue(entry.properties().isPresent());
    assertEquals("my-token-model", loader.load(entry).getModelName());
    assertNotNull(loader.load(entries, "en", ModelType.TOKENIZER, TokenizerModel.class));
  }

  @Test
  void testReadMetadataOfNonModelIsNull(@TempDir Path dir) throws IOException {
    final Path jar = dir.resolve("other.jar");
    try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
      zip.putNextEntry(new ZipEntry("data.bin"));
      zip.write("not a model".getBytes(StandardCharsets.UTF_8));
      zip.closeEntry();
    }
    final ClassPathModelEntry entry = new ClassPathModelEntry(jarEntry(jar, "data.bin"), Optional.empty());

    assertNull(loader.readMetadata(entry));
    assertNull(loader.load(Set.of(entry), "en", ModelType.TOKENIZER, TokenizerModel.class));
  }

  @Test
  void testFileName() {
    assertEquals("en-pos.bin", ClassPathModelLoader.fileName(URI.create("jar:file:/a/app.jar!/en-pos.bin")));
    assertEquals("en-pos.bin",
        ClassPathModelLoader.fileName(URI.create("jar:file:/a/app.jar!/models/en-pos.bin")));
    assertEquals("en pos.bin", ClassPathModelLoader.fileName(URI.create("file:/a/en%20pos.bin")));
  }

  private static ClassPathModelEntry testModel(String fragment) {
    return new SimpleClassPathModelFinder().findModels(true).stream()
        .filter(e -> e.model().toString().contains(fragment)).findFirst().orElseThrow();
  }

  private static Path shadedJar(Path dir, String name) throws IOException {
    final ClassPathModelEntry sentence = testModel("-sentence-");
    final ClassPathModelEntry tokenizer = testModel("-tokens-");

    final Path jar = dir.resolve(name);
    try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
      copy(zip, ClassPathModelLoader.fileName(sentence.model()), sentence.model());
      copy(zip, ClassPathModelLoader.fileName(tokenizer.model()), tokenizer.model());
      copy(zip, "model.properties", sentence.properties().orElseThrow());
    }
    return jar;
  }

  // finds the models in jar with a SimpleClassPathModelFinder, as it scans the classpath
  private static Set<ClassPathModelEntry> findModels(Path jar, String mask) throws IOException {
    final Thread thread = Thread.currentThread();
    final ClassLoader previous = thread.getContextClassLoader();
    try (URLClassLoader cl = new URLClassLoader(new URL[] {jar.toUri().toURL()}, previous)) {
      thread.setContextClassLoader(cl);
      return new SimpleClassPathModelFinder(mask).findModels(true);
    } finally {
      thread.setContextClassLoader(previous);
    }
  }

  private static void copy(ZipOutputStream zip, String name, URI source) throws IOException {
    zip.putNextEntry(new ZipEntry(name));
    try (InputStream in = source.toURL().openStream()) {
      in.transferTo(zip);
    }
    zip.closeEntry();
  }

  private static URI jarEntry(Path jar, String name) {
    return URI.create("jar:" + jar.toUri() + "!/" + name);
  }

  @Test
  void testLoadModelWithIllegalArguments1() {
    assertThrows(IllegalArgumentException.class, ()
            -> loader.load(null, "en", "pos", POSModel.class));
  }

  @Test
  void testLoadModelWithIllegalArguments2() {
    assertThrows(IllegalArgumentException.class, ()
            -> loader.load(null, "en", ModelType.POS_GENERIC, POSModel.class));
  }

  @Test
  void testLoadModelWithIllegalArguments3a() {
    assertThrows(IllegalArgumentException.class, ()
            -> loader.load(Collections.emptySet(), null, ModelType.POS_GENERIC, POSModel.class));
  }

  @Test
  void testLoadModelWithIllegalArguments3b() {
    assertThrows(IllegalArgumentException.class, ()
            -> loader.load(Collections.emptySet(), " ", ModelType.POS_GENERIC, POSModel.class));
  }

  @Test
  void testLoadModelWithIllegalArguments4a() {
    assertThrows(IllegalArgumentException.class, ()
            -> loader.load(Collections.emptySet(), "en", (ModelType) null, POSModel.class));
  }

  @Test
  void testLoadModelWithIllegalArguments4b() {
    assertThrows(IllegalArgumentException.class, ()
            -> loader.load(Collections.emptySet(), "en", (String) null, POSModel.class));
  }
}
