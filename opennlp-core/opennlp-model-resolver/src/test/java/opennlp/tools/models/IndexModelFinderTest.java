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
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import opennlp.tools.models.simple.SimpleClassPathModelFinder;
import opennlp.tools.sentdetect.SentenceModel;
import opennlp.tools.tokenize.TokenizerModel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class IndexModelFinderTest {

  private static URI sentence;
  private static URI tokenizer;
  private static String sentenceName;
  private static String tokenizerName;

  @TempDir
  private Path dir;

  @BeforeAll
  static void findTestModels() {
    final Set<ClassPathModelEntry> models = new SimpleClassPathModelFinder().findModels(true);
    sentence = models.stream().map(ClassPathModelEntry::model)
        .filter(u -> u.toString().contains("-sentence-")).findFirst().orElseThrow();
    tokenizer = models.stream().map(ClassPathModelEntry::model)
        .filter(u -> u.toString().contains("-tokens-")).findFirst().orElseThrow();
    sentenceName = ClassPathModelLoader.fileName(sentence);
    tokenizerName = ClassPathModelLoader.fileName(tokenizer);
  }

  @Test
  void testFindsModelsOfSeveralJars() throws IOException {
    final Path a = jar("a.jar", List.of(sentence), index(sentence));
    final Path b = jar("b.jar", List.of(tokenizer), index(tokenizer));

    try (URLClassLoader cl = classLoader(a, b)) {
      final Set<ClassPathModelEntry> models = new IndexModelFinder(cl, null).findModels(false);

      assertEquals(2, models.size());
      for (ClassPathModelEntry entry : models) {
        assertTrue(entry.properties().orElseThrow().toString().endsWith(IndexModelFinder.MODEL_INDEX));
      }
      assertLoads(models);
    }
  }

  /*
   * A shaded jar: the models of two model jars and their indexes appended into one.
   */
  @Test
  void testFindsModelsOfShadedJar() throws IOException {
    final Path shaded = jar("app.jar", List.of(sentence, tokenizer), index(sentence) + index(tokenizer));

    try (URLClassLoader cl = classLoader(shaded)) {
      final Set<ClassPathModelEntry> models = new IndexModelFinder(cl, null).findModels(false);

      assertEquals(2, models.size());
      assertLoads(models);
    }
  }

  @Test
  void testMetadataComeFromIndex() throws IOException {
    final Path shaded = jar("app.jar", List.of(sentence, tokenizer), index(sentence) + index(tokenizer));

    try (URLClassLoader cl = classLoader(shaded)) {
      final ClassPathModelEntry entry = new IndexModelFinder(cl, null).findModels(false).stream()
          .filter(e -> e.model().toString().endsWith(tokenizerName)).findFirst().orElseThrow();
      final ClassPathModel model = new ClassPathModelLoader().load(entry);

      assertEquals(tokenizerName, model.getModelName());
      assertEquals("en", model.getModelLanguage());
      assertEquals("2.5.4", model.getModelVersion());
      assertEquals(sha256(tokenizer), model.getModelSHA256());
    }
  }

  @Test
  void testSkipsModelsThatDoNotExist() throws IOException {
    final Path jar = jar("app.jar", List.of(sentence), index(sentence) + index(tokenizer));

    try (URLClassLoader cl = classLoader(jar)) {
      final Set<ClassPathModelEntry> models = new IndexModelFinder(cl, null).findModels(false);

      assertEquals(1, models.size());
      assertTrue(models.iterator().next().model().toString().endsWith(sentenceName));
    }
  }

  @Test
  void testFindsModelsInDirectories() throws IOException {
    final Path classes = dir.resolve("classes");
    Files.createDirectories(classes.resolve("models"));
    Files.createDirectories(classes.resolve(IndexModelFinder.MODEL_INDEX).getParent());
    try (InputStream in = sentence.toURL().openStream()) {
      Files.copy(in, classes.resolve("models").resolve(sentenceName));
    }
    Files.writeString(classes.resolve(IndexModelFinder.MODEL_INDEX),
        index(sentence).replace(sentenceName + ".", "models/" + sentenceName + "."));

    try (URLClassLoader cl = classLoader(classes)) {
      final Set<ClassPathModelEntry> models = new IndexModelFinder(cl, null).findModels(false);

      assertEquals(1, models.size());
      final ClassPathModelEntry entry = models.iterator().next();
      assertEquals(sentenceName, new ClassPathModelLoader().load(entry).getModelName());
      assertNotNull(new ClassPathModelLoader().load(models, "en", ModelType.SENTENCE_DETECTOR,
          SentenceModel.class));
    }
  }

  @Test
  void testAddsModelsOfFallback() throws IOException {
    final Path jar = jar("a.jar", List.of(sentence), index(sentence));
    final URI other = URI.create("jar:file:/other.jar!/other.bin");
    final ClassPathModelFinder fallback = reload -> Set.of(
        new ClassPathModelEntry(other, Optional.empty()));

    try (URLClassLoader cl = classLoader(jar)) {
      final Set<ClassPathModelEntry> models = new IndexModelFinder(cl, fallback).findModels(false);

      assertEquals(2, models.size());
      // the models of the index come first
      assertTrue(models.iterator().next().model().toString().endsWith(sentenceName));
      assertTrue(models.stream().anyMatch(e -> e.model().equals(other)));
    }
  }

  @Test
  void testPrefersIndexOverFallbackForSameModel() throws IOException {
    final Path jar = jar("a.jar", List.of(sentence), index(sentence));

    try (URLClassLoader cl = classLoader(jar)) {
      final URI model = new IndexModelFinder(cl, null).findModels(false).iterator().next().model();
      final ClassPathModelFinder fallback = reload -> Set.of(
          new ClassPathModelEntry(model, Optional.empty()));

      final Set<ClassPathModelEntry> models = new IndexModelFinder(cl, fallback).findModels(false);

      assertEquals(1, models.size());
      assertTrue(models.iterator().next().properties().isPresent());
    }
  }

  @Test
  void testWithoutIndexOnlyFallback() throws IOException {
    try (URLClassLoader cl = classLoader()) {
      assertTrue(new IndexModelFinder(cl, null).findModels(false).isEmpty());

      final Set<ClassPathModelEntry> models =
          new IndexModelFinder(cl, new SimpleClassPathModelFinder()).findModels(false);
      assertEquals(new SimpleClassPathModelFinder().findModels(false), models);
    }
  }

  @Test
  void testCachesResult() throws IOException {
    final Path jar = jar("a.jar", List.of(sentence), index(sentence));

    try (URLClassLoader cl = classLoader(jar)) {
      final IndexModelFinder finder = new IndexModelFinder(cl, null);
      final Set<ClassPathModelEntry> first = finder.findModels(false);

      assertSame(first, finder.findModels(false));
      assertEquals(first, finder.findModels(true));
    }
  }

  @Test
  void testDefaultProviderUsesIndex() throws IOException {
    final Path shaded = jar("app.jar", List.of(sentence, tokenizer), index(sentence) + index(tokenizer));
    final Thread thread = Thread.currentThread();
    final ClassLoader previous = thread.getContextClassLoader();

    try (URLClassLoader cl = classLoader(shaded)) {
      thread.setContextClassLoader(cl);
      final ClassPathModelProvider provider = new DefaultClassPathModelProvider();
      assertNotNull(provider.load("en", ModelType.TOKENIZER, TokenizerModel.class));
      assertNull(provider.load("de", ModelType.TOKENIZER, TokenizerModel.class));
    } finally {
      thread.setContextClassLoader(previous);
    }
  }

  private static void assertLoads(Set<ClassPathModelEntry> models) throws IOException {
    final ClassPathModelLoader loader = new ClassPathModelLoader();
    assertNotNull(loader.load(models, "en", ModelType.SENTENCE_DETECTOR, SentenceModel.class));
    assertNotNull(loader.load(models, "en", ModelType.TOKENIZER, TokenizerModel.class));
  }

  private static String index(URI model) throws IOException {
    final String name = ClassPathModelLoader.fileName(model);
    return name + ".version=2.5.4\n"
        + name + ".sha256=" + sha256(model) + "\n"
        + name + ".language=en\n";
  }

  private Path jar(String name, List<URI> models, String index) throws IOException {
    final Path jar = dir.resolve(name);
    try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
      for (URI model : models) {
        zip.putNextEntry(new ZipEntry(ClassPathModelLoader.fileName(model)));
        try (InputStream in = model.toURL().openStream()) {
          in.transferTo(zip);
        }
        zip.closeEntry();
      }
      zip.putNextEntry(new ZipEntry(IndexModelFinder.MODEL_INDEX));
      zip.write(index.getBytes(StandardCharsets.ISO_8859_1));
      zip.closeEntry();
    }
    return jar;
  }

  // parent is the bootstrap class loader, so that only the given jars are visible
  private static URLClassLoader classLoader(Path... paths) throws IOException {
    final URL[] urls = new URL[paths.length];
    for (int i = 0; i < paths.length; i++) {
      urls[i] = paths[i].toUri().toURL();
    }
    return new URLClassLoader(urls, null);
  }

  private static String sha256(URI model) throws IOException {
    try (InputStream in = model.toURL().openStream()) {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(in.readAllBytes()));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
